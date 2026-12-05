# Design decisions (CTO, 2026-12-06) — answers to REPORT.md open questions

- **Q1** 4th tab = «المدرّب» / Coach. Rename `tab_ask` → `tab_coach` in `:app` only (strings live in ONE module).
- **Q2** UI copy: plain Modern Standard Arabic. Coach: plain Arabic by default, with a setting "Coach dialect: Standard / Iraqi" (Ali speaks Iraqi).
- **Q3** Western digits (0–9) everywhere.
- **Q4** SAN in Latin letters by default; figurine notation as a board setting.
- **Q5** Support both: on-device import from chesskey export and file import. (chesskey data is currently not exportable — see FEATURE-PARITY.md key finding 1.)
- **Q6** Bundle a small offline puzzle pack (CC0 lichess puzzles, themed, a few thousand) + fetch more online.
- **Q7** Defaults: Anthropic = latest Sonnet; OpenAI = latest balanced GPT model; both changeable with effort setting. Exact ids resolved in `:core:coach` at build time.
- **Q8** Sounds: our own, synthesized in-house (no third-party packs).
- **Fix before :core:designsystem ships:** board coordinates are 9–10sp text, so they must meet **4.5:1**, not 3:1 (Lapis dark-square 3.45, Walnut 3.75, Slate 4.21 currently fail that). Adjust coordinate colours/weight per theme and re-run `tools/contrast.py tokens.json`.
- **Fix:** every screen (incl. P1 setup, P3 result, all-moves sheet, S3) must list empty/loading/error states before it is built.
- Naming Chess.com as a data source / "Open on Chess.com" is nominative use and allowed; no Chess.com visuals, colours or trade dress.
