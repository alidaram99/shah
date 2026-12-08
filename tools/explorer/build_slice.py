"""Export a compact lookup database from the pre-banded Lichess snapshot."""

import argparse
import hashlib
import json
import sqlite3
import struct
from collections import Counter
from pathlib import Path

import chess  # python-chess, also used by the source database builder

BANDS = "<400|400-600|600-800|800-1000|1000-1200|1200-1400|1400-1600|1600-1800|1800-2000|2000+"
SPEEDS = ("bullet", "blitz", "rapid")
PROMOTIONS = " nbrq"
MINIMUM = 30
HORIZON = 16
FRONTIER = 384


def move_code(uci):
    move = chess.Move.from_uci(uci)
    return move.from_square | move.to_square << 6 | PROMOTIONS.index(uci[4:] or " ") << 12


def course_positions(courses):
    """Reserve positions from authored boards and the legal prefixes of their solutions."""
    layers = [dict() for _ in range(HORIZON)]
    for course in sorted(courses.glob("*.json")):
        content = json.loads(course.read_text(encoding="utf-8-sig"))
        for lesson in content.get("lessons", []):
            for step in lesson.get("steps", []):
                fen = step.get("fen")
                if not fen or fen == "own_game":
                    continue
                board = chess.Board(fen)
                if not board.is_valid():
                    continue
                for uci in [*step.get("solution", []), None]:
                    if board.ply() >= HORIZON:
                        break
                    layers[board.ply()][board.epd()] = board.copy(stack=False)
                    if uci is None:
                        break
                    move = chess.Move.from_uci(uci)
                    if move not in board.legal_moves:
                        break
                    board.push(move)
    return layers


def build(source, destination, courses):
    if destination.exists():
        raise FileExistsError(destination)
    mapping = json.loads(Path(__file__).with_name("lichess_to_chesscom.json").read_text(encoding="utf-8"))
    with sqlite3.connect(source.resolve().as_uri() + "?mode=ro&immutable=1", uri=True) as src:
        metadata = dict(src.execute("SELECT key, value FROM metadata"))
        if (metadata["population"] != "lichess" or metadata["rating_bands"] != BANDS
                or metadata["rating_scale"] != "Chess.com estimate (" + mapping["name"].split(" (")[0] + ")"
                or metadata["source_label"] != "Lichess population (2026-11)"
                or metadata["partial_month"] != "1" or metadata["horizon_plies"] != str(HORIZON)):
            raise ValueError("Unexpected source snapshot or rating mapping")
        cells = [(speed, band) for speed in SPEEDS for band in range(10)]
        samples = {(speed, band): games for speed, band, games in src.execute("SELECT speed, band, games FROM samples")}
        if set(samples) != set(cells):
            raise ValueError("Unexpected speed and band coverage")
        seeds = course_positions(courses)
        if not any(seeds):
            raise ValueError(f"No authored course boards under {courses}")
        destination.parent.mkdir(parents=True, exist_ok=True)
        with sqlite3.connect(destination) as out:
            out.executescript("""
                PRAGMA user_version=2;
                CREATE TABLE samples (cell INTEGER PRIMARY KEY, games INTEGER NOT NULL);
                CREATE TABLE positions (
                    cell INTEGER, epd TEXT, total INTEGER, moves BLOB,
                    PRIMARY KEY (cell, epd)
                ) WITHOUT ROWID;
            """)
            out.executemany("INSERT INTO samples VALUES (?, ?)",
                            ((index, samples[cell]) for index, cell in enumerate(cells)))
            start = chess.Board()
            layer = {start.epd(): start}
            seen = set()
            coverage = Counter()
            for ply in range(HORIZON):
                candidates = {}
                ranks = Counter()
                depth_counts = Counter()
                for epd, board in sorted((layer | seeds[ply]).items()):
                    if epd in seen:
                        continue
                    seen.add(epd)
                    weights = Counter()
                    for cell, (speed, band) in enumerate(cells):
                        replies = src.execute("""
                            SELECT uci, n FROM replies WHERE speed=? AND band=? AND epd=? ORDER BY n DESC, uci
                        """, (speed, band, epd)).fetchall()
                        kept = [(uci, n) for uci, n in replies if n >= MINIMUM]
                        if not kept:
                            continue
                        total = sum(n for _, n in replies)
                        packed = b"".join(struct.pack("<HI", move_code(uci), n) for uci, n in kept)
                        out.execute("INSERT INTO positions VALUES (?, ?, ?, ?)", (cell, epd, total, packed))
                        coverage[cell] += 1
                        depth_counts["cells"] += 1
                        depth_counts["moves"] += len(kept)
                        depth_counts["moves100"] += sum(n >= 100 for _, n in kept)
                        for uci, n in kept:
                            weights[uci] += n * (3 if band in (2, 3) else 1)
                    if weights:
                        depth_counts["positions"] += 1
                    if ply == HORIZON - 1:
                        continue
                    for uci, weight in weights.items():
                        child = board.copy(stack=False)
                        child.push_uci(uci)
                        key = child.epd()
                        if key not in seen:
                            candidates[key] = child
                            ranks[key] += weight
                print(f"ply={ply} seeds={len(seeds[ply])} {dict(depth_counts)}", flush=True)
                ranked = sorted(ranks, key=lambda key: (-ranks[key], key))[:FRONTIER]
                layer = {key: candidates[key] for key in ranked}
            out.commit()
            out.execute("VACUUM")
            for cell, (speed, band) in enumerate(cells):
                print(f"{speed} {band} source_games={samples[speed, band]} positions={coverage[cell]}")
    with destination.open("rb") as data:
        print(f"{destination.stat().st_size} bytes sha256={hashlib.file_digest(data, 'sha256').hexdigest()}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--courses", type=Path,
                        default=Path(__file__).resolve().parents[2] / "app/src/main/assets/courses")
    args = parser.parse_args()
    build(args.source, args.destination, args.courses)
