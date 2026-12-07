# NOTES — wave17 «board freedom» (R15 + R16 + R17)

Roadmap item: v0.4 "R15+R16+R17 wave17". Branch `wave17/board-freedom` (worktree `C:\projects\shah-wt\wave17`, from main
0e77343). Not merged, not pushed, no release. `feature/learn/**` and lesson content were not touched (wave16).

## Why moving was "not always" possible (found in v0.3.0 code)

`ReviewViewModel.onBoardMove` accepted a move in only two places, so everywhere else the board was read-only:

1. **Retry ("Try the best move")**: only while a try was awaited, only for the side that played the move, and only on
   an *error* label (`canRetry` needs `label.isError`). After the answer the board froze until "Try again".
2. **Coach-mode dialog TRY step** ("find a better move"): only the side to move, only while the question waited.
   ASK (tap a square), EXPLAIN, FOLLOW-UP, TRANSFER and wrong-try displays were read-only.
3. **Browse, best line, line playback**: `movable = null` → `NoLegalMoves`. You could never play for the opponent.

## What was built

### R15 free exploration (Review + coach mode)
- New `ReviewMode.Explore(Variation)` (`feature/review/ReviewExplore.kt`). In Browse, best line, line playback, after
  a retry answer, after a dialog answer (EXPLAIN / follow-up answered / transfer) and after a wrong dialog try, the
  board accepts **any legal move for either side**. A move starts a variation off the current position (the game is
  never changed); playing the game's own next move in Browse just steps forward.
- Inside a variation: the same move as the next one steps into it; a different move replaces the rest (a new branch
  = "start another"). Transport bar = back / forward / start / end of the variation. Tapping a move in the variation
  strip jumps to it. **"Back to game"** (a Secondary button in the mode bar, the one clear control) returns to the main
  line at the same ply.
- Live engine (`ExploreEngine`): MultiPV 3, depth 14 / ≤1.5 s per position (same limit as Retry), cached by FEN; the
  current position first. Eval bar follows the explored position. Each move is classified by **the game's own
  `GameAnalyzer`** (R6: same thresholds, facts, GREAT/BRILLIANT/MISS rules) over the variation (`VariationJudge`), so
  every tried move gets its 10-class badge on the board and in the variation strip, and the coach-mode explanation
  (`MoveExplainer`) with "Explain more" rows.
- The card shows whose turn it is («دورك» / «دور خصمك: يمكنك أن تلعب عنه»), "your best move here" or "your
  opponent's best reply" (engine), the opponent's verified threat, **Play it** (plays the engine's move) and Ask Nadeem.
- Coach-mode questions: in "find the move" the board move still answers it (unchanged), and in the follow-up
  ("what is your opponent's strongest answer?") a board move is an answer too (as the chips). After the answer the
  board is free. The ASK step (tap the piece in danger) stays a tap question: its tap layer must read taps as
  answers; "Reveal" / "Just explain" stay one tap away.
- Browse shows a caption under the explanation: "Move any piece, yours or your opponent's, to try your own line."
- Sounds: moves in a variation play the move sound (`ReviewSoundTracker`).

### R16 second-person perspective
- One rule for who "you" is: `core/coach/coachmode/Perspective.kt` (`myColor`, or **White when unknown**). Used by
  `ReviewHeader.me` (Review, coach mode, report, home line through the same explainer), `ReviewBuilder` owner moves and
  "mine" moments, `TemplateChat` (last game, why-move), `CoachToolbox.get_key_moments` ("by", new "student_plays").
  This removes the inconsistency in STATUS (2026-12-07 07:45): the strips/Games/home already treated White as "me"
  when `myColor` is null (wave14 made `MajlisModel` use `ReviewBuilder.header`), but the coach text said
  "White"/"Black" and the key-moment dialog never opened. Now all of them say "you" for White in that case.
- `MoveExplainer` (coach mode) no longer talks as if Ali made his opponent's move. Fixed: "you was threatening",
  "You takes it", "You's strongest answer", Arabic «كان أنت»، «لـأنت»، «أنت يأخذه», "you end up N down" /
  «ونقلتك خلّتها» / "your move left" for the opponent's move, the THINK row "Before you move…" on the opponent's
  errors (new opponent-side habit: what his move leaves you), "Missed chance" «فرصة راحت عليك» for his miss, "Result:
  you lose N" for a tactic HE missed, "Good habit: you answered…" when HE parried Ali's threat, and the generic habit on
  his good moves.
- The other colour is «خصمك» in Arabic everywhere the coach names sides (was «الخصم»): `TemplateCoach`,
  `MoveExplainer`, `MomentDialog`, piece names «حصان خصمك على f3»; `PvExplanation` now names owners with `you`.
  `ClaimVerifier` accepts «خصمك» as the opponent's ownership.
- Review strings (new keys, additive): key-moment prefix «خصمك» / "Your opponent", coach row label «خصمك», report row
  content descriptions "you N, your opponent M".
- LLM: `CoachPrompts` CORE has a "Who is who" section (second person, «خصمك», never call the student the opponent,
  exploring the other side is still the student: "your opponent could play…", unknown colour = White); version
  `coach-2`. `CoachAttachment.studentSide` (new, defaulted) → the attachment note "the student plays White/Black in
  this game…"; Review passes it, and its context text says "I play White/Black".

### R17 opponent arrows
- `ArrowKind.OpponentBest` (design system): solid plum `#A21F7A` α .88 with the mandatory halo, label
  "Opponent's best" / «الأفضل لخصمك». `ArrowRole.OPPONENT_BEST` + `ArrowRole.bestFor(mover, me)`.
- Game line (Browse), stored engine data and verified facts only:
  - an error by either side → its better move as Ali's green **Best** or the plum **Opponent's best**;
  - after Ali's move → the opponent's expected reply (the engine's stored best for the next ply), or the shot his move
    allowed (orange dashed **Threat**, a verified fact; dedupes with the expected reply);
  - after the opponent's move → the opponent's threat (stored MissedThreatFact of Ali's next move, else a rules-verified
    `Threats.before`), and when the opponent erred, Ali's best answer.
- Exploration: engine best for the side to move (Best or Opponent's best) + the opponent's threat (engine threat pass,
  kept only if it gains ≥ 10 win %, else a rules-verified tactic).
- Legend: Review shows the legend even for one arrow kind (`BoardWithEvalBar(legendForSingleKind)`,
  `ArrowLegend(minItems)`). Toggle: board menu "Hide / Show your opponent's arrows".
- Line playback arrows: Ali's next move = Best, the opponent's = Threat in the punishment line, Opponent's best
  elsewhere.

## Files changed
core/coach: `coachmode/Perspective.kt` (new), `MoveExplainer.kt`, `MomentDialog.kt`, `PvExplanation.kt`,
`ClaimVerifier.kt`, `template/TemplateCoach.kt`, `template/TemplateChat.kt`, `tools/CoachToolbox.kt`,
`prompt/CoachPrompts.kt`, `agent/CoachSession.kt`, `agent/CoachAgent.kt`; tests `PerspectiveTest.kt` (new),
`TemplateCoachTest.kt` (expectations «خصمك»).
core/designsystem: `ShahTokens.kt` (ArrowKind.OpponentBest), `Labels.kt`, `board/ArrowLegend.kt`,
`components/Evaluation.kt`, `components/MoveList.kt` (strip may start at any ply), strings (+1 key EN/AR).
app: `feature/review/ReviewExplore.kt` + `ReviewExploreCard.kt` (new), `ReviewViewModel.kt`, `ReviewScreen.kt`,
`ReviewLogic.kt`, `ReviewModel.kt`, `ReviewCoachMode.kt`, `CoachModeCards.kt`, `feature/report/ReportScreen.kt`,
`ReportViewModel.kt`, `navigation/ShahNavigation.kt`, `sound/PlaySoundEffect.kt`, `res/values*/strings_explore.xml`
(new, EN + MSA AR); test `ReviewExploreTest.kt` (new).

## Tests
Full offline JDK17 `gradlew --offline test :app:assembleDebug --rerun-tasks` in this worktree: **EXIT 0**, BUILD
SUCCESSFUL in 3m 39s, 207 fresh XML result files, **1485 cases, 0 failures, 0 errors, 6 skipped** (log:
`C:\projects\shah-wt\wave17-test.log`). Main before this wave had 1449 cases (STATUS 09:30).
New: `PerspectiveTest` (9: Ali as White and as Black, his own blunder and his opponent's, template + coach-mode text,
Arabic «خصمك», the opponent's good move, unknown colour = White, the system prompt, and the attachment note for White
and for Black through `CoachAgent`), `ReviewExploreTest` (9: either side moves and is judged live with eval + badge,
step/branch/back to the game, the game's own next move, a dialog move answers then the board is free, after a retry,
opponent arrows + toggle, Ali as Black sees White's best as the opponent's arrow, Ali as Black exploring White's side
hears «خصمك», unknown colour = White for owner moves). `TemplateCoachTest` expectations moved to «خصمك».

## Emulator
Separate AVD `wave17` (same system image as chesskey16k, android-36 google_apis_ps16k x86_64): chesskey16k was
running (not read-only) and probably in use by wave16, so a second instance was refused; I did not touch it.
Debug APK built with `-Pshah.engine.emulator=true`. Two games imported by the share intent (PGN text), "My own games";
the importer could not know the colour (no linked account), so I set `myColor` in the debug database by `sqlite3`
(game 1 white, game 2 black). Shots in `C:\projects\shah-wt\wave17-shots`, for each of en/ar × light/dark:
`*-1-opponent-arrows` (Ali White, his 4. Nxe5?: Best + Threat), `*-1b-opponent-best-arrow-and-your-best`
(3… Nd4?!: plum Opponent's best + green Best + legend), `*-2-explore-opponent-side-eval-badge` (variation 4. Nxd4
Qg5?? where Ali played Black's move: badge, eval bar +5.5, Best + Threat), `*-3-explore-explanation-back-control`
(the explanation, "Your opponent's move (you played it)", "Your turn", "Your best move here", Back to game),
`*-4-black-opponent-move-explained` (Ali Black: White's 5. Nxe5 explained, "your bishop"), `*-5-black-own-blunder-explained`
(Ali Black: 5… Bxd1?? full rows, «خصمك»). No crash seen during the runs.

## Not verified / limits
- Not checked on a real phone; drag-to-move was not exercised on the emulator (moves were entered by tapping squares).
- Engine speed for exploration on the S25 is not measured (emulator x86_64 only). Each new position costs one MultiPV-3
  search (≤ 1.5 s) plus, when Ali is to move, one threat pass (≤ 1.5 s).
- Classification of a variation's FIRST move has no "position before the opponent's move" (the analyzer's
  `winBeforeOpponentMove`), so a MISS on that first move is less likely than in the game analysis.
- The ASK step of the moment dialog stays tap-only (the question is "tap the piece"); the board is free right after it.
- After leaving a dialog for a free variation, "Back to game" returns to the game line, not to the question
  ("Quiz me" reopens it).
- The Nadeem sheet has no move-entry board (its mini board opens the analysis board, which was already free); not changed.
- `explain_move` on a bare FEN (no game) still says White/Black: there is no `myColor` to apply.
- Lessons and puzzles (R15/R17 there) are wave16/wave18 scope, not done here.
- COACH-MODE §6.1 says "when the user's colour is unknown, White / Black". The brief asked for one rule everywhere and
  CHARTER R16 asks for "you" in every explanation, so unknown colour now means White = you (the rule the strips and
  home already used). Miro should confirm this reading of the charter over §6.1.
- Iraqi wording of the new strings was written by me (dialect is off by default, R14).
