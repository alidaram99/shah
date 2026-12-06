# NOTES: coach mode, first slice (wave6/coach-mode)

Design: `design-majlis/COACH-MODE.md` (chess-academy design folder, not in this repo). Brain plan: COACH-BRAIN.md.

## What this slice does

| Area | Change | Files |
|---|---|---|
| Labels | `MoveClass.GREAT`, the only good move: engine first choice, and MultiPV 2 keeps ≥ 15 win-% less (`Thresholds.GREAT_GAP`, B600 value). Not for recaptures, ≤ 2 legal moves, checkmate itself, or taking a free piece ≥ 3. New `OnlyMoveFact` (2nd-best line + both win %) on GREAT moves | `core/analysis` `Judgment.kt`, `GameAnalyzer.kt`, `Facts.kt` |
| Storage | The move's `EngineFact` (best line + strongest reply, replayed) is now stored in `MoveEntity.factsJson` with the verified facts, so the punishment line can be walked later. No schema change (moment rows already stored it) | `core/data` `AnalysisPipeline.kt` |
| Coach mode | `MoveExplainer`: every move, every class, three depths (short line · rows WHY / OPPONENT / BETTER / THINK · captioned lines with badges). `ClaimVerifier`: moves, squares, piece-on-square with owner, motif words, class words, numbers vs the cited facts. `Glossary`: tap-to-define terms. `MomentDialog`: ask (THREAT / LOOSE / MATE / CHANCE, built only from facts) → try → hints H1–H4 → reveal → explain → follow-up → transfer, with a recall grade. `Threats` (null-move threat on the board) and `LineWalk` (material along a line) | `core/coach` `coachmode/*` |
| Review | The coach-mode card replaces the coach line for labelled moves (depth 1, «Explain more», line chips, «Quiz me», terms). `ReviewMode.Dialog` (tap layer for SELECT questions, engine-judged tries with badges and the refutation arrow, hint rings, reveal, just-explain). `ReviewMode.Line` (autoplay 1.1 s, step, captions, badges on every step). Key moments open in ask-before-reveal when reached by ◆ / the report / `initialPly`, not when stepping. Transfer opens Puzzles with the motif's theme | `app` `feature/review/*`, `ShahNavigation.kt`, `strings_coach_mode.xml` |

## Tests

- `GoldenCoachModeTest` (core/coach) replays recorded Stockfish output from `src/test/resources/golden/` (no engine needed) and runs it through the real analyzer, explainer, verifier and dialog. The record uses Stockfish 19 at depth 18 with MultiPV 3, and depth 16 for the band moves. Coverage:
  - the 34 golden puzzles (setup, solution and a losing "decoy" try for each), loss-band moves, and every move of the Legal and Opera games;
  - EN, MSA and Iraqi;
  - hard gates: 0 unsupported claims, Arabic notation isolated, a thinking row on every non-forced move, and every dialog reaching DONE both solved and revealed;
  - expectations for the six game positions of the draft: Bxd1 = BLUNDER with the allowed mate, Nxe5 not an error, Qb8+ ∈ {BRILLIANT, GREAT, BEST}, Rd8# = BEST, and no tactic or hanging-piece facts on the recaptures.
  - It writes reports to `core/coach/build/golden-coach-*.md` and the composer output to `build/coach-mode-samples-*.json` (used by the design prototype).
- `verifierRejectsMutatedClaims`: a swapped square, an added motif, a wrong class word, an invented number and an unbacked move must all fail.
- `ReviewViewModelTest`: dialog solve → explain → done (not asked twice, «Quiz me» re-asks), hint ladder to reveal, every move's three depths, line playback badges.

## Known limits (honest)

- 13 of 34 puzzle setups still have no board-proven cause (3 of those, P14/P23/P34, are not errors by the engine at all) (deflection, decoy, x-ray, quiet moves, mates in 3+ need the PV walker of COACH-BRAIN slices 2/5). They get the honest fallback: the better move with its idea, the engine's answer and the walked line with its material result.
- Shah never produces BOOK yet; it reaches the coach through imported labels. BRILLIANT is never given in an already-decided position (16. Qb8+ is BEST by that rule).
- Explanations are computed off the main thread and cached per move. Not yet measured on a phone.
- Strings: the Iraqi wording needs Ali's read. Ask-before-reveal has no setting yet (always on, skip is one tap away).
- Not checked on a device or emulator in this slice. The design renders are from the prototype.
