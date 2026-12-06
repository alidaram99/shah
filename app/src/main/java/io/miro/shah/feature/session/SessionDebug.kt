package io.miro.shah.feature.session

import io.miro.shah.core.data.db.SessionStepKind
import io.miro.shah.core.data.db.StepStatus
import io.miro.shah.core.data.learning.DailySession
import io.miro.shah.core.data.learning.MomentRef
import io.miro.shah.core.data.learning.SessionStep
import io.miro.shah.core.data.learning.StepPayload
import io.miro.shah.feature.today.AnalysisProgress
import java.time.LocalDate

/**
 * Debug menu of the hub (P0-1 "every row of the H1 §1.2 table reachable"): synthetic states run through the real
 * [SessionLogic.hub]. Shown only in debug builds (long-press the "Today" title); nothing is written.
 */
object SessionDebug {
    private fun session(date: LocalDate, fix: StepStatus, learn: StepStatus, review: StepStatus, play: StepStatus, learnPattern: String? = "FORK") =
        DailySession(date, 10, 1, listOf(
            SessionStep(SessionStepKind.FIX, fix, StepPayload.Fix("HANGING_PIECE", if (fix == StepStatus.EMPTY) emptyList() else listOf(MomentRef("demo", 35))), null),
            SessionStep(SessionStepKind.LEARN, learn, StepPayload.Learn(learnPattern, if (learnPattern == "FORK") "fork" else "hangingPiece",
                if (learnPattern == "FORK") "top-weakness" else "default"), null),
            SessionStep(SessionStepKind.REVIEW, review, StepPayload.Review(if (review == StepStatus.EMPTY) emptyList() else listOf(1, 2, 3)), null),
            SessionStep(SessionStepKind.PLAY, play, StepPayload.Play("rapid", "10+0", "HANGING_PIECE"), null),
        ), null, 0)

    private fun ready(
        date: LocalDate, s: DailySession, p: DayProgress = DayProgress(date.toString()), games: Int = 12, cards: Int = 5,
        analysing: AnalysisProgress = AnalysisProgress(12, 12, 0, 0), offline: Boolean = false, nextDue: Long? = null,
        streak: StreakInfo = StreakInfo(5, false, 12), opponent: String? = null,
    ): HubUi.Ready {
        val model = SessionLogic.hub(HubInput(s, p, games, analysing.running > 0, cards))
        val learn = s.step(SessionStepKind.LEARN).payload as StepPayload.Learn
        return HubUi.Ready(
            date, model, FocusUi(learn.pattern, learn.puzzleTheme, if (games == 0 || learn.reason == "default") null else 3, if (games == 0) "no-games" else learn.reason),
            streak, (0..6).associate { date.minusDays(6L - it) to if (it in 1..4) DayMark.FULL else if (it == 5) DayMark.PARTIAL else DayMark.NONE },
            analysing, offline, nextDue, p, opponent,
        )
    }

    fun samples(date: LocalDate, now: Long): List<Pair<String, HubUi>> {
        val P = StepStatus.PENDING; val D = StepStatus.DONE; val E = StepStatus.EMPTY
        val doneProgress = DayProgress(date.toString(), setOf("fix", "learn", "review"), FixRecord("demo", 35, FixOutcome.FOUND, "Nc3", "Ahmed"),
            LearnRecord("FORK", "fork", listOf("a", "b", "c"), mapOf("a" to PuzzleOutcome.SOLVED, "b" to PuzzleOutcome.SOLVED, "c" to PuzzleOutcome.SOLVED), true),
            ReviewRecord(mapOf(1L to "GOOD", 2L to "HARD", 3L to "GOOD")))
        return listOf(
            "Loading" to HubUi.Loading,
            "Preparing" to ready(date, session(date, E, P, P, P), analysing = AnalysisProgress(10, 3, 7, 0)),
            "Ready" to ready(date, session(date, P, P, P, P)),
            "In progress" to ready(date, session(date, D, P, P, P), DayProgress(date.toString(), setOf("fix", "learn"),
                learn = LearnRecord("FORK", "fork", listOf("a", "b", "c"), mapOf("a" to PuzzleOutcome.SOLVED), true)), streak = StreakInfo(6, true, 12)),
            "Training done" to ready(date, session(date, D, D, D, P), doneProgress, streak = StreakInfo(6, true, 12)),
            "All done" to ready(date, session(date, D, D, D, D), doneProgress, streak = StreakInfo(6, true, 12), opponent = "Karim"),
            "First day" to ready(date, session(date, P, P, E, P), cards = 0, streak = StreakInfo.ZERO),
            "Nothing due" to ready(date, session(date, P, P, E, P), nextDue = now + 2 * 86_400_000L),
            "No new mistake" to ready(date, session(date, E, P, P, P)),
            "No games" to ready(date, session(date, E, P, E, P, learnPattern = "HANGING_PIECE"), games = 0, cards = 0,
                analysing = AnalysisProgress(0, 0, 0, 0), streak = StreakInfo.ZERO),
            "Error" to HubUi.Failed,
            "Offline" to ready(date, session(date, P, P, P, P), offline = true),
        )
    }
}
