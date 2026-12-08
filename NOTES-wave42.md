# Wave 42 · v0.6 «العب ويا نديم» — Play Hub, Bot Personas & Coached Game

Branch `wave42/play-coached-game`, based on `main` (`62136e3`).
Roadmap: **v0.6 «العب ويا نديم»** — P1 #10 (Play hub + bot personas + assistance controls) and P1 #11 (Coached game «مباراة مع نديم» + COACH-BRAIN §4.2 D4 Blunder-Check Gate).
Requirements: **R8** (no limits/streaks), **R9** (Majlis UI, no chesskey layouts), **R16** (second-person AR/EN), **R18/R20** (clear inline explanations).

## Scope & Files Changed

Strictly within `:app` (disjoint from parallel wave41; zero edits to `:core:designsystem` or `:core:coach`):

- `app/src/main/java/io/miro/shah/feature/play/BotPersona.kt` (new)
- `app/src/main/java/io/miro/shah/feature/play/PlayCoach.kt` (new)
- `app/src/main/java/io/miro/shah/feature/play/PlayViewModel.kt`
- `app/src/main/java/io/miro/shah/feature/play/PlayScreen.kt`
- `app/src/main/java/io/miro/shah/navigation/ShahNavigation.kt` (1-line wiring so `PLAY_LEVEL` selects the matching bot persona/level via `withLevel(level)`)
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values-ar/strings.xml`
- `app/src/test/java/io/miro/shah/feature/play/PlayCoachAndFeaturesTest.kt` (new)
- `NOTES-wave42.md` (new)

## What Changed

### 1. Bot Personas & Play Hub Setup (P1 #10)
- **7 distinct bot personas** (`BotCatalog.all`) spanning ~450 to ~2200, each with localized Arabic & English name, style tag, approximate rating badge (`ltrIsolate`), 1-line playing style description, Stockfish `Strength.Skill` (0–7) or `Strength.Elo` (1500–2200), and tuned `SearchLimit.MoveTime`:
  - Layla / ليلى (~450, Beginner), Tariq / طارق (~700, Casual), Reem / ريم (~950, Club, default), Zaid / زيد (~1200, Tactical), Salma / سلمى (~1500, Positional), Omar / عمر (~1800, Endgame), Harith / حارث (~2200, Master).
- **Custom level card** (levels 1–10 covering 400–2400) keeps every strength reachable and preserves backward compatibility with `PlaySettings(level = ...)`.
- **Mode selector** prominently placed at the top of Setup using Majlis `coachSurfaceBrush` / `NadeemAvatar`: **«مباراة مع نديم» (Coached game)** vs **«مباراة عادية» (Standard game)**.
- **Colour** (White / Random / Black), **Time control** (No clock, 10+5, 15+10, 30+0), and **Assistance switches** (Threat eye, Hints, Counted takebacks, Move confirmation, Auto-queen).

### 2. In-Game Actions (P1 #10)
- **Hint**: queries engine at `Strength.Full` via `Engine.bestMove` and draws a green `ArrowKind.Best` arrow + saffron origin ring (`BoardDecorations.hint`); increments `hintsUsed`.
- **Threat Eye**: toggleable in setup and mid-game; uses cheap deterministic board detectors (`PlayCoach.threatOverlay`) to highlight immediate checks/mate-in-1 threats (`ArrowKind.Danger`) and hanging minor/major pieces (`ArrowKind.Threat` + pulsing danger square `BoardDecorations.pulse`).
- **Counted Undo / Takeback**: steps back to the player's turn and tracks `takebacksUsed` on the button label and post-game summary.
- **Move Confirmation & Auto-Queen**: inline confirm/cancel card when Move Confirmation is on; filters promotion choices to Queen in `legalMoves` when Auto-Queen is on.
- **Offer Draw**: requires fullmove >= 15 and checks `PlayCoach.shouldAcceptDraw` (accepts when engine eval is equal/drawish `<= +50 cp` from engine's POV or player is ahead, finishing with `FinishReason.DRAW_AGREED`; declines otherwise with an inline notice).
- **Flip board** and **Resign confirmation** preserved.

### 3. Coached Game — «مباراة مع نديم» & D4 Blunder-Check Gate (P1 #11, COACH-BRAIN §4.2)
- **Talk level selector** (`SILENT` صامت, `AT_DANGER` عند الخطر [default], `EXPLAINS` يشرح النقلات) works in setup and is toggleable live above the board during a coached game.
- **D4 Blunder-Check Gate** (`PlayCoach.checkBlunderGate`): active only in `PlayMode.COACHED` when `talkLevel != SILENT`. Before committing a human move (when > 1 legal move exists), checks via cheap `:core:analysis` detectors (`MateSearch` + `Detectors.hangingAllowed` + `Board.hangingPieces`/`Board.settle`) whether the move allows mate in 1–2 or leaves a piece worth >= 3 pawns en prise.
  - When triggered, pauses the move without committing and shows an inline Nadeem card right below the board (never spoiling the opponent's reply):
    - AR: «متأكد؟ شوف شنو يگدر الخصم يسوي بعدها»
    - EN: "Sure? Check what your opponent can do next."
    - Actions: «تراجع وفكّر» (Take back & rethink) and «العبها» (Play anyway).
  - Tracks `blunderGateTriggers` and `blunderGateTakebacks` in `PlaySession`.
- **`EXPLAINS` inline coaching banner** (`PlayCoach.explainMove`): shows grounded, second-person board-fact notes after moves (check, castled, capture, hanging piece warning, development, quiet move) — never invents fake engine numbers.
- **Post-game summary card** displays opponent name/rating, result/reason, takebacks, hints, blunder warnings, and saved-by-rethinking counts alongside a direct «راجع المباراة» (Review game) button.

## Verification

- Targeted compile & unit tests run offline with JDK 17 (`C:\Users\PREDATOR\AppData\Local\Chesskey\toolchain\jdk-17.0.21.1+2`):
  - `.\gradlew.bat --no-daemon --offline :app:compileDebugKotlin :app:testDebugUnitTest --tests "io.miro.shah.feature.play.*"` -> **15 tests, 0 failures, 0 errors, 0 skipped** (`PlayViewModelTest`: 3, `PlayCoachAndFeaturesTest`: 12).
  - Verified string compliance with `NadeemNamingTest` and `ArabicCountPhrasesTest` (all passed, 0 failures).

## Notes / Follow-ups for Miro

- Emulator visual walkthrough (AR+EN, light+dark) and full repository test suite were intentionally left for Miro's merge/release gate per brief.
- P1 #12 (Nemesis bots) and P2 #19 (Shadow bot) remain separate v0.6 roadmap items.
