# NOTES — `:core:engine` (wave 1, branch `wave1/engine`)

Stockfish 15.1 on the phone (NDK/CMake + JNI, same approach as chesskey Build 58), a serialised UCI session
behind an interface, and a small coroutine API. Package `io.miro.shah.core.engine`.

## API

```kotlin
val engine: Engine = Stockfish.engine(context)          // app-wide singleton (one :stockfish process)

val eval: EngineEval = engine.analyse(fen, SearchLimit.Depth(18, maxTimeMs = 5_000), multiPv = 3)
eval.lines            // List<PvLine>, rank 1..n: score, bound, depth, selDepth, nodes, timeMs, moves (UCI), wdl
eval.score            // Score.Cp(value) | Score.Mate(moves, winner) — ALWAYS from White's point of view
eval.bestMove / ponder // UCI; bestMove == null (noLegalMoves) for checkmate/stalemate (score Mate(0, …) / Cp(0))

engine.analysis(fen, SearchLimit.MoveTime(2_000), multiPv = 2)   // Flow<EngineEval>: snapshots, last one complete
engine.bestMove(fen, SearchLimit.MoveTime(500), Strength.Elo(1500))  // sparring; also Strength.Skill(0..20), Full
engine.threat(fen, SearchLimit.Depth(12))   // null-move pass: EngineEval of the position with the side flipped
                                            // (e.p. cleared); best line = the opponent's threat. null if in check.
engine.start(); engine.stop(); engine.identity   // EngineIdentity(name, evaluation, threads, hashMb).key for caches
```

- **Types** (`Model.kt`) are plain Kotlin, no dependency on `:core:chess` or `:core:analysis`: `Side`, `Score`
  (`Cp`, `Mate(moves ≥ 0, winner)`, `signedMoves`, `ordinal` for sorting/win% curves), `Bound`, `Wdl` (permille,
  White's view), `PvLine`, `EngineEval`, `SearchLimit` (`Depth(d, maxTimeMs?)`, `MoveTime`, `Nodes`), `Strength`,
  `BestMove`, `EngineIdentity`, `EngineException`, `InvalidPositionException`.
- **Optional `moves`** (UCI list after the FEN) on `analyse`/`analysis`/`bestMove`; the searched side follows them.
- **Cancellation**: cancel the calling coroutine (or stop collecting the flow) → `stop` is sent and the engine is
  drained to `bestmove` before the next request runs. A stale `bestmove` can never leak into the next search.
- **Serialisation**: one `Mutex` (fair, FIFO) around every operation in `UciSession`; each search is
  `isready`/`readyok` barrier → option diff (`MultiPV`, `Skill Level`, `UCI_LimitStrength`, `UCI_Elo`, only sent when
  changed) → `position` → `go` → read to `bestmove`. Analysis always resets strength to full.
- **Deadlines**: `Depth`/`Nodes` searches without their own time cap are stopped by the session after
  `EngineConfig.maxSearchMs` (120 s); `MoveTime` gets `deadlineGraceMs` (3 s) grace. If the engine does not answer
  `stop` within `drainTimeoutMs` (5 s) it is killed and restarted on the next call. Result has `stopped = true`.
- **FEN guard** (`Fen.kt`, self-contained): Stockfish does not validate input and can read out of bounds on bad
  FENs (e.g. a castling right without its rook). Every FEN is parsed and normalised before it is sent: 8×8 board,
  one king each, ≤16 pieces/≤8 pawns, no pawns on ranks 1/8, side not to move not in check; impossible castling
  rights and e.p. squares are dropped; moves must match `[a-h][1-8][a-h][1-8][qrbn]?`. Otherwise
  `InvalidPositionException` and nothing reaches the engine. `Fen.nullMove()` builds the threat position.
- **Config**: `Stockfish.DEFAULT_CONFIG = EngineConfig(threads = 2, hashMb = 64)`, UCI_ShowWDL on. For reproducible
  node-limited analysis (cache keys), pass `EngineConfig(threads = 1)` on the first `Stockfish.engine(...)` call.

### Layers

| layer | file | testable on JVM |
|---|---|---|
| `Engine` interface + `UciEngine` (FEN validation, threat, flow) | `Engine.kt`, `UciEngine.kt` | yes |
| `UciSession` (mutex, handshake, search, cancel/drain, deadline, restart, NNUE fallback) | `uci/UciSession.kt` | yes |
| `UciParser` (info / bestmove / id) | `uci/UciParser.kt` | yes |
| `UciConnection` / `UciConnector` / `EvalSetupProvider` — the process boundary | `uci/UciConnection.kt` | fake: `FakeUciEngine` |
| Android: `Stockfish` factory, `RemoteUciConnector` (Messenger), `StockfishHostService` (`:stockfish` process), `NativeStockfish` (JNI), `NnueNetwork` (asset install + SHA-256) | `android/` | device test |
| Native: vendored Stockfish + `shah_stockfish_jni.cpp` (stdin/stdout → pipes, UCI loop on a thread) | `src/main/cpp/` | — |

**Process isolation.** Stockfish runs in a private, non-exported service process `:stockfish` (declared in this
module's manifest, merged into the app). It is a dumb line relay; all protocol logic stays in the app process.
Reason: Stockfish calls `exit()` on some errors (e.g. NNUE on but no network) and native crashes are possible;
either ends only `:stockfish`. The session sees end-of-output, fails the current call with `EngineException`, and
the next call starts a fresh engine. When the client unbinds (`engine.stop()` or app death) the `:stockfish`
process kills itself, so every connection gets a fresh engine and its memory (hash + 47 MB network) is returned.
Restart cost measured on the emulator: ~1.2 s.

## Native build

- `core/engine/src/main/cpp/CMakeLists.txt`: Stockfish sf_15.1 (commit `758f9c9350abee36a5865ec701560db8ea62004d`,
  byte-identical copy of `%LOCALAPPDATA%\Chesskey\toolchain\stockfish\Stockfish-758f9c93…\src`) + JNI adapter →
  `libshah_stockfish.so`. NDK 28.2.13676358, CMake 3.22.1, `-DANDROID_STL=c++_static`,
  `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`, `-Wl,-z,max-page-size=16384` (16 KB pages), `-O2`, NEON on arm64,
  `-Wl,--strip-debug`, pinned `__DATE__`.
- Same build-time patch as chesskey: `Use NNUE` defaults to **false** in a copied `ucioption.cpp`, so the engine can
  never `exit()` because of a missing network; NNUE is switched on by the session only after the network is
  installed (`setoption name EvalFile value <abs path>` then `Use NNUE value true`). If an engine dies twice
  while NNUE is on, later engines fall back to classical evaluation (`identity.evaluation == "classical"`).
- ABIs: `arm64-v8a` only. `-Pshah.engine.emulator=true` adds `x86_64` (SSE4.1/POPCNT) for emulator runs.
- License/provenance: `third_party/stockfish/` (GPLv3 `Copying.txt`, `AUTHORS`, upstream README, our README with
  revision, build-time adjustments and the network's digest).

## How the NNUE network is provided

- Pinned like chesskey's `PrepareNetworkAsset`: task `:core:engine:prepareNnueAsset` reads
  `nn-ad9b42354671.nnue` from `-Pshah.nnue=<path>`, else `%SHAH_NNUE%`, else
  `%LOCALAPPDATA%\Chesskey\toolchain\nnue\`, checks size 47,001,499 and SHA-256
  `ad9b4235…6cb786`, and adds it as generated asset `nnue/nn-ad9b42354671.nnue` of every variant. The build
  **fails** if the file is missing or different. Never in Git (`core/engine/.gitignore`: `*.nnue`).
- At runtime (first engine start, on `Dispatchers.IO`) `NnueNetwork.install()` copies the asset to
  `filesDir/nnue/`, verifies SHA-256 again and writes a marker; later starts skip the copy. If the APK has no asset,
  the engine runs classical and says so in `identity`.

## APK size impact (arm64-v8a, `:app:assembleRelease`, unsigned, minify off)

| entry | uncompressed | in APK (deflate) |
|---|---|---|
| `lib/arm64-v8a/libshah_stockfish.so` | 1,744,104 B | 527,398 B |
| `assets/nnue/nn-ad9b42354671.nnue` | 47,001,499 B | 26,758,473 B |
| whole APK (skeleton app + all modules) | — | 36,086,966 B (34.4 MiB) |

- **The network alone (25.5 MiB compressed) breaks the "< 25 MiB APK" target in ARCHITECTURE.md.** Engine code is
  only ~0.5 MB. Measured alternatives: `xz -9e` packs the net to 21,722,056 B (would need an xz decoder dependency
  and still leaves little room); gzip -9 26,708,328 B (no gain). Options for the CTO: accept a ~35 MB APK; ship
  classical-only in v0.1 (Stockfish 15.1 classical is still far stronger than needed for 600–900 players, but
  weaker analysis); download the pinned network on first run (SHA-checked; breaks "works offline from install");
  or move to a newer Stockfish with a small network (new vendoring + license work). Not decided here.
- Installed footprint: + 47 MB in `filesDir/nnue` after first start (the asset copy).
- Before the `--strip-debug` link flag the release APK carried an 11.8 MB unstripped `.so`: `:app` sets no
  `ndkVersion`, so AGP looks for its default NDK, which the toolchain does not have, and skips stripping
  ("Unable to strip … libshah_stockfish.so"). Now harmless; setting `ndkVersion = "28.2.13676358"` in `:app` would
  let AGP strip fully (1.2 MB `.so`).

## Tests and results

- `./gradlew :core:engine:assembleDebug :core:engine:testDebugUnitTest` — **BUILD SUCCESSFUL**, 41 JVM tests, 0
  failures (`FenTest` 10, `UciParserTest` 12, `UciSessionTest` 19). Covered: info parsing (cp/mate/±/mate 0,
  multipv, bounds flipped for Black, WDL flip, seldepth/nodes/time, currmove/info string ignored, promotions),
  bestmove/ponder/(none), score ordering; session handshake command order, MultiPV ranking, progress snapshots,
  flow, Black-to-move normalisation, checkmated position, option diffing and strength reset, moves after FEN,
  invalid FEN never sent, threat pass (and none in check), cancellation → stop + drain with no stale bestmove,
  6 concurrent callers serialised (no overlapping `go`), deadline → stop, hung engine → restart, crash → restart,
  NNUE fallback after two crashes, start retry, stop → restart. A mutation check (removing the stop/drain on
  cancellation) makes the cancellation test fail.
- **Device smoke test** (`src/androidTest/.../StockfishDeviceTest.kt`), real Stockfish on the toolchain emulator
  (`chesskey16k`, Android 36, x86_64, 16 KB pages, started `-read-only` on port 5600):
  `./gradlew -Pshah.engine.emulator=true :core:engine:assembleDebugAndroidTest`, then
  `adb install -t …engine-debug-androidTest.apk` and
  `adb shell am instrument -w io.miro.shah.core.engine.test/androidx.test.runner.AndroidJUnitRunner` →
  **OK (8 tests)**: identity `Stockfish 15.1;nnue:nn-ad9b42354671;T2;H64`; start position depth 14 MultiPV 3 in
  ~150–180 ms (+0.36 to +0.41 for White across two runs); fool's mate found as `d8h4` = `Mate(1, BLACK)`; checkmated position → no move,
  `Mate(0, BLACK)`; threat pass on 1.e4 e5 2.Qh5 Nc6 3.Bc4 (Black to move) finds `h5f7` = `Mate(1, WHITE)`;
  cancel of a depth-60 search → next result in ~5 ms; Skill 0 / Elo 1400 moves; killing the `:stockfish` process
  mid-search → `EngineException`, next call restarts in a new process; stop/start ×3.
  Note: resolving the androidTest dependencies needed one **online** Gradle run (`androidx.test` 1.7.0 pulls
  artifacts that were not in the offline cache); the main build and unit tests run `--offline`.

## Gaps / not done

- **Not run on a real arm64 device** (only built for arm64; the emulator run used the x86_64 build). NEON
  code path and on-phone speed/thermals are unmeasured. The device test is ready to run on Ali's phone.
- APK budget conflict above needs a decision.
- No `ucinewgame`/clear-hash per game and no `SyzygyPath`; Chess960 not supported (FEN guard is standard chess).
- `threads = 2` default is a guess; with >1 thread results are not bit-reproducible.
- `bestMove` with `Strength` is per call; there is no persistent "sparring mode". Stockfish 15.1's `UCI_Elo`
  floor is 1350 — weaker play needs `Skill Level` (0..20), which is not Elo-calibrated.
- `:core:chess` is still declared as an `api` dependency (from the skeleton) but nothing in this module uses it.
- Only one engine per app (one `:stockfish` process); a second simultaneous analysis waits for the first.
