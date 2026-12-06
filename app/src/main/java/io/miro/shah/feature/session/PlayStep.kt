package io.miro.shah.feature.session

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.miro.shah.R
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.core.data.sync.SyncReport
import io.miro.shah.core.designsystem.ShahSpace
import io.miro.shah.core.designsystem.ShahTheme
import io.miro.shah.core.designsystem.components.BannerKind
import io.miro.shah.core.designsystem.components.ButtonSize
import io.miro.shah.core.designsystem.components.ButtonVariant
import io.miro.shah.core.designsystem.components.CoachMessage
import io.miro.shah.core.designsystem.components.CoachMessageState
import io.miro.shah.core.designsystem.components.InlineBanner
import io.miro.shah.core.designsystem.components.ShahButton
import io.miro.shah.core.designsystem.components.ShahCard
import io.miro.shah.core.designsystem.icons.ShahIcons
import io.miro.shah.feature.today.NoSanAction
import io.miro.shah.feature.today.isArabicUi
import io.miro.shah.feature.today.timeClassLabel
import io.miro.shah.feature.today.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the Play step shows under the plan (S4b). */
enum class PlayWait { NONE, LOOKING, FOUND, NOT_FOUND, OFFLINE, PAUSED }

data class FoundGame(val key: String, val opponent: String?, val outcome: String?, val timeClass: String?)

data class PlayUi(
    val loaded: Boolean = false,
    val session: DailySession? = null,
    /** Today's focus pattern (plan line ②). */
    val pattern: String? = null,
    val wait: PlayWait = PlayWait.NONE,
    val found: FoundGame? = null,
    /** Analysis of the found game: 0..1, 1 = review ready; null = not started yet. */
    val analysis: Float? = null,
    val hasUsername: Boolean = true,
    val done: Boolean = false,
)

/**
 * S4 Play: one Rapid game as the bridge to tomorrow. Shah never plays it for him and shows no board here. The step
 * is DONE once a new finished game of his (Chess.com sync, or a Shah engine game) ended after the step was opened;
 * the session and the streak never wait for it (00 §4).
 */
class PlayStepViewModel(
    private val port: PlayPort,
    private val store: SessionProgressStore,
) : ViewModel() {
    private val _state = MutableStateFlow(PlayUi())
    val state: StateFlow<PlayUi> = _state.asStateFlow()
    private var checking: Job? = null
    private var analysisJob: Job? = null

    init { load() }

    private fun load() {
        viewModelScope.launch {
            val session = runCatching { port.todaySession() }.getOrNull() ?: return@launch
            val now = port.now()
            val progress = store.update(session.date.toString()) {
                it.start(StepKind.PLAY).let { p -> if (p.play.openedAt == null) p.copy(play = p.play.copy(openedAt = now)) else p }
            }
            val learn = session.step(SessionStepKind.LEARN).payload as? StepPayload.Learn
            val play = session.step(SessionStepKind.PLAY).payload as? StepPayload.Play
            val found = progress.play.foundGameKey?.let { FoundGame(it, progress.play.foundOpponent, progress.play.foundOutcome, progress.play.foundTimeClass) }
            _state.value = PlayUi(
                loaded = true, session = session, pattern = learn?.pattern ?: play?.focusPattern ?: runCatching { port.focusPattern() }.getOrNull(),
                found = found, wait = if (found != null) PlayWait.FOUND else PlayWait.NONE,
                hasUsername = runCatching { port.username() }.getOrNull() != null,
                done = session.step(SessionStepKind.PLAY).status == StepStatus.DONE,
            )
            found?.let { watchAnalysis(it.key) }
            if (found == null && progress.play.chessComAt != null) check()
        }
    }

    /** «العب على Chess.com» was tapped: from now on, coming back looks for the game. */
    fun onChessComOpened() {
        val session = _state.value.session ?: return
        viewModelScope.launch { store.update(session.date.toString()) { it.copy(play = it.play.copy(chessComAt = port.now())) } }
    }

    /** The screen is back in front (from Chess.com or the engine game). */
    fun onResume() {
        val s = _state.value
        if (!s.loaded || s.found != null) return
        val session = s.session ?: return
        viewModelScope.launch {
            val p = store.load(session.date.toString()).play
            // Look only after he left for a game (Chess.com) — or quietly for an engine game that already ended.
            if (p.chessComAt != null) check() else findLocal()
        }
    }

    /** «حاول الآن» and the automatic check: sync (unless paused/offline/no username), then look for a new game. */
    fun check() {
        val s = _state.value
        val session = s.session ?: return
        if (checking?.isActive == true) return
        checking = viewModelScope.launch {
            val opened = store.load(session.date.toString()).play.openedAt ?: port.now()
            if (findLocal(opened)) return@launch
            when {
                port.isOffline() -> { _state.update { it.copy(wait = PlayWait.OFFLINE) }; return@launch }
                runCatching { port.syncPaused() }.getOrDefault(false) -> { _state.update { it.copy(wait = PlayWait.PAUSED) }; return@launch }
                runCatching { port.username() }.getOrNull() == null -> { _state.update { it.copy(wait = PlayWait.NOT_FOUND, hasUsername = false) }; return@launch }
            }
            _state.update { it.copy(wait = PlayWait.LOOKING) }
            val status = runCatching { port.sync() }.getOrDefault(SyncReport.Status.FAILED)
            if (status == SyncReport.Status.PAUSED) { _state.update { it.copy(wait = PlayWait.PAUSED) }; return@launch }
            if (!findLocal(opened)) _state.update { it.copy(wait = if (port.isOffline()) PlayWait.OFFLINE else PlayWait.NOT_FOUND) }
        }
    }

    private suspend fun findLocal(openedAt: Long? = null): Boolean {
        val session = _state.value.session ?: return false
        val opened = openedAt ?: store.load(session.date.toString()).play.openedAt ?: return false
        val game = runCatching { port.gamesEndedAfter(opened) }.getOrDefault(emptyList()).firstOrNull() ?: return false
        onFound(session, game)
        return true
    }

    private suspend fun onFound(session: DailySession, g: GameEntity) {
        val opponent = when (g.myColor) { "white" -> g.black; "black" -> g.white; else -> null }
        val found = FoundGame(g.key, opponent, g.myOutcome, g.timeClass)
        store.update(session.date.toString()) {
            it.copy(play = it.play.copy(foundGameKey = g.key, foundOpponent = opponent, foundOutcome = g.myOutcome, foundTimeClass = g.timeClass))
        }
        val updated = if (session.step(SessionStepKind.PLAY).status == StepStatus.DONE) session
            else runCatching { port.setStatus(session.date, StepKind.PLAY, StepStatus.DONE) }.getOrDefault(session)
        _state.update { it.copy(session = updated, found = found, wait = PlayWait.FOUND, done = true) }
        watchAnalysis(g.key)
    }

    private fun watchAnalysis(key: String) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch { port.observeAnalysisFraction(key).collect { f -> _state.update { it.copy(analysis = f) } } }
    }

    /** «ليس اليوم»: ④ skipped, no guilt. */
    fun notToday(done: () -> Unit) {
        val session = _state.value.session ?: return
        viewModelScope.launch {
            if (session.step(SessionStepKind.PLAY).status == StepStatus.PENDING) runCatching { port.setStatus(session.date, StepKind.PLAY, StepStatus.SKIPPED) }
            done()
        }
    }
}

@Composable
fun PlayStepScreen(
    viewModel: PlayStepViewModel,
    onClose: () -> Unit,
    onChessCom: () -> Unit,
    onEngineGame: () -> Unit,
    onLinkChessCom: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGame: (String) -> Unit,
) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    val c = ShahTheme.colors
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    val offline = s.wait == PlayWait.OFFLINE
    val engineFirst = offline || !s.hasUsername
    StepFrame(
        StepKind.PLAY, s.session, if (s.done) 1f else if (s.wait != PlayWait.NONE) 0.5f else 0f, whyText(StepKind.PLAY), onClose,
        actions = {
            if (s.found != null) {
                if ((s.analysis ?: 0f) >= 1f) ShahButton(tr(R.string.session_open), { onOpenGame(s.found!!.key) }, fullWidth = true)
                ShahButton(tr(R.string.session_back_today), onClose, variant = if ((s.analysis ?: 0f) >= 1f) ButtonVariant.Ghost else ButtonVariant.Primary, fullWidth = true)
                return@StepFrame
            }
            val chessCom = { viewModel.onChessComOpened(); onChessCom() }
            if (engineFirst) {
                ShahButton(tr(R.string.session_play_engine), onEngineGame, size = ButtonSize.Large, fullWidth = true)
                if (!s.hasUsername) ShahButton(tr(R.string.session_link_first), onLinkChessCom, variant = ButtonVariant.Secondary, fullWidth = true)
                else ShahButton(tr(R.string.session_play_chesscom), chessCom, variant = ButtonVariant.Secondary, fullWidth = true)
            } else {
                ShahButton(tr(R.string.session_play_chesscom), chessCom, size = ButtonSize.Large, fullWidth = true, icon = ShahIcons.Forward)
                ShahButton(tr(R.string.session_play_engine), onEngineGame, variant = ButtonVariant.Secondary, fullWidth = true)
            }
            ShahButton(tr(R.string.session_not_today), { viewModel.notToday(onClose) }, variant = ButtonVariant.Ghost, fullWidth = true)
        },
    ) {
        Text(tr(R.string.session_play_title), style = ShahTheme.type.headline, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        Text(tr(R.string.session_play_body), style = ShahTheme.type.body, color = c.textPrimary)
        ShahCard(Modifier.fillMaxWidth()) {
            Text(tr(R.string.session_plan_eyebrow).uppercase(), style = ShahTheme.type.labelSmall, color = c.accentText)
            PlanLine(1, tr(R.string.session_plan_line1))
            planTip(s.pattern)?.let { PlanLine(2, it) }
        }
        InlineBanner(tr(R.string.session_play_banner), kind = BannerKind.Info)
        Text(tr(R.string.session_fair_play), style = ShahTheme.type.caption, color = c.textSecondary)
        if (s.found == null && s.wait == PlayWait.NONE && s.hasUsername) Text(tr(R.string.session_play_pick_time), style = ShahTheme.type.caption, color = c.textSecondary)
        WaitCard(s, viewModel::check, onOpenSettings)
    }
}

@Composable
private fun PlanLine(n: Int, text: String) {
    Row(Modifier.padding(top = ShahSpace.sm)) {
        // ①/② sit at the inline-start and never reorder (02 RTL specifics).
        Text(if (n == 1) "①" else "②", style = ShahTheme.type.body, color = ShahTheme.colors.textSecondary)
        androidx.compose.foundation.layout.Spacer(Modifier.width(ShahSpace.sm))
        Text(text, style = ShahTheme.type.body, color = ShahTheme.colors.textPrimary)
    }
}

/** Plan line ② from today's idea («ابحث عن الشوكات: فكرة اليوم.»). */
@Composable
private fun planTip(pattern: String?): String? {
    val ideas = IdeaLibrary.load(androidx.compose.ui.platform.LocalContext.current)
    return ideas.forPattern(pattern)?.playTip?.get(isArabicUi())
}

@Composable
private fun WaitCard(s: PlayUi, onCheck: () -> Unit, onOpenSettings: () -> Unit) {
    val found = s.found
    when {
        found != null -> {
            val vs = found.opponent?.let { opponentVs(it) } ?: ""
            val result = tr(when (found.outcome) {
                "WIN" -> R.string.session_outcome_win
                "LOSS" -> R.string.session_outcome_loss
                else -> R.string.session_outcome_draw
            })
            val a = s.analysis
            CoachMessage(
                when {
                    a != null && a >= 1f -> tr(R.string.session_found, vs, result) + " " + tr(R.string.session_found_ready)
                    a != null -> tr(R.string.session_found_analysing, vs, result, "${(a * 100).toInt()}%")
                    else -> tr(R.string.session_found, vs, result)
                },
                state = if (a != null && a < 1f) CoachMessageState.Thinking else CoachMessageState.Done, onSanClick = NoSanAction,
            )
            if (found.timeClass != null && found.timeClass != "rapid") {
                Text(tr(R.string.session_other_class, timeClassLabel(found.timeClass)), style = ShahTheme.type.bodySmall, color = ShahTheme.colors.textSecondary)
            }
        }
        s.wait == PlayWait.LOOKING -> CoachMessage(tr(R.string.session_looking), state = CoachMessageState.Thinking, onSanClick = NoSanAction)
        s.wait == PlayWait.NOT_FOUND -> Column {
            CoachMessage(tr(R.string.session_not_found), onSanClick = NoSanAction)
            if (s.hasUsername) ShahButton(tr(R.string.session_check_now), onCheck, variant = ButtonVariant.Secondary)
        }
        s.wait == PlayWait.OFFLINE -> InlineBanner(tr(R.string.session_play_offline), kind = BannerKind.Warning)
        s.wait == PlayWait.PAUSED -> InlineBanner(tr(R.string.session_sync_paused), kind = BannerKind.Warning,
            actionLabel = tr(R.string.session_open_settings), onAction = onOpenSettings)
        else -> Unit
    }
}
