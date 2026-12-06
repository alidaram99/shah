# v0.2 build list (design slices, prioritised)

_For builders. Each slice is shippable on its own, behind the previous ones. "Done when" is what لمسة checks in review (4 previews per screen: AR-RTL light, AR-RTL dark, EN-LTR light, EN at 200% font; SCREENS §11 hand-off checklist still applies)._

**P0** = v0.2 isn't "the coach remembers" without it. **P1** = should follow in v0.2.x; each one is independent.

Data/engine dependencies are named so they can be scheduled first; they are not design work. `:core:data` owns the FSRS scheduler, the player model and the backup format; `:core:analysis` owns pattern detection and the "avoided" signal.

## P0 (in this order)

| # | Slice | Screens / components | Depends on | Done when |
|---|---|---|---|---|
| P0-0 | **Tokens + shared session components** | Token additions ([08 §12](08-COMPONENTS-AND-TOKENS.md)); SessionStepper (incl. vertical layout), StepHeader + SessionProgressBar, StreakChip, RecallRatingBar, AddedToMemoryChip, TrendChip, RepeatMarker. Gallery previews for every state | — | `contrast.py` 0 failures, `check_kt_vs_json.py` 0 mismatches; gallery renders in the 4 variants show every state from 08 |
| P0-1 | **Session model wiring + Today hub** | H1 Ready, In progress/resume, Training done (compact card), All done, First day, Nothing due, No new mistake, No games, Preparing, Loading, Error, Offline; step sheet (H1 §1.5); greeting + StreakChip | Session generator (Fix/Learn/Review/Play availability), 04:00 day boundary | Every row of the H1 §1.2 table reachable via a debug menu; exactly one filled button except All done; Start = 1 tap to a board |
| P0-2 | **Fix step (S1)** | Reuses T1 trainer inside the step frame; prompts per pattern; feedback states; AddedToMemoryChip + info sheet; Next/Take a break | Scheduler: "add position" API with first due date | Fixed position appears in reviews the next day (test with a clock override) |
| P0-3 | **Review step (S3)** | Position + "last time" line; RecallRatingBar with live intervals, hint rule (3 buttons, Hard suggested), auto-Again on a miss, mis-tap once, undo snackbar, cap 4 + "Review more", all S3c states | FSRS scheduler with "preview interval per grade" | Rating = record + advance in 1 tap; undo restores; intervals match the scheduler and the 00 §5.2 wording |
| P0-4 | **Learn step (S2)** | IdeaCard (with fallback when no idea text), 3 themed puzzles in the frame (reuses T3), missed puzzle → reviews, offline/pack states | Idea texts for at least the 5 core patterns («أستاذ»); bundled puzzle pack (DECISIONS Q6) | Works offline with the bundled pack; fallback idea card renders for a theme with no text |
| P0-5 | **Recap (R), static version** | Layout, rows, memory card, streak line, partial-session variant, end state of CrownCelebration (no animation yet), primary → S4 | Session summary + "memory changes today" query | Shown once after the last training step; reopens from Today without animation |
| P0-6 | **Play step (S4)** | Plan card, Chess.com link, engine game preset (10+5, game conditions), Not today, waiting/found/not-found/offline/no-username/paused states | New-game detection after sync (existing sync + "game ended after step opened") | ④ marks done when a new finished game is found; nothing in S4 can show a board |
| P0-7 | **"Did it repeat?" card (D1) on Review Summary** | Full card, all D1 states incl. the two-state fallback; rows open R1 Moves at the ply | Per-game, per-pattern result: repeated (with plies); "avoided" with chance plies (or fallback) | 1 tap from a row to the move; card absent when no tracked patterns |
| P0-8 | **Coach memory M1 + M2 + M3 hide** | Me entry card; M1 sections + all states; PatternCard; M2 detail (example, sparkline, D2 timeline, in-memory count); ⋮ Hide with undo; Hidden section + Show | Player model: patterns, trend windows, timeline, due counts, mastered rule | Every claim on M1 traces to a game (row tap); "Too early to tell" appears below the threshold |
| P0-9 | **Study reminder: primer + settings + daily notification** | PermissionPrimer on first Recap (and once more after ≥ 7 days); N2 settings (switch, time, days, blocked state, quiet hours); `study_reminder` channel; N3 copy variants; deep link to the next step | Alarm scheduling + reboot/timezone reschedule; one-per-day guard | Max one notification a day verified over a simulated week; notification → board in 1 tap; never sent when the session is done |
| P0-10 | **Learning backup: export + restore (merge/replace)** | B1 screen; export; restore preview with change counts; merge/replace; replace dialog; pre-restore snapshot + Undo restore; all B3e errors | Backup format v1 (B4) and merge rules (B3c) | The exported file contains no username, opponent names, PGN, URL, rating or secret (unit test); restore is one transaction |

## P1 (independent; any order)

| # | Slice | Notes |
|---|---|---|
| P1-1 | **CrownCelebration animation + `snd_session_complete`** | R §R.2 sequence, once per day, reduce-motion final frame; sound produced in-house |
| P1-2 | **Streak sheet + WeekStrip + rest days** | H1 §1.6; rest-day rule needs Q-D2 answered |
| P1-3 | **"What happened in the game?" chips (S1c)** and M2 "Why it happens" | Stored locally; feeds M2 |
| P1-4 | **M3 corrections beyond hide** | "Not real mistakes" instance selection, "I know this now" 3-position proof, free-text note, long-press timeline row |
| P1-5 | **Did-it-repeat on Today + new-game notification** | Compact row in "Then"; `new_game` channel, merged into the daily slot |
| P1-6 | **M4 "How the coach decides" sheet** | Copy must match the real thresholds in `:core:data` |
| P1-7 | **Settings extras** | "Send a test reminder"; quiet-hours sheet (P0 ships fixed 22:30–08:00 defaults if this slips) |
| P1-8 | **Backup nudge** | M1 footer warning text after 30 days with ≥ 50 positions |
| P1-9 | **Coach chat starter chip** | «ماذا تتذكّر عني؟» / "What do you remember about me?" → answers from M1 data (basic coach template), with a link to M1 |
| P1-10 | **Stepper/primary micro-motion polish** | H1 §1.7 connector draw, StreakChip pulse, progress-bar end-dot pop |

## Explicitly not in v0.2

Share cards, achievements, widgets (benchmark → v0.6). Puzzle rush/sprint modes (v0.3). Lessons/course path (v0.3). Any analytics, telemetry or remote config. Cloud backup or any automatic upload.

## Suggested order for parallel builders

```
P0-0 ──► P0-1 ──► P0-2 ──► P0-3 ──► P0-5 ──► P0-9
          │        └─► P0-4 ──┘        └─► P0-6
          └─► P0-7 ──► P0-8 ──► P0-10
```
P0-7/P0-8 (memory side) can run in parallel with P0-2…P0-6 (session side) once P0-0 exists. P0-9 needs the Recap (P0-5) for the primer. P0-10 needs the final data shapes, so it goes last.
