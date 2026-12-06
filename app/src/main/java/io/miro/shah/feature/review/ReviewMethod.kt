package io.miro.shah.feature.review

import io.miro.shah.core.data.GameDetail
import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.AnalysisStatus
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.library.StudyFilter

/**
 * F16–F18 for one game: where it came from, what the user declared about it, and how each analysis was made
 * (engine, machine, search, coverage). Built only from stored provenance; nothing is guessed. Pure; unit-tested.
 */
data class ReviewMethod(
    val origin: GameSourceKind?,
    /** Imported file name (PGN files). */
    val sourceName: String?,
    /** `DeclaredSource` value for imported files. */
    val declared: String?,
    /** Bot game (D6): reviewable but not counted. */
    val vsComputer: Boolean,
    /** SHA-256 prefix of the kept original file (C8). */
    val originalSha: String?,
    /** Analysis whose labels are shown. */
    val labels: AnalysisInfo?,
    /** Analysis that provides evals and lines, when it is not [labels]. */
    val evals: AnalysisInfo?,
    /** Analyses stored but not used (waiting for moves / rejected), with their reasons. */
    val unused: List<AnalysisInfo>,
    val plies: Int,
) {
    data class AnalysisInfo(
        val source: LabelSource,
        val status: String,
        val statusReason: String?,
        val engine: String?,
        /** "desktop" / "phone" / null. */
        val device: String?,
        val depth: Int?,
        /** chesskey pass: QUICK / STANDARD / DEEP. */
        val pass: String?,
        val linesPerPosition: Int?,
        val classifier: String?,
        val full: Boolean,
        /** Plies this analysis covers (labels or evals) out of the plies it is expected to cover. */
        val covered: Int,
        val expected: Int,
        /** Expected plies without data, as ranges of half-move numbers. */
        val missing: List<IntRange>,
    )

    companion object {
        val EMPTY = ReviewMethod(null, null, null, false, null, null, null, emptyList(), 0)

        fun of(detail: GameDetail, plies: Int): ReviewMethod {
            val g = detail.game
            val shown = detail.shown
            val evalSource = detail.evalSource?.takeIf { it.id != shown?.id }
            val used = setOfNotNull(shown?.id, evalSource?.id)
            return ReviewMethod(
                origin = GameSourceKind.of(g),
                sourceName = g.sourceName,
                declared = g.declaredSource,
                vsComputer = !StudyFilter.isHuman(g),
                originalSha = g.originalSha?.take(12),
                labels = shown?.let { info(detail, it, plies) },
                evals = evalSource?.let { info(detail, it, plies) },
                unused = detail.analyses.filter { it.id !in used && it.status != AnalysisStatus.READY }.map { info(detail, it, plies) },
                plies = plies,
            )
        }

        private fun info(detail: GameDetail, a: AnalysisEntity, plies: Int): AnalysisInfo {
            val rows = detail.movesBySource[a.source].orEmpty().filter { it.analysisId == a.id }
            val full = a.level == "full"
            val expectedPlies: List<Int> = if (full) (1..plies).toList() else ownerPlies(detail.game, plies)
            val covered = rows.filter { r -> r.classification != null || r.evalAfterCp != null || r.evalAfterMate != null || r.evalBeforeCp != null || r.evalBeforeMate != null }
                .map { it.ply }.toSet()
            val missing = expectedPlies.filter { it !in covered }
            return AnalysisInfo(
                source = ReviewBuilder.labelSourceOf(a) ?: LabelSource.SHAH,
                status = a.status, statusReason = a.statusReason,
                engine = listOfNotNull(a.engineName, a.engineVersion).joinToString(" ").ifBlank { null },
                device = a.engineDevice, depth = a.depth, pass = a.pass, linesPerPosition = a.multiPv,
                classifier = a.classifier, full = full,
                covered = expectedPlies.count { it in covered }, expected = expectedPlies.size,
                missing = ranges(missing),
            )
        }

        /** Labels-only reviews cover the owner's moves; unknown owner = every ply. */
        private fun ownerPlies(g: GameEntity, plies: Int): List<Int> {
            val first = when (g.myColor) { "white" -> 1; "black" -> 2; else -> return (1..plies).toList() }
            // A game from a set-up position where Black moves first shifts the parity.
            val blackStarts = g.startFen?.split(' ')?.getOrNull(1) == "b"
            val start = if (blackStarts) (if (first == 1) 2 else 1) else first
            return (start..plies step 2).toList()
        }

        /** [1, 2, 3, 7, 9, 10] → [1..3, 7..7, 9..10]. */
        fun ranges(values: List<Int>): List<IntRange> {
            val out = ArrayList<IntRange>()
            var start: Int? = null
            var prev = 0
            for (v in values.sorted().distinct()) {
                if (start == null) { start = v; prev = v; continue }
                if (v == prev + 1) { prev = v; continue }
                out += start..prev
                start = v; prev = v
            }
            if (start != null) out += start..prev
            return out
        }
    }
}
