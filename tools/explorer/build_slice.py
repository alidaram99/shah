"""Export a compact read-only lookup database from the pre-banded Lichess snapshot."""

import argparse
import hashlib
import json
import sqlite3
import struct
from pathlib import Path

BANDS = "<400|400-600|600-800|800-1000|1000-1200|1200-1400|1400-1600|1600-1800|1800-2000|2000+"
SPEEDS = ("bullet", "blitz", "rapid")
PROMOTIONS = " nbrq"


def move_code(uci):
    def square(file, rank):
        return ord(file) - ord("a") + (int(rank) - 1) * 8
    return square(*uci[:2]) | square(*uci[2:4]) << 6 | PROMOTIONS.index(uci[4:] or " ") << 12


def build(source, destination, minimum):
    if destination.exists():
        raise FileExistsError(destination)
    mapping = json.loads(Path(__file__).with_name("lichess_to_chesscom.json").read_text(encoding="utf-8"))
    with sqlite3.connect(source.resolve().as_uri() + "?mode=ro&immutable=1", uri=True) as src:
        metadata = dict(src.execute("SELECT key, value FROM metadata"))
        if (metadata["population"] != "lichess" or metadata["rating_bands"] != BANDS
                or metadata["rating_scale"] != "Chess.com estimate (" + mapping["name"].split(" (")[0] + ")"
                or metadata["source_label"] != "Lichess population (2026-11)"
                or metadata["partial_month"] != "1" or metadata["horizon_plies"] != "16"):
            raise ValueError("Unexpected source snapshot or rating mapping")
        samples = src.execute("SELECT speed, band, games FROM samples").fetchall()
        if {(speed, band) for speed, band, _ in samples} != {
            (speed, band) for speed in SPEEDS for band in range(10)
        }:
            raise ValueError("Unexpected speed and band coverage")
        destination.parent.mkdir(parents=True, exist_ok=True)
        with sqlite3.connect(destination) as out:
            out.executescript("""
                PRAGMA user_version=1;
                CREATE TABLE positions (
                    cell INTEGER, epd TEXT, total INTEGER, moves BLOB,
                    PRIMARY KEY (cell, epd)
                ) WITHOUT ROWID;
            """)
            for speed, band, games in samples:
                cell = SPEEDS.index(speed) * 10 + band
                seen = kept = edges = shown = total_shown = 0
                rows = src.execute("""
                    SELECT epd, SUM(n), MAX(n) FROM replies
                    WHERE speed=? AND band=? GROUP BY epd
                """, (speed, band))
                for epd, total, largest in rows:
                    seen += total
                    if largest < minimum:
                        continue
                    replies = src.execute("""
                        SELECT uci, n FROM replies
                        WHERE speed=? AND band=? AND epd=? AND n>=?
                        ORDER BY n DESC, uci
                    """, (speed, band, epd, minimum)).fetchall()
                    packed = b"".join(struct.pack("<HI", move_code(uci), n) for uci, n in replies)
                    out.execute("INSERT INTO positions VALUES (?, ?, ?, ?)", (cell, epd, total, packed))
                    kept += 1
                    edges += len(replies)
                    shown += sum(n for _, n in replies)
                    total_shown += total
                print(speed, band, f"games={games} positions={kept} moves={edges} "
                      f"retained_replies={shown}/{seen} position_replies={total_shown}/{seen}", flush=True)
            out.commit()
            out.execute("VACUUM")
    with destination.open("rb") as data:
        print(f"{destination.stat().st_size} bytes sha256={hashlib.file_digest(data, 'sha256').hexdigest()}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--minimum", type=int, default=30)
    args = parser.parse_args()
    if args.minimum < 30:
        parser.error("minimum must be at least 30")
    build(args.source, args.destination, args.minimum)
