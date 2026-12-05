# Bundled fonts

Both families are licensed under the **SIL Open Font License 1.1** (full text in each `OFL.txt`).
They are bundled unmodified (no subsetting, no renaming) as static TTFs in
`core/designsystem/src/main/res/font/`.

| Bundled file | Upstream file | SHA-256 |
|---|---|---|
| `inter_regular.ttf` | `extras/ttf/Inter-Regular.ttf` | `40d692fce188e4471e2b3cba937be967878f631ad3ebbbdcd587687c7ebe0c82` |
| `inter_medium.ttf` | `extras/ttf/Inter-Medium.ttf` | `97ad806f526e41546d46365bb3a393145f75b7b1568913db74549ad8b8dba872` |
| `inter_semibold.ttf` | `extras/ttf/Inter-SemiBold.ttf` | `78a843fade9d4612a5567302fb595b56976eb5fcebf4fea5a5912d638bafcde3` |
| `inter_bold.ttf` | `extras/ttf/Inter-Bold.ttf` | `288316099b1e0a47a4716d159098005eef7c0066921f34e3200393dbdb01947f` |
| `ibm_plex_sans_arabic_regular.ttf` | `ibm-plex-sans-arabic/fonts/complete/ttf/IBMPlexSansArabic-Regular.ttf` | `8e0f1046c736bf939d4939ee3ae0116acf61cbcd6592deae7656761627080981` |
| `ibm_plex_sans_arabic_medium.ttf` | `…/IBMPlexSansArabic-Medium.ttf` | `eef162792cf2a6ba5af7943af9f86843b1286ab67aaf615c18c07fd8e97a4a90` |
| `ibm_plex_sans_arabic_semibold.ttf` | `…/IBMPlexSansArabic-SemiBold.ttf` | `1d4ab8b6ebadbb9d85f2ecdcb7cb0bb672420a8ff3388ab4f69d7b98056562aa` |
| `ibm_plex_sans_arabic_bold.ttf` | `…/IBMPlexSansArabic-Bold.ttf` | `b74f809dead12442ed56e02a12c3bcc02076c9ad4e32f17d0a9ca6fc1aafc89e` |

## Sources (official releases only), fetched 2026-12-06

- **Inter 4.1** — Rasmus Andersson / The Inter Project Authors.
  `https://github.com/rsms/inter/releases/download/v4.1/Inter-4.1.zip`
  (zip SHA-256 `9883fdd4a49d4fb66bd8177ba6625ef9a64aa45899767dde3d36aa425756b11e`). Licence: `inter/OFL.txt` (the zip's `LICENSE.txt`).
- **IBM Plex Sans Arabic 1.1.0** — IBM Corp. / Bold Monday. Reserved Font Name "Plex".
  `https://github.com/IBM/plex/releases/download/%40ibm/plex-sans-arabic%401.1.0/ibm-plex-sans-arabic.zip`
  (zip SHA-256 `f03915581aea37d82792c188b08064023a73494d679b8e19f85f5971db714013`). Licence: `ibm-plex-sans-arabic/OFL.txt` (the zip's `LICENSE.txt`).

Size: 8 files, ~2.6 MB uncompressed (Inter static TTFs are ~415 KB each, larger than the
design estimate of 1.2–1.6 MB total). If the APK budget gets tight, subset Inter to
Latin + Latin-1 + punctuation + digits (keep `tnum`); a subset font must then be renamed per
OFL only if it uses a Reserved Font Name (Inter has none; Plex does — do not subset Plex
without renaming).

These licences must be listed in Settings › About › Licences.
