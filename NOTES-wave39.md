# wave39 — why an off-lesson opponent move is good or bad (R20, R16)

Branch `wave39/course-why` on v0.5.1 (a4a5e99). Worker: antigravity (timed out 23:19 before the final test run);
finished, reviewed and committed by Miro.

## What changed
- **core/coach `MoveExplainer`**: when no single tactic explains an error, the WHY row now states verified facts:
  a positional drawback (king shelter, early queen/undeveloped minors, isolated/doubled pawns — VERIFIED findings only),
  or what the refuting reply does ("This lets you answer with 2. d4: places a pawn in the centre…"). The
  "tactical cause is unverified" sentence is kept only for blunders or when nothing verified is found.
  Good/quiet moves with no WHY get "stops the threat X" or "keeps … winning chances at N%" (mover's view).
  New board ideas: single-square centre occupation/control, opening a bishop diagonal, rook on half-open file,
  passed pawn created/advanced.
- `MoveExplanation.moverIsOpponent`: the OPPONENT row is labelled «ردّك» / "Your reply" when the explained move is
  the opponent's; follow-up chip becomes «ما أفضل رد لي هنا؟».
- **app**: lessons explore panel shows the full explanation (not just the first sentence); repertoire drill shows
  badge + numbered move + full rows + inline lines on the same card (no dialog); review explore card skips a lead
  that repeats a row; inline line boards draw the next move's arrow.

## Tests
- `OpponentCourseWhyTest` (core/coach): opening moves, quiet good move, positional mistake (1.e4 f6), early queen,
  hanging piece in the Italian, Black-player perspective; ClaimVerifier clean in EN/AR/IQ; no bare % in Arabic.
- `InlineMoveFeedbackTest`, `CoachModeCardsTest` (app): reply label resource, line arrows.

## Miro's review fix
- AR word order: «تتيح لك هذه النقلة الرد بـ…».

## Checked on the emulator (debug, Arabic)
- Italian lesson 1, explore: 1.e4 then off-lesson 1...f6 for the opponent -> «نقلة خصمك f6 · غير دقيقة», «السبب»: what f6 does
  (controls e5) + «تتيح لك هذه النقلة الرد بـ2. d4» + engine line, d4 arrow on the board; then «الأفضل» c5, «الخطة», «التفكير».
  RTL clean. Shots: shah-wt\wave39-shots.
- Follow-up: the win-chance drop is said twice (lead line and end of «السبب»).
- Not checked by hand: repertoire drill and review explore cards (unit tests only).
