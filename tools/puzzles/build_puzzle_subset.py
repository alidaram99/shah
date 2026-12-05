#!/usr/bin/env python3
"""Build Shah's compact, theme-balanced puzzle asset from the Lichess puzzle database (CC0).

Source : https://database.lichess.org/lichess_db_puzzle.csv.zst  (CC0 1.0, see third_party/lichess-puzzles/)
Output : gzip CSV with header
         PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,GameUrl,OpeningTags
         (same columns as the dump minus DailyDate) – read on device by
         io.miro.shah.core.sources.puzzles.PuzzleCsvParser / PuzzleAsset.

Selection (deterministic for a given dump):
  1. keep 400 <= Rating <= 1600, RatingDeviation <= 90, Popularity >= 80, NbPlays >= 200 (defaults; the
     strict 80/90/500 set leaves almost nothing below 700 because low-rated puzzles keep a higher RD);
  2. each puzzle is assigned to ONE bucket = (primary motif, 100-point rating bin); the primary motif is the
     rarest of its motif themes (meta tags such as short/long/crushing/middlegame are not motifs);
  3. buckets get equal quotas, unused quota is water-filled to buckets that still have candidates;
  4. within a bucket the best puzzles win: score = Popularity + 5*log10(NbPlays), ties by PuzzleId.

Usage:
  python -m venv .venv && .venv/Scripts/python -m pip install -r tools/puzzles/requirements.txt
  .venv/Scripts/python -I tools/puzzles/build_puzzle_subset.py --download-dir C:/tmp/lichess-puzzles
  (or --input path/to/lichess_db_puzzle.csv.zst to skip the download)

Requires the `zstandard` package (or Python >= 3.14 with compression.zstd).
"""
from __future__ import annotations

import argparse
import collections
import csv
import gzip
import heapq
import io
import json
import math
import os
import sys
import time
import urllib.request

DUMP_URL = "https://database.lichess.org/lichess_db_puzzle.csv.zst"
USER_AGENT = "Shah/0.1 (io.miro.shah)"
REPO_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DEFAULT_OUTPUT = os.path.join(REPO_ROOT, "core", "sources", "src", "main", "assets", "puzzles",
                              "lichess_puzzles_subset.csv.gz")
DEFAULT_STATS = os.path.join(REPO_ROOT, "third_party", "lichess-puzzles", "subset-stats.json")
OUT_COLUMNS = ["PuzzleId", "FEN", "Moves", "Rating", "RatingDeviation", "Popularity", "NbPlays", "Themes",
               "GameUrl", "OpeningTags"]

# Themes used for balancing: tactical motifs, mate patterns and endgame types a ~600-1200 player trains.
MOTIFS = [
    "hangingPiece", "fork", "pin", "skewer", "discoveredAttack", "discoveredCheck", "doubleCheck",
    "trappedPiece", "deflection", "attraction", "sacrifice", "capturingDefender", "clearance", "interference",
    "intermezzo", "xRayAttack", "quietMove", "defensiveMove", "zugzwang", "exposedKing", "kingsideAttack",
    "attackingF2F7", "advancedPawn", "promotion", "mateIn1", "mateIn2", "mateIn3", "backRankMate",
    "smotheredMate", "rookEndgame", "pawnEndgame", "queenEndgame", "bishopEndgame", "knightEndgame",
]
MOTIF_SET = set(MOTIFS)


def open_zst_text(path: str):
    raw = open(path, "rb")
    try:
        import zstandard  # type: ignore
        stream = zstandard.ZstdDecompressor().stream_reader(raw)
    except ImportError:
        try:
            from compression import zstd  # type: ignore  # Python 3.14+
            stream = zstd.ZstdFile(raw)
        except ImportError:
            sys.exit("Need the 'zstandard' package: pip install -r tools/puzzles/requirements.txt")
    return io.TextIOWrapper(stream, encoding="utf-8", newline="")


def download(dest_dir: str) -> str:
    os.makedirs(dest_dir, exist_ok=True)
    dest = os.path.join(dest_dir, "lichess_db_puzzle.csv.zst")
    req = urllib.request.Request(DUMP_URL, headers={"User-Agent": USER_AGENT})
    if os.path.exists(dest):
        req.add_header("If-Modified-Since", time.strftime("%a, %d %b %Y %H:%M:%S GMT",
                                                          time.gmtime(os.path.getmtime(dest))))
    try:
        with urllib.request.urlopen(req, timeout=60) as resp, open(dest + ".part", "wb") as out:
            while chunk := resp.read(1 << 20):
                out.write(chunk)
        os.replace(dest + ".part", dest)
        print(f"downloaded {dest} ({os.path.getsize(dest) / 1e6:.1f} MB)")
    except urllib.error.HTTPError as e:
        if e.code != 304:
            raise
        print(f"{dest} is current (304)")
    return dest


def rows(path: str):
    reader = csv.reader(open_zst_text(path))
    header = next(reader)
    idx = {name: i for i, name in enumerate(header)}
    missing = [c for c in OUT_COLUMNS if c not in idx]
    if missing:
        sys.exit(f"dump header lacks {missing}: {header}")
    for row in reader:
        if len(row) < len(header) - 1:  # tolerate a missing trailing column only
            continue
        row += [""] * (len(header) - len(row))
        yield {c: row[idx[c]] for c in OUT_COLUMNS}


def eligible(r, a) -> bool:
    try:
        rating, rd = int(r["Rating"]), int(r["RatingDeviation"])
        pop, plays = int(r["Popularity"]), int(r["NbPlays"])
    except ValueError:
        return False
    return (a.min_rating <= rating <= a.max_rating and rd <= a.max_rd and pop >= a.min_popularity
            and plays >= a.min_plays and len(r["Moves"].split()) >= 2)


def score(r) -> float:
    return int(r["Popularity"]) + 5 * math.log10(max(1, int(r["NbPlays"])))


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--input", help="existing lichess_db_puzzle.csv.zst (skips download)")
    p.add_argument("--download-dir", help="where to download the dump (kept outside the repo)")
    p.add_argument("--output", default=DEFAULT_OUTPUT)
    p.add_argument("--stats", default=DEFAULT_STATS, help="selection statistics JSON (not packaged)")
    p.add_argument("--target", type=int, default=45000)
    p.add_argument("--min-rating", type=int, default=400)
    p.add_argument("--max-rating", type=int, default=1600)
    p.add_argument("--bin", type=int, default=100, help="rating bin width")
    p.add_argument("--max-rd", type=int, default=90)
    p.add_argument("--min-popularity", type=int, default=80)
    p.add_argument("--min-plays", type=int, default=200)
    a = p.parse_args()

    if a.input:
        src = a.input
    elif a.download_dir:
        src = download(a.download_dir)
    else:
        sys.exit("give --input or --download-dir")

    # Pass 1: motif frequencies among eligible puzzles (decides each puzzle's primary = rarest motif).
    t0 = time.time()
    freq = collections.Counter()
    total = n_eligible = 0
    for r in rows(src):
        total += 1
        if eligible(r, a):
            n_eligible += 1
            freq.update(t for t in r["Themes"].split() if t in MOTIF_SET)
    print(f"pass 1: {total} puzzles, {n_eligible} eligible ({time.time() - t0:.0f}s)")

    bins = list(range(a.min_rating, a.max_rating, a.bin))  # the last bin also holds max_rating itself
    buckets = [(m, b) for m in MOTIFS if freq[m] > 0 for b in bins]
    quota = math.ceil(a.target / max(1, len(buckets)))
    cap = quota * 6  # keep enough candidates per bucket for water-filling
    heaps: dict = collections.defaultdict(list)
    available = collections.Counter()

    # Pass 2: keep the best `cap` candidates per bucket.
    for r in rows(src):
        if not eligible(r, a):
            continue
        motifs = [t for t in r["Themes"].split() if t in MOTIF_SET]
        if not motifs:
            continue
        primary = min(motifs, key=lambda t: (freq[t], t))
        key = (primary, bin_of(int(r["Rating"]), a, bins))
        available[key] += 1
        item = (score(r), _neg_id(r["PuzzleId"]), r)
        h = heaps[key]
        if len(h) < cap:
            heapq.heappush(h, item)
        elif item[:2] > h[0][:2]:
            heapq.heapreplace(h, item)

    # Water-fill quotas so under-populated buckets donate their share to the others.
    sizes = {k: len(heaps.get(k, [])) for k in buckets}
    alloc = {k: 0 for k in buckets}
    remaining = a.target
    open_keys = [k for k in buckets if sizes[k] > 0]
    while remaining > 0 and open_keys:
        share = max(1, remaining // len(open_keys))
        nxt = []
        for k in open_keys:
            take = min(share, sizes[k] - alloc[k], remaining)
            alloc[k] += take
            remaining -= take
            if alloc[k] < sizes[k]:
                nxt.append(k)
            if remaining == 0:
                break
        open_keys = nxt

    chosen = []
    for k in buckets:
        best = sorted(heaps.get(k, []), key=lambda it: it[:2], reverse=True)[: alloc[k]]
        chosen.extend(it[2] for it in best)
    chosen.sort(key=lambda r: (int(r["Rating"]), r["PuzzleId"]))

    os.makedirs(os.path.dirname(os.path.abspath(a.output)), exist_ok=True)
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(OUT_COLUMNS)
    for r in chosen:
        w.writerow([r[c] for c in OUT_COLUMNS])
    with open(a.output, "wb") as f, gzip.GzipFile(fileobj=f, mode="wb", compresslevel=9, mtime=0,
                                                  filename="") as gz:
        gz.write(buf.getvalue().encode("utf-8"))

    by_primary = collections.Counter()
    by_bin = collections.Counter()
    by_theme = collections.Counter()
    for k in buckets:
        by_primary[k[0]] += alloc[k]
    for r in chosen:
        by_bin[bin_of(int(r["Rating"]), a, bins)] += 1
        by_theme.update(r["Themes"].split())
    stats = {
        "source": DUMP_URL,
        "source_file_bytes": os.path.getsize(src),
        "dump_puzzles": total,
        "eligible": n_eligible,
        "selected": len(chosen),
        "filters": {"rating": [a.min_rating, a.max_rating], "max_rd": a.max_rd,
                    "min_popularity": a.min_popularity, "min_plays": a.min_plays},
        "output": os.path.relpath(a.output, REPO_ROOT).replace("\\", "/"),
        "output_bytes": os.path.getsize(a.output),
        "uncompressed_bytes": len(buf.getvalue().encode("utf-8")),
        "by_rating_bin": {str(b): by_bin[b] for b in bins},
        "by_primary_motif": dict(by_primary.most_common()),
        "theme_occurrences": dict(by_theme.most_common()),
        "generated_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "dump_file_mtime_utc": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(os.path.getmtime(src))),
    }
    stats_path = a.stats
    os.makedirs(os.path.dirname(os.path.abspath(stats_path)), exist_ok=True)
    with open(stats_path, "w", encoding="utf-8") as f:
        json.dump(stats, f, indent=1)
    print(f"selected {len(chosen)} puzzles -> {a.output} ({stats['output_bytes'] / 1e6:.2f} MB gz, "
          f"{stats['uncompressed_bytes'] / 1e6:.2f} MB raw); stats -> {stats_path} ({time.time() - t0:.0f}s)")


def bin_of(rating: int, a, bins) -> int:
    return min(a.min_rating + (rating - a.min_rating) // a.bin * a.bin, bins[-1])


def _neg_id(pid: str):
    # Higher tuple wins in the min-heap comparison; prefer the lexicographically smaller id on equal score.
    return tuple(-ord(c) for c in pid)


if __name__ == "__main__":
    main()
