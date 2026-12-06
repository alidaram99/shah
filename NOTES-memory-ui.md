# NOTES — v0.2 memory UI (`wave5/memory-ui`)

The memory side of v0.2 «الحلقة» ("the coach remembers"): slices **P0-7** "Did it repeat?" card, **P0-8** Coach memory
(Me entry, M1, M2, hide / show), **P0-9** study reminder (channel, daily notification, settings page, primer) and
**P0-10** learning backup (B1). Branch `wave5/memory-ui` off `main` a47d81a. Not merged, not pushed. Specs:
`docs/design/v0.2/04…07, 08, 09`. Renders: `docs/design/renders/v0.2-memory/`.

**Not touched:** `app/feature/today`, `app/feature/session`, `:core:designsystem`, `version.properties`, `CHANGELOG.md`, Room
schema (still v3, no migration, no entity change), `C:\projects\chesskey`, `private/`.

---

## 1. What was built

| Slice | Built | Where |
|---|---|---|
| P0-7 D1 card | Full card on Review › Summary under the coach card: repeated / avoided / didn't-come-up rows (repeated first, max 3 + "Show all"), row tap → Moves at that ply, move chip, streak line ("N games in a row without repeating"), follow-up caption, "clean game" line, short-game note, **two-state fallback**, analysing / error (retry) / "after 5 games" states; **absent** when no tracked patterns, the game isn't his, or every verdict is for a hidden pattern | `feature/review/RepeatCardModel.kt` (pure mapper + VM + source), `RepeatCard.kt` (UI); `ReviewScreen` gets an optional `repeatCard` parameter |
| P0-8 Coach memory | Me entry card (`MemoryEntryCard`, replaces "Your top patterns" while present); **M1** (intro coach card + caption, Working on ≤ 3 + "Show all", `PatternCard` with `TrendChip`, "was … now …", compact `RepeatTimeline` + counts as text, due card with ring, Mastered rows, Hidden section with **Show**, footer → backup) with all states (loading skeleton, empty/no games, **few games** < threshold with progress, nothing working on, nothing due, first day, error + retry); **M2** (trend chip large, explanation, example position on a 160dp board with played/best arrows → opens the game at that ply, **Sparkline**, **D2 timeline** via `RepeatTimelineRow` newest first + "tracking started" divider + "Show all", in-memory count, Practise, mastered variant, hidden banner); ⋮ **Hide** (immediate, snackbar **Undo** 8 s) | `feature/memory/*` |
| P0-9 reminder | `study_reminder` channel (IMPORTANCE_DEFAULT); inexact daily alarm (`AlarmManager.setWindow`, 15 min, **no** exact-alarm permission) re-armed after each delivery, **reboot, time-zone change, clock change, app update**; delivery rules (one a day, skipped when today's session is complete, quiet hours 22:30–08:00, selected days, "opened Shah in the last 60 min", blocked in Android); N3 copy variants (ready+reviews/fix, idea, yesterday's position, streak ≥ 3, one step left); "Later" (snooze 1 h, once a day); deep link `shah://session`; settings page (switch, time picker, day chips (≥ 1), blocked-by-Android banner + "Open Android settings" that refreshes on resume, fixed quiet hours row, live preview card); `StudyReminderPrimer` | `settings/Reminder*.kt`, `settings/StudyReminderUi.kt`, `res/drawable/ic_stat_shah.xml` |
| P0-10 backup | Settings › Data › **Learning backup** (B1): info card, "What's included?" sheet, last-backup line, **Save** via SAF `CreateDocument`, **Restore** via `OpenDocument` → reading → **preview sheet** (file summary, Merge / Replace radio cards, exact change counts, "will link after you sync") → Replace **dialog** (destructive) → result with **Undo restore** (snapshot written before any restore; offered for the rest of the day) → all B3e errors (not a Shah file, newer Shah → "Check for updates", damaged + copyable details, empty, same as phone, write failed) | `settings/LearningBackup*.kt`; data side in `:core:data` (§3) |

## 2. How the session worker uses the reminder (API)

```kotlin
// 1) Recap (after the first finished session): show the primer card. It shows itself only when allowed
//    (never at launch, ≤ 2 asks, the 2nd at least 7 days after the 1st, not when the reminder is on).
StudyReminderPrimer(onDone = { /* optional: answered (not now / allowed / denied) */ })
//    API 33+: "Remind me" opens Android's POST_NOTIFICATIONS dialog; granted → reminder on at the chosen time, all days.

// 2) Anything else:
ReminderScheduler.apply(context)            // re-arm from stored choices (the app already does at start / boot / tz change)
ReminderScheduler.isBlocked(context)        // Android has notifications (or the channel) off for Shah
ReminderScheduler.setPrefs(context, ReminderPrefs(enabled = true, hour = 20, minute = 0))
```
`StudyReminderPrimer` is in `app/settings/StudyReminderUi.kt` (package `io.miro.shah.settings`). The "skip if the session is done"
rule reads `SessionRepository.todaySession().isComplete` at delivery time, so as soon as the session worker marks the steps DONE
(→ `completedAt` set) no reminder is sent that day. `shah://session` is mapped to the Today tab in `ShellRoutes.externalRoute`
(`"session" -> TODAY`) and declared in the manifest; **the session worker should replace that line** with its own route
(`shah://session` → next undone step). Expect a one-line conflict there.

## 3. Changes outside `:app` (additive, no schema change)

`:core:data` was extended (the data layer had no hide, preview, replace or snapshot support); every change is additive and tested
(`MemoryControlsAndBackupTest`, 7 tests; `LearningBackupTest` untouched and green):

* `MemoryRules` (thresholds the UI reads: `MIN_PATTERN_GAMES` = 5 (Q-M1), `TREND_WINDOW` = 10, `MASTERY_GAMES` = 5, …) and
  `MemoryControls` (`ShahData.memory`): `hide` / `show` / `observeHidden`. The hidden set is one KV row (`memory.hidden`). Hide
  **suspends** the pattern's cards (paused, not deleted); Show resumes them and spreads cards that became overdue over the next
  3 days. `SessionRepository.plannerInput` drops hidden patterns from the weaknesses, so Fix / Learn / Play focus ignore them.
* `LearningBackup`: `parse`, `preview(text)` (exact "what will change": new / updated / up-to-date positions, positions that link
  after a sync, file vs phone summaries, empty-file and nothing-to-merge flags; it runs the real merge inside a transaction that is
  rolled back), `restore(text, RestoreMode.MERGE | REPLACE)` (Replace = wipe + load in **one** transaction), `wipe()`;
  `LearningBackupFile.hiddenPatterns` (optional, so v1 files from before still load); DAO `deleteAll*` queries.
* **Export now excludes** MEASURED facts (ratings, openings, results — derived from games) and any `rating.*` fact, so the file has no
  ratings, openings, usernames, opponents, PGN, URLs or secrets. The test scans an export of a seeded phone for the username,
  opponent names, `[Event`/PGN text, `http`, `chess.com`, Elo values, opening names and every identity field of every stored game.

## 4. Deviations from the design (and why)

1. **Thresholds follow `:core:data`, not the design text.** Trend = last 10 vs previous 10 pattern games (GONE / NEW / RISING /
   FALLING rules in `PlayerModelBuilder.trend`), mastered = 5 clean pattern games after training (`MASTERY_GAMES`), patterns shown
   from 5 analysed games. M2's mastered line therefore says "…the last **5** games where it came up" (number from `MemoryRules`),
   not 8. The M4 copy (P1) must use the same numbers.
2. **"Avoided" fallback is data-driven.** `LearningLoop` records AVOIDED only where its board probe can tell. The card/M1 use the
   three-state wording as soon as *any* verdict ever said AVOIDED; otherwise (never) they use the two-state wording "Repeated /
   Didn't repeat" and hide the chances counts (Q-R1). It can flip on a user's first games; both wordings are true.
3. **Due counts are positions** (MOMENT + PUZZLE cards, not paused). `PlayerModel.dueCount` also counts PATTERN cards (bookkeeping
   for "did it repeat?"), so M1's "3 today" can be lower than that number: the session worker should count the same way for the
   Review step.
4. **Primer preselection** uses the local hour when the Recap is shown (≈ the hour of today's session) → nearest of 8:00 / 20:00 /
   22:00. Chips read "Morning 8:00" (no AM/PM; 24 h phones: "Morning 08:00").
5. **No `snd_notify` sound exists in the repo**: the channel uses the system default notification sound (Q-N3 "soft by default").
6. **Sparkline** is a minimal `:app` composable (`feature/memory/Sparkline.kt`, tokens `sparklineHeightDetail`); the design-system
   one doesn't exist (NOTES-ds-v02 §5). Icons the design system lacks (bell, lock, eye, upload) are in `ui/common/MemoryIcons.kt`.
7. **Repeated rows with ≥ 2 repeats** say "Repeated N times. First: move X" (the data keeps the first ply and a count, not every ply);
   the "ignored Qh4" detail of the design is not available (no reason string is stored).
8. **Backup file format** is memory-core's `shah.learning/v1` (cards/logs/patterns/recurrences/sessions + `hiddenPatterns`), not
   the B4 sketch; games are referenced by their opaque key (`chesscom:<uuid>`), which the file keeps so positions re-link (Q-B1).
   Reminder / session *settings* are not part of the file (they live in app preferences).

## 5. Not done / known limits

* **M3 beyond Hide** (P1-4): "Not right?" sheet, instance exclusion, "I know this now" proof, free-text note, long-press timeline row.
* **M4 "How the coach decides"** sheet and the ⓘ button (P1-6); M2 **"Why it happens"** (needs S1c answers, P1-3).
* **TrendChip "Came back"** is never produced: the data layer does not keep that a pattern *was* mastered once it repeats.
* M1 **"Analysing N new games"** banner (no cheap, honest source for "queued games"); M1 footer **backup nudge** (P1-8).
* D1: the **compact row on Today**, the S4 line and the **new-game notification** (P1-5) belong to other slices; the coach line that
  explains the move when opening an *avoided* row (« هنا تجنّبت… ») is not written (the Moves tab opens at the ply).
* N2: the "New game reviewed" switch and "Send a test reminder" (P1), editable quiet hours (fixed 22:30–08:00 as the build list allows).
* Reminder: not verified over a real week or on a locked/doze device; the "simulated week" is a unit test of the decision rules.
  No exact alarms, so delivery can be up to the 15-minute window (and OEM battery managers may delay it, Q-N2).
* "Open memory" after a restore navigates to M1; "Review now" and `shah://session` go to Today until the session hub exists.
* The error state of M1/M2 and the loading skeletons are rendered from the gallery, not from a real failing database.

## 6. Tests and verification

New tests (all synthetic data): `:app` **72** + `:core:data` **7** = **79 new test methods** (the full run counts below show the totals).

| Suite | Tests | What it pins |
|---|---|---|
| `MemoryModelTest` (app) | 17 | M1 states (empty, few games below `MemoryRules.MIN_PATTERN_GAMES`, normal, all mastered, hidden), trend mapping, timeline = last 10 verdicts oldest first, two-state fallback, due buckets in the phone's zone, ring counts, M2 timeline order / tappable rows / in-memory count, sparkline direction (RTL) |
| `MemoryViewModelTest` (app) | 4 | hide → Hidden section + event, Undo (show), failed hide, error → retry, detail loads extras |
| `RepeatCardTest` (app) | 14 | D1 absent (no tracked patterns, not his game, hidden), present, ordering, "Show all", mixed, **two-state fallback**, clean game, streak, short game, analysing, "after 5 games", error/loading |
| `ReminderRulesTest` (app) | 18 | next trigger (day selection, past times, zone change), quiet hours 22:30–08:00, **skip if the session is done today**, **a simulated week posts at most one per day**, recently opened, blocked, snooze rules, N3 copy variants, `SessionSnapshot.of(DailySession)`, primer: ≤ 2 asks and ≥ 7 days apart, preset |
| `LearningBackupViewModelTest` (app) | 13 | export ok / failure / dated name, preview counts, every B3e error, merge direct, Replace asks first, snapshot before restore, **Undo restore** (same day only), failed restore leaves nothing |
| `MemoryStringsTest` (app) | 6 | **AR = EN keys** (strings and plurals), all six Arabic plural forms, no `%d`, argument sets match, Arabic really Arabic, titles verbatim, banned words absent |
| `MemoryControlsAndBackupTest` (core:data) | 7 | hide suspends / show resumes + spreads overdue, hidden pattern leaves the session plan, **export content scan** (no username, opponents, PGN, URLs, `chess.com`, Elo values, opening names, ratings, secrets), preview counts (merge/replace) and "writes nothing", Replace = file, snapshot Undo, hidden union, bad files |

Full run, JDK 17, offline, this PC:

```
./gradlew --no-daemon --offline -Pshah.skipSigning=true test :app:assembleDebug --rerun-tasks
BUILD SUCCESSFUL in 3m 11s — 359 actionable tasks: 359 executed (re-run after the last code change)
```
Debug unit tests (JUnit XML): `:app` 152 · `:core:data` 111 (1 skipped) · `:core:coach` 83 · `:core:designsystem` 92 · `:core:update` 46 ·
`:core:engine` 41 · `:core:analysis` 45 · `:core:chess` 31 · `:core:sources` 27 (2 skipped) = **628, 0 failures, 0 errors, 3 skipped**
(opt-in live tests). Baseline reported by memory-core: 517.

## 7. Debug tools (debug build only)

`app/src/debug`: `MemoryGalleryActivity` (all screens/states on fake data; `adb shell am start -n io.miro.shah.debug/io.miro.shah.debug.MemoryGalleryActivity --es screen m1_ready --es lang ar --ez dark true [--ef font 2.0] [--es pattern KEY]`)
and `DebugSeedReceiver` (`--es cmd seed|few|clear|ui|notify`; 24 invented studied games + learning record; removes only what it added).
Neither exists in release builds.

## 8. Renders and device checks

`docs/design/renders/v0.2-memory/` — every new screen/state in **AR-RTL dark** and **EN-LTR light** (`<screen>-ar-dark.png`, `<screen>-en-light.png`;
the debug gallery on fake data: m1-ready/few/empty/error/loading/first-day/nothing-due/all-mastered, me-card, m2-hanging/mastered/hidden/tactic, d1 (all
states in one scroll), primer, reminder, backup, bk-merge/replace/replace-dialog/done/undone/err-not/err-newer/err-damaged/err-same), plus **EN at 200 % font**
(`*-en-font200.png`: m1-ready, d1, primer, reminder, me-card, m2-hanging) and `device/` (the real app on emulator-5554 with real data from the debug seeder
and the real system dialogs). I looked at them; what I fixed from them: the primer chips said "Morning 8:00 AM" (now "Morning 8:00"), M1's title was cut
at 200 % (now the short form "Coach memory" from fontScale 1.3, Q-C1), AR sheets rendered in English in the gallery (gallery fix only), and the
Settings reminder switch was disabled before Android's permission dialog had ever been shown (now it asks; "blocked" only after a refusal or when
notifications/channel are off).

Verified **on the emulator** (API 36, x86_64, debug build, real code paths): hide → snackbar Undo → Hidden section → Show (KV and cards updated);
D1 card on a real Review Summary and the row tap opening Moves at ply 6 (Nf6 ??); the Me entry card; M1/M2 on 28 games / 24 verdicts;
reminder switch → Android permission dialog → alarm armed for 20:00 (`dumpsys alarm`), switch off → alarm cancelled; the `study_reminder` notification
(title, body, "Later" action) and a tap on it opening the app; backup export through the system "Save" dialog (file `shah-learning-2026-12-06.json`,
22 KB, scanned: no username, opponent name, `chess.com`, `http`, `[Event`); restoring that same file from the system "Open" dialog → "Everything in the file
is already on this phone." **Not** verified on the device: a boot / time-zone broadcast re-arming the alarm (the shell may not send protected broadcasts;
only the code path exists), the daily alarm actually firing at 20:00, and a merge/replace restore of a *different* file (covered by `:core:data` tests and the
sheet renders). Data left on the emulator: the session worker's learning record was kept and put back (`--es cmd restore`); my seeded games were removed;
the reminder is off; app language en / theme light as found; `shah_memory_prefs` holds my primer/permission flags.

## 9. Shared files I touched (merge notes, all small)

| File | Edit |
|---|---|
| `navigation/ShahNavigation.kt` | imports; `memoryActions`; `memoryEntry =` slot on Me; routes `memory` and `memory/pattern/{key}`; `repeatCard =` on the Review route; `openMemory =` on the settings screens (all contiguous / one-liners) |
| `navigation/ShellRoutes.kt` | `MEMORY`, `MEMORY_PATTERN`, `memoryPattern()`, and in `externalRoute`: `"memory"` and `"session" -> TODAY` (**the session worker should replace the `session` line**) |
| `AndroidManifest.xml` | `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `ReminderReceiver` (not exported; boot / time-zone / clock / package-replaced), `shah://session` and `shah://memory` hosts |
| `AppContainer.kt` | one line in `onAppStart`: `ReminderScheduler.onAppStart(app)` (channel, foreground tracking, re-arm the alarm) |
| `settings/SettingsScreen.kt`, `ServiceSettings.kt` | pages `REMINDER` (third in the list, after Appearance) and `BACKUP` (row in Data); `SettingsScreen` gets `openMemory` (defaulted) |
| `feature/me/MeScreen.kt` | optional `memoryEntry` slot; the v0.1 "Your top patterns" list is skipped while it is present |
| `feature/review/ReviewScreen.kt` | optional `repeatCard` parameter, one line under the coach summary |
| `:core:data` | see §3 (`ShahData.memory`, `MemoryControls`, backup preview/replace/wipe, `Keys.KV_HIDDEN_PATTERNS`, DAO deletes, planner filters hidden) |
| `app/src/debug/**` | gallery + seeder (debug only) |
