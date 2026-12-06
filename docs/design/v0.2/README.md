# Shah v0.2 design «الحلقة»: the coach remembers

_Owner: لمسة. 2026-12-06. Docs only. Builds on the v0.1 system in [`../DESIGN-SYSTEM.md`](../DESIGN-SYSTEM.md), [`../BOARD.md`](../BOARD.md), [`../SCREENS.md`](../SCREENS.md)._

Read in this order:

| # | File | What it covers |
|---|---|---|
| 00 | [00-OVERVIEW.md](00-OVERVIEW.md) | The loop, v0.2 principles, IA and deep links, session rules, glossary + Arabic plurals + interval wording, tap-count targets |
| 01 | [01-TODAY-SESSION-HUB.md](01-TODAY-SESSION-HUB.md) | H1 Today session hub: stepper, resume, streak chip + sheet, first day, nothing due, preparing, no games, error, offline, done; mirrored example |
| 02 | [02-SESSION-STEPS.md](02-SESSION-STEPS.md) | Shared step frame; S1 Fix, S2 Learn (idea + 3 puzzles), S3 Review (rating bar, intervals, undo), S4 Play (Chess.com / engine, waiting for the game); all states, motion, RTL, a11y, tap counts |
| 03 | [03-RECAP.md](03-RECAP.md) | End-of-session recap and the daily delight moment |
| 04 | [04-COACH-MEMORY.md](04-COACH-MEMORY.md) | M1 Coach memory, M2 pattern detail, M3 correct/hide, M4 "how the coach decides", pattern explanations |
| 05 | [05-DID-IT-REPEAT.md](05-DID-IT-REPEAT.md) | D1 "Did it repeat?" card after a new game's review, D2 per-pattern timeline |
| 06 | [06-NOTIFICATIONS.md](06-NOTIFICATIONS.md) | Study reminder: platform rules, permission primer, settings, copy (one a day, no guilt) |
| 07 | [07-BACKUP-RESTORE.md](07-BACKUP-RESTORE.md) | Learning backup: what's in the file, export, restore with merge/replace explanation, errors, format sketch |
| 08 | [08-COMPONENTS-AND-TOKENS.md](08-COMPONENTS-AND-TOKENS.md) | 15 new components (stepper, step header + progress bar, streak chip + week strip, rating bar, memory chip, idea card, pattern card + trend chip, celebration, repeat card + timeline + marker, permission primer) with sizes, states, tokens, motion, RTL, a11y; proposed token additions (no new colour values) |
| 09 | [09-BUILD-LIST.md](09-BUILD-LIST.md) | P0 (11 slices, in order) and P1 build list with dependencies and "done when" |
| — | [NOTES-design-v02.md](NOTES-design-v02.md) | Decisions, what was verified, what is uncertain, observations from the v0.1.1 renders, open questions |

## Screen IDs used across files

H1 Today hub · S1 Fix · S2 Learn · S3 Review · S4 Play · R Recap · M1 Coach memory · M2 Pattern detail · M3 Correct/hide sheet · M4 How the coach decides · D1 Did it repeat? card · D2 Repeat timeline · N1 Permission primer · N2 Study reminder settings · N3 Notification copy · B1 Learning backup. v0.1 IDs (T1, T3, P1, R1, O2, U2…) refer to SCREENS.md.

## Conventions
- Wireframes are drawn LTR; Arabic is the exact mirror except the board, coordinates, SAN, numbers, clocks and times (DESIGN-SYSTEM §10).
- Every copy line is given Arabic first, then English. Arabic is plain Modern Standard Arabic, short, readable for an Iraqi player; dates use the `ar-IQ` month names with Western digits.
- Tokens and components named in `code` refer to `tokens.json` / DESIGN-SYSTEM §8 unless marked new (08).
- No analytics anywhere in v0.2.
