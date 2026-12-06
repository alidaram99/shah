# NOTES — wave 4 library (`wave4/library`)

Branch `wave4/library` off `main` 0374368. v0.1 parity rows A5, C2–C4, C6–C9, C16, D1–D4, D6, D8, E7, E8, F16–F18
(from `FEATURE-PARITY.md` §1 and §2 "MISSING FROM PLAN") plus two v0.1.1 Review fixes. No edits to
`:core:designsystem`, `:core:coach` or `app/settings/**`; navigation got new destinations in
`navigation/ShahNavigation.kt` + `ShellRoutes.kt` only (the Settings "link"/"import" pages are reused as routes).

## Audit (before → after)

"Before" is what `main` 0374368 had, with the file that shows it. Paths are relative to the repo root;
`D/` = `core/data/src/main/kotlin/io/miro/shah/core/data/`, `A/` = `app/src/main/java/io/miro/shah/`.

| Row | Before | What I did | Files |
|---|---|---|---|
| **A5** open/share PGN | **missing** — manifest had only `shah://` VIEW links | VIEW filters for PGN MIME types and `*.pgn` paths, SEND filter for `text/plain` and PGN types. `MainActivity` reads the content (while it holds the URI grant) into `IncomingImports` and opens `shah://import` → import screen; waits for onboarding like other links. | `app/src/main/AndroidManifest.xml`, `A/MainActivity.kt`, `A/feature/library/IncomingPgn.kt`, `A/navigation/ShellRoutes.kt` |
| **C2** PGN file import | **partial** — `:core:chess` `Pgn.read` already parsed multi-game files (RAV, comments, NAGs, SetUp/FEN, 16 MiB cap); no importer, no UI (`D/importer` handled only chesskey bundles) | `PgnImporter`: classify every record, add finished standard games keyed by a hash of moves+players+result+date, find duplicates (same key, or a Chess.com link to a game already synced), owner side from the linked/imported handle, time class from `TimeControl`, opening/ECO/date tags; chunked transactions; import batch + issues rows. File picker (SAF `OpenDocument`, all types because `.pgn` MIME types are unreliable). | `D/library/PgnImporter.kt`, `A/feature/library/PgnImportViewModel.kt`, `PgnImportScreen.kt` |
| **C3** paste PGN | **missing** | Paste box + "Paste from clipboard"; shared text lands in the same flow. | same as C2 |
| **C4** encodings | **missing** | `PgnDecoder`: BOM (UTF-8/16LE/16BE), strict UTF-8, UTF-16 without BOM, else Windows-1256 (Arabic runs) vs Windows-1252; `confident=false` on a legacy guess → the screen shows the chooser (UTF-8, UTF-16, Latin-1, Windows-1252, Windows-1256) up front; re-decodes on choice. | `D/library/PgnDecoder.kt`, `PgnImportScreen.kt` |
| **C6** variants | **partial** — `PgnBuilder` rejected non-standard `Variant` tags; nothing kept | Preview and report say so politely; each refused record is kept **verbatim** in `import_issues.rawPgn` (kind `variant`/`unreadable`/`unfinished`/`in-progress`) and the whole file is kept (C8). Export of these records is v0.2 (C13). | `PgnImporter.kt`, `D/db/Entities.kt` |
| **C7** fair play | **partial** — `Pgn.read` refuses `*`/missing results by default; sync and the pipeline skip unfinished games | Import preview/report count and refuse unfinished games; additionally refuse a game whose link is one of the user's Chess.com Daily games **in progress** (`ChessComDailyGames`), and the C9 board refuses a FEN equal (board + side) to an ongoing Daily game. Fair-play line on the hub, import and board screens. | `PgnImporter.kt`, `A/AppContainer.kt` (`ongoingChessComLinks/Fens`), `A/feature/library/LibraryViewModel.kt` (`FenInput`) |
| **C8** original kept | **missing** | Original bytes stored once as `files/originals/<sha256>.pgn` (atomic temp+rename); SHA on the batch and every game; each game's `pgn` is its record text exactly as written. | `PgnImporter.kt`, `D/ShahData.kt` |
| **C9** board from FEN | **partial** — `Rules.parseFen` validated; `position/{fen}` was a read-only preview | `FenInput.check` (accepts "board side" shorthand; 11 localized reasons + in-progress refusal) and an analysis board: both sides move, branch, step, flip, copy FEN, eval bar + best-line arrow + legal-checked best line from Stockfish (depth 20, ≤ 6 s), "Play the best move". Reached from the hub ("Board from a position"). | `A/feature/library/LibraryViewModel.kt`, `AnalysisBoard.kt`, `LibraryScreen.kt` |
| **C16** example review | **missing** | `ExampleGame`: Legal vs Saint Brie, Paris 1750 (public domain, 13 plies, mate; the user plays Black and falls for 5…Bxd1??). Added on demand from Games' empty state or the hub, opened in Review, analysed on the phone in the foreground (nothing pre-written). Never counted (StudyFilter). | `D/library/ExampleGame.kt`, `A/feature/games/GamesScreen.kt`, `A/navigation/ShahNavigation.kt` |
| **D1** link + profile preview | **exists** — `AccountRepository.link` + onboarding O2 `FoundCard` (name + rating) | Hardened: stores Chess.com `player_id` (`chesscom.playerId`) for later rename detection (D7, v0.2); hub shows the linked account and links to O2 when none. | `D/Repositories.kt`, `A/feature/library/LibraryScreen.kt` |
| **D2** incremental sync | **exists** — ETag/304, closed months never refetched, newest first, 429 stop with retry time | Hardened: one sync at a time per process (mutex: worker, sync-on-open and "Sync now" can overlap), last-attempt timestamp, `human` flag on synced games. | `D/sync/ChessComSync.kt` |
| **D3** hourly + on open + Sync now | **partial** — manual sync in Settings › Data and Games pull-to-refresh; no background sync | `SyncWorker` (unique periodic, 1 h, first run after 1 h, `CONNECTED` + battery-not-low, exponential backoff 15 min; retry on 429/failure, stop when unlinked/unknown). Sync on app open when allowed and the last attempt is ≥ 10 min old. "Sync now" + "Sync automatically" switch in the hub; linking schedules it, disconnecting cancels it. | `D/sync/SyncWork.kt`, `A/AppContainer.kt`, `A/onboarding/OnboardingViewModel.kt`, `LibraryScreen.kt` |
| **D4** time classes | **missing** | Rapid/Blitz/Bullet/Daily chips (at least one stays on), stored in KV. `StudyFilter` applies them to the profile, Me, Today, the openings cache and the background analysis queue; games are never deleted or hidden from My games. | `D/library/LibraryPolicy.kt`, `D/Repositories.kt`, `D/db/Daos.kt`, `A/feature/me/MeViewModel.kt`, `A/feature/today/TodayAdapters.kt` |
| **D6** bot exclusion | **missing** — practice games vs the engine counted in the profile | `BotDetector` (opponent `…-BOT`/`_bot`, `Computer`, engine names, `Engine L4`; PGN `BOT` title / `program` type; deliberately narrow so "Botvinnik", "Talbot", "Maia", "Leela" stay human). `games.human` set by sync, PGN import and Play; older rows fall back to the detector. Bot games stay reviewable, show "vs computer", never count, are not queued in the background. | `LibraryPolicy.kt`, `ChessComSync.kt`, `PgnImporter.kt`, `A/feature/play/PlayViewModel.kt`, `A/feature/games/GamesScreen.kt` |
| **D8** disconnect | **partial** — `AccountRepository.unlink()` without UI | `disconnect(keepGames)`: clears username, player id, archive ETag/list and month bookkeeping; optionally deletes games that came **only** from Chess.com sync (cascade); imports and practice games stay. Dialog with "Keep my games" (default on); cancels sync work. | `D/Repositories.kt`, `LibraryScreen.kt` |
| **E7** background analysis of new games | **partial** — `AnalysisWorker` hourly + `runSoon` after onboarding/Settings sync; Games pull-to-refresh and any background sync did not queue analysis; workers could not see the consent | `LibrarySync.run` (shared by worker, hub and pull-to-refresh): sync → ratings → `runSoon` when new/joined games and consent. Consent mirrored to KV (`analysis.background`, absent = not allowed) by `AppContainer`. Own PGN imports are queued too. Queue = studied games only. | `D/sync/SyncWork.kt`, `A/AppContainer.kt`, `A/feature/games/GamesViewModel.kt`, `PgnImportViewModel.kt` |
| **E8** never downgrade | **partial** — rows per source, Shah never wrote chesskey rows; but a newer chesskey export replaced the stored one regardless of strength, and Review/stats/headline accuracy always preferred Shah's phone run over a deeper PC review | `EvidenceRank`: READY > machine (desktop > phone) > search (depth, else pass QUICK 10/STANDARD 16/DEEP 22, else nodes) > coverage > full. Importer keeps a stronger stored review (issue `kept-stronger`); pipeline never takes the game's headline accuracy from a stronger import and never replaces a stronger Shah row; `GameDetail.shown` (labels) = strongest, `GameDetail.evalSource` = strongest full analysis; Review shows the deeper imported labels with Shah's evals/lines/facts beside them; stats use the same rank. | `D/analysis/EvidenceRank.kt`, `D/importer/BundleImporter.kt`, `D/analysis/AnalysisPipeline.kt`, `D/Repositories.kt`, `D/profile/ProfileAggregates.kt`, `A/feature/review/ReviewModel.kt` |
| **F16** method explanation | **missing** | "How this review was made" card at the end of Summary: where labels and evals come from (engine, phone or computer), how labels and accuracy are computed, never-downgrade rule, coach only explains confirmed facts. | `A/feature/review/ReviewMethodCard.kt`, `ReviewMethod.kt` |
| **F17** diagnostics | **missing** | Behind "Details": per analysis — source, status (waiting/rejected + reason), engine, machine, search depth or pass, lines per position, label rules, level, moves reviewed X of Y, missing half-move ranges, original-file fingerprint. | same |
| **F18** source declaration | **missing** | Asked once per import (my own / published / shared with permission; pre-selected "my own" only when the user's handle plays); stored per game and batch. Own → profile + background analysis; others → reviewable on open, never counted. Review states the game's source and the declaration; My games shows "Imported PGN"/"Example". | `PgnImportScreen.kt`, `LibraryPolicy.kt` (`DeclaredSource`, `StudyFilter`), `ReviewMethodCard.kt`, `A/feature/games/GameLabels.kt` |
| **v0.1.1 (a)** "Player" + empty avatar | bug — Play saved the English placeholder "Player"; Review passed LTR-isolated names to `PlayerStrip`, whose avatar takes the first character (the invisible U+2066) | Play stores the linked Chess.com username (or `?`, never a placeholder) and `human=false`; Review maps legacy "Player" practice names to the localized "You"; strip names are passed without isolate marks (the strip isolates the rating itself), engine names localized. | `A/feature/play/PlayViewModel.kt`, `A/feature/review/ReviewModel.kt`, `ReviewScreen.kt` |
| **v0.1.1 (b)** ArrowLegend | private `ArrowLegend` in `ReviewScreen.kt` | Deleted; the board decorations and last move go to `BoardWithEvalBar(decorations=…, lastMove=…)` from `:core:designsystem`, which renders the legend and leaves out the played arrow. | `A/feature/review/ReviewScreen.kt` |

## Schema v2

`ShahDatabase.VERSION = 2`, `ShahMigrations.MIGRATION_1_2` (ALTER TABLE ADD COLUMN, nullable only — no row is
rewritten): `games.human/declaredSource/sourceName/importBatchId/originalSha`,
`import_batches.kind/encoding/originalSha/declaredSource`, `import_issues.rawPgn`. Exported
`core/data/schemas/…/2.json` is committed. The migration overrides both `migrate(SQLiteConnection)` and
`migrate(SupportSQLiteDatabase)` (the app uses the latter). `LibraryDataTest.migrationFromV1MatchesV2SchemaAndKeepsData`
builds a real v1 database from `1.json`, runs the migration SQL and compares every table column by column
(name, affinity, NOT NULL, primary key) with `2.json`, then checks the v1 rows.

## Behaviour changes worth knowing

- Practice games vs the engine and bot games no longer count in Me/Today/profile statistics and are no longer
  queued for *background* analysis (they are still analysed in the foreground when opened, as before).
- When a deeper chesskey PC review exists, Review shows **its** labels and accuracy even after Shah analyses the
  game on the phone; Shah's evaluations, best lines, facts and key moments are shown beside them.
- Games pull-to-refresh now also refreshes ratings and queues analysis of new games (with consent).
- New user-visible strings live in `values/strings_library.xml` and `values-ar/strings_library.xml` (same keys,
  Arabic plurals zero/one/two/few/many/other). Usernames, file names, FEN/SAN and engine names are LTR-isolated in
  text.

## Tests added

`core/data`: `PgnDecoderTest` (5), `PgnImporterTest` (6), `LibraryPolicyTest` (5), `LibraryDataTest` (4: profile
exclusion + time classes, disconnect keep/remove, auto-sync/consent settings, v1→v2 migration), `EvidenceRankTest`
(4), `SyncPolicyTest` (5; request period/constraints/backoff/initial delay). `app`: `FenInputTest` (3),
`AnalysisBoardViewModelTest` (2), `PgnImportViewModelTest` (5), `LibraryViewModelTest` (2), `ReviewMethodTest` (5).
One existing expectation changed on purpose: `AnalysisPipelineTest.importedLabelsStayAndShahRowsAreAddedBeside` now
expects the desktop chesskey accuracy to stay the headline number (E8).

## Verification

JDK 17 (`%LOCALAPPDATA%\Chesskey\toolchain\jdk-17.0.21.1+2`), offline, this PC, 2026-12-06:

```
./gradlew --no-daemon --offline -Pshah.skipSigning=true test :app:assembleDebug --rerun-tasks
BUILD SUCCESSFUL in 2m 16s — 359 actionable tasks: 359 executed
```

One last edit (board route uses the normalized FEN) followed; the same command without `--rerun-tasks` then ran
13 tasks (app recompiled, app tests re-run): `BUILD SUCCESSFUL in 45s`. Debug APK:
`app/build/outputs/apk/debug/app-debug.apk` (48.8 MB, arm64 + bundled NNUE).

Unit-test results summed from the JUnit XML reports (debug variant; the release variant runs the same tests with
the same results):

| module | tests | skipped | failures | errors |
|---|---|---|---|---|
| `:app` | 54 | 0 | 0 | 0 |
| `:core:data` | 66 | 1 (opt-in real-bundle smoke test) | 0 | 0 |
| `:core:chess` | 31 | 0 | 0 | 0 |
| `:core:analysis` | 45 | 0 | 0 | 0 |
| `:core:engine` | 41 | 0 | 0 | 0 |
| `:core:sources` | 27 | 2 (opt-in live tests) | 0 | 0 |
| `:core:coach` | 65 | 0 | 0 | 0 |
| `:core:designsystem` | 53 | 0 | 0 | 0 |
| `:core:update` | 46 | 0 | 0 | 0 |
| **total** | **428** | **3** | **0** | **0** |

Baseline on `main` 0374368 before this work: the same command was green (`BUILD SUCCESSFUL in 2m 57s`).

## Limitations / not done

- **No device or emulator run** (shared emulator not used, as instructed). Not exercised on a device: the
  manifest intent filters (which apps offer "Open with Shah" depends on the MIME type/path the sender uses), SAF
  reads, WorkManager scheduling of `SyncWorker`, the Room migration on a real v1 install (tested on the JVM against
  the schema JSON only), the analysis board with the real Stockfish, and the visual layout in Arabic RTL.
- Bot detection is name/tag based: Chess.com's public archive has no "vs computer" flag. A bot account with a
  human-looking name counts as human; a human named like `x-bot` is treated as a bot (shown "vs computer").
- Encoding detection only chooses between UTF-8/16 and Windows-1256/1252 for legacy files; other code pages
  (e.g. Cyrillic) need the chooser and are not in it.
- The in-progress check uses Chess.com **Daily** games only (the public API does not list live games); live
  games are caught by the `*`/missing result rule.
- Variant and unreadable records are kept verbatim in the database and the original file is kept, but there is no
  UI yet to view or export them (C13/export is v0.2).
- The import report shows counts, not the per-game issue list; the per-game reasons are stored (`import_issues`).
- `CoachWiring`'s game store (app/coach, AI-trust area) still sees all games, including bot games and the example;
  only Me, Today, the profile and openings use the study filter.
- Time-class filtering applies to Chess.com games; imported PGNs are filtered by the F18 declaration instead.
- The Settings › Data "Sync" button (not in my scope) still syncs without the library helpers; it already queues
  analysis itself.
- Lichess/Chess.com game links in shared text (fetch the PGN) are not supported.
