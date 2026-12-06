package io.miro.shah.core.data

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/** KV keys and identity helpers. */
object Keys {
    /** Linked Chess.com username (lower case). */
    const val KV_USERNAME = "chesscom.username"
    /** Owner handle named by the last import bundle. */
    const val KV_IMPORT_OWNER = "import.owner"
    const val KV_LAST_SYNC_AT = "chesscom.lastSyncAt"
    const val KV_PUZZLES_ASSET = "puzzles.asset"
    /** "true"/"false": add Shah evals beside classification-only chesskey imports (default true). */
    const val KV_UPGRADE_IMPORTED = "analysis.upgradeImported"
    /** Chess.com numeric player id seen when the account was linked (D1; lets a later rename be recognised). */
    const val KV_PLAYER_ID = "chesscom.playerId"
    /** "true"/"false": hourly background sync while linked (D3; default true). */
    const val KV_AUTO_SYNC = "chesscom.autoSync"
    /** Mirror of the app setting "Chess.com paused" (S1) for workers; present and `true` = no Chess.com request is made. */
    const val KV_SYNC_PAUSED = "chesscom.paused"
    /** Comma-separated Chess.com time classes the user studies (D4; default all four). */
    const val KV_TIME_CLASSES = "chesscom.timeClasses"
    /** Mirror of the app's background-analysis consent, so workers can read it (E7). Absent = not allowed. */
    const val KV_BACKGROUND_ANALYSIS = "analysis.background"
    /** Epoch ms of the last sync attempt (successful or not), for "sync on open" spacing. */
    const val KV_LAST_SYNC_ATTEMPT = "chesscom.lastSyncAttemptAt"
    /** FSRS retention target (0.70–0.97, default 0.9), v0.2 learning. */
    const val KV_RETENTION = "learning.retention"
    /**
     * Legacy v0.2 daily-session length. No longer read or written (wave 9 removed every learning limit); kept only so
     * a learning-backup replace can clear a stale value.
     */
    const val KV_GOAL_MINUTES = "learning.goalMinutes"
    /** Comma-separated pattern keys the user hid from "What the coach remembers" (v0.2 M3). Owner: `MemoryControls`. */
    const val KV_HIDDEN_PATTERNS = "memory.hidden"
    fun archivesEtag(username: String) = "chesscom.archives.etag.$username"

    fun chesscomKey(uuid: String) = "chesscom:$uuid"

    /** `https://www.chess.com/game/live/123456` → "123456". */
    fun chesscomIdFromUrl(url: String?): String? =
        url?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
}

object Outcomes {
    const val WIN = "WIN"
    const val LOSS = "LOSS"
    const val DRAW = "DRAW"

    /** WIN/LOSS/DRAW for the owner from a PGN result and the owner's colour ("white"/"black"). */
    fun of(result: String?, myColor: String?): String? = when {
        result == null || myColor == null -> null
        result == "1/2-1/2" -> DRAW
        result == "1-0" -> if (myColor == "white") WIN else LOSS
        result == "0-1" -> if (myColor == "black") WIN else LOSS
        else -> null
    }
}

object Times {
    fun parseIso(text: String?): Long? = try {
        text?.let { Instant.parse(it).toEpochMilli() }
    } catch (_: DateTimeParseException) {
        null
    }

    /** "YYYY-MM" (UTC) of an epoch-millisecond instant. */
    fun month(ms: Long): String {
        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC)
        return "%04d-%02d".format(d.year, d.monthValue)
    }

    const val DAY_MS = 86_400_000L
}
