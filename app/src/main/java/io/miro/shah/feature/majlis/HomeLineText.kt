package io.miro.shah.feature.majlis

/**
 * The home line is the first thing he reads, so a reason that ends in a move list ("…: 5… Qxg2 6. Nxh8 7. Be2 …") keeps
 * only its first move and an ellipsis; the full line is one tap away in Review (wave9 emulator check D5).
 * Move lists usually come wrapped in bidi isolates, so those are tolerated and re-closed.
 * Code points are written as numbers on purpose: invisible bidi characters in source are easy to break.
 */
internal object HomeLineText {
    private val LRM = Char(0x200E); private val RLM = Char(0x200F)
    private val LRE = Char(0x202A); private val RLE = Char(0x202B); private val PDF = Char(0x202C)
    private val LRO = Char(0x202D); private val RLO = Char(0x202E)
    private val LRI = Char(0x2066); private val FSI = Char(0x2068); private val PDI = Char(0x2069)
    private val ELLIPSIS = Char(0x2026); private val ARABIC_COMMA = Char(0x060C)

    private fun isBidi(c: Char) = c in LRM..RLM || c in LRE..RLO || c in LRI..PDI
    private val bidiClass = "$LRM$RLM$LRE-$RLO$LRI-$PDI"

    // ":" (or the Arabic comma), optional bidi marks, then the first move: number, dots, SAN.
    private val firstMove = Regex(
        "[:$ARABIC_COMMA]" + "\\s*[" + bidiClass + "]*" +
            "(\\d+\\s*(?:\\.\\.\\.|" + ELLIPSIS + "|\\.)\\s*[^\\s" + bidiClass + "]+)",
    )

    fun shortenMoveList(reason: String): String {
        val m = firstMove.find(reason) ?: return reason
        val end = m.range.last + 1
        val prefix = reason.substring(0, end)
        val rest = reason.substring(end).filterNot(::isBidi).trim()
        val openIsolates = (prefix.count { it in LRI..FSI } - prefix.count { it == PDI }).coerceAtLeast(0)
        val openEmbeds = (prefix.count { it == LRE || it == RLE || it == LRO || it == RLO } - prefix.count { it == PDF }).coerceAtLeast(0)
        val tail = if (rest.isEmpty() || rest == ".") rest else " $ELLIPSIS"
        if (openIsolates == 0 && openEmbeds == 0) {
            // Not isolated by the caller: isolate the move and its ellipsis, so in an Arabic line "5… Qxg2 …" stays in order.
            val move = m.groups[1]!!
            val san = move.value.trimEnd('.')
            val sentenceEnd = san.length < move.value.length || rest == "."
            val more = if (rest.isEmpty() || rest == ".") "" else " $ELLIPSIS"
            return reason.substring(0, move.range.first) + LRI + san + more + PDI + (if (sentenceEnd) "." else "")
        }
        return prefix + tail + PDF.toString().repeat(openEmbeds) + PDI.toString().repeat(openIsolates)
    }
}
