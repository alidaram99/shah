package io.miro.shah.feature.puzzles

import io.miro.shah.R

/** Lichess puzzle theme key → plain-language name (AR/EN string). Unknown themes fall back to a readable form of the key. */
object PuzzleThemes {
    private val names: Map<String, Int> = mapOf(
        "hangingPiece" to R.string.puzzle_theme_hanging_piece,
        "fork" to R.string.puzzle_theme_fork,
        "pin" to R.string.puzzle_theme_pin,
        "skewer" to R.string.puzzle_theme_skewer,
        "discoveredAttack" to R.string.puzzle_theme_discovered_attack,
        "doubleCheck" to R.string.puzzle_theme_double_check,
        "defensiveMove" to R.string.puzzle_theme_defensive_move,
        "backRankMate" to R.string.puzzle_theme_back_rank_mate,
        "mate" to R.string.puzzle_theme_mate,
        "mateIn1" to R.string.puzzle_theme_mate_in_1,
        "mateIn2" to R.string.puzzle_theme_mate_in_2,
        "mateIn3" to R.string.puzzle_theme_mate_in_3,
        "smotheredMate" to R.string.puzzle_theme_smothered_mate,
        "trappedPiece" to R.string.puzzle_theme_trapped_piece,
        "sacrifice" to R.string.puzzle_theme_sacrifice,
        "deflection" to R.string.puzzle_theme_deflection,
        "attraction" to R.string.puzzle_theme_attraction,
        "clearance" to R.string.puzzle_theme_clearance,
        "interference" to R.string.puzzle_theme_interference,
        "intermezzo" to R.string.puzzle_theme_intermezzo,
        "capturingDefender" to R.string.puzzle_theme_capturing_defender,
        "xRayAttack" to R.string.puzzle_theme_x_ray_attack,
        "quietMove" to R.string.puzzle_theme_quiet_move,
        "zugzwang" to R.string.puzzle_theme_zugzwang,
        "exposedKing" to R.string.puzzle_theme_exposed_king,
        "kingsideAttack" to R.string.puzzle_theme_kingside_attack,
        "queensideAttack" to R.string.puzzle_theme_queenside_attack,
        "attackingF2F7" to R.string.puzzle_theme_attacking_f_2_f_7,
        "advancedPawn" to R.string.puzzle_theme_advanced_pawn,
        "promotion" to R.string.puzzle_theme_promotion,
        "endgame" to R.string.puzzle_theme_endgame,
        "middlegame" to R.string.puzzle_theme_middlegame,
        "opening" to R.string.puzzle_theme_opening,
        "pawnEndgame" to R.string.puzzle_theme_pawn_endgame,
        "rookEndgame" to R.string.puzzle_theme_rook_endgame,
        "short" to R.string.puzzle_theme_short,
        "long" to R.string.puzzle_theme_long,
        "oneMove" to R.string.puzzle_theme_one_move,
        "crushing" to R.string.puzzle_theme_crushing,
        "advantage" to R.string.puzzle_theme_advantage,
        "equality" to R.string.puzzle_theme_equality,
        "enPassant" to R.string.puzzle_theme_en_passant,
        "castling" to R.string.puzzle_theme_castling,
    )

    fun nameRes(theme: String): Int? = names[theme]

    /** "discoveredAttack" → "discovered attack" (fallback only). */
    fun fallback(theme: String): String = theme.replace(Regex("([a-z])([A-Z0-9])"), "$1 $2").lowercase()

    val known: Set<String> get() = names.keys
}
