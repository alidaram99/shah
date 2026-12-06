package io.miro.shah.core.coach.agent

/**
 * Hard rule 2 (no help during a live game), word side: spots "I'm playing right now"-style messages in English,
 * Standard Arabic and Iraqi Arabic. The position side is [io.miro.shah.core.coach.ports.LiveGameCheck]; the system
 * prompt is the third layer.
 */
object LiveGameGuard {
    private val EN = listOf(
        "playing now", "playing right now", "i'm playing", "im playing", "i am playing", "live game", "game in progress",
        "ongoing game", "current game", "during my game", "mid game right now", "my opponent is waiting", "what should i play now",
    )
    private val AR = listOf(
        "العب الان", "العب حاليا", "حاليا العب", "العب هسه", "هسه العب", "دا العب", "داالعب", "دالعب", "مباراه جاريه", "مباراه حاليه",
        "المباراه الحاليه", "اللعبه الحاليه", "بنص المباراه", "بنص الكيم", "بنص اللعبه", "مباراه شغاله", "الخصم ينتظر",
        "شنو العب هسه", "شالعب هسه", "ماذا العب الان",
    )

    fun mentionsLiveGame(text: String): Boolean {
        val t = normalise(text)
        return EN.any { it in t } || AR.any { it in t }
    }

    /** Lowercase, unify alef/ta-marbuta/ya forms and strip Arabic diacritics and tatweel. */
    internal fun normalise(s: String): String = buildString(s.length) {
        for (c in s.lowercase()) when (c) {
            'أ', 'إ', 'آ', 'ٱ' -> append('ا')
            'ة' -> append('ه')
            'ى' -> append('ي')
            'ـ' -> Unit
            in 'ً'..'ْ' -> Unit
            '’' -> append('\'')
            else -> append(c)
        }
    }
}
