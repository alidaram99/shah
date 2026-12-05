# chesskey → Shah import: findings

Investigated 2026-12-06 (local time, Baghdad) on Ali's PC. Everything was read-only: SQLite files were copied to a temp folder or opened with `mode=ro&immutable=1`, and nothing under `C:\projects\chesskey` or `%LOCALAPPDATA%\Chesskey` was modified. Not opened (by rule): `C:\projects\chesskey\private\` (including `owner-archive.sqlite3`), every other `…\private\` folder under `.closure-work`, `ChesskeySigning\`, `*.dpapi`, `Worker\worker.key`, `Worker\remote\tailscaled.state`, and key, token and `.env` files. No cloud API was called. This document contains counts and structure only, no game content.

## TL;DR

* **The analyses live on the phone.** The Samsung S25 runs the signed release app `org.chesskey.study` (private Owner channel). ARCHITECTURE.md line 122: "The phone owns the game archive, analysis leases, per-position checkpoints and publication." The PC Worker only runs Stockfish searches on positions the phone sends and keeps a small delivery cache.
* **The best PC-side source is the phone's own *audit report*:** `C:\Users\PREDATOR\Downloads\Mobile Devices\chesskey-archive-audit-40.json`, shared from the phone on 2026-12-03. It covers **299 analysed Chess.com games** (2023-07-17 → 2026-12-03) with Chess.com game uuid, owner colour, end time, game accuracy, **every owner move's classification** (7,461 moves), engine identity, pass and classifier versions, and chesskey's lifetime/30/90/365-day statistics. **It has no evals, no best moves, no lines, no opponent moves, no PGN and no moments.**
* **Full per-move data** (evals, best lines, win %, themes, moments, exercises) exists only in the phone's Room database `databases/chesskey.db`. The release build is not debuggable, and `allowBackup="false"` excludes all data from backup. With no export feature, there is currently **no non-destructive way to copy it to the PC**. See "What cannot be imported".
* **Generated bundle:** `C:\projects\shah\private\import\bundle-2026-12-06.json.gz` (gitignored). It contains 299 games, 299 analysed at `classifications` level, 7,461 classified owner moves, 0 moves with evals and 0 moments, with engine provenance. Its class totals and mean accuracy equal chesskey's own lifetime statistics exactly.

## 1. Data locations

### 1.1 Phone — the system of record (not reachable from the PC today)

| Item | Value |
|---|---|
| Device | Samsung Galaxy S25 (named in chesskey release records). `adb devices` returned **no device** (2026-12-06 ~01:40, adb from `%LOCALAPPDATA%\Chesskey\toolchain\android-sdk\platform-tools`). |
| App | `org.chesskey.study`, release build, signed outside Gradle. Build 58 `0.21.0-academy` was published to the private channel. chesskey's own BUILD58 record says physical installation on the S25 is *pending*, so the installed build is 40–58. Debug variant `org.chesskey.study.debug` is used only on emulators and test devices. |
| Database | `databases/chesskey.db` (`Database.kt`, `NAME = "chesskey.db"`). Room schema 15 in build 58, 13 at builds 34–40. Schemas: `.closure-work/educational-recovery/app/schemas/org.chesskey.study.data.ChesskeyDatabase/<n>.json`. |
| Row counts on the phone, 2026-12-03 15:37 Baghdad (from `tablesAfter` in audit-40) | `game` 309 · `source_game` 301 · `source_revision` 306 · `original_file` 304 · `node` 15,554 · `note` 14,964 · `analysis_job` 1,738 · **`position_eval` 30,464** · **`review_root` 27,854** · `review_run` 1,782 · `review_edition` 1,698 · `review_page` 85,198 · **`game_review` 301** · `move_explanation` 5 · `game_summary` 4 · `game_report_request` 3 · `coach_thread` 11 · `coach_turn` 19 · `coach_message` 49 · `rating_snapshot` 8 · `repertoire_line` 0 |
| Backup / extraction | Manifest: `android:allowBackup="false"`, `fullBackupContent="false"`. `data_extraction_rules.xml` excludes everything from cloud backup and allows only phone-to-phone device transfer. Release is not debuggable, so `run-as` is refused. The only user exports are a **single-game PGN** (Board → export), which has no evals, and the **audit report** JSON (Archive → *Check and restore* → *Save audit report* / «فحص المراجعات واستعادتها» → «حفظ تقرير الفحص»). chesskey's CIE13 record says: "Chesskey offers no saved-review or analysis export." |

What each Room table holds (verified on fixture copies, §1.4):

| Table | Grain | Content used by the exporter |
|---|---|---|
| `game` | game revision | PGN (`rawRecord`), players, Elo, result, start FEN, plies, `origin` (CHESSCOM/LICHESS/IMPORT, or AUTHORED/STUDY seed content), `fingerprint` (= revision). |
| `source_account`, `source_game` | Chess.com account / game | Owner handle and role. Chess.com `providerGameId` (= archive `uuid`), `url`, `endTime`, time class and control, rated, `ownerColor`, ratings, link to `game.id`. |
| `game_review` | **active review per game revision** | `jobKey` (derived run id), `pass`, `criteriaVersion` (ck-class-N), `engineId`, white/black accuracy, `reportJson` (accuracy, phaseAccuracy, totals, winGraph, **critical / turning / missed / strong / defence / conversions** ply lists). |
| `move_review` | **per ply, active** | uci/san, side, ownerMove, **classification**, state (VERIFIED/FORCED/UNSETTLED), winBefore/winAfter (mover %), loss, accuracy, **bestUci**, **themes**, phase, previousClassification. |
| `review_root` | per ply per run | Same-parent MultiPV comparison of the position before the ply: ranked lines `{r,d,k,s,b,pv,wdl}` with scores from White's point of view. Run `<evidence>/desktop-adaptive-1` is the deeper verification. |
| `position_eval` | per position per job | Plain search of each position: FEN, lines, depth, nodes. |
| `review_decision` | per ply | Opening name, clock spent/remaining, clock reliability. |
| `personal_exercise` | per mistake | Puzzle FEN, solutions, line, theme (MISSED_MATE, ALLOWED_MATE, MISSED_MATERIAL …), classification. |
| `player_metric` | per job / version / side | Aggregates by `kind` = `class` / `theme` / `finding` (e.g. fork, pin, leaves_undefended). |
| `analysis_job`, `review_run` | job / run | Engine configuration key and evidence key (provenance). |
| `review_page`, `review_edition` | per ply / edition | Bilingual teaching prose and annotations. Not exported: Shah generates its own teaching, and the numbers are already in the tables above. |
| `coach_*`, `note`, `move_explanation`, `game_summary` | | Coach chats, notes and AI texts. Not exported (out of scope). |

### 1.2 PC — `%LOCALAPPDATA%\Chesskey` (Windows Worker)

| Path | Size | Tables / rows | Content | Importable? |
|---|---|---|---|---|
| `Worker\results.db` | 1.5 MB | `answer` **128** | Delivery cache of recent searches: `{best, elapsed, info:[raw UCI "info depth … multipv … pv …" lines]}`. Key = SHA-256 of the search request (`worker.py`). Max reported depth 245. | **No.** Keys cannot be reversed, and rows hold no FEN, game id or ply. |
| `Worker\archive.db` | 1.5 MB | `task` 0 · `checkpoint` 0 · `position_receipt` 0 · `delivered` **6** · `foreground_focus` 0 | Transient job queue. `delivered` = 6 job receipts (key hash, positions 19–55, node budget 1,000,000), no results. | No (queue is empty). |
| `Worker\knowledge\club.sqlite` | 61 MB | `game` 12,517 · `edge` 781,215 · `source` 1 | Public reference sample (`club-rapid-v1`) for chesskey's opening and competitive features. | Not personal: 0 games by Ali's handle. |
| `Worker\knowledge\recent.sqlite` (+ `.bak`) | 174 MB | `game` 33,950 · `edge` 2,252,991 · `source` 533 | Public sample (`increment-followup-2025-26-v1`). | Not personal: 0 games by Ali. |
| `Worker\knowledge\pc.sqlite` | 1.4 GB | `game` 322,385 (`live-2021-v1-rapid`) | Public sample. | Not personal: 0 games by Ali. |
| `Worker\knowledge\rapid.json`, `*.ckpack` | | | Knowledge-pack manifest and chunks. | No. |
| `Worker\worker.json` | 331 B | | Worker settings (keys `id, limits, phone, phoneArchivePaused, remote, scheduler`). Values not read. | No. |
| `Worker\worker.crt`, `worker.key`, `remote\*` | | | TLS pairing and Tailscale state. **Not opened (secrets).** | No. |
| `WorkerApp*\`, `toolchain\` | | | Binaries, sources and SDK. | No. |

Worker processes `ChesskeyWorker.exe` and `ChesskeyRemote.exe` were running. The exporter copies the DBs before opening them, so the live worker is never touched.

### 1.3 PC — files shared from the phone

`C:\Users\PREDATOR\Downloads\Mobile Devices\` is the phone-to-PC share folder.

| File | Size | Content |
|---|---|---|
| `chesskey-archive-audit-40.json` | 5.5 MB | **Primary source used.** Build 40, captured 2026-12-03 12:37:55Z (snapshot 11:54:27Z). `synced` 301, `replayable`/eligible 299, `route` PC, `planQuality` STANDARD. `games[299]`: `game` (chesskey id), `sourceId` (Chess.com uuid), `platform`, `revision`, `side`, `rated`, `endTimeMs`, `accuracy`, `ownerMoves` [[ply, state, class]…], and `before`/`after` blocks {active job, classifier ck-class-7, accuracy ck-acc-4, engine, pass, published, evidence key, runs[], jobs[] with configuration, nodes, positions}. `statistics.windows` {lifetime, 30, 90, 365}. `tablesBefore`/`tablesAfter`. |
| `chesskey-archive-audit-39.json` | 5.3 MB | Same snapshot from build 39, without `statistics` or per-game `ownerMoves`. Superseded by 40. |
| `Screenshot_*_Chesskey.jpg` (5) | | UI screenshots. Not used. |

Content of audit-40 as exported (all 299 games are `outcome: current`, `covered`, `currentKnowledge`):

| Measure | Value |
|---|---|
| Games | 299 rated Chess.com games: White 150, Black 149. Date range 2023-07-17 19:28Z → 2026-12-03 11:38Z. |
| Engines / passes | **E1** PC Stockfish 19 (NNUE nn-1a298aa575a0, 4 threads, 256 MB, MultiPV 1, **1,000,000 nodes/position**, Standard): 243 games. **E3** PC Stockfish 19, MultiPV 3, **32,000,000 nodes/position** (Deep): 35 games. **E4** PC Stockfish 19, **64,000,000 nodes/position** (Maximum): 1 game. **E2** phone Stockfish 15.1 (1 thread, 32 MB, MultiPV 3, 1,000,000 nodes, Deep): 20 games. Total: 279 PC, 20 phone. |
| Classifier | ck-class-7 / ck-acc-4 / review-7 cie-1.3 for all 299 games. |
| Owner moves | 7,461 classified (7,375 VERIFIED + 86 FORCED) across the ten chesskey classes. The per-class split is in the local bundle summary, not in git. |
| Depth | Not in the audit. chesskey searches by node budget; see the engines above. |

### 1.4 PC — `C:\projects\chesskey` (code, docs, test copies)

* **Room DB copies under `.closure-work\cie11\` and `cie12\`** (`archive36.db` 94 MB, `emulator.db` 38 MB, `field-debug.db` 4 MB, `retention37.db` 132 MB; schema 13). **These are emulator and fixture databases**: owner accounts `desktopstudyfixture` / `ratingfixture`, 7–55 games. They are **not Ali's**, and the exporter was validated on them (§4). `cie13\teaching-audit\*\anonymous-copy.db` was not opened.
* `private\owner-archive.sqlite3`: per `sources/README.md` and `sources/chesscom.py`, this is the PC-side Chess.com sync DB (`revisions.data` = raw Chess.com game JSON incl. PGN). It has no engine analysis and was last written 2026-11-28 (P1 report). **Not opened (rule).** Ali may pass it himself to the exporter's `--games` to attach PGNs (§3).
* `.closure-work\archive-integrity\private\…` (worker backups, receipts): not opened (private).

### 1.5 Cloud

* **Cloudflare Worker + D1 `chesskey-gateway-state`** (`cloud/cloudflare/migrations/0001–0004`): `owner_invite`, `owner_session`, `provider_key`, `grant_scope`, `route_usage`, `session_usage`, `turn_state`, `charge`, `history_consent`, `owner_device`, `release_manifest`, `release_chunk`, `release_upload`, `release_blob`. **No games, analyses or archive.** No R2 binding in `wrangler.jsonc`. README: "The Owner's game archive and educational memory stay on Android."
* `cloud/001_chesskey.sql` is a **Supabase preparation schema** (`game_revision`, `analysis_run`, `analysis_job`, `sync_event`, …) marked "apply to a local or explicitly authorized project". Code shows no sync client using it, and nothing indicates it holds data. Not verified against any live service (no API calls by rule).
* `coach_gateway/`: model-provider routing for the AI coach. Stores no archive.

## 2. What is phone-only

Everything below exists only in the S25's `chesskey.db`:

* PGNs as stored by chesskey (also re-obtainable from Chess.com by uuid)
* Per-move **evals**, **best move**, MultiPV **lines** (30,464 position searches + 27,854 comparison roots)
* Win % / loss / accuracy per move, **opponent** moves' classifications
* **Moments** (critical / turning / missed / strong / defence / conversion), **personal exercises**, themes and understanding findings
* Opening names per decision, clock data
* Coach threads, notes and AI explanations (out of scope)
* The 2 reviewed games not counted as eligible, and any games or analyses added after 2026-12-03 15:37 (Baghdad)

## 3. What cannot be imported now, and why

| Data | Why | Path to get it |
|---|---|---|
| Evals, best moves, lines, win %, opponent-move classifications, themes, moments, exercises for the 299 games | Only in the phone's Room DB. The release app is non-debuggable with backup disabled and has no DB export, so ADB `run-as`/`backup`, Smart Switch and cloud backup cannot reach it without rooting or changing the app. | A **chesskey change** (an "export archive database" action that writes a `VACUUM INTO` copy through the Android file picker, shipped as a signed Owner update). This needs work in the chesskey repo and Ali's release signing key, so it was **not done here** (out of scope and forbidden by this job's rules). Once a `chesskey.db` copy is on the PC: `python tools\chesskey-import\chesskey_export.py --room <copy>`. The adapter is built and tested on schema-13 and schema-15-shaped databases. |
| PGNs for the 299 games in this bundle | The audit has only uuids. `owner-archive.sqlite3` was off-limits, and fetching Chess.com would send Ali's handle to an outside service, which needs his approval. | Shah's own Chess.com sync joins by `uuid` (FORMAT §7.3). Alternatively, Ali runs the exporter with `--games C:\projects\chesskey\private\owner-archive.sqlite3`, which covers games up to 2026-11-28 only, or with a folder of Chess.com monthly-archive JSON. |
| Worker `results.db` (128 searches) | Keys are request hashes. Rows have no FEN, game or ply. | None needed: these are transient copies of searches already saved on the phone. |
| Games analysed after 2026-12-03 | The newest PC-side snapshot is audit-40. | Ali saves a new audit report (the step below), then re-run the exporter. |

## 4. Verification performed

* **Real bundle** (`bundle-2026-12-06.json.gz`): 299 games and 7,461 owner classifications. `profile.computed.classes` **equals** audit `statistics.windows.lifetime.classes` key-for-key. Owner states 7,375 VERIFIED + 86 FORCED, matching lifetime `assessed`/`forced`. Mean owner accuracy equals chesskey's lifetime `meanGameAccuracy` to 4 decimals. Engine split 279 PC / 20 phone and 243 Standard / 55 Deep / 1 Maximum match chesskey's ARCHIVE_ACCEPTANCE_40 record.
* **Room adapter on the 4 fixture DB copies** (schema 13): exported 5–49 games each without error. On `retention37`, across 3,589 moves, exported **classification and played-rank agree 100 %** with chesskey's own published review pages (`review_page.assessment`). evalBefore/evalAfter agree on 3,537/3,589. The 52 others are plies where the page shows no eval and the exporter adds the plain position search (`evalSource: "position"`), mostly forced mate finishes. Scores are confirmed White-POV for both sides to move.
* **Unit tests** `tools/chesskey-import/test_chesskey_export.py` (synthetic data): 5/5 pass. They cover adaptive-root precedence, White-POV mate scores, played rank, moments/exercises, owner findings, audit merge and cross-check, PGN attach, untouched inputs (hash and mtime) and refusal to write into a non-ignored git path.

## 5. The one step Ali must do

**For the import that exists today, nothing.** The bundle with all 299 analysed games (classifications, accuracy, engine provenance, statistics) is already on the PC.

**To also include games played since 3 December:** on the phone, open chesskey → **Archive** → **Check and restore** («فحص المراجعات واستعادتها»). Wait for it to finish, tap **Save audit report** («حفظ تقرير الفحص»), and share the file to the PC so it lands in `Downloads\Mobile Devices\`. Then re-run `python tools\chesskey-import\chesskey_export.py --owner <Chess.com handle>`, which picks the newest audit automatically. Note: *Check and restore* can repair review pointers inside chesskey's own database. This is chesskey's intended maintenance action, but it is a write on the phone.

**For full per-move evals and moments** (optional, a decision for Ali): approve a one-off chesskey update that adds a database export. That is chesskey development plus a signed release, outside this job. Without it, Shah imports classifications now and can add evals later only by its own analysis, which the "never re-analyse history" goal excludes unless Ali chooses it.
