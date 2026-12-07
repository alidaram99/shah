package io.miro.shah.core.data.profile

import io.miro.shah.core.data.db.AnalysisEntity
import io.miro.shah.core.data.db.CardKind
import io.miro.shah.core.data.db.GameEntity
import io.miro.shah.core.data.db.GameOrigin
import io.miro.shah.core.data.db.MoveEntity
import io.miro.shah.core.data.db.PuzzleAttemptEntity
import io.miro.shah.core.data.db.Rating
import io.miro.shah.core.data.db.RecurrenceEventEntity
import io.miro.shah.core.data.db.RecurrenceOutcome
import io.miro.shah.core.data.db.ReviewCardEntity
import io.miro.shah.core.data.db.ReviewLogEntity
import io.miro.shah.core.data.db.ReviewSource
import io.miro.shah.core.data.learning.LessonProgress
import io.miro.shah.core.data.learning.PatternKeys
import io.miro.shah.core.data.library.StudyFilter
import kotlin.math.roundToInt

enum class SkillKind { THEME, TRACK }
enum class SkillSource { CHESSCOM, IN_APP, IMPORT, PUZZLE, DRILL, LESSON }
enum class SkillStatus { INSUFFICIENT, DEVELOPING, STRENGTH, NEEDS_PRACTICE }

data class SkillKey(val kind: SkillKind, val id: String)
data class SkillSample(val count: Int, val fullCredit: Int, val noCredit: Int)
data class SkillEstimate(
    val key: SkillKey,
    val status: SkillStatus,
    val score: Int?,
    val evidence: Map<SkillSource, SkillSample>,
)
data class SkillAnalysisVersion(val classifier: String?, val engineKey: String?, val accuracyVersion: String?, val source: String)
data class SkillTransfer(val theme: SkillKey, val handled: Int, val repeated: Int)
sealed interface SkillPractice {
    data class Puzzles(val theme: String?) : SkillPractice
    data class Lesson(val id: String) : SkillPractice
    data object Review : SkillPractice
}

data class SkillProfile(
    val skills: List<SkillEstimate>,
    val analysisVersions: Set<SkillAnalysisVersion>,
    val next: SkillPractice,
    val transfer: List<SkillTransfer>,
) {
    val strength: SkillEstimate? get() = skills.filter { it.status == SkillStatus.STRENGTH }.maxByOrNull { it.score ?: 0 }
    val focus: SkillEstimate? get() = skills.filter { it.status == SkillStatus.NEEDS_PRACTICE }
        .minWithOrNull(compareBy<SkillEstimate> { it.score }.thenBy { it.key.kind })
}

data class SkillLesson(val track: String, val patterns: List<String>)

/** Derives proficiency from recorded opportunities. A repeated attempt replaces that item's earlier observation. */
internal object SkillEvidence {
    const val TACTICS = "tactics"
    const val OPENINGS = "openings"
    const val ENDGAMES = "endgames"

    fun track(id: String) = SkillKey(SkillKind.TRACK, id)
    fun theme(id: String) = SkillKey(SkillKind.THEME, id)

    private val puzzleThemes = setOf(
        "fork", "pin", "skewer", "discoveredAttack", "backRankMate", "hangingPiece", "trappedPiece",
        "defensiveMove", "mate", "mateIn1", "mateIn2", "mateIn3", "smotheredMate",
        "doubleCheck", "deflection", "attraction", "interference", "clearance", "sacrifice",
        "promotion", "xRayAttack", "quietMove", "intermezzo",
    )
    private val positiveClasses = setOf("BRILLIANT", "GREAT", "BEST", "EXCELLENT", "GOOD")

    private fun motif(key: String): String? = PatternKeys.puzzleTheme(ProfileAggregates.pattern(key))
        ?.takeUnless { it == "short" } ?: key.takeIf { it in puzzleThemes }

    private data class Observation(val key: SkillKey, val source: SkillSource, val item: String, val credit: Double)

    fun derive(
        games: List<GameEntity>,
        analyses: List<AnalysisEntity>,
        moves: List<MoveEntity>,
        attempts: List<PuzzleAttemptEntity>,
        puzzleTags: Map<String, String>,
        cards: List<ReviewCardEntity>,
        logs: List<ReviewLogEntity>,
        recurrences: List<RecurrenceEventEntity>,
        lessons: Collection<LessonProgress>,
        catalog: Map<String, SkillLesson>,
        filter: StudyFilter,
        now: Long,
        repertoire: List<io.miro.shah.core.data.learning.RepertoireLine> = emptyList(),
    ): SkillProfile {
        val owned = games.filter { it.myColor != null && (it.origin == GameOrigin.SHAH_PLAY || filter.studied(it)) }
            .associateBy { it.key }
        val chosen = ProfileAggregates.statsAnalyses(analyses.filter { it.gameKey in owned })
            .filterValues(ProfileAggregates::canShowPatterns)
        val observed = buildList {
            for (move in ProfileAggregates.statsMoves(chosen, moves)) {
                if (move.state == "FORCED") continue
                val label = move.classification?.uppercase()
                val credit = when {
                    label in positiveClasses -> 1.0
                    ErrorType.of(label) != null -> 0.0
                    else -> continue
                }
                val game = owned.getValue(move.gameKey)
                val source = when (game.origin) {
                    GameOrigin.SHAH_PLAY -> SkillSource.IN_APP
                    GameOrigin.CHESSCOM_SYNC -> SkillSource.CHESSCOM
                    else -> SkillSource.IMPORT
                }
                val tags = move.themes.orEmpty().split(' ')
                // On successful moves, require a recorded played tactic. Missing an error tag proves nothing.
                val motifs = if (credit == 0.0 || "PLAYED_TACTIC" in tags)
                    tags.mapNotNull(::motif).toSet() else emptySet()
                for (tag in motifs) add(Observation(theme(tag), source, game.key, credit))
                if (motifs.isNotEmpty() || tags.any { it == "PLAYED_TACTIC" || it == "MISSED_TACTIC" }) {
                    add(Observation(track(TACTICS), source, game.key, credit))
                }
                val phaseTrack = when (move.phase) {
                    "OPENING" -> OPENINGS
                    "ENDGAME" -> ENDGAMES
                    else -> null
                }
                if (phaseTrack != null) add(Observation(track(phaseTrack), source, game.key, credit))
            }
            val newestAttempts = attempts.groupBy { it.puzzleId }.values.mapNotNull { history ->
                history.maxWithOrNull(compareBy<PuzzleAttemptEntity> { it.attemptedAt }.thenBy { it.id })
            }
            for (attempt in newestAttempts) {
                val labels = puzzleTags[attempt.puzzleId].orEmpty().split(' ') + listOfNotNull(attempt.theme)
                val tags = labels.mapNotNull(::motif).toSet()
                val credit = when {
                    !attempt.solved -> 0.0
                    attempt.hintUsed || (attempt.hintLevel ?: 0) > 0 -> 0.5
                    else -> 1.0
                }
                for (tag in tags) add(Observation(theme(tag), SkillSource.PUZZLE, attempt.puzzleId, credit))
                add(Observation(track(TACTICS), SkillSource.PUZZLE, attempt.puzzleId, credit))
                if ("endgame" in labels) add(Observation(track(ENDGAMES), SkillSource.PUZZLE, attempt.puzzleId, credit))
                if ("opening" in labels) add(Observation(track(OPENINGS), SkillSource.PUZZLE, attempt.puzzleId, credit))
            }
            val lessonsById = lessons.associateBy { it.lessonId }
            for (lesson in lessons) {
                val metadata = catalog[lesson.lessonId] ?: continue
                val credits = lesson.credits.values.filter { it.isFinite() && it in 0.0..1.0 }
                if (credits.isEmpty()) continue
                add(Observation(track(metadata.track), SkillSource.LESSON, lesson.lessonId, credits.average()))
                for (tag in metadata.patterns.mapNotNull(::motif).toSet()) {
                    add(Observation(theme(tag), SkillSource.LESSON, lesson.lessonId, credits.average()))
                }
            }
            for (line in repertoire) {
                val credit = when (line.rating) {
                    Rating.GOOD, Rating.EASY -> 1.0
                    Rating.HARD -> 0.5
                    Rating.AGAIN -> 0.0
                    null -> continue
                }
                add(Observation(track(OPENINGS), SkillSource.DRILL, line.id, credit))
            }
            val attemptsByPuzzle = attempts.groupBy { it.puzzleId }
            val personalAttempts = attempts.filter { it.mode == "PERSONAL" }.groupBy { it.theme }
            val userLogs = logs.filter { it.source == ReviewSource.USER.name }.groupBy { it.cardId }
            for (card in cards) {
                val lessonId = card.refKey.substringBefore('/')
                val metadata = catalog[lessonId].takeIf { card.kind == CardKind.LESSON.name }
                val log = userLogs[card.id].orEmpty().filterNot {
                    // Older builds used USER for automatic grades too. Suppress identifiable linked attempts.
                    val lesson = lessonsById[lessonId]
                    (metadata != null && lesson != null && closeInTime(it.reviewedAt, lesson.updatedAt)) ||
                        attemptsByPuzzle[card.refKey].orEmpty().any { attempt -> closeInTime(it.reviewedAt, attempt.attemptedAt) } ||
                        (card.kind == CardKind.PATTERN.name && personalAttempts[card.patternKey?.let(::motif)].orEmpty()
                            .any { attempt -> closeInTime(it.reviewedAt, attempt.attemptedAt) })
                }.maxWithOrNull(compareBy<ReviewLogEntity> { it.reviewedAt }.thenBy { it.id }) ?: continue
                val credit = when (log.rating) {
                    Rating.GOOD.name, Rating.EASY.name -> 1.0
                    Rating.HARD.name -> 0.5
                    Rating.AGAIN.name -> 0.0
                    else -> continue
                }
                val tags = (listOfNotNull(card.patternKey) + metadata?.patterns.orEmpty()).mapNotNull(::motif).toSet()
                val item = "${card.kind}:${card.refKey}"
                for (tag in tags) add(Observation(theme(tag), SkillSource.DRILL, item, credit))
                val trackId = metadata?.track ?: TACTICS.takeIf {
                    tags.isNotEmpty() || card.kind == CardKind.PUZZLE.name || card.patternKey == "MISSED_TACTIC"
                }
                if (trackId != null) add(Observation(track(trackId), SkillSource.DRILL, item, credit))
            }
        }
        val botWeight = if (chosen.keys.count { owned.getValue(it).origin == GameOrigin.SHAH_PLAY } >= 20) 1.0 else 0.65
        val rows = observed.groupBy { it.key }
        val axes = rows.keys + catalog.values.map { track(it.track) } + track(TACTICS)
        val estimates = axes.map { key ->
            val samples = rows[key].orEmpty().groupBy { it.source to it.item }.mapValues { (_, items) -> items.map { it.credit }.average() }
            val bySource = samples.entries.groupBy { it.key.first }
            val counts = bySource.mapValues { (_, entries) ->
                SkillSample(entries.size, entries.count { it.value == 1.0 }, entries.count { it.value == 0.0 })
            }
            fun weight(source: SkillSource) = when (source) {
                SkillSource.CHESSCOM, SkillSource.IMPORT -> 1.0
                SkillSource.IN_APP -> botWeight
                SkillSource.PUZZLE -> 0.45
                SkillSource.DRILL -> 0.35
                SkillSource.LESSON -> 0.25
            }
            val total = samples.keys.sumOf { weight(it.first) }
            val score = if (samples.size >= 5 && total >= 2.0) {
                (100.0 * (0.5 + samples.entries.sumOf { weight(it.key.first) * it.value }) / (1.0 + total)).roundToInt()
            } else null
            val status = when {
                score == null -> SkillStatus.INSUFFICIENT
                score >= 70 -> SkillStatus.STRENGTH
                score <= 40 -> SkillStatus.NEEDS_PRACTICE
                else -> SkillStatus.DEVELOPING
            }
            SkillEstimate(key, status, score, counts)
        }.sortedWith(compareBy<SkillEstimate> { it.key.kind }.thenBy { it.key.id })
        val versions = chosen.values.mapTo(linkedSetOf()) {
            SkillAnalysisVersion(it.classifier, it.engineId, it.accuracyVersion, it.source)
        }
        val transfer = recurrences.asSequence().filter { it.gameKey in chosen && it.outcome != RecurrenceOutcome.NOT_SEEN.name }
            .mapNotNull { event -> motif(event.patternKey)?.let { it to event } }.groupBy({ it.first }, { it.second })
            .map { (tag, events) ->
                val gamesByOutcome = events.groupBy { it.gameKey }.values
                val repeated = gamesByOutcome.count { game -> game.any { it.outcome == RecurrenceOutcome.REPEATED.name } }
                SkillTransfer(theme(tag), gamesByOutcome.size - repeated, repeated)
            }.sortedBy { it.theme.id }
        val profile = SkillProfile(estimates, versions, SkillPractice.Puzzles(null), transfer)
        val focus = profile.focus?.key
        val next = when {
            focus?.kind == SkillKind.THEME -> SkillPractice.Puzzles(focus.id)
            focus?.id == TACTICS -> SkillPractice.Puzzles(null)
            focus != null -> catalog.entries.firstOrNull { it.value.track == focus.id }
                ?.let { SkillPractice.Lesson(it.key) } ?: when (focus.id) {
                    OPENINGS -> SkillPractice.Puzzles("opening")
                    ENDGAMES -> SkillPractice.Puzzles("endgame")
                    else -> SkillPractice.Puzzles(null)
                }
            cards.any { !it.suspended && it.due <= now } -> SkillPractice.Review
            else -> profile.next
        }
        return profile.copy(next = next)
    }

    private fun closeInTime(a: Long, b: Long) = kotlin.math.abs(a - b) <= 60_000
}
