#!/usr/bin/env python3
"""Reproducible Chess.com CAPS2 accuracy calibration tool for Shah (:core:analysis).

Fetches and caches public Chess.com reviewed standard games (which include public
Chess.com CAPS2 accuracies) into an external cache directory strictly OUTSIDE the
git repository, analyzes every position with local Stockfish (MultiPV 3), mirrors
Shah's Kotlin GameAnalyzer win-chance / forced-move extraction, and compares clean,
transparent, monotonic, low-parameter accuracy models on a strict temporal split:
  - Train split: older reviewed games (default 40 games)
  - Holdout split: untouched newest reviewed games (default 20 games)

Model selection uses 5-fold game-grouped cross-validation strictly on the train
split. Holdout games are never touched during fitting or model selection.
"""

from __future__ import annotations

import argparse
import concurrent.futures
import csv
import io
import json
import math
import os
import re
import shutil
import tempfile
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

import chess
import chess.engine
import chess.pgn

USER_AGENT = "mirokey-shah-calibration/2.0 (public-data research)"
def _default_engine() -> str:
    env = os.environ.get("STOCKFISH")
    if env:
        return env
    local_app_data = os.environ.get("LOCALAPPDATA")
    if local_app_data:
        candidate = Path(local_app_data) / "Chesskey" / "WorkerApp" / "stockfish.exe"
        if candidate.exists():
            return str(candidate)
    return shutil.which("stockfish") or "stockfish"


DEFAULT_ENGINE = _default_engine()

# Exact constants from Shah's Judgment.kt (pre-R6 baseline).
WIN_CHANCE_SLOPE = 0.00368208
BASELINE_A = 103.1668100711649
BASELINE_B = 0.04354415386753951
BASELINE_C = 3.166924740191411

# Shipped R6 calibrated constants (cutoff_pow_sqrt_2p, mirrored in Judgment.kt).
# Fitted on 40 older reviewed alidaram9 games (both sides, 80 game-sides) at
# Stockfish 19 depth=12 MultiPV=3; selected strictly via 5-fold Train CV.
SHIPPED_VERSION = "r6-caps2-v1"
SHIPPED_LOSS_ZERO = 21.516921
SHIPPED_LOSS_EXPONENT = 0.746844


@dataclass(frozen=True)
class MoveSample:
    ply: int
    side: str  # "white" or "black"
    loss: float
    forced: bool


@dataclass(frozen=True)
class GameFeatures:
    uuid: str
    end_time: int
    time_class: str
    owner_side: str  # "white" or "black"
    white_rating: int
    black_rating: int
    plies: int
    cc_white: float
    cc_black: float
    graph: list[float | None]  # White win chance at positions 0..plies
    white_moves: list[MoveSample]  # non-forced scored moves only
    black_moves: list[MoveSample]  # non-forced scored moves only


def is_inside(path: Path, parent: Path) -> bool:
    try:
        path.resolve().relative_to(parent.resolve())
        return True
    except ValueError:
        return False


def find_repo_root(start: Path) -> Path | None:
    for p in (start.resolve(), *start.resolve().parents):
        if (p / ".git").exists():
            return p
    return None


def get_json(url: str) -> Any:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.load(resp)


def probe_engine_name(engine_path: Path) -> str:
    with chess.engine.SimpleEngine.popen_uci(str(engine_path)) as eng:
        return str(eng.id.get("name") or engine_path.name)


def slugify(text: str) -> str:
    return re.sub(r"[^a-zA-Z0-9._-]+", "_", text).strip("_").lower() or "engine"


def fetch_and_cache_games(
    username: str,
    cache_dir: Path,
    refresh_latest: bool = False,
) -> list[dict[str, Any]]:
    archives_dir = cache_dir / "archives"
    archives_dir.mkdir(parents=True, exist_ok=True)
    index_path = archives_dir / f"{username.lower()}_archives.json"

    if index_path.exists() and not refresh_latest:
        archive_urls = json.loads(index_path.read_text(encoding="utf-8"))["archives"]
    else:
        payload = get_json(f"https://api.chess.com/pub/player/{username}/games/archives")
        archive_urls = payload["archives"]
        index_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")

    games: list[dict[str, Any]] = []
    for idx, url in enumerate(archive_urls):
        parts = url.rstrip("/").split("/")
        ym = f"{parts[-2]}-{parts[-1]}"
        month_path = archives_dir / f"{username.lower()}_{ym}.json"
        is_latest = idx == len(archive_urls) - 1
        if month_path.exists() and not (refresh_latest and is_latest):
            data = json.loads(month_path.read_text(encoding="utf-8"))
        else:
            data = get_json(url)
            month_path.write_text(json.dumps(data), encoding="utf-8")
            time.sleep(0.15)  # Chess.com PubAPI requests serial polite polling.
        games.extend(data.get("games", []))
    return games


def select_reviewed_games(raw_games: list[dict[str, Any]], username: str) -> list[dict[str, Any]]:
    seen: set[str] = set()
    reviewed: list[dict[str, Any]] = []
    user_low = username.lower()
    for g in raw_games:
        if g.get("rules", "chess") != "chess":
            continue
        pgn_text = g.get("pgn")
        acc = g.get("accuracies")
        if not pgn_text or not isinstance(acc, dict):
            continue
        if acc.get("white") is None or acc.get("black") is None:
            continue
        white_u = str(g.get("white", {}).get("username", "")).lower()
        black_u = str(g.get("black", {}).get("username", "")).lower()
        if user_low not in (white_u, black_u):
            continue
        uid = str(g.get("uuid") or g.get("url") or "")
        if not uid or uid in seen:
            continue
        parsed = chess.pgn.read_game(io.StringIO(pgn_text))
        if parsed is None:
            continue
        moves = list(parsed.mainline_moves())
        if len(moves) < 2:
            continue
        seen.add(uid)
        reviewed.append(g)
    reviewed.sort(key=lambda g: (int(g.get("end_time", 0)), str(g.get("uuid", ""))), reverse=True)
    return reviewed


def _score_cp_mate_white(info: dict[str, Any]) -> tuple[int, int | None]:
    pov = info["score"].pov(chess.WHITE)
    mate = pov.mate()
    cp = pov.score(mate_score=100000)
    return int(cp or 0), mate


def _terminal_kind(board: chess.Board, seen_counts: dict[str, int]) -> str | None:
    if board.is_checkmate():
        return "checkmate"
    if (
        board.is_stalemate()
        or board.is_insufficient_material()
        or board.halfmove_clock >= 100
        or seen_counts.get(board.epd(), 0) >= 3
    ):
        return "draw"
    return None


def _analyze_single_game_worker(task: tuple[str, str, str, int, int, str]) -> tuple[str, int]:
    uuid, pgn_text, engine_path, depth, multipv, out_path_str = task
    out_path = Path(out_path_str)
    if out_path.exists():
        data = json.loads(out_path.read_text(encoding="utf-8"))
        return uuid, len(data["positions"]) - 1

    game = chess.pgn.read_game(io.StringIO(pgn_text))
    assert game is not None
    board = game.board()
    moves = list(game.mainline_moves())

    positions_out: list[dict[str, Any]] = []
    seen_counts: dict[str, int] = {}

    with chess.engine.SimpleEngine.popen_uci(engine_path) as eng:
        eng.configure({"Threads": 1, "Hash": 64})
        for i in range(len(moves) + 1):
            key = board.epd()
            seen_counts[key] = seen_counts.get(key, 0) + 1
            term = _terminal_kind(board, seen_counts)
            legal_count = board.legal_moves.count()
            entry: dict[str, Any] = {
                "ply": i,
                "side_to_move": "white" if board.turn == chess.WHITE else "black",
                "terminal": term,
                "legal_moves": legal_count,
                "lines": [],
            }
            if term is None and legal_count > 0:
                infos = eng.analyse(board, chess.engine.Limit(depth=depth), multipv=multipv)
                if isinstance(infos, dict):
                    infos = [infos]
                lines: list[list[Any]] = []
                for info in infos:
                    pv = info.get("pv") or []
                    if not pv:
                        continue
                    cp_w, mate_w = _score_cp_mate_white(info)
                    lines.append([pv[0].uci(), cp_w, mate_w])
                entry["lines"] = lines
            positions_out.append(entry)
            if i < len(moves):
                board.push(moves[i])

    out_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = out_path.with_suffix(".tmp")
    tmp_path.write_text(
        json.dumps(
            {
                "uuid": uuid,
                "depth": depth,
                "multipv": multipv,
                "moves": [m.uci() for m in moves],
                "positions": positions_out,
            }
        ),
        encoding="utf-8",
    )
    tmp_path.replace(out_path)
    return uuid, len(moves)


def ensure_evals_cached(
    games: list[dict[str, Any]],
    engine_path: Path,
    engine_name: str,
    depth: int,
    multipv: int,
    cache_dir: Path,
    workers: int,
) -> Path:
    eval_dir = cache_dir / "evals" / f"{slugify(engine_name)}_d{depth}_mpv{multipv}"
    eval_dir.mkdir(parents=True, exist_ok=True)

    tasks: list[tuple[str, str, str, int, int, str]] = []
    cached_count = 0
    for g in games:
        uid = str(g["uuid"])
        out_path = eval_dir / f"{uid}.json"
        if out_path.exists():
            cached_count += 1
        else:
            tasks.append((uid, g["pgn"], str(engine_path), depth, multipv, str(out_path)))

    if not tasks:
        print(f"All {cached_count} game evals loaded from cache ({eval_dir}).", flush=True)
        return eval_dir

    print(
        f"Analyzing {len(tasks)} games ({cached_count} cached) with {engine_name} "
        f"depth={depth} multipv={multipv} workers={workers}...",
        flush=True,
    )
    t0 = time.perf_counter()
    done = 0
    with concurrent.futures.ProcessPoolExecutor(max_workers=max(1, workers)) as pool:
        for uid, plies in pool.map(_analyze_single_game_worker, tasks):
            done += 1
            if done % 5 == 0 or done == len(tasks):
                dt = time.perf_counter() - t0
                print(f"  [{done}/{len(tasks)}] {uid[:8]} ({plies} plies) elapsed={dt:.1f}s", flush=True)
    return eval_dir


# --- Exact mirror of Shah Kotlin WinChance & GameAnalyzer loss extraction ---


def win_chance_white(cp_white: int, mate_white: int | None) -> float:
    if mate_white is not None:
        return 100.0 if mate_white > 0 else 0.0
    clamped = max(-4000, min(4000, cp_white))
    return 100.0 / (1.0 + math.exp(-WIN_CHANCE_SLOPE * clamped))


def win_chance_for_side(cp_white: int, mate_white: int | None, side: str) -> float:
    w = win_chance_white(cp_white, mate_white)
    return w if side == "white" else 100.0 - w


def extract_game_features(
    raw_game: dict[str, Any],
    eval_payload: dict[str, Any],
    username: str,
) -> GameFeatures:
    positions = eval_payload["positions"]
    moves_uci = eval_payload["moves"]

    def score_at(idx: int) -> tuple[int, int | None] | None:
        pos = positions[idx]
        term = pos["terminal"]
        if term == "checkmate":
            return (0, -1 if pos["side_to_move"] == "white" else 1)
        if term == "draw":
            return (0, None)
        lines = pos["lines"]
        if not lines:
            return None
        return (int(lines[0][1]), lines[0][2])

    graph: list[float | None] = []
    for i in range(len(positions)):
        sc = score_at(i)
        graph.append(win_chance_white(sc[0], sc[1]) if sc is not None else None)

    white_moves: list[MoveSample] = []
    black_moves: list[MoveSample] = []

    for i in range(1, len(moves_uci) + 1):
        parent = positions[i - 1]
        child = positions[i]
        move_uci = moves_uci[i - 1]
        side = parent["side_to_move"]
        forced = int(parent["legal_moves"]) == 1
        parent_lines = parent["lines"]
        if not parent_lines:
            continue
        best_uci, best_cp, best_mate = parent_lines[0][0], int(parent_lines[0][1]), parent_lines[0][2]
        played_line = next((ln for ln in parent_lines if ln[0] == move_uci), None)
        if child["terminal"] is not None:
            played_score = score_at(i)
        elif played_line is not None:
            played_score = (int(played_line[1]), played_line[2])
        else:
            child_lines = child["lines"]
            played_score = (int(child_lines[0][1]), child_lines[0][2]) if child_lines else None
        if played_score is None:
            continue

        top = best_uci == move_uci
        win_best_raw = win_chance_for_side(best_cp, best_mate, side)
        win_played_raw = win_chance_for_side(played_score[0], played_score[1], side)
        win_best = max(win_best_raw, win_played_raw if top else 0.0)
        win_played = win_best if top else min(win_played_raw, win_best)
        loss = max(0.0, win_best - win_played)

        if not forced:
            sample = MoveSample(ply=i, side=side, loss=loss, forced=False)
            if side == "white":
                white_moves.append(sample)
            else:
                black_moves.append(sample)

    white_user = str(raw_game.get("white", {}).get("username", "")).lower()
    owner_side = "white" if white_user == username.lower() else "black"
    acc = raw_game["accuracies"]
    return GameFeatures(
        uuid=str(raw_game["uuid"]),
        end_time=int(raw_game.get("end_time", 0)),
        time_class=str(raw_game.get("time_class", "")),
        owner_side=owner_side,
        white_rating=int(raw_game.get("white", {}).get("rating") or 0),
        black_rating=int(raw_game.get("black", {}).get("rating") or 0),
        plies=len(moves_uci),
        cc_white=float(acc["white"]),
        cc_black=float(acc["black"]),
        graph=graph,
        white_moves=white_moves,
        black_moves=black_moves,
    )


# --- Volatility weights (exact mirror of pre-R6 Judgment.kt Accuracy.game) ---


def volatility_weights(
    plies: list[int],
    graph: list[float | None],
    w_min: float = 0.5,
    w_max: float = 12.0,
) -> list[float]:
    n = len(graph)
    window = max(2, min(8, (n - 1) // 10))
    out: list[float] = []
    for ply in plies:
        if ply - 1 < 0 or ply >= n or graph[ply - 1] is None or graph[ply] is None:
            out.append(w_min)
            continue
        if not (math.isfinite(graph[ply - 1]) and math.isfinite(graph[ply])):  # type: ignore[arg-type]
            out.append(w_min)
            continue
        start = max(0, ply - window // 2)
        start = min(start, max(0, n - window))
        until = min(n, start + window)
        while start < ply - 1 and any(v is None or not math.isfinite(v) for v in graph[start : ply - 1]):
            start += 1
        while until > ply + 1 and any(v is None or not math.isfinite(v) for v in graph[ply + 1 : until]):
            until -= 1
        xs = [float(v) for v in graph[start:until] if v is not None and math.isfinite(v)]
        if len(xs) < 2:
            out.append(w_min)
            continue
        mean = sum(xs) / len(xs)
        sd = math.sqrt(sum((x - mean) ** 2 for x in xs) / len(xs))
        out.append(max(w_min, min(w_max, sd)))
    return out


# --- Candidate monotonic, low-parameter accuracy models ---


def clamp100(x: float) -> float:
    if not math.isfinite(x):
        return 0.0
    return max(0.0, min(100.0, x))


def move_acc_exp(loss: float, b: float, c: float) -> float:
    if math.isnan(loss):
        return 0.0
    if loss <= 0.0:
        return 100.0
    if not math.isfinite(loss):
        return 0.0
    return clamp100((100.0 + c) * math.exp(-b * loss) - c)


def move_acc_stretched(loss: float, k: float, p: float, c: float = 0.0) -> float:
    if math.isnan(loss):
        return 0.0
    if loss <= 0.0:
        return 100.0
    if not math.isfinite(loss):
        return 0.0
    return clamp100((100.0 + c) * math.exp(-k * (loss ** p)) - c)


def move_acc_cutoff_pow(loss: float, l0: float, p: float) -> float:
    if math.isnan(loss):
        return 0.0
    if loss <= 0.0:
        return 100.0
    if not math.isfinite(loss) or loss >= l0:
        return 0.0
    return clamp100(100.0 * (1.0 - (loss / l0) ** p))


def shipped_move_accuracy(loss: float) -> float:
    """Reference implementation of Shah's shipped R6 WinChance.moveAccuracy."""
    return move_acc_cutoff_pow(loss, SHIPPED_LOSS_ZERO, SHIPPED_LOSS_EXPONENT)


def shipped_game_accuracy(move_accs: list[float], min_moves: int = 1) -> float | None:
    """Reference implementation of Shah's shipped R6 Accuracy.game."""
    if not move_accs or len(move_accs) < min_moves:
        return None
    return aggregate_power_mean(move_accs, 0.5)


def aggregate_weighted_harmonic(
    move_accs: list[float],
    vol_weights: list[float],
    alpha: float,
    h_floor: float,
) -> float:
    if not move_accs:
        return 0.0
    wsum = sum(vol_weights)
    weighted = sum(a * w for a, w in zip(move_accs, vol_weights)) / wsum if wsum > 0 else sum(move_accs) / len(move_accs)
    if alpha >= 1.0:
        return clamp100(weighted)
    harmonic = len(move_accs) / sum(1.0 / max(h_floor, a) for a in move_accs)
    return clamp100(alpha * weighted + (1.0 - alpha) * harmonic)


def aggregate_power_mean(move_accs: list[float], q: float) -> float:
    """Unweighted generalized power mean M_q(acc_i) for q > 0.

    For q = 0.5 this is the square-root mean: (mean(sqrt(acc_i)))^2.
    Preserves exact 100.0 when all moves are 100.0, stays strictly bounded in
    [0.0, 100.0], is strictly monotonic in every move accuracy, and handles
    0.0 blunder moves smoothly without collapsing to 0 like a harmonic mean.
    """
    if not move_accs:
        return 0.0
    sanitized = [clamp100(a) for a in move_accs]
    if q == 0.5:
        root_mean = sum(math.sqrt(a) for a in sanitized) / len(sanitized)
        return clamp100(root_mean * root_mean)
    if q == 1.0:
        return clamp100(sum(sanitized) / len(sanitized))
    mean_pow = sum((a ** q) for a in sanitized) / len(sanitized)
    return clamp100(mean_pow ** (1.0 / q))


@dataclass
class SideRecord:
    game_idx: int
    uuid: str
    side: str
    is_owner: bool
    cc_acc: float
    losses: list[float]
    vol_weights: list[float]


def build_side_records(features: list[GameFeatures]) -> list[SideRecord]:
    records: list[SideRecord] = []
    for idx, g in enumerate(features):
        for side, moves, cc in (
            ("white", g.white_moves, g.cc_white),
            ("black", g.black_moves, g.cc_black),
        ):
            if not moves:
                continue
            plies = [m.ply for m in moves]
            losses = [m.loss for m in moves]
            vw = volatility_weights(plies, g.graph)
            records.append(
                SideRecord(
                    game_idx=idx,
                    uuid=g.uuid,
                    side=side,
                    is_owner=(side == g.owner_side),
                    cc_acc=cc,
                    losses=losses,
                    vol_weights=vw,
                )
            )
    return records


def predict_baseline(rec: SideRecord) -> float:
    accs = [
        clamp100(BASELINE_A * math.exp(-BASELINE_B * max(0.0, l)) - BASELINE_C)
        for l in rec.losses
    ]
    return aggregate_weighted_harmonic(accs, rec.vol_weights, alpha=0.5, h_floor=1.0)


@dataclass
class ModelSpec:
    name: str
    description: str
    param_names: tuple[str, ...]
    bounds: tuple[tuple[float, float], ...]
    starts: tuple[tuple[float, ...], ...]
    predict_fn: Callable[[SideRecord, tuple[float, ...]], float]


MODEL_SPECS: list[ModelSpec] = [
    ModelSpec(
        name="exp_arith_2p",
        description="moveAcc=clamp((100+c)*exp(-b*loss)-c); arithmetic mean (2 params)",
        param_names=("b", "c"),
        bounds=((0.005, 0.25), (0.0, 100.0)),
        starts=((0.05, 0.0), (0.04, 10.0), (0.08, 25.0)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_exp(l, p[0], p[1]) for l in r.losses], 1.0),
    ),
    ModelSpec(
        name="exp_vol_harm_4p",
        description="moveAcc=clamp((100+c)*exp(-b*loss)-c); alpha*volMean+(1-alpha)*harmMean(floor) (4 params)",
        param_names=("b", "c", "alpha", "h_floor"),
        bounds=((0.005, 0.25), (0.0, 100.0), (0.0, 1.0), (1.0, 40.0)),
        starts=((0.04, 3.0, 0.5, 10.0), (0.06, 15.0, 0.3, 15.0), (0.03, 0.0, 0.8, 5.0)),
        predict_fn=lambda r, p: aggregate_weighted_harmonic(
            [move_acc_exp(l, p[0], p[1]) for l in r.losses], r.vol_weights, p[2], p[3]
        ),
    ),
    ModelSpec(
        name="shifted_exp_sqrt_2p",
        description="moveAcc=clamp((100+c)*exp(-b*loss)-c); sqrt-mean (mean(sqrt(acc)))^2 (2 params)",
        param_names=("b", "c"),
        bounds=((0.005, 0.25), (0.0, 200.0)),
        starts=((0.06, 25.0), (0.04, 60.0), (0.02, 120.0), (0.08, 10.0)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_exp(l, p[0], p[1]) for l in r.losses], 0.5),
    ),
    ModelSpec(
        name="shifted_exp_pmean_3p",
        description="moveAcc=clamp((100+c)*exp(-b*loss)-c); power mean M_q (3 params)",
        param_names=("b", "c", "q"),
        bounds=((0.005, 0.25), (0.0, 200.0), (0.1, 1.5)),
        starts=((0.06, 30.0, 0.5), (0.04, 60.0, 0.6), (0.08, 15.0, 0.5)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_exp(l, p[0], p[1]) for l in r.losses], p[2]),
    ),
    ModelSpec(
        name="stretched_sqrt_2p",
        description="moveAcc=100*exp(-k*loss^p); sqrt-mean (mean(sqrt(acc)))^2 (2 params)",
        param_names=("k", "p"),
        bounds=((0.002, 0.25), (0.5, 2.2)),
        starts=((0.05, 1.2), (0.06, 1.25), (0.03, 1.0)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_stretched(l, p[0], p[1], 0.0) for l in r.losses], 0.5),
    ),
    ModelSpec(
        name="cutoff_pow_sqrt_2p",
        description="moveAcc=100*max(0, 1-(loss/L0)^p); sqrt-mean (mean(sqrt(acc)))^2 (2 params)",
        param_names=("L0", "p"),
        bounds=((5.0, 60.0), (0.4, 3.0)),
        starts=((15.0, 1.0), (20.0, 0.8), (22.0, 1.2), (25.0, 1.5)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_cutoff_pow(l, p[0], p[1]) for l in r.losses], 0.5),
    ),
    ModelSpec(
        name="cutoff_pow_pmean_3p",
        description="moveAcc=100*max(0, 1-(loss/L0)^p); power mean M_q (3 params)",
        param_names=("L0", "p", "q"),
        bounds=((5.0, 60.0), (0.4, 3.0), (0.1, 1.5)),
        starts=((20.0, 0.8, 0.5), (15.0, 1.0, 0.6), (22.0, 1.2, 0.5)),
        predict_fn=lambda r, p: aggregate_power_mean([move_acc_cutoff_pow(l, p[0], p[1]) for l in r.losses], p[2]),
    ),
]


def _huber_loss(err: float, delta: float = 1.5) -> float:
    a = abs(err)
    return 0.5 * a * a / delta if a <= delta else a - 0.5 * delta


def _nelder_mead_bounded(
    obj: Callable[[list[float]], float],
    x0: tuple[float, ...],
    bounds: tuple[tuple[float, float], ...],
    max_iter: int = 350,
    tol: float = 1e-7,
) -> tuple[tuple[float, ...], float]:
    """Deterministic bounded Nelder-Mead simplex optimizer (pure Python)."""
    dim = len(x0)

    def clip(vec: list[float]) -> list[float]:
        return [max(lo, min(hi, v)) for v, (lo, hi) in zip(vec, bounds)]

    simplex: list[list[float]] = [clip(list(x0))]
    for i in range(dim):
        lo, hi = bounds[i]
        step = 0.12 * (hi - lo)
        v = list(simplex[0])
        v[i] = v[i] + step if v[i] + step <= hi else v[i] - step
        simplex.append(clip(v))

    fvals = [obj(v) for v in simplex]

    for _ in range(max_iter):
        order = sorted(range(dim + 1), key=lambda i: fvals[i])
        simplex = [simplex[i] for i in order]
        fvals = [fvals[i] for i in order]
        if fvals[-1] - fvals[0] < tol:
            break

        centroid = [sum(simplex[j][d] for j in range(dim)) / dim for d in range(dim)]
        xr = clip([centroid[d] + (centroid[d] - simplex[-1][d]) for d in range(dim)])
        fr = obj(xr)

        if fvals[0] <= fr < fvals[-2]:
            simplex[-1], fvals[-1] = xr, fr
            continue
        if fr < fvals[0]:
            xe = clip([centroid[d] + 2.0 * (xr[d] - centroid[d]) for d in range(dim)])
            fe = obj(xe)
            if fe < fr:
                simplex[-1], fvals[-1] = xe, fe
            else:
                simplex[-1], fvals[-1] = xr, fr
            continue

        xc = clip([centroid[d] + 0.5 * (simplex[-1][d] - centroid[d]) for d in range(dim)])
        fc = obj(xc)
        if fc < fvals[-1]:
            simplex[-1], fvals[-1] = xc, fc
            continue

        best = simplex[0]
        for j in range(1, dim + 1):
            simplex[j] = clip([best[d] + 0.5 * (simplex[j][d] - best[d]) for d in range(dim)])
            fvals[j] = obj(simplex[j])

    best_idx = min(range(dim + 1), key=lambda i: fvals[i])
    return tuple(simplex[best_idx]), fvals[best_idx]


def fit_model(
    spec: ModelSpec,
    train_records: list[SideRecord],
    objective: str = "mae",
) -> tuple[float, ...]:
    def loss_fn(params: list[float]) -> float:
        pt = tuple(params)
        total = 0.0
        for r in train_records:
            err = spec.predict_fn(r, pt) - r.cc_acc
            if objective == "huber":
                total += _huber_loss(err, delta=1.5)
            elif objective == "mse":
                total += err * err
            else:
                total += abs(err)
        return total / len(train_records)

    best_params: tuple[float, ...] | None = None
    best_val = float("inf")
    for start in spec.starts:
        p, val = _nelder_mead_bounded(loss_fn, start, spec.bounds)
        if val < best_val:
            best_val = val
            best_params = p
    assert best_params is not None
    polished, pval = _nelder_mead_bounded(loss_fn, best_params, spec.bounds, max_iter=250, tol=1e-8)
    return polished if pval <= best_val else best_params


def percentile(sorted_vals: list[float], q: float) -> float:
    if not sorted_vals:
        return 0.0
    if len(sorted_vals) == 1:
        return sorted_vals[0]
    pos = q * (len(sorted_vals) - 1)
    lo = int(math.floor(pos))
    hi = min(len(sorted_vals) - 1, lo + 1)
    frac = pos - lo
    return sorted_vals[lo] * (1.0 - frac) + sorted_vals[hi] * frac


def evaluate_predictions(preds: list[float], targets: list[float]) -> dict[str, float]:
    assert len(preds) == len(targets) and len(preds) > 0
    signed = [p - t for p, t in zip(preds, targets)]
    abs_err = sorted(abs(e) for e in signed)
    n = len(signed)
    return {
        "n": n,
        "mae": round(sum(abs_err) / n, 4),
        "median_ae": round(percentile(abs_err, 0.50), 4),
        "p90_ae": round(percentile(abs_err, 0.90), 4),
        "worst_ae": round(abs_err[-1], 4),
        "rmse": round(math.sqrt(sum(e * e for e in signed) / n), 4),
        "bias": round(sum(signed) / n, 4),
        "within_3_pct": round(100.0 * sum(1 for a in abs_err if a <= 3.0) / n, 2),
        "within_5_pct": round(100.0 * sum(1 for a in abs_err if a <= 5.0) / n, 2),
    }


def cross_validate_model(
    spec: ModelSpec,
    train_games: list[GameFeatures],
    fit_sides: str,
    folds: int = 5,
    objective: str = "mae",
) -> dict[str, Any]:
    """Game-grouped k-fold CV strictly within the train split."""
    n_games = len(train_games)
    all_recs = build_side_records(train_games)
    oof_owner_preds: list[float] = []
    oof_owner_targets: list[float] = []
    oof_both_preds: list[float] = []
    oof_both_targets: list[float] = []

    for fold in range(folds):
        val_indices = {i for i in range(n_games) if i % folds == fold}
        tr_recs = [
            r for r in all_recs
            if r.game_idx not in val_indices and (fit_sides == "both" or r.is_owner)
        ]
        va_recs = [r for r in all_recs if r.game_idx in val_indices]
        params = fit_model(spec, tr_recs, objective=objective)
        for r in va_recs:
            pred = spec.predict_fn(r, params)
            oof_both_preds.append(pred)
            oof_both_targets.append(r.cc_acc)
            if r.is_owner:
                oof_owner_preds.append(pred)
                oof_owner_targets.append(r.cc_acc)

    return {
        "owner": evaluate_predictions(oof_owner_preds, oof_owner_targets),
        "both": evaluate_predictions(oof_both_preds, oof_both_targets),
    }


def format_metrics_line(label: str, m: dict[str, float]) -> str:
    return (
        f"{label:28s} n={int(m['n']):3d} | MAE={m['mae']:5.2f} | Med={m['median_ae']:5.2f} | "
        f"p90={m['p90_ae']:5.2f} | Max={m['worst_ae']:5.2f} | Bias={m['bias']:+6.2f} | "
        f"<=3:{m['within_3_pct']:5.1f}% | <=5:{m['within_5_pct']:5.1f}%"
    )


def emit_parity_vectors() -> dict[str, Any]:
    """Emit deterministic synthetic parity vectors matching Kotlin AccuracyCalibrationTest."""
    losses = [0.0, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 20.0, 21.516921, 25.0, 50.0, 100.0]
    move_vectors = [
        {"loss": l, "accuracy": round(shipped_move_accuracy(l), 12)}
        for l in losses
    ]
    synthetic_games = {
        "perfect_game": [0.0, 0.0, 0.0, 0.0, 0.0, 0.0],
        "clean_club_game": [0.0, 0.4, 1.2, 0.0, 2.5, 0.8, 0.0, 3.1, 0.0, 1.5],
        "single_blunder_game": [0.0, 0.0, 0.5, 1.0, 0.0, 35.0, 0.0, 0.0, 0.2, 0.0],
        "tactical_slugfest": [0.0, 4.5, 12.0, 2.0, 24.0, 8.5, 0.0, 15.0, 3.0, 28.0],
        "collapse_game": [15.0, 22.0, 30.0, 18.0, 40.0, 25.0],
    }
    game_vectors = {}
    for name, game_losses in synthetic_games.items():
        accs = [shipped_move_accuracy(l) for l in game_losses]
        game_vectors[name] = {
            "losses": game_losses,
            "game_accuracy": round(shipped_game_accuracy(accs) or 0.0, 12),
        }
    return {
        "version": SHIPPED_VERSION,
        "loss_zero": SHIPPED_LOSS_ZERO,
        "loss_exponent": SHIPPED_LOSS_EXPONENT,
        "move_vectors": move_vectors,
        "game_vectors": game_vectors,
    }


def main() -> int:
    ap = argparse.ArgumentParser(description="Calibrate Shah accuracy against Chess.com CAPS2.")
    ap.add_argument("--username", default="alidaram9")
    ap.add_argument("--train-games", type=int, default=40)
    ap.add_argument("--holdout-games", type=int, default=20)
    ap.add_argument("--depth", type=int, default=12)
    ap.add_argument("--multipv", type=int, default=3)
    ap.add_argument("--workers", type=int, default=min(8, os.cpu_count() or 1))
    ap.add_argument("--engine", type=Path, default=Path(DEFAULT_ENGINE))
    ap.add_argument(
        "--cache-dir",
        type=Path,
        default=Path(tempfile.gettempdir()) / "shah-calibration-cache",
        help="External cache directory strictly OUTSIDE the git repository.",
    )
    ap.add_argument("--refresh", action="store_true", help="Re-fetch newest Chess.com archive month.")
    ap.add_argument("--fit-sides", choices=("owner", "both"), default="both")
    ap.add_argument("--objective", choices=("mae", "huber", "mse"), default="mae")
    ap.add_argument(
        "--emit-parity-vectors",
        action="store_true",
        help="Print deterministic synthetic parity vectors for Kotlin unit tests and exit.",
    )
    args = ap.parse_args()

    if args.emit_parity_vectors:
        print(json.dumps(emit_parity_vectors(), indent=2))
        return 0

    repo_root = find_repo_root(Path(__file__).resolve().parent)
    if repo_root is not None and is_inside(args.cache_dir, repo_root):
        raise SystemExit(
            f"Refusing to place cache inside git repository ({repo_root}): {args.cache_dir}. "
            "Pass an external --cache-dir."
        )
    if not args.engine.exists():
        raise SystemExit(f"Stockfish binary not found: {args.engine}")

    engine_name = probe_engine_name(args.engine)
    print(f"Engine: {engine_name} ({args.engine})", flush=True)

    raw_games = fetch_and_cache_games(args.username, args.cache_dir, refresh_latest=args.refresh)
    reviewed = select_reviewed_games(raw_games, args.username)
    needed = args.train_games + args.holdout_games
    if len(reviewed) < needed:
        raise SystemExit(f"Only {len(reviewed)} reviewed standard games available, need {needed}.")

    selected = reviewed[:needed]
    eval_dir = ensure_evals_cached(
        selected, args.engine, engine_name, args.depth, args.multipv, args.cache_dir, args.workers
    )

    all_features: list[GameFeatures] = []
    for g in selected:
        eval_payload = json.loads((eval_dir / f"{g['uuid']}.json").read_text(encoding="utf-8"))
        feat = extract_game_features(g, eval_payload, args.username)
        if feat.white_moves and feat.black_moves:
            all_features.append(feat)

    holdout_games = all_features[: args.holdout_games]
    train_games = all_features[args.holdout_games : args.holdout_games + args.train_games]

    print(
        f"\nDataset ({args.username}): {len(raw_games)} total games, {len(reviewed)} reviewed standard games.\n"
        f"Split: {len(train_games)} older train games + {len(holdout_games)} untouched newest holdout games "
        f"(depth={args.depth}, MultiPV={args.multipv}, fit_sides={args.fit_sides}, obj={args.objective}).\n",
        flush=True,
    )

    train_recs = build_side_records(train_games)
    holdout_recs = build_side_records(holdout_games)
    train_owner = [r for r in train_recs if r.is_owner]
    holdout_owner = [r for r in holdout_recs if r.is_owner]
    fit_recs = train_recs if args.fit_sides == "both" else train_owner

    # Baseline evaluation
    baseline_train_owner = evaluate_predictions([predict_baseline(r) for r in train_owner], [r.cc_acc for r in train_owner])
    baseline_holdout_owner = evaluate_predictions([predict_baseline(r) for r in holdout_owner], [r.cc_acc for r in holdout_owner])
    baseline_train_both = evaluate_predictions([predict_baseline(r) for r in train_recs], [r.cc_acc for r in train_recs])
    baseline_holdout_both = evaluate_predictions([predict_baseline(r) for r in holdout_recs], [r.cc_acc for r in holdout_recs])

    print("=== BASELINE (Current Shah) ===")
    print(format_metrics_line("Baseline Train (owner)", baseline_train_owner))
    print(format_metrics_line("Baseline Holdout (owner)", baseline_holdout_owner))
    print(format_metrics_line("Baseline Train (both)", baseline_train_both))
    print(format_metrics_line("Baseline Holdout (both)", baseline_holdout_both))

    print("\n=== CANDIDATE MODEL SELECTION (5-fold CV strictly on Train) ===")
    candidates_report: list[dict[str, Any]] = []
    for spec in MODEL_SPECS:
        cv = cross_validate_model(spec, train_games, fit_sides=args.fit_sides, folds=5, objective=args.objective)
        params = fit_model(spec, fit_recs, objective=args.objective)
        tr_owner_m = evaluate_predictions([spec.predict_fn(r, params) for r in train_owner], [r.cc_acc for r in train_owner])
        tr_both_m = evaluate_predictions([spec.predict_fn(r, params) for r in train_recs], [r.cc_acc for r in train_recs])
        ho_owner_m = evaluate_predictions([spec.predict_fn(r, params) for r in holdout_owner], [r.cc_acc for r in holdout_owner])
        ho_both_m = evaluate_predictions([spec.predict_fn(r, params) for r in holdout_recs], [r.cc_acc for r in holdout_recs])

        param_map = {k: round(v, 8) for k, v in zip(spec.param_names, params)}
        candidates_report.append(
            {
                "name": spec.name,
                "description": spec.description,
                "params": param_map,
                "cv_5fold": cv,
                "train_owner": tr_owner_m,
                "train_both": tr_both_m,
                "holdout_owner": ho_owner_m,
                "holdout_both": ho_both_m,
            }
        )
        print(format_metrics_line(f"{spec.name} [CV-owner]", cv["owner"]))
        print(format_metrics_line(f"{spec.name} [CV-both]", cv["both"]))
        print(f"    params={param_map}")

    # Select winner strictly by 5-fold Train CV owner MAE (never looking at holdout!)
    winner = min(candidates_report, key=lambda c: (c["cv_5fold"]["owner"]["mae"], len(c["params"])))
    print(f"\n=== SELECTED WINNER (by 5-fold Train CV Owner MAE): {winner['name']} ===")
    print(f"Description: {winner['description']}")
    print(f"Params: {winner['params']}")
    print(format_metrics_line("Winner Train (owner)", winner["train_owner"]))
    print(format_metrics_line("Winner Holdout (owner)", winner["holdout_owner"]))
    print(format_metrics_line("Winner Train (both)", winner["train_both"]))
    print(format_metrics_line("Winner Holdout (both)", winner["holdout_both"]))

    # Also verify exact shipped constants
    def eval_shipped(recs: list[SideRecord]) -> dict[str, float]:
        preds = [shipped_game_accuracy([shipped_move_accuracy(l) for l in r.losses]) or 0.0 for r in recs]
        return evaluate_predictions(preds, [r.cc_acc for r in recs])

    shipped_eval = {
        "train_owner": eval_shipped(train_owner),
        "holdout_owner": eval_shipped(holdout_owner),
        "train_both": eval_shipped(train_recs),
        "holdout_both": eval_shipped(holdout_recs),
    }
    print(f"\n=== SHIPPED KOTLIN CONSTANTS ({SHIPPED_VERSION}: L0={SHIPPED_LOSS_ZERO}, p={SHIPPED_LOSS_EXPONENT}) ===")
    print(format_metrics_line("Shipped Train (owner)", shipped_eval["train_owner"]))
    print(format_metrics_line("Shipped Holdout (owner)", shipped_eval["holdout_owner"]))
    print(format_metrics_line("Shipped Train (both)", shipped_eval["train_both"]))
    print(format_metrics_line("Shipped Holdout (both)", shipped_eval["holdout_both"]))

    print("\n=== ALL MODELS ON UNTOUCHED HOLDOUT (transparency report) ===")
    for c in candidates_report:
        print(format_metrics_line(f"{c['name']} [HO-owner]", c["holdout_owner"]))
        print(format_metrics_line(f"{c['name']} [HO-both]", c["holdout_both"]))

    # Write per-game predictions CSV inside external cache dir (never in repo)
    win_spec = next(s for s in MODEL_SPECS if s.name == winner["name"])
    win_params = tuple(winner["params"][k] for k in win_spec.param_names)
    pred_csv = args.cache_dir / f"predictions_d{args.depth}_{args.fit_sides}_{args.objective}.csv"
    with pred_csv.open("w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["split", "uuid", "side", "is_owner", "moves", "chesscom_acc", "baseline_acc", "winner_acc", "baseline_err", "winner_err"])
        for split_name, recs in (("holdout", holdout_recs), ("train", train_recs)):
            for r in recs:
                b = predict_baseline(r)
                p = win_spec.predict_fn(r, win_params)
                w.writerow([split_name, r.uuid, r.side, r.is_owner, len(r.losses), round(r.cc_acc, 4), round(b, 4), round(p, 4), round(b - r.cc_acc, 4), round(p - r.cc_acc, 4)])

    report = {
        "config": {
            "username": args.username,
            "engine_name": engine_name,
            "engine_path": str(args.engine),
            "depth": args.depth,
            "multipv": args.multipv,
            "train_games": len(train_games),
            "holdout_games": len(holdout_games),
            "fit_sides": args.fit_sides,
            "objective": args.objective,
        },
        "baseline": {
            "train_owner": baseline_train_owner,
            "holdout_owner": baseline_holdout_owner,
            "train_both": baseline_train_both,
            "holdout_both": baseline_holdout_both,
        },
        "winner_by_train_cv": winner,
        "shipped": {
            "version": SHIPPED_VERSION,
            "loss_zero": SHIPPED_LOSS_ZERO,
            "loss_exponent": SHIPPED_LOSS_EXPONENT,
            **shipped_eval,
        },
        "candidates": candidates_report,
    }
    report_path = args.cache_dir / f"report_d{args.depth}_{args.fit_sides}_{args.objective}.json"
    report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(f"\nWrote report to {report_path} and predictions to {pred_csv}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
