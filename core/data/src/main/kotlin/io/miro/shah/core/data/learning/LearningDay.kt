package io.miro.shah.core.data.learning

import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A training position from the user's games (a key moment): stable identity (game, ply). */
@Serializable
data class MomentRef(val gameKey: String, val ply: Int)

/**
 * The content of one step of a v0.2 daily session, as stored in `session_steps.payloadJson`.
 *
 * Legacy (wave 9, «المجلس»): the daily session, its minutes goal and its streak were removed — Shah has no daily
 * plan or limit any more. The `daily_sessions` / `session_steps` tables stay in the schema (no destructive
 * migration) and their rows still travel in learning backups, so this format is kept only to read and validate them.
 */
@Serializable
sealed interface StepPayload {
    @Serializable @SerialName("fix")
    data class Fix(val pattern: String?, val moments: List<MomentRef>) : StepPayload

    @Serializable @SerialName("learn")
    data class Learn(val pattern: String?, val puzzleTheme: String, val reason: String) : StepPayload

    @Serializable @SerialName("review")
    data class Review(val cardIds: List<Long>) : StepPayload

    @Serializable @SerialName("play")
    data class Play(val timeClass: String, val timeControl: String, val focusPattern: String?) : StepPayload

    companion object {
        val json = Json { classDiscriminator = "type"; encodeDefaults = true; ignoreUnknownKeys = true }
        fun encode(p: StepPayload): String = json.encodeToString(serializer(), p)
        fun decode(s: String): StepPayload = json.decodeFromString(serializer(), s)
    }
}

/**
 * The learning day used for FSRS spacing: it starts at 04:00 local time (DECISIONS Q-D1), so a review at 01:30 counts
 * for the evening before and a new position is first due at 04:00 tomorrow. This is spacing, not a limit: nothing
 * stops the player from reviewing earlier ("review ahead").
 */
object LearningDay {
    const val DAY_START_HOUR = 4

    /** The learning day of [now] in [zone] (04:00 boundary). */
    fun date(now: Long, zone: java.time.ZoneId): LocalDate =
        java.time.Instant.ofEpochMilli(now).atZone(zone).minusHours(DAY_START_HOUR.toLong()).toLocalDate()

    /** First instant of the learning day [date] (04:00 local). */
    fun dayStart(date: LocalDate, zone: java.time.ZoneId): Long =
        date.atTime(DAY_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

    /** First instant of the learning day after the one containing [now]. */
    fun nextDayStart(now: Long, zone: java.time.ZoneId): Long = dayStart(date(now, zone).plusDays(1), zone)
}
