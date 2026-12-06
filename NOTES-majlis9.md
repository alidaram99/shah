# «المجلس» shell + no learning limits (wave9/majlis-shell)

Branched from `main` (`478556a`, v0.2.0). Two goals, in order: **(A)** remove every learning limit the owner asked to
drop, **(B)** start the «المجلس» design: BUILD-LIST P0 items 1 (design-system v1.1), 2 (Navigation v2) and 6 (the
home). Spec: the «المجلس» design pack (PRODUCT.md, BUILD-LIST.md, DESIGN-SYSTEM-DELTAS.md, FLOWS.md, renders).
No Room schema change, no migration, no Gradle or dependency change. Not pushed, not released.

## Commits

| Commit | What |
|---|---|
| `core/data: remove the daily session planner, minutes goal and streak` | `SessionPlanner`, `SessionRepository`, `DailySession`, goal minutes, fix/review counts per goal, streak logic deleted. 04:00 day boundary kept as FSRS spacing (`LearningDay`). |
| `designsystem v1.1 «المجلس» deltas (BUILD-LIST P0 #1)` | Tokens, board overlays, new components, gallery, contrast checks. Stepper and streak chip retired. |
| `app: remove every learning limit …` | Session/Today UI deleted; continuous moment trainer; continuous FSRS review with "review ahead"; reminders and backup copy without minutes/streak; play from a position. |
| `app: «المجلس» shell — Navigation v2 and the home (P0 #2, #6)` | 5-slot nav with centre Nadeem button, the home, hub roots, deep links. |
| `AI spending caps: add 'No limit' to each cap` | Caps on his own key stay on by default; each can now be raised further or turned off. |
| `designsystem: drop strings of the retired stepper and streak chip` | Unused strings only. |

## Part A — every learning limit found, and what was done

Searched app + core (main and tests) for `minute`, `goal`, `perDay`/`PER_DAY`, `cap`, `limit`, `streak`, `daily`,
`take(n)`, `MAX_*`, `*_CAP`, `LIMIT`. Every hit was read; the ones below are learning limits or limit-like copy.
Query/page sizes, PGN parser safety caps, engine time caps, retention bounds and UI `maxLines` are not limits on
learning and were left alone.

| # | Limit (where) | What it did | Done |
|---|---|---|---|
| 1 | `SessionRules.DEFAULT_GOAL_MINUTES = 10`, `GOALS = [5,10,20]`, `goal()` (`core/data` `SessionPlanner.kt`) | Daily minutes goal | **Removed** (file is now `LearningDay.kt`: only the 04:00 learning-day boundary for FSRS spacing). |
| 2 | `SessionRules.fixCount(goal)` 1/2/3 and `reviewCount(goal)` 2/3/4, `playTimeControl(goal)` | Caps on fixes and reviews per day by goal | **Removed** with the planner. |
| 3 | `SessionRepository.goalMinutes()/setGoalMinutes()`, `Keys.KV_GOAL_MINUTES` | Stored goal | **Removed**. The KV key is kept only so a backup "replace" clears a stale value. |
| 4 | `SessionRepository` streak (`setStepStatus` → `streak`, `observeStreak`, `activeDays`) | Day streak | **Removed**. |
| 5 | `DailySessionEntity.goalMinutes` / `.streak` columns, `daily_sessions` / `session_steps` tables | Storage | **Kept as columns** (no destructive migration, no `fallbackToDestructiveMigration`); nothing reads them. Old rows still round-trip in learning backups as history. |
| 6 | `LearningBackupFile.Settings.goalMinutes` | Goal in backups | Never written (`null`) and never restored; old files still parse. |
| 7 | `BackupSummary.streakDays`, `sessions`; `RestoreResult.streakDays`; strings `mem_bk_sum_streak`, `mem_bk_replace_*`, `mem_bk_done_*`, `mem_bk_info`, `mem_bk_in_3`, `mem_bk_nothing` | Streak and session counts in backup UI | **Removed** / reworded (EN + AR). |
| 8 | `TodayPlan.MOMENTS_PER_DAY = 3` (`feature/today/TrainingModel.kt`), `TodayLogic.plan()` | Three moments a day, pinned plan | **Removed** with `TodayPlan`/`TodayPlanStore`. The trainer's "Next moment" now serves the selector's next untried moment for as long as he wants; the summary appears only when no untried moment is left. |
| 9 | `TodayPlan.PUZZLES_PER_SESSION = 5` | Puzzle target per day | **Removed**. |
| 10 | `TodayLogic.streak()`, `Greeting.streakDays`, `PartOfDay` | Streak on Today | **Removed** with the Today screen. |
| 11 | `ReviewRules.CAP` (session Review step), "Review more" capped to 4 extra | Cap on reviews per day | **Removed** with the session. New «راجع مواضعك» (`feature/practice`) serves *all* due positions, fetched in pages of 20 (a page size, not a cap), then offers **"Review ahead now"** whenever he has positions. FSRS still decides when a position is due. |
| 12 | `SessionHubUi` eyebrow "Today's session · about N min" / "N minutes left", `SessionLogic.minutesLeft` | Minutes left | **Removed** (whole session hub deleted). |
| 13 | "We'll bring it back tomorrow" / session complete / Recap / "take a break" gating | Day gating | **Removed**. After a miss the review says "It will come back sooner." |
| 14 | `SessionStepper`, `StreakChip` (+ tokens, strings) in `:core:designsystem` | Stepper/streak UI | **Deleted** (DELTAS §4). |
| 15 | `ReminderModel.SessionSnapshot.goalMinutes` ("About 10 min"), `ReminderCopy.Streak`, `OneStepLeft`, `SkipReason.SESSION_DONE` ("never when today's session is done") | Minutes, streak and "done for today" in reminders | **Removed**. Reminder copy now only says what is waiting (`Due` positions, a `Moment`, or an `Idea`); no "done" skip exists. Opens `shah://practice` when positions are due, else `shah://majlis`. |
| 16 | Copy: `today_streak_*` ("Ten minutes today …"), `session_minutes`, `mem_primer_body` ("when your session is ready"), `mem_due_first` ("today's session"), `today_loading`, `today_missing_body`, `onb_*_today` | Session/minutes wording | Deleted (unused) or reworded (EN + AR). |
| 17 | `RepeatCard` "N games in a row without repeating" (`mem_repeat_streak`) | Evidence about a pattern, not a chore streak | **Kept** (it measures his games, nothing asks him to keep it up). |
| 18 | `AnalysisOptions.momentLimit = 3` (`core/analysis`) | Key moments selected *per game* by the analysis | **Kept**: it is per game (quality of selection), not per day; with more games there are always more moments. Flagged here in case Ali wants more per game. |
| 19 | `AutoReports.MAX_PER_DAY = 3` | Automatic AI reports a day (his key, his money) | **Kept** as instructed (spending protection). Auto reports are off by default and can be switched off in Settings. Not configurable yet. |
| 20 | `SpendingLimits` (30 questions/day, $1/day, $10/month) + Pause (`core/coach/trust`) | AI spending caps on his own key | **Kept** as instructed. Before: raise to 100 q / $5 / $50, or Pause. **Now:** also 200 q / $10 / $100 and **"No limit"** for each cap (0 = off); Pause still stops everything; defaults unchanged. Test: `TrustTest.guard_noLimitChoicesTurnEachCapOff_butPauseStillStops`. |

FSRS (spacing) is unchanged; "review more now" is always possible (CAUGHT_UP state → "Review ahead now", soonest
positions first). Tried moments now join the FSRS reviews directly (that used to be the session's Fix step).

## Part B — BUILD-LIST P0

### Item 1: design-system v1.1 — done
- `coachSurface` (gradient) / `coachEdge`; `mqText.<class>` text colours (`ShahColors.mqText(q)`).
- Arrow halo on every arrow; `ArrowKind.Danger`; short-arrow rule (< 1.6 squares); badge clamped inside the board;
  square pulse mark (`BoardDecorations.pulse`, static with reduce motion).
- Components in `components/Majlis.kt`: `NadeemAvatar` (28/36/54/72, idle/talking/thinking), `CoachLine`,
  `RailTile`, `GameRow`, `ShahBottomNav` (BottomNav v2, 78 dp, raised 62/54 dp centre Nadeem button), `StatusChip`.
  New original icons: Home, Knight, Ladder, Branch, AnalysisBoard, Bolt.
- Gallery: "v1.1 المجلس" section (both themes via the gallery's switch). Contrast: `docs/design/tokens/tools/contrast.py`
  154 pairs pass (new pairs added to `tokens.json $contrastChecks`); `check_kt_vs_json.py` 126 values, 0 mismatches.
- Not done: on-device render of the gallery itself (`GalleryRenderTest` is an instrumented test, not run).

### Item 2: Navigation v2 — done
- Bottom nav: المجلس · العب · (نديم) · تعلّم · افتتاحيات (start/end lists, so RTL puts المجلس at the right).
- Centre Nadeem button opens the coach chat; on the home it carries the deciding moment (FEN, game, ply) as context.
  It is a full-screen route, not yet the 80 % sheet of item 7.
- Re-tapping the current tab pops it to its root. Full-screen flows (Review, trainer, practice, game, puzzle, board,
  settings…) hide the nav; tab roots + أنا, games and memory show it.
- Today, session, stepper, streak and Recap code are deleted from `:app` (and `SessionNavigation.kt`).
- Reused as data sources, not screens: moment selection (`ShahTrainingRepository`/`observeTodayMoments` selector),
  FSRS (`ReviewRepository`), the reminder scheduler.
- Hub roots (`feature/majlis/Hubs.kt`) gather what Shah already has: **العب** (engine game, puzzles, puzzles on his
  idea), **تعلّم** (moments from his games, «راجع مواضعك», "Nadeem knows you", puzzles), **افتتاحيات** (analysis board,
  openings record on أنا, PGN import). The P1/P2 contents (bot personas, course ladder, explorer, repertoire, prep)
  are not built.
- Deep links: `shah://majlis`, `shah://practice`; old `shah://session…` links land on the home.

### Item 6: the home «المجلس» — done (first version)
- Nadeem's line about his latest analysed game: result vs opponent + "it turned on move N: …" where "…" is the
  coach-mode `MoveExplainer` short sentence (same engine facts as Review), falling back to the moment hook.
- The board after his move: quality badge on the move, threat arrow (opponent's answer), pulsing problem square,
  last move tinted, oriented to his side.
- Three replies: **وريني ليش** → Review at that ply with the coach card / moment dialog open (**1 tap**);
  **خلّيني أجرّب** → moment trainer on that position; **▶ العب من هنا** → engine game from that position (new
  `PlaySettings.startFen`).
- "Nadeem suggests next" rail: recurring pattern → its memory page, another moment, «راجع مواضعك», puzzles on his
  idea, analysis board. Recent games (3) → Review, "All" → games list.
- Top bar: avatar → أنا, Chess.com rapid rating chip, sync chip (new game / analysing / synced N ago), update chip,
  search (games list), analysis board.
- States: loading (skeleton), error (retry), welcome (no games: link Chess.com / add games / play), first analysis
  (progress on the board, "N of M analysed"), clean game (no costly mistake). No counters, minutes or streaks.
- Coach mode (Review coach card, moment dialog, MoveExplainer, ClaimVerifier) is untouched and reachable in 1 tap.

### Item 9 — not started.

## Tests

Ran from Git Bash with the Chesskey JDK 17: `./gradlew --no-daemon --offline test :app:assembleDebug` →
**BUILD SUCCESSFUL, exit 0** (359 tasks) on the branch tip.

| Module | debug | release | skipped (per variant) |
|---|---:|---:|---:|
| `app` | 168 | 168 | 0 |
| `core:coach` | 90 | 90 | 0 |
| `core:data` | 105 | 105 | 1 |
| `core:designsystem` | 106 | 106 | 0 |
| `core:engine` | 41 | 41 | 0 |
| `core:sources` | 27 | 27 | 2 |
| `core:update` | 46 | 46 | 0 |
| `core:analysis` (JVM) | 54 | — | 0 |
| `core:chess` (JVM) | 31 | — | 0 |

Total 1,251 test executions, **0 failures, 0 errors**, 6 skipped (same skips as `main`). `main` before this branch:
1,200 executions in the Android modules (+85 JVM). Removed with the session: `SessionPlannerTest`, `SessionLogicTest`,
`SessionStepsTest`, `IdeaTextsTest`, parts of `SessionDayTest`/`LearningDataTest`. Added: `CardReviewViewModelTest`
(25 due positions served without a cap, review ahead, miss → Again, empty state), `MajlisLogicTest` (deciding
moment, latest studied game, rail, states, verdict prefix), `TrainingViewModelsTest.trainerHasNoDailyCapAndKeepsServingUntriedMoments`,
`ReminderRulesTest` (no "done for today", no minutes/streak fields, links), `ShellRoutesTest` (old session links → home,
play-from), `LearningDayTest`, backup test (legacy session row kept, goal never exported/restored), `TrustTest`
(no-limit caps, pause still stops), `DesignSystemV11Test`.
String keys: `values/` = `values-ar/` (app 1,275 keys, designsystem 97 keys, 0 missing, 0 extra).

### Emulator (AVD `chesskey16k`, Android 16, 1080×2400)
- **Upgrade check:** the emulator had `io.miro.shah.debug` 0.1.1-debug (versionCode 2) with data. Its database was
  copied out, the new debug APK installed with `adb install -r` (→ 0.2.0-debug, versionCode 3), the app opened, and
  the database copied out again. Schema `user_version` 3 → 3 and **every table's row count identical** (10 games,
  9 analyses, 133 moves, 5 moments, 9 review cards, 5 review logs, 6 patterns, 1 legacy `daily_sessions` row with its
  `goalMinutes`/`streak` columns, 4 `session_steps`, 45,000 puzzles…). The release package `io.miro.shah` 0.2.0 on the
  same emulator was not touched (a debug-signed APK cannot update it).
- First open after the upgrade lands on the new home; logcat shows no `FATAL EXCEPTION` through all the runs below.

## Screenshots

Taken on the emulator with the upgraded debug data (synthetic games "Rival One…"), saved in the job folder
`screenshots/` (not committed):
- `home-{en,ar}-{light,dark}.png` and `home-scroll-{en,ar}-{light,dark}.png` — the home, top and scrolled (rail, recent games).
- `review-{en,ar}-{light,dark}.png` and `review-scroll-…` — after one tap on "Show me why": Review at move 5 with the
  coach-mode moment dialog (ask before reveal, "reveal the answer" one tap away).
- `learn-ar-light.png` (تعلّم hub), `practice-ar-light.png` (nothing due → "Review ahead now"),
  `practice-ahead-ar-light.png` (review ahead serving a position), `upgrade-first-open.png`.

Two bugs found on these screens were fixed before the final shots ("vs vs" in the meta line and game rows; the
"Blunder:" prefix that truncated Nadeem's line).

## Known gaps

- Centre Nadeem button opens the existing full-screen coach chat, not the 80 % context sheet (BUILD-LIST item 7).
- Hubs are interim lists over existing features; P1/P2 hub content is not built. Puzzles are a hub entry, not a
  segment of العب yet.
- The home has no "sync in progress" signal from WorkManager (the sync chip shows analysing/new game/last sync).
- No Report screen (item 4): the home's recent games and "show me why" open Review.
- The reminder permission primer has no place any more (it lived in the deleted Recap); reminders stay opt-in in
  Settings › Study reminder.
- `AutoReports.MAX_PER_DAY` is still a fixed 3 (kept as spending protection; no setting to raise it).
- Commits 3–4 are only build-verified together (the branch tip); commit 3 alone does not compile.
- Nadeem's home line can still be long in Arabic when the coach sentence carries a line of moves; it is cut at 4 lines.
- No لمسة review against `renders/` yet (BUILD-LIST acceptance); the home follows the render's structure but the
  hub roots and the top bar are simpler than the prototype.
- The release package `io.miro.shah` 0.2.0 on the emulator could not be upgraded with a debug-signed APK; the upgrade
  check used the debug package (see below).
