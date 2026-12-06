# NOTES — app follow-ups before v0.1.1 (`wave4/app-followups`)

Branch `wave4/app-followups` off `main` e6605a1 (all of wave 4 merged). Not merged, not pushed. `version.properties`
untouched. Scope: `:app`, small hooks in `:core:data` (Chess.com pause) — **no change to `:core:designsystem`**,
`:core:coach` or `chesskey`/`private`. Paths below are relative to the repo root; `A/` = `app/src/main/java/io/miro/shah/`.

## 1. P1 design wiring (NOTES-design-p1.md)

| Item | What was done | Where |
|---|---|---|
| **P1-4** eval number | `ReviewScreen(showEvalNumber = …)` replaces the hard-coded `showNumber = false`; the shell passes `prefs.showEvalNumber` (Settings › Board › "Show evaluation number"). **The setting is still off by default** (spec: "hidden by default for a 600–700 player"), so a fresh install shows the bar only; switch it on to see `+0.4` / `M2` (`en-light-review.png`, `ar-dark-review.png`). If you want it always on in Review, flip `AppPrefs.showEvalNumber` default — I did not, because the spec and the settings screen say off. | `A/feature/review/ReviewScreen.kt`, `A/navigation/ShahNavigation.kt` |
| **P1-6** variation lines | Review best line and the analysis-board best line use `VariationLine(...)` instead of `ltrIsolate(<whole line>)`. In Arabic the numbered tokens now flow right-to-left (first move on the right), each token intact (`ar-dark-fen-board.png`). | `ReviewScreen.kt` (`BestLineCard`), `A/feature/library/AnalysisBoard.kt` |
| **P1-8** signed numbers | Audit grep over `app/src/main` and `core/coach/src/main` for `"+$…"`, `"−$…"`, `%+`, `shortLabel`, signed deltas: **no unisolated signed number is rendered in app or coach-template text** (template text only has unsigned `accuracy N%`; `CoachToolbox.evalText` `%+.1f` is tool output for the model, not UI; the eval bar/number come from the design system). Nothing to route, so nothing was changed; the only signed values on screen are in the design-system eval bar, which already uses `formatEval`. | — |
| **P1-9** SAN chips | `CoachMessage(…, onSanClick = …)` at every call site (ReviewScreen summary card, CoachChatScreen ×4, MomentTrainerScreen ×3, PuzzleScreen ×2) and `coachText(...)` for the Review coach line under the board. **Review:** tapping a chip jumps to that move of the game (`plyForSan`, nearest to the current ply; check/annotation marks ignored; moves that are not in the game, e.g. an engine alternative, do nothing). Verified on the emulator: tapping `Bxf7+` in the coach text of 5…Bxd1 moved the board to ply 11. **Coach chat / Moment trainer / Puzzle:** no natural target, so `NoSanAction` (no-op, chip is styled and clickable but does nothing). | `ReviewLogic.kt` (`plyForSan`), `ReviewViewModel.kt` (`showSan`), `A/feature/today/TrainingUi.kt` (`NoSanAction`), screens above |
| **P1-12 / P1-13** fields | `SecretEditor` (AI key, Lichess token) is now `ShahTextField(secret = true, ltr = true)` with a `PasteTrailingButton`. A saved secret is **never held in UI state**: only `secretTail()` (last 4 chars) is kept and shown through the design system's `LastFourMask` (`••••••••0002` verified on the emulator with a fake key `test-key-not-real-0000…`, cleared afterwards). A saved key shows "Replace" / "Clear". `FLAG_SECURE` is set while any secret editor is on screen (ref-counted `SecureWindowGate`, cleared when the page is left). **Verified:** adb screencap of the AI-coach page with a provider selected is fully black; the usage/sharing sub-pages are not. Other fields: PGN paste box → `ltr = true`; Games search `OutlinedTextField` → `ShahTextField`. There is no SAN input field in the app. No `OutlinedTextField` is left in `A/`. | `A/settings/ServiceSettings.kt`, `PgnImportScreen.kt`, `GamesScreen.kt` |
| **P1-14** plurals | The 13 Arabic `onb_*` plurals now have all six CLDR forms (zero/one/two/few/many/other, natural phrases, e.g. «مباراتان جديدتان»); `review_summary_chesskey` and `games_sync_count` became plurals in both languages; `games_moment_count` / `play_moves` were replaced by the design-system `formatMomentCount` / `formatMoveCount` (the `count_moves`/`count_moments`/`eval_a11y_mate`/`eval_graph_a11y` plurals were already 6-form in `:core:designsystem`). Seen on the emulator: «نقلتان» (play result), «لحظة واحدة», "1 moment / 0 moments", «الأفضلية خلال المباراة، 7 نقلات». The Arabic copy is mine (MSA), not reviewed by a native speaker. | `app/src/main/res/values{,-ar}/strings.xml` |

## 2. Chess.com pause (one guard)

`ChessComSync.sync()` is the single funnel of every Chess.com sync (worker, sync-on-open, onboarding, Games
pull-to-refresh via `LibrarySync`, hub "Sync now", Settings › Data). It now checks `Keys.KV_SYNC_PAUSED` **first**
and returns the new `SyncReport.Status.PAUSED` without any request, without recording a sync attempt. The app mirrors
`settings.chessComPaused` into that KV flag (`PauseMirror`, started in `AppContainer.onAppStart`, rewrites the flag and
re-applies the WorkManager schedule on every change; the flag is also written before the on-open sync is decided).
`SyncPolicy.allowed/shouldSyncOnOpen(paused)` keep the periodic work unscheduled and the on-open enqueue off while paused;
`SyncPolicy.next(PAUSED) = STOP`. Screens show "Chess.com sync is paused by you" for `PAUSED` (Games banner,
hub result, onboarding result, Settings › Data). The old Settings-only check was removed (the guard replaces it).
The Background-work text no longer says the sync "does not run on its own".
**Verified on the emulator:** Sources → switch "Sync my games" off → Games → Sync shows the paused message.
Not covered by the pause (and not changed): the Chess.com *Daily games in progress* lookup used for fair play
(`ChessComDailyGames`), the profile lookup when linking (a user action).
Tests: `ChessComSyncTest.pausedSyncMakesNoRequestAndRecordsNoAttempt` (MockWebServer, 0 requests, no attempt row,
resumes after un-pausing), `SyncPolicyTest.pauseStopsEveryAutomaticEntryPoint`, `PauseAndSecretsTest.pauseIsMirroredOnEveryChangeAndTheScheduleReapplied`.

## 3. Coach game list

`StudiedGames(store, filter)` wraps the coach's `GameStore` inside `CoachWiring.ports` (the live-game check keeps the raw
store): `games()` / `game(id)` return only games that pass `StudyFilter.studied` with the user's time classes — the
same rule as Today/Me/profile, so practice games vs the engine, bot games, the bundled example, imports declared as not
one's own and unstudied time classes are invisible to the coach and its tools (`list_recent_games`, `get_game`, the
auto report). `AutoReports` candidates are filtered the same way (no wasted question on a game the coach cannot open).
Excluded games remain reviewable in the app. Test: `CoachWiringTest.coachSeesOnlyStudiedGames` (8 stored games,
two time-class settings, both `recent()` and `game(id)`).

## 4. Board sounds

Same "Board sounds" switch (default on) as Play. **Review:** one sound per single forward step through the game or
through a best line, and one when "try the best move" is judged; jumps, stepping back and a game's first state are silent
(`ReviewSoundTracker`, `ReviewSoundEffect`). **Puzzles:** the solver's move (right or wrong) and the opponent's reply
(`PuzzleSoundTracker`, `PuzzleSoundEffect`); set-up, undo and hints are silent. Not added to the Moment trainer (not asked).
Tests: 3 `ReviewViewModelTest` cases on real VM states, `PuzzleSoundTest` (3). On the emulator an `AudioTrack` for
`io.miro.shah.debug` was created when stepping in Review and in Play (`dumpsys audio`); **nothing was heard** (no
audio output checked) and the puzzle path was **not** run on the emulator (catalog import) — unit tests only.

## 5. Room v1 → v2

The existing `LibraryDataTest.migrationFromV1MatchesV2SchemaAndKeepsData` (SQL replay + column-by-column comparison with
`2.json`) stays. New: `roomOpensAV1DatabaseFileAndMigratesIt` builds a real v1 **file** from the committed `1.json`
(`createSql`, Room's identity table with the v1 hash, `user_version = 1`, rows in `games`/`kv`), opens it with
`Room.databaseBuilder(...).addMigrations(*ShahMigrations.ALL)` (JDBC driver), so Room runs the migration **and validates
the schema against v2**; then reads the v1 rows through the DAOs, inserts a game with the new columns, and checks
`user_version = 2` and the v2 identity hash on disk. Caveats: the test uses WAL (TRUNCATE journal hit
`SQLITE_IOERR_DELETE` on Windows) and the driver overload `migrate(SQLiteConnection)`; the app uses the
`SupportSQLiteDatabase` overload, which runs the same `V1_TO_V2` list. Not run on a real v1 install.

## 6. CHANGELOG

`## 0.1.1` with `### ar` / `### en`, 5 bullets each (PGN import/share + FEN board, hourly Chess.com sync + bot exclusion,
AI limits/usage/consent + Privacy/About/Licences, sounds in Review/puzzles + bidi numbers, review fixes).

## 7. Emulator walkthrough (emulator-5554, API 36 x86_64, 1080×2400, airplane mode = no network)

APK: `-Pshah.skipSigning=true -Pshah.engine.emulator=true :app:assembleDebug`; installed over the existing debug build,
app data cleared first. Walked, in English/light then Arabic/dark: onboarding "Get started → Skip → Skip for now" → Today →
Games (empty state → "See an example review" → analysed on the phone in the foreground) → Review Summary and Moves
(key moment 5…Bxd1: badge top-right, "Best / Threat" legend, `M2` number, move strip centred, no "Player" label — the
practice game shows "You" / «أنت») → Settings (all pages: AI coach incl. key editor, Privacy and sharing, Usage and
limits, Sources, Background work, Privacy, About, Board and pieces) → Play vs engine (move, resign, review) → Coach (basic
coach answer) → Add games hub → Paste PGN screen → **Android VIEW intent** with a `.pgn` (content URI with read grant) →
preview → "Published games" → added → Board from a position (typed FEN, engine line) → pause switch.
`adb logcat -b crash` was empty and there was no `AndroidRuntime` fatal in the whole session.

VIEW intent findings: `content://` + `application/x-chess-pgn` works (file name, players, encoding, source question,
import, "original kept"); a `file://` URI is refused with "Shah couldn't open this file. Choose it again from Files."
(expected on API 36); an illegal-move PGN is reported as "1 game can't be read". **Bug found and fixed:** opening a second
file while the import screen was already showing pushed a second, empty import screen (three after three opens) —
`launchSingleTop` on the link navigation; re-verified (one Back leaves the screen).

Screenshots, `docs/design/renders/v0.1.1/` (1080×2400): `en-light-*` and `ar-dark-*` for **today, games, review,
fen-board, settings, settings-ai, privacy, about, play, coach**, plus library, pgn-import, sources, background,
ai-usage, ai-sharing; extras `en-light-games-empty`, `en-light-review-summary`, `ar-dark-play-result`. The AI-coach page
with a provider selected cannot be captured (FLAG_SECURE); `settings-ai` shows it with the basic coach.

### Defects fixed (all seen in screenshots)
1. Second import screen stacked on top when a PGN is opened while the screen is up (above).
2. Games header: "My games" title and Search/Sync buttons were not vertically aligned.
3. Coach chat: the Send/Stop button was aligned to the field label instead of the field.
4. Privacy and Background-work cards: paragraphs touched each other (no gap) → `SpacedCard` / spaced column.
5. About: the "Chess engine" label wrapped into two lines beside the long engine id.
6. Add-games hub: only the first row had an icon (text indent differed) → all rows have one.
7. PGN import: summary/report card not full width (uneven right margin); paste box left a 100 dp empty gap (forced
   160 dp min height around a 56 dp field).
8. Chess.com sync text on the Background page was stale (said it never runs by itself).

### Remaining (not fixed)
- **Eval graph stops early** when the engine stopped after finding a forced mate (example game: evals exist up to ply 10 of
  13, the graph ends at ~76 % of the width, in Arabic on the left). It is the stored data (`evals` has no entries for
  plies 11–12); inferring them would invent numbers, so left alone. Worth a look in `AnalysisPipeline`.
- Review › Moves: the coach explanation sits below the fold (board + strips + move strip fill the 2400 px screen); it is
  reachable by scrolling, but the first sentence is cut by the transport bar.
- Games list cards use legacy Material styling with low-contrast grey text and the Games/Today pages mix Material buttons
  with design-system components (not P1 scope).
- Arabic percent shows as «%100» (standard bidi behaviour after Arabic letters), "tokens" stays English on the usage page.
- About shows `0.1.0-debug` (version not bumped, as instructed).
- First "What should I study?" on a fresh install took ~35 s to answer (the basic coach's puzzle lookup triggers the bundled
  catalog import); not investigated further.
- Not tested: TalkBack, 200 % font scale, real Chess.com sync/linking (no network), AI provider calls, sounds audibly,
  puzzle sounds on a device, Moment trainer, the share (`SEND`) intent.
- `LocalClipboardManager` deprecation warnings (now also in `ServiceSettings.kt`).

## Verification

JDK 17, offline, this PC (2026-12-06):

```
./gradlew --no-daemon --offline -Pshah.skipSigning=true test :app:assembleDebug --rerun-tasks
BUILD SUCCESSFUL in 2m 26s — 359 actionable tasks: 359 executed
```

Debug-variant unit tests (JUnit XML), **0 failures, 0 errors**, 3 skipped (opt-in live / real-bundle smoke tests):
`:app` 73 · `:core:coach` 79 · `:core:data` 69 (1 skipped) · `:core:designsystem` 67 · `:core:engine` 41 ·
`:core:sources` 27 (2 skipped) · `:core:update` 46 · `:core:chess` 31 · `:core:analysis` 45 = **478**. The release variants run
the same tests (402) with the same result. 13 tests are new in this branch: `ChessComSyncTest` +1, `SyncPolicyTest` +1,
`LibraryDataTest` +1 (Room v1 file), `ReviewViewModelTest` +3, `PuzzleSoundTest` 3, `CoachWiringTest` +1,
`PauseAndSecretsTest` 3. The debug APK at `app/build/outputs/apk/debug/app-debug.apk` from this run is the normal
(arm64) build; the emulator build used `-Pshah.engine.emulator=true`.

Emulator left as found except: debug app data was cleared and now holds test games, `sample.pgn` / `casual.pgn` /
`opera.pgn` are in `/sdcard/Download`, system dark mode is off and the app locale is English.
