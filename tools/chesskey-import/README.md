# chesskey-import

Exports chesskey's game analyses into a Shah import bundle. The format is in [docs/import/FORMAT.md](../../docs/import/FORMAT.md) and the source inventory in [docs/import/FINDINGS.md](../../docs/import/FINDINGS.md).

Requirements: Python 3.9+, standard library only. Inputs are read-only. SQLite inputs are copied, with their `-wal`/`-shm` files, to a temp folder and only the copy is opened.

```powershell
# Default: auto-discovers the newest chesskey-archive-audit-*.json in Downloads\Mobile Devices,
# a phone DB at C:\projects\shah\private\import\phone\chesskey.db (if present) and the Worker dir.
python tools\chesskey-import\chesskey_export.py --owner <Chess.com handle>

# Explicit inputs
python tools\chesskey-import\chesskey_export.py --no-discover `
    --room  C:\projects\shah\private\import\phone\chesskey.db `
    --audit "$HOME\Downloads\Mobile Devices\chesskey-archive-audit-40.json" `
    --games <chesscom.py SQLite | folder of Chess.com monthly-archive JSON>
```

Output: `C:\projects\shah\private\import\bundle-<date>.json.gz` plus `bundle-<date>.summary.json` (counts, engines and sources only). The tool refuses to write into a git work tree unless the folder is gitignored (`--allow-tracked` overrides this).

Tests use synthetic data only:

```powershell
cd tools\chesskey-import; python -m unittest -v test_chesskey_export
```

**Never commit bundles, phone databases or audit reports.** They contain personal games.
