package io.miro.shah.core.coach.trust

import io.miro.shah.core.chess.Side
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Data minimiser (M21): what goes to the AI provider carries no usernames unless the user allowed names.
 * The player's own handles become [STUDENT], each opponent becomes "opponent-1", "opponent-2", … (stable for the
 * session, so the model can still tell games apart). Links and "chess.com" are removed from free text.
 * [restore] puts opponents' real names back into the answer shown on the phone; the student stays "you".
 *
 * One instance per chat session. Thread-safe.
 */
class Minimizer(private val keepNames: Boolean, private val book: NameBook = NameBook(), ownNames: Collection<String> = emptyList()) {
    private val aliases get() = book.aliases // lower-case real name → alias
    private val realByAlias get() = book.realByAlias

    init {
        ownNames.forEach { registerOwn(it) }
    }

    fun registerOwn(name: String?) = synchronized(book) {
        val n = name?.trim()?.takeIf { it.length >= 2 } ?: return@synchronized
        aliases[n.lowercase()] = STUDENT
    }

    private fun aliasFor(name: String, own: Boolean): String = synchronized(book) {
        val key = name.trim().lowercase()
        aliases[key]?.let { return@synchronized it }
        if (own) { aliases[key] = STUDENT; return@synchronized STUDENT }
        val alias = "opponent-${realByAlias.size + 1}"
        aliases[key] = alias
        realByAlias[alias] = name.trim()
        alias
    }

    /** A player name field: [own] = the student's side in that game. */
    fun name(name: String?, own: Boolean): String? {
        if (name.isNullOrBlank()) return name
        if (keepNames) return name
        return aliasFor(name, own)
    }

    /** Free text to the provider (question, attachment label, string fields of tool results). */
    fun text(s: String): String {
        var out = URL.replace(s, "[link]")
        out = CHESS_COM.replace(out, "")
        if (keepNames) return out
        val known = synchronized(book) { aliases.toList() }
        // Longest names first so "ali_99x" is replaced before "ali".
        known.sortedByDescending { it.first.length }.forEach { (real, alias) ->
            out = Regex("(?<![\\p{L}\\p{N}_-])" + Regex.escape(real) + "(?![\\p{L}\\p{N}_-])", RegexOption.IGNORE_CASE).replace(out, alias)
        }
        return out
    }

    /**
     * A tool result: "white"/"black" fields are aliased (the student's colour from "student_plays"), every other
     * string goes through [text].
     */
    fun json(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> {
            val studentPlays = (element["student_plays"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            JsonObject(element.mapValues { (k, v) ->
                if ((k == "white" || k == "black") && v is JsonPrimitive && v.isString) {
                    JsonPrimitive(name(v.content, own = studentPlays == k) ?: v.content)
                } else if ((k == "id" || k == "game_id") && v is JsonPrimitive && v.isString) {
                    JsonPrimitive(gameId(v.content))
                } else if (k in STRUCTURAL) v else json(v)
            })
        }
        is JsonArray -> JsonArray(element.map(::json))
        is JsonPrimitive -> if (element.isString) JsonPrimitive(text(element.content)) else element
    }

    /** A game id toward the provider: "game-N" when names are hidden (the key can point to a public game page). */
    fun gameId(id: String): String {
        if (keepNames) return id
        return synchronized(book) {
            book.gameAliases.entries.firstOrNull { it.value == id }?.key
                ?: "game-${book.gameAliases.size + 1}".also { book.gameAliases[it] = id }
        }
    }

    /** The real game id for a [gameId] alias (or the input itself). */
    fun realGameId(id: String): String = synchronized(book) { book.gameAliases[id.trim()] } ?: id

    /** Puts opponents' names back for display on the phone (only when names were hidden). */
    fun restore(s: String): String {
        if (keepNames) return s
        val map = synchronized(book) { realByAlias.toMap() }
        if (map.isEmpty()) return s
        return ALIAS.replace(s) { m -> map[m.value.lowercase()] ?: m.value }
    }

    companion object {
        const val STUDENT = "the-student"
        private val URL = Regex("""(?i)\b(?:https?://|www\.)\S+""")
        private val CHESS_COM = Regex("""(?i)\bchess\.com\b""")
        /** Ids, positions and moves are passed through untouched (a username like "e4" must not hit a move). */
        private val STRUCTURAL = setOf("id", "game_id", "fen", "fen_before", "start_fen", "moves", "move", "line", "lines",
            "best_move", "better_move", "best_line", "first_move", "strongest_reply", "threat_now", "threat_before_the_move",
            "san", "uci", "eval", "best_eval", "played_eval", "result", "squares", "targets", "piece", "theme", "themes")
        private val ALIAS = Regex("""(?i)\bopponent-\d+\b""")

        fun sideKey(side: Side) = side.name.lowercase()
    }
}

/**
 * The pseudonyms of one chat session. Persisted with the session ([io.miro.shah.core.coach.agent.SessionSnapshot])
 * so "opponent-1" means the same person for the whole conversation, also after a retry or restore.
 */
class NameBook(state: NameBookState = NameBookState()) {
    internal val aliases = LinkedHashMap(state.aliases)
    internal val realByAlias = LinkedHashMap(state.realByAlias)
    internal val gameAliases = LinkedHashMap(state.gameAliases)

    fun snapshot(): NameBookState = synchronized(this) {
        NameBookState(LinkedHashMap(aliases), LinkedHashMap(realByAlias), LinkedHashMap(gameAliases))
    }
}

@kotlinx.serialization.Serializable
data class NameBookState(
    val aliases: Map<String, String> = emptyMap(),
    val realByAlias: Map<String, String> = emptyMap(),
    /** "game-N" → real game id. */
    val gameAliases: Map<String, String> = emptyMap(),
)
