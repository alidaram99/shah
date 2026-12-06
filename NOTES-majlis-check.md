# NOTES: emulator check of «المجلس» shell and home (wave9/majlis-check)

Branch `wave9/majlis-check`, worktree off `main` @ beb1e7e (wave9 majlis-shell merged). Nothing pushed, nothing released.
Method follows `NOTES-emu-check.md` (wave7). This file deliberately names no local paths. The screenshots folder is
outside the repo and is given in the report that accompanied this file.

## What I ran

- `./gradlew --no-daemon --offline :app:assembleDebug` with the Chesskey JDK 17: BUILD SUCCESSFUL (3 min 15 s), APK 50.2 MB.
  A second build after the two tiny fixes below: BUILD SUCCESSFUL (45 s).
- AVD `chesskey16k` (API 36, 1080x2400), already booted, with the earlier `io.miro.shah.debug` install and its data
  (4 synthetic games vs "Rival One/Two/Three/Four", 5 analysed). `adb install -r` over it (upgrade in place, data kept),
  driven with `adb shell input`, `uiautomator dump` and `adb exec-out screencap`.
- Variants shot: AR light, AR dark, AR dark at font scale 1.6, AR light at 1.6 (home only), EN dark, EN light.
  Theme and language set through the app's own Settings; font scale through `settings put system font_scale`.
- Tests: `:app:testDebugUnitTest` on the branch after the fixes (result in the last section).
- Device state at the end: Arabic, Light, font scale 1.0, AI caps back to 30 / $1.00 / $10.00 (I opened the pickers and
  changed them to check "No limit", then restored them).
- Not possible with this data: the Chess.com rating chip and sync chip on the home top bar (no account linked on this
  device), the welcome / first-analysis / error states (needs other data), a game that is "clean".

## Passed

1. **Home is the Majlis, not the old Today/session hub.** First screen after the upgrade is Nadeem's line about the
   latest analysed game, the board at the deciding moment (quality badge `??` on the move, orange threat arrow, pulsing
   problem square, last move tinted), three replies (Show me why / Let me try / play from here), "Nadeem suggests next"
   rail, 3 recent games with "All". No stepper, no session card, no "today's plan". AR and EN, light and dark.
2. **No minutes goal, no daily caps, no streak chip** on Home, the three hubs, Practice, the moment trainer, Review
   (summary + moves), Me (top and scrolled), Settings (all ten rows opened or listed; Study reminder, AI coach, Usage
   and limits, Backup opened), Nadeem chat. The only "per day" wording left: Settings > Usage and limits (AI caps, kept by
   design), the reminder footer "at most one notification a day", and the auto-report line "up to 3 a day" (see D4).
3. **AI spending caps have "No limit" and are adjustable.** Questions per day (10/20/30/50/100/200/No limit), Spending
   per day and per month (…/$100/No limit) in AR and EN. I set questions to "No limit" and the row showed it, set month to
   $20 then back to $10; defaults restored. Pause switch is there.
4. **Navigation v2.** Five slots, AR order (right to left): المجلس · العب · نديم (raised centre) · تعلّم · افتتاحيات; EN is
   mirrored (Majlis · Play · Nadeem · Learn · Openings). Hub roots show the nav; full-screen flows (trainer, practice, Review,
   settings, chat, analysis board) hide it. Back: trainer → Learn hub; practice → Learn hub; Review → home; Settings → Me → home;
   a tab root → home. Centre Nadeem button opens the coach chat with the position attached ("Explain this position" chip),
   back returns to the home. The avatar opens Me; search and board icons are on the top bar.
5. **RTL and EN, light and dark, font 1.6.** Everything mirrors correctly (board stays LTR, chevrons point to the end,
   back arrows flip). At 1.6 in Arabic dark and light nothing is cut off apart from D3 (nav labels at the screen edges);
   long text wraps and screens scroll. `adb logcat -d -b crash` is **empty**, `FATAL EXCEPTION` count in the main buffer 0
   (checked at the end of the whole session, which spans both builds).
6. **The doubled "vs" and Nadeem-line fix.** Home meta line "5 Dec · vs Rival One · 10+5 · move 5" (AR "ضد" once); rail card
   "vs Rival Four" once; game rows "Loss vs Rival One" / "خسارة ضد Rival One"; Review title "vs Rival One · Loss". Nadeem's line
   reads "You lost to Rival One. It turned on move 5: This allows a free piece for your opponent: 5… Qxg2 6. Nxh8 …" with no
   "Blunder:" prefix.
7. **String parity.** `values/` vs `values-ar/` (script over every module, `string`/`plurals`/`string-array`, minus
   `translatable=false`): `app` 1,275 / 1,275, `core:designsystem` 122 / 122, `core:update` 32 / 32; 0 missing, 0 extra, before
   and after my two string edits.
8. **Review in one tap.** "Show me why" on the home opens Review at move 5 with Coach mode ready (ask-before-reveal, tap-the-square
   chips). Re-tapping a tab was not exercised beyond switching tabs.
9. **Practice has no cap.** «راجع مواضعك» with nothing due says "Nothing is due right now. The next position is due tomorrow. You
   can keep going now if you like." with the primary button "Review ahead now". The trainer is "Moment 1", with Hint / Show me /
   Skip for now and no counter.

## Defects

| # | Sev | Where | What | Screenshots |
|---|---|---|---|---|
| D1 | low | `app/src/main/java/io/miro/shah/feature/practice/CardReviewScreen.kt:208-212` | EN caught-up text read "The next position is due **T**omorrow" (and would read "due **I**n 3 days"): the interval word is capitalised mid-sentence. **Fixed on this branch** (lower-cases the first letter; no-op for Arabic). Checked on device afterwards: "due tomorrow". | `77-practice-en-dark` (before), `120-practice-en-light-after-fix` (after) |
| D2 | low | `app/src/main/res/values/strings_memory.xml:147` (EN), `values-ar/strings_memory.xml:154` (AR), shown by `feature/review/RepeatCard.kt:72` | "Repeated ones go into tomorrow's Fix." / «ما تكرّر سيكون في خطوة «صحّح» غداً.»: refers to the deleted session's Fix step and to day gating, against R8/R9. **Fixed on this branch** to "Repeated ones will come back in your reviews sooner." / «ما تكرّر سيعود في مراجعاتك أبكر.». I could not make the card appear with this data, so the new wording was not seen on screen. | none |
| D3 | medium | `core/designsystem/.../components/Majlis.kt:430-452` (`NavSlot`) | At font scale 1.6 the bottom-nav labels are not constrained: «افتتاحيات» starts at x≈5 px and «المجلس» ends at x≈1065 px on a 1080 px screen, almost touching the edges (and the home meta line wraps "5" onto its own line, `MajlisScreen.kt` meta row). Not clipped, no crash, but tight. Suggest capping the nav label scale (e.g. `fontScale.coerceAtMost(1.3f)` inside the nav) or `maxLines = 1` with auto-shrink. Not fixed (design call). | `50-home-ar-dark-fs16`, `110-home-ar-light-fs16`, `112-home-scroll2-ar-light-fs16` |
| D4 | medium (product) | `app/src/main/java/io/miro/shah/coach/AutoReports.kt:38` (`MAX_PER_DAY = 3`), shown in Settings > Usage and limits | The automatic AI report cap "up to 3 a day" is fixed and has no "No limit" or picker, while the three spending caps next to it do. It is a spending guard on his own key, so allowed by R8, but "AI spending caps … adjustable" is only true for three of the four numbers. Already listed in NOTES-majlis9 known gaps. | `13b-settings-limits-scrolled-ar-light`, `83-limits-scroll-en-dark` |
| D5 | low | `app/src/main/java/io/miro/shah/feature/majlis/MajlisScreen.kt:218` | Nadeem's home line is cut at 4 lines with "…" in the middle of a move list ("…7. Be2 Nxc2+ …"). Known (NOTES-majlis9). Reads as clutter on the first thing the user sees; suggest showing at most the first two moves of the line there. | `01-home-ar-light`, `72-home-en-dark` |
| D6 | low (copy) | `feature/coach/CoachChatScreen.kt:64` + `values/strings_coach.xml:3` (`coach_title`) | The centre nav button and the home are «نديم»/Nadeem, but the chat screen title, Me ("What the coach remembers", "Ask the coach") and the chat's welcome say «المدرّب»/"Coach" ("Hi! I'm your coach"). Mixed naming of the same character. | `22-nadeem-chat-ar-light`, `86-nadeem-chat-en-dark`, `79-me-en-dark` |
| D7 | low (copy) | `app/src/main/res/values/strings_me.xml` `me_provenance` (shown at `feature/me/MeScreen.kt:123`) | Me footer prints "Move labels use chesskey imports for 0 games (0 labels) and Shah analysis for N games." even when nothing was imported. A zero-import user sees the word "chesskey" (R9 spirit). Suggest hiding the sentence when `importedGames == 0`. | `79b-me-scroll-en-dark` |
| D8 | low (icon) | `app/src/main/java/io/miro/shah/feature/majlis/Hubs.kt:86` and `MajlisScreen.kt:321` | The "Nadeem knows you" / recurring-pattern entries use the calendar-with-refresh icon (`EventRepeat`), which reads as a schedule or reminder, not as patterns. | `04-learn-hub-ar-light`, `02-home-scroll-ar-light` |
| D9 | low (content) | Me screen, `values/strings_me.xml` ("I've seen %1$s of %2$s games so far") | With 5 games and 5 analysed it says "I've seen 0 of 5 games so far" (the coach memory counts 0). Probably real state of the demo data (memory not built for these games), but it looks wrong next to a pattern card that says "3 times across 3 games". Not investigated further. | `09-me-ar-light`, `79-me-en-dark` |
| D10 | info | Learn / Play / Openings hub roots | Roots are three or four plain list rows with a large empty area below at 1.0 scale. This is already declared interim in NOTES-majlis9. | `03`…`05`, `74`…`76`, `92`…`94` |
| D11 | info | Moment trainer (`07`, `56b`) | The "Skip for now" button sits below the fold (needs a scroll) at normal font size in AR light. It does scroll; verified at 1.6. | `07-moments-trainer-ar-light`, `56b-trainer-scroll-ar-dark-fs16` |

Not checked: Settings > Data renders black in screenshots by design (`FLAG_SECURE` on secret fields), I did not open it past the
list (no keys or sign-ins touched); Iraqi language is not offered (R14 pending); no TalkBack, no landscape, no second device size;
no performance measurement (emulator, software GPU); the upgrade drill from the last release (gate e) was not repeated here
(only an in-place debug upgrade over the previous debug build, data intact: games, analyses and coach memory all still showed).

## Does the home feel different from chesskey? (CHARTER §3.6 gate c, my read, not the lead's sign-off)

Yes in structure, and consistent with R8 and R9:
- It opens on one thing, the game he just lost and the exact move it turned on, told by a character in the first person, with
  the board already marked. Chesskey opens on a study desk / daily session with steps and minutes; there is none of that here.
- The three replies go straight into the teaching (Review at that ply with coach mode: 1 tap, or the trainer, or play on).
- No counter, minute, streak, "done for today" or "come back tomorrow" anywhere I looked; practice always offers "review ahead".
- The nav is new (Majlis / Play / Nadeem / Learn / Openings) with a raised Nadeem button, not the chesskey tab set.

What keeps it from being "world-class" yet, honestly: the three hubs are bare lists (D10); the home's Nadeem line can show a raw
move list (D5); the top bar's rating/sync chips could not be seen with this data; the Nadeem button opens a full-screen chat, not the
sheet of BUILD-LIST #7; naming drifts between نديم and المدرّب (D6). Gate (d), the لمسة comparison against `design-majlis` renders, is
**not done** by this check, and I have not compared against the renders at all. Gate (c) needs the lead's own look at the screens.

## Changes committed on this branch

- `CardReviewScreen.kt`: `dueWord` lower-cases the first letter (D1).
- `strings_memory.xml` (EN + AR): `mem_repeat_followup` reworded (D2).
- This file.

## Test result

Only the `app` module was re-run (the only module I touched).

`:app:testDebugUnitTest` on this branch: BUILD SUCCESSFUL, 168 tests, 0 failures, 0 errors, 0 skipped (same count as NOTES-majlis9). Other modules not re-run: no change there.
