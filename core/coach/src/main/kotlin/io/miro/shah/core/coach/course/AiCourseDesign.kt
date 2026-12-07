package io.miro.shah.core.coach.course

import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.llm.ChatItem
import io.miro.shah.core.coach.llm.LlmClient
import io.miro.shah.core.coach.llm.LlmEvent
import io.miro.shah.core.coach.llm.LlmRequest
import io.miro.shah.core.coach.llm.StopReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.lastOrNull
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

/** Only facts computed by Shah are sent to the designer. Values are deliberately strings so no model-side math is needed. */
@Serializable
data class CourseFact(val id: String, val kind: String, val values: Map<String, String>)

/** A playable, verified candidate. The model can select this id, never manufacture a position. */
@Serializable
data class CourseCandidate(val id: String, val kind: String, val title: String, val facts: Map<String, String>)

@Serializable
data class CourseFactPack(
    val profile: Map<String, String>,
    val facts: List<CourseFact>,
    val candidates: List<CourseCandidate>,
)

/** Simplified, strict subset of coach-course.schema.json used by the app screen. */
@Serializable
data class DesignedCourse(
    val goal: String,
    val whyFactIds: List<String>,
    val chapters: List<DesignedChapter>,
    val provider: String? = null,
    val model: String? = null,
)

@Serializable
data class DesignedChapter(val title: String, val factIds: List<String>, val items: List<DesignedItem>)

@Serializable
data class DesignedItem(
    val candidateId: String,
    val why: String,
    val watchFor: String,
    val masteryCheck: String,
    val factIds: List<String>,
)

data class CourseDesignFailure(val reasons: List<String>)

data class CourseDesignResult(val course: DesignedCourse?, val failure: CourseDesignFailure? = null, val attempts: Int = 0)

object CourseDesignJson {
    // Do not accept unknown keys: a changed contract must fail closed and use the offline course.
    private val json = Json { ignoreUnknownKeys = false; isLenient = false; explicitNulls = false }

    fun parse(text: String): DesignedCourse {
        val clean = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val body = clean.substring(clean.indexOf('{').takeIf { it >= 0 } ?: 0, clean.lastIndexOf('}').let { if (it >= 0) it + 1 else clean.length })
        return json.decodeFromString(DesignedCourse.serializer(), body)
    }

    fun encode(course: DesignedCourse): String = json.encodeToString(DesignedCourse.serializer(), course)
}

object CourseDesignPrompt {
    val CONTRACT = """
Return JSON only, with exactly these fields:
{"goal":"...","whyFactIds":["f1"],"chapters":[{"title":"...","factIds":["f1"],"items":[{"candidateId":"...","why":"...","watchFor":"...","masteryCheck":"...","factIds":["f1"]}]}]}
Use only candidateId and fact IDs from the pack. Do not add FEN, moves, evaluations, percentages, ratings, or counts. Every why/watchFor/masteryCheck and chapter must cite at least one fact ID. Order chapters and items for this player. Choose as many items as make a coherent course; there is no daily limit or time limit.
""".trimIndent()

    fun render(pack: CourseFactPack): String = buildString {
        append(CONTRACT)
        append("\nFACT_PACK=\n")
        append(Json.encodeToString(CourseFactPack.serializer(), pack))
    }

    fun repair(pack: CourseFactPack, invalid: List<String>, previous: String): String = buildString {
        append(CONTRACT)
        append("\nThe previous JSON was rejected. Repair every issue and return a complete replacement. Issues:\n")
        invalid.forEach { append("- ").append(it).append('\n') }
        append("PREVIOUS=\n").append(previous)
        append("\nFACT_PACK=\n").append(Json.encodeToString(CourseFactPack.serializer(), pack))
    }
}

object CourseDesignValidator {
    private val fen = Regex("(?<![A-Za-z0-9])(?:[1-8pnbrqkPNBRQK]+/){7}[1-8pnbrqkPNBRQK]+ [wb] [KQkq-]+ [a-h1-8-]+ \\d+ \\d+(?![A-Za-z0-9])")
    private val uci = Regex("(?<![A-Za-z0-9])[a-h][1-8][a-h][1-8][qrbn]?(?![A-Za-z0-9])")
    private val number = Regex("(?<![A-Za-z0-9])\\d+(?:\\.\\d+)?(?![A-Za-z0-9])")

    fun validate(course: DesignedCourse, pack: CourseFactPack): CourseDesignFailure? {
        val issues = ArrayList<String>()
        val facts = pack.facts.associateBy { it.id }
        val candidates = pack.candidates.associateBy { it.id }
        fun checkFacts(where: String, ids: List<String>, required: Boolean = true) {
            if (required && ids.isEmpty()) issues += "$where has no fact references"
            ids.distinct().filter { it !in facts }.forEach { issues += "$where cites unknown fact $it" }
        }
        if (course.goal.isBlank()) issues += "goal is blank"
        checkFacts("goal", course.whyFactIds)
        if (course.chapters.isEmpty()) issues += "course has no chapters"
        val chosen = ArrayList<String>()
        course.chapters.forEachIndexed { chapterIndex, chapter ->
            checkFacts("chapter $chapterIndex", chapter.factIds, required = false)
            if (chapter.title.isBlank()) issues += "chapter $chapterIndex has no title"
            if (chapter.items.isEmpty()) issues += "chapter $chapterIndex has no items"
            chapter.items.forEachIndexed { itemIndex, item ->
                val where = "chapter $chapterIndex item $itemIndex"
                val candidate = candidates[item.candidateId]
                if (candidate == null) issues += "$where uses unknown candidate ${item.candidateId}"
                if (!chosen.add(item.candidateId)) issues += "$where repeats candidate ${item.candidateId}"
                checkFacts("$where why", item.factIds)
                if (item.why.isBlank() || item.watchFor.isBlank() || item.masteryCheck.isBlank()) issues += "$where has blank coaching text"
                if (candidate != null) {
                    val allowedMoves = candidate.facts["moves"].orEmpty().split(' ').filter { it.isNotBlank() }.toSet()
                    val allowedFens = candidate.facts["fen"].orEmpty().let { setOf(it).filter(String::isNotBlank).toSet() }
                    listOf(item.why, item.watchFor, item.masteryCheck).forEach { text ->
                        fen.findAll(text).map { it.value }.filter { it !in allowedFens }.forEach { issues += "$where invents FEN $it" }
                        uci.findAll(text).map { it.value }.filter { it !in allowedMoves }.forEach { issues += "$where invents move $it" }
                    }
                }
            }
        }
        val allowedNumbers = pack.profile.values.flatMap(number::findAll).map { it.value }.toSet() +
            pack.facts.flatMap { it.values.filterKeys { key -> key != "fen" && key != "moves" }.values }.flatMap(number::findAll).map { it.value }
        listOf(course.goal) + course.chapters.flatMap { listOf(it.title) + it.items.flatMap { i -> listOf(i.why, i.watchFor, i.masteryCheck) } }
            .flatMap { number.findAll(it).map { m -> m.value } }.filter { it !in allowedNumbers }.forEach { issues += "invented number $it" }
        return CourseDesignFailure(issues.distinct()) .takeIf { issues.isNotEmpty() }
    }
}

/** Performs the initial call and one repair retry. A failure never leaks model text to the UI. */
class CourseDesigner(private val client: LlmClient, private val settings: CoachSettings, private val timeoutMs: Long = 30_000) {
    suspend fun design(pack: CourseFactPack): CourseDesignResult {
        var attempts = 0
        var lastText = ""
        var requestText = CourseDesignPrompt.render(pack)
        repeat(2) { pass ->
            attempts = pass + 1
            val answer = try {
                withTimeoutOrNull(timeoutMs) {
                    client.stream(LlmRequest(
                        system = "You are Nadeem designing a grounded personal chess course. The JSON contract is strict. Never call tools.",
                        items = listOf(ChatItem.User(requestText)), tools = emptyList(), settings = settings, allowTools = false,
                        maxOutputTokens = minOf(settings.maxOutputTokens, 4_096),
                    )).filterIsInstance<LlmEvent.Completed>().lastOrNull()
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (answer == null || answer.stopReason != StopReason.END_TURN || answer.text.isBlank()) return CourseDesignResult(null, CourseDesignFailure(listOf("model call did not return a complete JSON answer")), attempts)
            lastText = answer.text
            val parsed = runCatching { CourseDesignJson.parse(answer.text) }.getOrElse { error ->
                if (pass == 0) { requestText = CourseDesignPrompt.repair(pack, listOf("invalid JSON: ${error.message.orEmpty()}"), answer.text); return@repeat }
                return CourseDesignResult(null, CourseDesignFailure(listOf("invalid JSON: ${error.message.orEmpty()}")), attempts)
            }
            val failure = CourseDesignValidator.validate(parsed, pack)
            if (failure == null) return CourseDesignResult(parsed.copy(provider = settings.provider.name.lowercase(), model = settings.model), attempts = attempts)
            if (pass == 0) requestText = CourseDesignPrompt.repair(pack, failure.reasons, lastText)
            else return CourseDesignResult(null, failure, attempts)
        }
        return CourseDesignResult(null, CourseDesignFailure(listOf("course design failed after repair")), attempts)
    }
}
