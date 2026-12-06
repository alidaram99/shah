# NOTES: design v0.2 «الحلقة» (the coach remembers)

_لمسة → ميرو, 2026-12-06. Branch `wave5/design-v02` (from main `df8648c`, Shah v0.1.1). Docs only: no Kotlin, no token files and no v0.1 design docs were edited._

## What I read
DESIGN-SYSTEM.md, BOARD.md, SCREENS.md, DECISIONS.md, REPORT.md, `tokens/tokens.json` (+ `tools/contrast.py`), chess-academy `PLAN.md` (§v0.2), `CHESSCOM-BENCHMARK.md`, `DESIGN-REVIEW-1.md`. Renders opened and looked at: `ar-dark-today`, `en-light-today`, `en-light-games`, `ar-dark-review`, `en-light-review-summary`, `en-light-coach`, `ar-dark-coach`, `ar-dark-settings`. Read-only greps of `app/` for existing streak logic, Me pattern strings, Settings pages and the trust/privacy strings. I did not open chesskey's code; its lessons came through DESIGN-SYSTEM §0.

## Key decisions

1. **The session is one card with a 4-step stepper and one primary button** (H1). The primary always names the next undone step («تابع: تعلّم (1 من 3)»). Steps can be opened in any order from the stepper; nothing is locked.
2. **Recap comes after the last *training* step, not after Play.** Play happens on Chess.com and can take 25+ minutes, so the session (and the streak) completes on Fix/Learn/Review. Play is the Recap's primary and stays open on Today until a new game is found. It never blocks anything.
3. **Shah grades the move; he grades the feeling.** In Review, a found position shows four buttons with plain labels: «خمّنتها / بصعوبة / عرفتها / سهلة جداً» ("Guessed / Hard / Knew it / Easy" = Again/Hard/Good/Easy), each with its next date. A missed position is recorded as Again automatically (no fake choice), with a one-time "mis-tap" escape. After a hint, Easy isn't offered. One tap records **and** advances, with an 8s undo.
4. **"The coach remembers" is made visible in the flow**, not only on a screen: the AddedToMemoryChip after every fix («أُضيف إلى مراجعاتك · موعده: غداً»), the Recap's memory card, the Today memory card, and D1 after every game.
5. **Coach memory is a correctable, explained screen** (M1/M2/M3): trend + word + honest "too early to tell"; a per-game repeated/avoided/didn't-come-up timeline that opens the exact move; hide (reversible, positions paused not deleted), "not a real mistake" per instance, "I know this now" with a 3-position proof.
6. **"Did it repeat?" lives on the game's Review Summary** (under the coach summary), plus a compact row on Today and a merged line in the daily notification. Repeats use the mistake *shape* family in `warning`, never `danger`.
7. **One notification a day, maximum.** Asked for on the first Recap (value is clear), never at launch; at most twice. Time presets in the primer. Inexact alarms (no exact-alarm permission). No streak threats, no "you missed", no open tracking.
8. **Backup holds the learning record only**, never games, names, URLs, ratings or secrets, to stay inside the existing "never back up Chess.com data off this phone" rule. Restore defaults to **Merge** with a change preview; Replace needs a destructive dialog; a local snapshot allows "Undo restore" the same day.
9. **No new colour values.** All new roles are aliases of checked tokens. Saffron stays decorative on light (2.19:1), so streak and celebration meaning is always carried by text.
10. **Analytics-free.** No telemetry, events or remote config. Tap counts are design targets for a manual walkthrough.

## Verified
- `python -I tools/contrast.py tokens.json` on this branch: **FAILS: 0** (unchanged tokens).
- Pairs used by the new components, computed with the same formula (scratch script in my job folder, not committed): `warning`/`surface` 5.93 L / 10.58 D; `success`/`surface` 5.84 / 9.42; `outlineStrong`/`surface` 3.58 / 3.58; `primary`/`surface` 7.36 / 8.33; `onSuccessContainer`/`successContainer` 8.74 / 9.89; `onWarningContainer`/`warningContainer` 8.85 / 10.94. All of them are already listed in `$contrastChecks`.
- Two pairs fail, and the specs avoid them on purpose: `accent` on light `surface` 2.19 (and on `bg` 1.99); `outlineStrong` on light `surfaceSunken` 2.95.
- Existing behaviour I designed around (read in code/strings, not run): streak = days with any training (`TodayLogic.streak`); Arabic streak strings «عشر دقائق اليوم تبدأ سلسلتك.»; Me pattern names `me_missed_*`; Settings › Data page exists; `sources_never_body` / `privacy_never_body` forbid off-phone backup of Chess.com data and say Android backup is off.

## Not done / uncertain
- **No mock-ups or renders.** Everything is ASCII + spec tables, like v0.1. Nothing was seen on a device.
- **Arabic copy** is my plain MSA; it has not been reviewed by «أستاذ» or Ali. Plural forms in 00 §5.1 should be checked once more by a native reviewer (especially «خطآن» and the "many" forms).
- `Icons.AutoMirrored.Rounded.TrendingUp/Flat/Down` are assumed to exist in `material-icons-extended` for BOM 2025.10; not compiled. Fallback is given in 08 §7.
- Whether `https://www.chess.com/play/online` opens the Chess.com Android app through App Links is not verified; the design only assumes `ACTION_VIEW` on a chess.com link and says that 10+5 can't be pre-selected.
- "Avoided" needs `:core:analysis` to report handled chances per pattern. I did not check whether the v0.1 detectors can do this. D1 has a two-state fallback.
- Idea texts for Learn need an author («أستاذ»); 02 §S2a has a fallback card.
- `snd_session_complete` and `ic_stat_shah` are specified, not produced.

## Observed in the v0.1.1 renders (outside v0.2 scope; for the next design review)
- My games cards use a grey sunken fill that reads as disabled; spec §8.2 says `surface`. Engine-loss rows show "Accuracy 99% · 0 moments", which reads as a contradiction to a learner.
- Review (AR dark): the coach explanation is cut off at the bottom edge by the transport bar. v0.2 step screens therefore restate the "board shrinks, explanation stays visible" rule.
- Coach: "Send" is a separate tonal text button and the AI banner is a plain text row; SCREENS §6 specified an icon send button and an info banner.
- Settings is a flat list of cards, not the grouped list of SCREENS §8 (N2 placement covers both).

## Open questions (for Miro / Ali)

| # | Question | My recommendation |
|---|---|---|
| Q-D1 | Does the session day start at 04:00 local (a 1:30 AM session counts for the evening before)? | Yes |
| Q-D2 | Rest day: one missed day per rolling 7 days covered automatically? | Yes, automatic, shown in the WeekStrip |
| Q-S1 | Step ③ label «راجع» / "Review" (matches PLAN) vs «استرجع» / "Recall" (no clash with game review) | Keep «راجع» and always write the game one as «راجع المباراة»; switch only if Ali stumbles on it |
| Q-S2 | Four self-grades after a found position, auto-Again after a miss: OK for Ali? | Yes; it's honest and still one tap |
| Q-S3 | Fix = 1 mistake per session (≈ 10 min total) or 2? | 1 |
| Q-S4 | Engine game in the Play step: hints/takebacks off by default ("game conditions")? | Yes |
| Q-R1 | Can `:core:analysis` emit "chance handled" events per pattern (needed for "avoided")? | Needed for the full D1; fallback otherwise |
| Q-M1 | Thresholds: ≥ 5 analysed games to show patterns; trend = last 10 vs previous 10 (≥ 6 each); mastered = no repeat in the last 8 games where it came up, plus well-known positions | Owner `:core:data`; M4 copy must match |
| Q-B1 | Is a single position (FEN + move) from his Chess.com game "Chess.com data" under the never-allowed backup rule? | No: it is his learning record. If Miro says yes, the backup keeps only game hashes + ply, and restored positions stay inactive until the games are synced |
| Q-N1 | Default reminder time when he skips choosing | Evening 20:00 |
| Q-N2 | Samsung battery optimisation can delay alarms. Add a one-time hint in N2 ("allow Shah to run in background") if a reminder arrives > 1 h late? | Wait for a real report first |
| Q-N3 | Reminder channel sound on by default (`snd_notify`)? | Yes, soft pluck; the user can change it in Android |
| Q-C1 | Screen name «ما يتذكّره المدرّب» / "What the coach remembers" vs the shorter «ذاكرة المدرّب» / "Coach memory" | The longer one for titles; the short one only where space is tight |
