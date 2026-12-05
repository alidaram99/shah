package io.miro.shah.core.chess

/* Raw PGN syntax tree, ported from chesskey Build 58 `pgn/Pgn.kt` (study-data extension removed). */

/** One move as written in a PGN, with the comments, NAGs and alternatives attached to it. */
class RawPgnMove(val san: String) {
    /** Comments written before this move, e.g. at the start of a variation. */
    val startingComments = mutableListOf<String>()
    val nags = mutableListOf<Int>()
    val comments = mutableListOf<String>()
    /** Alternatives to this move from the same parent position, in source order. */
    val variations = mutableListOf<List<RawPgnMove>>()
}

data class PgnTag(val name: String, val value: String)

class RawPgnGame(
    val tags: List<PgnTag>,
    val gameComments: List<String>,
    val moves: List<RawPgnMove>,
    /** The termination marker written after the movetext: 1-0, 0-1, 1/2-1/2 or *. */
    val termination: String,
) {
    fun tag(name: String): String? = tags.firstOrNull { it.name.equals(name, ignoreCase = true) }?.value
}

sealed interface PgnRecord {
    val index: Int
    /** Exact characters of the record as they appear in the source text. */
    val raw: String

    data class Parsed(override val index: Int, override val raw: String, val game: RawPgnGame) : PgnRecord
    data class Malformed(override val index: Int, override val raw: String, val reason: String, val offset: Int) : PgnRecord
}

class PgnException(message: String, val position: Int) : Exception(message)

/**
 * Bounded PGN reader. Multi-game files are split into records; a malformed record yields a reason
 * and the reader resynchronizes at the next tag section, so valid neighbours are kept.
 */
object PgnParser {
    const val MAX_CHARS = 16 * 1024 * 1024
    const val MAX_VARIATION_DEPTH = 64
    const val MAX_TOKENS_PER_GAME = 200_000
    const val MAX_COMMENT_CHARS = 64 * 1024

    private val resultTokens = setOf("1-0", "0-1", "1/2-1/2", "*")
    private val suffixNags = mapOf("!" to 1, "?" to 2, "!!" to 3, "??" to 4, "!?" to 5, "?!" to 6)
    private val moveNumber = Regex("^\\d+\\.+")
    private val suffixPattern = Regex("[!?]{1,2}$")
    private val whitespace = Regex("\\s+")
    private val tagLine = Regex("(?m)^[ \\t]*\\[[A-Za-z0-9_]+\\s+\"")
    /** A blank line followed by a tag pair: the start of the next record in a multi-game file. */
    private val recordBoundary = Regex("\\n[ \\t]*\\r?\\n[ \\t]*\\[[A-Za-z0-9_]+[ \\t]+\"")
    private const val BOM = '\uFEFF'

    fun parse(text: String): List<PgnRecord> {
        require(text.length <= MAX_CHARS) { "PGN text exceeds ${MAX_CHARS / (1024 * 1024)} MiB" }
        val records = mutableListOf<PgnRecord>()
        var pos = if (text.firstOrNull() == BOM) 1 else 0
        var index = 0
        while (true) {
            pos = skipInterGame(text, pos)
            if (pos >= text.length) break
            val start = pos
            val reader = GameReader(text, start)
            try {
                val game = reader.readGame()
                // A balanced comment wins unless that reading makes the record invalid. In an
                // unterminated comment, a following game's own comment can look like the first close.
                if (reader.possibleCommentBoundary != null &&
                    (game.tag("Result")?.trim()?.let { it != game.termination } == true ||
                        PgnBuilder.build(game, allowUnfinished = true) is PgnBuild.Rejected)
                ) throw PgnException("Comment is not closed before the next record", reader.pos)
                records += PgnRecord.Parsed(index, text.substring(start, reader.pos).trim(), game)
                pos = reader.pos
            } catch (e: PgnException) {
                val end = resync(text, maxOf(reader.possibleCommentBoundary ?: e.position, start + 1))
                records += PgnRecord.Malformed(index, text.substring(start, end).trim(), e.message ?: "Malformed PGN", e.position)
                pos = end
            }
            index++
        }
        return records
    }

    private fun skipInterGame(text: String, from: Int): Int {
        var i = from
        while (i < text.length) {
            val c = text[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '%' && (i == 0 || text[i - 1] == '\n' || text[i - 1] == BOM)) { i = lineEnd(text, i); continue }
            break
        }
        return i
    }

    private fun lineEnd(text: String, from: Int): Int {
        val nl = text.indexOf('\n', from)
        return if (nl < 0) text.length else nl + 1
    }

    /** Next position after [from] where a line starts with a tag pair, or the end of text. */
    private fun resync(text: String, from: Int): Int {
        return tagLine.find(text, from.coerceAtMost(text.length))?.range?.first ?: text.length
    }

    private class GameReader(val s: String, var pos: Int) {
        private var tokens = 0
        var possibleCommentBoundary: Int? = null
            private set

        fun readGame(): RawPgnGame {
            val tags = mutableListOf<PgnTag>()
            while (true) {
                skipSpace()
                if (pos < s.length && s[pos] == '[') tags += readTag() else break
            }
            val gameComments = mutableListOf<String>()
            val result = StringBuilder()
            val moves = readLine(0, gameComments, result)
            if (tags.isEmpty() && moves.isEmpty()) throw PgnException("No tags or moves", pos)
            return RawPgnGame(tags, gameComments, moves, result.toString())
        }

        private fun skipSpace() {
            while (pos < s.length) {
                val c = s[pos]
                if (c.isWhitespace()) pos++
                else if (c == '%' && (pos == 0 || s[pos - 1] == '\n')) {
                    pos = lineEnd(s, pos)
                }
                else break
            }
        }

        private fun readTag(): PgnTag {
            val open = pos
            pos++ // [
            skipSpace()
            val nameStart = pos
            while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] == '_')) pos++
            if (pos == nameStart) throw PgnException("Tag without a name", open)
            val name = s.substring(nameStart, pos)
            skipSpace()
            if (pos >= s.length || s[pos] != '"') throw PgnException("Tag [$name] has no quoted value", open)
            pos++
            val value = StringBuilder()
            while (true) {
                if (pos >= s.length || s[pos] == '\n') throw PgnException("Unterminated value in tag [$name]", open)
                val c = s[pos++]
                if (c == '\\' && pos < s.length && (s[pos] == '"' || s[pos] == '\\')) value.append(s[pos++])
                else if (c == '"') break
                else value.append(c)
            }
            skipSpace()
            if (pos >= s.length || s[pos] != ']') throw PgnException("Tag [$name] is not closed", open)
            pos++
            return PgnTag(name, value.toString())
        }

        private fun atLineStart(): Boolean {
            var i = pos - 1
            while (i >= 0 && (s[i] == ' ' || s[i] == '\t')) i--
            return i < 0 || s[i] == '\n' || s[i] == '\r'
        }

        /** Reads moves until ')' (depth > 0) or a termination marker (depth 0). */
        private fun readLine(depth: Int, leading: MutableList<String>, result: StringBuilder): List<RawPgnMove> {
            val moves = mutableListOf<RawPgnMove>()
            val pendingStart = if (depth == 0) leading else mutableListOf()
            while (true) {
                skipSpace()
                if (++tokens > MAX_TOKENS_PER_GAME) throw PgnException("Game exceeds $MAX_TOKENS_PER_GAME tokens", pos)
                if (pos >= s.length) {
                    throw PgnException(if (depth > 0) "Variation is not closed" else "Missing game termination marker", pos)
                }
                when (val c = s[pos]) {
                    '{' -> {
                        val close = s.indexOf('}', pos + 1)
                        if (close < 0) throw PgnException("Comment is not closed", pos)
                        val comment = s.substring(pos + 1, close)
                        if (possibleCommentBoundary == null) {
                            possibleCommentBoundary = recordBoundary.find(comment)?.range?.first?.plus(pos + 1)
                        }
                        val text = comment.trim().replace(whitespace, " ")
                        if (text.length > MAX_COMMENT_CHARS) throw PgnException("Comment is too long", pos)
                        pos = close + 1
                        if (text.isNotEmpty()) (if (moves.isEmpty()) pendingStart else moves.last().comments).add(text)
                    }
                    ';' -> {
                        val end = lineEnd(s, pos)
                        val text = s.substring(pos + 1, end).trim()
                        pos = end
                        if (text.isNotEmpty()) (if (moves.isEmpty()) pendingStart else moves.last().comments).add(text)
                    }
                    '(' -> {
                        if (moves.isEmpty()) throw PgnException("Variation before any move", pos)
                        if (depth + 1 > MAX_VARIATION_DEPTH) throw PgnException("Variations nested deeper than $MAX_VARIATION_DEPTH", pos)
                        pos++
                        val variation = readLine(depth + 1, mutableListOf(), result)
                        if (variation.isNotEmpty()) moves.last().variations += variation
                    }
                    ')' -> {
                        if (depth == 0) throw PgnException("Unexpected ')'", pos)
                        pos++
                        return moves
                    }
                    '$' -> {
                        val start = ++pos
                        while (pos < s.length && s[pos].isDigit()) pos++
                        val nag = s.substring(start, pos).toIntOrNull()
                        if (nag == null || nag > 255) throw PgnException("Invalid NAG", start - 1)
                        if (moves.isEmpty()) throw PgnException("NAG before any move", start - 1)
                        moves.last().nags += nag
                    }
                    '[' -> {
                        if (depth == 0 && atLineStart()) throw PgnException("Missing game termination marker", pos)
                        throw PgnException("Unexpected '['", pos)
                    }
                    else -> {
                        val start = pos
                        while (pos < s.length && !s[pos].isWhitespace() && s[pos] !in "{}();[]$") pos++
                        if (pos == start) throw PgnException("Unexpected character '$c'", pos)
                        var token = s.substring(start, pos)
                        if (token in resultTokens) {
                            if (depth > 0) throw PgnException("Termination marker inside a variation", start)
                            result.append(token)
                            return moves
                        }
                        // Move numbers, possibly glued to the move: "12.", "12...", "12.Nf3".
                        token = token.replace(moveNumber, "")
                        if (token.isEmpty() || token.all { it == '.' }) continue
                        if (token.all { it.isDigit() }) continue // bare move number without a dot
                        suffixNags[token]?.let { nag ->
                            if (moves.isEmpty()) throw PgnException("Annotation before any move", start)
                            moves.last().nags += nag
                            continue
                        }
                        val suffix = suffixPattern.find(token)?.value
                        val san = if (suffix != null) token.dropLast(suffix.length) else token
                        if (san.isEmpty() || !san.first().let { it.isLetter() || it == '0' }) {
                            throw PgnException("Unrecognized token '$token'", start)
                        }
                        val move = RawPgnMove(san)
                        suffix?.let { suffixNags[it] }?.let { move.nags += it }
                        if (moves.isEmpty() && depth > 0) move.startingComments += pendingStart
                        moves += move
                    }
                }
            }
        }
    }
}
