# Tokens

- `tokens.json` — source of truth (W3C DTCG).
- Compose tokens moved into the module on 2026-12-06:
  `core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt`
- String resources moved to `core/designsystem/src/main/res/values{,-ar}/strings_designsystem.xml`
  (tab labels stay in `:app` only — DECISIONS Q1).
- After any token change run both checks (both must pass):
  ```
  python docs/design/tokens/tools/contrast.py docs/design/tokens/tokens.json > docs/design/tokens/contrast-report.txt
  python docs/design/tokens/tools/check_kt_vs_json.py docs/design/tokens/tokens.json core/designsystem/src/main/kotlin/io/miro/shah/core/designsystem/ShahTokens.kt
  ```
