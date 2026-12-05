# :core:chess + :core:analysis — wave 1 notes

Branch `wave1/chess-analysis`. Both modules are pure JVM (Kotlin, `kotlin.jvm` plugin): no Android imports.
Dependencies: what the skeleton already declared (chesslib 1.3.7, kotlinx-serialization-json, JUnit 4). **No new library
and no change to `gradle/libs.versions.toml` or `settings.gradle.kts`.**

Port source (read-only): `C:\projects\chesskey\.closure-work\educational-recovery` (Build 58, commit `34af86b`),
paths below are relative to `app/src/main/java/org/chesskey/study/`.

## Public API

### `io.miro.shah.core.chess`

| Type | What it gives |
|---|---|
| `Position` (immutable) | `Position.fromFen(fen)` / `parseFen` (→ `FenResult` with reason) / `START`; `.fen`, `.key` (repetition identity), `get(sq)` / `get("e4")`, `legalMoves()`, `isLegal(move/uci)`, `play(move/uci)` and `playSan(san)` (validate, return a new Position), `san(move)`, `uciToSan`, `sanToUci`, `moveFromSan`, `inCheck`, `isCheckmate`, `isStalemate`, `status(repetitions)`, `squaresOf(side, kind?)`, `kingSquare` |
| `Rules` | the chesskey rules boundary: `parseFen`, `apply(parent, uci)`, `parseSan`, `san`, `status`, `perft`, `isAttacked`, `canReachUnderPin`, `play` (unchecked, for already-legal moves), **new** `nullMove(pos)` (pass the turn; used for threat detection) |
| `Move`, `Side`, `PieceKind` (now carries `value`), `Piece`, `Squares` (`sq("e4")`), `CastlingRights`, `Outcome`, `PositionStatus` | model |
| `Notation` | `sanLine(start, uci)`, `uciLine(start, san)` (null if any move is illegal), `walk`, `numbered` ("12... Nxe4 13. Qe2") |
| `Game` (immutable) | `tags`, `startFen`, `moves: List<GameMove>`, `result: GameResult`, `gameComments`; `white/black/whiteElo/blackElo/timeControl/link/date/termination`, `positions()`, `finalPosition`, `boardOutcome()` (counts repetitions), `clocksMs`, `uciMoves/sanMoves`, `Game.fromUci(...)`, `Game.fromSan(...)` |
| `GameMove` | `uci`, `san`, `nags`, `comments` (text with `[%…]` removed), `startingComments`, `clockMs` (from `%clk`), `commands` (other `[%cmd v]`, e.g. `%eval`), `variations` |
| `Pgn` | `read(text, allowUnfinished=false)` → `List<PgnReadResult>` (Ok / Failed with `PgnRejectCode`), `readGames`, `readGame`, `write(game)`, `write(games)` |
| `PgnCommands` | `parseClock("0:09:58.5")`, `formatClock(ms)`, `split(comment)` |
| `TimeControl` | `parse("180+2")`, `baseMs`, `incrementMs` |

Unfinished games (`*`) are refused by default (`PgnRejectCode.UNFINISHED`) — a live game must not be analysed (hard rule 2).

### `io.miro.shah.core.analysis`

| Type | What it gives |
|---|---|
| **Engine contract** `EngineEval(fen, lines: List<PvLine>)`, `PvLine(multiPv, score, pv UCI, depth, bound)`, `Score.Cp/Mate` (**White's point of view**; `Score.fromSideToMove(stm, cp, mate)` converts UCI output), `EvalRequest(multiPv, depth, moveTimeMs, searchMoves)`, `fun interface EngineEvaluator` | what `:core:engine` must produce. `EngineEval.sanitized(position)` cuts every PV at its first illegal move. |
| `WinChance` | `white(score)`, `forSide(score, side)`, `moveAccuracy(loss)` |
| `MoveClass` | `BRILLIANT, BEST, EXCELLENT, GOOD, INACCURACY, MISTAKE, MISS, BLUNDER` |
| `Thresholds`, `Classifier.classify(Decision)`, `Accuracy.game(...)` | classification and accuracy |
| `GameAnalyzer.analyze(game, evals, options)` → `GameAnalysis` | per move `MoveAnalysis` (class, win before/after, loss, accuracy, `EngineFact`, verified `facts`, `themes`, phase, clock, time spent); per side accuracy and per-phase accuracy, class counts, win graph, `keyMoments`, `complete`. `evals[i]` = MultiPV search of position *i* (size = plies+1, null where missing). All result types are `@Serializable` (JSON round-trip tested). |
| `KeyMoments.select(moves, graph, forSide, limit)` | `KeyMoment(ply, side, kind: BLUNDER/MISSED_WIN/MISTAKE/TURNING_POINT/BRILLIANT, facts, explained, priority)` |
| **Facts** (sealed `Fact`, each with `certainty` RULES/ENGINE and a literal `describe()`) | `TacticFact(motif, role PLAYED/MISSED/ALLOWED, side, attacker, targets, line: VerifiedLine, materialGain, mateIn, engineEndorsed)`, `HangingPieceFact(role, piece, attackers, defenders, capture line, materialLost)`, `MissedThreatFact(before line, threat)`, `SacrificeFact`, `EngineFact(winBest, winPlayed, loss, best line, reply line, scores)` |
| `VerifiedLine(startFen, uci, san)` | only constructible through `VerifiedLine.of(position, uci)`, which replays every move; `.text` = numbered SAN |
| `Motif` | `HANGING_PIECE, FORK, PIN, SKEWER, DISCOVERED_ATTACK, BACK_RANK_MATE, MATE_IN_1, MATE_IN_2, TRAPPED_PIECE, WINS_MATERIAL` |
| `Detectors` | `hangingAllowed`, `hangingMissed`, `missedThreat`, `missedTactic`, `allowedTactic`, `playedTactic`, `tacticFor`, `endorsed` |
| `Sacrifice.detect`, `MateSearch` (`mateInOne`, `shortest` ≤ 2), `TacticSearch` (`candidates`, `evaluate`, `best`), `Motifs.name/trapped/backRankMate`, `Board` (attacks, hanging, material, capture search `quiesce`/`settle`) | building blocks |
| `Understanding.features(pos)`, `.pins(pos, side)`, `.move(parent, move, parentEval?, childEval?)` → `MoveUnderstanding(findings: List<Finding>)`, `.plans(pos)` | the CIE: `Finding(aspect, code: FindingCode, certainty VERIFIED/ENGINE/INTERPRETATION, side, squares, line: VerifiedLine?, detail, weight)` |
| `Phases.of(positions)`, `Phase`, `Theme` | phase and theme tagging |

## What was ported from where

| Shah | chesskey Build 58 source | How |
|---|---|---|
| `core/chess/Model.kt` | `chess/Model.kt` | as is, plus a direct Position API and `PieceKind.value` |
| `core/chess/Rules.kt` | `chess/Rules.kt` | as is (chesslib move generation, re-checked king safety, FEN validation, SAN, outcomes); replay cache removed; `nullMove` added |
| `core/chess/PgnParser.kt` | `pgn/Pgn.kt` | as is, minus the chesskey study-data extension |
| `core/chess/Pgn.kt` (builder, writer) | `pgn/PgnImport.kt`, `pgn/PgnWriter.kt` | rewritten around the immutable `Game` (no Room/TreeNode), keeps the fail-closed result checks and 80-column writer; adds `%clk` / `[%cmd]` handling |
| `RulesTest` + `golden/differential.json` | `test/.../chess/RulesTest.kt` + its python-chess golden file (synthetic games, no personal data) | as is |
| `Judgment.kt` (`WinChance`, `Thresholds`, `Classifier`, `Accuracy`) | `analysis/EngineJudgment.kt` (`points`, `grade`), `analysis/Review.kt` (`moveAccuracy`, `gameAccuracy`, thresholds) | logic ported; BOOK/GREAT and the rating-band scaling dropped (the <1200 band values are used: winning = 64) |
| `Board.kt` | `analysis/Tactics.kt` | as is, plus capture search (`quiesce`, `settle`) |
| `Search.kt` `MateSearch` | `analysis/ShortMate.kt` (`ShortMateSearch`) | ported; move ordering added |
| `Detectors.kt` `Sacrifice` | `EngineJudgment.sacrifice(sustained = true)` | ported, plus "a capture of something as valuable is a trade" |
| `GameAnalyzer.kt` | `analysis/Review.kt` (`assess`, `phaseOf`, `summarize`, themes) | simplified engine-first flow; facts added |
| `KeyMoments` | `Review.summarize` (critical / turning points / missed / strong) | reworked ranking |
| `Understanding.kt` | `understanding/ChessUnderstanding.kt` (cie-1.3) | features, pins/skewers, per-move findings, plans, better-move / strongest-reply |

## What was improved (vs chesskey)

1. **Every claim is a typed, checkable fact.** chesskey's `Theme` flags (e.g. `ALLOWED_FORK`) and string `Finding` codes said *that* something happened; Shah facts say *what*: the piece and square, attackers and defenders, the motif, the material, and a `VerifiedLine` that was replayed through the rules (SAN and UCI always agree and are legal).
2. **Tactics are proven, not pattern-guessed.** `TacticSearch` plays the candidate, tries **every** legal defence, then lets the attacker take what is there (capture search with a one-step threat check). A gain is reported only if it survives the best defence. Mates are proven by `MateSearch` against all defences. chesskey's `forkTargets` / `materialSwing` read single lines.
3. **Board and engine are kept apart and cross-checked.** With engine records, a board-found tactic that the engine does not choose (within 3 win-chance points) is dropped; `engineEndorsed` says when the engine agrees. Without engine records, nothing is classified (no invented evaluations, hard rule 1).
4. **New detectors**: missed threat (null-move: what the opponent already threatened and the move ignored), missed/allowed 2-move tactics with motif naming (fork, pin, skewer, discovered attack, back-rank mate, mate in 1/2, trapped piece; a pinned piece is named a pin, not "trapped"), missed free piece; recaptures are never "tactics"; an even trade is never a "hanging piece"; a piece given up for mate is not "hanging".
5. **MISS needs a named chance.** A miss is only given when a verified tactic, free piece or forced mate was available, so the coach can always say what was missed.
6. **Brilliant is defined narrowly**: a board-verified sacrifice (≥ 2 pawns invested, not recovered within the played line, not a recapture, not a trade), the engine's move or within 1 point, leaving ≥ 45 % and not from an already won position (best ≤ 90 %).
7. **Key moments prefer explained moments**: a moment with a rules-verified fact always outranks one with only engine numbers; nearby plies of the same side collapse.
8. **Illegal engine output can never reach the user**: `EngineEval.sanitized` cuts PVs at the first illegal move and every line in a fact is re-validated.
9. CIE codes are an enum (`FindingCode`), squares are names, and engine lines in findings are replayed.

## Tests

`./gradlew --no-daemon :core:chess:test :core:analysis:test` → **BUILD SUCCESSFUL, 76 tests, 0 failures** (see the final run in the report).

- `:core:chess` (31): `RulesTest` 13 (perft incl. Kiwipete and positions 3–5, castling, en passant, promotion, SAN disambiguation, draws, invalid FENs, 16k-ply python-chess differential), `PositionApiTest` 8, `PgnTest` 10 (Chess.com-style samples written for the tests with invented players: headers, `%clk`, multi-game file with a broken record in the middle, unfinished/mismatch refusal, comments/NAGs/nested variations, SetUp/FEN, round trip read→write→read equality and write stability, clock format).
- `:core:analysis` (45): `DetectorsTest` 19 (true positive and negative per detector: hanging allowed/missed, fork, pin, skewer, discovered attack, back-rank mate (and the same position with luft), mate in 1, smothered mate in 2, trapped bishop (and the escape version), missed threat (material and mate), allowed fork, recapture is not a tactic, played tactic, Greek-gift sacrifice vs trade, engine veto/endorsement), `JudgmentTest` 8 (win-chance curve, accuracy curve, every class boundary, miss and brilliant rules, UCI score conversion, PV sanitizing), `GameAnalyzerTest` 9 (blunder with endorsed hanging-queen fact, miss, allowed mate, missing records, illegal engine lines, clock/time spent, phases, key-moment ranking, JSON round trip), `UnderstandingTest` 7, `WholeGameTest` 2 (every detector on every ply of Morphy's Opera game: all lines legal, ~1 s on this PC; Qb8+!! found as a proven mate in 2).

The engine numbers in analyzer tests are hand-written stand-ins shaped like Stockfish output; no real engine was run.

## Known gaps / limits

- **Horizon of the board search**: first move + every defence + captures (and checks when in check). Tactics whose win needs a quiet second move (e.g. trapping a piece then bringing a second attacker) are not proven; en passant is not in the capture search; mate proofs stop at mate in 2 (node budget 30k, an exhausted search claims nothing).
- **Without engine records** the detectors can name a "missed" tactic where the played move was in fact stronger (seen on the Opera game, ply 29). The analyzer only runs detectors when the engine says the move lost ≥ 5 points, and the engine vetoes tactics it does not endorse, so this does not reach a classified review — but callers using `Detectors` directly without engine data must treat MISSED facts as candidates.
- Not ported (yet): opening book / BOOK class, GREAT/only-move class, tablebase classification, chesskey's deeper "verification frame" and search-disagreement (UNSETTLED) logic, rating-band scaling of thresholds, `PgnDecoder` (byte-encoding detection — callers must pass decoded text), PGN study-data, game fingerprint, `Insight` evaluation words, `ReviewClock`, `PositionReading`, CIE extras (`PawnPlans`, `DecisionContrast`, tempo / intermediate-check, sacrifice acceptance, board annotations).
- When the played move is not among the parent's MultiPV lines, its value comes from the child position's search (a different search); chesskey marked this case, Shah does not yet.
- `describe()` is literal English for logs/tests and as a seed; user-facing Arabic/English wording belongs to `:core:coach`.
- Performance measured only on this desktop JVM (~1 s for all detectors over 33 plies); not measured on a phone.
- The ARCHITECTURE rule says `./gradlew testDebugUnitTest`; these two are JVM modules, so their task is `test`.
