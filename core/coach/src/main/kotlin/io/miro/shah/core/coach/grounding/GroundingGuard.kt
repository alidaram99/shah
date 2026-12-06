package io.miro.shah.core.coach.grounding

import io.miro.shah.core.analysis.VerifiedLine
import io.miro.shah.core.chess.Move
import io.miro.shah.core.chess.Notation
import io.miro.shah.core.chess.Position
import io.miro.shah.core.chess.Rules
import io.miro.shah.core.chess.Side
import io.miro.shah.core.coach.config.CoachLanguage

/** A chess line found in the model's text that is legal from a known position. */
data class CheckedLine(val text: String, val line: VerifiedLine, val engineBacked: Boolean)

sealed interface GroundingIssue {
    val text: String
    /** A number that looks like an evaluation, mate distance or percentage that no tool produced. */
    data class UnverifiedNumber(override val text: String) : GroundingIssue
    /** Moves that are not legal from any position the conversation knows. */
    data class IllegalLine(override val text: String) : GroundingIssue
}

data class GroundingResult(val text: String, val lines: List<CheckedLine>, val issues: List<GroundingIssue>) {
    val clean: Boolean get() = issues.isEmpty()
}

/**
 * Hard rule 1 for AI text: every evaluation must come from the engine, and every line shown must be legal.
 *
 * - **Numbers**: signed evaluations ("+1.3", "−0.8"), mate distances ("#3", "M2", "mate in 2", «مات في 2»), decimal
 *   pawn amounts ("1.5 pawns") and percentages must match a value in the [EvidenceLedger] (tolerances there);
 *   otherwise they are replaced by [UNVERIFIED] and reported.
 * - **Moves**: runs of SAN tokens (with optional move numbers, "12... Nxe4 13. Qe2") are replayed with the rules
 *   from every known position (attached position, positions from tool results). A run that is legal from none of
 *   them — or whose `+`/`#` is false — is replaced by a marker and reported. A lone bare square ("e4") is treated
 *   as a square name, not a move, unless it carries a move number or a check sign.
 * - Arabic-Indic digits are normalised to Western digits first (DECISIONS Q3).
 */
class GroundingGuard(private val language: CoachLanguage) {

    fun check(text: String, ledger: EvidenceLedger, extraPositions: List<Position> = emptyList()): GroundingResult {
        val src = normaliseDigits(text)
        val edits = ArrayList<Edit>()
        val lines = ArrayList<CheckedLine>()
        val issues = ArrayList<GroundingIssue>()
        val positions by lazy(LazyThreadSafetyMode.NONE) { (extraPositions + ledger.positions()).distinctBy { it.fen } }

        for (run in runs(src)) {
            if (!run.needsCheck) continue
            val found = validate(run, positions)
            if (found != null) {
                lines += CheckedLine(src.substring(run.start, run.end), found, ledger.backs(Position.fromFen(found.startFen), found.uci))
            } else {
                issues += GroundingIssue.IllegalLine(src.substring(run.start, run.end))
                edits += Edit(run.start, run.end, if (language == CoachLanguage.AR) ILLEGAL_AR else ILLEGAL_EN)
            }
        }
        val taken = edits.map { it.start until it.end }
        fun free(r: IntRange) = taken.none { it.first <= r.last && r.first <= it.last }

        fun flag(range: IntRange, ok: Boolean) {
            if (ok || !free(range)) return
            issues += GroundingIssue.UnverifiedNumber(src.substring(range))
            edits += Edit(range.first, range.last + 1, UNVERIFIED)
        }
        SIGNED.findAll(src).forEach { m ->
            val v = m.groupValues[2].replace(',', '.').toDouble()
            flag(m.range, ledger.knowsPawns(v) || (v % 1.0 == 0.0 && ledger.knowsMaterial(v.toInt())))
        }
        PAWNS.findAll(src).forEach { m -> flag(m.range, ledger.knowsPawns(m.groupValues[1].replace(',', '.').toDouble())) }
        PERCENT.findAll(src).forEach { m -> flag(m.range, ledger.knowsPercent(m.groupValues[1].replace(',', '.').toDouble())) }
        for (re in MATES) re.findAll(src).forEach { m -> flag(m.range, ledger.knowsMate(m.groupValues[1].toInt())) }

        val out = StringBuilder(src)
        for (e in edits.sortedByDescending { it.start }) out.replace(e.start, e.end, e.replacement)
        return GroundingResult(out.toString(), lines, issues)
    }

    private data class Edit(val start: Int, val end: Int, val replacement: String)

    private class Run(val start: Int, val end: Int, val san: List<String>, val number: Int?, val blackToMove: Boolean?) {
        val needsCheck: Boolean get() = san.size >= 2 || (san.size == 1 && (number != null || !BARE.matches(san[0])))
    }

    /** Maximal runs of SAN tokens and move numbers separated only by whitespace. */
    private fun runs(text: String): List<Run> {
        val out = ArrayList<Run>()
        var start = -1; var end = -1
        var san = ArrayList<String>()
        var number: Int? = null; var black: Boolean? = null
        fun close() {
            if (san.isNotEmpty()) out += Run(start, end, san, number, black)
            start = -1; san = ArrayList(); number = null; black = null
        }
        for (m in TOKEN.findAll(text)) {
            if (start >= 0 && !GAP.matches(text.substring(end, m.range.first))) close()
            val num = m.groups[1]
            if (num != null) {
                if (san.isEmpty()) {
                    if (start < 0) start = m.range.first
                    number = num.value.toInt(); black = m.groupValues[2] != "."
                }
            } else {
                if (start < 0) start = m.range.first
                san += m.groupValues[3]
            }
            end = m.range.last + 1
        }
        close()
        // A run made only of a number has no SAN and was dropped; trim a trailing number from the span.
        return out
    }

    private fun validate(run: Run, positions: List<Position>): VerifiedLine? {
        val hinted = if (run.number != null && run.blackToMove != null) positions.filter {
            it.fullmoveNumber == run.number && (it.sideToMove == Side.BLACK) == run.blackToMove
        } else emptyList()
        for (p in hinted + positions) replay(p, run.san)?.let { return it }
        return null
    }

    private fun replay(start: Position, san: List<String>): VerifiedLine? {
        val uci = Notation.uciLine(start, san) ?: return null
        var pos = start
        for ((i, u) in uci.withIndex()) {
            pos = Rules.play(pos, Move.parse(u)!!)
            val token = san[i]
            if (token.endsWith("#") && !pos.isCheckmate) return null
            if (token.endsWith("+") && !pos.inCheck) return null
        }
        return VerifiedLine.of(start, uci)
    }

    companion object {
        const val UNVERIFIED = "[?]"
        const val ILLEGAL_AR = "[نقلات غير صحيحة حُذفت]"
        const val ILLEGAL_EN = "[illegal moves removed]"

        private const val SAN = "(?:O-O-O|O-O|0-0-0|0-0|[KQRBN][a-h]?[1-8]?x?[a-h][1-8]|[a-h]x[a-h][1-8](?:=?[QRBN])?|[a-h][1-8](?:=?[QRBN])?)[+#]?"
        private val TOKEN = Regex("(?<![A-Za-z0-9.+\\-−])(\\d{1,3})\\s?(\\.\\.\\.|…|\\.)(?!\\d)|(?<![A-Za-z0-9])($SAN)[!?]{0,2}(?![A-Za-z0-9])")
        private val GAP = Regex("[\\s\\u200E\\u200F\\u2066-\\u2069]*")
        private val BARE = Regex("[a-h][1-8]")

        private val SIGNED = Regex("(?<![\\w.+\\-−–])([+\\-−–])(\\d{1,2}(?:[.,]\\d{1,2})?)(?!\\d)(?![%٪])(?![.,]\\d)")
        private val PAWNS = Regex("(?<![\\w.])(\\d{1,2}[.,]\\d{1,2})\\s*(?:pawns?|بيدق|بيادق)", RegexOption.IGNORE_CASE)
        private val PERCENT = Regex("(?<![\\w.])(\\d{1,3}(?:[.,]\\d{1,2})?)\\s?[%٪]")
        private val MATES = listOf(
            Regex("(?<![\\w#])#\\s?-?(\\d{1,2})(?!\\d)"),
            Regex("(?<![A-Za-z0-9])M(\\d{1,2})(?![A-Za-z0-9])"),
            Regex("(?i)mate in (\\d{1,2})(?!\\d)"),
            Regex("مات\\s*(?:في|بـ|ب)\\s*(\\d{1,2})"),
        )

        fun normaliseDigits(s: String): String {
            if (s.none { it in '٠'..'٬' || it in '۰'..'۹' }) return s
            return buildString(s.length) {
                for (c in s) append(when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    '٫' -> '.' // Arabic decimal separator
                    '٬' -> ',' // Arabic thousands separator
                    else -> c
                })
            }
        }
    }
}

/**
 * Applies [GroundingGuard] to streamed text sentence by sentence, so nothing unchecked reaches the screen: text is
 * held until a sentence boundary (newline, or `.`/`!`/`?`/`؟` after a letter and before a space) and released
 * checked. [flush] releases the rest at the end of a step.
 */
class StreamingGuard(
    private val guard: GroundingGuard,
    private val ledger: EvidenceLedger,
    private val extraPositions: () -> List<Position> = { emptyList() },
) {
    private val buffer = StringBuilder()
    val lines = ArrayList<CheckedLine>()
    val issues = ArrayList<GroundingIssue>()

    fun push(delta: String): String {
        buffer.append(delta)
        val cut = lastBoundary()
        if (cut <= 0) return if (buffer.length > MAX_HOLD) flush() else ""
        val ready = buffer.substring(0, cut)
        buffer.delete(0, cut)
        return checked(ready)
    }

    fun flush(): String {
        if (buffer.isEmpty()) return ""
        val ready = buffer.toString()
        buffer.clear()
        return checked(ready)
    }

    private fun checked(text: String): String {
        val r = guard.check(text, ledger, extraPositions())
        lines += r.lines; issues += r.issues
        return r.text
    }

    private fun lastBoundary(): Int {
        for (i in buffer.length - 2 downTo 0) {
            val c = buffer[i]
            if (c == '\n') return i + 1
            if ((c == '.' || c == '!' || c == '?' || c == '؟') && buffer[i + 1].isWhitespace() && i > 0 && buffer[i - 1].isLetter() &&
                !buffer[i - 1].isDigit()) return i + 1
        }
        return -1
    }

    private companion object { const val MAX_HOLD = 2_000 }
}
