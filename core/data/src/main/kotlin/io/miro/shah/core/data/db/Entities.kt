package io.miro.shah.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Where an analysis (and every move/moment row under it) came from. Never mixed: each source has its own rows. */
object AnalysisSource {
    /** Imported from a chesskey bundle (`shah.chesskey-import` v1). Labels are chesskey's (ck-class-N), kept as-is. */
    const val CHESSKEY_IMPORT = "chesskey-import"
    /** Shah's own on-device analysis (`:core:engine` + `:core:analysis`). */
    const val SHAH_ENGINE = "shah-engine"
}

object AnalysisStatus {
    /** Imported, but the game has no PGN yet: wait for Chess.com sync; never show on a board (FORMAT §7.3). */
    const val PENDING_PGN = "pending-pgn"
    /** Usable: verified against the PGN (imported) or produced from it (Shah). */
    const val READY = "ready"
    /** Did not match the game's PGN (plies/colour/moves). Kept for audit, never shown or counted. */
    const val REJECTED = "rejected"
}

object GameOrigin {
    const val CHESSCOM_SYNC = "chesscom-sync"
    const val CHESSKEY_IMPORT = "chesskey-import"
    /** A game played in Shah against the engine (`feature/play`). */
    const val SHAH_PLAY = "shah-play"
    /** Imported from a PGN file (file picker, "Open with", a shared file). */
    const val PGN_FILE = "pgn-file"
    /** Pasted or shared as text. */
    const val PGN_PASTE = "pgn-paste"
    /** The bundled example game (C16): never counted anywhere. */
    const val EXAMPLE = "example"

    val PGN_IMPORTS = setOf(PGN_FILE, PGN_PASTE)
    /** Games with Chess.com time classes (the D4 filter applies to them). */
    val CHESSCOM_ORIGINS = setOf(CHESSCOM_SYNC, CHESSKEY_IMPORT)
}

/**
 * One finished game. [key] is the stable identity shared with the import bundle: `chesscom:<uuid>` for Chess.com
 * games (the `uuid` of Chess.com's monthly-archive record), else `chesskey:<id>`. Sync and import upsert by it.
 */
@Entity(
    tableName = "games",
    indices = [Index(value = ["chesscomUuid"], unique = true), Index("endTimeMs"), Index("timeClass")],
)
data class GameEntity(
    @PrimaryKey val key: String,
    val chesscomUuid: String? = null,
    /** Chess.com's numeric game id (last segment of [url]). */
    val chesscomId: String? = null,
    val url: String? = null,
    /** First writer: [GameOrigin]. */
    val origin: String,
    val chesskeyGameId: String? = null,
    val chesskeyRevision: String? = null,
    val pgn: String? = null,
    val white: String? = null,
    val black: String? = null,
    val whiteRating: Int? = null,
    val blackRating: Int? = null,
    /** "white" / "black": the owner's side. */
    val myColor: String? = null,
    /** Chess.com time class: bullet, blitz, rapid, daily. */
    val timeClass: String? = null,
    val timeControl: String? = null,
    val rated: Boolean? = null,
    /** "1-0", "0-1", "1/2-1/2"; null when unknown. Never "*": unfinished games are not stored. */
    val result: String? = null,
    /** WIN / LOSS / DRAW from the owner's side. */
    val myOutcome: String? = null,
    val termination: String? = null,
    val startFen: String? = null,
    val plies: Int? = null,
    val endTimeMs: Long? = null,
    val openingName: String? = null,
    val eco: String? = null,
    /** Owner's accuracy (0–100) from the preferred source, see [accuracySource]. */
    val myAccuracy: Double? = null,
    val opponentAccuracy: Double? = null,
    /** [AnalysisSource] value or "chesscom" (Chess.com's own Game Review numbers). */
    val accuracySource: String? = null,
    val chesscomAccuracyWhite: Double? = null,
    val chesscomAccuracyBlack: Double? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** False for games against a computer (D6); null = not checked (older rows, see `StudyFilter.isHuman`). */
    val human: Boolean? = null,
    /** F18: what the user declared for an imported file (`DeclaredSource`); null for synced and played games. */
    val declaredSource: String? = null,
    /** Imported file name (null for pasted text and other origins). */
    val sourceName: String? = null,
    /** The `import_batches` row that brought this game (PGN imports). */
    val importBatchId: Long? = null,
    /** SHA-256 of the original file kept byte-for-byte in `files/originals/<sha>.pgn` (C8). */
    val originalSha: String? = null,
)

/**
 * One analysis of one game by one source, with full provenance. At most one row per (game, source): an imported
 * chesskey review and Shah's own analysis live side by side and never overwrite each other.
 */
@Entity(
    tableName = "analyses",
    foreignKeys = [ForeignKey(GameEntity::class, ["key"], ["gameKey"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["gameKey", "source"], unique = true)],
)
data class AnalysisEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameKey: String,
    /** [AnalysisSource]. */
    val source: String,
    /** "full" (every move with evals) or "classifications" (owner labels only). */
    val level: String,
    /** [AnalysisStatus]. */
    val status: String,
    val statusReason: String? = null,
    /** Engine identity: chesskey's engineId string, or Shah's `EngineIdentity.key` + search settings. */
    val engineId: String? = null,
    val engineName: String? = null,
    val engineVersion: String? = null,
    /** desktop / phone. */
    val engineDevice: String? = null,
    val nodesPerPosition: Long? = null,
    val engineQuality: String? = null,
    val depth: Int? = null,
    val multiPv: Int? = null,
    /** chesskey pass (QUICK/STANDARD/DEEP). */
    val pass: String? = null,
    /** Classification rule version: chesskey `ck-class-7` or Shah `shah-class-1`. */
    val classifier: String? = null,
    val accuracyVersion: String? = null,
    val knowledgeVersion: String? = null,
    /** chesskey analysis job key: same (game, evidenceKey) on re-import = no-op. */
    val evidenceKey: String? = null,
    val publishedAtMs: Long? = null,
    /** Bundle source kinds that contributed (e.g. `chesskey-archive-audit`), comma-separated. */
    val sourceKinds: String? = null,
    val accuracyWhite: Double? = null,
    val accuracyBlack: Double? = null,
    val accuracyOwner: Double? = null,
    /** JSON `{WHITE|BLACK: {OPENING|MIDDLEGAME|ENDGAME: number|null}}`. */
    val phaseAccuracyJson: String? = null,
    /** JSON array: White's win chance (%) per position, index 0 = start. */
    val winGraphJson: String? = null,
    /** JSON object label → count (chesskey "understanding" findings). */
    val ownerFindingsJson: String? = null,
    val createdAt: Long,
)

/**
 * Per-move analysis. Scores are always from **White's** point of view (cp or mate in moves, one of the pair set);
 * win chances are from the **mover's** point of view (0–100).
 */
@Entity(
    tableName = "moves",
    primaryKeys = ["analysisId", "ply"],
    foreignKeys = [ForeignKey(AnalysisEntity::class, ["id"], ["analysisId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("gameKey"), Index(value = ["owner", "classification"])],
)
data class MoveEntity(
    val analysisId: Long,
    val ply: Int,
    val gameKey: String,
    /** Same as the parent analysis' source (denormalised for queries). */
    val source: String,
    val side: String,
    val owner: Boolean,
    val uci: String? = null,
    val san: String? = null,
    val fenBefore: String? = null,
    /** Label in the source's own vocabulary (chesskey 10 classes, Shah 8). */
    val classification: String? = null,
    /** VERIFIED / FORCED / UNSETTLED (UNSETTLED is excluded from statistics). */
    val state: String? = null,
    val previousClassification: String? = null,
    val evalBeforeCp: Int? = null,
    val evalBeforeMate: Int? = null,
    val evalAfterCp: Int? = null,
    val evalAfterMate: Int? = null,
    val winBefore: Double? = null,
    val winAfter: Double? = null,
    val loss: Double? = null,
    val accuracy: Double? = null,
    val bestUci: String? = null,
    /** Engine's best line from [fenBefore], UCI, space-separated. */
    val pv: String? = null,
    /** JSON of all searched lines (imported full analyses only). */
    val linesJson: String? = null,
    val playedRank: Int? = null,
    val depth: Int? = null,
    /** OPENING / MIDDLEGAME / ENDGAME. */
    val phase: String? = null,
    /** Theme tokens, space-separated (Shah `Theme` names or chesskey theme names). */
    val themes: String? = null,
    val opening: String? = null,
    val clockMsAfter: Long? = null,
    val spentMs: Long? = null,
    /** JSON list of `:core:analysis` `Fact`s (Shah only). */
    val factsJson: String? = null,
)

/** A key moment (Shah) or a chesskey review moment / personal exercise. */
@Entity(
    tableName = "moments",
    foreignKeys = [ForeignKey(AnalysisEntity::class, ["id"], ["analysisId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("analysisId"), Index(value = ["gameKey", "ply"])],
)
data class MomentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val analysisId: Long,
    val gameKey: String,
    val source: String,
    val ply: Int,
    val side: String? = null,
    /** Shah `MomentKind` (BLUNDER, MISSED_WIN, …) or chesskey kind (critical, turning, missed, …, exercise). */
    val kind: String,
    /** chesskey: review / exercise; Shah: key-moment. */
    val origin: String? = null,
    val moveClass: String? = null,
    val loss: Double? = null,
    /** A rules-verified fact names what happened. */
    val explained: Boolean = false,
    val priority: Double? = null,
    val themes: String? = null,
    /** JSON list of `Fact` (Shah). */
    val factsJson: String? = null,
    /** Position to train from (before the decision). */
    val fen: String? = null,
    val playedUci: String? = null,
    val bestUci: String? = null,
    /** Accepted first moves (UCI, space-separated). */
    val solutions: String? = null,
    /** Engine continuation (UCI, space-separated). */
    val line: String? = null,
)

/** One training attempt on a moment. Kept apart from [MomentEntity] so it survives re-analysis. */
@Entity(tableName = "moment_attempts", indices = [Index(value = ["gameKey", "ply"])])
data class MomentAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameKey: String,
    val ply: Int,
    val found: Boolean,
    /** The answer was shown (counts as "revisit"). */
    val revealed: Boolean = false,
    val attemptedAt: Long,
)

/** Cached engine search for one position of a game being analysed: makes the pipeline resumable per position. */
@Entity(tableName = "position_evals", primaryKeys = ["gameKey", "idx"])
data class PositionEvalEntity(
    val gameKey: String,
    /** Position index: 0 = start, i = after ply i. */
    val idx: Int,
    val engineKey: String,
    /** JSON of `:core:analysis` `EngineEval`; null = terminal position (no search needed). */
    val evalJson: String?,
    val createdAt: Long,
)

object JobStatus {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val DONE = "done"
    const val FAILED = "failed"
    /** The game cannot be analysed (no PGN, unfinished, unreadable). */
    const val SKIPPED = "skipped"
}

/** Progress of Shah's analysis of one game (observable). */
@Entity(tableName = "analysis_jobs", indices = [Index("status")])
data class AnalysisJobEntity(
    @PrimaryKey val gameKey: String,
    val status: String,
    val positionsDone: Int,
    val positionsTotal: Int,
    val attempts: Int,
    val error: String? = null,
    val updatedAt: Long,
) {
    val fraction: Float get() = if (positionsTotal <= 0) 0f else positionsDone.toFloat() / positionsTotal
}

object SnapshotKind {
    /** Chess.com `/stats` current rating for a time class. */
    const val CHESSCOM_RATING = "chesscom-rating"
    /** chesskey's own Me-screen statistics from an import bundle (historical reference). */
    const val CHESSKEY_STATISTICS = "chesskey-statistics"
    /** Shah's computed profile summary. */
    const val SHAH_PROFILE = "shah-profile"
}

@Entity(tableName = "profile_snapshots", indices = [Index(value = ["kind", "timeClass", "takenAt"])])
data class ProfileSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val takenAt: Long,
    val timeClass: String? = null,
    val rating: Int? = null,
    val payloadJson: String? = null,
)

/** A Lichess puzzle (CC0) from the bundled subset. */
@Entity(tableName = "puzzles", indices = [Index("rating")])
data class PuzzleEntity(
    @PrimaryKey val id: String,
    val fen: String,
    /** UCI, space-separated; moves[0] is the opponent's setup move. */
    val moves: String,
    val rating: Int,
    val ratingDeviation: Int,
    val popularity: Int,
    val nbPlays: Int,
    /** Lichess theme names, space-separated. */
    val themes: String,
    val gameUrl: String? = null,
    val openingTags: String? = null,
)

/** Theme index of [PuzzleEntity] (one row per puzzle and theme) for theme + rating queries. */
@Entity(
    tableName = "puzzle_themes",
    primaryKeys = ["theme", "puzzleId"],
    foreignKeys = [ForeignKey(PuzzleEntity::class, ["id"], ["puzzleId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["theme", "rating"]), Index("puzzleId")],
)
data class PuzzleThemeEntity(val theme: String, val puzzleId: String, val rating: Int)

@Entity(tableName = "puzzle_attempts", indices = [Index("puzzleId"), Index("theme"), Index("attemptedAt")])
data class PuzzleAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val puzzleId: String,
    /** The theme being trained when the puzzle was served (may be null for a free pick). */
    val theme: String?,
    val puzzleRating: Int,
    val solved: Boolean,
    val hintUsed: Boolean = false,
    val msSpent: Long? = null,
    val attemptedAt: Long,
    val mode: String? = null,
    val hintLevel: Int? = null,
)

/** Cache of opening results from the owner's games, rebuilt from [GameEntity] rows. */
@Entity(tableName = "opening_stats", primaryKeys = ["color", "name"])
data class OpeningStatEntity(
    val color: String,
    val name: String,
    val family: String,
    val games: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val lastPlayedMs: Long?,
    val updatedAt: Long,
)

/** One Chess.com archive month already fetched, with its ETag for conditional re-fetch. */
@Entity(tableName = "sync_months", primaryKeys = ["username", "year", "month"])
data class SyncMonthEntity(
    val username: String,
    val year: Int,
    val month: Int,
    val url: String?,
    val etag: String?,
    val lastModified: String?,
    val fetchedAt: Long,
    val games: Int,
    /** Fetched after the month ended (plus a safety day): it can no longer change and is never re-fetched. */
    val closed: Boolean,
)

/** Small key/value settings and sync state (username, ETags of list resources, policies). */
@Entity(tableName = "kv")
data class KvEntity(@PrimaryKey val key: String, val value: String?)

@Entity(tableName = "import_batches")
data class ImportBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val finishedAt: Long?,
    val fileName: String?,
    val formatVersion: Int?,
    val bundleCreatedAt: String?,
    /** ok / failed. */
    val status: String,
    val imported: Int,
    val updated: Int,
    val skipped: Int,
    val failed: Int,
    val pendingPgn: Int,
    val message: String?,
    /** `bundle` (chesskey) / `pgn-file` / `pgn-paste`; null on v1 rows (bundles). */
    val kind: String? = null,
    /** Text encoding the PGN was read with (C4). */
    val encoding: String? = null,
    /** SHA-256 of the original bytes, kept in `files/originals/<sha>.pgn` (C8). */
    val originalSha: String? = null,
    /** F18 declaration for the whole import. */
    val declaredSource: String? = null,
)

@Entity(
    tableName = "import_issues",
    foreignKeys = [ForeignKey(ImportBatchEntity::class, ["id"], ["batchId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("batchId")],
)
data class ImportIssueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: Long,
    val gameKey: String?,
    /** skipped / failed / rejected-analysis / duplicate / unfinished / variant / unreadable / kept-stronger. */
    val kind: String,
    val reason: String,
    /** The record exactly as written in the source (refused and unsupported games are kept verbatim, C6). */
    val rawPgn: String? = null,
)
