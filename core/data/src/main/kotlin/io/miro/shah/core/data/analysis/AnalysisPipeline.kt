package io.miro.shah.core.data.analysis

import io.miro.shah.core.data.db.transaction
import io.miro.shah.core.analysis.AnalysisOptions
import io.miro.shah.core.analysis.EngineEval
import io.miro.shah.core.analysis.Fact
import io.miro.shah.core.analysis.GameAnalysis
import io.miro.shah.core.analysis.GameAnalyzer
import io.miro.shah.core.analysis.MoveAnalysis
import io.miro.shah.core.analysis.Score
import io.miro.shah.core.chess.Game
import io.miro.shah.core.chess.GameResult
import io.miro.shah.core.chess.Outcome
import io.miro.shah.core.chess.Pgn
import io.miro.shah.core.chess.PgnReadResult
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.data.Keys
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisJobEntity
import io.miro.shah.core.data.db.AnalysisSource
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.JobStatus
import io.miro.shah.core.data.db.MomentEntity
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PositionEvalEntity
import io.miro.shah.core.data.db.ShahDatabase
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What happened to one game. */
enum class GameAnalysisOutcome { ANALYSED, ALREADY_ANALYSED, SKIPPED, FAILED }

data class PipelineRunReport(val analysed: Int, val skipped: Int, val failed: Int, val remaining: Int, val error: String?)

/**
 * Shah's background analysis: for finished games without a Shah analysis, searches every position with the
 * engine, runs `GameAnalyzer`, and stores evals, best moves, lines, facts and key moments with
 * `source = shah-engine`. Imported chesskey labels are never modified: Shah's rows are added beside them.
 *
 * Resumable per position: every search is stored in `position_evals` as soon as it finishes, so a stopped worker
 * continues where it stopped (with the same engine identity). Progress per game is the `analysis_jobs` row
 * ([observeJob], [observeJobs]). An unfinished game (`*`, or a PGN that does not end the game) is never analysed.
 */
class AnalysisPipeline(
    private val db: ShahDatabase,
    private val evaluator: PositionEvaluator,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAttempts: Int = 3,
    /**
     * Called once after a game was analysed and stored (v0.2: `LearningLoop.onGameAnalysed`, "did it repeat?").
     * Runs outside the pipeline lock; a failure here is swallowed — it never fails the analysis.
     */
    private val onAnalysed: (suspend (gameKey: String) -> Unit)? = null,
) {
    companion object {
        const val CLASSIFIER = "shah-class-1"
        internal val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
        private val lock = Mutex()
    }

    fun observeJob(gameKey: String): Flow<AnalysisJobEntity?> = db.jobs().observe(gameKey)
    fun observeJobs(): Flow<List<AnalysisJobEntity>> = db.jobs().observeAll()

    suspend fun upgradeImported(): Boolean = db.sync().get(Keys.KV_UPGRADE_IMPORTED)?.toBooleanStrictOrNull() ?: true

    /** The background queue: studied games and completed Shah practice games (see `GameDao.needingAnalysis`). */
    suspend fun pending(limit: Int = 1000): List<GameEntity> =
        db.games().needingAnalysis(
            upgradeImported(), maxAttempts, limit,
            io.miro.shah.core.data.library.TimeClasses.parse(db.sync().get(Keys.KV_TIME_CLASSES)).toList(),
        )

    /**
     * Analyses pending games, newest synced games first, until none is left, [maxGames] are done or [budgetMs] is
     * spent (checked between games; cancel the coroutine to stop mid-game — progress is kept). Stops at the first
     * engine failure (the next run retries; a game is given up after [maxAttempts] failures).
     */
    suspend fun runPending(maxGames: Int = Int.MAX_VALUE, budgetMs: Long? = null): PipelineRunReport {
        val start = clock()
        db.jobs().requeueRunning()
        var analysed = 0; var skipped = 0; var failed = 0
        var error: String? = null
        while (analysed + skipped < maxGames) {
            if (budgetMs != null && clock() - start >= budgetMs) break
            val next = pending(1).firstOrNull() ?: break
            when (analyzeGame(next.key)) {
                GameAnalysisOutcome.ANALYSED -> analysed++
                GameAnalysisOutcome.ALREADY_ANALYSED, GameAnalysisOutcome.SKIPPED -> skipped++
                GameAnalysisOutcome.FAILED -> {
                    failed++
                    error = db.jobs().get(next.key)?.error
                    break
                }
            }
        }
        return PipelineRunReport(analysed, skipped, failed, pending().size, error)
    }

    suspend fun analyzeGame(gameKey: String): GameAnalysisOutcome {
        val outcome = lock.withLock { withContext(Dispatchers.IO) { analyzeLocked(gameKey) } }
        if (outcome == GameAnalysisOutcome.ANALYSED && onAnalysed != null) {
            try {
                onAnalysed.invoke(gameKey)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The learning memory catches up at the next analysed game (rebuild is idempotent).
            }
        }
        return outcome
    }

    private suspend fun analyzeLocked(gameKey: String): GameAnalysisOutcome {
        val game = db.games().get(gameKey) ?: return GameAnalysisOutcome.SKIPPED
        if (db.analyses().get(gameKey, AnalysisSource.SHAH_ENGINE) != null) return GameAnalysisOutcome.ALREADY_ANALYSED
        val prevJob = db.jobs().get(gameKey)
        fun job(status: String, done: Int, total: Int, error: String? = null) =
            AnalysisJobEntity(gameKey, status, done, total, (prevJob?.attempts ?: 0) + if (status == JobStatus.RUNNING) 1 else 0, error, clock())

        val parsed = parse(game)
        if (parsed is Parsed.Refused) {
            db.jobs().upsert(job(JobStatus.SKIPPED, 0, 0, parsed.reason).copy(attempts = prevJob?.attempts ?: 0))
            return GameAnalysisOutcome.SKIPPED
        }
        val g = (parsed as Parsed.Ok).game
        val positions = g.positions()
        val total = positions.size
        try {
            val engineKey = evaluator.identity()
            val cached = db.jobs().evals(gameKey, engineKey).associateBy { it.idx }
            var running = job(JobStatus.RUNNING, cached.size, total)
            db.jobs().upsert(running)
            val seen = HashMap<String, Int>()
            val evals = ArrayList<EngineEval?>(total)
            for ((idx, pos) in positions.withIndex()) {
                currentCoroutineContext().ensureActive()
                val reps = (seen[pos.key] ?: 0) + 1
                seen[pos.key] = reps
                val hit = cached[idx]
                if (hit != null) {
                    evals += hit.evalJson?.let { json.decodeFromString(EngineEval.serializer(), it) }
                    continue
                }
                val terminal = Rules.status(pos, reps).outcome != Outcome.ONGOING
                val eval = if (terminal) null else evaluator.evaluate(pos.fen)
                db.jobs().putEval(PositionEvalEntity(gameKey, idx, engineKey, eval?.let { json.encodeToString(EngineEval.serializer(), it) }, clock()))
                evals += eval
                running = running.copy(positionsDone = running.positionsDone + 1, updatedAt = clock())
                db.jobs().upsert(running)
            }
            val mySide = when (game.myColor) { "white" -> Side.WHITE; "black" -> Side.BLACK; else -> null }
            val analysis = GameAnalyzer.analyze(g, evals, AnalysisOptions(momentsFor = mySide, momentLimit = 3))
            store(game, g, analysis, evals, engineKey, mySide)
            db.jobs().upsert(running.copy(status = JobStatus.DONE, positionsDone = total, error = null, updatedAt = clock()))
            return GameAnalysisOutcome.ANALYSED
        } catch (e: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                // A stopped run is not a failed attempt: the cached searches are kept and the game is queued again.
                db.jobs().get(gameKey)?.let { db.jobs().upsert(it.copy(status = JobStatus.QUEUED, attempts = prevJob?.attempts ?: 0, updatedAt = clock())) }
            }
            throw e
        } catch (e: Exception) {
            val current = db.jobs().get(gameKey)
            db.jobs().upsert(
                (current ?: job(JobStatus.FAILED, 0, total)).copy(status = JobStatus.FAILED, error = "${e::class.simpleName}: ${e.message}".take(300), updatedAt = clock()),
            )
            return GameAnalysisOutcome.FAILED
        }
    }

    private sealed interface Parsed {
        data class Ok(val game: Game) : Parsed
        data class Refused(val reason: String) : Parsed
    }

    /** Hard rule 2: only finished games. The PGN must parse without `allowUnfinished` and carry a real result. */
    private fun parse(game: GameEntity): Parsed {
        val pgn = game.pgn ?: return Parsed.Refused("no PGN")
        if (game.result !in setOf("1-0", "0-1", "1/2-1/2")) return Parsed.Refused("game not finished")
        return when (val r = Pgn.read(pgn, allowUnfinished = false).firstOrNull()) {
            is PgnReadResult.Ok -> if (r.game.result == GameResult.UNFINISHED) Parsed.Refused("game not finished")
                else if (r.game.plyCount == 0) Parsed.Refused("no moves") else Parsed.Ok(r.game)
            is PgnReadResult.Failed -> Parsed.Refused("PGN refused: ${r.code}")
            null -> Parsed.Refused("PGN empty")
        }
    }

    private suspend fun store(game: GameEntity, g: Game, a: GameAnalysis, evals: List<EngineEval?>, engineKey: String, mySide: Side?) {
        val now = clock()
        val engineName = engineKey.substringBefore(';')
        val depth = engineKey.split(';').firstOrNull { it.startsWith("d") && it.drop(1).all(Char::isDigit) }?.drop(1)?.toIntOrNull()
        val multiPv = engineKey.split(';').firstOrNull { it.startsWith("mpv") }?.drop(3)?.toIntOrNull()
        val ownerAcc = mySide?.let { a.accuracy[it] }
        val oppAcc = mySide?.let { a.accuracy[it.opposite] }
        val fresh = AnalysisEntity(
            gameKey = game.key, source = AnalysisSource.SHAH_ENGINE, level = "full", status = AnalysisStatus.READY,
            engineId = engineKey, engineName = engineName.substringBefore(' ').ifEmpty { null },
            engineVersion = engineName.substringAfter(' ', "").ifEmpty { null }, engineDevice = "phone",
            depth = depth, multiPv = multiPv, classifier = CLASSIFIER,
            accuracyVersion = io.miro.shah.core.analysis.Accuracy.MODEL_VERSION,
            accuracyWhite = a.accuracy[Side.WHITE], accuracyBlack = a.accuracy[Side.BLACK], accuracyOwner = ownerAcc,
            phaseAccuracyJson = phaseJson(a), winGraphJson = json.encodeToString(ListSerializer(Double.serializer().nullable), a.winGraph),
            createdAt = now,
        )
        db.transaction {
            val others = db.analyses().forGame(game.key)
            // E8: a Shah row already stored (a concurrent run) is never replaced by an equal or weaker one.
            val previous = others.firstOrNull { it.source == AnalysisSource.SHAH_ENGINE }
            if (previous != null) {
                if (!EvidenceRank.mayReplace(EvidenceRank.of(previous), EvidenceRank.of(fresh))) return@transaction
                db.analyses().delete(previous.id)
            }
            // E8: the game's headline accuracy follows the strongest evidence; a deeper imported review keeps its number.
            val strongerElsewhere = others.any { it.source != AnalysisSource.SHAH_ENGINE && EvidenceRank.of(it) >= EvidenceRank.of(fresh) && it.status == AnalysisStatus.READY }
            val id = db.analyses().insert(fresh)
            db.analyses().insertMoves(a.moves.map { moveRow(id, game, it, evals.getOrNull(it.ply - 1), mySide) })
            val byPly = a.moves.associateBy { it.ply }
            db.analyses().insertMoments(a.keyMoments.map { k ->
                val m = byPly[k.ply]
                val best = m?.engine?.best
                MomentEntity(
                    analysisId = id, gameKey = game.key, source = AnalysisSource.SHAH_ENGINE, ply = k.ply,
                    side = k.side.name.lowercase(), kind = k.kind.name, origin = "key-moment", moveClass = k.moveClass?.name,
                    loss = k.loss, explained = k.explained, priority = k.priority,
                    themes = m?.themes?.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.name },
                    factsJson = k.facts.takeIf { it.isNotEmpty() }?.let { json.encodeToString(ListSerializer(Fact.serializer()), it) },
                    fen = m?.fenBefore, playedUci = m?.uci, bestUci = best?.uci?.firstOrNull(),
                    solutions = best?.uci?.firstOrNull(), line = best?.uci?.joinToString(" "),
                )
            })
            val current = db.games().get(game.key) ?: game
            val useShah = ownerAcc != null && !strongerElsewhere
            db.games().update(
                current.copy(
                    plies = current.plies ?: g.plyCount,
                    myAccuracy = if (useShah) ownerAcc else current.myAccuracy,
                    opponentAccuracy = if (useShah) oppAcc else current.opponentAccuracy,
                    accuracySource = if (useShah) AnalysisSource.SHAH_ENGINE else current.accuracySource,
                    updatedAt = now,
                ),
            )
            db.jobs().deleteEvals(game.key)
        }
    }

    private fun moveRow(id: Long, game: GameEntity, m: MoveAnalysis, parentEval: EngineEval?, mySide: Side?): MoveEntity {
        val e = m.engine
        return MoveEntity(
            analysisId = id, ply = m.ply, gameKey = game.key, source = AnalysisSource.SHAH_ENGINE,
            side = m.side.name.lowercase(), owner = mySide != null && m.side == mySide,
            uci = m.uci, san = m.san, fenBefore = m.fenBefore,
            classification = m.moveClass?.name,
            state = when { m.forced -> "FORCED"; m.moveClass != null -> "VERIFIED"; else -> null },
            evalBeforeCp = (e?.bestScore as? Score.Cp)?.white, evalBeforeMate = (e?.bestScore as? Score.Mate)?.white,
            evalAfterCp = (e?.playedScore as? Score.Cp)?.white, evalAfterMate = (e?.playedScore as? Score.Mate)?.white,
            winBefore = m.winBest, winAfter = m.winPlayed, loss = m.loss, accuracy = m.accuracy,
            bestUci = e?.best?.uci?.firstOrNull() ?: parentEval?.best?.firstMove,
            pv = e?.best?.uci?.joinToString(" ") ?: parentEval?.best?.pv?.joinToString(" "),
            playedRank = parentEval?.lineFor(m.uci)?.multiPv, depth = parentEval?.depth?.takeIf { it > 0 },
            phase = m.phase.name, themes = m.themes.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.name },
            clockMsAfter = m.clockMs, spentMs = m.spentMs,
            // The engine fact (best line + the strongest reply, both replayed) is kept with the verified facts so the
            // coach can walk the punishment line of any move later without a new search.
            factsJson = (m.facts + listOfNotNull(m.engine)).takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(ListSerializer(Fact.serializer()), it) },
        )
    }

    private fun phaseJson(a: GameAnalysis): String = JsonObject(
        a.phaseAccuracy.entries.associate { (side, phases) ->
            side.name to JsonObject(phases.entries.associate { (p, v) -> p.name to (v?.let(::JsonPrimitive) ?: JsonNull) })
        },
    ).toString()
}
