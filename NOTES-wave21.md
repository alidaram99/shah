# NOTES — wave21/variation-tree

Branch: `wave21/variation-tree`
Worktree: `C:\projects\shah-wt\wave21`
Base: `main` at `55c4688`

## What changed

- Added `feature/variation/VariationTree.kt`, an immutable shared tree used by Review exploration and lesson free-board exploration. Playing a different legal move at a selected position adds a sibling; existing branches and per-node statuses remain available. Selecting a node changes the board path without changing the game or lesson main line.
- Review exploration now evaluates/judges all retained branch nodes, keeps the existing out-of-turn handling, arrows, second-person explanations and “back to game” behavior, and can jump to any branch node.
- Lesson exploration now retains alternate tries as siblings while preserving the lesson line, engine replies, hints and retry behavior.
- Added the shared branch-aware `VariationMoveList` in the design system. Review and lessons show indented branches with SAN, both-colour move numbers, class badge, evaluation, pending state and passed-turn marker; Arabic and English strings were added in parity.
- Added tree, Review sibling, lesson branch-retention and move-list projection tests. No Room/schema change.

## Verification

Successful full offline run (exit 0):

```text
./gradlew --no-daemon --offline test :app:assembleDebug
BUILD SUCCESSFUL
```

The command was run from Git Bash with the requested JDK17 `JAVA_HOME`/`PATH`; the machine’s installed Android SDK was supplied through pre-existing `ANDROID_HOME`/`ANDROID_SDK_ROOT` because this environment does not export them by default. Aggregate XML results: 219 files, 1559 tests, 0 failures, 0 errors, 6 skipped. `git diff --check` passed.

No emulator/device checks were run: `wave20/release-v040` was not present and `NOTES-wave20.md` was absent, so the required emulator gate condition was not met. No screenshots were produced. Device rendering, drag interaction, and light/dark visual inspection remain unverified. Puzzles were not changed because the current puzzle screen has no free exploration board.

## Review fixes (ميرو, 2026-12-07)

- The move list indented every ply one step deeper (a straight line became a staircase). A line now stays flat; only an alternative is indented, listed under the move it replaces.
- A judgement finishing late replaced the whole variation with its older snapshot, dropping a move or selection made meanwhile. It now merges node by node.
- Still open: no device/visual check of the move list; in lessons, a try left before the engine finishes stays without a badge until selected again.
