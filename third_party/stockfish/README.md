# Stockfish (third-party, GPL-3.0)

Shah links the Stockfish chess engine into `libshah_stockfish.so` (module `:core:engine`).

| | |
|---|---|
| Upstream | https://github.com/official-stockfish/Stockfish |
| Release | Stockfish 15.1 (tag `sf_15.1`) |
| Source revision | `758f9c9350abee36a5865ec701560db8ea62004d` |
| Vendored source | `core/engine/src/main/cpp/stockfish/src/` — byte-identical to upstream at that revision (same tree chesskey Build 58 vendored) |
| License | GNU General Public License v3 — full text in [`Copying.txt`](Copying.txt); authors in [`AUTHORS`](AUTHORS); upstream readme in [`README.upstream.md`](README.upstream.md) |

## Build-time adjustments (the vendored files are not edited)

Done in `core/engine/src/main/cpp/CMakeLists.txt`:

1. `ucioption.cpp` is copied into the CMake build directory with the `Use NNUE` default changed from `true` to
   `false`, so the engine never terminates when no network is loaded. The app enables NNUE explicitly after it
   has installed the pinned network.
2. `main.cpp` is compiled with `-Dmain=shah_stockfish_main` so the JNI adapter (`shah_stockfish_jni.cpp`, ours,
   GPL-3.0-or-later like the rest of Shah) can run the UCI loop on a thread with stdin/stdout redirected to pipes.
3. `__DATE__` is pinned for a reproducible library; `NNUE_EMBEDDING_OFF` (the network is not embedded).

## NNUE network (data, not in Git)

`nn-ad9b42354671.nnue` — the official default network of Stockfish 15.1 (47,001,499 bytes,
SHA-256 `ad9b423546714137916bd38978af6fd68d7b8951bef25ff76bf43da72d6cb786`; the file name is the first 12 hex
digits of the digest). Source: https://tests.stockfishchess.org/api/nn/nn-ad9b42354671.nnue . Upstream's README
lists the `.nnue` file as part of the Stockfish distribution, which is licensed under GPL v3; Shah ships it under
those terms with this source. The build copies it into the
APK assets after checking the digest; it is never committed (`*.nnue` is ignored).
