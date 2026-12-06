package io.miro.shah.feature.session

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** AR/EN text pair from `assets/session/ideas.json`. */
@Serializable
data class LocalText(val ar: String, val en: String) {
    fun get(arabic: Boolean): String = if (arabic) ar else en
}

@Serializable
data class IdeaArrow(val ply: Int, val from: String, val to: String, val kind: String)

/** A short example for the idea's mini board: ≤ 3 plies from [fen], arrows per ply (0 = the start position). */
@Serializable
data class IdeaExample(val fen: String, val moves: List<String>, val arrows: List<IdeaArrow> = emptyList(), val caption: LocalText)

/** One Learn-step idea (S2a). [puzzleThemes]: Lichess themes for the 3 puzzles, best first. */
@Serializable
data class Idea(
    val pattern: String,
    val puzzleThemes: List<String> = emptyList(),
    val title: LocalText,
    val body: LocalText,
    val playTip: LocalText,
    val example: IdeaExample? = null,
)

@Serializable
data class IdeaFile(val version: Int, val aliases: Map<String, String> = emptyMap(), val ideas: List<Idea>, val fallback: Idea)

/**
 * The written ideas of the Learn step, kept in `assets/session/ideas.json` (not in screens). [forPattern] resolves
 * aliases (e.g. MISSED_FREE_PIECE → HANGING_PIECE); null = no written idea, the screen shows the fallback card
 * (theme name + the generic text).
 */
class IdeaLibrary(val file: IdeaFile) {
    private val byPattern = file.ideas.associateBy { it.pattern }

    fun forPattern(pattern: String?): Idea? {
        pattern ?: return null
        return byPattern[pattern] ?: file.aliases[pattern]?.let(byPattern::get)
    }

    val fallback: Idea get() = file.fallback

    companion object {
        const val ASSET = "session/ideas.json"
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): IdeaLibrary = IdeaLibrary(json.decodeFromString(IdeaFile.serializer(), text))

        @Volatile private var cached: IdeaLibrary? = null

        fun load(context: Context): IdeaLibrary = cached ?: synchronized(this) {
            cached ?: parse(context.assets.open(ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }).also { cached = it }
        }
    }
}
