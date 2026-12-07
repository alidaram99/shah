# NOTES — wave22 «coach depth» (R1, R2, R16, R18)

Branch `wave22/coach-depth`, worktree `C:\projects\shah-wt\wave22`, from `main` @ 55c4688. Not merged, not pushed, no
release. Scope: `core:coach` (MoveExplainer, coach-mode model, templates, chat, LLM tools and prompt) and the content of
the explanation card. No board, move-list, `ReviewExplore*`, `LessonExplore`/`LessonLab` or lesson-content change (wave21
owns those). No Gradle, manifest or Room schema change. Emulator not used: `NOTES-wave20.md` is not committed on
`wave20/release-v040`, so chesskey16k stays wave20's.

Ali (2026-12-07): «المدرب بعده مو وافي بالكلام والشرح». CHARTER R18: short is not the goal; every explained move gets a
one-line verdict that leads with the concrete gain/loss, then a full explanation (what the move does, what it allowed
or missed, the opponent's idea, the plan for both sides, the thinking habit), then the line on the board.

## 1. Audit (before any change)

How: a new test, `CoachDepthAuditTest`, explains real moves with no key and writes `core/coach/build/coach-depth-audit.md`.
Positions: the golden set (34 Lichess CC0 puzzles with setup, solution, a decoy try and loss-band moves; every move of
Legal 1750 and the Opera game; recorded Stockfish output, `GoldenSamples.kt`). For each of the 10 classes the first golden
move of that class, explained as Ali's own move and as his opponent's, in EN and MSA Arabic, on every surface:

| Surface | What it shows | Source |
|---|---|---|
| Review coach mode / Coach-mode card | short line + rows (Explain more) + line chips | `MoveExplainer` |
| Free exploration (Review) | the same card for each tried move | `MoveExplainer` via `VariationJudge` |
| Majlis «أكثر نقلة كلّفتك» card | the short line without its verdict word | `MoveExplainer` via `MajlisLogic.decisiveMoment` |
| Nadeem sheet, no key, "why?" on a move | `TemplateCoach.move` (verdict + one fact + "Better was X") | `TemplateChat.whyMove` |
| Lessons, wrong try | the WHY row only | `LessonLab` (wave21's file; read, not changed) |
| With a key | `plain_explanation` = `TemplateCoach.move` + facts JSON | `CoachToolbox.explain_move` / `get_key_moments` |

Golden set: 10 of 10 classes have a real sample. BRILLIANT is the Opera game's 16. Qb8+ with its board-verified sacrifice
(Shah itself labels it BEST, already-decided rule); BOOK is Legal's 2. Nf3 as an imported BOOK label (Shah has no book).
His imported games are not in any test fixture (COACH-BRAIN §6: the bundle has 0 PGNs; `private/` was not opened), so no
position of his own is in this audit.

### What was thin (before)
- **Verdict line did not lead with the gain or loss.** "Mistake: Nc6 was better: adds a defender…", "Excellent, almost
  the best.", "Good move." The cost was in the rows, or nowhere.
- **No plan for either side** anywhere. No "what the move itself was trying to do" for errors.
- **Good moves had almost no opponent layer**: the opponent's best answer was only given after errors.
- **The thinking habit was generic**: one fixed question per cause, never pointed at the move it would have found.
- **Nadeem sheet without a key was 1–3 sentences** (`TemplateCoach.move`): "2. Nf3: Best move." for a BOOK move;
  "4... g6: Mistake. The engine's best move was 4... Nc6. … The strongest answer is 5. Nxe5." — no why.
- **Lines quoted as text up to 5 plies** ("26... Rxc5 27. Rxd8 Rxd8 28. Rxb6 Rxc3 wins 3 points"), and 4 plies by the wave19
  rule; the board steps had captions only for captures/checks/mate.
- **Wrong or awkward text found**: "Result: you lose 997 points" / "It wins 997 points of material" when the threat was a
  mate in one whose fact had no mate distance (a king "won" in a short search); "Your opponent gave up your opponent's
  queen on b8"; "check to the king" as a noun phrase after a move.
- **LLM**: the prompt asked for "2–5 sentences" and "at most one short line"; the tools gave only the 1–3 sentence
  template plus raw facts.

Full audits (all 10 classes × Ali's move and his opponent's × EN and AR, with the lesson text, the Nadeem sheet text and
size metrics): `docs/wave22/coach-depth-audit-before.md` (main @ 55c4688) and `docs/wave22/coach-depth-audit-after.md`
(this branch). Both are the output of the same test, so they compare like with like.

## Before / after samples (Ali's own move, EN + AR, all 10 classes)

Generated from the two audit files (`size` = sentences, words, facts cited, longest quoted run).

### BRILLIANT — `opera/31-brilliant` Qb8+ (Ali's own move)

**Before (EN)** — Brilliant! You gave up your queen on b8 (9 points) on purpose.
- `WHY` You gave up your queen on b8 (9 points) on purpose. If it is taken: 16. Qb8+ Nxb8 17. Rd8#. The line ends in checkmate.
- `THINK` The question behind sacrifices: if I give this piece, what do I get by force — check, mate, more material?
- line `PLAYED` «Play it out»: 3 steps on the board
- size: 5 sentences, 57 words, 3 distinct facts cited, longest quoted line 3 plies

**After (EN)** — Brilliant! You give up your queen on b8 (9 points) and the line ends in checkmate.
- `WHY` You gave up your queen on b8 (9 points) on purpose. If it is taken: 16. Qb8+ Nxb8 17. Rd8#. The line ends in checkmate.
- `OPPONENT` Your opponent's strongest answer is 16... Nxb8: takes your queen on b8 for free.
- `PLAN` After 16... Nxb8, your best next step is 17. Rd8#: checkmate.
- `THINK` The question behind sacrifices: if I give this piece, what do I get by force — check, mate, more material? Here that habit finds Qb8+.
- line `PLAYED` «Play it out»: 3 steps on the board
- size: 8 sentences, 89 words, 7 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — نقلة عبقرية! ضحّيت بـوزيرك على b8 (9 نقاط) عن قصد.
- `WHY` ضحّيت بـوزيرك على b8 (9 نقاط) عن قصد. إذا أُخذ: 16. Qb8+ Nxb8 17. Rd8#. والخط ينتهي بكش مات.
- `THINK` سؤال التضحية: إذا أعطيت هذه القطعة، ماذا أربح بالقوة — كش، كش مات، قطع أكثر؟
- line `PLAYED` «شغّل الخط»: 3 steps on the board
- size: 5 sentences, 44 words, 3 distinct facts cited, longest quoted line 3 plies

**After (AR)** — نقلة عبقرية! تتخلى عن وزيرك على b8 (9 نقاط) وينتهي الخط بكش مات.
- `WHY` ضحّيت بـوزيرك على b8 (9 نقاط) عن قصد. إذا أُخذ: 16. Qb8+ Nxb8 17. Rd8#. والخط ينتهي بكش مات.
- `OPPONENT` أقوى رد لـخصمك هو 16... Nxb8: يأخذ وزيرك على b8 بلا مقابل.
- `PLAN` بعد 16... Nxb8، أفضل خطوة تالية لك هي 17. Rd8#: كش مات.
- `THINK` سؤال التضحية: إذا أعطيت هذه القطعة، ماذا أربح بالقوة — كش، كش مات، قطع أكثر؟ وهنا هذه العادة تجد Qb8+.
- line `PLAYED` «شغّل الخط»: 3 steps on the board
- size: 8 sentences, 74 words, 7 distinct facts cited, longest quoted line 3 plies

### GREAT — `P04-fork/solution` Ne7+ (Ali's own move)

**Before (EN)** — Great move: the only good one! You played checkmate in two: 28. Ne7+ Kh7 29. Rh2#.
- `WHY` You played checkmate in two: 28. Ne7+ Kh7 29. Rh2#. Result: checkmate in 2 moves.
- `BETTER` The only good move: the next best keeps only 19% winning chances instead of 100%. For example Rf1? runs into Nc6.
- `THINK` The idea to keep: every move, look at the checks first — one of them may be mate.
- line `PLAYED` «Play it out»: 3 steps on the board
- line `NEXT_BEST` «Why not the other move?»: 8 steps on the board
- size: 6 sentences, 70 words, 4 distinct facts cited, longest quoted line 3 plies

**After (EN)** — Great move: you give checkmate in 2 moves.
- `WHY` You played checkmate in two: 28. Ne7+ Kh7 29. Rh2#. Result: checkmate in 2 moves.
- `OPPONENT` Your opponent's strongest answer is 28... Kh7: gets out of check.
- `BETTER` The only good move: the next best keeps only 19% winning chances instead of 100%. For example Rf1? runs into Nc6.
- `PLAN` After 28... Kh7, your best next step is 29. Rh2#: checkmate.
- `THINK` The idea to keep: every move, look at the checks first — one of them may be mate. Here that habit finds Ne7+.
- line `PLAYED` «Play it out»: 3 steps on the board
- line `NEXT_BEST` «Why not the other move?»: 8 steps on the board
- size: 9 sentences, 87 words, 8 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — نقلة قوية: الوحيدة الجيدة! لعبت كش مات بنقلتين: 28. Ne7+ Kh7 29. Rh2#.
- `WHY` لعبت كش مات بنقلتين: 28. Ne7+ Kh7 29. Rh2#. النتيجة: كش مات في نقلتين.
- `BETTER` النقلة الجيدة الوحيدة: ثاني أفضل نقلة تُبقي 19% فقط بدل 100%. مثلاً Rf1 يُقابَل بـNc6.
- `THINK` الفكرة: في كل نقلة انظر إلى الكش أولاً — قد يكون أحدها كش مات.
- line `PLAYED` «شغّل الخط»: 3 steps on the board
- line `NEXT_BEST` «لماذا ليس الأخرى؟»: 8 steps on the board
- size: 6 sentences, 56 words, 4 distinct facts cited, longest quoted line 3 plies

**After (AR)** — نقلة قوية: تفرض كش مات في نقلتين.
- `WHY` لعبت كش مات بنقلتين: 28. Ne7+ Kh7 29. Rh2#. النتيجة: كش مات في نقلتين.
- `OPPONENT` أقوى رد لـخصمك هو 28... Kh7: يخرج من الكش.
- `BETTER` النقلة الجيدة الوحيدة: ثاني أفضل نقلة تُبقي 19% فقط بدل 100%. مثلاً Rf1 يُقابَل بـNc6.
- `PLAN` بعد 28... Kh7، أفضل خطوة تالية لك هي 29. Rh2#: كش مات.
- `THINK` الفكرة: في كل نقلة انظر إلى الكش أولاً — قد يكون أحدها كش مات. وهنا هذه العادة تجد Ne7+.
- line `PLAYED` «شغّل الخط»: 3 steps on the board
- line `NEXT_BEST` «لماذا ليس الأخرى؟»: 8 steps on the board
- size: 9 sentences, 74 words, 8 distinct facts cited, longest quoted line 3 plies

### BEST — `P01-hangingPiece/solution` Qxc3# (Ali's own move)

**Before (EN)** — Best move. You played checkmate in one: 47... Qxc3#.
- `WHY` You played checkmate in one: 47... Qxc3#. Result: checkmate in 1 move.
- `THINK` The idea to keep: every move, look at the checks first — one of them may be mate.
- line `PLAYED` «Play it out»: 1 steps on the board
- size: 4 sentences, 39 words, 3 distinct facts cited, longest quoted line 1 plies

**After (EN)** — Best move: you give checkmate in 1 move.
- `WHY` You played checkmate in one: 47... Qxc3#. Result: checkmate in 1 move.
- `THINK` The idea to keep: every move, look at the checks first — one of them may be mate. Here that habit finds Qxc3#.
- line `PLAYED` «Play it out»: 1 steps on the board
- size: 5 sentences, 42 words, 3 distinct facts cited, longest quoted line 1 plies

**Before (AR)** — أفضل نقلة. لعبت كش مات بنقلة واحدة: 47... Qxc3#.
- `WHY` لعبت كش مات بنقلة واحدة: 47... Qxc3#. النتيجة: كش مات في نقلة واحدة.
- `THINK` الفكرة: في كل نقلة انظر إلى الكش أولاً — قد يكون أحدها كش مات.
- line `PLAYED` «شغّل الخط»: 1 steps on the board
- size: 4 sentences, 36 words, 3 distinct facts cited, longest quoted line 1 plies

**After (AR)** — أفضل نقلة: تفرض كش مات في نقلة واحدة.
- `WHY` لعبت كش مات بنقلة واحدة: 47... Qxc3#. النتيجة: كش مات في نقلة واحدة.
- `THINK` الفكرة: في كل نقلة انظر إلى الكش أولاً — قد يكون أحدها كش مات. وهنا هذه العادة تجد Qxc3#.
- line `PLAYED` «شغّل الخط»: 1 steps on the board
- size: 5 sentences, 39 words, 3 distinct facts cited, longest quoted line 1 plies

### EXCELLENT — `opera/1` e4 (Ali's own move)

**Before (EN)** — Excellent, almost the best.
- `BETTER` Even stronger was d4: controls more of the centre.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- line `BEST` «Best line»: 12 steps on the board
- size: 3 sentences, 31 words, 4 distinct facts cited, longest quoted line 1 plies

**After (EN)** — Excellent, almost the best.
- `OPPONENT` Your opponent's strongest answer is 1... e5.
- `BETTER` Even stronger was d4: controls more of the centre.
- `PLAN` After 1... e5, your best next step is 2. Nf3: brings your knight on f3 into play. The natural plan for both sides is to finish development: you still have 4 knights and bishops on their first squares, your opponent 4.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- line `BEST` «Best line»: 12 steps on the board
- size: 6 sentences, 79 words, 8 distinct facts cited, longest quoted line 1 plies

**Before (AR)** — ممتازة، تقريباً الأفضل.
- `BETTER` الأقوى كان d4: يسيطر أكثر على المركز.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 3 sentences, 22 words, 4 distinct facts cited, longest quoted line 1 plies

**After (AR)** — ممتازة، تقريباً الأفضل.
- `OPPONENT` أقوى رد لـخصمك هو 1... e5.
- `BETTER` الأقوى كان d4: يسيطر أكثر على المركز.
- `PLAN` بعد 1... e5، أفضل خطوة تالية لك هي 2. Nf3: يُدخل حصانك على f3 إلى اللعب. الخطة الطبيعية للطرفين هي إكمال التطوير: ما زالت لديك 4 من الأحصنة والأفيال في مربعاتها الأولى، ولدى خصمك 4.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 6 sentences, 63 words, 8 distinct facts cited, longest quoted line 1 plies

### GOOD — `legal/5` Bc4 (Ali's own move)

**Before (EN)** — Good move. Bc4: brings a piece closer to the enemy king, and brings your bishop on c4 into play.
- `WHY` Bc4: brings a piece closer to the enemy king, and brings your bishop on c4 into play.
- `BETTER` Even stronger was d4: controls more of the centre.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- line `BEST` «Best line»: 12 steps on the board
- size: 4 sentences, 63 words, 5 distinct facts cited, longest quoted line 1 plies

**After (EN)** — Good move: you keep 53% winning chances; 3. d4 kept 56%.
- `WHY` Bc4: brings a piece closer to your opponent's king, and brings your bishop on c4 into play.
- `OPPONENT` Your opponent's strongest answer is 3... Nf6: brings your opponent's knight on f6 into play.
- `BETTER` Even stronger was d4: controls more of the centre. The difference is small: 56% against 53% winning chances.
- `PLAN` After 3... Nf6, your best next step is 4. Nc3: adds a defender to your pawn on e4. The natural plan for both sides is to finish development: you still have 2 knights and bishops on their first squares, your opponent 4.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- line `BEST` «Best line»: 12 steps on the board
- size: 8 sentences, 121 words, 12 distinct facts cited, longest quoted line 1 plies

**Before (AR)** — نقلة جيدة. Bc4: يقرّب قطعة من ملك خصمك، ويُدخل فيلك على c4 إلى اللعب.
- `WHY` Bc4: يقرّب قطعة من ملك خصمك، ويُدخل فيلك على c4 إلى اللعب.
- `BETTER` الأقوى كان d4: يسيطر أكثر على المركز.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 4 sentences, 45 words, 5 distinct facts cited, longest quoted line 1 plies

**After (AR)** — نقلة جيدة: تحافظ على فرص فوز 53%، و3. d4 كانت تُبقي 56%.
- `WHY` Bc4: يقرّب قطعة من ملك خصمك، ويُدخل فيلك على c4 إلى اللعب.
- `OPPONENT` أقوى رد لـخصمك هو 3... Nf6: يُدخل حصان خصمك على f6 إلى اللعب.
- `BETTER` الأقوى كان d4: يسيطر أكثر على المركز. الفرق صغير: 56% مقابل 53% من فرص الفوز.
- `PLAN` بعد 3... Nf6، أفضل خطوة تالية لك هي 4. Nc3: يضيف حماية لـبيدقك على e4. الخطة الطبيعية للطرفين هي إكمال التطوير: ما زالت لديك 2 من الأحصنة والأفيال في مربعاتها الأولى، ولدى خصمك 4.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 8 sentences, 98 words, 12 distinct facts cited, longest quoted line 1 plies

### BOOK — `legal/3-book` Nf3 (Ali's own move)

**Before (EN)** — Book move. Nf3: brings your knight on f3 into play, and controls more of the centre.
- `WHY` Opening theory: King's Knight Opening. Nf3: brings your knight on f3 into play, and controls more of the centre.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- size: 4 sentences, 53 words, 4 distinct facts cited, longest quoted line 1 plies

**After (EN)** — Book move. Nf3: brings your knight on f3 into play, and controls more of the centre.
- `WHY` Opening theory: King's Knight Opening. Nf3: brings your knight on f3 into play, and controls more of the centre.
- `OPPONENT` Your opponent's strongest answer is 2... Nc6: adds a defender to your opponent's pawn on e5.
- `PLAN` After 2... Nc6, your best next step is 3. Bb5: brings your bishop on b5 into play. The natural plan for both sides is to finish development: you still have 3 knights and bishops on their first squares, your opponent 4.
- `THINK` The question that finds moves like this: what is my worst piece, and where does it do more?
- size: 7 sentences, 110 words, 9 distinct facts cited, longest quoted line 1 plies

**Before (AR)** — نقلة كتاب. Nf3: يُدخل حصانك على f3 إلى اللعب، ويسيطر أكثر على المركز.
- `WHY` نقلة من نظرية الافتتاح: King's Knight Opening. Nf3: يُدخل حصانك على f3 إلى اللعب، ويسيطر أكثر على المركز.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- size: 4 sentences, 43 words, 4 distinct facts cited, longest quoted line 1 plies

**After (AR)** — نقلة كتاب. Nf3: يُدخل حصانك على f3 إلى اللعب، ويسيطر أكثر على المركز.
- `WHY` نقلة من نظرية الافتتاح: King's Knight Opening. Nf3: يُدخل حصانك على f3 إلى اللعب، ويسيطر أكثر على المركز.
- `OPPONENT` أقوى رد لـخصمك هو 2... Nc6: يضيف حماية لـبيدق خصمك على e5.
- `PLAN` بعد 2... Nc6، أفضل خطوة تالية لك هي 3. Bb5: يُدخل فيلك على b5 إلى اللعب. الخطة الطبيعية للطرفين هي إكمال التطوير: ما زالت لديك 3 من الأحصنة والأفيال في مربعاتها الأولى، ولدى خصمك 4.
- `THINK` السؤال الذي يجد نقلات كهذه: ما أضعف قطعة عندي، وأين تعمل أكثر؟
- size: 7 sentences, 90 words, 9 distinct facts cited, longest quoted line 1 plies

### INACCURACY — `P27-doubleCheck/setup` Kxh2 (Ali's own move)

**Before (EN)** — Not precise: This lets your opponent mate: 20... Nxf1+ 21. Kg1 Qh2#.
- `WHY` This lets your opponent mate: 20... Nxf1+ 21. Kg1 Qh2#. Result: checkmate in 2 moves.
- `OPPONENT` Your opponent's strongest answer is 20... Nxf1+: a fork: your opponent's knight on f1 attacks your king on h2 and your bishop on d2.
- `BETTER` Qxg3 was better: a fork: your queen on g3 attacks your opponent's bishop on h2 and your opponent's queen on c7. It keeps 7% winning chances; your move left 0%.
- `THINK` Before you take something, ask: why did my opponent leave it? What happens after I take?
- line `PUNISHMENT` «Show the punishment»: 4 steps on the board — End of the line: you are 2 points down.
- line `BEST` «Best line»: 12 steps on the board
- size: 8 sentences, 106 words, 9 distinct facts cited, longest quoted line 3 plies

**After (EN)** — Not precise: this lets your opponent checkmate you.
- `WHY` What Kxh2 does: takes your opponent's bishop on h2, and gets out of check. This lets your opponent mate: 20... Nxf1+ 21. Kg1 Qh2#. Result: checkmate in 2 moves.
- `OPPONENT` Your opponent's strongest answer is 20... Nxf1+: a fork: your opponent's knight on f1 attacks your king on h2 and your bishop on d2.
- `BETTER` Qxg3 was better: a fork: your queen on g3 attacks your opponent's bishop on h2 and your opponent's queen on c7. It keeps 7% winning chances; your move left 0%.
- `PLAN` After 20... Nxf1+, your best next step is 21. Kh1: saves your bishop on d2, which was loose.
- `THINK` Before you take something, ask: why did my opponent leave it? What happens after I take? Here, after Kxh2, that check finds 20... Nxf1+.
- line `PUNISHMENT` «Show the punishment»: 4 steps on the board — End of the line: you are 2 points down.
- line `BEST` «Best line»: 12 steps on the board
- size: 11 sentences, 140 words, 13 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — غير دقيقة: هذه النقلة تسمح لـخصمك بكش مات: 20... Nxf1+ 21. Kg1 Qh2#.
- `WHY` هذه النقلة تسمح لـخصمك بكش مات: 20... Nxf1+ 21. Kg1 Qh2#. النتيجة: كش مات في نقلتين.
- `OPPONENT` أقوى رد لـخصمك هو 20... Nxf1+: شوكة: حصان خصمك على f1 يهاجم ملكك على h2 وفيلك على d2.
- `BETTER` كانت Qxg3 أفضل: شوكة: وزيرك على g3 يهاجم فيل خصمك على h2 ووزير خصمك على c7. تُبقي فرص الفوز 7%، والنقلة الملعوبة تركت 0%.
- `THINK` قبل أن تأخذ شيئاً اسأل: لماذا تركه؟ وماذا يحدث بعد أن آخذ؟
- line `PUNISHMENT` «أرني العقاب»: 4 steps on the board — نهاية الخط: الخسارة نقطتين.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 8 sentences, 87 words, 9 distinct facts cited, longest quoted line 3 plies

**After (AR)** — غير دقيقة: هذه النقلة تسمح لخصمك بكش مات عليك.
- `WHY` ما تفعله Kxh2: يأخذ فيل خصمك على h2، ويخرج من الكش. هذه النقلة تسمح لـخصمك بكش مات: 20... Nxf1+ 21. Kg1 Qh2#. النتيجة: كش مات في نقلتين.
- `OPPONENT` أقوى رد لـخصمك هو 20... Nxf1+: شوكة: حصان خصمك على f1 يهاجم ملكك على h2 وفيلك على d2.
- `BETTER` كانت Qxg3 أفضل: شوكة: وزيرك على g3 يهاجم فيل خصمك على h2 ووزير خصمك على c7. تُبقي فرص الفوز 7%، والنقلة الملعوبة تركت 0%.
- `PLAN` بعد 20... Nxf1+، أفضل خطوة تالية لك هي 21. Kh1: ينقذ فيلك على d2 الذي كان مهدداً.
- `THINK` قبل أن تأخذ شيئاً اسأل: لماذا تركه؟ وماذا يحدث بعد أن آخذ؟ وهنا، بعد Kxh2، كان هذا الفحص سيجد 20... Nxf1+.
- line `PUNISHMENT` «أرني العقاب»: 4 steps on the board — نهاية الخط: الخسارة نقطتين.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 11 sentences, 118 words, 13 distinct facts cited, longest quoted line 3 plies

### MISTAKE — `legal/8` g6 (Ali's own move)

**Before (EN)** — Mistake: Nc6 was better: adds a defender to your pawn on e5.
- `WHY` You lose 1 point of material here. The engine's line begins 5. Nxe5 dxe5 6. Qxg4 Nc6 … The tactical cause is unverified. Your winning chances went from 46% to 27%.
- `OPPONENT` Your opponent's strongest answer is 5. Nxe5: opens a discovered attack on your bishop on g4.
- `BETTER` Nc6 was better: adds a defender to your pawn on e5. It keeps 46% winning chances; your move left 27%.
- `THINK` In quiet positions, pick 2–3 candidate moves and compare what each one leaves undefended.
- line `PUNISHMENT` «Show the punishment»: 12 steps on the board — End of the line: you are 1 point down.
- line `BEST` «Best line»: 12 steps on the board
- size: 10 sentences, 99 words, 10 distinct facts cited, longest quoted line 4 plies

**After (EN)** — Mistake: you lose 1 point and your winning chances drop from 46% to 27%.
- `WHY` You lose 1 point of material here. The engine's line begins 5. Nxe5 dxe5 6. Qxg4 … The tactical cause is unverified: no single trick explains it, so step through the line on the board. Your winning chances went from 46% to 27%.
- `OPPONENT` Your opponent's strongest answer is 5. Nxe5: opens a discovered attack on your bishop on g4.
- `BETTER` Nc6 was better: adds a defender to your pawn on e5. It keeps 46% winning chances; your move left 27%.
- `PLAN` After 5. Nxe5, your best next step is 5... dxe5: takes your opponent's knight on e5 for free. A natural plan for you from here: finish development: 3 knights and bishops are still on their first squares.
- `THINK` In quiet positions, pick 2–3 candidate moves and compare what each one leaves undefended. Here the two moves to compare were g6 and 4... Nc6.
- line `PUNISHMENT` «Show the punishment»: 12 steps on the board — End of the line: you are 1 point down.
- line `BEST` «Best line»: 12 steps on the board
- size: 13 sentences, 161 words, 15 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — خطأ: كانت Nc6 أفضل: يضيف حماية لـبيدقك على e5.
- `WHY` تخسر هنا نقطة واحدة من القطع. يبدأ خط المحرّك هكذا: 5. Nxe5 dxe5 6. Qxg4 Nc6 … سبب الخطأ التكتيكي غير مؤكّد. انخفضت فرص الفوز من 46% إلى 27%.
- `OPPONENT` أقوى رد لـخصمك هو 5. Nxe5: يفتح هجوماً مكشوفاً على فيلك على g4.
- `BETTER` كانت Nc6 أفضل: يضيف حماية لـبيدقك على e5. تُبقي فرص الفوز 46%، والنقلة الملعوبة تركت 27%.
- `THINK` في المواقف الهادئة اختر 2–3 نقلات مرشحة وقارن ماذا تترك كل منها بلا حماية.
- line `PUNISHMENT` «أرني العقاب»: 12 steps on the board — نهاية الخط: الخسارة نقطة واحدة.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 10 sentences, 83 words, 10 distinct facts cited, longest quoted line 4 plies

**After (AR)** — خطأ: تخسر نقطة واحدة وتنخفض فرص فوزك من 46% إلى 27%.
- `WHY` تخسر هنا نقطة واحدة من القطع. يبدأ خط المحرّك هكذا: 5. Nxe5 dxe5 6. Qxg4 … سبب الخطأ التكتيكي غير مؤكّد: لا توجد ضربة واحدة تشرحه، فتابع الخط نقلة نقلة على الرقعة. انخفضت فرص الفوز من 46% إلى 27%.
- `OPPONENT` أقوى رد لـخصمك هو 5. Nxe5: يفتح هجوماً مكشوفاً على فيلك على g4.
- `BETTER` كانت Nc6 أفضل: يضيف حماية لـبيدقك على e5. تُبقي فرص الفوز 46%، والنقلة الملعوبة تركت 27%.
- `PLAN` بعد 5. Nxe5، أفضل خطوة تالية لك هي 5... dxe5: يأخذ حصان خصمك على e5 بلا مقابل. خطة طبيعية لك من هنا: إكمال التطوير: ما زالت 3 من الأحصنة والأفيال في مربعاتها الأولى.
- `THINK` في المواقف الهادئة اختر 2–3 نقلات مرشحة وقارن ماذا تترك كل منها بلا حماية. وهنا كان عليك أن تقارن بين g6 و4... Nc6.
- line `PUNISHMENT` «أرني العقاب»: 12 steps on the board — نهاية الخط: الخسارة نقطة واحدة.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 13 sentences, 137 words, 15 distinct facts cited, longest quoted line 3 plies

### MISS — `P02-hangingPiece/band-miss` Nxa4 (Ali's own move)

**Before (EN)** — Missed chance: Your opponent's bishop on c5 was free: 26... Rxc5 27. Rxd8 Rxd8 28. Rxb6 Rxc3 wins 3 points.
- `WHY` Your opponent's bishop on c5 was free: 26... Rxc5 27. Rxd8 Rxd8 28. Rxb6 Rxc3 wins 3 points.
- `OPPONENT` Your opponent's strongest answer is 27. Bd4+: check to the king.
- `BETTER` Rxc5 was better: takes your opponent's bishop on c5 for free. It keeps 91% winning chances; your move left 48%.
- `THINK` Every move, look first at checks, captures and threats — for you.
- line `BEST` «Best line»: 12 steps on the board
- size: 6 sentences, 81 words, 7 distinct facts cited, longest quoted line 5 plies

**After (EN)** — Missed chance: you could have won 3 points with 26... Rxc5.
- `WHY` What Nxa4 does: takes your opponent's pawn on a4. Your opponent's bishop on c5 was free: 26... Rxc5 27. Rxd8 Rxd8 … wins 3 points.
- `OPPONENT` Your opponent's strongest answer is 27. Bd4+: gives check.
- `BETTER` Rxc5 was better: takes your opponent's bishop on c5 for free. It keeps 91% winning chances; your move left 48%.
- `PLAN` After 27. Bd4+, your best next step is 27... Kf8: gets out of check. A natural plan for you from here: push the passed pawn on a6.
- `THINK` Every move, look first at checks, captures and threats — for you. Here that look finds 26... Rxc5.
- line `BEST` «Best line»: 12 steps on the board
- size: 10 sentences, 107 words, 13 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — فرصة ضائعة: كان فيل خصمك على c5 متاحاً بلا مقابل: 26... Rxc5 27. Rxd8 Rxd8 28. Rxb6 Rxc3 تكسب 3 نقاط.
- `WHY` كان فيل خصمك على c5 متاحاً بلا مقابل: 26... Rxc5 27. Rxd8 Rxd8 28. Rxb6 Rxc3 تكسب 3 نقاط.
- `OPPONENT` أقوى رد لـخصمك هو 27. Bd4+: كش للملك.
- `BETTER` كانت Rxc5 أفضل: يأخذ فيل خصمك على c5 بلا مقابل. تُبقي فرص الفوز 91%، والنقلة الملعوبة تركت 48%.
- `THINK` في كل نقلة انظر أولاً إلى الكش والأخذ والتهديد — لصالحك.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 6 sentences, 77 words, 7 distinct facts cited, longest quoted line 5 plies

**After (AR)** — فرصة ضائعة: كان بإمكانك أن تكسب 3 نقاط بـ26... Rxc5.
- `WHY` ما تفعله Nxa4: يأخذ بيدق خصمك على a4. كان فيل خصمك على c5 متاحاً بلا مقابل: 26... Rxc5 27. Rxd8 Rxd8 … تكسب 3 نقاط.
- `OPPONENT` أقوى رد لـخصمك هو 27. Bd4+: يعطي كش للملك.
- `BETTER` كانت Rxc5 أفضل: يأخذ فيل خصمك على c5 بلا مقابل. تُبقي فرص الفوز 91%، والنقلة الملعوبة تركت 48%.
- `PLAN` بعد 27. Bd4+، أفضل خطوة تالية لك هي 27... Kf8: يخرج من الكش. خطة طبيعية لك من هنا: دفع البيدق الحر على a6.
- `THINK` في كل نقلة انظر أولاً إلى الكش والأخذ والتهديد — لصالحك. وهنا كانت هذه النظرة ستجد 26... Rxc5.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 10 sentences, 100 words, 13 distinct facts cited, longest quoted line 3 plies

### BLUNDER — `P01-hangingPiece/setup` Rxg7 (Ali's own move)

**Before (EN)** — Blunder: Your opponent was already threatening 47... Qxc3+ 48. Rb2 Qxb2#, and Rxg7 did nothing about it.
- `WHY` Your opponent was already threatening 47... Qxc3+ 48. Rb2 Qxb2#, and Rxg7 did nothing about it. Your queen on c3 is not defended enough. Result: you lose 997 points.
- `BETTER` Rc1 was better: adds a defender to your queen on c3. It also stops the threat Qxc3+. It keeps 93% winning chances; your move left 0%.
- `THINK` Before you move, ask: what does my opponent want after that last move?
- line `PUNISHMENT` «Show the punishment»: 2 steps on the board — End of the line: you are 6 points down.
- line `BEST` «Best line»: 12 steps on the board
- size: 9 sentences, 94 words, 8 distinct facts cited, longest quoted line 3 plies

**After (EN)** — Blunder: your opponent's threat still works and ends in checkmate.
- `WHY` What Rxg7 does: takes your opponent's bishop on g7, and brings a piece closer to your opponent's king. Your opponent was already threatening 47... Qxc3+ 48. Rb2 Qxb2#, and Rxg7 did nothing about it. Your queen on c3 is not defended enough. Result: checkmate in 1 move.
- `BETTER` Rc1 was better: adds a defender to your queen on c3. It also stops the threat Qxc3+. It keeps 93% winning chances; your move left 0%.
- `THINK` Before you move, ask: what does my opponent want after that last move? Here that question finds 47... Qxc3+: it was on the board before you played Rxg7.
- line `PUNISHMENT` «Show the punishment»: 2 steps on the board — End of the line: you are 6 points down.
- line `BEST` «Best line»: 12 steps on the board
- size: 11 sentences, 118 words, 10 distinct facts cited, longest quoted line 3 plies

**Before (AR)** — خطأ فادح: كان خصمك يهدد بـ47... Qxc3+ 48. Rb2 Qxb2#، وRxg7 لم توقف التهديد.
- `WHY` كان خصمك يهدد بـ47... Qxc3+ 48. Rb2 Qxb2#، وRxg7 لم توقف التهديد. وزيرك على c3 غير محمي بما يكفي. النتيجة: تخسر 997 نقطة.
- `BETTER` كانت Rc1 أفضل: يضيف حماية لـوزيرك على c3. وهي توقف التهديد Qxc3+ أيضاً. تُبقي فرص الفوز 93%، والنقلة الملعوبة تركت 0%.
- `THINK` قبل أن تتحرك اسأل: ماذا يريد خصمك بعد نقلته الأخيرة؟
- line `PUNISHMENT` «أرني العقاب»: 2 steps on the board — نهاية الخط: الخسارة 6 نقاط.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 9 sentences, 73 words, 8 distinct facts cited, longest quoted line 2 plies

**After (AR)** — خطأ فادح: تهديد خصمك ما زال قائماً وينتهي بكش مات عليك.
- `WHY` ما تفعله Rxg7: يأخذ فيل خصمك على g7، ويقرّب قطعة من ملك خصمك. كان خصمك يهدد بـ47... Qxc3+ 48. Rb2 Qxb2#، وRxg7 لم توقف التهديد. وزيرك على c3 غير محمي بما يكفي. النتيجة: كش مات في نقلة واحدة.
- `BETTER` كانت Rc1 أفضل: يضيف حماية لـوزيرك على c3. وهي توقف التهديد Qxc3+ أيضاً. تُبقي فرص الفوز 93%، والنقلة الملعوبة تركت 0%.
- `THINK` قبل أن تتحرك اسأل: ماذا يريد خصمك بعد نقلته الأخيرة؟ وهنا كان هذا السؤال سيكشف 47... Qxc3+ قبل أن تلعب Rxg7.
- line `PUNISHMENT` «أرني العقاب»: 2 steps on the board — نهاية الخط: الخسارة 6 نقاط.
- line `BEST` «الخط الأفضل»: 12 steps on the board
- size: 11 sentences, 94 words, 10 distinct facts cited, longest quoted line 2 plies


## 2. What changed

### The template coach in layers (`core/coach/coachmode/MoveExplainer.kt`)
(a) **Verdict line leads with the concrete gain or loss** (the card headline, also the Majlis card text):
- errors: "Blunder: you lose your queen on h4 for nothing (9 points)." · "…this lets your opponent checkmate you." ·
  "…your opponent's threat still works and ends in checkmate." · "Mistake: you lose 1 point and your winning chances drop
  from 46% to 27%." · "Missed chance: you could have won 3 points with 26... Rxc5." · for his opponent's error the same
  from Ali's side ("this lets you checkmate your opponent", "your opponent loses …").
- good moves: "Brilliant! You give up your queen on b8 (9 points) and the line ends in checkmate." · "Great move: you
  give checkmate in 2 moves." / "…the only move that keeps your winning chances at A%; the next best drops to B%." ·
  "Good move: you keep 53% winning chances; 3. d4 kept 56%." Without a number, the old head + the move's idea.
(b) **Full explanation**, rows (each sentence cites its facts; the claim verifier passes 100 % on the golden set):
- `WHY`: **what the move itself does** first (plain verified facts only for errors: captures, check, development…; no
  "fork"/"loose piece" claims for a move the engine refutes, and no "for free"), then what it allowed or missed with the
  named motif, the mechanism and the result.
- `OPPONENT`: the opponent's threat or best answer and what it does — now for good moves too.
- `BETTER`: the better move and its idea, win chances kept; for EXCELLENT/GOOD "the difference is small: A% against B%".
- `PLAN` (**new row**, label «الخطة» / "Plan"): the mover's best next step in the engine's line after the reply, then one
  natural plan per side from verified features (`Understanding.plans`: passed pawn, isolated pawn, development, king
  safety — "by castling" only with castling rights, attack on an uncastled king, opposite-side castling); the same
  development plan for both sides is said once. No slow plans when the position is decided (≥ 97 % / ≤ 3 %) or mate is next.
- `THINK`: the habit question as before, plus **the same habit pointed at this move**: "Here that question finds
  47... Qxc3+: it was on the board before you played Rxg7." · "Here, after Kxh2, that check finds 20... Nxf1+." ·
  "Here that look finds 26... Rxc5." · "Here the two moves to compare were g6 and 4... Nc6." · for good tactical moves
  "Here that habit finds Ne7+" (and "…for your opponent: look for such moves against you too").
(c) **Lines as stepped moves**: `QUOTED_PLIES` = 3 (was 4; text quotes at most 3 plies then "…", the full line is a
`ShownLine` the board plays), and every step without a capture/check/mate caption now gets one from verified findings
("brings your knight on f3 into play", "adds a defender to your pawn on e5", "attacks … with a cheaper piece").

Fixes: a threat or tactic whose line ends in checkmate but has no stored mate distance is said as mate, never "997
points" (also in `TemplateCoach`); "Your opponent gave up their queen on b8" (was "your opponent's queen" twice);
"gives check" (was "check to the king"); "your opponent's king" instead of "the enemy king" when the colour is known;
no "…." after a cut line.

### Surfaces
- Review coach mode, free exploration, Majlis card: same explainer, so they get the layers. `CoachModeCards` maps the
  new `RowKind.PLAN` (label + neutral pill colour); `MajlisLogic.withoutVerdictPrefix` capitalises the text after the
  verdict word. New string `cm_row_plan` in EN and AR (parity checked for every `strings*.xml`).
- **Nadeem sheet without a key** (`TemplateChat.whyMove`): the whole layered explanation (`MoveExplanation.plainText`:
  verdict, then «ليش / خصمك / الأفضل / الخطة / التفكير» paragraphs, then "step through the lines on the board"), with the
  lines attached as engine-backed `CheckedLine`s for the mini board. Old `TemplateCoach.move` stays only as fallback.
- Lessons: the wrong-try text is the WHY row (wave21's `LessonLab`, not changed), so it now starts with what the try
  does, then why it fails. Showing the other rows there is wave21's call.

### With a key (`CoachToolbox`, `CoachPrompts` → `coach-3`)
- `explain_move` (new optional `student_plays`, default White as R16) and `get_key_moments` return `coach_explanation`
  (verdict_line, why, opponent, better, plan, think), `lines_on_board` and `follow_up_ideas`. Its lines are added to the
  evidence ledger, its win chances as percents and other numbers as material, so the grounding guard accepts them and
  still removes anything else. The grounding guard itself is unchanged.
- Prompt: no more "2–5 sentences" for move explanations; a section "Explaining a move" asks for the six layers in order
  (6–10 short sentences, built only on the verified layers, skip a missing layer rather than guess), at most 3 moves in a
  row as text with the rest stepped on the board, and ends by inviting a follow-up from `follow_up_ideas`.

## 3. Tests
New: `CoachDepthTest` (6) — every class (golden), both colours, EN/MSA/IQ: verdict line + ≥ 3 grounded sentences, ≥ 3
layers unless the game is over, a THINK row, errors' verdict says a number or mate; second person both colours (no
"White/Black", no «الأبيض/الأسود», no «الخصم », Ali's loss never said as the opponent's and the reverse, no he/him/his in
THINK); **no quoted run longer than 3 plies** over every golden move (puzzle setups, solutions, decoys, band moves, both games) × both colours × 3 languages, in the card, the
chat text and `TemplateCoach.move`; step captions; Nadeem sheet without a key gives the layers + lines; the LLM tool
returns the layers and the prompt asks for them. `CoachDepthAuditTest` (1) writes the audit. Updated: `WhyWordingTest`
(3-ply quote, loss in the verdict line, WHY now starts with what the move does), `TemplateCoachTest` (no-break spaces
compared as spaces), `MajlisLogicTest` (+1 assertion). The golden test (`GoldenCoachModeTest`: 0 unsupported claims,
every dialog reaches DONE, the six game expectations) passes unchanged.

Full offline JDK 17 run on the committed code: `./gradlew --no-daemon --offline test :app:assembleDebug --rerun-tasks`
→ **EXIT 0**, BUILD SUCCESSFUL in 3m 34s, 359 tasks executed, **219 result XMLs, 1561 tests, 0 failures, 0 errors,
6 skipped**; `app-debug.apk` built (51 MB). Log: `C:\projects\shah-wt\wave22-test.log`.

## 4. Not verified / limits
- **Not seen on a device or emulator** (chesskey16k is wave20's and NOTES-wave20.md is not committed). The card is
  longer now (5 rows at "Explain more"); I did not check how it scrolls or wraps in Arabic, large font or the Majlis card
  size, nor how the Nadeem sheet renders the paragraphs and attached lines.
- **LLM path not run against a real model**; only the tool payload and prompt text are tested. Whether a model follows
  the layer order and the 3-move rule is unmeasured; the guard still filters numbers and illegal moves only.
- **None of Ali's own games** are in the audit (no fixture; `private/` not opened). Golden puzzles and two classic games only.
- Plans are INTERPRETATION from static features (said as "a natural plan"), not engine-verified plans; the "next step"
  sentence is engine-verified. Thresholds for "decided" (97 % / 3 %) are my choice.
- The 3-ply quote limit is my reading of "no long quoted SAN"; a whole mate-in-2 (3 plies) still reads in text.
- The good-move habit for quiet moves stays generic ("what is my worst piece…"); quiet errors without a named cause keep
  an honest "the tactical cause is unverified" sentence (now with "step through the line on the board").
- `explain_move` on a bare FEN treats White as the student unless the model passes `student_plays`.
- Lessons only show the WHY row (wave21's file). The Iraqi variants of the new sentences are mostly MSA or my own Iraqi
  wording (R14: not a goal); the new Arabic is MSA written by me and not reread by a native speaker.
- Free exploration's first move of a variation still has no "position before the opponent's move" (unchanged).
