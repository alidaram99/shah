# chesskey → «شاه / Shah» feature parity

Compiled 2026-12-06 from the chesskey source code at `C:\projects\chesskey`, read only. Releases come from `…\work\own\chess-academy\PLAN-v2.md`.

## Summary

- **173 user-facing features** in 20 areas (A–T). Every one has a Shah release.
- **How plan v2 covers them:**
  - **54 Explicit**: the plan names them.
  - **55 Implied**: covered only by loose wording such as "core port", "polished review" or "completeness".
  - **61 MISSING FROM PLAN**: not covered; the release shown is my proposal.
  - **3 Superseded**: plan v2 replaces the gateway's job with direct provider calls.
- **The 61 missing features, by proposed release:** v0.1 = 35, v0.2 = 11, v0.6 = 14, v1.0 = 1. I also propose moving practice games vs the engine (I7) from v0.5 to v0.2.
- **All 173 features by Shah release** (first release listed in each row): v0.1 = 117, v0.2 = 20, v0.3 = 3, v0.4 = 14, v0.5 = 0 (Maia upgrades I7 and K6), v0.6 = 18, v1.0 = 1.
- **Data to carry over:**
  - 41 Room tables (all assigned a priority in §3).
  - 14 SharedPreferences files.
  - The `originals/` PGN folder.
  - The worker's state folder (mostly in-flight jobs only).
  - The D1 spending ledger and budgets.
  - Ali's API keys are never exported; he re-enters them in Shah.

**Which chesskey this covers.** The objective names 0.9.3-cie1.2 (build 37). The repo is further along:
- **0.9.4-cie1.3 (build 38)** is committed and published. See `release/CIE13_DELIVERY.md`.
- **0.10.0-p4a (build 39)** is uncommitted work in progress: Preparation Center, `Preparation.kt` and `preparation.tsv.gz`.

This inventory covers all of it. Rows marked **[WIP]** exist only in the uncommitted P4.A work.

**Key findings before the table:**
1. **chesskey's phone data cannot be read out today.** Plan v2 assumes Shah v0.1 imports chesskey's existing analyses, but:
   - The release APK is not debuggable, so `run-as` fails. The `.debug` and `.qual` builds use other application IDs and cannot read the release app's data.
   - `allowBackup=false`, and cloud backup excludes everything (`res/xml/data_extraction_rules.xml`).
   - chesskey has no export for reviews, analysis or data. `release/CIE13_DELIVERY.md` says so: *"Chesskey offers no saved-review or analysis export."* The only export is PGN for one study at a time.
   - The desktop worker does **not** keep the analyses either. Its `archive.db` holds only jobs still in flight; tasks expire within 24 h and delivered receipts are deleted after 24 h (`desktop_worker/archive.py:161-162`). Its `results.db` caches only the last 128 board searches.
   - The 300+ reviews exist only in the phone's `chesskey.db`, and possibly in `private\owner-archive.sqlite3`, which I did not open as instructed.
   - Realistic routes:
     - (a) a small chesskey update (0.9.5) that adds "Export my data". It would be signed with chesskey's key and sent through chesskey's own update channel, so it needs Ali's OK to touch chesskey.
     - (b) Android device-to-device transfer, which does include the database and files. This is impractical.
     - (c) re-sync the games from Chess.com and re-analyse them, which plan v2 wants to avoid.

   This is the biggest risk to v0.1.
2. **Plan v2 doesn't mention the Desktop Worker or the cloud gateway's spending controls at all.** These are major chesskey features: PC Stockfish 19 analysis, Tailscale remote access, budget caps and a usage ledger. Both are listed under MISSING with a proposed release.
3. **Ongoing game sync is not in the plan.** The plan has a one-time import, but chesskey syncs Chess.com and Lichess automatically every hour and analyses new games in the background. Without sync, "My games" in Shah would stop updating after the import, so I propose v0.1.
4. **Several features arrive later in Shah than they exist in chesskey.** Examples: openings v0.4, practice games v0.5, voice v0.6. Until those releases Shah does less than chesskey. Shah uses a different package (`io.miro.shah`), so recommend Ali keeps chesskey installed until the Shah release that covers each feature.

**Legend.** The "Plan" column says how PLAN-v2 covers each feature:
- **Explicit** = the plan names it.
- **Implied** = the plan's wording loosely covers it ("core port", "polished review", "completeness"). Each of these needs an explicit line in the plan.
- **MISSING** = not covered. The release shown is my proposal.

**Abbreviations.**
- `K/` = `app/src/main/java/org/chesskey/study/`
- `UI/` = `K/ui/`
- `res/` = `app/src/main/res/`
- `DW/` = `desktop_worker/`
- `CF/` = `cloud/cloudflare/src/`
- `CG/` = `coach_gateway/`

---

## 1. Feature table

### A. App shell, home, navigation
| ID | Feature | Where | What it does for Ali | Shah | Plan | How Shah does it better |
|---|---|---|---|---|---|---|
| A1 | Home / Today screen | `UI/Destinations.kt` HomeDestination | Greeting, update notice, Prepare link, coach card (resume latest thread), "continue where you left off", 3 recent games, archive status link, Free analysis, Train today (next exercise, Play) | v0.1 | Explicit (Today) | Today built around 3 real moments → try → feedback → themed puzzle, not a menu of links |
| A2 | Bottom navigation Home / Coach / Train / Me + Games | `UI/HomeScreens.kt` AppShell, `Screen` enum (`UI/AppViewModel.kt:53`) | 21 screens reachable; back stack with return-to-origin rules | v0.1 | Implied | Fewer, flatter destinations; predictable back behaviour |
| A3 | Resume last board and screen | `K/data` `resume` table, `UI/Workspace.kt` (`chesskey-workspace` prefs) | Reopens the last game/node, orientation, lesson stage | v0.1 | Implied | Resume also restores coach thread and Today step |
| A4 | Onboarding | `UI/HomeScreens.kt` OnboardingScreen | Language, session minutes, goal (tactics / general) | v0.1 | Implied | Ask for Chess.com/Lichess handle and import chesskey data in the same flow |
| A5 | Open a PGN from other apps / share text to the app | `MainActivity.kt` intent filters VIEW/SEND | Open `.pgn` files or shared PGN text straight into import | v0.1 | MISSING | Also accept Lichess/Chess.com game links (fetch the PGN) where allowed |
| A6 | Notification deep link to Insights | `MainActivity.kt` OPEN_INSIGHTS | Tapping the study notification opens insights | v0.2 | MISSING | Deep links into the exact pattern or exercise |

### B. Settings, appearance, accessibility, language
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| B1 | Language: Arabic / English / follow phone (runtime switch, RTL) | `UI/HomeScreens.kt` SettingsScreen, `values-ar/` | Full bilingual UI in Modern Standard Arabic + English | v0.1 | Explicit (Arabic-first) | Arabic-first copy, consistent terms, RTL-correct move notation |
| B2 | Theme light / dark / system | SettingsScreen, `UI/theme/Theme.kt` | App colour theme | v0.1 | Implied | Original calm identity |
| B3 | Board styles Walnut / Jade / Ocean / Slate | `UI/Destinations.kt` AppearanceSettings, `chesskey-ux` prefs | Choose board colours | v0.1 | Implied | More sets + piece sets; previews |
| B4 | Evaluation bar toggle | AppearanceSettings | Show/hide eval bar | v0.1 | Implied | — |
| B5 | Show coordinates, Reduce motion | SettingsScreen (`profile` columns) | Board coordinates; less animation | v0.1 | Implied | — |
| B6 | Session length 5/10/20 min | SettingsScreen | Sets planned study time | v0.2 | Explicit (4-step daily session) | Session length drives the daily plan |
| B7 | Accessibility: TalkBack move descriptions, legal-destination hints, "choose move from a list", illegal-move feedback | `res/values/strings.xml` `a11y_*`, `mv_*`; `UI/board/Board.kt` | Screen-reader-friendly board | v0.1 | MISSING | Full TalkBack board, bigger touch targets, WCAG AA contrast |
| B8 | Privacy summary | SettingsScreen | Explains what stays on the phone | v0.1 | MISSING | One "What Shah stores/sends" page |
| B9 | About & licences, build identity (version, source revision, engine id, content pack) | `UI/HomeScreens.kt` AboutScreen, `assets/licenses/` | GPL/Stockfish, CC0, OFL notices; build info | v0.1 | MISSING (legally required for Stockfish GPL) | Same, plus a source-offer link |

### C. Games library, PGN, study board
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| C1 | Games list with filters All / Online / Studies & files | `UI/Destinations.kt` GamesDestination | Result colour strip, opponent+rating, time class, date, accuracy, analysis status, analyse button | v0.1 | Explicit (My games) | Search and sort by opening, result, accuracy |
| C2 | PGN import from file (multi-game, ≤16 MiB, RAV, comments, NAGs, SetUp/FEN, duplicate detection) | `K/pgn/PgnImport.kt`, `PgnParser`, `StudyRepository` | Bring in any finished games | v0.1 | MISSING | Same, faster, background import with progress |
| C3 | Paste PGN | GamesDestination PasteDialog | Import from clipboard | v0.1 | MISSING | — |
| C4 | Encoding detection + chooser (UTF-8/16, Latin-1, Win-1252, Win-1256) | `K/pgn/PgnDecoder.kt` | Arabic PGNs import correctly | v0.1 | MISSING | — |
| C5 | Import report (records, added, duplicates, unsupported, rejected with reasons) | `import_batch`, `import_issue` tables, strings `import_*`, `reject_*` | Shows exactly what was imported and why not | v0.1 | Explicit (plan item 1: "report exactly what imported") | — |
| C6 | Unsupported variants kept verbatim and exportable | `game.supported`, `unsupported_kept` | Nothing is lost | v0.1 | MISSING | — |
| C7 | Refuses unfinished/live games (fair play) | `reject_unfinished`, `reject_active`, `reject_link` | Never assists a game in progress | v0.1 | MISSING (fair-play rule) | Same rule, stated once in onboarding |
| C8 | Original file preserved byte-for-byte | `filesDir/originals/<sha>.pgn`, `original_file` table | Exact source retained | v0.1 | MISSING | — |
| C9 | New study board (start position or custom FEN, title) | GamesDestination NewStudyDialog, `newIndependentStudy` | Set up any position | v0.1 | MISSING | Visual position editor, not just FEN |
| C10 | Free analysis board (scratch; any legal move for both sides, branch, step, delete subtree, save line) | `K/study/Scratch.kt`, Home "Free analysis" | Analysis board | v0.1 | Implied (core port) | — |
| C11 | Study tree: main line, source variations, own variations; delete variation | `K/study/StudyTree.kt`, `node` table | Variations kept distinct from the played game | v0.1 | Implied | — |
| C12 | Move notes (add/delete, source comments, NAGs) | `note` table, `UI/BoardScreen.kt` | Annotate positions | v0.1 | Implied | Voice notes (v0.6) |
| C13 | PGN export of a study, with round-trip verification and embedded `%ChesskeyStudy` data | `K/pgn/PgnWriter.kt`, `PgnStudyData.kt`, `MainActivity` savePgn | Export notes + variations; the app re-reads the file to verify it | v0.2 | MISSING | Also export the whole library, reviews (annotated PGN with labels/evals) and a full backup. chesskey lacks this |
| C14 | Board controls: flip, start/end, prev/next, move list, autoplay line with pause | `UI/BoardScreen.kt`, `autoplayLine` | Navigation | v0.1 | Implied | Swipe gestures, keyboard on tablets |
| C15 | Rule status: check, mate, stalemate, insufficient material, 75-move, fivefold, threefold/50-move claimable | `K/chess/Rules.kt`, `status_*` strings | Correct game-state messages | v0.1 | Implied | — |
| C16 | Review a composed example game ("Defend f7") | GamesDestination `openReviewExample` | Demo review without own games | v0.1 | MISSING | Interactive tour on first run |

### D. Game sources and sync
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| D1 | Link Chess.com by username (profile preview "Is this you?", player_id confirmation) | `K/source/ChessCom.kt`, `P2Screens.kt` AccountScreen | Connect own account, no password | v0.1 | MISSING (plan only imports) | — |
| D2 | Incremental Chess.com sync (newest month first, ETag/304, refresh intervals 10 min / 6 h / 7 d, Retry-After, no game cap) | `K/source/SourceSync.kt` | New games arrive automatically | v0.1 | MISSING | — |
| D3 | Hourly background sync + sync on open, manual Sync now | `K/work/Background.kt` `chesskey-sync-periodic` (1 h), `-sync-now` | Up-to-date archive | v0.1 | MISSING | — |
| D4 | Time classes to study (rapid/blitz/bullet/daily) | `source_account.timeClasses`, `setTimeClasses` | Choose which games feed the profile | v0.1 | MISSING | — |
| D5 | Record validation + quarantine with reasons; month reconciliation (source vs saved vs held back) | `archive_month`, `source_issue`, `source_revision`; AccountScreen `acc_*` | Transparent: every game accounted for | v0.2 | MISSING | — |
| D6 | Bot detection (bot games excluded from human stats) | `source_game.human`, `bot_game` | Clean statistics | v0.1 | MISSING | — |
| D7 | Handle renames tracked (aliases); identity-change warning | `source_alias`, sync status IDENTITY | Robust linking | v0.2 | MISSING | — |
| D8 | Disconnect account (games kept) | AccountScreen | Stop syncing | v0.1 | MISSING | — |
| D9 | Lichess account link + sync (NDJSON, clocks, openings, finished standard games) | `K/source/LichessSync.kt`, `UI/LichessLink.kt` | Second source | v0.2 | MISSING | — |
| D10 | Rating snapshots (Chess.com `/stats`, Lichess perfs) | `rating_snapshot` table, `K/analysis/RatingIntelligence.kt` | Rating history | v0.1 | Implied (profile v1) | — |

### E. Engines and analysis
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| E1 | On-device Stockfish 15.1 NNUE full-game analysis in a separate process (MultiPV 3, WDL, 32 MB hash) | `K/engine/AnalysisEngineService.kt`, `AnalysisEngine.kt` | Offline game analysis | v0.1 | Explicit (Stockfish on device) | Newer Stockfish (17+ NNUE), multi-thread on big cores |
| E2 | Quick engine check while studying (preview: bounded search, "look deeper", best move, suggested line, details panel) | `K/engine/EngineClient.kt`, `EngineCoordinator.kt`, `UI/AnalysisCard.kt`; toggle `enable_preview` | Live hints on study boards | v0.1 | Implied | NNUE in live preview too (chesskey turns NNUE off) |
| E3 | Engine lines panel (MultiPV) + "engine replies to my moves" in analysis | `UI/BoardScreen.kt` `ux_engine_lines`, `setEngineReplies` | Analysis with the engine as sparring partner | v0.1 | Implied | — |
| E4 | Pause rules: thermal, low battery, background, hidden during exercises, disabled | `PauseReason`, `pause_*` strings | Saves battery; keeps exercises honest | v0.1 | Implied | — |
| E5 | "Analyze game" per game, with progress, cancel, resume | `UI/AnalyzeGame.kt`, `K/analysis/AnalysisRuns.kt` | On-demand full review | v0.1 | Implied | — |
| E6 | Quality presets Quick / Standard / Deep / Maximum, route Auto / Phone / PC / Cloud, fresh re-run | `UI/GameAnalysisControls.kt`, `DesktopEngine.choose` | Pick analysis strength and device | v0.2 | MISSING | Explain cost/time per preset |
| E7 | Background archive analysis: queue every synced game (recent first), resumable checkpoints, leases/retries, 6-min slices, 15-min recovery worker | `K/analysis/GameAnalyzer.kt`, `K/work/Background.kt` `chesskey-analysis-v3/-recovery`, `analysis_job`, `position_eval` | Every game gets reviewed automatically | v0.1 | MISSING (plan imports existing analyses only) | Shah analyses only new games and never re-analyses imported ones |
| E8 | Stronger result wins / no downgrade (Deep > Standard > Quick; desktop > phone) | GameAnalyzer | Keeps best evidence | v0.1 | MISSING | — |
| E9 | Archive analysis screen: coverage, queue, plan (new games / upgrade weaker reviews), pause/resume, retry, move up in queue, ETA, throughput | `UI/ArchiveScreen.kt`, `K/analysis/ArchiveProgress.kt`, `analysis_pause`, `archive_cursor` | Control and visibility of bulk analysis | v0.2 | MISSING | Simpler: one progress line + details on tap |
| E10 | Reanalyse the archive as a new edition | DesktopSettings `p3_new_desktop_edition` | Re-run with stronger settings, keep old | v0.6 | MISSING | — |
| E11 | Cloud engine route | `EngineRoute.CLOUD` | Defined but **never available** in chesskey | v0.6 | MISSING (placeholder) | Optional Lichess cloud-eval lookup for known positions, which chesskey never had |

### F. Game review (report + move-by-move)
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| F1 | Game report: result summary sentence, turning point | `UI/Destinations.kt` GameSummaryScreen | One-screen verdict | v0.1 | Explicit (polished review) | — |
| F2 | Tappable evaluation graph (0–100 engine index) | `EvalGraph`, `report.winGraph` | Jump to any move | v0.1 | Explicit | — |
| F3 | Accuracy per side + per phase (opening/middlegame/endgame), documented formula ck-acc-4 | `K/analysis/Review.kt` | Quality measure (explicitly "not a rating") | v0.1 | Explicit | — |
| F4 | 10 move labels (Brilliant, Great, Best, Excellent, Good, Book, Inaccuracy, Mistake, Missed opportunity, Blunder) with states Quick/Verified/Forced/Insufficient/Tablebase-verified/Unsettled; ck-class-8 rules, rating-band aware | `K/analysis/Review.kt`, `EngineJudgment.kt`, `ShortMate.kt` | Move grading | v0.1 | Explicit | Same labels so imported reviews match; show confidence |
| F5 | Label totals per side, tap to jump to the first example | GameSummaryScreen `total_W_*` | Navigate by label | v0.1 | Explicit | Step through all moves with a label |
| F6 | Key moments: critical, turning points, missed opportunities, strong decisions, defence, conversion | `GameReport`, `rep_*` | Focus on decisive moments | v0.1 | Explicit | — |
| F7 | Clock per move (time used / left), clock reliability | `K/analysis/ReviewClock.kt`, `review_decision` | Time-management insight | v0.1 | Implied | Time-use chart |
| F8 | Opening name at each move, departure from theory | `K/analysis/OpeningBook.kt`, `OpeningTheory.kt` | Know where theory ended | v0.1 | Implied | — |
| F9 | Move review card: headline ("Nf3 is a mistake"), best move, explain more/less, arrows (best/reply/attack/defence) with legend, hide arrows | `UI/BoardScreen.kt`, `UI/ReviewTeaching.kt`, `UI/MoveTeaching.kt` | Understand each move | v0.1 | Explicit | — |
| F10 | Demonstrations: show better line, show the reply, best defence, try an alternative; autoplay | `K/analysis/Explainer.kt` (BEST_LINE, REFUTATION, BEST_DEFENCE, ALTERNATIVE) | Lines played out on the board | v0.1 | Explicit | — |
| F11 | Retry the decision / "Practice this position" from review | `retryDecision`, `cie_practice_position` | Try again where you erred | v0.1 | Explicit (Today: try → feedback) | — |
| F12 | Variation analysis: play your own move in review and get it graded with the same method | `K/review/VariationAnalysis.kt` (MultiPV3, 180k nodes) | "What if I'd played X?" | v0.1 | Implied | — |
| F13 | Return to the played move with clocks; game continuation vs explored line kept separate | `cie_back_move`, `returnToGame` | Never lose the game record | v0.1 | Implied | — |
| F14 | Quick-then-deep review: labels upgraded, "N labels changed after the deeper check", previous label shown | `rep_superseded`, `rv_previous`, `ux13_changed` | Fast first, accurate later | v0.1 | Implied | — |
| F15 | Saved review editions (view earlier editions; method notes for legacy reports) | `K/review/ReviewEditions.kt`, `review_edition`, `review_page`, `review_run` | Old reviews preserved | v0.2 | MISSING | — |
| F16 | "How labels and accuracy are calculated" method explanation | `rep_method_body`, `p3_engine_judgment_method` | Transparency | v0.1 | MISSING | — |
| F17 | Review diagnostics (engine, pass, depth, nodes, evidence) | `review_diagnostics`, `fx_evidence` | Pro detail | v0.1 | MISSING | Behind a "details" fold |
| F18 | Phone-held analysis rules for imported files ("Where is this game from?" own/published/permitted) | `UI/AnalyzeGame.kt` source dialog, `game.declaredSource` | Unlocks analysis of imported files | v0.1 | MISSING | Ask once per import, not per game |

### G. CIE (Chess understanding layer, the teaching text)
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| G1 | CIE findings per move (VERIFIED / ENGINE / INTERPRETATION certainty; ~60 finding codes: fork, pin, skewer, discovered attack, hanging pieces, king shelter, development, centre, pawn structure, passed pawns, rook files, plans) | `K/understanding/ChessUnderstanding.kt` (cie-1.3) | Explains *why*, not just the score | v0.1 | Implied (polished review) | Port as a tested library; same codes so imported pages render |
| G2 | Decision contrast (played vs best: concedes mating line, allows fork, misses defender, cedes centre…) | `K/understanding/DecisionContrast.kt` | "Why the other move was better" | v0.1 | Implied | — |
| G3 | Decision knowledge (claims with support level, witness lines, open questions) | `K/understanding/DecisionKnowledge.kt` | Grounds coach answers | v0.1 | Implied (coach grounded in engine facts) | — |
| G4 | Combination teaching (discovered, checking fork, intermediate check, promotion, mating net), short-mate proof | `K/review/SequenceTeaching.kt`, `K/understanding/MoveSequence.kt`, `K/analysis/ShortMate.kt` | Step-by-step forcing lines | v0.1 | Implied | — |
| G5 | Bilingual review language (EN + MSA): terminal draws, tablebase outcome, search disagreement, forced move, pin primer for <1400 | `K/review/ReviewLanguage.kt`, `GameEducation.kt` | Readable explanations in both languages | v0.1 | Implied | — |
| G6 | Game story (opening → balance → biggest swing → finish → practice suggestion) | `K/review/GameStory.kt` | Narrative summary without AI | v0.1 | Implied | — |
| G7 | Concept library (pin, fork, defence, initiative, centre, mobility, investment, passed pawn, pawn chain, conversion, exact ending, repetition) | `K/understanding/ConceptLibrary.kt` | Inline concept definitions | v0.3 | Implied (courses) | Link concepts to lessons |
| G8 | Quick move lessons while the engine runs (allows mate, captures, checks, defends…) | `K/analysis/MoveLesson.kt` | Instant explanation before the engine finishes | v0.1 | Implied | — |
| G9 | Archive knowledge upgrade (backfill new explanations into saved reviews without re-searching) | `K/work/Background.kt` (`cie-backfill`), `cie_knowledge_*` | Old reviews get new teaching for free | v0.2 | MISSING | — |

### H. Profile, Me, insights, ratings
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| H1 | Me screen tabs Progress / Decisions / Study; games count, W/D/L | `UI/Destinations.kt` MeDestination | Personal dashboard | v0.1 | Explicit (profile v1) | — |
| H2 | Lifetime move-label counters with drill-down to examples (lifetime / last N days) | `UI/ClassificationHistory.kt`, `ClassificationHistoryDao` | "How often do I blunder?" with real examples | v0.1 | Explicit | — |
| H3 | Recurring patterns (11 themes: en prise, allowed fork/mate, missed mate/material, time pressure…) with examples | `K/analysis/PersonalProfile.kt`, `UI/ProfileScreen.kt` | Weakness detection | v0.1 | Explicit | Feeds FSRS (v0.2) |
| H4 | "Patterns on your boards" (CIE findings: double attacks, pins, loose pieces, mate in one…) | `obs_*` strings, `player_metric` | Strategic pattern counts | v0.1 | Implied | — |
| H5 | Phase accuracy, accuracy by time control, last-10 trend | `UI/ProfileScreen.kt`, `in_*` | Where errors happen | v0.1 | Explicit | — |
| H6 | Opening record (G/W/D/L per opening) + replies at a position | ProfileScreen `profile_openings` | Which openings work for Ali | v0.1 | Implied | — |
| H7 | Clock pressure (errors with low time vs regular) | `profile_pressure` | Time-trouble insight | v0.1 | Implied | — |
| H8 | Keeping an advantage (episodes ≥80 lost) + punishing opponent errors | `profile_advantage`, `in_punished` | Conversion skill | v0.1 | Implied | — |
| H9 | Recent form (matched 20 vs 20 with interval) | `profile_form_*` | Statistically honest trend | v0.2 | MISSING | — |
| H10 | Learning priorities / "What to study next" | `profile_targets`, `coach_next_study` | Turns stats into tasks | v0.1 | Explicit (Today) | — |
| H11 | Profile filters (all / last 90 days, scope) and coverage line | `profile_all`, `profile_recent`, `coverage_*` | Control the sample | v0.1 | Implied | — |
| H12 | Rating card: published rating + RD, game-time rating history, results vs stronger/equal/weaker (±100) | `UI/RatingCard.kt`, `RatingIntelligence.kt` | Rating context | v0.1 | Implied | Chart |
| H13 | Training record (attempt counts unaided/hinted/revealed) | MeDestination, `attempt` | Honest practice log | v0.1 | Implied | — |
| H14 | Coach memory list with basis (You said / Measured / Hypothesis) | MeDestination `ux_coach_memory`, `coach_memory` | See what the coach remembers | v0.2 | Explicit (coach memory) | Edit/delete entries |

### I. Training: exercises, academy, practice games
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| I1 | Personal exercises from own Blunders/Mistakes/Missed chances (1–2 steps, ±3 points accepted, superseded when deeper review disagrees) | `GameAnalyzer.buildExercises`, `personal_exercise` | Practise your own mistakes | v0.1 | Explicit (Today: real moments) | Mix with themed Lichess puzzles |
| I2 | Practice screen: hint, show solution, retry, open the game | `UI/P2Screens.kt` PracticeScreen, `pr_*` | Solve flow | v0.1 | Explicit | — |
| I3 | Next exercise on Home/Train; exercise list (new / tried / solved, from game / from coach) | TrainDestination | Daily training | v0.1 | Explicit | — |
| I4 | Academy lessons: explanation steps → guided practice → independent assessment; hint confirmation; feedback with refutation | `UI/LessonScreens.kt`, `K/content/ContentPack.kt`, `ExerciseJudge.kt`, `assets/packs/seed-v1.json` (2 units: mating net, double attack) | Structured lessons | v0.3 | Explicit (courses) | Real curriculum (stage A 700→1000) |
| I5 | Attempt honesty: unaided first try / after retries / hinted / revealed; "first time you met this kind of position" | `attempt`, `attempt_event`, Progress screen | Honest mastery tracking | v0.2 | Explicit (FSRS) | FSRS scheduling on top |
| I6 | Content review status (rules-checked, teacher-reviewed) | `review_proof_*`, `review_teaching_*` | Trust in content | v0.3 | Implied | — |
| I7 | Practice game vs phone engine, levels 1–8, choose colour, from start or "Play from here", ask coach during the game | `UI/Destinations.kt` PlaySetupDialog, `startPlay`, `setLevel` | Play training games | **v0.2** (proposed; plan has v0.5) | Implied (v0.5 simulation) | Ship plain engine levels in v0.2; replace with Maia-calibrated opponents in v0.5 |
| I8 | Exercise hints by motif (mate, fork, pin, discovered, check, capture, undefended, promote) | `hint_*`, `AgentTools.hintFor` | Graduated hints | v0.1 | Implied | — |

### J. Openings
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| J1 | Opening explorer/catalog (Lichess chess-openings CC0, name/ECO search, transpositions, continuations) | `UI/OpeningExplorer.kt`, `K/intelligence/IntelligenceLibrary.kt`, `assets/intelligence-v3.db` | Find and browse openings | v0.4 | Explicit | — |
| J2 | Human replies sample (Lichess rated Rapid/Blitz, filters: speed, clock, rating bands, dates; Wilson 95% intervals; player-balanced %) | `UI/HumanReplies.kt`, IntelligenceLibrary | "How players respond" with honest statistics | v0.4 | Explicit (explorer response %) | Live Lichess explorer (masters + rating bands) plus the offline sample |
| J3 | Compare with your own moves / moves against you at the same position | `p3_your_replies`, `p3_against_you`, `PersonalIntelligence` | Personal opening tree | v0.4 | Implied | — |
| J4 | Repertoire White/Black: save move order, edit, remove, recall drill with due dates (spaced) | `repertoire_line` (dueAt, repetitions), OpeningExplorer | Build and retain a repertoire | v0.4 | Implied | FSRS from v0.2 applied to repertoire |
| J5 | Opening guides: plans and pitfalls, traps with defences (13 openings, 8 plan lines), guided play-through | `K/intelligence/OpeningGuides.kt` | Opening understanding | v0.4 | Implied | More openings, tied to Ali's games |
| J6 | Repertoire match shown in review ("Repertoire · line at ply N") | `p3_repertoire_match` | See where you left prep | v0.4 | Implied | — |
| J7 | Arabic opening names (~30 families) | `K/analysis/OpeningNames.kt` | Localised names | v0.1 | Implied | Full Arabic names for the catalog |

### K. Opponents and preparation
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| K1 | Opponents: add a Chess.com user, refresh completed games, openings as White/Black, results, head-to-head | `UI/OpponentsScreen.kt`, OPPONENT-role `source_account` | Scout an opponent | v0.4 | Explicit | — |
| K2 | Opponent local review (permission) → observed mistakes/strengths, reviewed decisions | `p3_opp_local_review`, `PreparationOpponent.kt` | Find their weaknesses | v0.4 | Explicit | — |
| K3 | Opponent clock profile (median move time, low-time errors) | `PersonalIntelligence` clock samples | Time tendencies | v0.4 | Implied | — |
| K4 | Share opponent aggregates with the coach (consent) | `p3_opp_coach_scope`, `chesskey-opponent-consent` prefs | Coach helps prep | v0.4 | Implied | — |
| K5 | **[WIP]** Preparation Center: projects (side, Lichess sample / my Chess.com opponents / one opponent, speed, clock, rating range, dates, latest N games, goal main/sidelines/tactics), resume at bookmark | `UI/PreparationCenter.kt`, `PreparationController.kt` (`prep-1` prefs), `K/intelligence/Preparation.kt` | Prepare for a game | v0.4 | Implied | — |
| K6 | **[WIP]** Preparation board: opponent plays most-observed or less frequent replies, tested reply, recall without hints, revisit missed moves, add line to repertoire, compare engine lines | `UI/PreparationBoard.kt`, `choosePreparation` | Rehearse branching plans | v0.4 (simulation depth v0.5) | Implied | Maia replies in v0.5 |
| K7 | Opponent link from Train | TrainDestination `train_opponents` | Entry point | v0.4 | Explicit | — |

### L. Endgames
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| L1 | Lichess Syzygy tablebase check with consent (WDL, DTZ, cursed/blessed, preserving moves) | `K/intelligence/Tablebase.kt`, `UI/TablebasePanel.kt` | Exact endgame truth | v0.6 | Explicit | — |
| L2 | Tablebase-verified grading in reviews | `GameAnalyzer` EndgameComparison, state TABLEBASE_VERIFIED | Correct endgame labels | v0.1 (display imported) / v0.6 (compute) | Explicit (v0.6) | — |

### M. AI coach
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| M1 | Coach chat with threads (new, resume, archive/delete), suggestion chips, Arabic/English auto-detect | `UI/CoachScreen.kt`, `K/coach/agent/CoachAgent.kt`, `coach_thread`, `coach_message` | Talk to a personal coach | v0.1 | Explicit (Ask the coach) | — |
| M2 | Shared board in chat (coach sees and moves on a board; move sounds) | CoachScreen `ux_shared_board`, `boardMove` | Board-grounded conversation | v0.1 | Explicit | — |
| M3 | Agent tools: board, check moves, analyze position (quick/deep, up to 5 candidates), engines | `K/coach/agent/AgentTools.kt` `get_board`, `check_moves`, `analyze_position`, `get_engines` | Grounded answers | v0.1 | Explicit (tool-grounded) | — |
| M4 | Agent tools: games and profile (`search_games`, `get_game`, `get_move`, `get_game_analysis`, `get_profile`, `find_examples`, `open_game`) | AgentTools | Coach knows Ali's games | v0.1 | Explicit | — |
| M5 | Agent tools: CIE knowledge (`get_decision_knowledge`, `inspect_claim`, `test_combination_reply`, `compare_branches`, `request_verification`, `present_verified_line`, `understand_position`) | AgentTools | Verified explanations | v0.2 | Explicit (harness depth) | — |
| M6 | Agent tools: actions (`create_exercise`, `save_study`, `start_practice_game`, `show_board` with arrows/highlights) with result cards | AgentTools, `AgentCard` | Coach creates exercises, studies, games | v0.2 | Explicit (harness depth) | — |
| M7 | Agent tools: memory (`remember`, `recall`; goal/preference/self-report/plan/correction/observation; supersede) | AgentTools, `coach_memory` | Long-term coach memory | v0.2 | Explicit | — |
| M8 | Agent tools: openings & prep (`get_opening`, `get_human_replies`, `prepare`, `get_repertoire`, `get_opponent_profile`) | AgentTools | Coach helps with openings/prep | v0.4 | Explicit | — |
| M9 | Agent tools: `get_tablebase`, `list_training` | AgentTools | Endgame & training awareness | v0.6 / v0.2 | Explicit | — |
| M10 | AI game review (bounded tool turn; how the game went, turning point, lessons; tappable move citations; cached per revision/model/language) | `K/coach/agent/GameSummarizer.kt`, `game_summary`, `game_report_request` | Written review of each game | v0.1 | Implied (polished review + coach) | — |
| M11 | AI move explanation ("Ask for an AI note"; reply discarded if it names a move outside the evidence) | `K/coach/agent/MoveNarrator.kt`, `move_explanation` | 2–4 sentence AI note per move | v0.1 | Implied | — |
| M12 | Optional auto AI report after deep analysis + daily AI limit (default 30) | `UI/NarrationSettings.kt`, `chesskey-narrator` prefs | Cost control | v0.1 | MISSING | — |
| M13 | Coach initiative card after analysis (errors, turning point, recurring theme ≥3 games/90 d, accuracy vs average, exercises ready) | `K/coach/agent/CoachInitiative.kt`, `UI/InitiativeCard.kt` | Proactive coaching | v0.2 | Explicit ("did it repeat?") | — |
| M14 | Coach in review: ask about this position/move, "Explain more", conversation per game, voice ask | `UI/ReviewCoach.kt`, `askInReview` | Ask in context | v0.1 | Explicit | — |
| M15 | Reply verification: unverified move mentions flagged; unverifiable paragraphs withheld; details (model, tools used, shared data) | `K/coach/CoachReply.kt`, `MoveMentions`, `ux_d_*` | Trustworthy answers | v0.1 | Explicit (grounded) | Make verification visible but quiet |
| M16 | Offline / no-key coach (rule-based: "Why is this move X?", "Try my own move", intent question "What were you trying to do?", corrections saved) | `K/coach/CoachLesson.kt`, `CoachConversation.kt`, `coach_turn`, `co_*` strings | Coaching without a model | v0.1 | Explicit ("works fully without a key") | Template voice covering all of Shah, not one screen |
| M17 | Provider/model/effort selection (OpenAI, Anthropic; effort none…max; price shown) | `UI/CoachSettings.kt`, `K/coach/HostedCoachSettings.kt` | Choose AI | v0.1 | Explicit | Add max tokens/temperature (plan), test connection |
| M18 | API key add/replace/remove + "Save and test key" (models returned) | CoachSettings, `CF/worker.mjs` `/v1/owner/set-key` | Key management | v0.1 | Explicit (Keystore) | Key stays in Android Keystore on the phone, with no gateway in between |
| M19 | **Spending limits** (total / per session / per request USD, validity days), usage (settled vs reserved), pause spending, per-model approval | CoachSettings `coach_budget*`, `CF/store.mjs`, D1 `grant_scope`, `route_usage`, `session_usage`, `charge` | Never overspend on AI | v0.1 | MISSING | Local token/cost meter + caps enforced on the phone |
| M20 | Privacy & consent: per-provider "Allow and send", history-sharing toggle per model, "What the coach can see" panel | CoachScreen `ux_privacy*`, `allowProvider`, `/v1/owner/history-consent` | Ali controls what leaves the phone | v0.1 | MISSING | One clear switch + per-turn "shared this turn" line |
| M21 | Data minimizer: Ali's handle → "the-student", opponents pseudonymised, URLs and "chess.com" stripped; names restored locally | `CoachAgent` Minimizer | Privacy toward the AI provider | v0.1 | MISSING | — |
| M22 | Gateway pairing by invitation (`chesskey-coach-1.`), up to 4 devices, token renewal | `K/coach/CoachGateway.kt`, `CF/store.mjs` | One key/budget shared across devices | v1.0 | MISSING | Optional own-proxy/custom base-URL field in v0.1 AI settings covers self-hosting |
| M23 | Turn controls: stop/cancel, continue after round limit, retry, activity line (tool being used) | CoachScreen `ux_act_*`, `ux_n_*` | Responsive chat | v0.1 | Implied | Streaming replies |
| M24 | Copy coach diagnostics / coach trace (rounds, tokens, tools; no content) | `K/coach/CoachTrace.kt`, `coach_copy_diagnostics` | Debugging the coach | v0.1 | MISSING | — |
| M25 | Coach student evidence (anonymised totals, themes, goal, self-reported rating) | `K/coach/CoachStudentEvidence.kt` | Personal context for the model | v0.2 | Explicit (player model) | — |

### N. Notifications and background
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| N1 | Coach study notifications (channel `coach-study`, off by default, ≤1/day, "recurring pattern" or "new analysis ready", hidden on lock screen) | `K/work/CoachNotifications.kt`, setting `coach_notifications` | Gentle nudges | v0.2 | MISSING | Daily-session reminder at chosen time |
| N2 | Background workers (sync 1 h, analysis recovery 15 min, analysis slices) | `K/work/Background.kt` | Hands-free archive | v0.1 | MISSING | — |

### O. Audio and voice
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| O1 | Board sounds: move, capture, check, mate, correct, incorrect (each toggleable) | `K/audio/StudyAudio.kt`, `res/raw/*.wav`, `UI/AudioSettings.kt` | Audio feedback | v0.1 | MISSING | — |
| O2 | TTS narration of reviews and coach replies (offline voice per language, speed, pause/resume, sentence-synced board cues) | StudyAudio, `review_listen` | Listen to explanations | v0.6 | Explicit (voice) | — |
| O3 | Voice input in coach ("Speak") | CoachScreen `ux_voice_input` | Talk instead of type | v0.6 | Explicit (voice) | Could arrive earlier: Android speech-to-text is cheap |

### P. Updates and distribution
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| P1 | In-app updater: check on open (≤ every 4 h) and manually, What's new (EN/AR), download progress, verify, Android installer, "Later" | `K/update/AppUpdates.kt`, `UI/UpdateUi.kt` | Stay current | v0.1 | Explicit | Works without pairing to a gateway (public stable link) |
| P2 | Signed manifest (ECDSA P-256), chunked resumable download with per-chunk SHA-256, signer/package/downgrade checks | `K/update/ReleaseManifest.kt`, `CF/worker.mjs` `/v1/release/*` | Safe updates | v0.1 | Implied | Keep the signature check, then also rely on the APK signature |
| P3 | One-command signed release + publish (staged upload, atomic commit) | `tools/build-release.ps1`, `tools/release/publish.mjs` | Developer side | v0.1 | Explicit (publish script) | — |

### Q. Desktop worker (Windows PC)
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| Q1 | Per-user installer, Start-menu shortcut, start with Windows, rollback | `DW/install.py`, `tools/build-worker.ps1` | Easy PC setup | v0.6 | MISSING | Signed installer, auto-update |
| Q2 | Stockfish 19 NNUE on PC (pinned binary + net) | `DW/worker.py`, `K/engine/DesktopEngine.kt` | Much stronger/faster analysis | v0.6 | MISSING | — |
| Q3 | Pair phone by QR / invitation (`CKW1.`), camera scan or paste, LAN discovery (UDP), pinned TLS, forget PC | `DW/worker.py`, `UI/WorkerQrScanner.kt`, `UI/DesktopSettings.kt` | Connect phone and PC | v0.6 | MISSING | — |
| Q4 | Away from home via private Tailscale (embedded tsnet), copy remote address | `DW/relay.py`, `DW/remote/main.go`, `ra_remote_*` | Use the PC from anywhere | v0.6 | MISSING | — |
| Q5 | Resource limits: threads, hash, duty cycle, analysis hours, AC-power-only, pause, deep-search nodes, parallel archive searches | `DW/tray.py` Settings tab, `worker.json` | PC stays usable | v0.6 | MISSING | — |
| Q6 | Activity dashboard: per-game progress, PC vs phone-synced positions, ETA, nodes/s, CPU/RAM, latency; pause/resume all or archive only; prioritise; retry | `DW/dashboard.py` | Visibility on the PC | v0.6 | MISSING | — |
| Q7 | Live board analysis on the PC (`/v1/search`, MultiPV ≤16, results cache) | `DW/worker.py`, interactive route PC | Strong live analysis from the phone | v0.6 | MISSING | — |
| Q8 | Archive game reviews on the PC (Quick/Standard/Deep/Maximum strategies, adaptive verification, checkpoints, priority queue ≤24 jobs) | `DW/archive.py` | Bulk deep reviews | v0.6 | MISSING | — |
| Q9 | Phone-side PC status (paused, AC, schedule, verifying, priority, ETA, retry) and permission per account ("Use my PC for Chess.com / Lichess games") | `UI/GameAnalysisControls.kt`, `strings_desktop_work.xml`, DESKTOP_ENGINE grant | Know what the PC is doing | v0.6 | MISSING | — |
| Q10 | Arabic UI for the worker window | `DW/language.py` | Bilingual PC app | v0.6 | MISSING | — |

### R. Cloud / gateway (server side)
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| R1 | Cloudflare gateway: provider calls for OpenAI/Anthropic (Responses/Messages API, effort, caching), 3 request formats, ≤12 rounds × 16 calls | `CF/worker.mjs`, `providers.mjs`, `disclosure.mjs`, `teaching.mjs` | AI without exposing the key to the app | v0.1 | Superseded by the plan (direct calls, key in Keystore) | Fewer moving parts; per-provider adapter in the app |
| R2 | Encrypted key vault (AES-GCM) on the gateway | `CF/store.mjs` `provider_key` | Key safety | v0.1 | Superseded (Android Keystore) | — |
| R3 | Spend reservation/settlement ledger (reserve before each round, settle on tokens, auto-pause on overrun) | `CF/store.mjs`, D1 `charge` | Cost safety | v0.1 | MISSING (same as M19) | — |
| R4 | Release channel (owner channel, staged uploads, retired release kept for in-flight downloads) | `CF/worker.mjs` `/v1/release/*`, `/v1/publish/*`, migrations 0003–0004 | Distribution | v0.1 | Explicit (new Cloudflare project) | Public stable link + GitHub fallback |
| R5 | Scheduled cleanup of expired turn state (cron 5 min) | `CF/worker.mjs` scheduled | Housekeeping | v0.1 | Superseded (the plan keeps no conversation state on a server) | — |
| R6 | Legacy self-hosted Python gateway (Windows launcher menu, DPAPI keys, local pairing code, fixture budgets) | `CG/server.py`, `CG/windows_setup.py`, `Start-Chesskey-Coach.cmd` | Run the coach backend on own PC | v0.1 | MISSING (covered by a "custom endpoint / OpenAI-compatible base URL" field) | — |

### S. Source permissions and policies
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| S1 | Per-source permissions: analyse on phone, analyse whole archive automatically, practice from my positions, PC engine; revocable, recorded | `K/policy/SourceUse.kt`, `source_grant`, AccountScreen `perm_*` | Ali controls what happens with his games | v0.1 | MISSING | One simple permissions page; sensible defaults for own games |
| S2 | Hold reasons with explanation (held import, needs grant, not analysable) | `K/policy/SourcePolicy.kt`, `hold_*`, `ag_hold_*` | Clear why analysis is blocked | v0.1 | MISSING | Fewer holds, clearer wording |
| S3 | Never-allowed purposes (model training, backups off-phone of Chess.com data) | SourceUse TRAINING blocked | Privacy guarantee | v0.1 | MISSING | State it on the privacy page |

### T. Debug and pro tools
| ID | Feature | Where | What it does | Shah | Plan | Better |
|---|---|---|---|---|---|---|
| T1 | Engine diagnostics in About (searches, first-line p50/p95, cold start, cancel-to-idle, stale/illegal lines) | AboutScreen, `EngineClient` stats | Engine health | v0.6 | MISSING (fits "performance") | Hidden developer page |
| T2 | Engine trace CSV | `filesDir/engine-trace.csv` | Field measurements | v0.6 | MISSING | — |
| T3 | Analysis details panel (engine, kind, saved/fresh, score bound, depth, nodes, budget, time, UCI line, status) | `an_d_*` strings, AnalysisCard | Pro detail | v0.1 | Implied | — |
| T4 | Coach connection status check ("Check route status") and legacy gateway settings | `coach_status`, `coach_legacy_settings` | Troubleshooting | v0.1 | Implied (Test connection) | — |

---

## 2. MISSING FROM PLAN, with proposed releases

Plan v2 does not cover the items below. Each needs a line added to PLAN-v2.

| Proposed release | Features | Why this release |
|---|---|---|
| **v0.1** | A5 open/share PGN · B7 accessibility · B8 privacy page · B9 About & licences (GPL needs it) · C2–C4, C6–C8 PGN import (file, paste, encodings, variants, fair-play refusals, originals kept) · C9 new board from FEN · C16 example review · D1–D4, D6, D8 Chess.com link + hourly sync + time classes + bot exclusion + disconnect · E7 background analysis of new games · E8 never downgrade evidence · F16 method explanation · F17 review diagnostics · F18 import-source declaration · M12 daily AI limit / auto AI report · M19 + R3 spending limits and usage meter · M20 consent and history-sharing · M21 data minimizer · M24 coach diagnostics · N2 background workers · O1 board sounds · R6 custom endpoint field · S1–S3 source permissions and holds | Shah v0.1 adds AI and "My games". Without sync, cost caps and consent, v0.1 would do *less* than chesskey and could overspend or overshare. |
| **v0.2** | A6 notification deep link · C13 PGN export (plus new: full library/review export and backup) · D5 quarantine & month reconciliation · D7 alias tracking · D9 Lichess account sync · E6 quality presets & route choice · E9 archive analysis screen · F15 saved review editions · G9 knowledge backfill · H9 recent form trend · N1 study notifications · **I7 practice games vs engine (moved earlier from v0.5)** | All of these depend on the v0.1 archive. Practice games exist in chesskey today, so waiting until v0.5 leaves a long gap. |
| **v0.6** | E10 reanalyse archive as new edition · E11 cloud route (Lichess cloud-eval lookup) · Q1–Q10 the whole Desktop Worker (or a Shah PC companion that speaks the same protocol) · T1–T2 engine diagnostics and trace | Fits "performance". Ali's 300+ reviews are imported in v0.1 and new games are few per day, so the phone (with newer Stockfish) is enough until then. |
| **v1.0** | M22 multi-device pairing with a shared key/budget | Needs a server again. It is optional once keys live in the phone's Keystore. |

**Not product features (no release needed).**
- Test and QA harnesses: `DW/qualify.py`, `DW/qualify_game.py`, `tools/p2plus_emulator.py`, `tools/release/drive_journey.py`, `inspect_apk.py`, `upgrade_drill.py`, `tools/run-*.ps1`, `tools/golden/*`.
- The never-deployed Supabase schema `cloud/001_chesskey.sql`.
- The rejected Render hosting files `cloud/RENDER.md`, `render-paid-reference.yaml`.
- Docker/Caddy files for the legacy gateway: `cloud/compose.yaml`, `managed.compose.yaml`, `Coach.Caddyfile`, `start-coach.sh`.
- The worker manifest signer `tools/release/sign-worker.mjs`. It is internal, but should become part of Q1 if the worker is kept.

---

## 3. Data to import or keep

**Phone, Room database `chesskey.db` (schema v13, 41 tables; `K/data/`).** The phone data cannot be read out today; see key finding 1.

| Priority | Tables | Content | Shah use |
|---|---|---|---|
| **Must (v0.1)** | `game`, `node`, `note`, `original_file` (+ files `filesDir/originals/*.pgn`), `import_batch`, `import_issue` | All games incl. exact PGN, move tree, variations, notes | My games, studies |
| **Must** | `source_account`, `source_alias`, `source_game`, `archive_month`, `source_revision`, `source_issue` | Linked Chess.com/Lichess accounts, every synced game with metadata (colour, ratings, result, bot flag, time class), raw source JSON | Continue incremental sync without re-downloading; bot exclusion |
| **Must** | `game_review`, `move_review`, `review_run`, `review_root`, `review_decision`, `position_eval`, `analysis_job`, `analysis` | The 300+ analyses: accuracy, labels, per-ply engine lines (MultiPV, depth, nodes), clocks, openings, run configs | "Import, don't re-analyse" |
| **Must** | `review_edition`, `review_page`, `player_metric` | CIE teaching pages (EN/AR text, arrows, findings) per edition, per-side finding counts | Polished review + profile without recomputing |
| **Must** | `personal_exercise`, `attempt`, `attempt_event` | Exercises from Ali's mistakes and his full solve history | Today, FSRS seed |
| **Must** | `coach_thread`, `coach_message`, `coach_memory`, `coach_turn` | Coach conversations, memory (with basis), early-coach answers/corrections | Coach memory continuity |
| **Should** | `move_explanation`, `game_summary`, `game_report_request` | Paid AI explanations and AI game reviews (already paid for, so don't regenerate) | Show in review |
| **Should** | `repertoire_line`, `branch_knowledge`, `rating_snapshot` | Repertoire with recall schedule, saved branch knowledge, rating history | Openings v0.4, Me rating card |
| **Should** | `source_grant`, `profile`, `resume`, `archive_cursor`, `analysis_pause` | Permission decisions, settings (locale, theme, minutes, goal), resume point | Settings carry-over |

**Phone, SharedPreferences (`/data/data/org.chesskey.study/shared_prefs/`).**
- `chesskey-ux`: board theme, eval bar.
- `chesskey-audio`: sounds, narration, voice, speed.
- `chesskey-narrator`: AI notes on/off, daily limit.
- `chesskey-coach`: gateway route, model, effort, consents. The device token is Keystore-encrypted and **not transferable**.
- `chesskey-coach-notifications`.
- `chesskey-initiative`: dismissed cards.
- `chesskey-desktop`: PC pairing and routes.
- `chesskey-opponent-consent`.
- `chesskey-tablebase-v1`: cached tablebase answers.
- `prep-1`: [WIP] preparation projects.
- `chesskey-workspace`: last board.
- `chesskey-analysis-runs`.
- `chesskey-updates`.
- `cie-backfill`.

Worth importing: settings, consents, opponent consents, preparation projects and the tablebase cache. Pairing tokens cannot be transferred and should be recreated.

**Phone, other files.**
- `filesDir/originals/`: must import.
- `filesDir/nnue/`, `noBackupFilesDir/intelligence-v3.db`, `noBackupFilesDir/updates/`: bundled or regenerable, so skip.
- `filesDir/engine-trace.csv`: diagnostics only.

**Desktop worker (`%LOCALAPPDATA%\Chesskey\Worker\`).**
- `archive.db` (`task`, `checkpoint`, `position_receipt`, `delivered`, `foreground_focus`) holds only in-flight jobs (≤24 h). It does **not** keep the archive. Import only checkpoints of unfinished games, if any.
- `results.db` (`answer`) holds the last 128 board searches. Skip.
- `worker.json` holds limits and the hashed phone token. Shah can copy the limits only if it keeps the worker.
- Also present: `worker.crt`/`.key`, `remote\` (Tailscale node state), `ui-language.txt`. Keep these only if the worker is reused.

**Cloud (Cloudflare D1 `chesskey-gateway-state`).**
- `charge` is the AI spend ledger; the 30 Nov backup has 153 rows. Import it as AI usage history if Shah shows lifetime spend.
- `grant_scope`, `route_usage`, `session_usage` hold the budgets and totals. Import the budget values as Shah's default caps.
- `history_consent` holds the consent decisions.
- `provider_key` holds Ali's encrypted API keys. **Never export these.** Ali re-enters keys in Shah himself.
- Release tables are not needed.
- Local copies exist in `cloud/cloudflare/.wrangler/d1-backup-*.sql`. They are old and contain key envelopes, so treat them as sensitive.

**Repo data, not user data.** Shah can reuse these under their licences:
- `assets/intelligence-v3.db` (83.6 MB): Lichess openings CC0 + human sample.
- `resources/chesskey/opening-theory.tsv.gz`, `preparation.tsv.gz`.
- `assets/packs/seed-v1.json` (2 lessons).
- `res/raw/*.wav` (6 sounds; generated by `tools/make_board_sounds.py`).

**Private archive.** `private\owner-archive.sqlite3` exists. I did **not** open it, as instructed. It may be the easiest import source if Ali allows it.
