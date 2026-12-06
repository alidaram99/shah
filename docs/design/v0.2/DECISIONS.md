# v0.2 decisions (CTO, 2026-12-06)

Answers to the open questions in `NOTES-design-v02.md`. Builders follow these.

| # | Decision |
|---|---|
| Q-D1 | Session day starts at 04:00 local. |
| Q-D2 | One missed day per rolling 7 days is covered automatically (rest day), shown in the week strip. |
| Q-S1 | Step 3 is labelled «راجع» / "Review"; the game review is always «راجع المباراة» / "Game review". |
| Q-S2 | Four self-grades after a found position; a miss is graded Again automatically. |
| Q-S3 | Fix = 1 mistake per session. |
| Q-S4 | Engine game in the Play step: hints and takebacks off by default. |
| Q-R1 | "Avoided" needs a "chance handled" signal from analysis. memory-core records REPEATED / AVOIDED / NOT_SEEN where it can; where analysis can't tell, the card shows "repeated / didn't repeat" (design fallback). |
| Q-M1 | Patterns show after >= 5 analysed studied games; trend = last 10 vs previous 10 (>= 6 each); mastered = no repeat in the last 8 games where it came up. Owner: `:core:data`. |
| Q-B1 | A single position (FEN + move) from the user's own game is his learning record, not "Chess.com data": the backup may contain it. It still never contains full games, opponent names, links, ratings or keys. |
| Q-N1 | Default reminder time 20:00. |
| Q-N2 | No battery-optimisation hint until a real late-reminder report. |
| Q-N3 | Reminder sound on by default (soft); user can change it in Android. |
| Q-C1 | Title «ما يتذكّره المدرّب» / "What the coach remembers"; short form only where space is tight. |

Builders must NOT add Room migrations in wave 5b: schema v3 belongs to `wave5/memory-core`. Anything that needs more tables is schema v4 and is queued after the v0.2 UI merge.
