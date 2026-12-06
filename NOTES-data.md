# NOTES — `:core:data` (wave 2, branch `wave2/data`)

Room database, chesskey bundle importer, Chess.com sync, background analysis pipeline, profile v1 aggregates,
puzzle repository and Flow repositories for the UI. Package `io.miro.shah.core.data`. No DI framework:
`ShahData.get(context)` wires everything.

Dependencies added to `:core:data` (all already in the offline cache): `:core:engine` (api), WorkManager 2.10.1,
coroutines, OkHttp, plus `androidx.core:core-ktx` and `lifecycle-process` to pin WorkManager's transitive
androidx.core/lifecycle to the app's versions (the 2.6.x versions WorkManager asks for alone are not cached).
Tests: MockWebServer and `org.xerial:sqlite-jdbc:3.41.2.2` (new `libs.sqlite.jdbc` entry in
`gradle/libs.versions.toml`; the jar was already cached because Room's compiler uses it). No other module touched.

## Public API

```kotlin
val data = ShahData.get(context)              // process singleton; ShahData.create(context) for an independent graph

// O2 — link Chess.com (public username only, no password)
data.account.link("name")                     // LinkResult.Linked(profile, stats) | InvalidName | NotFound | Failed
data.account.observeUsername(); data.account.unlink(); data.account.setUpgradeImported(true/false)

// O3 — chesskey import (bundle v1, gz or plain JSON)
data.importer.importUri(context, uri) { p -> /* ImportProgress(done, total) */ }   // SAF ACTION_OPEN_DOCUMENT
data.importer.importFile(file); data.importer.importAsset(context, "path"); data.importer.import(stream, name)
  // → ImportReport(status OK|NOT_A_BUNDLE|UNSUPPORTED_VERSION|INCONSISTENT|ERROR, imported, updated, skipped,
  //   failed, pendingPgn, withAnalysis, rejectedAnalyses, totalInBundle, owner, issues[gameKey, kind, reason], batchId)
data.imports.observeBatches(); data.imports.issues(batchId)          // "Details ›" sheet

// My games ⟳
data.sync.sync() { p -> /* SyncProgress(monthsDone, monthsTotal, newGames) */ }
  // → SyncReport(status OK|NO_USERNAME|NOT_FOUND|RATE_LIMITED|FAILED, newGames, updatedGames, joinedImports,
  //   monthsFetched, monthsNotModified, monthsSkipped, skippedGames, failedMonths, retryAtMillis)
data.sync.refreshRatings()                    // Chess.com /stats → rating snapshots (sparkline)

// Background analysis
AnalysisScheduler.schedulePeriodic(context)   // hourly, battery-not-low
AnalysisScheduler.runSoon(context)            // after sync/import
AnalysisScheduler.analyseGameNow(context, gameKey)  // user opened an unanalysed game: no battery constraint
data.analysisPipeline().observeJob(gameKey)   // Flow<AnalysisJobEntity?>: status, positionsDone/Total, fraction
data.analysisPipeline().observeJobs(); .pending(); .runPending(maxGames, budgetMs); .analyzeGame(gameKey)

// Screens
data.games.observeGameList()                  // Flow<List<GameListItem(game, shownAnalysis, errors, job, pendingImport)>>
data.games.observeDetail(gameKey)             // Flow<GameDetail(game, analyses, movesBySource, momentsBySource, job)>; .shown
data.profile.observeSummary()                 // Flow<ProfileSummary> (Me)
data.profile.observeTodayMoments(3)           // Flow<List<MomentEntity>> (Today)
data.profile.recordMomentAttempt(gameKey, ply, found, revealed)
data.profile.observePuzzleRecommendation()    // Flow<PuzzleRecommendation(theme, pattern, targetRating, min, max, reason)>
data.profile.observeRatings("rapid"); data.profile.observeOpenings(); data.profile.observeChesskeyStatistics()

// Puzzles (T3)
data.puzzles.ensureLoaded()                   // copies the bundled CC0 subset into Room once (≈45k rows)
data.puzzles.byTheme("hangingPiece", 600, 800, limit = 10); data.puzzles.byRating(min, max)
data.puzzles.recordAttempt(puzzle, theme, solved, hintUsed, msSpent); data.puzzles.observeThemeProgress()
puzzleEntity.toLichessPuzzle()                // setupMove / solution / playerMoves / solverIsWhite
```

Pure functions (no I/O, unit-tested): `ProfileAggregates.accuracyTrend / errorsByPhase / patterns / mistakeTypes /
openings / resultsByColor / summary / selectTodayMoments / puzzleRating / recommendPuzzles / statsAnalyses`,
`OpeningNames.fromChessComUrl / family`, `ImportedAnalysisVerifier.check`, `EngineEvalMapper.toAnalysis`.

## Schema (Room v1, `core/data/schemas/io.miro.shah.core.data.db.ShahDatabase/1.json`)

| table | key | content |
|---|---|---|
| `games` | `key` = `chesscom:<uuid>` (same as the bundle) or `chesskey:<id>`; unique `chesscomUuid` | Chess.com numeric id + URL, origin, chesskey id/revision, PGN, players, ratings, my colour, time class/control, rated, result, my outcome, termination, start FEN, plies, end time, opening name/ECO, my/opponent accuracy + `accuracySource` (shah-engine > chesskey-import > chesscom), Chess.com accuracies |
| `analyses` | id; unique (gameKey, source) | one analysis per game **per source** (`chesskey-import` / `shah-engine`), status `pending-pgn`/`ready`/`rejected` + reason, level, full engine provenance (engineId, name, version, device, nodes/position, quality, depth, MultiPV), pass, classifier (`ck-class-7` / `shah-class-1`), accuracy/knowledge versions, evidenceKey, publishedAt, source kinds, accuracies, phase accuracy JSON, win graph JSON, owner findings JSON |
| `moves` | (analysisId, ply) | per-move: side, owner, uci/san, fenBefore, classification (source vocabulary, kept as-is), state, previous label, eval before/after **White POV** (cp or mate), win before/after (mover POV), loss, accuracy, best move, PV, lines JSON, played rank, depth, phase, themes, opening, clock/spent, facts JSON (`:core:analysis` `Fact` list) |
| `moments` | id | Shah key moments (kind, class, loss, explained, priority, themes, facts JSON) and chesskey review moments/exercises (kind, origin, theme, fen, solutions, line); position + answer for training |
| `moment_attempts` | id | training results per (gameKey, ply) — separate so they survive re-analysis |
| `position_evals` | (gameKey, idx) | per-position engine cache while a game is being analysed (resumability); deleted when the game is done |
| `analysis_jobs` | gameKey | queued/running/done/failed/skipped, positions done/total, attempts, error |
| `profile_snapshots` | id | Chess.com ratings per time class, chesskey statistics from the bundle (historical reference) |
| `puzzles`, `puzzle_themes`, `puzzle_attempts` | id / (theme, puzzleId) / id | Lichess CC0 subset, theme index (theme, rating), attempts (solved, hint, time, theme, puzzle rating) |
| `opening_stats` | (color, name) | cache rebuilt after each sync |
| `sync_months` | (username, year, month) | ETag / Last-Modified, fetchedAt, games, `closed` |
| `kv` | key | username, archive-list ETag + list, last sync, puzzle asset version, upgrade policy |
| `import_batches`, `import_issues` | id | every import with counts and per-game reasons |

Migrations: v1 is the first schema; `ShahMigrations.ALL` is empty and `ShahDatabase.open` has no destructive
fallback, so a version bump without a migration fails loudly instead of dropping data.

## Rules implemented

- **Provenance / no overwrite** (FORMAT §7.5–7.6): chesskey labels are stored as-is with `source = chesskey-import`;
  Shah's analysis is a second row (`shah-engine`) with its own moves and moments. A new chesskey `evidenceKey`
  replaces only the chesskey rows; Shah rows are never touched by the importer and chesskey rows never by the pipeline
  (tested). `GameDetail.shown` and the profile use Shah's analysis when READY, else chesskey's; both stay available.
- **Import** (FORMAT §7.1–7.4): format/version check, `stats.games == games.length`, one transaction (a whole-file
  problem writes nothing — tested by a count mismatch after games were already inserted). Bad entries are skipped
  and reported. Same `(key, evidenceKey)` = no-op. Analyses without PGN are `pending-pgn` and never shown; when a
  PGN arrives (import or sync) they are verified: plies exist, mover parity = owner colour, and at `full` level
  every `uci` equals the PGN move; otherwise `rejected` (game kept). The bundle is streamed game by game
  (`BundleReader`), so memory stays at one game; no staging copy is made, so there is nothing to delete.
- **Sync**: archive list and months with `If-None-Match`; a month fetched ≥ 1 day after it ended is `closed` and
  never requested again; newest months first; one transaction per month (an interruption keeps finished months);
  429 stops the sync and reports `retryAtMillis`. Variants, other players' games and unfinished/unknown results are
  skipped (never stored).
- **Analysis**: never an unfinished game (result must be 1-0/0-1/½, PGN parsed without `allowUnfinished`); terminal
  positions are not searched; every finished search is cached so a stopped worker resumes (tested: failure after 3
  searches → second run searches only the 4 missing positions; cancellation re-queues without counting an attempt).
  A game is given up after 3 failed attempts. Classification-only chesskey imports *are* analysed (evals and moments
  added beside the kept labels) because the job brief asks for it; FORMAT §7.6 asks for a user setting, so this is
  the `analysis.upgradeImported` KV switch (default **on**, `AccountRepository.setUpgradeImported(false)` turns it
  off). Imported `full` analyses (they have evals) are never re-analysed.
- **WorkManager constraint**: `setRequiresBatteryNotLow(true)` only. Android reports "battery low" only while
  unplugged, so this means "charging *or* battery not low" (WorkManager cannot OR two constraints). No network.
- **Statistics** (FORMAT §7.7): UNSETTLED excluded, FORCED counted; only READY analyses; one analysis per game.

## Tests

`./gradlew --no-daemon --offline :core:data:testDebugUnitTest` → see the report at the end of this file.

Room runs **for real on the JVM**: Robolectric is not in the offline cache, so `src/test/.../JdbcSQLiteDriver.kt`
implements Room 2.8's `SQLiteDriver` over sqlite-jdbc and `TestDb` builds an in-memory `ShahDatabase` with it
(generated DAOs, SQL, foreign keys, cascades, transactions and Flow invalidation are all exercised). Two
consequences in production code: transactions use `ShahDatabase.transaction {}` (`useWriterConnection` +
`immediateTransaction`, which works in both Room modes) instead of `withTransaction`, and DAOs use
`@Insert(REPLACE)` instead of `@Upsert` (Room's upsert parses the exception message, which the JVM's stubbed
`android.database.SQLException` drops). Both are plain Room APIs; behaviour on the device is the same.

| class | tests | what |
|---|---|---|
| `DatabaseTest` | 1 | Room on the JVM driver |
| `BundleReaderTest` | 3 | streaming: strings with braces/quotes/escapes/Arabic, keys after `games`, empty/missing `games`, truncated input |
| `BundleImporterTest` | 9 | classification games pending; provenance fields; full game verified (evals White POV, lines, themes, moments, exercises); mismatching `uci` → rejected, game kept; re-import no-op (no duplicate games/moves/moments/snapshots); new evidenceKey replaces only chesskey rows (Shah row survives); bad entries reported; wrong format / version 2 / count mismatch / garbage / broken gzip write nothing; plain JSON; progress |
| `ChessComSyncTest` | 6 | first sync + incremental (exact request list: closed month skipped, open month 304, changed month refetched); join of imported games by uuid (READY and REJECTED); variants/unfinished/other players skipped; 429 keeps fetched months and resumes; username from settings / unknown user; rating snapshots |
| `AnalysisPipelineTest` | 7 | full analysis of a game with a stand-in engine (blunder 3...Nf6?? with facts, key moment, evals White POV, accuracy source, cache cleared, job DONE); resume after engine failure; cancellation; unfinished/no-PGN never analysed; imported labels unchanged with Shah rows beside; upgrade switch; engine→analysis mapping |
| `ProfileAggregatesTest` | 7 | accuracy trend; one analysis per game; errors by phase/pattern/type incl. chesskey name mapping, UNSETTLED/FORCED rules, no double counting; openings + results; today's 3 moments (eligibility, dedupe across sources, variety, attempts); puzzle rating; puzzle theme/band recommendation |
| `PuzzleRepositoryTest` | 2 | asset loaded once; theme + rating queries; solved never served, failed after unseen; theme progress |
| `RepositoriesTest` | 1 | game list / detail / summary / today / recommendation Flows end to end |
| `RealBundleSmokeTest` | 1 (opt-in) | skipped unless `SHAH_REAL_BUNDLE=<path>`; imports a real bundle twice and prints counts only |

All fixtures are synthetic (players `fixtureowner`/`Rival`, invented uuids, Scholar's mate). The real bundle is never
in git and no test copies its content.

## Results (2026-12-06, this PC, offline)

- `./gradlew --no-daemon --offline :core:data:testDebugUnitTest --rerun-tasks` → **BUILD SUCCESSFUL, 37 tests, 0
  failures, 1 skipped** (the opt-in `RealBundleSmokeTest`). 36 tests run by default.
- `./gradlew --no-daemon --offline :app:assembleDebug` → **BUILD SUCCESSFUL** with `:core:data` (Room, WorkManager)
  in the app.
- No online Gradle run was needed.

**Real-bundle smoke test** (`SHAH_REAL_BUNDLE=C:\projects\shah\private\import\bundle-2026-12-06.json.gz`, in-memory
database, counts only): first import status OK, 299 games in the bundle → **imported 299, updated 0, skipped 0,
failed 0, issues 0**, 299 chesskey analyses all `pending-pgn` (the bundle has no PGNs), 7,461 owner moves
(86 FORCED, 0 UNSETTLED), 0 moments, ≈1.3 s on the desktop JVM. Re-import of the same file: **imported 0, updated 0,
skipped 299, failed 0**. These match the counts in `docs/import/FINDINGS.md`.

## Gaps / not done

- **The real join is untested.** The 299 imported games get PGNs only from a Chess.com sync of the owner's account.
  I did not run a live sync (it would send the owner's handle to Chess.com; not needed for this job's tests), so
  verification of the real imported labels against real PGNs has only run on synthetic data.
- **Until the join, imported labels do not count in the profile.** Pending analyses are excluded everywhere
  (FORMAT §7.3 forbids showing them; I applied the same rule to statistics). Accuracy trend works before the join
  (game-level accuracy). If Me should show chesskey class totals before the first sync, count `pending-pgn`
  classification rows in `statsAnalyses` — a one-line product decision.
- **Upgrade of imports defaults to on** (brief) while FORMAT §7.6 wants it user-enabled: the switch exists, a
  Settings row must expose it. With it on, the phone will analyse all ~299 historical games in the background.
- **No device run.** WorkManager scheduling, the real Stockfish through `EnginePositionEvaluator`, SAF `importUri`,
  `PuzzleAsset` loading into Room (≈45k rows; the speed on the phone is unmeasured) and `ShahData.get` were not run on
  a device or emulator. The pipeline was tested only with a stand-in evaluator.
- **No androidTest / migration test**: only schema v1 exists. The exported JSON is committed so `MigrationTestHelper`
  can be used with v2.
- Not implemented: Lichess sync, PGN file/paste import, rating-band classification thresholds, spaced repetition of
  failed moments/puzzles (moments are offered once; failed puzzles come back after unseen ones), "phone source" for
  O3 (only file/SAF), `bundleCreatedAt` is not stored on the batch row, the chesskey `profile.computed` block is not
  stored (only `chesskeyStatistics`).
- Opening names from Chess.com URLs lose apostrophes ("Kings Pawn Opening"); chesskey names keep them, so one
  opening can appear under two spellings in the opening table until names are normalised.
- Analysis settings (depth 16, MultiPV 3, 4 s cap per position) are a first guess and not tuned on the phone.
