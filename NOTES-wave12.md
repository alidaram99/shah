# NOTES: wave12 — gaps left by wave11 (branch wave12/hub-gaps)

Off `main` @ deb0414. Not merged, not pushed, not released. Requirements touched: R1 (offline coach), R8 (no limits),
R9, R11 (empty / loading / error states), R12. No local paths, no secrets in this file; the screenshots folder is
outside the repo.

**No Gradle, manifest or Room schema change.** One public data class and one field were added to the coach ports
(`OpeningStat`, `PlayerProfile.openings`, defaults keep every old caller compiling).

## What changed

1. **Openings hub: «Ask Nadeem» is back, with an opening-aware offline answer.**
   The chip sits under Nadeem's line and asks "How can I play <opening> <as White/Black> better?" about the opening
   his line is about (hardest, else most played). It is shown only when there is an opening to ask about.
   - **No AI key:** `TemplateChat` now has an opening intent. It matches an opening from *his own record* named in the
     question (full name, then the family before ":", then the family minus its generic last word, e.g. "Caro-Kann");
     colour words (white/black, بالأبيض/بالأسود) pick between the two colours. The answer gives his games and
     win/draw/loss with the score, then reads his stored analysed games of that opening: how many had a key mistake
     (blunder / mistake / missed win) in the first 10 moves, and an "Open game" action that goes to the first such
     moment. If none is analysed it says so; if no early mistake it points to the middlegame; an opening he has played
     3+ times with a score under 50 % is called his hardest. A general question about "my openings" gets most played /
     worst / best (3+ games). With no data it says what to add. No key offer, no "Set up key" button for these answers.
   - **With an AI key:** the same prompt goes through the existing coach path; the profile tool now also lists his
     per-opening record (`opening_record`, with `score_pct` registered in the evidence ledger so the grounding guard
     lets the model quote it).
   - A move attached to the question (game + ply, or a position) is still a move question, never an opening one.
   - `DataGameRepository.recent` cap raised 50 → 300 so an opening is found beyond his last 50 games; the AI tool still
     asks for at most 20.
   - Arabic uses proper plurals for wins/draws/losses/games (0/1/2/few/many) and isolates the opening name LTR.
     Iraqi variants exist in `TemplateCoach` as for every coach line and are for Ali to read, **not verified**.
2. **Bottom-nav tab from games opened out of a hub.** `ShellRoutes.tabOf(destination, previous)`: the games list
   (and the filtered one) belongs to the hub below it (Play, Learn or Openings), else to the home (from Me).
   Seen on the device: Openings row → My games (Caro-Kann) keeps «افتتاحيات» highlighted.
3. **Hub strength carries into «play on from here».** `play-from/{fen}?level=N` (optional; absent = the setup's default
   as before, so the home's rematch is unchanged). The Play hub's rematch cards pass the level of the selected chip.
   Seen on the device: chip ~1400 → rematch → setup "Level 6 · About 1400".
4. **Arabic count phrases.** The counts in `me_insight_strength`, `me_accuracy_point`, `me_phase_count`,
   `me_pattern_count`, `me_provenance(_shah)`, `mem_intro_few`, `mem_few_progress_cd`, `mem_entry_few`,
   `mem_mastered_line`, `mem_spark_cd`, `mem_spark_caption`, `mem_repeat_need_more` no longer sit in front of a fixed
   plural noun: the call sites pass ready-made phrases from the plurals that have all six Arabic forms
   (`count_games`, `count_mistakes`, `me_times`, new `me_labels`). English changed to match ("%3$s games" → the phrase).
   `me_opening_record` (Me) is label-first like the hub («فوز 3 · تعادل 0 · خسارة 1», "Won 1 · Drew 0 · Lost 0") — it
   said "1 wins" before. `strings_majlis` had no fixed-plural count left (its counts already use `count_games`).
   Strings: app `values` 1314 / `values-ar` 1314 (was 1311), designsystem 122/122, update 32/32 (script over
   string/plurals/string-array minus translatable=false). Unit tests: `ArabicCountPhrasesTest` (guards every Arabic
   `<string>` against "%N$s + count noun", all six forms on every Arabic plural, expected phrases for
   0/1/2/3/10/11/99/100/103/111), `OpeningChatTest` (14), `ShellRoutesTest` (+2).
5. **Empty / loading / error of Learn, Play, Openings** looked at on the AVD (see below). Fixed:
   - loading skeleton now has Nadeem's avatar + bubble and two cards (was two bare cards);
   - card subtitles were cut mid-sentence with "…" at font 1.6 (e.g. "Nadeem trains…", "Games that ca…"): they wrap now;
   - the four strength chips hid ~1400 off the edge at 1.6: they wrap onto a second line;
   - Openings empty state: the card had the generic "Nadeem trains you from them" text and the Tools list repeated the
     same import: the card has its own short line, the duplicate Import PGN tool is hidden while empty.

## Seen on the emulator (AVD chesskey16k, debug build, fresh data: onboarding skipped, no games)

Empty, loading and error of Play / Learn / Openings in EN dark, AR dark, EN light, AR light, **EN light 1.6 and AR light
1.6** (18 montages `m-*.png` + the 54 single shots in the screenshots folder). Loading and error were forced with a
temporary patch of `HubFrame` that read a flag file (removed before commit; the committed build has no such code, `git
grep hubstate` is empty), because they cannot be reached on demand otherwise. Then, with the earlier test data
restored: Openings populated, Ask Nadeem EN and AR (offline answer shown), games from Openings, Play → rematch at the
chosen level, Me (new count phrases, EN). `logcat -b crash` is empty after the whole session (checked at the end).

Emulator state afterwards: app Appearance = **Dark** (explicit), system night mode yes, English, font 1.0 (as before
wave11 touched it). The 7 PGN rows wave11 edited in the debug database are back (I backed the app data up before
clearing it and restored it).

## NOT done / NOT verified / remaining defects

- Error and loading states are the real composables but with a forced state; a genuine failure of the flow (e.g. a
  database error) was not provoked. The first-emission loading is ~100 ms in practice.
- Opening answer: only "early" (first 10 moves) mistakes are read; no per-opening line suggestions, no explorer data
  (later roadmap v0.5). In the emulator test games (12 plies each) it said "no key mistake in the first 10 moves" for
  Caro-Kann, which is true but thin. The "first 10 moves" pass depends on stored analysis; games with no stored analysis
  say so.
- Opening-name matching is by substring of the names in his own record, so a misspelt name or a name he never played
  gets the overview, not an error. Name-only opening questions typed with the AI key on go to the model, as before.
- AI path with a key was not exercised (no key on the device); only unit-tested through the toolbox profile output
  shape (no test pins `opening_record`).
- Not shot: landscape, TalkBack, other screen sizes, EN dark / AR dark at 1.6, populated hubs at 1.6.
- Play chips at 1.6 wrap to two lines (fine) but the Play-hub strength row is taller than the render's one-line chips.
- Arabic play arrow (▶) in the "العب ضد ~1000" button sits at the start side and points right; not mirrored (media
  icon convention) — left as is.
- Pre-existing, seen and left: onboarding step 2 still says "chesskey bundle" (Settings/import wording; R9 is about
  product model, but Ali may want it renamed); Settings is still the flat list; "Play the engine" card in the hub is
  not tappable on its own (the button below it is).
- All new Arabic is MSA (the Iraqi coach variants are mine, unread by Ali). Opening names stay in English.

## Verification

Full offline JDK17 `test :app:assembleDebug --rerun-tasks` on the code commit before this file's last commit (only
NOTES changed after it): BUILD SUCCESSFUL, exit 0, 359 tasks executed, 187 fresh result XML (counted the way wave11
counted: every debug/release XML), 1317 test cases, 0 failures, 0 errors, 6 skipped. New or changed tests:
`OpeningChatTest` (14), `ArabicCountPhrasesTest` (5), `ShellRoutesTest` (+2: tab of games, play-from level).
Earlier failures on this branch, all fixed before the run above: the first targeted run used a task name that does not
exist for an Android library (`test` → `testDebugUnitTest`); one `OpeningChatTest` case failed because "Caro-Kann"
did not match "Caro-Kann Defense" (stem matching added); a guard test expected one offender that did not exist.
