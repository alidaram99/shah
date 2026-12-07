# NOTES: wave13 — v0.3 gaps (branch wave13/v03-gaps)

Off `main` @ 0cde117. Not merged, not pushed, not released. Charter items: R1 (offline coach), R6 (10 classes), R8 (no
limits), R9, R11 (design bar), R12 (no Chess.com link-out). No local paths and no secrets in this file; screenshots and
the test log live outside the repo.

**No Gradle, manifest or Room schema change.** Two small public additions in `:core:designsystem` (no behaviour change
for old callers): `ShahModalBottomSheet(containerColor = …)` and an `autoMirror` flag on the filled-icon helper (used by
`ShahIcons.Play`). One new intent in `:core:coach` (`Intent.POSITION`).

## 1. Audit (before building)

| Roadmap item | State on main 0cde117 | Matches design-majlis? |
|---|---|---|
| P0 #4 Report | **No Report screen / route.** A game row opened the Review straight on its *Summary* tab: coach card, two accuracies, graph, key-moment rows, and a "Move types" card that showed only the 4 error rows (the 10 rows were one tap away, no tap-to-example), no phases table, no key-moment boards, no "from the start / from the decisive moment" pair. | Partly (content exists, shape does not) |
| P0 #7 Nadeem sheet | The centre button navigated to a **full-screen chat route** (no sheet, no handle, no context line, no chips after the first message). The no-key coach answered games / openings / "why this move", but **"Explain this position" with a position attached got the generic "I can answer this better with an AI key…" offer**, and that text told him to use an attach "(+)" button that does not exist. | No |
| P0 #8 First open | Language → username (auto-advanced 0.6 s after a match, so a mistyped name silently started syncing a stranger) → source chooser (chesskey file / Chess.com / background switch) → progress → result. Stepper = 3 unlabelled dots, none on the language step. No Nadeem, no "Is this you?", no live first-game analysis. | No |
| Leftover: "chesskey bundle" | Onboarding, Settings import row, Games empty state, Library import rows said "chesskey". | — |
| Leftover: Arabic play arrow | `ShahIcons.Play` was not auto-mirrored. | — |

## 2. What changed

1. **Report screen** (`feature/report`, route `report/{gameId}`, no bottom nav). A game opened from the home, the games
   list, My games, the Play result, memory patterns and `shah://game/<id>` (no ply) now opens the Report; anything with a
   ply (a moment, a SAN chip, the graph) still opens the Review at that move. Content, top to bottom: Nadeem's summary
   (accuracy, then the decisive moment from a verified fact, shortened like the home line), the eval graph with the key
   moments and an Opening / Middlegame / Endgame strip under it, both accuracies, **the 10-class table** (all ten rows,
   both sides; a row with moves opens the Review at its first example, his first else the opponent's; 48 dp rows,
   content description per row), a per-phase badge table, key-moment cards (board with the badge on the square, class,
   move, reason), and two buttons: «From the start» (Review at ply 0) and «Start at the decisive moment» (his first
   own error, else the first moment). States: loading skeleton, not found, no moves, unreadable PGN, not analysed
   (table hidden, honest banner), chesskey-only labels (caption kept).
   Pure model `ReportModel` (counts per class and side, first examples, moment cap 10 with his errors first, phases via
   the engine's `Phases.of`, phase badge = class of the side's **mean win-chance loss** in that phase against
   `Thresholds`, all-book = book). 7 unit tests.
2. **Nadeem is a sheet** (`navigation/CoachSheet.kt`). The centre button and every «Ask Nadeem» (Review, moment trainer,
   Learn / Openings / Me hubs) open an 80 % `ShahModalBottomSheet` over the current screen; the screen below stays. Header:
   handle, Nadeem's avatar, name, what he is looking at («Looking at: your game · move 5» / a position / the tab), New chat,
   Close. Suggestion chips stay above the input after every answer. The same request re-opens the same conversation, a new
   thing to look at starts a new one. Leaving for the board / a game / puzzles / AI settings closes the sheet first. Old
   coach routes (`shah://coach?fen=…`) are trampolines that open the sheet over the previous screen (verified from a cold
   start). The keyboard lifts the sheet (verified). The sheet container is `bg` so the bubbles show in dark.
   **Offline:** a new `Intent.POSITION` ("Explain this position" / «اشرح هذا الموقف») gives, with no key: the engine's
   verdict, its best move, a verified line (mini board with the arrow, "Checked by the engine") and the pieces that can
   be taken right now (board-verified); depth 14, 2 lines. Checkmate / stalemate are said without any engine. No engine
   = the old key offer. The "(+)" attach text was replaced. 7 unit tests (`PositionChatTest`).
3. **First open.** Labelled stepper (Language · Your account · First game, done = success colour) on all three steps;
   Nadeem introduces himself on the account step; after a match the card asks **«Is this you?»** (rating, games, country)
   with «Yes, that's me» / «No» (No forgets the saved name through `unlink()`); Yes goes straight to the first sync (no
   source chooser) with Nadeem on the progress screen; «Browse without an account» leaves onboarding. The result button is
   «Start». The Settings-mode import/link screens are unchanged (chooser stays there). Machine tests +3.
4. **Leftovers.** "chesskey bundle" → "Backup file" in onboarding, Settings, Games empty state and Library rows
   (provenance labels such as "Move classifications from chesskey" are true statements about where a label came from, so
   they stay). `ShahIcons.Play` auto-mirrors: the Arabic "Play at ~1000" arrow now points left (checked on the device).

## 3. Seen on the emulator (AVD chesskey16k, debug build, airplane mode on)

AR + EN, light + dark: Report (top, middle, bottom), Nadeem sheet from the home, onboarding welcome / account / "Is this
you?" (EN dark, AR dark, EN light, AR light), Play hub arrow (AR + EN), Review from the Report, row tap → Review at the
blunder with the dialog, sheet over Review, deep link, offline answers (no key, airplane mode). `logcat -b crash` was not
read at the very end, see below.

## 4. NOT done / NOT verified / remaining defects

- **Report numbers are not calibrated against Chess.com.** The BUILD-LIST "done when" (20 of Ali's games within PO's
  tolerance) is the v0.6 calibration job, not this wave. «Plays like ~760 (±80)» is **not built** (no model behind it).
  Phase badges and the strip are mine (mean loss against the judgment thresholds; phases from `Phases.of`), not
  Chess.com's. The design's story chapters (collapse / resistance) are not built, only the three phases.
- The Review still has its old **Summary tab** next to Moves (duplicate of the Report). The Review dock redesign is not
  part of this wave; arrival from the Report always lands on Moves.
- Sheet: no mic / voice input, no "All conversations" list, context only for home moment, Review game+ply, moment
  trainer, a position and the tab name (lesson step / explorer node / opponent do not exist yet). Offline answers exist
  for games, studying, openings, a move, and now a position; anything else still gets the generic offer.
  The position answer took ~25 s at depth 18 on the x86 emulator, so it was cut to depth 14; **not re-timed on a phone**.
- First open: **no live first-game analysis on the board**; step 3 is the sync progress and the result («games queued for
  analysis»). The chesskey / backup file import is no longer offered inside first open (still in Settings and the
  home's «Add games»). The «Is this you?» avatar is an initial (no Chess.com photo, no image loading). The real
  PubAPI «Found» path could not be run on the emulator (no internet from it); the card was seen with a **temporary forced
  result** (hook removed before commit, `git grep TEMP-WAVE13` is empty) and the machine is unit-tested.
- Not shot: font scale 1.6 of the Report / sheet / onboarding, landscape, TalkBack, tablet widths, empty "all zero" Report.
- Iraqi: `TemplateCoach.positionAnswer` and the new `attachHint` have Iraqi variants written by me. **Ali has not read
  them.** All new Arabic UI text is MSA.
- The DS calls the purple class «Missed win» / «فرصة ضائعة»; the render says «Missed chance». Unchanged DS name.
- Summary card has no «Nadeem · Summary» caption line (the avatar marks it).

## 5. Verification

Full offline JDK 17 `test :app:assembleDebug --rerun-tasks` on the code commit (only this file was added after it):
**BUILD SUCCESSFUL, exit 0**, 359 tasks executed, **191 result XML (all fresh), 1351 test cases, 0 failures, 0 errors,
6 skipped**. New or changed tests: `ReportModelTest` (7), `PositionChatTest` (7, `:core:coach`), `OnboardingMachineTest` (+3),
`ShellRoutesTest` (game link without ply is the report). EN / AR string counts are equal: app 1341 / 1341, designsystem
122 / 122, update 32 / 32 (script over string / plurals / string-array minus `translatable=false`). No Gradle, manifest or
Room schema file differs from main; `git grep` finds no local path and no `TEMP-WAVE13`.
Earlier failures on this branch, all fixed before the run above: `MoveQuality` is in the package `core.designsystem`, not
`board` (compile error in the first Report build); a nonsense test I wrote for the moment cap (removed, replaced by a real one).

**Observed, not fixed:** after a cold start through a `shah://coach?fen=…` link the **first tap on a chip was ignored**
twice (the second tap worked; not reproduced when the sheet is opened with the centre button). Probably the trampoline
route popping while the sheet appears; worth a look on a phone. The emulator ran the engine at about 10 s for the position
answer at depth 14 (about 25 s at depth 18); a phone will be faster, but it was not measured there.

**State left on the AVD:** English, font scale 1.0, system night mode on, Shah Appearance Dark, airplane mode on, debug app
data restored from the backup taken at the start (the first-open runs used `pm clear`). The release build `io.miro.shah` was
not touched.
