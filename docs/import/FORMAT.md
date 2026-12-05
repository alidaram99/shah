# Shah import bundle — `shah.chesskey-import` v1

Status: **v1, frozen for wave 2**. Producer: `tools/chesskey-import/chesskey_export.py` (generator `shah/tools/chesskey-import` 1.0.0).
Consumer: the `:core:data` importer (wave 2). This file is the contract. If the exporter and this document disagree, the document wins and the exporter has a bug.

The bundle holds personal games. It lives only in `C:\projects\shah\private\import\` (gitignored) or on the phone. It is never committed and never uploaded.

## 1. Container

| Property | Value |
|---|---|
| File name | `bundle-<YYYY-MM-DD>.json.gz` (local calendar date of export). Beside it, `bundle-<date>.summary.json` holds counts, engines and sources only, no games. |
| Encoding | gzip (RFC 1952) of one UTF-8 JSON object. No BOM. Non-ASCII is emitted literally. |
| Size | About 70 KB compressed / 1 MB raw for 299 classification-only games. A full Room export with lines is about 0.6 MB compressed per 50 games (≈ 4 MB for 300 games). The importer must stream or at least tolerate 50 MB raw. |
| Versioning | `format` must equal `"shah.chesskey-import"`. Reject a `formatVersion` the importer does not know. Within v1, fields are only **added**: ignore unknown fields. A removed or retyped field means `formatVersion` 2. |
| Nulls | Every documented key is present. `null` means "unknown or not available from this source", never "zero". |
| Times | `…At` / `endTime` are ISO-8601 UTC strings `YYYY-MM-DDTHH:MM:SSZ`. `endTimeMs` is the same instant in epoch milliseconds. |

## 2. Top level

```jsonc
{
  "format": "shah.chesskey-import",
  "formatVersion": 1,
  "createdAt": "2026-12-05T22:53:05Z",
  "generator": {"name": "shah/tools/chesskey-import", "version": "1.0.0"},
  "owner": {"platform": "chess.com", "username": "…"} | null,
  "sources": [Source],                 // provenance, ordered; ids S1, S2, …
  "engines": {"E1": Engine, …},        // engine configurations referenced by analyses
  "stats": Stats,                      // counts for the import screen / verification
  "profile": Profile,                  // aggregates
  "games": [Game]                      // sorted by endTimeMs ascending (null first), then key
}
```

### 2.1 Source

| Field | Type | Meaning |
|---|---|---|
| `id` | string | `S1`, `S2`, … Referenced from `Game.sourceIds` and `profile.chesskeyStatistics.sourceId`. |
| `kind` | enum | `chesskey-room-db` (the phone's Room database `chesskey.db`; full data), `chesskey-archive-audit` (the phone's *Save audit report* JSON; classifications only), `chesscom-raw-games` (Chess.com game records used only to attach PGNs), `chesskey-worker-cache` (Windows Worker cache, counts only, `importable: false`). |
| `file` | string | Base name of the input. No directory, to avoid leaking local paths. |
| `sha256`, `bytes` | string, int | Digest and size of the input file (absent for the `chesscom-raw-games` and worker kinds). |
| `capturedAt` | string\|null | Room: file mtime. Audit: when the phone finished the report. |
| kind-specific | | Room: `roomSchema` (Room `user_version`, 9–15 supported), `integrity` (`PRAGMA quick_check`), `games`. Audit: `appBuild`, `snapshotAt`, `synced`, `eligible`, `targetClassifier`, `targetKnowledge`, `games`. Raw games: `records`, `pgnsAttached`. Worker: `results.answers`, `results.maxDepth`, `archive.{task,checkpoint,position_receipt,delivered}`, `reason`. |

### 2.2 Engine (`engines["E<n>"]`)

One entry per distinct engine configuration (same binary, but a different node budget or MultiPV is a different entry).

| Field | Type | Example / meaning |
|---|---|---|
| `engineId` | string | chesskey's identity string, e.g. `desktop/Stockfish 19/<sha256>/nn-1a298aa575a0.nnue/4/256` (PC Worker) or `stockfish-sf_15.1-758f9c93-nnue-ad9b42354671` (phone). |
| `name`, `version` | string\|null | `Stockfish`, `19` / `15.1`. |
| `device` | `desktop`\|`phone`\|null | Where the search ran. |
| `binarySha256` | string\|null | SHA-256 of the Stockfish executable (desktop only). |
| `nnue` | string\|null | Network file name. |
| `threads`, `hashMb`, `multipv` | int\|null | Search settings. |
| `nodesPerPosition`, `msPerPosition` | int\|null | Fixed node budget and time cap per searched position. **This is the strength measure**: chesskey searches by node budget, not fixed depth. Real depth is reported per move (`Move.depth`) when the Room DB is the source. |
| `quality` | `STANDARD`\|`DEEP`\|`MAXIMUM`\|null | chesskey plan quality named in the configuration. |
| `configSamples` | [string] | Up to 3 raw chesskey configuration keys, for audit. |

### 2.3 Stats

`games`, `chesscomGames`, `gamesWithPgn`, `analysedGames`, `analysedFull`, `analysedClassificationsOnly`, `movesWithClassification`, `ownerMovesWithClassification`, `movesWithEval`, `moments`, `firstGame`, `lastGame`, `passes` {pass → games}, `engineUse` {engineRef → games}, `depth` {min, median, max, mean} or null, and `crossCheck` {`bothSources`, `ownerClassMismatches`, `auditOnly`} when a Room DB and an audit both describe a game. The importer should show these counts and may assert them after import.

## 3. Game

| Field | Type | Meaning |
|---|---|---|
| `key` | string | **Stable import identity.** `chesscom:<uuid>` for Chess.com games (the `uuid` field of Chess.com's public monthly-archive records). Otherwise `chesskey:<chesskey game id>`. Re-importing the same key must update, never duplicate. |
| `chesscom` | object\|null | `{uuid, url, kind: "live"\|"daily"\|null, numericId}`. `url`/`numericId` may be null (audit-only games) until joined with Chess.com data. |
| `chesskey` | object | `{gameId, revision, origin}`. `revision` is chesskey's SHA-256 fingerprint of the game record. `origin` ∈ `CHESSCOM`, `LICHESS`, `IMPORT`. chesskey's bundled `AUTHORED`/`STUDY` teaching games are never exported. |
| `sourceIds` | [string] | Sources that contributed. |
| `ownerColor` | `white`\|`black`\|null | The owner's side. |
| `endTime`, `endTimeMs` | | When the game ended (Chess.com `end_time`). |
| `rated` | bool\|null | |
| `timeClass`, `timeControl` | string\|null | Chess.com values (`rapid`, `600+5`). |
| `white`, `black` | `{name, rating}`\|null | |
| `result` | `1-0`\|`0-1`\|`1/2-1/2`\|null | |
| `termination` | string\|null | |
| `startFen` | string\|null | Null means the standard start position. |
| `plies` | int\|null | Main-line length. |
| `pgn` | string\|null | The original PGN text (Chess.com record, clocks included). **Null for audit-only games**: the importer gets the PGN from Shah's own Chess.com sync by `chesscom.uuid` (see §7). |
| `analysis` | Analysis\|null | The chesskey analysis that was **active** on the phone for this game revision. Null = never analysed. |

## 4. Analysis

| Field | Type | Meaning |
|---|---|---|
| `level` | `full`\|`classifications` | `full` (Room DB): every move of both sides, with evals, lines, win %, themes, moments. `classifications` (audit): owner moves only, with classification + state. No evals, no best move, no moments. |
| `engineRef` | string\|null | Key into `engines`. |
| `pass` | `QUICK`\|`STANDARD`\|`DEEP` | chesskey pass. A `MAXIMUM`-quality run is stored as pass `DEEP`; see the engine's `quality`. |
| `classifier` | string | e.g. `ck-class-7`. chesskey's classification rule version. Shah's own classifier must not overwrite it silently (§7). |
| `accuracyVersion` | string\|null | e.g. `ck-acc-4`. |
| `knowledgeVersion` | string\|null | e.g. `review-7/cie-1.3`. chesskey's teaching-layer version. Informational. |
| `evidenceKey` | string | chesskey analysis job key. With `engineRef`, it identifies the exact engine evidence. Use it for idempotency. |
| `publishedAt` | string\|null | When chesskey published this review. |
| `accuracy` | `{white, black, owner}` | Game accuracy 0–100 (chesskey `ck-acc`). Audit-only games carry only the owner's side. |
| `phaseAccuracy` | object\|null | `{WHITE|BLACK: {OPENING|MIDDLEGAME|ENDGAME: number|null}}`. |
| `winGraph` | [number]\|null | chesskey's stored graph: `plies + 1` values, White's winning chance in % per position, index 0 = start. **Informational, for drawing only.** Use `Move.winBefore/winAfter` for numbers: the graph is not guaranteed equal to them. |
| `humanEligible` | bool\|null | chesskey's "opponent verified human" flag. False/unverified for all 299 owner games. |
| `searchStats` | object\|null | Audit only: `{positions, nodes, cpuMs, completedAt}` of the evidence job. |
| `moves` | [Move] | Ascending by `ply`. `full`: every ply chesskey reviewed (normally all). `classifications`: owner plies only. |
| `moments` | [Moment] | Ascending by `ply`, then `kind`. Empty for `classifications`. |
| `ownerFindings` | {label → count} | `full` only: chesskey "understanding" findings attributed to the owner's decisions in this game (latest edition), e.g. `fork`, `pin`, `leaves_undefended`, `allows_mate_in_one`. |

### 4.1 Move

`ply` numbering: ply 1 is the first move after `startFen`. With the standard start, odd plies are White's moves. `fenBefore` is the position before the move.

| Field | Type | `full` | `classifications` | Meaning |
|---|---|:-:|:-:|---|
| `ply` | int | ✓ | ✓ | |
| `side` | `white`\|`black` | ✓ | ✓ | Audit: derived from ply parity, which is valid for standard-start games (all chesskey Chess.com games are `rules: chess`). |
| `owner` | bool | ✓ | ✓ (always true) | The move was played by the owner. |
| `uci`, `san` | string | ✓ | — | Played move. |
| `fenBefore` | string\|null | ✓ | — | |
| `classification` | enum\|null | ✓ | ✓ | `BRILLIANT`, `GREAT`, `BEST`, `EXCELLENT`, `GOOD`, `BOOK`, `INACCURACY`, `MISTAKE`, `MISSED_OPPORTUNITY`, `BLUNDER`. |
| `state` | enum | ✓ | ✓ | `VERIFIED` (assessed by comparison), `FORCED` (only legal or only reasonable move, still classified), `UNSETTLED` (evidence insufficient; treat as provisional, exclude from statistics). |
| `previousClassification` | enum\|null | ✓ | — | Label before chesskey's last reclassification. |
| `winBefore`, `winAfter` | number\|null | ✓ | — | Mover's winning chance in % (0–100), **from the mover's point of view**, before and after the move. |
| `loss` | number\|null | ✓ | — | `max(0, winBefore − winAfter)` in win-% points (verified on 3,531/3,531 fixture moves). |
| `accuracy` | number\|null | ✓ | — | Per-move accuracy 0–100. |
| `bestUci` | string\|null | ✓ | — | Engine's best move in `fenBefore`. |
| `evalBefore` | Score\|null | ✓ | — | Best line's score in `fenBefore`. |
| `evalAfter` | Score\|null | ✓ | — | Score of the played move. Taken from the same comparison search when the played move is among `lines`, otherwise from the next position's search. |
| `playedRank` | int\|null | ✓ | — | Rank of the played move in `lines` (1 = best). Null = not among the searched lines. |
| `evalSource` | `root`\|`position`\|null | ✓ | — | `root`: chesskey's matched same-parent comparison (preferred: the deeper `desktop-adaptive-1` verification root when present, else the original root). `position`: the plain position search, used for the 1–2 % of plies without a comparison, typically forced moves and mate finishes. |
| `depth`, `nodes` | int\|null | ✓ | — | Of the search behind `lines`. Depth 245 (Stockfish's limit) occurs only with a mate score (186/186 such plies in the fixtures). |
| `lines` | [Line] | ✓ | — | The searched candidate lines, rank-ordered (MultiPV 1–4 plus restricted roots that include the played move). |
| `themes` | [string] | ✓ | — | chesskey move themes: `WON_MATERIAL`, `KEPT_ADVANTAGE`, `LEFT_PIECE_EN_PRISE`, `MISSED_MATERIAL`, `MISSED_MATE`, `ALLOWED_MATE`, `DELIVERED_MATE`, … Open set. |
| `phase` | `opening`\|`middlegame`\|`endgame`\|null | ✓ | — | |
| `opening` | string\|null | ✓ | — | Opening name at this decision (ECO-style name from chesskey's CC0 catalogue). |
| `clockMsAfter`, `spentMs` | int\|null | ✓ | — | Only when chesskey judged the PGN clocks reliable. |

**Score** (always **White's point of view**): `{"cp": int}` (centipawns) or `{"mate": int}` (mate in N moves; positive = White mates, negative = Black mates). Verified against chesskey's own published review pages for both sides to move.

**Line**: `{rank, depth, score: Score, bound: "EXACT"|"LOWER"|"UPPER", pv: [uci…], wdl: {win, draw, loss} (per mille, White's point of view) | null}`.

### 4.2 Moment

| Field | Meaning |
|---|---|
| `ply` | The decision the moment refers to. |
| `kind` | From chesskey's game report: `critical` (decisive position), `turning` (evaluation swung), `missed` (missed opportunity), `strong` (strong decision), `defence` (good defence), `conversion` (advantage kept or converted). From chesskey's personal exercises: `exercise`. |
| `source` | `review` \| `exercise`. |
| exercise only | `theme` (e.g. `MISSED_MATE`, `ALLOWED_MATE`, `MISSED_MATERIAL`, `BLUNDER`, `MISTAKE`, `MISSED_OPPORTUNITY`), `classification`, `fen` (puzzle position), `playedUci`, `solutions` [uci] (accepted first moves), `secondSolutions` [uci], `line` [uci] (engine continuation), `state` (`ACTIVE`, …). These are ready-made personal puzzles. |

## 5. Profile

```jsonc
"profile": {
  "asOf": "2026-12-03T11:38:47Z",          // latest game end time in the bundle
  "computed": {                             // recomputed by the exporter from games[] (owner moves only)
    "analysedGames": 299, "ownerMoves": 7461,
    "classes": {"BRILLIANT": n, …, "BLUNDER": n},     // all ten keys always present
    "states": {"FORCED": n, "VERIFIED": n},
    "themes": {…}, "findings": {…},          // full level only; empty otherwise
    "meanOwnerAccuracy": 0.0                  // mean of per-game owner accuracy
  },
  "chesskeyStatistics": {                   // present when an audit is a source: chesskey's own Me-screen numbers
    "sourceId": "S1", "asOf": "…",
    "windows": {"lifetime"|"30"|"90"|"365": {
      "sinceMs", "games", "ownerMoves", "assessed", "classified", "forced", "provisional",
      "excludedFromClasses", "classes": {…}, "drillDown": {…}, "coach": {…},
      "drillDownIdentityMismatches", "coachClassMismatches", "openingGames",
      "identifiedOpeningGames", "accuracyGames", "meanGameAccuracy"}}
  }
}
```

`computed.classes` must equal `chesskeyStatistics.windows.lifetime.classes` when both cover the same games. This holds for the 2026-12-06 bundle. The importer should recompute its own profile from imported moves and may show the chesskey windows as historical reference ("as of …").

## 6. Merge rules applied by the exporter

1. Room DB games first, then audit games keyed by `chesscom:<uuid>`.
2. Same key in both: the Room (`full`) analysis wins. The audit adds its source id, and owner classifications are compared into `stats.crossCheck.ownerClassMismatches`.
3. Audit-only games are added with `level: "classifications"`.
4. `--games` attaches PGN, URL, players and time class by `uuid` and never overrides Room values.

## 7. Importer requirements (wave 2, `:core:data`)

1. **Validate**: gzip → JSON. Check `format` and `formatVersion`. Check `stats.games == games.length`. Abort without partial writes, in one transaction, on failure.
2. **Identity**: upsert by `Game.key`. Store `chesskey.revision` and `analysis.evidenceKey`. Re-importing a bundle with the same `(key, evidenceKey)` is a no-op. A different `evidenceKey` replaces the earlier chesskey-imported analysis for that game.
3. **Join with Chess.com**: for games with `pgn == null`, Shah's Chess.com sync supplies the PGN by matching the archive record's `uuid` to `chesscom.uuid`. Until joined, keep the analysis pending and do not display it on a board. After joining, verify the plies: for every imported owner move, `ply ≤ plies` and the mover's colour (by parity) equals `ownerColor`. Reject the analysis for that game, not the whole import, on mismatch.
4. **Full level**: when `uci` is present, replaying `uci` from `startFen` must reproduce the PGN main line. Treat a mismatch as an analysis/revision conflict and keep the game without analysis.
5. **Provenance is mandatory**: store `engineRef` → engine (name, version, device, nodes/position), `pass`, `classifier`, `publishedAt` and source kind with every imported analysis. The UI can say "Analysed by chesskey, Stockfish 19 (PC), 1M nodes/position, Standard, ck-class-7".
6. **No re-analysis of history**: imported analyses count as complete. Shah may only *add* evidence (e.g. evals for `classifications` games) on explicit user request or under a user-enabled "upgrade" setting. It must never replace a chesskey label with a Shah label without keeping the original (`classifier` differs → keep both and show which is used).
7. **Statistics**: exclude `state == "UNSETTLED"` from class totals. Include `FORCED` in class totals but not in "assessed" (this matches chesskey).
8. **Privacy**: the bundle is personal data. Import from a user-picked file (SAF) or app-private storage. Never upload it. Delete the staging copy after a successful import.

## 8. Minimal example (synthetic)

```json
{"format":"shah.chesskey-import","formatVersion":1,"createdAt":"2026-12-05T22:53:05Z",
 "generator":{"name":"shah/tools/chesskey-import","version":"1.0.0"},
 "owner":{"platform":"chess.com","username":"fixtureowner"},
 "sources":[{"id":"S1","kind":"chesskey-room-db","file":"chesskey.db","sha256":"…","bytes":53248,
             "capturedAt":"2026-12-05T22:52:48Z","roomSchema":15,"integrity":"ok","games":1}],
 "engines":{"E1":{"engineId":"desktop/Stockfish 19/aaaa…/nn-1a298aa575a0.nnue/4/256","name":"Stockfish","version":"19",
   "device":"desktop","binarySha256":"aaaa…","nnue":"nn-1a298aa575a0.nnue","threads":4,"hashMb":256,"multipv":1,
   "nodesPerPosition":1000000,"msPerPosition":6000,"quality":"STANDARD","configSamples":["ck-class-2:…"]}},
 "stats":{"games":1,"…":"…"},
 "profile":{"asOf":"…","computed":{"…":"…"}},
 "games":[{"key":"chesscom:aaaaaaaa-0000-4000-8000-000000000001",
   "chesscom":{"uuid":"aaaaaaaa-0000-4000-8000-000000000001","url":"https://www.chess.com/game/live/123","kind":"live","numericId":"123"},
   "chesskey":{"gameId":"g-1","revision":"rev-1","origin":"CHESSCOM"},"sourceIds":["S1"],
   "ownerColor":"white","endTime":"2026-11-30T00:53:20Z","endTimeMs":1796000000000,"rated":true,
   "timeClass":"rapid","timeControl":"600","white":{"name":"fixtureowner","rating":1500},"black":{"name":"Rival","rating":1490},
   "result":"1-0","termination":null,"startFen":"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1","plies":2,
   "pgn":"[White \"fixtureowner\"]…1. e4 e5 1-0",
   "analysis":{"level":"full","engineRef":"E1","pass":"STANDARD","classifier":"ck-class-7","accuracyVersion":"ck-acc-4",
     "knowledgeVersion":"review-7/cie-1.3","evidenceKey":"g-1:rev-1:STANDARD:cfg","publishedAt":"2026-11-30T00:53:21Z",
     "accuracy":{"white":90.0,"black":80.0,"owner":90.0},"phaseAccuracy":null,"winGraph":[50,51,49],"humanEligible":false,
     "moves":[{"ply":1,"side":"white","owner":true,"uci":"e2e4","san":"e4","fenBefore":"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
       "classification":"BOOK","state":"VERIFIED","previousClassification":null,"winBefore":50,"winAfter":52,"loss":0,"accuracy":99,
       "bestUci":"e2e4","evalBefore":{"cp":30},"evalAfter":{"cp":30},"playedRank":1,"evalSource":"root","depth":20,"nodes":1,
       "lines":[{"rank":1,"depth":20,"score":{"cp":30},"bound":"EXACT","pv":["e2e4","e7e5"],"wdl":{"win":50,"draw":900,"loss":50}}],
       "themes":["KEPT_ADVANTAGE"],"phase":"opening","opening":"King's Pawn Game","clockMsAfter":598000,"spentMs":1200}],
     "moments":[{"ply":2,"kind":"critical","source":"review"}],
     "ownerFindings":{"fork":2}}}]}
```
