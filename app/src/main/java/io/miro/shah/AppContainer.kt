package io.miro.shah

import android.content.Context
import android.content.res.Resources
import io.miro.shah.coach.ChessComDailyGames
import io.miro.shah.coach.AutoReportStore
import io.miro.shah.coach.AutoReports
import io.miro.shah.coach.CoachWiring
import io.miro.shah.core.coach.trust.CoachDiagnostics
import io.miro.shah.core.coach.trust.TrustStore
import io.miro.shah.core.coach.trust.UsageGuard
import io.miro.shah.core.coach.trust.UsageLedger
import io.miro.shah.settings.SharedPrefsTrustStore
import io.miro.shah.sound.BoardSounds
import io.miro.shah.voice.AndroidNadeemSpeaker
import io.miro.shah.voice.NadeemSpeaker
import io.miro.shah.core.coach.Coach
import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.llm.ConnectionTester
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.ports.CoachPorts
import io.miro.shah.core.coach.security.AndroidKeystoreSecrets
import io.miro.shah.core.coach.security.SecretStore
import io.miro.shah.core.data.ShahData
import io.miro.shah.core.data.analysis.AnalysisScheduler
import io.miro.shah.core.data.sync.SyncScheduler
import io.miro.shah.core.engine.Engine
import io.miro.shah.core.engine.android.Stockfish
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.lichess.OpeningExplorerClient
import io.miro.shah.core.update.UpdateController
import io.miro.shah.security.AndroidKeystoreTokens
import io.miro.shah.security.TokenStore
import io.miro.shah.settings.CoachSettingsStore
import io.miro.shah.settings.PauseMirror
import io.miro.shah.settings.SettingsStore
import io.miro.shah.settings.SharedPrefsBackend
import io.miro.shah.update.AppUpdates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.miro.shah.feature.progress.ProgressSource
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * The single app-wide object graph (no DI framework), created once by [ShahApplication]. Everything heavy is lazy:
 * the database, the engine process, the Keystore and the HTTP clients start on first use, so app start stays cheap.
 *
 * Feature screens receive what they need from here as parameters (see NOTES-shell.md "Container API").
 */
class AppContainer(context: Context) {
    val app: Context = context.applicationContext

    /** Long-lived work that must outlive a screen (import, sync, applying settings). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ---- settings (plain prefs, backed up) ------------------------------------------------------------------
    private val prefs = SharedPrefsBackend.create(app)
    val settings = SettingsStore(prefs)
    val coachSettings = CoachSettingsStore(prefs)

    // ---- data, engine, sources ---------------------------------------------------------------------------
    val data: ShahData by lazy { ShahData.get(app) }

    /** The one Stockfish of the app (its own `:stockfish` process). */
    val engine: Engine by lazy { Stockfish.engine(app) }
    /** The course ladder and lessons bundled in assets/courses. */
    val courses: io.miro.shah.feature.learn.CourseRepository by lazy {
        io.miro.shah.feature.learn.CourseRepository(io.miro.shah.feature.learn.AssetCourseSource(app.assets))
    }
    val repertoire by lazy { io.miro.shah.core.data.learning.RepertoireRepository(data.db, data.reviews::retention) }
    val progress by lazy { ProgressSource(data, courses, app) }
    val chessCom: ChessComClient get() = data.chessCom
    val explorer: OpeningExplorerClient by lazy { OpeningExplorerClient(data.http, tokenProvider = { tokens.get(TokenStore.LICHESS) }) }
    val chessComDaily: ChessComDailyGames by lazy { ChessComDailyGames() }

    // ---- secrets (Keystore-encrypted, excluded from backup) ----------------------------------------------
    val aiKeys: SecretStore by lazy { AndroidKeystoreSecrets.create(app) }
    val tokens: TokenStore by lazy { AndroidKeystoreTokens.create(app) }

    // ---- coach ----------------------------------------------------------------------------------------------
    /** Usage meter, spending limits and call diagnostics (M19, M24): one private file, not backed up. */
    val trustStore: TrustStore = SharedPrefsTrustStore.create(app)
    val usageLedger = UsageLedger(trustStore)
    val usageGuard = UsageGuard(usageLedger) { coachSettings.current.limits }
    val diagnostics = CoachDiagnostics(trustStore)

    val llmClients: LlmClientFactory by lazy { LlmClientFactory(aiKeys, guard = usageGuard, diagnostics = diagnostics) }
    internal val debugCourseClient = MutableStateFlow<LlmClient?>(null)
    val connectionTester = ConnectionTester()
    val coachPorts: CoachPorts by lazy {
        CoachWiring.ports(CoachWiring.inputs(data, engine, explorer, { tokens.get(TokenStore.LICHESS) != null }, chessComDaily,
            explorerPaused = { settings.current.lichessPaused }, progress = { progress.forCoach(languageTag()) }))
    }

    /** S2 settings with the answer language following the app language. Read per question by [coach]. */
    fun effectiveCoachSettings(): CoachSettings = coachSettings.current.copy(language = coachLanguage())

    val coach: Coach by lazy { Coach(settings = ::effectiveCoachSettings, clients = llmClients, ports = coachPorts) }

    /** M12 automatic AI report after analysis (off unless the user switched it on and allowed game history). */
    val autoReports: AutoReports by lazy {
        AutoReports(appScope, { data }, { coach }, ::effectiveCoachSettings, coachSettings.settings, usageGuard, AutoReportStore(trustStore))
    }

    // ---- board sounds (O1) ------------------------------------------------------------------------------------
    val boardSounds = BoardSounds()

    /** Android TTS is lazy inside the adapter, so creating this property is cheap at app start. */
    val voice: NadeemSpeaker by lazy { AndroidNadeemSpeaker(app) }

    // ---- updates --------------------------------------------------------------------------------------------
    val updater: UpdateController by lazy { AppUpdates.controller(app) }

    /** "ar" or "en": the UI language right now. */
    fun languageTag(): String = settings.current.language.tag
        ?: Resources.getSystem().configuration.locales[0].language.let { if (it == "ar") "ar" else "en" }

    private fun coachLanguage() = if (languageTag() == "ar") CoachLanguage.AR else CoachLanguage.EN

    /** O3/S1 consent: background analysis only with the user's OK (WorkManager: battery not low ⇒ charging or OK). */
    fun applyBackgroundAnalysis(enabled: Boolean) {
        if (enabled) AnalysisScheduler.schedulePeriodic(app) else AnalysisScheduler.cancelAll(app)
        // Workers (sync → analysis of new games, E7) read the consent from the database.
        appScope.launch { runCatching { data.account.setBackgroundAnalysisAllowed(enabled) } }
    }

    /** D3: hourly Chess.com sync while an account is linked and automatic sync is on; cancelled otherwise. */
    fun applySync() {
        appScope.launch { runCatching { SyncScheduler.apply(app, data.db, data.account.autoSync()) } }
    }

    /** Links of the user's Chess.com Daily games still being played (fair play for imports); empty when unknown. */
    suspend fun ongoingChessComLinks(): Set<String> =
        ongoingChessCom()?.mapNotNull { it.url?.trim()?.lowercase() }?.toSet().orEmpty()

    /** Positions (FEN) of the user's Chess.com Daily games still being played (fair play for the C9 board). */
    suspend fun ongoingChessComFens(): List<String> = ongoingChessCom()?.mapNotNull { it.fen }.orEmpty()

    private suspend fun ongoingChessCom() = runCatching {
        data.account.username()?.let { chessComDaily.ongoing(it) }
    }.getOrNull()

    /** S1 Data: whether Shah adds its own evals beside classification-only chesskey imports. */
    fun applyReanalyseImported(enabled: Boolean) {
        appScope.launch { data.account.setUpgradeImported(enabled) }
    }

    /** Called once from [ShahApplication.onCreate]: re-applies stored choices that live outside our prefs. */
    internal fun onAppStart() {
        updater.onAppStart()
        io.miro.shah.settings.ReminderScheduler.onAppStart(app as android.app.Application) // v0.2: keep the daily study-reminder alarm armed
        if (settings.current.onboardingDone && coachSettings.current.autoReport) runCatching { autoReports.start() }
        if (settings.current.onboardingDone && settings.current.backgroundAnalysis) {
            appScope.launch { runCatching { applyBackgroundAnalysis(true) } }
        } else {
            appScope.launch { runCatching { data.account.setBackgroundAnalysisAllowed(false) } }
        }
        // S1: the Chess.com pause is mirrored to the database, where ChessComSync (the single guard) and the worker read it.
        appScope.launch {
            runCatching {
                PauseMirror(write = { data.account.setSyncPaused(it) }, applied = { SyncScheduler.apply(app, data.db, data.account.autoSync()) })
                    .collect(settings.prefs.map { it.chessComPaused })
            }
        }
        // Wave 11 (D9): the player model is rebuilt after each newly analysed game only; bring it in line with the
        // games already here (older installs, restores, a changed time-class choice).
        if (settings.current.onboardingDone) appScope.launch { runCatching { data.playerModel.rebuildIfStale() } }
        if (settings.current.onboardingDone) {
            // D3: keep the hourly sync scheduled and sync on open (at most every 10 minutes).
            appScope.launch {
                runCatching {
                    data.account.setSyncPaused(settings.current.chessComPaused) // before anything can read it
                    val auto = data.account.autoSync()
                    SyncScheduler.apply(app, data.db, auto)
                    SyncScheduler.onAppOpen(app, data.db, auto)
                }
            }
        }
    }

    companion object {
        fun from(context: Context): AppContainer = (context.applicationContext as ShahApplication).container
    }
}
