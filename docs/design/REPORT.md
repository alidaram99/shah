# Design hand-off report: Shah v0.1 design system

_لمسة → ميرو, 2026-12-06. Destination: `C:\projects\shah\docs\design\`._

## Contents

| File | What it is |
|---|---|
| `DESIGN-SYSTEM.md` | Brand, principles, color (light/dark), type, spacing/radius, elevation, icons, motion/haptics/sound, 17 components with states, full RTL/LTR rules, accessibility |
| `BOARD.md` | 4 board themes, piece sets + licences, highlights, arrows, move-quality badges, coordinates, tap/drag rules, accessible move input |
| `SCREENS.md` | IA (4 tabs), and every Phase-1 screen with ASCII wireframe, element tables (AR/EN copy + action), and empty/loading/error states: O1–O3 onboarding/import, Today + moment trainer + puzzle, Play setup/game/result, Review summary/moves, My games, Coach chat, Me, Settings + AI coach + Board, Update sheet/states |
| `tokens/tokens.json` | Source of truth (W3C DTCG format) |
| `tokens/ShahTokens.kt` | Compose: colors → M3 scheme, type (AR/EN), spacing, layout, radius, shapes, elevation, motion specs, board/arrow/badge tokens, `ShahTheme` |
| `tokens/res/values{,-ar}/strings_designsystem.xml` | Bilingual names: tabs, move qualities, board themes, arrows, piece names, TalkBack square labels, common actions |
| `tokens/contrast-report.txt` | WCAG check output: 95 pairs, 0 failures |
| `tokens/tools/contrast.py`, `tokens/tools/check_kt_vs_json.py` | Re-run after any token change |

## Key decisions
1. **Identity: lapis + saffron on bone, with the three dots of «ش» as a crown.** The palette is calm and warm, built around the meaning of "Shah" (king, the root of "checkmate"). There is no green primary, no green/cream board and no "3D" buttons, so it avoids other brands' trade dress.
2. **4 tabs:** Today · My games · Coach · Me. Play vs engine is an action (Today card + My games FAB), because Chess.com stays the place to play.
3. **One primary button per screen**, and the explanation of the current move sits **directly under the board**. These are direct fixes for the chesskey audit's findings (§7.2: no hierarchy, "tool panel" density, hidden teaching, extra "Use on board" tap).
4. **Default board "Lapis"** (`#E8E3D6` / `#7083AD`) and **cburnett pieces**. Merida is the alternative.
5. **Move-quality badges are encoded by shape, not only color:** 8-point star (brilliant), circle (good tier), rounded square (inaccuracy/mistake/miss), diamond (blunder). Badges sit on the destination square. Low-noise defaults: the move strip only flags !!, !, ?!, ?, ??, miss.
6. **RTL:** everything mirrors except the board, coordinates, SAN, numbers and clocks. Timelines (move strip, eval graph, transport) follow reading direction. The eval bar sits at the board's inline-start.
7. **Kind feedback:** no buzzer, no red flash, and no haptic on a wrong answer. A refutation is shown instead.
8. **Engine numbers are quiet:** the eval number is hidden by default (bar only in Review, nothing in Play).
9. **The coach is never a dead end without an AI key.** The basic coach answers and offers setup. Every engine-backed claim carries "Checked by the engine". Coach positions open the board in one tap.

## Licences
- **Fonts:** IBM Plex Sans Arabic and Inter, both **SIL Open Font License 1.1**. Bundle 4 weights each and put `OFL.txt` in `third_party/fonts/`. Get them from github.com/IBM/plex and github.com/rsms/inter.
- **Pieces:** **cburnett** by Colin M.L. Burnett. The Wikimedia Commons file page offers GFDL 1.2+ / CC BY-SA 3.0 / BSD-3 / GPL-2.0+, "select the license of your choice". Lila `COPYING.md` lists it as GPLv2+. Use it under GPL-2.0-or-later, which is compatible with Shah's GPL-3.0-or-later. **merida** by Armando Hernandez Marroquin is GPLv2+ (lila `COPYING.md`). Both checked on 2026-12-06. Excluded: all CC BY-NC-SA sets, "freeware" sets, Chess.com assets, and chesskey's piece drawables.
- **Icons:** Material Symbols/Icons (Apache 2.0) plus our own custom vectors.
- **Sounds:** to be original. Lichess "standard" sounds are listed as non-free in lila `COPYING.md`, so they are not usable.

## Verified
- WCAG AA contrast for all 39 color-role pairs in both themes, 9 badge glyphs and 8 board coordinate pairs: 95 checks, 0 failures (`tokens/contrast-report.txt`).
- `ShahTokens.kt` **compiles**. I copied `C:\projects\shah` (without `private/`) into a scratch folder, added the file and stand-in font files, and ran `./gradlew --offline :core:designsystem:compileDebugKotlin` with the chesskey toolchain (JDK 17, AGP 8.13.2, Kotlin 2.2.21, Compose BOM 2025.10.01). Result: BUILD SUCCESSFUL. The scratch copy was deleted afterwards. Nothing in `C:\projects\shah` or `C:\projects\chesskey` was modified.
- `ShahTokens.kt` values match `tokens.json`: 100 values compared, 0 mismatches.
- Both string XML files parse.

## Not done / uncertain
- **No visual mock-ups or rendered screenshots.** The wireframes are ASCII and nothing has been seen on a device yet. The design review of built screens (STATUS order) is still to come.
- **The app icon and custom icons are specified but not drawn** (`ic_crown_dots`, `ic_coach`, `ic_key_moment`, etc.).
- **Real font files were not downloaded** (the compile used stand-ins). Font APK cost (~1.2–1.6 MB) is my estimate, not measured.
- **Sounds are specified, not produced.**
- The engine level → approximate rating mapping (Level 1–10 ≈ 400–2400+) is a design label and needs calibration in `:core:engine`.
- The **Haptic types** (`SegmentTick`, `GestureEnd`, `Confirm`, `Reject`, `ToggleOn/Off`) assume the Compose 1.9 `HapticFeedbackType` set in BOM 2025.10. They were not compiled; only the tokens file was.
- **Resource clash note:** `:app` already defines `tab_today/tab_games/tab_me/tab_ask`. Keep tab strings in one module only. I propose `:core:designsystem` with `tab_coach` replacing `tab_ask`.

## Open questions (for Miro / Ali)
- **Q1** Rename the 4th tab from «اسأل / Ask» to «المدرّب / Coach»? (My recommendation: yes.)
- **Q2** Coach voice: plain MSA like the UI (my recommendation), or Iraqi dialect for coach messages only?
- **Q3** Digits: Western 0–9 everywhere (my recommendation, matches Chess.com and notation), or Eastern Arabic ٠–٩ in Arabic prose?
- **Q4** Piece letters in Arabic UI: Latin SAN (Nf3, default), figurines (♘f3), or Arabic letters (حf3)?
- **Q5** chesskey import source: phone, file export, or both? The screens support both until the probe finishes.
- **Q6** Puzzles offline: bundle a small Lichess CC0 subset (size?), or fetch on demand?
- **Q7** Default model per provider, to be chosen by `:core:coach` from current model lists.
- **Q8** Who produces the original sounds (synthesise in-house vs. record)?
