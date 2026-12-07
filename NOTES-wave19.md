# wave19/v04-blockers: R15 in Review, Nadeem's colour, shorter "why", whose better move

Off `main` @ 7f4ca4f, worktree `C:\projects\shah-wt\wave19`. Not merged, not pushed, not tagged, not released.
No Gradle, manifest, Room schema or course content change.

## 1. R15: either colour in Review and coach mode
- A piece of the side **not** to move can be moved (tap or drag). The turn is passed, the card says whose
  («لُعبت خارج الدور: تخطّينا دورك / دور خصمك»), and the line goes on for both colours.
- `anyColourMoves`, `anyColourProvider` and `anyColourMove` now live in `feature/AnyColourMoves.kt`, used by the
  lesson board and Review.
- `VariationJudge` cuts the line before every passed turn and judges each legal part with the game analyzer. The
  passed position is searched too, so the move gets its eval, class badge, explanation and arrows.
- No pass out of check: then only the side in check moves.
- While the coach's "find a better move", its follow-up question or **Try the best move** waits, the other colour's
  piece opens a free try. The asked side's move still answers, as before.
- The move strip numbers each move from its own position. The note sent to Nadeem writes the line part by part and
  says where a turn was passed.
- Found on the emulator and fixed: a try made during a question starts *before* the move on screen, but the bar said
  «خطك بعد 4. Nxe5». It now says «بعد 3... Nd4». "Back to the game" returns to the same move as before.

## 2. Nadeem from a lesson knows the colour
`LessonScreen.askNadeem` passes the lesson orientation; `lessonAttachment` sets `CoachAttachment.studentSide`. The
no-key chat also uses it when a move is named in the question (`TemplateChat.whyMove`).

## 3. Shorter engine "why" (core/coach)
- The result comes first, in words, and says who it is for ("You lose 3 points of material here." / «تخسر هنا 3 نقاط
  من القطع.»), then at most **4 plies** of the line and "…". A named idea that appears only after those plies is left out.
- With no proven cause: material (or "the position gets worse"), the start of the line, then "cause unverified".
- Fixed on the way: without a proven cause the loss was counted from *after* the played move, ignoring what it took
  (4. Bxf7+ on the emulator said 4 points; counted from before the move it says 1).
- No-break spaces keep a move number and the "…" with their move when Arabic wraps.
- `LessonWhy.sayWhoGains` (a text patch for the old "The line gains N points") is removed with its test.

## 4. R16: whose better move
After the opponent's error: «كانت Bc5 أفضل لخصمك: …» / "Bc5 was your opponent's better move: …". The same for the
"Even stronger…" row, `TemplateCoach.move` and the engine's "best move was" line.

## Checks
- Offline JDK 17 `test :app:assembleDebug --rerun-tasks` on `9cd4e9f` (only this file added after it): **exit 0, 215
  result XMLs, 1547 cases, 0 failures, 0 errors, 6 skipped** (main: 1525). Log: `C:\projects\shah-wt\wave19-test.log`.
- The forced run failed twice with a Windows lock on `core/engine ... classes.jar` after incremental builds in the
  same daemon. Each time it passed after stopping the one daemon that had built wave19. No `gradlew --stop`.
- New tests: `WhyWordingTest` (6, items 3 and 4), `ReviewExploreTest` (+5: passed line judged for both colours, no
  pass in check, coach question, follow-up, retry), `LessonNadeemTest` (1, item 2).
- Emulator: AVD `wave17` (emulator-5570, headless; started and stopped by me), Arabic, dark, debug APK with
  `-Pshah.engine.emulator=true`, the two games wave17 imported. Crash buffer empty. App locale restored to unset.
  The debug app on that AVD now holds this wave's emulator build.
- Screenshots in `C:\projects\shah-wt\wave19-shots`:
  01 whose better move · 02 Black queen **dragged** on White's turn (badge, eval, arrows) · 03 its card · 04–05 the
  line goes on by **tapping**, second passed turn · 06–07 coach question waiting, Black piece selected ·
  08–09 the other colour dragged during the question (after the title fix) · 10 the short "why" in Arabic.

## Not verified
- On a device: item 2 (a lesson was not opened); item 3 in the lesson player and its named-tactic and mate wording
  (only the no-proven-cause text was seen, in Review); the follow-up question and **Try the best move** with the other
  colour; the check case; promotion on a passed turn; typed move entry; English; light theme; large font; TalkBack;
  a real phone.
- The coach's "tap the piece" question (ASK) stays tap-only, so no move can be made until it is answered, revealed or
  skipped. It waits for a tap, not a move; I did not change it.
- In the Majlis home card itself nothing changed; the board here is Review's.
- The first move after a passed turn has no "position before the opponent's move", so MISS is less likely there
  (as for the first move of any variation).
- A passed turn is hypothetical: the class and explanation judge the move as if it were that side's turn.
- The new Arabic is MSA written by me, not reread by anyone. The Iraqi option gets MSA for the new line sentences.
- `positionAnswer` in the Nadeem chat still quotes a whole "likely continuation"; it is not the "why" and was left.
