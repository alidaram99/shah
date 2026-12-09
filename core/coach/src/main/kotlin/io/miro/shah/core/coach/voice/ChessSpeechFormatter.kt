package io.miro.shah.core.coach.voice

import io.miro.shah.core.chess.Side
import kotlin.math.abs

/**
 * Pure-Kotlin speech formatter that turns chess SAN moves, engine evaluations, and Nadeem prose/markdown
 * into natural, TTS-friendly Arabic (clear MSA per R14) or English.
 */
object ChessSpeechFormatter {
    private val BIDI_MARKS = Regex("[\u200E\u200F\u202A-\u202E\u2066-\u2069]")

    private val PIECE_MOVE = Regex("^([KQRBN])([a-h])?([1-8])?(x)?([a-h][1-8])$")
    private val PAWN_CAPTURE = Regex("^([a-h])x([a-h][1-8])(?:=([QRBN]))?$")
    private val PAWN_PUSH = Regex("^([a-h][1-8])(?:=([QRBN]))?$")

    // Eval patterns (run before dash/arrow normalization so signs like -1.8 and -M3 stay intact).
    private val MATE_EVAL_INLINE = Regex("(?<![A-Za-z0-9#])([+-]?)(?:#|M)(\\d{1,2})(?![A-Za-z0-9])")
    private val CP_EVAL_INLINE = Regex("(?<![A-Za-z0-9.])([+-])(\\d{1,2})\\.(\\d{1,2})(?![A-Za-z0-9.%])")

    // Core SAN fragment for numbered moves (allows bare pawn pushes like "1. e4" or "1. e4 e5").
    private const val SAN_CORE =
        "(?:(?:O-O-O|O-O|0-0-0|0-0)" +
            "|[KQRBN][a-h]?[1-8]?x?[a-h][1-8]" +
            "|[a-h]x[a-h][1-8](?:=[QRBN])?" +
            "|[a-h][18]=[QRBN]" +
            "|[a-h][2-7])" +
            "(?:\\+\\+|\\+|#)?" +
            "(?:!!|\\?\\?|!\\?|\\?!|!|\\?)?"

    private val NUMBERED_MOVE_INLINE = Regex(
        "(?<![A-Za-z0-9])(\\d{1,3})\\.(\\.\\.)?\\s*($SAN_CORE)(?:\\s+($SAN_CORE))?(?![A-Za-z0-9=+#!?])",
    )

    // Unambiguous inline SAN (excludes bare 2-char squares like "b4", "e4", "f3" so prose & square mentions stay safe).
    private val INLINE_CASTLE = Regex(
        "(?<![A-Za-z0-9-])(O-O-O|O-O|0-0-0|0-0)(\\+\\+|\\+|#)?(!!|\\?\\?|!\\?|\\?!|!|\\?)?(?![A-Za-z0-9-])",
    )
    private val INLINE_SAN = Regex(
        "(?<![A-Za-z0-9])(" +
            "[KQRBN][a-h]?[1-8]?x?[a-h][1-8](?:\\+\\+|\\+|#)?(?:!!|\\?\\?|!\\?|\\?!|!|\\?)?" +
            "|[a-h]x[a-h][1-8](?:=[QRBN])?(?:\\+\\+|\\+|#)?(?:!!|\\?\\?|!\\?|\\?!|!|\\?)?" +
            "|[a-h][18]=[QRBN](?:\\+\\+|\\+|#)?(?:!!|\\?\\?|!\\?|\\?!|!|\\?)?" +
            "|[a-h][2-7](?:(?:\\+\\+|\\+|#)(?:!!|\\?\\?|!\\?|\\?!|!|\\?)?|(?:!!|\\?\\?|!\\?|\\?!|!|\\?))" +
            ")(?![A-Za-z0-9=])",
    )

    private val MARKDOWN_LINK = Regex("\\[([^\\]]+)]\\([^)]+\\)")
    private val CODE_FENCE = Regex("^\\s*```[A-Za-z0-9_-]*\\s*$")
    private val HEADING_PREFIX = Regex("^\\s*#{1,6}\\s+")
    private val BLOCKQUOTE_PREFIX = Regex("^\\s*>\\s*")
    private val BULLET_PREFIX = Regex("^\\s*[-*•]\\s+")
    private val BOLD_ASTERISK = Regex("\\*\\*([^*]+?)\\*\\*")
    private val BOLD_UNDERSCORE = Regex("__([^_]+?)__")
    private val ITALIC_ASTERISK = Regex("(?<![A-Za-z0-9*])\\*([^*\\n]+?)\\*(?![A-Za-z0-9*])")
    private val ITALIC_UNDERSCORE = Regex("(?<![A-Za-z0-9_])_([^_\\n]+?)_(?![A-Za-z0-9_])")
    private val INLINE_BACKTICK = Regex("`([^`]+)`")
    private val LEFTOVER_MD_BETWEEN_WORDS = Regex("(?<=\\S)(?:\\*\\*|__|\\*|`)\\s*(?=\\S)")
    private val LEFTOVER_MD = Regex("\\*\\*|__|\\*|`")
    private val QUESTION_START = Regex(
        "(?i)(?:^|[.!؟?\\n]\\s*)(?:why|what|should|can|could|would|did|do|does|is|are|how|هل|لماذا|ما|أين|كيف)\\b[^.!؟?\\n]*$",
    )
    private val ARABIC_TATWEEL_JOIN = Regex("([بلوكف])ـ(?=[\\u0621-\\u064A])")
    private val ARROWS = Regex("\\s*(?:-->|->|→|⇒)\\s*")
    private val DASHES = Regex("\\s*(?:—|–|\\s--\\s)\\s*")
    private val ELLIPSIS = Regex("\\.{3}|…")
    private val MULTI_SPACE = Regex("\\s+")

    /**
     * Converts a single SAN move (e.g. `Nxf7+`, `Nbd2`, `R1e2`, `Qh4e1`, `O-O-O`, `e8=Q#`, `exd8=N+`, `Qh4??`)
     * into natural spoken Arabic (MSA) or English. Unrecognized tokens are returned trimmed unchanged.
     */
    fun formatSan(san: String, lang: SpeechLanguage): String {
        val cleaned = stripBidi(san).trim()
        if (cleaned.isEmpty()) return ""
        return parseAndFormatSan(cleaned, lang) ?: cleaned
    }

    /** Returns true if [san] is a structurally valid SAN move token. */
    fun isValidSan(san: String): Boolean {
        val cleaned = stripBidi(san).trim()
        if (cleaned.isEmpty()) return false
        return parseAndFormatSan(cleaned, SpeechLanguage.EN) != null
    }

    /**
     * Converts a White-perspective engine evaluation (`cp` in centipawns, `mate` in moves; positive = White,
     * negative = Black) into natural spoken Arabic (MSA) or English.
     */
    fun formatEval(cp: Int?, mate: Int?, lang: SpeechLanguage): String =
        formatEval(cp, mate, lang, you = null)

    /**
     * Perspective-aware overload of [formatEval]. When [you] is non-null, speaks in second person (R16:
     * "for you" / "for your opponent", "لك" / "لخصمك"); when null, names White/Black.
     */
    fun formatEval(cp: Int?, mate: Int?, lang: SpeechLanguage, you: Side?): String {
        val ar = lang == SpeechLanguage.AR
        if (mate != null) {
            if (mate == 0) return if (ar) "كش مات" else "checkmate"
            val winner = if (mate > 0) Side.WHITE else Side.BLACK
            val moves = abs(mate.toLong()).toInt()
            return if (ar) {
                "كش مات ${forSideAr(winner, you)} في ${movesAr(moves)}"
            } else {
                "mate in $moves ${forSideEn(winner, you)}"
            }
        }
        if (cp == null) return if (ar) "التقييم غير متاح" else "evaluation unavailable"
        val magnitude = abs(cp.toLong())
        if (magnitude < 40L) return if (ar) "الموقف متعادل تقريباً" else "about equal"
        val side = if (cp > 0) Side.WHITE else Side.BLACK
        return if (ar) {
            val strength = when {
                magnitude < 125L -> "أفضلية طفيفة"
                magnitude < 300L -> "أفضلية واضحة"
                else -> "أفضلية حاسمة"
            }
            "$strength ${forSideAr(side, you)}"
        } else {
            val strength = when {
                magnitude < 125L -> "slight advantage"
                magnitude < 300L -> "clear advantage"
                else -> "winning advantage"
            }
            "$strength ${forSideEn(side, you)}"
        }
    }

    /**
     * Transforms any Nadeem explanation, inline verdict, or Review card text into clean TTS speech:
     * strips markdown without gluing words, expands inline SAN moves and evaluations into natural speech
     * without corrupting regular prose, and normalizes arrows, dashes, and whitespace.
     */
    fun formatForSpeech(text: String, lang: SpeechLanguage): String {
        val noBidi = stripBidi(text)
        if (noBidi.isBlank()) return ""

        val ar = lang == SpeechLanguage.AR
        var s = stripMarkdown(noBidi)

        // 1. Expand inline evaluations before dashes/arrows are touched.
        s = MATE_EVAL_INLINE.replace(s) { m ->
            val sign = m.groupValues[1]
            val n = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            val mate = if (sign == "-") -n else n
            formatEval(cp = null, mate = mate, lang = lang)
        }
        s = CP_EVAL_INLINE.replace(s) { m ->
            val sign = if (m.groupValues[1] == "-") -1 else 1
            val whole = m.groupValues[2].toIntOrNull() ?: return@replace m.value
            val fracStr = m.groupValues[3]
            val frac = fracStr.toIntOrNull() ?: return@replace m.value
            val centis = if (fracStr.length == 1) frac * 10 else frac
            val cp = sign * (whole * 100 + centis)
            formatEval(cp = cp, mate = null, lang = lang)
        }

        // 2. Expand numbered moves ("14. Bb5+", "14... Nxf7+", "1. e4 e5").
        s = NUMBERED_MOVE_INLINE.replace(s) { m ->
            val moveNum = m.groupValues[1]
            val firstGroup = m.groups[3] ?: return@replace m.value
            val firstRaw = firstGroup.value
            val secondGroup = m.groups[4]
            val secondRaw = secondGroup?.value.orEmpty()
            val (firstToken, firstTrail) = splitTrailingQuestionMark(
                fullText = s,
                beforeEnd = m.range.first,
                token = firstRaw,
                afterIdx = firstGroup.range.last + 1,
            )
            val firstSpoken = parseAndFormatSan(firstToken, lang) ?: return@replace m.value
            val prefix = if (ar) "النقلة $moveNum، " else "move $moveNum, "
            if (secondGroup != null && secondRaw.isNotEmpty()) {
                val (secondToken, secondTrail) = splitTrailingQuestionMark(
                    fullText = s,
                    beforeEnd = m.range.first,
                    token = secondRaw,
                    afterIdx = secondGroup.range.last + 1,
                )
                val secondSpoken = parseAndFormatSan(secondToken, lang)
                if (secondSpoken != null) {
                    val connector = if (ar) "، ثم " else ", then "
                    return@replace "$prefix$firstSpoken$firstTrail$connector$secondSpoken$secondTrail"
                }
            }
            "$prefix$firstSpoken$firstTrail"
        }

        // 3. Expand standalone castling ("O-O", "O-O-O", "0-0", "0-0-0").
        s = INLINE_CASTLE.replace(s) { m ->
            val (token, trail) = splitTrailingQuestionMark(s, m.range.first, m.value)
            val spoken = parseAndFormatSan(token, lang) ?: return@replace m.value
            "$spoken$trail"
        }

        // 4. Expand unambiguous inline SAN moves (piece moves, pawn captures, promotions, checked/annotated pawn moves).
        s = INLINE_SAN.replace(s) { m ->
            val (token, trail) = splitTrailingQuestionMark(s, m.range.first, m.value)
            val spoken = parseAndFormatSan(token, lang) ?: return@replace m.value
            "$spoken$trail"
        }

        // 5. Clean Arabic tatweel joiners like "بـحصان" -> "بحصان" after SAN expansion.
        if (ar) {
            s = ARABIC_TATWEEL_JOIN.replace(s, "$1")
        }

        // 6. Normalize arrows, dashes, quotes, ellipses, and whitespace for smooth TTS cadence.
        val arrowRepl = if (ar) "، ثم " else ", then "
        val commaRepl = if (ar) "، " else ", "
        s = ARROWS.replace(s, arrowRepl)
        s = DASHES.replace(s, commaRepl)
        s = s.replace("«", "").replace("»", "")
        s = ELLIPSIS.replace(s, commaRepl)

        s = normalizePunctuationAndWhitespace(s, ar)
        return s
    }

    // ------------------------------------------------------------------ internals

    private fun stripBidi(text: String): String = BIDI_MARKS.replace(text, "")

    private fun stripMarkdown(text: String): String {
        val cleanedLines = ArrayList<String>()
        for (rawLine in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if (CODE_FENCE.matches(rawLine)) continue
            var line = rawLine.trim()
            if (line.isEmpty()) continue
            line = HEADING_PREFIX.replace(line, "")
            line = BLOCKQUOTE_PREFIX.replace(line, "")
            line = BULLET_PREFIX.replace(line, "")
            line = MARKDOWN_LINK.replace(line, "$1")
            line = INLINE_BACKTICK.replace(line, "$1")
            line = BOLD_ASTERISK.replace(line, "$1")
            line = BOLD_UNDERSCORE.replace(line, "$1")
            line = ITALIC_ASTERISK.replace(line, "$1")
            line = ITALIC_UNDERSCORE.replace(line, "$1")
            line = LEFTOVER_MD_BETWEEN_WORDS.replace(line, " ")
            line = LEFTOVER_MD.replace(line, "")
            line = line.trim()
            if (line.isNotEmpty()) cleanedLines += line
        }
        if (cleanedLines.isEmpty()) return ""
        return buildString {
            for ((i, line) in cleanedLines.withIndex()) {
                if (i > 0) {
                    val prev = cleanedLines[i - 1]
                    val lastChar = prev.last()
                    if (lastChar !in ".!?؟:;,،؛") append('.')
                    append(' ')
                }
                append(line)
            }
        }
    }

    /**
     * Avoids turning the final '?' of an actual question (e.g. "Why not Nf3?") into a mistake NAG,
     * while preserving '?' as a mistake NAG in annotations (e.g. "14. Kh1? loses a pawn").
     */
    private fun splitTrailingQuestionMark(
        fullText: String,
        beforeEnd: Int,
        token: String,
        afterIdx: Int = beforeEnd + token.length,
    ): Pair<String, String> {
        if (!token.endsWith("?") || token.endsWith("??") || token.endsWith("!?") || token.endsWith("?!")) {
            return token to ""
        }
        val before = fullText.substring(0, beforeEnd)
        val atClauseEnd = afterIdx >= fullText.length || fullText[afterIdx] in " \t\n\r)\"'"
        if (atClauseEnd && QUESTION_START.containsMatchIn(before)) {
            return token.dropLast(1) to "?"
        }
        return token to ""
    }

    private fun parseAndFormatSan(raw: String, lang: SpeechLanguage): String? {
        var core = raw.trim()
        if (core.isEmpty()) return null

        // 1. Trailing NAG annotation (2-char before 1-char).
        val nag = when {
            core.endsWith("!!") -> "!!".also { core = core.dropLast(2) }
            core.endsWith("??") -> "??".also { core = core.dropLast(2) }
            core.endsWith("!?") -> "!?".also { core = core.dropLast(2) }
            core.endsWith("?!") -> "?!".also { core = core.dropLast(2) }
            core.endsWith("!") -> "!".also { core = core.dropLast(1) }
            core.endsWith("?") -> "?".also { core = core.dropLast(1) }
            else -> null
        }

        // 2. Trailing check / double check / checkmate.
        val checkSuffix = when {
            core.endsWith("#") -> "#".also { core = core.dropLast(1) }
            core.endsWith("++") -> "++".also { core = core.dropLast(2) }
            core.endsWith("+") -> "+".also { core = core.dropLast(1) }
            else -> null
        }

        // 3. Optional en passant annotation ("e.p.").
        var enPassant = false
        if (core.endsWith("e.p.", ignoreCase = true)) {
            enPassant = true
            core = core.dropLast(4).trim()
        }

        val ar = lang == SpeechLanguage.AR
        val mainPhrase = when {
            core == "O-O-O" || core == "0-0-0" ->
                if (ar) "تبييت طويل" else "castles queenside"

            core == "O-O" || core == "0-0" ->
                if (ar) "تبييت قصير" else "castles kingside"

            else -> formatStandardMove(core, ar) ?: return null
        }

        val parts = ArrayList<String>(4)
        parts += mainPhrase
        if (enPassant) parts += if (ar) "بالأخذ بالتجاوز" else "en passant"
        when (checkSuffix) {
            "+" -> parts += if (ar) "كش" else "check"
            "++" -> parts += if (ar) "كش مزدوج" else "double check"
            "#" -> parts += if (ar) "كش مات" else "checkmate"
        }
        nag?.let { parts += formatNag(it, ar) }
        val sep = if (ar) "، " else ", "
        return parts.joinToString(sep)
    }

    private fun formatStandardMove(core: String, ar: Boolean): String? {
        PIECE_MOVE.matchEntire(core)?.let { m ->
            val pieceChar = m.groupValues[1][0]
            val disambFile = m.groupValues[2].takeIf { it.isNotEmpty() }
            val disambRank = m.groupValues[3].takeIf { it.isNotEmpty() }
            val capture = m.groupValues[4].isNotEmpty()
            val target = m.groupValues[5]
            val piece = pieceName(pieceChar, ar)
            return if (ar) {
                val fromPart = when {
                    disambFile != null && disambRank != null -> " من $disambFile$disambRank"
                    disambFile != null -> " من العمود $disambFile"
                    disambRank != null -> " من الصف $disambRank"
                    else -> ""
                }
                val action = if (capture) "يأخذ على" else "إلى"
                "$piece$fromPart $action $target"
            } else {
                val fromPart = when {
                    disambFile != null && disambRank != null -> " from $disambFile$disambRank"
                    disambFile != null -> " from $disambFile"
                    disambRank != null -> " from rank $disambRank"
                    else -> ""
                }
                val action = if (capture) "takes" else "to"
                "$piece$fromPart $action $target"
            }
        }

        PAWN_CAPTURE.matchEntire(core)?.let { m ->
            val fromFile = m.groupValues[1]
            val target = m.groupValues[2]
            val promo = m.groupValues[3].firstOrNull()
            if (promo != null && target[1] != '1' && target[1] != '8') return null
            val base = if (ar) "بيدق من العمود $fromFile يأخذ على $target" else "pawn on $fromFile takes $target"
            return appendPromotion(base, promo, ar)
        }

        PAWN_PUSH.matchEntire(core)?.let { m ->
            val target = m.groupValues[1]
            val promo = m.groupValues[2].firstOrNull()
            val rank = target[1]
            if (promo != null && rank != '1' && rank != '8') return null
            if (promo == null && (rank == '1' || rank == '8')) return null
            val base = if (ar) "بيدق إلى $target" else "pawn to $target"
            return appendPromotion(base, promo, ar)
        }

        return null
    }

    private fun appendPromotion(base: String, promo: Char?, ar: Boolean): String {
        if (promo == null) return base
        val promoted = pieceName(promo, ar)
        return if (ar) "$base ويترقّى إلى $promoted" else "$base, promotes to $promoted"
    }

    private fun pieceName(code: Char, ar: Boolean): String = if (ar) {
        when (code) {
            'K' -> "ملك"
            'Q' -> "وزير"
            'R' -> "رخ"
            'B' -> "فيل"
            'N' -> "حصان"
            else -> "بيدق"
        }
    } else {
        when (code) {
            'K' -> "king"
            'Q' -> "queen"
            'R' -> "rook"
            'B' -> "bishop"
            'N' -> "knight"
            else -> "pawn"
        }
    }

    private fun formatNag(nag: String, ar: Boolean): String = if (ar) {
        when (nag) {
            "!!" -> "نقلة رائعة"
            "??" -> "خطأ فادح"
            "!?" -> "نقلة مثيرة للاهتمام"
            "?!" -> "نقلة مشكوك فيها"
            "!" -> "نقلة قوية"
            "?" -> "خطأ"
            else -> ""
        }
    } else {
        when (nag) {
            "!!" -> "brilliant move"
            "??" -> "blunder"
            "!?" -> "interesting move"
            "?!" -> "dubious move"
            "!" -> "good move"
            "?" -> "mistake"
            else -> ""
        }
    }

    private fun forSideEn(side: Side, you: Side?): String = when {
        you == null -> if (side == Side.WHITE) "for White" else "for Black"
        you == side -> "for you"
        else -> "for your opponent"
    }

    private fun forSideAr(side: Side, you: Side?): String = when {
        you == null -> if (side == Side.WHITE) "للأبيض" else "للأسود"
        you == side -> "لك"
        else -> "لخصمك"
    }

    private fun movesAr(n: Int): String = when {
        n == 1 -> "نقلة واحدة"
        n == 2 -> "نقلتين"
        n in 3..10 -> "$n نقلات"
        else -> "$n نقلة"
    }

    private fun normalizePunctuationAndWhitespace(input: String, ar: Boolean): String {
        var s = MULTI_SPACE.replace(input, " ").trim()
        s = s.replace(" ,", ",").replace(" ،", "،").replace(" .", ".")
            .replace(" !", "!").replace(" ?", "?").replace(" ؟", "؟")
            .replace(" :", ":").replace(" ;", ";").replace(" ؛", "؛")
        s = s.replace(Regex(",\\s*,"), ",")
        s = s.replace(Regex("،\\s*،"), "،")
        s = s.replace(Regex("[,،]\\s*\\."), ".")
        s = s.replace(Regex("\\.\\s*\\.+"), ".")
        s = s.replace(Regex("[,،]\\s*([!?؟])"), "$1")
        s = s.replace(Regex("([،,])\\s*([،,])"), if (ar) "،" else ",")
        s = MULTI_SPACE.replace(s, " ").trim()
        s = s.trimEnd(',', '،')
        return s.trim()
    }
}