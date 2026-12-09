package io.miro.shah.feature.mastergames

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.agent.CoachAttachment
import io.miro.shah.core.data.learning.MasterGame
import io.miro.shah.core.data.learning.MasterGameMoment
import io.miro.shah.core.data.learning.MasterGameRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MomentVerdict {
    MASTER_MOVE,
    CANDIDATE_ALTERNATIVE,
    OTHER_LEGAL_MOVE,
    REVEALED,
}

data class MomentResolution(
    val verdict: MomentVerdict,
    val triedUci: String? = null,
    val triedSan: String? = null,
    val masterUci: String,
    val masterSan: String,
    val alternativesSan: List<String> = emptyList(),
)

/** Local try-out variation anchored at [anchorPly] on the main game line, enforcing alternating turns (R21). */
data class ExploreBranch(
    val anchorPly: Int,
    val startFen: String,
    val movesUci: List<String> = emptyList(),
    val index: Int = 0,
) {
    val positions: List<Position> by lazy {
        val start = Position.fromFen(startFen)
        listOf(start) + Notation.walk(start, movesUci)
    }
    val sanMoves: List<String> by lazy {
        var p = Position.fromFen(startFen)
        movesUci.map { uci -> p.uciToSan(uci).also { p = p.play(uci) } }
    }
    val position: Position get() = positions[index.coerceIn(0, positions.lastIndex)]
    val lastMove: Move? get() = if (index == 0) null else Move.parse(movesUci[index - 1])
    val outcome: Outcome get() = position.status(positions.take(index + 1).count { it.key == position.key }).outcome
}

sealed interface MasterGameStudyUi {
    data object Loading : MasterGameStudyUi
    data object Missing : MasterGameStudyUi
    data class Ready(
        val game: MasterGame,
        val positions: List<Position>,
        val sanMoves: List<String>,
        val currentPly: Int,
        val orientation: Side,
        val momentResolutions: Map<Int, MomentResolution> = emptyMap(),
        val hintShownForMoments: Set<Int> = emptySet(),
        val studiedMomentPlies: Set<Int> = emptySet(),
        val completed: Boolean = false,
        val explore: ExploreBranch? = null,
        val saveError: Boolean = false,
    ) : MasterGameStudyUi {
        val totalPlies: Int get() = game.totalPlies
        val mainPosition: Position get() = positions[currentPly.coerceIn(0, positions.lastIndex)]
        val activePosition: Position get() = explore?.position ?: mainPosition
        val activeLastMove: Move?
            get() = if (explore != null) explore.lastMove
            else if (currentPly in 1..game.movesUci.size) Move.parse(game.movesUci[currentPly - 1]) else null

        /** Moment whose decision happens at the current board position (`ply - 1 == currentPly`). */
        val decisionMoment: MasterGameMoment?
            get() = if (explore != null) null else game.keyMoments.firstOrNull { it.ply - 1 == currentPly }

        /** Moment whose master move was just played (`ply == currentPly`), so its lesson remains visible. */
        val justPlayedMoment: MasterGameMoment?
            get() = if (explore != null) null else game.keyMoments.firstOrNull { it.ply == currentPly }

        /** Active moment displayed in the coaching card (either awaiting/just-tried decision or just-played). */
        val displayMoment: MasterGameMoment? get() = decisionMoment ?: justPlayedMoment

        val activeResolution: MomentResolution?
            get() = displayMoment?.let { momentResolutions[it.ply] }

        val isAwaitingDecision: Boolean
            get() = decisionMoment != null && momentResolutions[decisionMoment!!.ply] == null

        val hintShown: Boolean
            get() = decisionMoment?.let { it.ply in hintShownForMoments } == true

        /** Strictly enforces R21: board is only interactive on a decision moment or ongoing explore line. */
        val boardInteractive: Boolean
            get() = when {
                explore != null -> explore.outcome == Outcome.ONGOING
                isAwaitingDecision -> true
                else -> false
            }

        /** Next decision position (`moment.ply - 1`) strictly ahead of [currentPly], if any. */
        val nextKeyMomentPly: Int?
            get() = game.keyMoments.firstOrNull { it.ply - 1 > currentPly }?.let { it.ply - 1 }

        val atEnd: Boolean get() = explore == null && currentPly >= totalPlies

        fun momentIndex(moment: MasterGameMoment): Int =
            game.keyMoments.indexOfFirst { it.ply == moment.ply }.coerceAtLeast(0)

        fun masterMoveUci(moment: MasterGameMoment): String = game.movesUci[moment.ply - 1]
        fun masterMoveSan(moment: MasterGameMoment): String = sanMoves[moment.ply - 1]

        /** Candidate moves at [moment] in deterministic sorted SAN order for hints (master + alternatives). */
        fun candidateSans(moment: MasterGameMoment): List<String> {
            val pos = positions[moment.ply - 1]
            val all = (listOf(masterMoveUci(moment)) + moment.alternativesUci).distinct()
            return all.mapNotNull { uci -> runCatching { pos.uciToSan(uci) }.getOrNull() }.sorted()
        }

        /** Legal moves remaining in the main game from [currentPly] for Nadeem context. */
        fun upcomingMainLine(limit: Int = 6): List<String> =
            if (explore != null) emptyList() else game.movesUci.drop(currentPly).take(limit)
    }
}

class MasterGameStudyViewModel(
    private val gameId: String,
    private val port: MasterGamesPort,
) : ViewModel() {

    private val _state = MutableStateFlow<MasterGameStudyUi>(MasterGameStudyUi.Loading)
    val state: StateFlow<MasterGameStudyUi> = _state.asStateFlow()

    private var completedInSession = false

    init {
        load()
    }

    private fun load() {
        val game = port.gameById(gameId)
        if (game == null) {
            _state.value = MasterGameStudyUi.Missing
            return
        }
        val start = Position.fromFen(Position.START_FEN)
        val positions = listOf(start) + Notation.walk(start, game.movesUci)
        val sanMoves = buildList(game.movesUci.size) {
            var p = start
            for (uci in game.movesUci) {
                add(p.uciToSan(uci))
                p = p.play(uci)
            }
        }
        viewModelScope.launch {
            val saved = try {
                port.state().progressMap()[gameId]
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            completedInSession = saved?.completed == true
            val resumePly = if (saved != null && saved.inProgress && saved.lastPly in 1 until game.totalPlies) {
                saved.lastPly
            } else {
                0
            }
            _state.value = MasterGameStudyUi.Ready(
                game = game,
                positions = positions,
                sanMoves = sanMoves,
                currentPly = resumePly,
                orientation = game.focusSide,
                studiedMomentPlies = saved?.studiedMomentPlies.orEmpty(),
                completed = saved?.completed == true,
            )
        }
    }

    fun flipBoard() {
        updateReady { it.copy(orientation = it.orientation.opposite) }
    }

    fun goToPly(ply: Int) {
        val s = currentReady() ?: return
        val clamped = ply.coerceIn(0, s.totalPlies)
        if (s.explore == null && clamped == s.currentPly) return
        _state.value = s.copy(currentPly = clamped, explore = null)
        persistStep(clamped, s.totalPlies)
    }

    fun toStart() = goToPly(0)

    fun prev() {
        val s = currentReady() ?: return
        if (s.explore != null) {
            exploreBack()
        } else {
            goToPly(s.currentPly - 1)
        }
    }

    fun next() {
        val s = currentReady() ?: return
        if (s.explore != null) {
            exploreForward()
        } else {
            goToPly(s.currentPly + 1)
        }
    }

    fun toEnd() {
        val s = currentReady() ?: return
        goToPly(s.totalPlies)
    }

    fun jumpToNextKeyMoment() {
        val s = currentReady() ?: return
        val target = s.nextKeyMomentPly ?: return
        goToPly(target)
    }

    /**
     * Handles a move attempted on the board.
     * Enforces R21 strictly: only a legal move by [Position.sideToMove] is accepted — never the wrong colour
     * and never two consecutive moves by the same colour.
     */
    fun onBoardMove(uci: String): Boolean {
        val s = currentReady() ?: return false
        if (s.explore != null) return playExploreMove(uci)

        val moment = s.decisionMoment ?: return false
        if (s.momentResolutions[moment.ply] != null) return false

        val pos = s.mainPosition
        val parsed = Move.parse(uci) ?: return false
        // R21 strict side-to-move guard.
        if (pos[parsed.from]?.side != pos.sideToMove) return false
        if (!pos.isLegal(parsed)) return false

        val triedSan = pos.uciToSan(uci)
        val masterUci = s.masterMoveUci(moment)
        val masterSan = s.masterMoveSan(moment)
        val alternativesSan = moment.alternativesUci.mapNotNull { alt ->
            runCatching { pos.uciToSan(alt) }.getOrNull()
        }

        val verdict = when {
            uci == masterUci -> MomentVerdict.MASTER_MOVE
            uci in moment.alternativesUci -> MomentVerdict.CANDIDATE_ALTERNATIVE
            else -> MomentVerdict.OTHER_LEGAL_MOVE
        }

        val resolution = MomentResolution(
            verdict = verdict,
            triedUci = uci,
            triedSan = triedSan,
            masterUci = masterUci,
            masterSan = masterSan,
            alternativesSan = alternativesSan,
        )

        val nextPly = if (verdict == MomentVerdict.MASTER_MOVE) moment.ply else s.currentPly
        val nextStudied = s.studiedMomentPlies + moment.ply
        _state.value = s.copy(
            currentPly = nextPly,
            momentResolutions = s.momentResolutions + (moment.ply to resolution),
            studiedMomentPlies = nextStudied,
        )
        persistProgress(lastPly = nextPly, studiedMomentPly = moment.ply)
        if (nextPly >= s.totalPlies) maybeMarkCompleted()
        return true
    }

    fun requestHint() {
        val s = currentReady() ?: return
        val moment = s.decisionMoment ?: return
        if (moment.ply in s.hintShownForMoments) return
        _state.value = s.copy(hintShownForMoments = s.hintShownForMoments + moment.ply)
    }

    fun revealMasterMove() {
        val s = currentReady() ?: return
        val moment = s.decisionMoment ?: return
        val pos = s.mainPosition
        val masterUci = s.masterMoveUci(moment)
        val masterSan = s.masterMoveSan(moment)
        val alternativesSan = moment.alternativesUci.mapNotNull { alt ->
            runCatching { pos.uciToSan(alt) }.getOrNull()
        }
        val resolution = MomentResolution(
            verdict = MomentVerdict.REVEALED,
            masterUci = masterUci,
            masterSan = masterSan,
            alternativesSan = alternativesSan,
        )
        val nextPly = moment.ply
        _state.value = s.copy(
            currentPly = nextPly,
            momentResolutions = s.momentResolutions + (moment.ply to resolution),
            studiedMomentPlies = s.studiedMomentPlies + moment.ply,
        )
        persistProgress(lastPly = nextPly, studiedMomentPly = moment.ply)
        if (nextPly >= s.totalPlies) maybeMarkCompleted()
    }

    /** Steps onto the master's move after trying a different move at a decision moment. */
    fun playMasterMoveOnBoard() {
        val s = currentReady() ?: return
        val moment = s.decisionMoment ?: return
        val nextPly = moment.ply
        _state.value = s.copy(currentPly = nextPly)
        persistStep(nextPly, s.totalPlies)
    }

    fun retryMoment() {
        val s = currentReady() ?: return
        val moment = s.decisionMoment ?: s.justPlayedMoment ?: return
        _state.value = s.copy(
            currentPly = moment.ply - 1,
            momentResolutions = s.momentResolutions - moment.ply,
            explore = null,
        )
    }

    fun enterExplore(seedMoveUci: String? = null) {
        val s = currentReady() ?: return
        val basePos = s.mainPosition
        val initial = ExploreBranch(anchorPly = s.currentPly, startFen = basePos.fen)
        val seeded = if (seedMoveUci != null) {
            val move = Move.parse(seedMoveUci)
            if (move != null && basePos[move.from]?.side == basePos.sideToMove && basePos.isLegal(move)) {
                initial.copy(movesUci = listOf(seedMoveUci), index = 1)
            } else {
                initial
            }
        } else {
            initial
        }
        _state.value = s.copy(explore = seeded)
    }

    fun playExploreMove(uci: String): Boolean {
        val s = currentReady() ?: return false
        val branch = s.explore ?: return false
        if (branch.outcome != Outcome.ONGOING) return false
        val pos = branch.position
        val parsed = Move.parse(uci) ?: return false
        // R21 strict alternating-turn enforcement inside explore branch.
        if (pos[parsed.from]?.side != pos.sideToMove) return false
        if (!pos.isLegal(parsed)) return false
        val nextMoves = branch.movesUci.take(branch.index) + uci
        _state.value = s.copy(explore = branch.copy(movesUci = nextMoves, index = nextMoves.size))
        return true
    }

    fun exploreGoTo(index: Int) {
        val s = currentReady() ?: return
        val branch = s.explore ?: return
        val clamped = index.coerceIn(0, branch.movesUci.size)
        _state.value = s.copy(explore = branch.copy(index = clamped))
    }

    fun exploreBack() {
        val branch = currentReady()?.explore ?: return
        exploreGoTo(branch.index - 1)
    }

    fun exploreForward() {
        val branch = currentReady()?.explore ?: return
        exploreGoTo(branch.index + 1)
    }

    fun exitExplore() {
        val s = currentReady() ?: return
        val anchor = s.explore?.anchorPly ?: return
        _state.value = s.copy(currentPly = anchor.coerceIn(0, s.totalPlies), explore = null)
    }

    fun markCompletedExplicit() {
        val s = currentReady() ?: return
        completedInSession = true
        _state.value = s.copy(completed = true)
        viewModelScope.launch {
            try {
                port.markCompleted(gameId)
                updateReady { it.copy(completed = true, saveError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateReady { it.copy(saveError = true) }
            }
        }
    }

    /** Context attachment for inline [io.miro.shah.feature.coach.InlineCoach] (R20: answers in-place). */
    fun coachAttachment(label: String): CoachAttachment? {
        val s = currentReady() ?: return null
        val moment = s.displayMoment
        val relevantMove = when {
            s.explore != null -> s.explore.movesUci.getOrNull(s.explore.index - 1)
            moment != null && !s.isAwaitingDecision -> s.masterMoveUci(moment)
            s.currentPly in 1..s.game.movesUci.size -> s.game.movesUci[s.currentPly - 1]
            else -> null
        }
        return CoachAttachment(
            fen = s.activePosition.fen,
            gameId = null,
            ply = if (s.explore != null) s.explore.anchorPly + s.explore.index else s.currentPly,
            label = label,
            studentSide = s.game.focusSide,
            moveUci = relevantMove,
            line = s.upcomingMainLine(),
        )
    }

    private fun persistStep(ply: Int, totalPlies: Int) {
        if (ply > 0) persistProgress(lastPly = ply, studiedMomentPly = null)
        if (ply >= totalPlies) maybeMarkCompleted()
    }

    private fun persistProgress(lastPly: Int, studiedMomentPly: Int?) {
        viewModelScope.launch {
            try {
                port.recordProgress(gameId, lastPly = lastPly, studiedMomentPly = studiedMomentPly)
                updateReady { it.copy(saveError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateReady { it.copy(saveError = true) }
            }
        }
    }

    private fun maybeMarkCompleted() {
        if (completedInSession) return
        completedInSession = true
        updateReady { it.copy(completed = true) }
        viewModelScope.launch {
            try {
                port.markCompleted(gameId)
                updateReady { it.copy(completed = true, saveError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateReady { it.copy(saveError = true) }
            }
        }
    }

    private fun currentReady(): MasterGameStudyUi.Ready? = _state.value as? MasterGameStudyUi.Ready

    private fun updateReady(block: (MasterGameStudyUi.Ready) -> MasterGameStudyUi.Ready) {
        _state.update { current -> if (current is MasterGameStudyUi.Ready) block(current) else current }
    }

    companion object {
        fun factory(gameId: String, repo: MasterGameRepository): ViewModelProvider.Factory = viewModelFactory {
            initializer { MasterGameStudyViewModel(gameId, RepoMasterGamesPort(repo)) }
        }
    }
}