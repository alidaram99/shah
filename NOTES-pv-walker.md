# PV walker

## Board evidence

`PvWalker` replays up to 12 legal plies in pure JVM Kotlin. Illegal moves inside that window invalidate the walk. Each ply records the position, moving piece, actual capture square, and whether there was only one legal move. The walk records material from the beneficiary's perspective and checks the final exchange before reporting a material gain. A refutation includes the played move, so a routine recovery of material given up on the preceding ply does not by itself become a tactic.

A motif needs a shown payoff. The walker follows captured targets through intervening moves and uses a separate, legal pass-turn witness for a new mate-in-one threat. Checkmate in a PV requires checkmate on the final board. The coach describes these results within the engine's variation. Existing short searches still cover tactics proved against every defence.

`GameAnalyzer` records allowed and missed PV causes alongside the existing facts. The review coach also checks stored replies from older analyses when the row has no cause. The explanations work from the existing facts JSON without an LLM, and ClaimVerifier checks the cited moves, squares, quantities, and motif words in English, standard Arabic, and Iraqi Arabic.

## Golden puzzle results

The comparison uses the same 34 puzzle setups and recorded engine evaluations as coach mode. Coach mode reported 21 setups with a board-verified cause. These are the newly covered errors:

| Puzzle | What the recorded line establishes |
| --- | --- |
| P06 | A knight underpromotion forks the king and queen, and the queen is taken. |
| P10, P11 | A second rook check skewers the king, and the rook behind it falls. |
| P12 | Moving the bishop uncovers the rook's attack on the queen, which is captured. |
| P20 | The attacked queen has no safe move and is captured after taking a rook. |
| P21 | The rook on h8 has no safe move after Nxg6. The pawn recapture opens the queen's path to it. |
| P29 | The passed pawn promotes after the rook exchange. |
| P30 | En passant takes the pawn on a4, and the capturing pawn later promotes. |
| P31 | Rh1 creates a mate threat. The recorded defence stops it and loses material. |
| P32 | Rg1 attacks the queen on g2. After an intervening check and the queen's retreat, the same rook captures it on g6. |

The three setup moves P14, P23, and P34 are classified as BEST in the recorded evaluations and have no mistake cause. When the recorded evidence for an error ends before its payoff, the coach explicitly reports the tactical cause as unverified.

## Limits

The witness proves the events of one engine variation. Proof of a forced mate distance across alternate defences remains limited to the existing short mate search. Unseen continuations, general overload and multi-piece double attacks, long-range quiet positional plans, and mate patterns beyond back-rank and smothered mate remain outside the walker. The mechanism in P32 is the witnessed attack and capture. The broader defensive-move tag remains a puzzle label. Device runtime and UI were not measured.

## Offline verification

Ran `./gradlew --no-daemon --offline test :app:assembleDebug`.

| Module | JVM or debug cases | Release cases |
| --- | ---: | ---: |
| app | 186 | 186 |
| core:analysis | 54 | |
| core:chess | 31 | |
| core:coach | 88 | 88 |
| core:data | 116 | 116 |
| core:designsystem | 92 | 92 |
| core:engine | 41 | 41 |
| core:sources | 27 | 27 |
| core:update | 46 | 46 |

The counts include both Android unit-test variants and six pre-existing smoke-test skips. The XML counts record 1,277 cases, with 1,271 passed, six skipped, and zero failures or errors. The new analysis suite has nine tests. The new coach regression runs in both variants and checks persistence, legacy replay, truncated-PV fallback, and rejection of an unsupported motif. The golden coach report records 31 of 34 setups with a verified cause and zero unsupported claims.
