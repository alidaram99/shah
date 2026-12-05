# Chess.com (Android) benchmark → «شاه / Shah»

_Research worker for Miro, 2026-12-06. Public sources only. Nothing was copied: no assets, names, colours or screens. Feature **concepts** are compared, and Shah's versions must use original names and visuals._

**Scope rule (from STATUS.md, Ali 01:49):** Shah = chesskey features ∪ Chess.com features/experience. Chess.com stays the place Ali plays humans. Shah is where he learns. UX quality is a first-class requirement.

**Plan mapped against:** `C:\Users\PREDATOR\AppData\Local\mirokey\default\work\own\chess-academy\PLAN-v2.md` (v0.1 → v1.0), read together with the detailed PLAN.md. Where an item overlaps the chesskey parity inventory (`work\090363d0…\FEATURE-PARITY.md`), the parity row ID is given (e.g. *FP-I7*) so the two lists can be merged without double-counting.

### Evidence tags (how sure each fact is)
- **[H]** Chess.com help-centre article, fetched and read in this run (most pages say "updated" in 2026).
- **[C]** Chess.com product changelog "What's new" (updated 2026-12-01) or a Chess.com article, fetched and read.
- **[S]** Search-engine summary of a Chess.com/Lichess page. The page itself was not opened, so treat as likely but unverified.
- **[F]** Forum post, user review or third-party blog. This is opinion or anecdote.
- **[K]** My background knowledge, not re-verified in this run. Mostly Lichess, whose pages returned HTTP 403 to the fetcher.

### Status legend (last column)
- **IN PLAN vX**: PLAN-v2/PLAN.md already covers it.
- **MISSING → vX**: not in the plan. The release given is my proposal.
- **PARTIAL vX + MISSING → vY**: the plan covers part of it. The named part is missing.
- **OUT OF SCOPE**: deliberately excluded. The reason is given, and so is how Shah still covers the underlying need.

---

## 1. Feature table

### A. Play

| # | Feature | Chess.com behaviour | UX notes: good / weak | Paywalled? | Shah |
|---|---|---|---|---|---|
| A1 | **Online play vs humans (Live)** | Bullet (<3 min), Blitz (~3–10), Rapid (>10, e.g. 10+0, 15+10, 30+0), custom controls. Category is set by base + 40×increment [S]. New "Don't Stall" reminder before re-queueing after flagging (Dec 2026) [C]. Multiple premoves (iOS only, Nov 2026) [C]. | Good: one big Play button, last time control remembered, instant pairing, strong clock/move sounds. Weak: ads between games on free accounts [F]; tilt loops (instant "new game"). | Free (ads for Basic [F]) | **OUT OF SCOPE.** Real-time play is a server product (matchmaking, ratings, anti-cheat, a community of millions). Ali has said Chess.com stays for play. **Covered by:** (1) importing and syncing his Chess.com games (IN PLAN v0.1 import; ongoing sync is *FP-D1–D3*, MISSING → v0.1); (2) a "Play a Rapid game" step in the daily session that opens the Chess.com app via an Android intent or link (IN PLAN v0.2 4-step session; the deep link itself is MISSING → v0.2); (3) human-like Maia bots for practice (v0.5). Shah never assists a game in progress (fair-play rule, *FP-C7*). |
| A2 | **Daily (correspondence) chess** | Days per move. Reminders 8 h after a game starts with no move and 30 min before timeout (Nov 2026) [C]. "Program" conditional moves (Play listing, Dec 2026) [S]. Option to play as Black when challenging a friend (Feb 2026) [C]. Home-screen Daily widget (iOS) [C]. | Good: low-pressure format for learners. Weak: nothing for learners specifically. | Free | **OUT OF SCOPE.** Server-side and human-vs-human. Ali's Daily games still import and get reviewed (v0.1 import / sync). |
| A3 | **Play a friend (challenge link / username)** | Challenge by username or link, with colour and time control [S/K]. | Good: share link and play. | Free | **OUT OF SCOPE** for online play (server). **MISSING → v1.0:** local *pass-and-play on one phone* (two humans, one board, optional clock). This is cheap and lets Ali show a friend a position or play over the board at home. |
| A4 | **Play vs bots** | 100+ personalities on Komodo [H]. Bands: Beginner 15 bots (250–850), Intermediate 15 (1000–1400), Advanced 20 (1500–2100), Master 10 (2200–2450) [H]. "Engine" option 250–3200 [H]. Adaptive bots adjust strength mid-game [H]. New bot sets almost monthly, e.g. "Endgame Heroes" Dec 2026 [C]. A "New to Chess" beginner bot group (Jul 2026) [S]. Bot Challenges with points and rewards (Jul 2026) [C]. Bot games are always unrated [H]. Bots reportedly work offline once logged in [F]. | Good: personality, chat and avatar make losing feel friendly, with a clear strength ladder. **Weak for Ali specifically:** bots don't play like humans. Ali beats ~1600 bots but loses to weaker humans (BRIEF.md). Bot strength numbers don't transfer to real games. | Some bots locked for Basic. Free tier has "20+" personalities, Gold 100+ [H, from page summary] | **PARTIAL v0.5** (Maia human-like opponents) **+ MISSING → v0.2:** plain engine levels with colour choice and "play from this position". This matches *FP-I7*'s proposal to move practice games to v0.2. Shah's edge: v0.5 opponents are calibrated to *human* 600–1200 play, not engine strength with a personality skin. |
| A5 | **Bot assistance modes** | Toggles: Bot Chat, Evaluation Bar, **Threat Arrows** (red, your pieces in danger), **Suggestion Arrows** (green), **Move Feedback** (compared with the best move), Engine lines [H]. Hints and undos are scored with "crowns": none = 3, 1–3 = 2, 4+ = 1 [H]. On mobile the modes are Challenge 3, Friendly 2, Assisted/Custom 1 [H]. Undo in bot events (iOS) [C]. | **Excellent pattern:** the learner chooses the training wheels, and crowns reward taking them off. Threat arrows directly train the 600–1000 skill gap (unseen threats). | Free with bots | **MISSING → v0.2** (alongside A4 engine play): threat highlight, "is my piece safe?" hint, takeback, move feedback after each move, and a "no help" badge. Shah's threat arrows reuse the v0.1 **null-move threat detector**, so the same truth drives review and play. |
| A6 | **Play Coach / Play vs Coach** | An AI opponent that coaches during the game: move-by-move tips, written hints on demand, takebacks and retries, and coaching that adapts to level [S]. Voiced by celebrity voices via ElevenLabs [S]. Skills were added to Play Coach in Oct 2026 [C]. | Good: learning while playing, with immediate "why". Weak: limited free access, generic tips [F]. | Free: "1 game vs Coach per month"; Gold and up unlimited [H, page summary, verify] | **PARTIAL v0.5** (simulation) **+ v0.1** (Ask the coach) **→ MISSING → v0.5:** "Coached game" mode, a Maia opponent with live coach commentary grounded in engine facts and **the player's own recurring mistakes** (from the v0.2 player model). Unlimited and free. |
| A7 | **Time controls / clock in Shah's own games** | See A1. | Clock UX: a large active-side clock, a low-time colour change and tick sound. | — | **MISSING → v0.2** (with bot play): optional clock with 10+5 as the default (Ali's habit), and no clock by default in training. Time-class filter for imports = *FP-D4* (MISSING → v0.1). |
| A8 | Variants (960, etc.), Odds chess, Simuls, Solo Chess, Leagues, Events | Listed in the Chess.com features guide (Oct 2026) [C]. | Fun and community-driven. | Mixed | **OUT OF SCOPE.** These don't serve a 600–1000 improvement goal, and most need a server. Possible 960 bot play in v1.0+ only if Ali asks. |

### B. Game Review (the core comparison)

| # | Feature | Chess.com behaviour | UX notes: good / weak | Paywalled? | Shah |
|---|---|---|---|---|---|
| B1 | **Entry point** | A green "Game Review" button on the game-over pop-up [H]. The game-over screen runs a fast analysis, and the full review can relabel moves (e.g. a "Brilliant" may disappear) [S]. Brilliant verification on the game-over screen improved in Oct 2026 [C]. | Good: zero friction, 1 tap from game end. Weak: labels flip between the summary and the review, which undermines trust. | Free entry | **IN PLAN v0.1** (import → My games → review). **MISSING → v0.2:** a "new game analysed" notification card ("Your game vs X: 1 key moment, try it?"), which gives the same 1-tap entry even though play happens on Chess.com. Shah shows labels only after a full analysis, so they never flip. |
| B2 | **Move classifications** | Brilliant, Great, Best, Excellent, Good, Book, Inaccuracy, Mistake, **Miss**, Blunder [H]. Based on *expected points lost*, which depend on player rating: Best 0, Excellent ≤0.02, Good ≤0.05, Inaccuracy ≤0.10, Mistake ≤0.20, Blunder >0.20 [H]. Great = the move that changed the outcome or the only good move. Brilliant = a sound piece sacrifice that isn't already winning. **Both bars are lower for newer players** [H]. Icon on the board square is optional [H]. | **Very good:** rating-relative thresholds mean a 700 player sees fair labels. "Miss" names the missed punishment, the classic beginner gap. Weak: labels say *what*, not *why*. | Free | **IN PLAN v0.1** (classification in polished review). Shah must: (1) use its own original names, glyphs and colours (the label *concept* is generic, per PLAN.md); (2) apply **rating-relative expected-points thresholds** (MISSING detail → v0.1); (3) pair each icon with a shape, not colour alone (accessibility); (4) link every Mistake/Miss/Blunder to its *cause* type (hanging piece / unseen threat / 2-move tactic) from the v0.1 detectors. |
| B3 | **Accuracy score** | 0–100, how close the moves were to the engine's [H]. | Good: one memorable number. Weak: it is noisy at 700 and easily misread as a rating. | Free | **IN PLAN v0.1** (review). Shah: show it, but lead with *counts that matter at 700* (pieces hung, threats missed) and keep accuracy secondary, as PLAN.md §v0.1-6 intends. |
| B4 | **Evaluation graph** | A "Game Graph" of who was better at each stage. The coach gives a one-line summary [H]. | Good: the story of the game at a glance. Tap to jump [K]. | Free | **IN PLAN v0.1** (eval graph). Add key-moment markers on the graph that are tappable (v0.1). |
| B5 | **Key moments + "Next"** | "Next" jumps between key moves. The first key move is usually the last book move, with the opening name, how often you played it, your results and a suggested course [H]. Option to pause on chosen move types (web, May 2026) [C]. | **Excellent:** skips noise, and the opening is framed with *your* history. | Free | **IN PLAN v0.1** (key moments first; Today shows 3 real moments). Add a "pause on: my mistakes / opponent's mistakes I missed" filter (MISSING detail → v0.1). |
| B6 | **Retry mistakes** | After a key move, tap "Retry" to replay the position and get coach feedback on the new move [H]. | **Excellent:** active recall in the moment. | Free with review (1 review/day for Basic) | **IN PLAN v0.1** as Shah's *core* loop: try → feedback → a **new themed position** (transfer), then **spaced repetition later** (v0.2 FSRS). This goes beyond Chess.com, which retries once and forgets. |
| B7 | **Show the idea** | Speech-bubble actions such as "Show Fork", "Show Lost Piece", "Show Checkmate", "Show Idea", plus a "Best" button. Lines auto-play with a configurable delay [H]. | **Excellent:** the concrete punishment line animates on the board, so no notation reading is needed. | Free | **IN PLAN v0.1** (arrows, highlights, 1–2 sentences, no forced notation). Make "show the punishment" and "show what they threatened" one-tap auto-plays with a speed setting. |
| B8 | **Coach explanations (text + avatar + voice)** | A coach bubble on every move with an avatar you can choose. Feedback can be read aloud, and the speaker icon mutes it [H]. An animated coach in Puzzles and Lessons (Jul 2026) [C]. A user review says the coach voice lowers their music after the game until the app is closed [S]. Explanations are often called generic or wrong, e.g. a tactical threat explained as "development", or a hanging bishop called strong [F]. | Good: a friendly persona that lowers anxiety. **Weak:** explanation quality is the #1 complaint, and audio focus is handled badly. | Full coach explanations on all moves = Diamond [H] (page wording conflicts; see Uncertain) | **IN PLAN v0.1** (explanations from verified facts; tool-grounded Ask the coach) **+ v0.6** (on-device Arabic TTS). Shah's edge: free, every move, grounded in engine + threat facts, Arabic-first. MISSING detail → v0.6: request transient audio focus and release it immediately, so Shah never leaves Ali's music ducked. |
| B9 | **Game rating estimate + per-phase performance** | Estimates the rating you played at in this game (not your rating) [H]. The Play listing (Dec 2026) says it also shows how well you played in each stage of the game [S]. | Fun and motivating. Weak: a single game is very noisy. | Not stated | **MISSING → v0.2:** a "played like ~X" estimate **with an honest range**, plus opening/middlegame/endgame quality, aggregated across games in profile (one game alone is too noisy). |
| B10 | **Skills** | Skill points earned in Game Review and Play Coach (Oct 2026). Each skill has an info card with a diagram and why it matters. It can be hidden [H/C]. | Good: turns review into progression. | Not stated | **IN PLAN v0.2** as the **player model** (what he knows, what repeats, what is due). Shah's skills must be *evidence-based* (from his games and retries), not points for viewing. |
| B11 | **Report Card / Takeaways** | Takeaways and a Report Card in Game Review (Jul 2026, web) [C]. Contents not read in this run. | A summary at the end of review. | Unknown | **IN PLAN v0.1** (key moments first) **→ make explicit (MISSING detail → v0.1):** each review ends with "1 thing to remember" plus a button to practise it now. |
| B12 | **Review settings** | Gear → Interface → Review: show arrows, highlight key moves for (me/opponent/both), classification on board, **autoplay show-moves + delay**, coach avatar, course recommendations, skills, **show time spent on move** [H]. | Good: in-context settings, reachable from the review itself. | Free | **MISSING → v0.1:** a review gear with the same *categories* (arrows, labels on board, autoplay speed, whose moves to highlight, time per move). |
| B13 | **Time spent per move** | A review setting (see B12) [H]. A forum user wants "how often do I lose on time with a winning position?", which suggests it isn't offered [F]. | Hidden in a setting, and not turned into a lesson. | — | **MISSING → v0.1:** show clock-per-move from the `%clk` tags in Chess.com PGNs, and **v0.2** patterns ("you spent 3 min on move 8, then blundered at 0:40"). This is a real 10+5 problem for a 700 player. |
| B14 | **Openings in review** | "Revamp of openings in Game Review" (Oct 2026) [C]. Book moves are labelled, and the opening is named with your history [H]. | — | Free | **IN PLAN v0.4** (openings) **+ v0.1** (name the opening and where you left theory). |
| B15 | **Daily review limit** | Basic members get **1 full Game Review per day** [H/C]. Platinum and Diamond are unlimited [H]. | **Main paywall pain** in user reviews [F]. | Yes | **Shah: unlimited, free, offline** (IN PLAN, a design principle). Imports reuse Ali's 300+ chesskey analyses (PLAN-v2 §1). |

### C. Analysis board

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| C1 | **Analysis board** | Android analysis screen rebuilt with the Openings Explorer built in (Jul 2026) [C]. Mobile has a vertical move list with variations, comments and annotations (Nov 2026) [C]. Self Analysis is free [S]. Depth is adjustable [S]. | Good: explorer + engine + move tree on one screen. | Self analysis free. Cloud Analysis and "Deep/Maximum" engine = Diamond [H] | **MISSING FROM PLAN-v2 → v0.1:** a full analysis/study board (free play from any position, variations, comments, unlimited on-device Stockfish, multi-PV lines; same as *FP-C9*). "Explore from here" from any review move. Explorer panel inside the board → v0.4. |
| C2 | Position setup / FEN / PGN import-export | Custom position via FEN in Practice [H]. PGN download [F]. | — | Free | **MISSING → v0.1** (paste FEN/PGN, visual position editor; *FP-C2, C3, C9*) and **v0.2** (annotated PGN export; *FP-C13*). |
| C3 | Tablebases | "7-Piece Tablebases" listed in the features guide [C]. | Exact endgame truth. | Listed as a feature; tier not read | **IN PLAN v0.6** (Syzygy tablebase API, endgames). |
| C4 | Cloud / deeper analysis | Cloud Analysis is Diamond-only [H]. | — | Diamond | **IN PLAN** via a different route: on-device Stockfish (v0.1) and imported PC-worker analyses (PLAN-v2 §1). PC-worker routing = *FP-E6* (MISSING → v0.2). |

### D. Puzzles

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| D1 | **Rated puzzles** | Rating rises or falls depending on the puzzle's rating vs yours. A correct solve after a hint gives no rating points. An optional stats panel shows puzzle rating, target time, speed bonus, pass rate, attempts and themes. Optional "Puzzle Points" [H]. | Good: immediate right/wrong feedback, the opponent's reply auto-plays, and the rating delta is visible [K]. | **Basic: 3 rated puzzles/day**, unlimited for paid tiers. Resets at local midnight [H] | **PARTIAL v0.1** (a themed Lichess puzzle after each moment) **+ MISSING → v0.2:** an unlimited rated puzzle mode with Shah's own puzzle rating (Glicko), from the Lichess CC0 set, **weighted toward his weakness themes**. Works offline with a downloaded pack. |
| D2 | **Puzzle Rush** | 3 or 5 minutes, solve as many as you can, and **3 wrong answers end the run**. "Survival" mode has no timer and also ends at 3 mistakes. It doesn't affect puzzle rating. The results screen lists every puzzle so you can reopen the failures, with personal and friends leaderboards [H]. | **Excellent pattern:** short, replayable, beat-your-best, with a review of failures. | Basic 1/day (5 on day one) [H] | **MISSING → v0.3:** a timed sprint and a no-timer streak mode under an original name, on easy puzzles of his weak themes. Personal best only. Failures go into the FSRS queue (v0.2). For a 700 player, pattern *speed* is a real lever, so this comes before v0.6 polish. |
| D3 | **Puzzle Battle** | 3-minute head-to-head vs a player with a similar Battle rating. Both scores are visible, and 3 mistakes and you're out. Season points with win-streak multipliers, and leaderboards that reset monthly [H]. | Competitive thrill. | Basic 1/day, Gold 5/day, Platinum/Diamond unlimited [H] | **OUT OF SCOPE.** It needs real-time matchmaking against humans (a server). **Covered by:** a "race your ghost" option in the sprint mode (D2), against Ali's own best run. No server needed. |
| D4 | **Daily Puzzle** | Free for everyone, refreshed at local midnight. The coach reacts to your moves. A "Hearts" lives system (Aug 2026) [H/C]. The streak requires solving within 48 h [H]. | Good: a free daily habit hook. Weak: a generic puzzle, not *yours*. | Free | **IN PLAN v0.1** as *Today*, a better daily item: built from Ali's own mistakes, with a themed transfer puzzle. Hearts/lives = **intentionally not copied** (punitive). Shah uses a hint ladder instead (see D6). |
| D5 | **Custom puzzles (themes)** | Choose themes and a rating range, optionally "only previously failed", with no timer and no rating impact. The side panel shows the % solved per theme. Themes were revamped and the list cut in Sep 2026, with an expansion promised [H/C]. | Good: targeted practice and a failed-only replay. | Free-tier limit not stated | **MISSING → v0.2:** "Practise a theme" (all Lichess themes, rating range, failed-only = the FSRS queue) and a per-theme mastery panel that feeds the player model. |
| D6 | Hints in puzzles | A hint costs the rating gain on that puzzle [H]. | Fair rule. | — | **IN PLAN v0.1** (try first, feedback). Specify a 3-step **hint ladder**: "look at this piece" → "what's undefended?" → show the move. No rating gain after a hint (MISSING detail → v0.1). |
| D7 | **Puzzle Worlds** (gamified map) | 38 worlds, with "Prestige" retired for one continuous climb (Nov 2026). The changelog lists it as iOS-only [C/S]. | A progression map makes progress visible. | Not stated | **IN PLAN v0.3** (course stage path, promotion by metrics, not by content completion). No separate puzzle map is needed. |
| D8 | Coach audio in puzzles | iOS (Mar 2026) [C]. | — | — | **IN PLAN v0.6** (voice). |

### E. Learning: lessons, practice, endgames, vision

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| E1 | **Lessons / Learn Path** | 4 levels (New to Chess, Beginner, Intermediate, Advanced), each with courses and lessons. A library filtered by level, theme and instructor. **Interactive coach-guided exercises, not videos.** Tiles show locked/available/completed, with a coach summary. Coach audio has a mute button. Progress can be reset [H]. Learning streak in Lessons (Android, Apr 2026) [C]. Animated coach (Jul 2026) [C]. | **Excellent:** a clear path, small steps, a state on every tile. Weak: generic order. The path doesn't adapt to *your* game mistakes. | Basic: "Learn to Play" unlimited + **1 other lesson/day**. Premium unlimited [H] | **IN PLAN v0.3** (stage A 700→1000, interactive, chosen by mistakes, promotion by metrics) and **v1.0** (stages B/C). Shah's edge: the coach orders lessons from *his* evidence, and each lesson ends with a new position plus a spaced re-test. Lesson streak → v0.2 (see G3). |
| E2 | **Practice (formerly Drills)** | Master Games (play from famous positions vs the engine), Openings (the bot plays lines to practise), Drills (theme + colour + engine strength), Custom Position (FEN or from your game) [H]. **Mobile has only "Drills"** (More → Drills) [H]. | Good: "play it out" converts knowledge into skill. Weak on mobile: incomplete. | Not stated | **PARTIAL:** openings practice = **IN PLAN v0.4/v0.5** (repertoire + Maia from your positions). **MISSING → v0.2:** "Play this out vs the engine" from any review moment or FEN (*FP-I7*). **MISSING → v0.3:** theme drills (e.g. "win with an extra piece", "convert K+Q vs K") as lesson finales. Master-games practice → **v1.0** (low value at 700). |
| E3 | **Endgames section** | Categories: Checkmates, Pawn, Minor Piece, Rook, Queen, Imbalances. Study a position, then practise it vs the computer [S]. | Good: study → do. | Not stated | **IN PLAN v0.3** (basic mates are in stage A topics) **+ v0.6** (endgames with tablebase). Shah should start with the endgames that decide 700-level games: K+Q vs K, K+R vs K, simple pawn races, and "don't stalemate". |
| E4 | **Vision (board coordinates)** | Coordinates ("e4"), Moves ("Qd3") or both. Toggle coordinates, choose White/Black/both. A timed "click the square" game [H]. A user complaint: you can't turn off the clock or drill selected squares [F]. | Good: a simple, fast game. Weak: rigid timer. | Not stated | **PARTIAL v0.3** ("board vision" is a stage A topic) **→ MISSING → v0.3:** a coordinate and "name that square" trainer with an optional clock, chosen squares or files, and Arabic/English square names. Ali reads the board better than notation (BRIEF), so this supports notation-free learning without forcing it. |
| E5 | Chessable courses (owned by Chess.com) | Spaced-repetition MoveTrainer; paid courses [S]. | Spaced repetition works. | Courses are mostly paid | **IN PLAN v0.2** (FSRS) / **v0.4** (repertoire with new/learning/solid states, PLAN.md). Commercial course content = **OUT OF SCOPE** (licensing). Shah's content is original or CC0. |

### F. Openings

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| F1 | **Openings Explorer** | Masters database plus an "All Chess.com Games" database (Apr 2026) [S]. Built into the Android analysis screen (Jul 2026) [C]. | Good: the move tree with win %, inside analysis. | Mostly free; some depth possibly gated (unverified) | **IN PLAN v0.4** using the **Lichess explorer** (masters + rating bands from 400 [S]), so Ali sees what *600–1000 players* actually reply, with %, and the source named. A personal explorer from his own games is IN PLAN v0.4 (repertoire built from his games). |
| F2 | **Opening trainer** | Practice → Openings: the bot plays the line you're practising [H]. Not complete on mobile [H]. | — | Not stated | **IN PLAN v0.4** (why-based, 4–6 moves, traps and how to escape them) + **v0.5** (play the repertoire vs Maia) + **v0.2** (FSRS reviews). |
| F3 | **Opening Insights** | Your 10 most-played openings with a "mastery" level [S]. | Good: personal. | **Diamond** [S] | **IN PLAN v0.4** (repertoire per colour, replies by frequency) + profile v0.1. Free. |
| F4 | Opponent preparation | Not a Chess.com feature (Chess.com doesn't offer prep against a named opponent) [K]. | — | — | **IN PLAN v0.4** (opponent's public archive → what they play, where they go wrong). **Shah-only advantage.** |

### G. Progress, profile, motivation

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| G1 | **Stats / Insights** | Insights (Diamond) is **being retired**, and chess.com/insights redirects to Stats. Diamond members can enable "Advanced Stats" [H]. The old Insights showed results and accuracy by game phase and by time of day [S]. | Weak now: in transition and Diamond-gated. Numbers without "so what". | **Diamond** for advanced stats [H] | **IN PLAN v0.1** (profile v1: hanging pieces and missed threats per game across recent games) + **v0.2** (player model, "did it repeat?"). **MISSING → v0.2:** phase quality, time-trouble patterns, "lost from a winning position" count, colour/opening results, all with honest intervals (*FP-H9*). Every stat ends with one recommended action. |
| G2 | **Profile** | Ratings per time class, games, history, flair, achievements, LinkedIn display (Sep 2026) [C/S]. | Social identity. | Flair is premium | **IN PLAN v0.1** (Me / profile v1). Flair, LinkedIn and public profile = **OUT OF SCOPE** (social/server). |
| G3 | **Streaks** | Count days you play or learn. 3 days of inactivity ends a streak, and a **pause** keeps it. Daily moves and bot games count. Reminders can be turned off [S]. Milestone flames up to 1,000 days and sharing as an image (Nov 2026) [C]. "Rekindle longest streak" event (Jul 2026) [S]. | **Excellent habit loop**, and the pause removes the anxiety of losing it. | Free | **MISSING → v0.2** (with the daily session): a learning streak counted by *completing Today*, with automatic grace days. Milestone moments and a share image → v0.6. Never shame-based. |
| G4 | Achievements / badges | "Achievements" listed in the features guide [C]. | Collection motivation. | Free | **MISSING → v0.6:** a small set of *skill* milestones ("10 games with no hung piece", "first K+R mate") tied to the player model. Grind badges = intentionally not copied. |
| G5 | **Widgets** | Lock-screen widgets (Feb 2026) and a Daily home-screen widget (both iOS per the changelog) [C]. Support lists three widget types, Your Move, Play and Streak, initially Android [S]. | Good: one glance and one tap into the habit. | Free | **MISSING → v0.6:** a home-screen widget showing "Today: 3 moments · streak N", tapping straight into step 1. |
| G6 | Leaderboards, live rankings | Live ratings page (May 2026) [S]. | — | Free | **OUT OF SCOPE** (multi-user server). Shah compares Ali with his past self. |

### H. App shell, onboarding, notifications, settings

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| H1 | **Onboarding** | Sign-up → **choose skill level** (e.g. "New to chess ≈ 400"), which sets the starting rating → email/password → username → **customise the board** → connect friends → enable notifications [S]. Sign-up screens gained animations, sound and haptics (Oct 2026) [C]. Guest play is available [S]. | Good: early personalisation and delight. Weak: many steps before value. | Free | **IN PLAN v0.1** (link a Chess.com username only, no password). **MISSING detail → v0.1:** (1) username → "Is this you?" preview (*FP-D1*); (2) choose AR/EN; (3) pick a board look from 2–3 original presets; (4) the **first moment from his own game within 2 taps**, while import runs in the background; (5) a one-line fair-play promise. No account and no email. Notification permission is asked *after* the first session, with a reason. |
| H2 | **Notifications** | Settings screen redesigned (Mar 2026) [C]. Daily-game reminders (Nov 2026) [C]. Streak reminders can be disabled [S]. Users complain of too many notifications or missing ones [F]. | Granular but noisy. | Free | **MISSING → v0.2** (*FP-A6*): at most one notification a day. Types: "new game analysed: 1 moment", "3 items due for review", streak grace. Quiet hours. Every notification deep-links to the exact exercise. |
| H3 | **Board & pieces** | Board colour, piece style, background, and sound themes from a drop-down [S]. Illegal-move sound refreshed (Oct 2026) [C]. | Personalisation increases attachment. | Some themes are premium [K] | **IN PLAN v0.1** (لمسة design system: board, pieces, sounds, light/dark). **MISSING → v0.6:** a user choice of several *original* board and piece sets plus a sound pack. |
| H4 | **Move input & board feedback** | Legal-move dots, on by default for new accounts [S]. Highlight last move [S]. Drag and tap-tap [K]. Arrows and right-click highlights on web [K]. Click-only board option (web, May 2026) [C]. | **Excellent board feel:** smooth animation, distinct move/capture/check/castle/illegal sounds. | Free | **IN PLAN v0.1** (core board in the design system). Spec: tap-tap + drag, legal dots, last-move and check highlights, capture/check/castle/illegal sounds, light haptic on move, long-press to draw arrows, flip board, coordinates on/off, piece-animation speed. |
| H5 | **Premove / Confirm move / Auto-queen** | Premove toggle. "Confirm Each Move" checkbox (Play → Live/Daily) with a warning that it is hard in time trouble. "Always promote to Queen" [S/H]. Auto-queen on mobile is iOS (Mar 2026) [C]. | Gameplay safety and speed. | Free | Relevant only to Shah's own games (bots), so **MISSING → v0.2** with A4: promotion picker with an optional auto-queen, optional confirm-move (useful as a *blunder-check training aid*: "check, capture, threat?" before confirming), and premove for clocked games. |
| H6 | Language | Per-app language on Android (Nov 2026) [C]. | — | Free | **IN PLAN v0.1** (Arabic-first + English, designed RTL). Shah's edge: original Arabic chess terminology and Arabic piece letters in notation (optional). |
| H7 | Dark mode / themes | Light/dark app themes [K]. | — | Free | **IN PLAN v0.1** (design system light/dark). |
| H8 | **Accessibility** | Screen-reader support improved on "core pages" (web blog) [S]. iOS VoiceOver play (forum claim) [F]. Click-only board (web) [C]. Blind users still complain [F]. Lichess has a full documented "Blind mode" [S]. | Chess.com is weak here, and Lichess leads. | — | **MISSING → v0.1** for the basics: WCAG AA contrast, 48 dp targets, font scaling, classification shape + colour, reduce motion (*FP-B7*). **MISSING → v0.6:** a full TalkBack board (announce squares and moves, choose a move from a list, Arabic speech), which beats Chess.com. |
| H9 | **Offline** | Bots and computer play reportedly work offline once logged in, and saving bot games needs a connection [F]. Review, puzzles and lessons need the network [K]. | Weak. | — | **IN PLAN v0.1** ("works offline after the pull", PLAN.md): review, analysis, Today, the downloaded puzzle pack and lessons all work offline. Only import/sync and the optional AI coach need the network. **Shah advantage.** |
| H10 | **Ads & paywall** | Basic has ads after games, including full-screen videos [F]. Paywalls: 1 review/day, 3 puzzles/day, 1 lesson/day, coach explanations, stats [H]. | Main source of 1–3★ reviews [F]. | — | **IN PLAN** (principle: no monthly cost, core works with no paid AI). No ads ever. The optional AI coach uses Ali's own key (PLAN-v2 §3). |
| H11 | Fair-play guardrails | Proctor/anti-cheat (unverified third-party mention) [S]. "Don't Stall" (Dec 2026) [C]. | — | — | **IN PLAN** (never assist a live game; *FP-C7* refuses unfinished games). |
| H12 | Updates | Play Store auto-update [K]. | Invisible. | — | **IN PLAN v0.1** (in-app update check, one-tap install, "what's new" in Arabic). |

### I. Social & community

| # | Feature | Chess.com behaviour | UX notes | Paywalled? | Shah |
|---|---|---|---|---|---|
| I1 | Friends, messages, activity feed | Friends, messages, activity feed [C/S]. Connect friends during onboarding [S]. | Social glue. | Free | **OUT OF SCOPE** (server + moderation). Ali's social life stays on Chess.com. |
| I2 | Clubs, tournaments, arenas, leagues, local club finder (Oct 2026) | [C] | Community. | Free/mixed | **OUT OF SCOPE** (server). |
| I3 | Coaches marketplace, streamers, news, TV/CCC | Listed in the features guide [C]. | Content. | Mixed | **OUT OF SCOPE**: Shah's coach is personal, not a marketplace. |
| I4 | **Sharing** | Share a streak image (Nov 2026) [C]. Share games and positions [K]. | Brags spread the app. | Free | **MISSING → v0.6:** share a moment as an image (board + 1 line), PGN or FEN, and a Chess.com/Lichess analysis link. Inbound sharing (open PGN/links in Shah) = *FP-A5* (MISSING → v0.1). |

### J. Lichess comparison (free reference points)

| # | Lichess feature | Behaviour | Shah |
|---|---|---|---|
| L1 | Everything free, no ads, no tracking | "Everybody gets all features for free" [S] | Same principle (IN PLAN). |
| L2 | Puzzles offline, by theme; Puzzle Storm (timed), Puzzle Streak (no timer, one miss ends it, difficulty rises) [S]. Racer on mobile unconfirmed [S] | Strong free puzzle UX | Theme practice → v0.2. Sprint/streak modes → v0.3 (see D2). Puzzle data is IN PLAN (Lichess CC0 set). |
| L3 | "Learn from your mistakes" in analysis: the app steps through your errors and asks you to find a better move [K] | The closest free equivalent of Retry | Shah's Today (v0.1) goes further: transfer puzzle + spaced repetition (v0.2). |
| L4 | Opening explorer: masters, Lichess games with rating filters from 400, personal explorer for any player [S] | Best free explorer | IN PLAN v0.4 (uses it). |
| L5 | Offline play vs the computer added to the mobile app [S] | — | v0.2 engine play (MISSING, see A4). |
| L6 | Studies (interactive chapters), coordinate trainer, Practice (endgame/tactic positions vs the engine), Learn (basics) [S/K] | Very good free learning tools, no personalisation | Studies-like notes → v0.2 (*FP-C13*). Coordinates → v0.3. Practice → v0.3/v0.6. |
| L7 | Blind mode (screen-reader board) [S]. Zen mode (hide ratings, board only) [S/F] | Accessibility leader | TalkBack board → v0.6. **"Focus mode"** (no ratings or numbers during training) → v0.1 design rule. |

---

## 2. Items MISSING FROM PLAN, by proposed release

To fold into PLAN-v2. Several overlap FEATURE-PARITY rows; IDs are given so each is added once.

- **v0.1:** full analysis/study board + FEN/PGN paste + position editor (C1, C2; *FP-C2, C3, C9*). Review gear (B12). Clock-per-move from `%clk` (B13). Rating-relative label thresholds + cause-type on every mistake (B2). "Pause on my mistakes / missed punishments" filter (B5). "1 thing to remember" at the end of review (B11). Hint ladder (D6). Onboarding with first value in 2 taps + "Is this you?" (H1; *FP-D1*). Accessibility basics (H8; *FP-B7*). Focus mode (L7). Ongoing Chess.com sync (A1; *FP-D1–D3*). Inbound share of PGN/links (I4; *FP-A5*).
- **v0.2:** engine bot play with colour, levels, clock and "play from here" (A4, A7, E2; *FP-I7*). Bot assistance: threat arrows, safety hint, takeback, move feedback, "no help" badge (A5). Premove, confirm-move-as-blunder-check, promotion picker (H5). "New game analysed" card and notification (B1, H2; *FP-A6*). Game-rating estimate with range + phase quality (B9). Unlimited rated puzzles weighted to weaknesses (D1). Theme practice + failed-only + per-theme mastery (D5). Advanced stats: time trouble, lost-from-winning, phase, colour/opening (G1). Learning streak with grace days (G3). Deep link to play on Chess.com (A1).
- **v0.3:** timed sprint + no-timer streak puzzle modes with ghost race (D2, D3, L2). Coordinate/square trainer (E4). Theme drills vs the engine as lesson finales (E2).
- **v0.5:** "Coached game" (Maia opponent + live grounded coach using the player model) (A6).
- **v0.6:** choice of original board/piece/sound sets (H3). Full TalkBack board (H8). Achievements as skill milestones (G4). Home-screen widget (G5). Share a moment as image/PGN/FEN (I4). Streak milestones + share card (G3). Audio-focus fix for coach voice (B8).
- **v1.0:** local pass-and-play (A3). Master-games practice (E2).

## 3. Intentionally OUT OF SCOPE (and how the need is still met)

| Item | Reason | How Shah covers the need |
|---|---|---|
| Live and Daily play vs humans, play a friend online (A1–A3) | Server product: matchmaking, ratings, anti-cheat, a community of millions. Ali chose to keep playing on Chess.com. | Import and sync every Chess.com game, review it free, deep-link "Play a Rapid game" in the daily session, and use Maia human-like bots (v0.5) for practice. |
| Puzzle Battle (D3) | Real-time human matchmaking. | Ghost race vs his own best (v0.3). |
| Leaderboards, live rankings, flair, LinkedIn, public profile (G2, G6) | Multi-user server, and cosmetic. | Compare with his past self, honest progress (v0.1/v0.2). |
| Friends, messages, clubs, tournaments, leagues, forums, coaches marketplace, streamers, news (I1–I3) | Server, moderation and content operations. Not learning-critical. | Stays on Chess.com. Shah shares moments out (v0.6). |
| Variants, odds, simuls, Solo Chess (A8) | No improvement value at 600–1000, and mostly server-side. | Possibly 960 vs bots later if Ali asks. |
| Chessable/commercial courses (E5) | Licensing. | Original curriculum (v0.3, v1.0) + CC0 puzzles + FSRS. |
| Daily Puzzle "Hearts"/lives, grind badges | A deliberate UX choice: punitive or grind mechanics hurt a learner. | Hint ladder, try-first, skill milestones. |

---

## 4. Top 15 UX patterns to match or beat

Each item gives the pattern, why it works, and Shah's target, which per STATUS.md uses original visuals and names and is designed by لمسة.

1. **One tap from game to review.** The Review button sits on the game-over screen [H]. *Shah:* a "new game analysed" card or notification opens straight onto the first key moment (v0.2), and My games shows 1–3 moments per game (v0.1). Target: **≤1 tap** from notification to the board.
2. **Key moments first, with a "Next" that skips the noise** [H]. *Shah:* the review opens on moment 1, not move 1. "Next mistake" and a whose-moves filter are included.
3. **Retry at the critical position** [H]. *Shah:* try first is the default everywhere (Today, review, lessons). The retry is followed by a *new* position on the same idea, and the item then enters spaced repetition. Chess.com stops after the retry.
4. **"Show the punishment" auto-play** (Show Fork / Lost Piece / Checkmate, with an autoplay delay) [H]. *Shah:* one tap animates the line with arrows and a speed setting. No notation is needed.
5. **Rating-relative move labels.** Expected points depend on rating, so the "Great" and "Brilliant" bars are lower for newer players [H]. *Shah:* the same fairness, with original glyphs (shape + colour), plus the *cause* of every bad move.
6. **Label icons on the board square + a colour-coded move list + a tappable eval graph** [H]. *Shah:* graph markers for key moments, and a tap jumps to them.
7. **A friendly coach persona with a mute button in the corner** [H]. *Shah:* a calm coach voice in Arabic first. Text is always there, voice is optional (v0.6), and music is never left ducked.
8. **Instant puzzle feedback.** Green or red, the opponent's reply auto-plays, the rating delta shows, and the stats panel is optional [H/K]. *Shah:* the same immediacy (under 100 ms visual response, a distinct success sound), plus "why this was the move" in one line.
9. **Short, replayable timed modes with 3 strikes and a review of failures** (Rush, Survival) [H]. *Shah:* sprint and streak modes on his weak themes. Failures feed FSRS.
10. **Streaks with milestones, a pause instead of a loss, and a widget** [S/C]. *Shah:* the streak counts completed Today sessions, with automatic grace days. The widget opens step 1 directly.
11. **Assistance toggles that reward going without help** (threat arrows, suggestion arrows, move feedback, crowns) [H]. *Shah:* threat highlight driven by the same detector as the review. Badges for "no help" games.
12. **A visible learning path with locked, available and completed tiles; interactive steps, not videos** [H]. *Shah:* the path is ordered by *his* evidence, and promotion is by metrics.
13. **Board feel.** Tap or drag, legal dots, last-move highlight, distinct sounds (move, capture, check, castle, illegal), smooth animation, premove [S/C/K]. *Shah:* match it in v0.1, add a light haptic, and let لمسة tune animation timings and sounds. This is the first thing Ali will judge.
14. **Settings in context.** A gear inside the review controls arrows, labels, autoplay and time per move [H]. *Shah:* every complex screen has its own in-place settings sheet, and the global settings stay short.
15. **Explorer built into analysis** (Jul 2026, Android) [C]. *Shah:* the analysis board shows the "how 600–1000 players reply" % panel inline (v0.4), with its source named.

Two smaller patterns worth keeping: **delight in onboarding** (sign-up animations, sound and haptics [C]) and **personalisation early** (choose a board during onboarding [S]).

---

## 5. Where Shah can beat Chess.com for a 600–1000 learner

1. **Unlimited free review, with explanations on every move.** Chess.com gives Basic users 1 review a day, and full coach explanations need Diamond [H]. Shah: unlimited, offline, and it imports his 300+ existing analyses.
2. **Explanations that are true and about chess.** The top complaint is generic or wrong coach text [F]. Shah grounds every sentence in engine facts plus the **null-move threat detector** ("what was your opponent threatening?"), the exact skill gap at 700.
3. **Patterns across games, not one game at a time.** Chess.com reviews each game in isolation, and its Insights are being retired into Diamond-only Advanced Stats [H]. Shah answers: "You hung a piece in 6 of your last 10 games. Did it happen again today?" (v0.1/v0.2).
4. **Mistakes come back until they are fixed.** FSRS spaced repetition of *his own* positions (v0.2). Chess.com has nothing like this for your games.
5. **Try first, then transfer.** Every lesson moment ends with a *new* position on the same idea (v0.1), which proves understanding rather than recall.
6. **A coach that knows him and that he can ask.** Tool-grounded Ask the coach (v0.1), player model memory (v0.2), and "what were you planning here?" self-explanation (BRIEF). Chess.com's coach comments; it doesn't converse about your history.
7. **Bots that play like the humans he loses to.** Ali beats ~1600 bots but loses to weaker humans (BRIEF). Maia-calibrated opponents (v0.5) and human reply % at his rating (v0.4) close that gap.
8. **Time-management coaching for 10+5.** Clock per move from `%clk` (v0.1) and patterns such as "spent 3 min early, blundered at 0:40" (v0.2). Chess.com only offers a hidden time-per-move setting [H/F].
9. **Openings at his level, free.** Replies of 600–1000 players with % and source, traps and how to get out of them, and his own repertoire (v0.4). Chess.com's Opening Insights is Diamond [S].
10. **Opponent preparation** from a named player's public archive (v0.4). Chess.com doesn't offer this.
11. **Arabic-first teaching.** Original Arabic chess language, RTL designed rather than mirrored, and Arabic voice (v0.6).
12. **No ads, no paywall, fully offline** (v0.1). Ads and paywalls drive Chess.com's 1–3★ reviews [F].
13. **Calm, non-punitive design.** No hearts or lives, no forced timers in training, streak grace days, focus mode with no ratings during training, a hint ladder instead of failure.
14. **Honest numbers.** The game-rating estimate shows a range, trends come with intervals, and labels never flip between the summary and the full review (B1).
15. **Accessibility.** A full TalkBack board in Arabic and English (v0.6), where Chess.com is weak and only Lichess leads [S/F].

---

## 6. Uncertain / not verified

- **Membership tiers.** The tier table on the help page was read through a page summary, and its wording conflicts: one part says coach explanations on all moves are Diamond, another shows "UNLIMITED Coach Explanations" across tiers. The plan's effective date is 2022-09-01, and no 2026 prices were found. Free-tier numbers (1 review/day, 3 puzzles/day, 1 lesson/day, 1 Rush and 1 Battle/day) appear in two separate help pages [H], so they are likely current.
- **Google Play listing** (version 4.10.33, updated 2026-12-01, game rating per stage, programmed Daily moves, the coach-voice-ducks-music review) came only from a search summary. The fetcher got an empty page, so the rating, installs and data-safety details were not checked.
- **Platform splits.** The changelog marks several items iOS-only (Puzzle Worlds, auto-queen on mobile, multiple premoves, lock-screen/Daily widgets, coach audio in puzzles). Android availability may follow.
- **Offline behaviour** of the Chess.com app is from forum posts only.
- **Lichess pages** returned HTTP 403 to the fetcher. Lichess facts come from search summaries [S] or background knowledge [K].
- **Not read:** the contents of Report Card / Takeaways, the Game Rating calculation article, the coach arrow-colour article, and Chess.com accessibility specifics beyond the blog summary.
- **Not done:** I did not install or use the Chess.com app, so there are no hands-on tap counts or screenshots. A hands-on pass on Ali's S25 Ultra would firm up the tap-count targets in §4.

---

## 7. Sources

Read in full via the fetcher in this run:
- Chess.com, How does Game Review work? (2026-09-25): https://support.chess.com/en/articles/8584089 (same content at https://support.chess.com/en/articles/9363826-game-review-redesign)
- Chess.com, How are moves classified?: https://support.chess.com/en/articles/8572705-how-are-moves-classified-what-is-a-blunder-or-brilliant-move
- Chess.com, What does each level of Premium membership get me?: https://support.chess.com/en/articles/8562418-what-does-each-level-of-premium-membership-get-me
- Chess.com, What is Insights? (retirement notice): https://support.chess.com/en/articles/8708925-what-is-insights
- Chess.com, How do puzzles work? (2026-09-04): https://support.chess.com/en/articles/8608686-how-do-puzzles-work-on-chess-com
- Chess.com, What is Puzzle Battle? (2025-06-24): https://support.chess.com/en/articles/8708930-what-is-puzzle-battle-on-chess-com
- Chess.com, How do lessons work? (2026-07-13): https://support.chess.com/en/articles/8609703-how-do-lessons-work-on-chess-com
- Chess.com, How can I play against the bots? (2026-08-18): https://support.chess.com/en/articles/8614091-how-can-i-play-against-the-chess-com-bots
- Chess.com, What is Practice? (2026-07-11): https://support.chess.com/en/articles/8724749-what-is-practice-on-chess-com
- Chess.com, What is Vision? (2024-04-28): https://support.chess.com/en/articles/8615408-what-is-vision
- Chess.com, How do I turn on Confirm Move? (2026-04-02): https://support.chess.com/en/articles/8609803-how-do-i-turn-on-confirm-move
- Chess.com, What's New changelog (updated 2026-12-01): https://www.chess.com/blog/Product/whats-new-on-chess-com
- Chess.com, October 2026 Community Update: https://www.chess.com/article/view/chesscom-update-october-2026
- Chess.com, The Complete Guide to Chess.com Features (2026-10-29): https://www.chess.com/article/view/chesscom-features

Search-result summaries only (page not opened):
- Google Play listing: https://play.google.com/store/apps/details?id=com.chess
- Streaks: https://support.chess.com/en/articles/9714718-what-are-streaks · Widgets: https://support.chess.com/en/articles/12504485-how-do-i-install-the-chess-com-widgets · https://www.chess.com/news/view/announcing-chesscom-widget
- Skills: https://support.chess.com/en/articles/16243840-what-are-skills-on-chess-com · Report Card: https://www.chess.com/announcements/view/report-card-in-game-review
- Play Coach: https://www.chess.com/news/view/announcing-play-coach · https://www.chess.com/announcements/view/new-play-coach · https://gamesbeat.com/chess-com-will-let-you-choose-your-ai-coach-based-on-celebrity-voices/
- Live Chess settings: https://support.chess.com/en/articles/8614003-how-do-i-manage-my-live-chess-settings · Legal-move dots: https://support.chess.com/article/122-how-do-i-turn-onoff-the-legal-moves-dots-on-the-board
- Account creation / skill level: https://support.chess.com/en/articles/8584217-how-do-i-create-an-account · Notifications: https://support.chess.com/en/articles/8618508-how-do-i-manage-my-notifications
- Insights (old): https://www.chess.com/news/view/chesscom-releases-new-insights-feature · Opening Insights: https://www.chess.com/news/view/announcing-opening-insights
- Endgames: https://www.chess.com/news/view/chesscom-releases-new-endgames-feature · Game Explorer: https://support.chess.com/en/articles/8615183-what-is-the-game-explorer
- Engines and Cloud Analysis: https://support.chess.com/en/articles/9462780-how-do-the-chess-engines-on-chess-com-work · https://support.chess.com/en/articles/8646880-what-is-cloud-analysis-and-how-do-i-use-it
- Time controls: https://support.chess.com/en/articles/8584509-how-do-time-controls-work-on-chess-com · https://www.chess.com/terms/chess-time-controls
- Accessibility: https://www.chess.com/blog/chesscom/screen-reader-now-compatible-with-core-chess-com-pages · https://lichess.org/page/blind-mode-guide
- Lichess app: https://lichess.org/@/lichess/blog/mobile-app-official-release/wiwu6goO · https://lichess.org/app · Explorer: https://lichess.org/opening · https://lichess.org/blog/YXMPxxMAACEAy3g4/announcing-the-personal-opening-explorer

User opinion / third party [F]:
- Review-complaint analysis (ads, paywall): https://unstar.app/blog/chess-com-lichess-play-magnus-chesskid-dr-wolf-chess-apps-ranked-2026
- Game Review explanation complaints: https://www.chess.com/forum/view/for-beginners/does-anyone-else-think-the-game-review-feature-is-kind-of-useless · https://www.chess.com/blog/Elite-Reports/how-i-roasted-chess-coms-game-review · https://www.chess.com/forum/view/general/game-reviews-terrible
- Offline bots: https://www.chess.com/forum/view/help-support/offline-mode
- Insights wish ("lose on time with a winning position"): https://www.chess.com/forum/view/site-feedback/better-insights

Not reachable: https://lichess.org/features and https://lichess.org/page/blind-mode-guide (HTTP 403); https://www.chess.com/announcements/view/new-classification-system-in-game-review (login wall).
