package io.miro.shah.core.data.importer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * DTOs of the `shah.chesskey-import` v1 bundle (docs/import/FORMAT.md). Every field has a default so the
 * classification-level moves (which carry only 5 keys) and future additive fields both decode; unknown keys are
 * ignored (FORMAT §1: within v1 fields are only added).
 */
internal val BundleJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = true
}

@Serializable
internal data class BundleHeader(
    val format: String? = null,
    val formatVersion: Int? = null,
    val createdAt: String? = null,
    val owner: OwnerDto? = null,
    val sources: List<SourceDto> = emptyList(),
    val engines: Map<String, EngineDto> = emptyMap(),
    val stats: StatsDto? = null,
    val profile: JsonObject? = null,
)

@Serializable
internal data class OwnerDto(val platform: String? = null, val username: String? = null)

@Serializable
internal data class SourceDto(val id: String, val kind: String? = null, val file: String? = null)

@Serializable
internal data class EngineDto(
    val engineId: String? = null,
    val name: String? = null,
    val version: String? = null,
    val device: String? = null,
    val nnue: String? = null,
    val threads: Int? = null,
    val hashMb: Int? = null,
    val multipv: Int? = null,
    val nodesPerPosition: Long? = null,
    val msPerPosition: Long? = null,
    val quality: String? = null,
)

@Serializable
internal data class StatsDto(
    val games: Int? = null,
    val gamesWithPgn: Int? = null,
    val analysedGames: Int? = null,
    val ownerMovesWithClassification: Int? = null,
    val moments: Int? = null,
)

@Serializable
internal data class GameDto(
    val key: String? = null,
    val chesscom: ChessComRefDto? = null,
    val chesskey: ChesskeyRefDto? = null,
    val sourceIds: List<String> = emptyList(),
    val ownerColor: String? = null,
    val endTime: String? = null,
    val endTimeMs: Long? = null,
    val rated: Boolean? = null,
    val timeClass: String? = null,
    val timeControl: String? = null,
    val white: PlayerDto? = null,
    val black: PlayerDto? = null,
    val result: String? = null,
    val termination: String? = null,
    val startFen: String? = null,
    val plies: Int? = null,
    val pgn: String? = null,
    val analysis: AnalysisDto? = null,
)

@Serializable
internal data class ChessComRefDto(
    val uuid: String? = null,
    val url: String? = null,
    val kind: String? = null,
    val numericId: String? = null,
)

@Serializable
internal data class ChesskeyRefDto(val gameId: String? = null, val revision: String? = null, val origin: String? = null)

@Serializable
internal data class PlayerDto(val name: String? = null, val rating: Int? = null)

@Serializable
internal data class AnalysisDto(
    val level: String? = null,
    val engineRef: String? = null,
    val pass: String? = null,
    val classifier: String? = null,
    val accuracyVersion: String? = null,
    val knowledgeVersion: String? = null,
    val evidenceKey: String? = null,
    val publishedAt: String? = null,
    val accuracy: AccuracyDto? = null,
    val phaseAccuracy: JsonElement? = null,
    val winGraph: List<Double?>? = null,
    val moves: List<MoveDto> = emptyList(),
    val moments: List<MomentDto> = emptyList(),
    val ownerFindings: Map<String, Int> = emptyMap(),
)

@Serializable
internal data class AccuracyDto(val white: Double? = null, val black: Double? = null, val owner: Double? = null)

@Serializable
internal data class ScoreDto(val cp: Int? = null, val mate: Int? = null)

@Serializable
internal data class LineDto(
    val rank: Int? = null,
    val depth: Int? = null,
    val score: ScoreDto? = null,
    val bound: String? = null,
    val pv: List<String> = emptyList(),
)

@Serializable
internal data class MoveDto(
    val ply: Int,
    val side: String? = null,
    val owner: Boolean = false,
    val uci: String? = null,
    val san: String? = null,
    val fenBefore: String? = null,
    val classification: String? = null,
    val state: String? = null,
    val previousClassification: String? = null,
    val winBefore: Double? = null,
    val winAfter: Double? = null,
    val loss: Double? = null,
    val accuracy: Double? = null,
    val bestUci: String? = null,
    val evalBefore: ScoreDto? = null,
    val evalAfter: ScoreDto? = null,
    val playedRank: Int? = null,
    val depth: Int? = null,
    val lines: List<LineDto> = emptyList(),
    val themes: List<String> = emptyList(),
    val phase: String? = null,
    val opening: String? = null,
    val clockMsAfter: Long? = null,
    val spentMs: Long? = null,
)

@Serializable
internal data class MomentDto(
    val ply: Int,
    val kind: String? = null,
    val source: String? = null,
    val theme: String? = null,
    val classification: String? = null,
    val fen: String? = null,
    val playedUci: String? = null,
    val solutions: List<String> = emptyList(),
    val line: List<String> = emptyList(),
)

/** chesskey's ten labels (FORMAT §4.1). */
internal val CHESSKEY_CLASSES = setOf(
    "BRILLIANT", "GREAT", "BEST", "EXCELLENT", "GOOD", "BOOK", "INACCURACY", "MISTAKE", "MISSED_OPPORTUNITY", "BLUNDER",
)
internal val CHESSKEY_STATES = setOf("VERIFIED", "FORCED", "UNSETTLED")
