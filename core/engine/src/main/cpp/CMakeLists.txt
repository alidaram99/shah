# Shah on-device engine: unmodified Stockfish sf_15.1 sources (commit
# 758f9c9350abee36a5865ec701560db8ea62004d, GPLv3, vendored in ./stockfish/src) plus a small JNI adapter.
# Same approach as chesskey Build 58. Two build-time adjustments are made without editing the vendored tree:
#   1. ucioption.cpp is copied into the build directory with the "Use NNUE" default set to false, so the
#      engine never terminates (Stockfish calls exit() on `go` when NNUE is on but no network is loaded).
#      The Kotlin side enables NNUE only after it has installed the SHA-256-pinned network and set EvalFile.
#   2. main.cpp is compiled with -Dmain=shah_stockfish_main so the adapter can run the UCI loop on its own
#      thread inside the private :stockfish process.
cmake_minimum_required(VERSION 3.22.1)
project(shah_stockfish CXX)

set(SF ${CMAKE_CURRENT_SOURCE_DIR}/stockfish/src)
set(SF_SOURCES
    benchmark.cpp bitbase.cpp bitboard.cpp endgame.cpp evaluate.cpp main.cpp
    material.cpp misc.cpp movegen.cpp movepick.cpp pawns.cpp position.cpp psqt.cpp
    search.cpp thread.cpp timeman.cpp tt.cpp uci.cpp tune.cpp syzygy/tbprobe.cpp
    nnue/evaluate_nnue.cpp nnue/features/half_ka_v2_hm.cpp)
list(TRANSFORM SF_SOURCES PREPEND ${SF}/)

file(READ ${SF}/ucioption.cpp UCIOPTION)
string(FIND "${UCIOPTION}" "Option(true, on_use_NNUE)" NNUE_DEFAULT_AT)
if(NNUE_DEFAULT_AT EQUAL -1)
    message(FATAL_ERROR "Unexpected Stockfish ucioption.cpp: 'Use NNUE' default patch point missing")
endif()
string(REPLACE "Option(true, on_use_NNUE)" "Option(false, on_use_NNUE)" UCIOPTION "${UCIOPTION}")
set(PATCHED_UCIOPTION ${CMAKE_CURRENT_BINARY_DIR}/ucioption.cpp)
file(WRITE ${PATCHED_UCIOPTION} "${UCIOPTION}")

add_library(shah_stockfish SHARED ${SF_SOURCES} ${PATCHED_UCIOPTION} shah_stockfish_jni.cpp)
target_include_directories(shah_stockfish PRIVATE ${SF})
set_source_files_properties(${SF}/main.cpp PROPERTIES COMPILE_DEFINITIONS main=shah_stockfish_main)

target_compile_features(shah_stockfish PRIVATE cxx_std_17)
# Reproducible library: Stockfish's version string reads __DATE__; pin it so the .so does not change per build day.
target_compile_options(shah_stockfish PRIVATE -Wno-builtin-macro-redefined)
target_compile_definitions(shah_stockfish PRIVATE [[__DATE__="Dec 06 2026"]])
target_compile_options(shah_stockfish PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections
    -Wno-deprecated-declarations)
target_compile_definitions(shah_stockfish PRIVATE IS_64BIT USE_POPCNT NNUE_EMBEDDING_OFF NDEBUG)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(shah_stockfish PRIVATE USE_NEON=8)
elseif(ANDROID_ABI STREQUAL "x86_64")
    # Emulator/debug only. The Android x86_64 ABI guarantees SSSE3, SSE4.1, SSE4.2 and POPCNT.
    target_compile_definitions(shah_stockfish PRIVATE USE_SSE2 USE_SSSE3 USE_SSE41)
    target_compile_options(shah_stockfish PRIVATE -msse4.1 -mssse3 -mpopcnt)
else()
    message(FATAL_ERROR "Unsupported ABI ${ANDROID_ABI}")
endif()

target_link_libraries(shah_stockfish PRIVATE log)
# --strip-debug: the consuming app may not have this NDK installed for AGP's own strip step (then the APK would
# carry ~10 MB of DWARF). Symbol names stay, so native tombstones remain readable.
target_link_options(shah_stockfish PRIVATE -Wl,--gc-sections -Wl,--no-undefined -Wl,-z,max-page-size=16384
    -Wl,--build-id=sha1 -Wl,--strip-debug)
