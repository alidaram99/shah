# Shah (شاه) — architecture contract (v0.1)

Owner: Miro (CTO). Workers MUST follow this so parallel work does not collide.

- Repo: `C:\projects\shah` (git, branch `main`). Package/applicationId `io.miro.shah`. Kotlin + Jetpack Compose, minSdk 26, target/compile 36.
- License: GPL-3.0-or-later (Stockfish is GPLv3). Third-party assets must carry their license in `third_party/`.
- Toolchain (offline OK): `%LOCALAPPDATA%\Chesskey\toolchain` — JDK17, SDK 36, build-tools 35, NDK 28.2, CMake 3.22.1, Gradle 8.13 + offline cache. Same plugin/library versions as chesskey Build 58 (AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10, Room 2.8.3, chesslib 1.3.7) so the offline cache resolves. Use a Gradle wrapper pinned to 8.13 with `GRADLE_USER_HOME` pointing at the toolchain cache if that is how _buildcheck did it (see `work\own\chess-academy\_buildcheck\build.log`).
- ABI: **arm64-v8a only** (Ali: Galaxy S25 Ultra; APK ≈ 35 MiB because the 47 MB Stockfish NNUE network is bundled for full-strength offline analysis — CTO decision 2026-12-06). Emulator testing may add x86_64 to debug builds only.

## Modules (each owner touches only its module + appends one line to settings.gradle.kts)

| module | owner wave | contents |
|---|---|---|
| `:core:chess` | wave 1 core | rules/legality (chesslib wrapper), FEN, PGN read/write, SAN/UCI. Pure JVM. |
| `:core:engine` | wave 1 core | Stockfish (NDK, JNI), UCI session, MultiPV analysis API, threat pass (null-move). Android library. |
| `:core:analysis` | wave 1 core | move classification (win%-based, from chesskey Review/EngineJudgment), CIE facts (understanding/), tactic & mistake detectors (hanging piece, missed threat, 2-move tactic), key-moment selection. Pure JVM where possible. |
| `:core:data` | wave 2 | Room DB (games, analyses, moments, profile, puzzles), repositories, chesskey import. |
| `:core:sources` | wave 1 core | Chess.com public API client, Lichess clients (puzzles/explorer/tablebase) – HTTP via OkHttp/ktor. |
| `:core:coach` | wave 2 | coach brain: template voice (no-AI), AI provider layer (Anthropic/OpenAI), tool harness over app functions, grounding rules. |
| `:core:update` | wave 2 (dist) | update manifest client, download + install via PackageInstaller/FileProvider. |
| `:core:designsystem` | wave 1 core skeleton, nqsh spec | theme, colors, type, board component, motion. |
| `:app` | wave 1 skeleton, wave 2 features | navigation: Today / My games / Me / Ask; settings (language, AI, about/updates). |

## Hard rules
1. Every line shown to the user is legal (validated) and every evaluation comes from the engine — AI never invents evaluations.
2. No help during a live game. Chess.com is the play source; Lichess only complements.
3. Arabic-first + English (`values/` = English, `values-ar/` = Arabic; RTL correct; the board itself never mirrors).
4. Banned words on main screens: nodes, hash, edition, sample, UTC, MultiPV, token, depth.
5. No secrets in git: `private/` is gitignored (signing keystore, passwords). Never read or copy anything from `C:\projects\chesskey\private`, `ChesskeySigning`, `*.dpapi`, key/pem/token files. Never modify `C:\projects\chesskey`.
6. Tests: `./gradlew testDebugUnitTest` must pass; detectors tested on known positions.
