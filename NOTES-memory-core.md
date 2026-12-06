# NOTES — v0.2 memory core (`wave5/memory-core`)

Foundation for v0.2 «المدرّب يتذكر» ("the coach remembers"): spaced repetition (FSRS v5), a persisted player model,
"did it repeat?", daily-session scaffolding, learning backup/restore and two read-only coach tools. Everything works
offline and needs no AI. Branch `wave5/memory-core` off `main` df8648c (v0.1.1). Not merged, not pushed.

**Scope kept:** `:core:data` (new package `io.miro.shah.core.data.learning`, new tables, one pipeline hook),
`:core:coach` (port + 2 tools), `app/.../coach/CoachWiring.kt` (wiring only). No screen, no `:core:designsystem`, no
string resource changed (the two coach activity labels are inline AR/EN pairs like the existing ones, so
`values`/`values-ar` parity is unchanged).

**Schema owner:** this branch owns Room schema **v3 for all of v0.2**. UI workers must not add migrations — use the
tables and repositories below. If a column is missing, ask for it here rather than adding v4 in parallel.

---

## 1. Quick start for UI workers

```kotlin
val data = ShahData.get(context)

// Today / daily session
val session = data.sessions.todaySession()                 // DailySession (stored once per day; stable all day)
data.sessions.observeSession()                             // Flow<DailySession?> for today
data.sessions.setStepStatus(session.date, SessionStepKind.LEARN, StepStatus.DONE)
data.sessions.observeStreak()                              // Flow<Int>
data.sessions.setGoalMinutes(5 | 10 | 20)                  // Settings "session length" (B6)
data.sessions.replan()                                     // refresh steps not started yet

// Review (FSRS)
data.reviews.observeDue(limit = 20)                        // Flow<List<ReviewCardEntity>>, most overdue first
data.reviews.observeDueCount()                             // Flow<Int> (badge)
data.reviews.review(cardId, Rating.GOOD)                   // → ScheduleResult(card, log)
data.reviews.reviewMoment(gameKey, ply, Ratings.fromAttempt(found, hintUsed, revealed), patternKey)
data.reviews.reviewPuzzle(puzzleId, rating, patternKey)
data.reviews.preview(cardId)                               // Map<Rating, days> for button captions
data.reviews.setRetention(0.9)                             // "retention target" setting (0.70–0.97)

// Player model ("what the coach remembers")
data.playerModel.observeModel()                            // Flow<PlayerModel>
data.playerModel.snapshot()                                // suspend PlayerModel
data.playerModel.rebuild()                                 // recompute from studied games (after sync/import)
data.playerModel.markTrained("HANGING_PIECE")              // start "did it repeat?" for a pattern
data.playerModel.putFact("goal", "1000 rapid")             // SELF_REPORTED fact (H14 coach memory)
data.playerModel.observeRecurrences()                      // Flow<List<RecurrenceEventEntity>> (newest first)

// Backup (file picker comes later; use SAF ACTION_CREATE_DOCUMENT / OPEN_DOCUMENT streams)
data.learningBackup.exportTo(outputStream, BuildConfig.VERSION_NAME)
data.learningBackup.restoreFrom(inputStream)               // → RestoreReport(status, per-table MergeCount)

// "Did it repeat?" — already wired, nothing to call
data.learningLoop.onGameAnalysed(gameKey)                  // runs automatically after every analysed game
data.learningLoop.catchUp()                                // also automatic; idempotent
```

All repositories take the injected clock (`ShahData(clock = …)`) and the zone (`ShahData(zone = …)`, default the
phone's zone) so tests are deterministic. Every `now: Long = clock()` parameter can be passed explicitly.

---

## 2. Tables (schema v3)

All new tables refer to games by **game key** and to moments by **(game key, ply)** — never by analysis/move/moment
row ids, which change when a game is re-analysed. None has a foreign key to `games`: the learning history survives
"remove synced games" (D8) and restores on another phone. Entities: `core/data/.../db/LearningEntities.kt`,
DAO: `db/LearningDaos.kt` (`db.learning()`; UI code should go through the repositories).

| table | key | meaning |
|---|---|---|
| `review_cards` | `id`; unique (`kind`, `refKey`) | one FSRS card. `kind` = `MOMENT` (`refKey` = `<gameKey>@<ply>`, also `gameKey`/`ply` columns), `PUZZLE` (Lichess puzzle id), `PATTERN` (pattern key), `LESSON` (placeholder, unused until v0.3). `patternKey` = pattern it trains. FSRS state: `due`, `stability` (days), `difficulty` (1–10), `reps`, `lapses`, `lastReview`, `state` (`NEW`/`REVIEW`/`RELEARNING`). `suspended` = removed from reviews but kept. `updatedAt` drives backup merges. |
| `review_logs` | `id`; unique (`cardId`, `reviewedAt`, `source`); FK → card (cascade) | every answer: `rating` (`AGAIN`/`HARD`/`GOOD`/`EASY`), `state` *before*, `elapsedDays`, `scheduledDays`, stability/difficulty *after*, `previousDue`, `source` (`USER` or `GAME` = set by "did it repeat?"), `gameKey` for GAME logs. |
| `player_patterns` | `patternKey` | the player model: `occurrences` (owner error moves), `games`, `firstSeen`/`lastSeen` (game end times), `lastGame`, `trend` (`NEW`/`RISING`/`STEADY`/`FALLING`/`GONE`), `recentRate`/`previousRate` (per game). Learning state: `trainedSince`, `lastRepeatedAt`, `cleanGames`, `masteredAt`. |
| `player_facts` | `key` | key/value with `provenance` (`MEASURED`/`SELF_REPORTED`/`INFERRED`), `confidence` 0–1, `sourceGames` (space-separated keys, ≤ 20). |
| `recurrence_events` | `id`; unique (`patternKey`, `gameKey`) | one "did it repeat?" verdict: `outcome` (`REPEATED`/`AVOIDED`/`NOT_SEEN`), `ply` (first repeat / first handled position), `repeatedCount`, `avoidedCount`, `gameEndMs`, `detectedAt`. |
| `daily_sessions` | `date` (`YYYY-MM-DD`, local) | a day's plan header: `goalMinutes`, `seed`, `completedAt`, `streak`, `updatedAt`. |
| `session_steps` | (`date`, `kind`); FK → session (cascade) | `kind` `FIX`/`LEARN`/`REVIEW`/`PLAY`, `position` 0–3, `status` `PENDING`/`DONE`/`SKIPPED`/`EMPTY`, `payloadJson` (see §5), `completedAt`. |

KV settings: `learning.retention` (default 0.9), `learning.goalMinutes` (default 10).

Pattern keys: the `:core:analysis` `Theme` names (`HANGING_PIECE`, `MISSED_FREE_PIECE`, `MISSED_THREAT`,
`MISSED_TACTIC`, `ALLOWED_TACTIC`, `MISSED_MATE`, `ALLOWED_MATE`, `FORK`, `PIN`, `SKEWER`, `DISCOVERED_ATTACK`,
`BACK_RANK`, `TRAPPED_PIECE`, `TIME_PRESSURE`), chesskey names mapped by the existing `ProfileAggregates.pattern`
(`LEFT_PIECE_EN_PRISE` → `HANGING_PIECE`, …), plus **`OPENING_PHASE`** (a MISTAKE/MISS/BLUNDER in the opening).
`PatternKeys.puzzleTheme(key)` gives the Lichess theme (existing `PUZZLE_THEME` map; `OPENING_PHASE` → `opening`;
`TIME_PRESSURE` has none). UI must translate keys itself (no strings were added).

### Migration

`ShahDatabase.VERSION = 3`, `ShahMigrations.MIGRATION_2_3` (`ALL = [1→2, 2→3]`). Additive only: seven
`CREATE TABLE` + indices copied verbatim from Room's `schemas/…/3.json` (committed); no existing table changes (the
test compares every v2 table JSON with v3). Both `migrate(SQLiteConnection)` and `migrate(SupportSQLiteDatabase)` are
implemented, like v1→v2.
Tests: `LearningMigrationTest.v2ToV3MatchesTheV3SchemaAndKeepsData` (SQL replay on a real v2 DB from `2.json`,
column-by-column + index check against `3.json`, v2 rows intact) and `roomOpensAV2DatabaseFileAndMigratesIt` (Room
opens a v2 **file**, migrates, validates; identity hash on disk = `3.json`'s; new DAOs work). The older
`LibraryDataTest` v1 tests now walk v1 → v2 → v3 (their hard-coded "version 2" asserts were generalised).

⚠️ Room gotcha kept in the DAO: `daily_sessions` is never written with `REPLACE` (SQLite deletes the row first and
the cascade would drop its steps) — `insertSession` / `updateSession` only. Do the same for any parent row.

---

## 3. FSRS v5 (`learning/Fsrs.kt`)

`FsrsScheduler(params = FsrsParameters(w = DEFAULT_W, requestRetention = 0.9, maximumInterval = 36500), zone)`:
`schedule(card, rating, now, source, gameKey) → ScheduleResult(card, log)`, `preview(card, now)`,
`retrievability(card, now)`. Pure, deterministic, **long-term only** (every interval ≥ 1 day; no minute learning
steps), **no fuzz**. Default weights = FSRS-5 defaults as shipped by ts-fsrs 4.x. It reproduces ts-fsrs **v4.7.1
`LongTermScheduler`** number for number (8-decimal rounding as JS `toFixed(8)`, `Math.round`, interval ordering
again < hard < good < easy, lapse stability `min(S, S_forget)`), checked by the 5 golden sequences of ts-fsrs's own
`__tests__/impl/long-term_scheduler.test.ts` (intervals, stability and difficulty to 1e-8). Elapsed days are
**calendar days in the phone's zone** (ts-fsrs uses UTC dates). States: Again → `RELEARNING`, else `REVIEW`
(cosmetic: the maths is the same as ts-fsrs, whose long-term scheduler treats both alike); `lapses` +1 on Again for
a non-new card. A same-day re-review keeps stability (R = 1), so reviewing early cannot inflate memory.

Repository rules (`ReviewRepository`): cards are created on demand (`ensureMomentCard` / `ensurePuzzleCard` /
`ensurePatternCard`, idempotent, NEW and due now). `review()` stores card + log in one transaction and, when the
card has a `patternKey`, **marks that pattern trained** (creates its PATTERN card). `Ratings.fromAttempt(found,
hintUsed, revealed, retried, fast)`: not found/revealed → AGAIN, hint/retry → HARD, fast → EASY, else GOOD — use it
everywhere so ratings mean the same on every screen. "Due" flows re-evaluate the clock on each table change, not as
time passes: re-collect when a screen opens.

---

## 4. Player model (`learning/PlayerModel.kt`, `PlayerModelRepository`)

Built from **studied games only** (`StudyFilter` with the user's time classes — the same rule as Today/Me/coach), one
analysis per game (strongest READY, `ProfileAggregates.statsAnalyses`), patterns only from analyses that can show
them (Shah's or a full import). Per pattern: owner error moves (INACCURACY…BLUNDER, not UNSETTLED) carrying it.

- **Trend** (`PlayerModelBuilder.trend`): latest 10 pattern games vs the 10 before. GONE = 0 in a recent window of
  ≥ 5 games; NEW = fewer than 3 older games; RISING/FALLING = rate changed by ≥ 25 % **and** ≥ 0.1 per game
  (inclusive); else STEADY.
- **Weaknesses** = not mastered, occurrences > 0, trend ≠ GONE; order: recent rate ↓, RISING first, occurrences ↓,
  key. **Mastered** = `masteredAt` set (see §5). `PatternStatus` adds `puzzleTheme`, `dueCards`, `lastOutcome`.
- `rebuild()` recomputes counts/trends; learning state (`trainedSince`, `cleanGames`, `lastRepeatedAt`,
  `masteredAt`) is kept; an untrained pattern that no longer occurs is dropped, a trained one is kept as GONE.
- **Facts** (MEASURED, `FactKeys`): `games.studied`, `games.patternCapable`, `accuracy.recent20`,
  `results.white`/`results.black` (`W-D-L`), `weakness.top`, `opening.white.top`/`opening.black.top`,
  `errors.phase.top`, `rating.rapid`. Confidence = games behind it / 20 (max 1). A key written as SELF_REPORTED or
  INFERRED (`putFact`) is never overwritten by `rebuild()`.
- `PlayerModel` = `studiedGames`, `patternGames`, `weaknesses`, `mastered`, `all`, `dueCount`, `due`, `facts`,
  `recentRecurrences`, `topWeakness`, `fact(key)`. Read only from v3 tables, so it is the same everywhere.

## 5. "Did it repeat?" (`learning/Recurrence.kt`, `LearningLoop`)

Hook: `AnalysisPipeline(onAnalysed = …)`; `ShahData` wires it to `learningLoop.onGameAnalysed(key)` then
`learningLoop.catchUp()`. It runs after **every** successful analysis (background worker and Review's "analyse now"),
outside the pipeline lock; any exception is swallowed (never fails the analysis). Imported chesskey analyses do not
trigger it directly; `catchUp()` (run at the next analysis) covers them if they are pattern-capable.

`onGameAnalysed(gameKey)`: studied game? (else `NOT_STUDIED`) → `rebuild()` → patterns trained **before the game
ended** and not yet checked for this game → `RecurrenceDetector.detect` (pure) → once per (pattern, game):

| verdict | rule | effect |
|---|---|---|
| REPEATED | an owner error move shows the pattern (`PatternKeys.of`) | PATTERN card answered **AGAIN** (log source `GAME`, gameKey); a NEW MOMENT card per repeat ply; `cleanGames = 0`, `masteredAt = null`, `lastRepeatedAt` = game end |
| AVOIDED | no repeat, and a non-error owner move in the **same kind of position** | PATTERN card answered **GOOD** (source `GAME`); `cleanGames + 1` |
| NOT_SEEN | neither | `cleanGames + 1` |

`cleanGames ≥ 5` (`MASTERY_GAMES`) sets `masteredAt`. "Same kind of position":
- the good move's own themes: `PLAYED_TACTIC` + motif (FORK, PIN…) → that motif and `MISSED_TACTIC`; with
  `HANGING_PIECE` motif → `MISSED_FREE_PIECE`;
- `BoardProbe` (rules + short forced search from `:core:analysis` `Detectors`, no engine): **offensive** kinds
  (`MISSED_MATE`, `MISSED_FREE_PIECE`, `MISSED_TACTIC`, motif) only if the player **played** the tactic's first
  move; **defensive** kinds when, with the turn passed, the opponent had a tactic (`MISSED_THREAT`,
  `ALLOWED_TACTIC`, `ALLOWED_MATE`, motif) or a piece ≥ knight was loose and attacked (`HANGING_PIECE`) — the move
  only has to be a non-error;
- `OPENING_PHASE`: any non-error opening move; `TIME_PRESSURE`: a non-error move with the clock under 10 % of the
  base (same rule as `GameAnalyzer`).
At most 80 positions are probed per game, each at most once, only if a trained pattern needs the probe.

## 6. Daily session (`learning/SessionPlanner.kt`, `SessionRepository`)

`SessionPlanner` is a `fun interface` (`plan(PlannerInput) → SessionPlan`); `DefaultSessionPlanner` rules
(`SessionRules`): goal 5/10/20 min (nearest) → Fix 1/2/3 moments, Review 2/3/4 cards, Play `10+0` (`15+10` at 20).

1. **FIX** — `StepPayload.Fix(pattern, moments: List<MomentRef(gameKey, ply)>)`. Candidates = Today's scored moments
   (`ProfileAggregates.selectTodayMoments`, studied games, never attempted, count 20) minus moments that already have
   a card; games ended in the last 30 days (all if none). Top-weakness moments first, then score, newer game, seeded
   tie-break. `pattern` = top weakness when a chosen moment shows it. None → `EMPTY`.
2. **LEARN** — `StepPayload.Learn(pattern, puzzleTheme, reason)`: highest recent-rate weakness that is not mastered
   and has a puzzle theme, avoiding yesterday's Learn pattern when another exists (`top-weakness` /
   `next-weakness`); none → `HANGING_PIECE` / `hangingPiece` / `default`. Equal rates: seeded order.
3. **REVIEW** — `StepPayload.Review(cardIds)`: due, not suspended, most overdue first, never a MOMENT card already in
   FIX. None due → `EMPTY` (cards are never invented).
4. **PLAY** — `StepPayload.Play("rapid", timeControl, focusPattern = top weakness)`: a game on Chess.com (Shah does
   not play it; its review feeds tomorrow).

Seed = `SessionRules.seedFor(date)` (stable per day). Same input → same plan. The plan is **stored** at the first
`todaySession()` of the day; `replan()` recomputes PENDING/EMPTY steps and keeps DONE/SKIPPED. `setStepStatus`:
DONE on LEARN/FIX **marks its pattern trained**; the day completes when every non-EMPTY step is DONE or SKIPPED and
at least one is DONE; `streak` = yesterday's streak + 1; `observeStreak()` = today's or yesterday's streak, else 0.
Payload JSON: `StepPayload.encode/decode` (class discriminator `type`: `fix`/`learn`/`review`/`play`).

## 7. Backup (`learning/LearningBackup.kt`)

Format **`shah.learning/v1`** (`LearningBackupFile`, JSON): `exportedAt`, `app`, `settings{retention, goalMinutes}`,
`cards`, `logs` (card by `cardKind`+`cardRef`), `patterns`, `facts`, `recurrences`, `sessions` (with `steps`). No
games, PGNs or usernames. Restore = **merge in one transaction**: missing rows added; existing rows replaced only by a
strictly newer copy (`updatedAt`; verdicts by `detectedAt`) — never overwrites newer local data; logs are a union;
settings only when the phone has none; rows with unknown enum values (or logs whose card is missing) refused and
counted. Status `OK` / `NOT_A_BACKUP` / `UNSUPPORTED_VERSION` (other `shah.learning/…`) / `INVALID` (bad structure:
nothing written). `RestoreReport` has a `MergeCount(added, replaced, kept, rejected)` per table.

## 8. Coach tools (`:core:coach`)

Port `LearningMemory` (`playerModel(): PlayerModelView?`, `dueReviews(limit)`) in `CoachPorts.learning`; adapter
`DataLearningMemory` in `app/.../coach/CoachWiring.kt`. Tools (read-only, offered **only when the port is wired**):
- `player_model` — weaknesses (count, games, trend, trained, mastered, clean games, last verdict), mastered,
  facts with `basis` (measured/self_reported/inferred) and confidence, `reviews_due`;
- `due_reviews(limit 1–10, default 5)` — kind, pattern, puzzle id, `from_student_game`, overdue days, reps, lapses.
  **No game ids** leave the adapter.
Consent: both are `SharingCategory.PROFILE` (not offered and refused when the user did not share the profile); the
minimiser runs on their output like every tool. Activity labels AR/EN: «أتذكّر تدريبك…» / «أشوف المراجعات المستحقة…».
The coach's system prompt and the template (no-AI) coach do not use them yet.

---

## 9. Tests and verification

New tests (all synthetic data): `:core:data` **35** — `FsrsTest` 8 (5 ts-fsrs golden sequences, default weights,
retention, zone/day counting + same-day review), `PlayerModelTest` 5, `RecurrenceTest` 4 (synthetic games + real
board positions for `BoardProbe`), `SessionPlannerTest` 7, `LearningDataTest` 6 (repositories on JVM Room; end to end
through `AnalysisPipeline` with the stand-in engine: Scholar's mate 3…Nf6?? learned → trained → repeated in a later
game → AGAIN log by the game + MOMENT card; idempotent re-run; mastery after 5 clean games and reset on repeat;
`catchUp`; not-studied games; self-reported facts; session plan/status/streak/replan), `LearningBackupTest` 3,
`LearningMigrationTest` 2. `:core:coach` **4** (`LearningToolsTest`). Changed: `ToolboxTest` unchanged in content
(tools hidden without the port), `LibraryDataTest` v1 tests generalised to "current version".

JDK 17, offline, this PC, 2026-12-06:

```
./gradlew --no-daemon --offline -Pshah.skipSigning=true test :app:assembleDebug --rerun-tasks
BUILD SUCCESSFUL in 2m 36s — 359 actionable tasks: 359 executed
```

Debug unit tests (JUnit XML): `:app` 73 · `:core:data` 104 (1 skipped) · `:core:coach` 83 · `:core:designsystem` 67 ·
`:core:update` 46 · `:core:engine` 41 · `:core:analysis` 45 · `:core:chess` 31 · `:core:sources` 27 (2 skipped) =
**517, 0 failures, 0 errors, 3 skipped** (opt-in live/real-bundle tests). Release variants: 441, 0 failures.
Baseline v0.1.1 was 478. APK: `app/build/outputs/apk/debug/app-debug.apk`. No device/emulator run (as instructed).

## 10. Limitations / not done

- **No device run**: the v2→v3 migration was tested on the JVM (SQL replay + Room opening a v2 file), not on a real
  installed v0.1.1. The hook's cost on the phone (rebuild loads all studied moves; up to 80 board probes per game)
  is unmeasured; it runs after the analysis is stored, so the UI already shows the result.
- **FSRS**: long-term scheduler only (no same-day learning steps), no fuzz, default weights (no per-user
  optimisation). The golden vectors check ts-fsrs's long-term scheduler with the weights of its test file; the
  default-weight path is hand-checked for the first review only.
- **"AVOIDED" is an approximation**: the board probe is rules-only (short forced searches, no engine), so it can
  miss a kind of position or see one the engine would not; `ALLOWED_TACTIC` is treated as "the opponent threatened a
  tactic". Offensive kinds require the exact tactic move. Chesskey classification-only imports cannot be checked
  (no patterns).
- GAME reviews (AGAIN/GOOD from real games) change the PATTERN card's FSRS state; if UI wants game evidence kept
  out of FSRS, filter `review_logs.source` or drop that step in `LearningLoop`.
- Two GAME reviews of the same card in the same millisecond keep one log (unique index); not reachable in practice.
- Planner: the seed only breaks ties; "recent" is 30 days; there is no puzzle-set availability check (the Learn
  theme may have few puzzles in the bundled subset — check `data.puzzles.byTheme`). LESSON cards are a placeholder.
- Streaks have no grace day; goal minutes only size the steps (no timer).
- The coach's system-prompt profile block, the template coach and `AutoReports` do not use the learning memory yet;
  no UI, notifications (N1) or file picker for backup.
- Arabic wording of the two coach labels is mine (not reviewed by a native speaker).
