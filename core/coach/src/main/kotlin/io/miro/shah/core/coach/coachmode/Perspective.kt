package io.miro.shah.core.coach.coachmode

import io.miro.shah.core.chess.Side

/**
 * R16 (CHARTER): every explanation speaks to Ali in the second person as the player of HIS colour; the other colour is
 * "your opponent" / «خصمك». This is the one rule for who "you" is, used by every text source that names sides
 * (Review, coach mode, the home line, the report, the chat tools and the LLM context).
 *
 * When the game does not know his colour (a PGN imported without his username, `myColor == null`), White is him and
 * Black is the opponent: the same rule `ReviewBuilder.header` already used for the player strips, the Games list,
 * the home and the report (STATUS 2026-12-07 07:45 note), so the words never disagree with the strips.
 */
object Perspective {
    /** Ali's side in a game whose stored colour is [mySide] (null = unknown → White). */
    fun you(mySide: Side?): Side = mySide ?: Side.WHITE

    /** The same for the stored `myColor` text ("white" / "black" / null). */
    fun you(myColor: String?): Side = if (myColor.equals("black", ignoreCase = true)) Side.BLACK else Side.WHITE
}
