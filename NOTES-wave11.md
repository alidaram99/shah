# NOTES: wave11 — «المجلس» hubs (branch wave11/majlis-hubs)

Off `main` @ 367633a. Not merged, not released. Requirements: R8 (no limits), R9 (no chesskey UI), R11 (design bar),
R12 (no Chess.com link-out). Roadmap: v0.3 hub richness (STATUS 04:20 "wave11"). This file names no local paths; the
screenshots folder is outside the repo.

## What changed

**Hubs (Learn · Play · Openings)**, `app/.../feature/majlis/Hubs.kt` (UI) + new `HubsModel.kt` (pure `HubsLogic`,
`HubsViewModel`, `HubsPort` over the home's existing reads). Each hub: large title → Nadeem's contextual line
(`CoachLine` with a kicker) → sections of full-width cards with one purpose each (mini board or icon tile, kicker,
title, meta, subtitle, chevron). Loading = skeletons, error = `ErrorState` with retry, empty = Nadeem line for a new
user + an "Add your games" card. Every card opens a feature that already exists; nothing counts down or caps.

- **Learn** (render `learn-*`): Nadeem line by state (recurring pattern with its game count / moments / still
  analysing / no games) + "Ask Nadeem" (opens the chat with "What should I work on first?"). "From your games": next
  trainable moment with its board (opens that moment in the trainer), the recurring pattern (opens memory pattern
  detail; inline "Puzzles on it"), spaced review (due / review ahead), "Nadeem knows you". "Puzzles": puzzles at your
  level + one-tap theme chips (his pattern/recommended theme first, then fork, pin, hanging piece, skewer, discovered
  attack, mate in 1/2, back rank, endgame — all present in the bundled CC0 set).
- **Play** (render `play-*`): Nadeem line (rematch from the deciding move of his latest analysed game / a fair engine
  level for his Chess.com rapid rating / start). Engine card + 4 strength chips around his rating (`HubsLogic.levelFor`,
  nearest level, ties to the lower) + "Play at ~N" → new route `play-level/{level}` that opens the existing setup with
  that level preselected (applied once per entry, so a later change survives rotation). "Games with a purpose":
  rematch from the deciding moment and one more moment (existing «العب من هنا» flow, his colour), recurring pattern →
  puzzles on it, puzzles at your level. "Your games against the engine": his last 2 Shah engine games → Review.
- **Openings** (render `explorer-*`, only the parts Shah has data for): Nadeem names the hardest opening (≥3 games,
  score < 50 %) or else the most played; As White / As Black lists (max 4 each) with games · Won/Drew/Lost and a
  win/draw/loss bar (text carries the numbers); the hardest row is outlined. Rows open My games filtered by opening +
  colour. Tools: analysis board (start position), Import PGN. Separate line when games exist but carry no opening names.

**D9** («رأيت 0 من 5 مباريات» next to real patterns). Root cause (checked in the emulator database):
`player_facts` was empty while `player_patterns` had rows. The player model is rebuilt only after a newly analysed
game, so games analysed before the v3 tables (or after a restore / time-class change) never got their facts.
New `PlayerModelRepository.rebuildIfStale()` compares stored `games.studied` / `games.patternCapable` with the current
counts and rebuilds when they differ; `AppContainer.onAppStart` runs it once (after onboarding). Test
`LearningDataTest.staleModelIsRebuiltOnlyWhenTheCountsMoved`. On the device afterwards: facts written (studied 11,
pattern-capable 11) and Me shows «نعمل على: أخطاء الافتتاح» instead of «رأيت 0 من 5».

**Arabic plural «3 مرة»**: `me_insight_pattern` now takes plural pieces (`plurals/me_times`: مرة واحدة · مرتين ·
3 مرات · 11 مرة; games via `count_games`). Seen on device: «ظهر نمط نقلة دفاعية 3 مرات في 3 مباريات».

Strings: removed 12 hub strings that no longer have a use, added new ones; app `values` 1311 / `values-ar` 1311,
`core:designsystem` 122/122, `core:update` 32/32 (script over string/plurals/string-array, minus translatable=false).
**No Gradle, manifest or Room schema change.** No secrets, no local paths, no Chess.com link-out (the only Chess.com
mentions are the existing "link your username" import wording).

## Compared with the design-majlis renders (my read; not the lead's sign-off)

Matches: large hub title; Nadeem's bubble with kicker under the title on every hub; section titles («من مبارياتك»,
«مباريات لها هدف»); cards with a mini board at the start for positions; the rematch card («ثأر: من النقلة N»);
the recurring-pattern card in danger tint; chip row + full-width primary button on Play; RTL mirroring with the board
kept LTR; light and dark.
**Not built (later roadmap items, deliberately not faked):** Learn stage ladder S1–S5, stage chips and the course
path with lesson nodes (v0.4 #14); Play bot personas with avatars/quotes, "game with Nadeem" (coached game), nemesis
power bar (v0.6 #10–12); Openings explorer tabs (المستكشف/ذخيرتي/تحضير/كورسات), band chip, % arrows and move table,
repertoire, opponent prep, opening courses (v0.5 #16–20). The hubs are composed of what exists today.

## Seen on the emulator (AVD chesskey16k, debug build installed over the existing debug data)

Screens looked at by me: Learn / Play / Openings in EN dark, AR light, AR dark, AR dark at font scale 1.6, EN light
(plus scrolled views); Openings empty-with-games and populated; Me in AR dark (D9 + plural). Entry points tapped:
Openings row → My games filtered to Caro-Kann (3 games); Openings "Ask Nadeem" (before removal, see below); Play "Play
at ~800" → setup at level 3 (~800); rematch → play-from setup with his colour. `logcat -b crash` empty, 0 FATAL.
Fixed during the look: tilde drawn after the number in Arabic («1000~»), duplicate "Puzzles" header/title, puzzle card
kicker that did not match its tap, "1 wins/1 losses" (new plural-free tally), tally splitting label from number at 1.6,
moment hint cut to one line at 1.6.

Test data I added on the emulator: 7 short PGNs with Opening tags shared into the app as "My own games"; because no
owner name was known the importer left `myColor` empty, so I set myColor/myOutcome for those 7 rows directly in the
debug database (app stopped) to see the populated Openings hub. Emulator theme setting is now "Follow the phone"
(night mode on), English, font 1.0 (it was explicit Dark, English, 1.0).

## NOT done / NOT verified / remaining defects

- **Openings "Ask Nadeem" removed**: without an AI key the template coach answered "How can I play Caro-Kann Defense
  better?" with a generic recurring-pattern reply. Needs an opening-aware offline answer (R1) before the chip returns.
- Learn's "Ask Nadeem" offline answer is the generic template ("most common problem …"); fits the question but is thin.
- Filtered My games opened from Openings highlights the Majlis tab (existing FILTERED_GAMES → HOME mapping).
- Rematch opens the setup at the default level, not the strength picked on the hub.
- Hub states not seen on device: no-games empty state, loading skeleton, error state (logic unit-tested only).
  Not shot: EN at 1.6, AR light at 1.6, landscape, TalkBack, other screen sizes. No new screenshot of Review/Home.
- PGN imports with no known owner name stay colour-less and count nowhere (pre-existing import behaviour).
- Other Arabic count phrases still use a fixed plural: `me_insight_strength` («%3$s مباريات»), `me_accuracy_point`,
  `me_phase_count` («%2$s أخطاء»), `me_provenance(_shah)`, `mem_intro_few` / `mem_entry_few` (correct only for 3–10).
- All new Arabic is MSA and needs Ali's read like the rest; no Iraqi strings were added. Opening names stay in English
  (Chess.com/PGN names).
- Memory card on Me shows «7 مواقف هذا الأسبوع» (a count, not a limit; pre-existing).

## Verification

Full offline JDK17 `test :app:assembleDebug --rerun-tasks` on 182e5a0 + b54223b (code identical to the commit that adds
this file): BUILD SUCCESSFUL, exit 0, 359 tasks executed, 183 fresh result XML, 1275 test cases, 0 failures, 0 errors,
6 skipped. New tests: `HubsLogicTest` (8), `LearningDataTest.staleModelIsRebuiltOnlyWhenTheCountsMoved`.
Earlier on this branch: the first targeted build failed at resource merge (unescaped apostrophes in 6 new EN strings),
fixed before the first commit.
