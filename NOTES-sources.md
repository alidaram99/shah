# NOTES — `:core:sources` (wave 1, branch `wave1/sources`)

Data-source clients for Shah: Chess.com published data, Lichess opening explorer, Lichess tablebase, and the
bundled Lichess puzzle subset. Package `io.miro.shah.core.sources`. No dependency on `:core:chess` APIs yet
(FENs and UCI moves are plain strings; PGN is passed through untouched for `:core:chess` to parse).

## API surface

| File | What |
|---|---|
| `http/SourceHttpClient.kt` | Shared OkHttp layer. `User-Agent: Shah/0.1 (io.miro.shah)` (no personal info). Per-host **serialized** requests + minimum spacing (`HostPolicy`: Chess.com 300 ms, Lichess explorer 1 s, tablebase 250 ms). Retries network errors and 5xx with exponential backoff (1 s, 2 s; honours `Retry-After`). `429` → `RateLimited(retryAt)` and a remembered per-host cooldown (`Retry-After` or 60 s) during which calls fail fast without touching the network. `cooldownUntil(host)` for schedulers. Share **one instance** app-wide. |
| `http/SourceResult.kt` | `SourceResult<T>` = `Success(value, validators)` / `NotModified` / `NotFound` / `Unauthorized(status)` / `RateLimited(retryAtMillis)` / `Failure(message, status, cause)`. Nothing throws for network/HTTP/parse problems. `Validators(etag, lastModified)` = ETag / If-Modified-Since hook: persist them with the data, pass them back, get `NotModified`. |
| `chesscom/ChessComClient.kt` | `profile(user)`, `stats(user)` (→ `ChessComStats.ratings[TimeClass]` with last/best/record, plus tactics, fide), `archives(user)` (→ sorted `ArchiveMonth`), `monthGames(user, y, m)` (→ `ChessComGame`: pgn, url, uuid, end_time, time_class, time_control, rated, rules, accuracies?, eco url, white/black side with rating+result). `ChessComGame.forPlayer(user)` → `PlayerGame` (colour, opponent, opponent rating, WIN/LOSS/DRAW, reason code, my/opponent accuracy). |
| `lichess/OpeningExplorerClient.kt` | `masters(position, MastersFilter)`, `lichess(position, LichessDbFilter(speeds, ratings, since, until, moves, topGames, recentGames, history))`. `ExplorerPosition(fen?, playUci)`. `ExplorerResult.moveStats()` → per move: games, **% played**, white/draw/black %, average rating, opening. `LichessRatingBand.containing/around(rating)` for "players at your level". Optional `tokenProvider` (see Auth). |
| `lichess/TablebaseClient.kt` | `standard(fen)` → `TablebaseResult(category, dtz, precise_dtz, dtm, dtc, moves[])`; per move `category` (opponent's view, as the API sends it) and `moverCategory` (mover's view), `dtz/dtm/zeroing/conversion…`; `bestMoves`. `TablebaseCategory` covers all 10 API values (unknown strings → `UNKNOWN`), `isExact`, `practical` (50-move-aware), `flipped()`. `isEligible(fen)` pre-check (≤7 pieces, no castling) avoids useless requests. |
| `puzzles/PuzzleCsvParser.kt`, `LichessPuzzle.kt`, `PuzzleAsset.kt` | Header-driven CSV parser for the dump **and** the gzip subset (extra columns like the new `DailyDate` are ignored, missing trailing `OpeningTags` OK, RFC-4180 quotes handled, bad rows skipped + reported). `LichessPuzzle.setupMove / solution / playerMoves / solverIsWhite`. `PuzzleAsset.read(context) { seq -> }` reads the bundled asset (returns false if absent). |

Callers (`:core:data`) own persistence: store `Validators` per URL/month, cache tablebase results forever,
call from a background dispatcher (calls are `suspend` and non-blocking; OkHttp async).

## Endpoints verified live (2026-12-06, from this PC, with `curl` and with the Kotlin clients)

How: `curl -A "Shah/0.1 (io.miro.shah)"` for headers/shape, then the opt-in `LiveSmokeTest`
(`SHAH_LIVE_TESTS=1 ./gradlew :core:sources:testDebugUnitTest --tests '*LiveSmokeTest*'`, 2/2 passed) which
runs the real clients. Public account `hikaru` used as the probe (no personal account touched).

| Endpoint | Result |
|---|---|
| `GET api.chess.com/pub/player/{u}` | 200, JSON as modelled; weak `ETag`; `Last-Modified` in a non-RFC format ("Saturday, 05-Dec-2026 22:37:41 GMT+0000"). |
| `…/{u}/stats` | 200; keys `chess_daily, chess960_daily, chess_rapid, chess_bullet, chess_blitz, fide, tactics, puzzle_rush`. |
| `…/{u}/games/archives` | 200; list of month URLs (may use different case than requested). |
| `…/{u}/games/2026/11` | 200, 587 games / 2.5 MB; every row has url, pgn, time_control, end_time, rated, tcn, uuid, initial_setup, fen, time_class, rules, white, black; `accuracies` on 586/587, `eco` 576/587, `tournament` 349/587. |
| Conditional: `If-None-Match: <etag>` | **304** (curl and Kotlin client → `NotModified`). |
| Conditional: `If-Modified-Since: <their Last-Modified>` | 200 (not honoured) — use the ETag. |
| unknown user | 404 → `NotFound`. |
| `GET explorer.lichess.org/masters?play=e2e4` (also `.ovh`) | **200 without auth**; shape as modelled (1.e4: c5 45.9 %, e5 24.3 %, e6 11.6 %). |
| `GET explorer.lichess.org/lichess?…` (also `.ovh`) | **401 Authorization Required without a token** (nginx HTML body) → `Unauthorized(401)`. |
| `GET explorer.lichess.org/player?…` | 401 without token (not implemented — not needed yet). |
| `GET tablebase.lichess.org/standard?fen=…` (also `.ovh`) | 200 without auth; `category, dtz, precise_dtz, dtm, dtw, dtc, checkmate, stalemate, …, moves[]`; `Cache-Control: max-age=1209600`. |
| `HEAD database.lichess.org/lichess_db_puzzle.csv.zst` | 311,006,374 bytes, Last-Modified Tue 01 Dec 2026 20:55:29 GMT. Downloaded in full. |

## Auth requirements / gaps

- **Lichess `/lichess` explorer DB needs a token** (live 401; the OpenAPI spec marks `/masters`, `/lichess`,
  `/player` as `OAuth2` with no scope; no change date is published). `OpeningExplorerClient(tokenProvider = …)`
  sends `Authorization: Bearer <token>` when the provider returns one. Plan: user creates a Lichess personal
  access token (no scopes) at https://lichess.org/account/oauth/token and pastes it in Settings; store it in
  encrypted prefs (never git). Without it the "how players at your level respond %" panel must fall back to
  `/masters` (works anonymously today) or hide. **Not verified with a real token** — I had none and did not
  create one; the `/lichess` response model is built from the OpenAPI spec (fixture
  `lichess_e4_1000_blitz.json` is spec-shaped, not captured).
- `/masters` works anonymously *today* but is also `OAuth2` in the spec; the same token path covers it if that
  changes.
- Ali's Chess.com rating (600–700) ≠ Lichess rating; mapping to `LichessRatingBand` is left to the coach
  (`LichessRatingBand.around(lichessRating)` just picks the bands). The lowest Lichess band is 0–999.
- Not implemented: Lichess `/player` explorer (NDJSON stream), Chess.com clubs/tournaments, PGN download
  endpoint `…/games/{YYYY}/{MM}/pgn` (JSON already carries the PGN).
- Chess.com sends `Cache-Control: max-age=5..60` + ETag; the client does not cache bodies itself.

## Puzzle subset

- Script: `tools/puzzles/build_puzzle_subset.py` (+ `requirements.txt`, `README.md`). Two streaming passes over
  the `.zst`, bounded memory, deterministic (re-run produced the identical SHA-256).
- Filters: rating 400–1600, RD ≤ 90, popularity ≥ 80, plays ≥ 200 → 2,004,526 eligible of 6,217,718.
  (Stricter RD ≤ 80/pop ≥ 90/plays ≥ 500 left only 1 puzzle at 400–499 and 229 at 500–599 — too few for a
  600–700 player — so the defaults were relaxed; ranking inside each bucket still prefers popular, much-played
  puzzles.)
- Balancing: bucket = (rarest motif of the puzzle among 34 motifs, 100-pt rating bin), equal quotas,
  water-filled. Result **45,000 puzzles**: per bin 400:1120, 500:2245, 600:3109, 700:3798, 800:4227,
  900–1500: ~4,357 each; per primary motif 971 (trappedPiece) … 1,548 (hangingPiece). Full stats:
  `third_party/lichess-puzzles/subset-stats.json`.
- Asset: `core/sources/src/main/assets/puzzles/lichess_puzzles_subset.csv.gz`, **2.91 MB** (8.8 MB raw),
  SHA-256 `c2ce10ef640680b04958bb8cd81196f3037f423d64ad54095a8265c91a759e78`. < 5 MB → **committed**; AGP merges
  library assets into the APK automatically (adds ≈2.9 MB). Read with `PuzzleAsset.read(context)`.
- License: CC0 — `third_party/lichess-puzzles/README.md` + `LICENSE.md`; credit string `PuzzleAsset.ATTRIBUTION`.

## Tests

`./gradlew --no-daemon :core:sources:testDebugUnitTest` → **BUILD SUCCESSFUL, 25 tests, 0 failures, 0 skipped**
(+2 `LiveSmokeTest` tests skipped via `Assume` unless `SHAH_LIVE_TESTS=1`).

- `ChessComClientTest` (12, MockWebServer): profile/UA header/no auth header, stats per time class, archives
  sorting + case, month games metadata + perspective (win/loss/draw/no-accuracies), conditional 304, 404,
  invalid input without request, 429 cooldown (no network during cooldown, resumes after), 5xx retry with
  1 s/2 s backoff, give-up after retries, malformed JSON → `Failure`, request spacing.
- `LichessClientsTest` (8): masters parse + % maths, `/lichess` filters + Bearer token, 401 without token
  (not retried), 429 → 60 s cooldown, rating bands, tablebase categories/dtz/dtm/mover view/best moves,
  eligibility + unknown category, category helpers.
- `PuzzleCsvParserTest` (5): real dump rows (incl. new `DailyDate` column) + 3 malformed rows skipped, gzip
  subset, quoted CSV + missing trailing column, wrong header rejected, and full validation of the bundled
  asset (45k, unique ids, ratings in range, key themes present, >5k below 800).

Fixtures (`core/sources/src/test/resources/fixtures/`) are trimmed copies of live responses with usernames
replaced (`ShahTester`, `opponent_N`), except `lichess_e4_1000_blitz.json` (spec-shaped, see above).
