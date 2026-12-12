package io.miro.shah.core.data

import android.content.Context
import io.miro.shah.core.data.analysis.AnalysisPipeline
import io.miro.shah.core.data.analysis.AnalysisSettings
import io.miro.shah.core.data.analysis.EnginePositionEvaluator
import io.miro.shah.core.data.analysis.PositionEvaluator
import io.miro.shah.core.data.db.ShahDatabase
import io.miro.shah.core.data.importer.BundleImporter
import io.miro.shah.core.data.puzzles.PuzzleRepository
import io.miro.shah.core.data.sync.ChessComSync
import io.miro.shah.core.engine.android.Stockfish
import io.miro.shah.core.sources.chesscom.ChessComClient
import io.miro.shah.core.sources.http.SourceHttpClient
import io.miro.shah.core.sources.puzzles.PuzzleAsset
import java.io.InputStream

/**
 * The data layer, wired by hand (no DI framework). One instance per process: use [get] from the app and from
 * workers; [create] builds an independent graph (tests, previews).
 *
 * ```
 * val data = ShahData.get(context)
 * data.games.observeGameList()            // My games
 * data.profile.observeTodayMoments()      // Today
 * data.importer.importUri(context, uri)   // O3
 * data.sync.sync()                        // ⟳
 * ```
 */
class ShahData(
    val db: ShahDatabase,
    val http: SourceHttpClient,
    val chessCom: ChessComClient,
    private val puzzleAsset: () -> InputStream?,
    private val evaluatorFactory: () -> PositionEvaluator,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Where original PGN files are kept byte-for-byte (C8); null = not kept (tests). */
    private val originalsDir: () -> java.io.File? = { null },
    /** Time zone of the learning day (FSRS day counting, 04:00 boundary) (the phone's zone in the app). */
    private val zone: () -> java.time.ZoneId = { java.time.ZoneId.systemDefault() },
) {
    val importer: BundleImporter by lazy { BundleImporter(db, clock) }
    val sync: ChessComSync by lazy { ChessComSync(db, chessCom, clock) }
    val games: GameRepository by lazy { GameRepository(db) }
    val profile: ProfileRepository by lazy { ProfileRepository(db, clock) }
    val account: AccountRepository by lazy { AccountRepository(db, chessCom) }
    val imports: ImportHistory by lazy { ImportHistory(db) }
    val puzzles: PuzzleRepository by lazy { PuzzleRepository(db, puzzleAsset, clock) }
    /** PGN file/paste import (C2–C8, F18). */
    val pgnImporter: io.miro.shah.core.data.library.PgnImporter by lazy { io.miro.shah.core.data.library.PgnImporter(db, originalsDir, clock) }

    // ---- v0.2 learning memory (schema v3, see NOTES-memory-core.md) ----
    /** Spaced repetition (FSRS v5) over review cards. */
    val reviews: io.miro.shah.core.data.learning.ReviewRepository by lazy { io.miro.shah.core.data.learning.ReviewRepository(db, clock, zone) }
    /** The persisted player model (patterns, facts, mastery). */
    val playerModel: io.miro.shah.core.data.learning.PlayerModelRepository by lazy { io.miro.shah.core.data.learning.PlayerModelRepository(db, clock) }
    /** Backup/restore of the learning history ("shah.learning/v1"). */
    val learningBackup: io.miro.shah.core.data.learning.LearningBackup by lazy { io.miro.shah.core.data.learning.LearningBackup(db, clock) }
    /** Hide / show a pattern (M3) and the thresholds the memory UI must share ([io.miro.shah.core.data.learning.MemoryRules]). */
    val memory: io.miro.shah.core.data.learning.MemoryControls by lazy { io.miro.shah.core.data.learning.MemoryControls(db, clock) }
    /** Course lessons: where he is and what he finished (travels in the learning backup). */
    val lessons: io.miro.shah.core.data.learning.LessonProgressRepository by lazy { io.miro.shah.core.data.learning.LessonProgressRepository(db, clock) }
    /** Recurring-weakness Nemesis system (3-seal progression, stored in kv without schema change). */
    val nemeses: io.miro.shah.core.data.learning.NemesisRepository by lazy { io.miro.shah.core.data.learning.NemesisRepository(db, clock) }
    val milestones by lazy { io.miro.shah.core.data.learning.MilestoneRepository(db, clock) }
    /** Historic & Master Games coach-guided daily learning track (R23, stored in kv without schema change). */
    val masterGames: io.miro.shah.core.data.learning.MasterGameRepository by lazy {
        io.miro.shah.core.data.learning.MasterGameRepository(db, clock, zone = zone)
    }
    /** "Did it repeat?" after each analysed game (called by the analysis pipeline). */
    val learningLoop: io.miro.shah.core.data.learning.LearningLoop by lazy {
        io.miro.shah.core.data.learning.LearningLoop(db, clock, reviews, playerModel, nemeses = nemeses)
    }

    private val pipeline by lazy { AnalysisPipeline(db, evaluatorFactory(), clock, onAnalysed = { key ->
        learningLoop.onGameAnalysed(key)
        learningLoop.catchUp()
    }) }

    /** The analysis pipeline (starts the engine lazily on first use). */
    fun analysisPipeline(): AnalysisPipeline = pipeline

    companion object {
        @Volatile private var instance: ShahData? = null

        fun get(context: Context): ShahData = instance ?: synchronized(this) {
            instance ?: create(context).also { instance = it }
        }

        fun create(context: Context, settings: AnalysisSettings = AnalysisSettings()): ShahData {
            val app = context.applicationContext
            val http = SourceHttpClient()
            return ShahData(
                db = ShahDatabase.open(app),
                http = http,
                chessCom = ChessComClient(http),
                puzzleAsset = {
                    PuzzleAsset.open(app) ?: try {
                        // APK packaging can expand .gz assets and strip their suffix.
                        app.assets.open(PuzzleAsset.ASSET_PATH.removeSuffix(".gz"))
                    } catch (_: java.io.FileNotFoundException) {
                        null
                    }
                },
                evaluatorFactory = { EnginePositionEvaluator(Stockfish.engine(app), settings) },
                originalsDir = { java.io.File(app.filesDir, "originals") },
            )
        }
    }
}
