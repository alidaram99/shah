# NOTES - wave47 (R23 Historic & Master Games Core Layer in `:core:data`)

Branch: `wave47/historic-games-core` (worktree `C:\projects\shah-wt\wave47`, branched from `main` `fed1a3c`)
Scope: `:core:data` ONLY (+ `docs/NOTES-wave47.md`). Untouched: `:app`, `:core:designsystem`, `:core:coach`, `:core:chess`, `:core:analysis`, `:core:engine`, `:core:sources`.

## Summary of Changes

### 1. Domain Model, Coach Selector & Repository (`core/data/src/main/kotlin/io/miro/shah/core/data/learning/MasterGames.kt`)
- **Domain models**:
  - `MasterGame`: curated historically real instructive game with bilingual (`titleEn`/`titleAr`, `summaryEn`/`summaryAr`, `lessonsEn`/`lessonsAr`), metadata (`white`, `black`, `year`, `event`, `eco`, `difficultyMin..difficultyMax`), `focusSide: Side`, canonical `targetPatterns: Set<String>` (aligned with `ProfileAggregates`/Nemesis keys), descriptive `themes`, verified `movesUci`, and ordered `keyMoments`.
  - `MasterGameMoment`: 1-indexed `ply`, bilingual decision `prompt`, plan/thinking-process `lesson`, reusable `principle`, and `alternativesUci` candidate moves legal at `ply - 1`.
  - `DifficultyPreference` (`AUTO`, `FOUNDATIONS_600_900`, `CLUB_900_1200`, `INTERMEDIATE_1200_1600`, `ALL`).
  - `MasterGamePreferences` (`@Serializable`): `dailyCount` (clamped `1..5`, advisory recommendation size only — never blocks extra study per R8), `coachGuided`, `preferredDifficulty`, `focusThemes`, `focusPatterns`, and `updatedAt`.
  - `MasterGameProgress` (`@Serializable`): `gameId`, `startedAt`, `lastPly`, `completedAt` (first completion never cleared on replay, R7/R8), `studiedMomentPlies`, `runs`, `skippedDay`, and `updatedAt`.
  - `SelectionReason` (`@Serializable`): structured transparent explanation (`matchedPatterns`, `matchedGoals`, `levelMatch`, `unstudied`, `pinnedByUser`, `matchedNemesis`) for upcoming UI cards in AR & EN.
  - `RecommendedMasterGame`, `MasterGameSummary`, `DailyMasterPlan`: exposes both today's tailored set (`recommended`) and full catalog visibility/choice (`allGames`).
- **Deterministic coach selector (`MasterGameSelector.selectDaily`)**:
  - Prioritizes user-pinned games for `dayKey`, unstudied / in-progress games over completed games, explicit user focus goals (`focusPatterns`/`focusThemes`), active unbroken Nemeses and recurring non-hidden player patterns, and level-band match (gracefully falling back to Foundations `600..900` at default rating `750` when unrated).
  - Honors `dailyCount` (`1..5`), `coachGuided = false` (manual browsing mode showing only explicit pins in `recommended` while exposing all 12 games in `allGames`), daily skip, and daily swap exclusions.
  - Never blocks opening, studying, or completing any game regardless of `dailyCount` or skipped state (R8).
- **Persistence & live observation (`MasterGameRepository` + `MasterGameFacts`)**:
  - Stored as a single JSON payload in Room's existing `kv` table under `"master_games.v1"` — **zero Room schema bump** (R10).
  - Lenient row-by-row JSON decoding (`decodePreserving`) preserves unreadable progress elements verbatim and guards against corrupt root JSON without crashing or clobbering stored state.
  - Exposes `observeDailyPlan(dayKey)`, `dailyPlan(dayKey)`, `observeState()`, `state()`, `updatePreferences(...)`, `recordProgress(...)`, `markCompleted(...)`, `pinForToday(...)`, `unpinForToday(...)`, `skipForToday(...)`, and `swapRecommendation(...)`.
  - Respects `MemoryControls` hidden patterns and emits a `MEASURED` coach fact (`learn.master_games`) preserved across `PlayerModelRepository.rebuild()` (R7: one progress model).

### 2. Curated Instructive Games Catalog (`core/data/src/main/kotlin/io/miro/shah/core/data/learning/MasterGameCatalog.kt`)
- Authored **12 historically real, instructive master/classic games** across three progression bands with full English and MSA Arabic coaching text (second-person per R16, R14, R18 depth):
  - **Foundations (600–900)**:
    1. `legal-saint-brie-1750` — Légal vs. Saint Brie (1750, White, C41) — false pins, development, f7 mate
    2. `reti-tartakower-1910` — Réti vs. Tartakower (1910, White, B15) — open d-file, queen sacrifice, double check
    3. `morphy-opera-1858` — Morphy vs. Duke Karl & Count Isouard (1858, White, C41) — rapid development, pins, back-rank deflection
    4. `greco-nn-1620` — Greco vs. NN (1620, White, C54) — center control, punishing greed, discovered check
  - **Club (900–1200)**:
    5. `capablanca-fonaroff-1918` — Capablanca vs. Fonaroff (1918, White, C44) — pin, zwischenzug, back rank, royal fork
    6. `bernstein-capablanca-1914` — Bernstein vs. Capablanca (1914, Black, D63) — passed c-pawn, `29...Qb2!!` back-rank deflection
    7. `winter-capablanca-1919` — Winter vs. Capablanca (1919, Black, C49) — entombed bishop (`TRAPPED_PIECE`), opposite-wing endgame play
    8. `lasker-bauer-1889` — Lasker vs. Bauer (1889, White, A03) — double bishop sacrifice, rook lift, queen fork
  - **Intermediate (1200–1600)**:
    9. `paulsen-morphy-1857` — Paulsen vs. Morphy (1857, Black, C48) — `12...Qd3` blockade, `17...Qxf3!!` queen sacrifice
    10. `reti-bogoljubow-1924` — Réti vs. Bogoljubow (1924, White, A13) — hypermodern breaks, open f-file, `25. Be8!!` interference
    11. `byrne-fischer-1956` — D. Byrne vs. Bobby Fischer (1956, Black, D92) — Game of the Century, `11...Na4!!`, `17...Be6!!` windmill
    12. `lasker-capablanca-1914` — Lasker vs. Capablanca (1914, White, C68) — Exchange Ruy Lopez structure, `16. Ne6!`, `35. e5!!` endgame clearance

### 3. Data Graph & Backup Integration
- `ShahData.kt`: wired `val masterGames: MasterGameRepository`.
- `LearningRepositories.kt`: kept `MasterGameFacts` during `PlayerModelRepository.rebuild()`.
- `LearningBackup.kt` (`shah.learning/v1`):
  - Added optional `masterGames: MasterGamesBackup? = null` to `LearningBackupFile`, plus `masterGames` counts on `BackupSummary`, `RestorePreview`, and `RestoreReport`.
  - Older backups lacking `masterGames` deserialize and restore cleanly with zero impact on local master-game state.
  - `MERGE` preserves completions, earliest `startedAt`/`completedAt`, max `lastPly` and `runs`, union of `studiedMomentPlies`, and newer/non-default preferences without clobbering unreadable rows.
  - `REPLACE` wipes `master_games.v1` and restores cleanly from the backup.

## Verification (Offline, JDK 17)
- Command: `.\gradlew.bat -p C:\projects\shah-wt\wave47 --no-daemon --offline :core:data:testDebugUnitTest`
- Result: **BUILD SUCCESSFUL — 139 tests across 28 suites, 0 failures, 0 errors, 1 skipped** (pre-existing `RealBundleSmokeTest`).
- `MasterGamesTest`: **9 tests, 0 failures, 0 errors, 0 skipped**, covering:
  * Catalog integrity: replays all 12 curated games from `Position.START_FEN` verifying every UCI move (`isLegal`), every `keyMoment.ply` (`1..movesUci.size`, strictly ascending, matching `focusSide`), every candidate `alternativeUci` (legal at `ply - 1` and distinct from the played move), and non-blank EN & Arabic MSA text on every game and moment.
  * Coach selector: rating-band targeting (unrated default, 650 Foundations, 1400 Intermediate), active Nemesis & recurring pattern prioritization (`SelectionReason.matchedPatterns`, `matchedNemesis`), explicit user focus goal override (`matchedGoals`), completed-game deprioritization, pin/skip/swap controls, `coachGuided = false` manual mode, `dailyCount` clamping (`1..5`), and R8 freedom (unrestricted study/completion beyond `dailyCount` or when skipped).
  * Persistence & backup: `kv` `"master_games.v1"` round-trip without Room schema bump, `MasterGameFacts` persistence across `PlayerModelRepository.rebuild()`, `MemoryControls` hidden-pattern respect, lenient corrupt-row preservation and corrupt-root safety, `LearningBackup` round-trip, cross-device `MERGE`, `REPLACE`, and backward compatibility with legacy `shah.learning/v1` backups omitting `masterGames`.

## Follow-ups (Out of Scope for wave47)
- `:app` UI & ViewModel for the R23 Historic & Master Games daily learning track (will consume `ShahData.masterGames.observeDailyPlan()`, `SelectionReason`, `MasterGameCatalog`, and `pin/skip/swap/preferences` actions).
- Optional `:core:coach` Nadeem prompt integration using `learn.master_games` fact and `MasterGameMoment` context.
