#!/usr/bin/env python3
"""Export chesskey game analyses into a Shah import bundle (format: docs/import/FORMAT.md).

Python 3.9+, standard library only. Every input is opened read-only: SQLite files (with their
-wal/-shm companions) are first copied into a private temporary directory and only the copy is
opened; JSON files are only read. Nothing is ever written next to an input.

Inputs (all optional; at least one of --room / --audit must yield games):
  --room PATH        chesskey Room database (chesskey.db, schema 9-15) copied from the phone.
                     Full per-move data: evals, best lines, classifications, themes, moments.
  --audit PATH       chesskey-archive-audit-<build>.json saved from the phone
                     (Archive > Check and restore > Save audit report). Per-game ids, owner-move
                     classifications, accuracy, engine identity and the app's own statistics.
  --games PATH       Chess.com raw game records to attach PGNs by game uuid: either a chesskey
                     sources/chesscom.py SQLite (table `revisions`) or a directory / file of
                     Chess.com monthly-archive JSON ({"games": [...]}).
  --worker-dir PATH  chesskey Windows Worker directory (results.db / archive.db). Recorded as
                     provenance with counts only: its rows carry no game or position identity.

Usage:
  python chesskey_export.py                       # auto-discover inputs, write the default bundle
  python chesskey_export.py --room phone\\chesskey.db --out C:\\projects\\shah\\private\\import
"""
from __future__ import annotations

import argparse
import contextlib
import datetime as dt
import glob
import gzip
import hashlib
import json
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import tempfile
from collections import Counter, OrderedDict
from pathlib import Path

GENERATOR = {"name": "shah/tools/chesskey-import", "version": "1.0.0"}
FORMAT = "shah.chesskey-import"
FORMAT_VERSION = 1

CLASSES = ["BRILLIANT", "GREAT", "BEST", "EXCELLENT", "GOOD", "BOOK",
           "INACCURACY", "MISTAKE", "MISSED_OPPORTUNITY", "BLUNDER"]
# Personal-game origins. AUTHORED and STUDY rows are chesskey's bundled teaching content.
PERSONAL_ORIGINS = {"CHESSCOM", "LICHESS", "IMPORT"}
MOMENT_KEYS = OrderedDict([("critical", "critical"), ("turning", "turning"), ("turningPoints", "turning"),
                           ("missed", "missed"), ("strong", "strong"), ("defence", "defence"),
                           ("conversions", "conversion")])

LOCAL = Path(os.environ.get("LOCALAPPDATA", str(Path.home() / "AppData" / "Local")))
DEFAULT_OUT = Path(r"C:\projects\shah\private\import")
DEFAULT_WORKER = LOCAL / "Chesskey" / "Worker"
AUDIT_GLOBS = [str(Path.home() / "Downloads" / "Mobile Devices" / "chesskey-archive-audit-*.json"),
               str(Path.home() / "Downloads" / "chesskey-archive-audit-*.json"),
               str(DEFAULT_OUT / "phone" / "chesskey-archive-audit-*.json")]
ROOM_CANDIDATES = [DEFAULT_OUT / "phone" / "chesskey.db"]


# ----------------------------------------------------------------------------- helpers

def iso(ms):
    if ms is None:
        return None
    return dt.datetime.fromtimestamp(ms / 1000, dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def lower(v):
    return v.lower() if isinstance(v, str) else None


def jloads(text, default=None):
    if text is None or text == "":
        return default
    try:
        return json.loads(text)
    except (TypeError, ValueError):
        return default


def score(kind, value):
    """chesskey stores scores from White's point of view as kind CP/MATE plus an integer."""
    if value is None:
        return None
    if kind == "CP":
        return {"cp": int(value)}
    if kind == "MATE":
        return {"mate": int(value)}
    return None


def chesscom_numeric_id(url):
    m = re.search(r"chess\.com/game/(live|daily)/(\d+)", url or "")
    return (m.group(1), m.group(2)) if m else (None, None)


@contextlib.contextmanager
def readonly_copy(path, tmp):
    """Copy a SQLite file and its -wal/-shm companions into tmp and open only the copy."""
    src = Path(path)
    dst_dir = Path(tempfile.mkdtemp(prefix="ck-", dir=tmp))
    dst = dst_dir / src.name
    shutil.copy2(src, dst)
    for suffix in ("-wal", "-shm"):
        side = Path(str(src) + suffix)
        if side.exists():
            shutil.copy2(side, Path(str(dst) + suffix))
    con = sqlite3.connect(str(dst))
    con.row_factory = sqlite3.Row
    try:
        yield con
    finally:
        con.close()


def table_columns(con, table):
    return {r[1] for r in con.execute(f'PRAGMA table_info("{table}")')}


def has_table(con, table):
    return con.execute("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (table,)).fetchone() is not None


# ----------------------------------------------------------------------------- engines

class Engines:
    """Registry of distinct engine configurations, referenced from games as E1, E2, ..."""

    def __init__(self):
        self.by_identity = OrderedDict()

    @staticmethod
    def parse(engine_id, config):
        e = {"engineId": engine_id, "name": None, "version": None, "device": None, "binarySha256": None,
             "nnue": None, "threads": None, "hashMb": None, "multipv": None,
             "nodesPerPosition": None, "msPerPosition": None, "quality": None}
        cfg = config or ""
        body = cfg.split(":", 1)[1] if re.match(r"^ck-class-\d+:", cfg) else cfg
        parts = body.split(";") if body else []
        head = parts[0] if parts else (engine_id or "")
        for eid in (engine_id or "", head):
            m = re.match(r"^desktop/(Stockfish) ([^/]+)/([0-9a-f]{64})/([^/]+\.nnue)/(\d+)/(\d+)$", eid)
            if m:
                e.update(name=m.group(1), version=m.group(2), device="desktop", binarySha256=m.group(3),
                         nnue=m.group(4), threads=int(m.group(5)), hashMb=int(m.group(6)))
                break
            m = re.match(r"^stockfish-sf_([0-9.]+)-([0-9a-f]+)-nnue-([0-9a-f]+)$", eid)
            if m:
                e.update(name="Stockfish", version=m.group(1), device="phone", nnue="nn-" + m.group(3) + ".nnue")
                break
        for p in parts[1:]:
            if re.fullmatch(r"T\d+", p):
                e["threads"] = int(p[1:])
            elif re.fullmatch(r"H\d+", p):
                e["hashMb"] = int(p[1:])
            elif re.fullmatch(r"MPV\d+", p):
                e["multipv"] = int(p[3:])
            elif p.startswith("nodes="):
                e["nodesPerPosition"] = int(p[6:]) if p[6:].isdigit() else None
            elif p.startswith("ms="):
                e["msPerPosition"] = int(p[3:]) if p[3:].isdigit() else None
            elif p.startswith("quality="):
                e["quality"] = p[8:]
            elif p.startswith("pv="):
                e["multipv"] = int(p[3:]) if p[3:].isdigit() else e["multipv"]
        return e

    def ref(self, engine_id, config):
        if not engine_id and not config:
            return None
        e = self.parse(engine_id, config)
        identity = json.dumps(e, sort_keys=True)
        if identity not in self.by_identity:
            e["ref"] = "E%d" % (len(self.by_identity) + 1)
            e["configSamples"] = []
            self.by_identity[identity] = e
        entry = self.by_identity[identity]
        if config and config not in entry["configSamples"] and len(entry["configSamples"]) < 3:
            entry["configSamples"].append(config)
        return entry["ref"]

    def export(self):
        return {e["ref"]: {k: v for k, v in e.items() if k != "ref"} for e in self.by_identity.values()}


# ----------------------------------------------------------------------------- Room adapter

def lines_out(raw):
    out = []
    for x in raw or []:
        out.append({"rank": x.get("r"), "depth": x.get("d"), "score": score(x.get("k"), x.get("s")),
                    "bound": x.get("b"), "pv": x.get("pv") or [], "wdl": x.get("wdl")})
    out.sort(key=lambda l: (l["rank"] is None, l["rank"]))
    return out


def best_score(lines):
    return lines[0]["score"] if lines else None


def read_room(path, tmp, engines, source_id):
    games, accounts, meta = [], [], {}
    with readonly_copy(path, tmp) as con:
        meta["roomSchema"] = con.execute("PRAGMA user_version").fetchone()[0]
        ok = con.execute("PRAGMA quick_check").fetchone()[0]
        meta["integrity"] = ok
        if has_table(con, "source_account"):
            cols = table_columns(con, "source_account")
            for r in con.execute("SELECT * FROM source_account"):
                accounts.append({"id": r["id"], "platform": r["platform"], "username": r["username"],
                                  "role": r["role"] if "role" in cols else "OWNER", "status": r["status"]})
        owner_accounts = {a["id"] for a in accounts if a["role"] == "OWNER"}
        src = {}
        if has_table(con, "source_game"):
            for r in con.execute("SELECT * FROM source_game WHERE gameId IS NOT NULL"):
                if owner_accounts and r["accountId"] not in owner_accounts:
                    continue
                src[r["gameId"]] = r
        run_evidence = {}
        if has_table(con, "review_run") and "evidenceKey" in table_columns(con, "review_run"):
            for r in con.execute("SELECT id, evidenceKey, config FROM review_run"):
                run_evidence[r["id"]] = (r["evidenceKey"], r["config"])
        job_config = {r["key"]: r["configKey"] for r in con.execute("SELECT key, configKey FROM analysis_job")}
        ex_cols = table_columns(con, "personal_exercise")

        for g in con.execute("SELECT * FROM game ORDER BY createdAt"):
            if g["origin"] not in PERSONAL_ORIGINS:
                continue
            s = src.get(g["id"])
            uuid = s["providerGameId"] if s is not None and g["origin"] == "CHESSCOM" else None
            url = s["url"] if s is not None else None
            kind, num = chesscom_numeric_id(url)
            owner_color = lower(s["ownerColor"]) if s is not None else None
            end_ms = s["endTime"] * 1000 if s is not None and s["endTime"] else None
            game = OrderedDict()
            game["key"] = ("chesscom:" + uuid) if uuid else ("chesskey:" + g["id"])
            game["chesscom"] = ({"uuid": uuid, "url": url, "kind": kind, "numericId": num} if uuid else None)
            game["chesskey"] = {"gameId": g["id"], "revision": g["fingerprint"], "origin": g["origin"]}
            game["sourceIds"] = [source_id]
            game["ownerColor"] = owner_color
            game["endTime"] = iso(end_ms)
            game["endTimeMs"] = end_ms
            game["rated"] = bool(s["rated"]) if s is not None else None
            game["timeClass"] = s["timeClass"] if s is not None else None
            game["timeControl"] = (s["timeControl"] if s is not None else None) or g["timeControl"]
            game["white"] = {"name": g["white"], "rating": g["whiteElo"]}
            game["black"] = {"name": g["black"], "rating": g["blackElo"]}
            game["result"] = g["result"]
            game["termination"] = g["termination"]
            game["startFen"] = g["startFen"]
            game["plies"] = g["plies"]
            game["pgn"] = g["rawRecord"] or None
            game["analysis"] = read_room_analysis(con, g, owner_color, run_evidence, job_config,
                                                  engines, ex_cols)
            if game["analysis"] and not game["endTimeMs"] and game["analysis"].get("_endTimeMs"):
                game["endTimeMs"] = game["analysis"]["_endTimeMs"]
                game["endTime"] = iso(game["endTimeMs"])
            if game["analysis"]:
                game["analysis"].pop("_endTimeMs", None)
                if not game["ownerColor"]:
                    game["ownerColor"] = game["analysis"].pop("_ownerColor", None)
                game["analysis"].pop("_ownerColor", None)
            games.append(game)
    return games, accounts, meta


def read_room_analysis(con, g, owner_color, run_evidence, job_config, engines, ex_cols):
    rv = con.execute("SELECT * FROM game_review WHERE gameId=? AND revision=?", (g["id"], g["fingerprint"])).fetchone()
    if rv is None:
        return None
    job_key = rv["jobKey"]
    evidence, run_config = run_evidence.get(job_key, (None, None))
    evidence = evidence or job_key.split("/derived/")[0]
    config = job_config.get(evidence) or run_config
    report = jloads(rv["reportJson"], {}) or {}
    oc = owner_color or lower(rv["ownerColor"])

    roots = {}
    # The deeper desktop verification roots (ADAPTIVE_MATCHED) take precedence per ply, as in chesskey's
    # published review pages; then the original matched roots; then the derived run id.
    for run_id in (evidence + "/desktop-adaptive-1", evidence, job_key):
        for r in con.execute("SELECT * FROM review_root WHERE runId=?", (run_id,)):
            if r["ply"] not in roots:
                roots[r["ply"]] = (run_id, r)
    positions = {r["ply"]: r for r in con.execute("SELECT * FROM position_eval WHERE jobKey=?", (evidence,))}
    decisions = {r["ply"]: r for r in con.execute(
        "SELECT * FROM review_decision WHERE gameId=? AND revision=?", (g["id"], g["fingerprint"]))}

    moves = []
    for m in con.execute("SELECT * FROM move_review WHERE gameId=? AND revision=? ORDER BY ply",
                         (g["id"], g["fingerprint"])):
        p = m["ply"]
        before_pos, after_pos = positions.get(p - 1), positions.get(p)
        root = roots.get(p)
        lines, eval_source, played_rank, eval_after, depth, nodes = [], None, None, None, None, None
        if root is not None:
            lines = lines_out(jloads(root[1]["linesJson"], []))
            eval_source, depth, nodes = "root", root[1]["depth"], root[1]["nodes"]
            for l in lines:
                if l["pv"] and l["pv"][0] == m["uci"]:
                    played_rank, eval_after = l["rank"], l["score"]
                    break
        elif before_pos is not None:
            lines = lines_out(jloads(before_pos["linesJson"], []))
            eval_source, depth, nodes = "position", before_pos["depth"], before_pos["nodes"]
            for l in lines:
                if l["pv"] and l["pv"][0] == m["uci"]:
                    played_rank = l["rank"]
                    break
        if eval_after is None and after_pos is not None:
            eval_after = best_score(lines_out(jloads(after_pos["linesJson"], [])))
        d = decisions.get(p)
        mv = OrderedDict()
        mv["ply"] = p
        mv["side"] = lower(m["side"])
        mv["owner"] = bool(m["ownerMove"])
        mv["uci"] = m["uci"]
        mv["san"] = m["san"]
        mv["fenBefore"] = before_pos["fen"] if before_pos is not None else None
        mv["classification"] = m["classification"]
        mv["state"] = m["state"]
        mv["previousClassification"] = m["previousClassification"]
        mv["winBefore"] = m["winBefore"]
        mv["winAfter"] = m["winAfter"]
        mv["loss"] = m["loss"]
        mv["accuracy"] = m["accuracy"]
        mv["bestUci"] = m["bestUci"]
        mv["evalBefore"] = best_score(lines)
        mv["evalAfter"] = eval_after
        mv["playedRank"] = played_rank
        mv["evalSource"] = eval_source
        mv["depth"] = depth
        mv["nodes"] = nodes
        mv["lines"] = lines
        mv["themes"] = [t for t in (m["themes"] or "").split(",") if t]
        mv["phase"] = lower(m["phase"])
        mv["opening"] = d["opening"] if d is not None else None
        mv["clockMsAfter"] = (d["remainingMs"] if d is not None and d["clockReliable"] else None)
        mv["spentMs"] = (d["spentMs"] if d is not None and d["clockReliable"] else None)
        moves.append(mv)

    moments = []
    for key, kind in MOMENT_KEYS.items():
        for item in report.get(key) or []:
            ply = item if isinstance(item, int) else (item.get("ply") if isinstance(item, dict) else None)
            if isinstance(ply, int):
                moments.append({"ply": ply, "kind": kind, "source": "review"})
    for e in con.execute("SELECT * FROM personal_exercise WHERE gameId=? AND revision=? ORDER BY ply",
                         (g["id"], g["fingerprint"])):
        moments.append({"ply": e["ply"], "kind": "exercise", "source": "exercise", "theme": e["theme"],
                        "classification": e["classification"], "fen": e["fen"], "playedUci": e["playedUci"],
                        "solutions": [x for x in (e["solutions"] or "").split(",") if x],
                        "secondSolutions": [x for x in (e["secondSolutions"] or "").split(",") if x],
                        "line": (e["line"] or "").split(), "state": e["state"]})
    moments.sort(key=lambda x: (x["ply"], x["kind"]))

    findings = Counter()
    versions = [r[0] for r in con.execute("SELECT DISTINCT version FROM player_metric WHERE jobKey IN (?,?)",
                                          (job_key, evidence))]
    if versions and oc:
        def vkey(v):
            n = re.match(r"review-(\d+)", v or "")
            return (int(n.group(1)) if n else -1, v)
        latest = max(versions, key=vkey)
        for r in con.execute("SELECT label, decisions FROM player_metric WHERE jobKey IN (?,?) AND version=? "
                             "AND side=? AND kind='finding'", (job_key, evidence, latest, oc.upper())):
            findings[r["label"]] += r["decisions"]

    acc = report.get("accuracy") or {}
    a = OrderedDict()
    a["level"] = "full"
    a["engineRef"] = engines.ref(rv["engineId"], config)
    a["pass"] = rv["pass"]
    a["classifier"] = rv["criteriaVersion"]
    a["accuracyVersion"] = (re.search(r"ck-acc-\d+", job_key) or re.search(r"ck-acc-\d+", config or "") or [None])[0]
    a["knowledgeVersion"] = (re.search(r"/(review-\d+/[^/]+)$", job_key) or [None, None])[1]
    a["evidenceKey"] = evidence
    a["publishedAt"] = iso(rv["createdAt"])
    a["accuracy"] = {"white": rv["whiteAccuracy"], "black": rv["blackAccuracy"],
                     "owner": rv["whiteAccuracy"] if oc == "white" else rv["blackAccuracy"] if oc == "black" else None}
    a["phaseAccuracy"] = report.get("phaseAccuracy")
    a["winGraph"] = report.get("winGraph")
    a["humanEligible"] = bool(rv["humanEligible"])
    a["moves"] = moves
    a["moments"] = moments
    a["ownerFindings"] = dict(sorted(findings.items()))
    a["_endTimeMs"] = rv["endTime"]
    a["_ownerColor"] = oc
    return a


# ----------------------------------------------------------------------------- audit adapter

def read_audit(path, engines, source_id):
    with open(path, encoding="utf-8") as f:
        d = json.load(f)
    if d.get("schema") != 1 or not isinstance(d.get("games"), list):
        raise SystemExit(f"{path}: not a chesskey archive audit (schema 1)")
    games = []
    for g in d["games"]:
        after = g.get("after") or g.get("before") or {}
        evidence = after.get("evidence")
        job = next((j for j in after.get("jobs") or [] if j.get("key") == evidence), None)
        oc = lower(g.get("side"))
        uuid = g.get("sourceId") if g.get("platform") == "CHESSCOM" else None
        moves = []
        for item in g.get("ownerMoves") or []:
            ply, state, cls = (list(item) + [None, None, None])[:3]
            moves.append(OrderedDict([("ply", ply), ("side", "white" if ply % 2 == 1 else "black"),
                                      ("owner", True), ("classification", cls), ("state", state)]))
        game = OrderedDict()
        game["key"] = ("chesscom:" + uuid) if uuid else ("chesskey:" + g["game"])
        game["chesscom"] = {"uuid": uuid, "url": None, "kind": None, "numericId": None} if uuid else None
        game["chesskey"] = {"gameId": g.get("game"), "revision": g.get("revision"), "origin": g.get("platform")}
        game["sourceIds"] = [source_id]
        game["ownerColor"] = oc
        game["endTimeMs"] = g.get("endTimeMs")
        game["endTime"] = iso(g.get("endTimeMs"))
        game["rated"] = g.get("rated")
        game["timeClass"] = None
        game["timeControl"] = None
        game["white"] = None
        game["black"] = None
        game["result"] = None
        game["termination"] = None
        game["startFen"] = None
        game["plies"] = None
        game["pgn"] = None
        a = OrderedDict()
        a["level"] = "classifications"
        a["engineRef"] = engines.ref(after.get("engine"), job.get("configuration") if job else None)
        a["pass"] = after.get("pass")
        a["classifier"] = after.get("classifier")
        a["accuracyVersion"] = after.get("accuracy")
        a["knowledgeVersion"] = after.get("teaching")
        a["evidenceKey"] = evidence
        a["publishedAt"] = iso(after.get("published"))
        a["accuracy"] = {"white": g.get("accuracy") if oc == "white" else None,
                         "black": g.get("accuracy") if oc == "black" else None, "owner": g.get("accuracy")}
        a["phaseAccuracy"] = None
        a["winGraph"] = None
        a["humanEligible"] = after.get("humanEligible")
        a["searchStats"] = ({"positions": job.get("saved"), "nodes": job.get("nodes"), "cpuMs": job.get("cpuMs"),
                             "completedAt": iso(job.get("updated"))} if job else None)
        a["moves"] = moves
        a["moments"] = []
        a["ownerFindings"] = {}
        game["analysis"] = a if (after.get("complete") or moves) else None
        games.append(game)
    meta = {"appBuild": d.get("build"), "capturedAt": iso(d.get("finished") or d.get("started")),
            "snapshotAt": iso(d.get("snapshotAt")), "synced": d.get("synced"), "eligible": d.get("replayable"),
            "targetClassifier": d.get("targetClassifier"), "targetKnowledge": d.get("targetKnowledge")}
    return games, d.get("statistics"), meta


def discover_audit():
    found = []
    for pattern in AUDIT_GLOBS:
        found.extend(glob.glob(pattern))
    best = None
    for p in sorted(set(found)):
        try:
            with open(p, encoding="utf-8") as f:
                d = json.load(f)
        except (OSError, ValueError):
            continue
        rank = (d.get("build") or 0, d.get("finished") or 0)
        if best is None or rank > best[0]:
            best = (rank, p)
    return best[1] if best else None


# ----------------------------------------------------------------------------- PGN attach

def read_raw_games(path, tmp):
    """Yield Chess.com raw game objects from a chesscom.py SQLite or monthly-archive JSON files."""
    p = Path(path)
    files = sorted(p.glob("*.json")) if p.is_dir() else [p]
    for f in files:
        with open(f, "rb") as fh:
            magic = fh.read(16)
        if magic.startswith(b"SQLite format 3"):
            with readonly_copy(f, tmp) as con:
                for (data,) in con.execute("SELECT data FROM revisions"):
                    obj = jloads(data)
                    if isinstance(obj, dict):
                        yield obj
        else:
            obj = jloads(f.read_text(encoding="utf-8"), {})
            for g in (obj.get("games") if isinstance(obj, dict) else obj) or []:
                if isinstance(g, dict):
                    yield g


def attach_pgns(games, path, tmp):
    by_uuid = {}
    for raw in read_raw_games(path, tmp):
        if raw.get("uuid") and raw.get("pgn"):
            cur = by_uuid.get(raw["uuid"])
            if cur is None or (raw.get("end_time") or 0) >= (cur.get("end_time") or 0):
                by_uuid[raw["uuid"]] = raw
    attached = 0
    for g in games:
        uuid = (g.get("chesscom") or {}).get("uuid")
        raw = by_uuid.get(uuid)
        if raw is None:
            continue
        if not g.get("pgn"):
            g["pgn"] = raw["pgn"]
            attached += 1
        kind, num = chesscom_numeric_id(raw.get("url"))
        g["chesscom"].update(url=g["chesscom"].get("url") or raw.get("url"), kind=kind, numericId=num)
        g["timeClass"] = g.get("timeClass") or raw.get("time_class")
        g["timeControl"] = g.get("timeControl") or raw.get("time_control")
        for side in ("white", "black"):
            if not g.get(side) and isinstance(raw.get(side), dict):
                g[side] = {"name": raw[side].get("username"), "rating": raw[side].get("rating")}
        if not g.get("result"):
            m = re.search(r'\[Result "([^"]+)"\]', raw["pgn"])
            g["result"] = m.group(1) if m else None
    return attached, len(by_uuid)


# ----------------------------------------------------------------------------- worker cache

def read_worker(directory, tmp):
    info = {"importable": False,
            "reason": "Worker rows are keyed by SHA-256 of the search request and store no FEN, game or ply."}
    d = Path(directory)
    if (d / "results.db").exists():
        with readonly_copy(d / "results.db", tmp) as con:
            r = con.execute("SELECT COUNT(*), MIN(updated), MAX(updated) FROM answer").fetchone()
            info["results"] = {"answers": r[0]}
            max_depth = 0
            for (j,) in con.execute("SELECT json FROM answer"):
                for line in (jloads(j, {}) or {}).get("info") or []:
                    m = re.search(r"\bdepth (\d+)", line)
                    if m:
                        max_depth = max(max_depth, int(m.group(1)))
            info["results"]["maxDepth"] = max_depth
    if (d / "archive.db").exists():
        with readonly_copy(d / "archive.db", tmp) as con:
            counts = {}
            for t in ("task", "checkpoint", "position_receipt", "delivered"):
                if has_table(con, t):
                    counts[t] = con.execute(f'SELECT COUNT(*) FROM "{t}"').fetchone()[0]
            info["archive"] = counts
    return info


# ----------------------------------------------------------------------------- merge / profile

def merge(room_games, audit_games):
    """Room (full) wins; audit fills games Room lacks and is cross-checked where both exist."""
    out = OrderedDict()
    for g in room_games:
        out[g["key"]] = g
    checks = {"bothSources": 0, "ownerClassMismatches": 0, "auditOnly": 0}
    for a in audit_games:
        cur = out.get(a["key"])
        if cur is None:
            out[a["key"]] = a
            checks["auditOnly"] += 1
            continue
        checks["bothSources"] += 1
        cur["sourceIds"] = sorted(set(cur["sourceIds"]) | set(a["sourceIds"]))
        if cur.get("analysis") and a.get("analysis"):
            mine = {m["ply"]: m["classification"] for m in cur["analysis"]["moves"] if m["owner"]}
            for m in a["analysis"]["moves"]:
                if mine.get(m["ply"]) != m["classification"]:
                    checks["ownerClassMismatches"] += 1
        elif a.get("analysis") and not cur.get("analysis"):
            cur["analysis"] = a["analysis"]
    games = sorted(out.values(), key=lambda g: (g.get("endTimeMs") or 0, g["key"]))
    return games, checks


def profile_totals(games):
    classes, states, themes, findings = Counter(), Counter(), Counter(), Counter()
    accs, analysed, owner_moves = [], 0, 0
    for g in games:
        a = g.get("analysis")
        if not a:
            continue
        analysed += 1
        if a["accuracy"].get("owner") is not None:
            accs.append(a["accuracy"]["owner"])
        findings.update(a.get("ownerFindings") or {})
        for m in a["moves"]:
            if not m["owner"]:
                continue
            owner_moves += 1
            states[m.get("state")] += 1
            if m.get("classification"):
                classes[m["classification"]] += 1
            themes.update(m.get("themes") or [])
    return OrderedDict([
        ("analysedGames", analysed), ("ownerMoves", owner_moves),
        ("classes", OrderedDict((c, classes.get(c, 0)) for c in CLASSES)),
        ("states", dict(sorted(states.items(), key=lambda kv: str(kv[0])))),
        ("themes", dict(themes.most_common())), ("findings", dict(findings.most_common())),
        ("meanOwnerAccuracy", round(sum(accs) / len(accs), 4) if accs else None),
    ])


def stats(games, engines):
    analysed = [g for g in games if g.get("analysis")]
    moves = [m for g in analysed for m in g["analysis"]["moves"]]
    times = [g["endTimeMs"] for g in games if g.get("endTimeMs")]
    depths = sorted(m["depth"] for m in moves if m.get("depth"))
    return OrderedDict([
        ("games", len(games)),
        ("chesscomGames", sum(1 for g in games if g.get("chesscom"))),
        ("gamesWithPgn", sum(1 for g in games if g.get("pgn"))),
        ("analysedGames", len(analysed)),
        ("analysedFull", sum(1 for g in analysed if g["analysis"]["level"] == "full")),
        ("analysedClassificationsOnly", sum(1 for g in analysed if g["analysis"]["level"] == "classifications")),
        ("movesWithClassification", sum(1 for m in moves if m.get("classification"))),
        ("ownerMovesWithClassification", sum(1 for m in moves if m.get("classification") and m.get("owner"))),
        ("movesWithEval", sum(1 for m in moves if m.get("evalBefore") is not None)),
        ("moments", sum(len(g["analysis"]["moments"]) for g in analysed)),
        ("firstGame", iso(min(times)) if times else None),
        ("lastGame", iso(max(times)) if times else None),
        ("passes", dict(Counter(g["analysis"]["pass"] for g in analysed).most_common())),
        ("engineUse", dict(Counter(g["analysis"]["engineRef"] for g in analysed).most_common())),
        ("depth", {"min": depths[0], "median": depths[len(depths) // 2], "max": depths[-1],
                   "mean": round(sum(depths) / len(depths), 2)}
         if depths else None),
    ])


# ----------------------------------------------------------------------------- output safety

def ensure_private(out_dir, allow_tracked):
    """Refuse to write personal data into a git work tree unless the path is ignored."""
    out_dir.mkdir(parents=True, exist_ok=True)
    try:
        top = subprocess.run(["git", "-C", str(out_dir), "rev-parse", "--show-toplevel"],
                             capture_output=True, text=True, timeout=20)
    except (OSError, subprocess.SubprocessError):
        return
    if top.returncode != 0:
        return  # not inside a git work tree
    probe = out_dir / "bundle-probe.json.gz"
    ignored = subprocess.run(["git", "-C", str(out_dir), "check-ignore", "-q", str(probe)],
                             capture_output=True, timeout=20).returncode == 0
    if not ignored and not allow_tracked:
        raise SystemExit(f"Refusing to write personal data to {out_dir}: it is inside a git work tree and "
                         "not ignored. Use a gitignored folder such as C:\\projects\\shah\\private\\import.")


# ----------------------------------------------------------------------------- main

def build(args):
    engines = Engines()
    sources, room_games, audit_games, statistics, owner = [], [], [], None, None
    room = args.room
    if room is None and not args.no_discover:
        room = next((str(p) for p in ROOM_CANDIDATES if p.exists()), None)
    audit = args.audit
    if audit is None and not args.no_discover:
        audit = discover_audit()
    worker = args.worker_dir
    if worker is None and not args.no_discover and DEFAULT_WORKER.exists():
        worker = str(DEFAULT_WORKER)

    with tempfile.TemporaryDirectory(prefix="shah-ck-import-") as tmp:
        if room:
            sid = "S%d" % (len(sources) + 1)
            room_games, accounts, meta = read_room(room, tmp, engines, sid)
            owners = [a for a in accounts if a["role"] == "OWNER" and a["platform"] == "CHESSCOM"]
            if owners:
                owner = {"platform": "chess.com", "username": owners[0]["username"]}
            sources.append(OrderedDict([("id", sid), ("kind", "chesskey-room-db"), ("file", Path(room).name),
                                        ("sha256", sha256_file(room)), ("bytes", os.path.getsize(room)),
                                        ("capturedAt", iso(os.path.getmtime(room) * 1000)),
                                        ("roomSchema", meta["roomSchema"]), ("integrity", meta["integrity"]),
                                        ("games", len(room_games))]))
        if audit:
            sid = "S%d" % (len(sources) + 1)
            audit_games, statistics, meta = read_audit(audit, engines, sid)
            sources.append(OrderedDict([("id", sid), ("kind", "chesskey-archive-audit"), ("file", Path(audit).name),
                                        ("sha256", sha256_file(audit)), ("bytes", os.path.getsize(audit))]
                                       + list(meta.items()) + [("games", len(audit_games))]))
        games, checks = merge(room_games, audit_games)
        if args.games:
            attached, seen = attach_pgns(games, args.games, tmp)
            sources.append(OrderedDict([("id", "S%d" % (len(sources) + 1)), ("kind", "chesscom-raw-games"),
                                        ("file", Path(args.games).name), ("records", seen),
                                        ("pgnsAttached", attached)]))
        if worker:
            sources.append(OrderedDict([("id", "S%d" % (len(sources) + 1)), ("kind", "chesskey-worker-cache"),
                                        ("file", Path(worker).name)] + list(read_worker(worker, tmp).items())))
    if not games:
        raise SystemExit("No games found. Pass --room (phone database) and/or --audit (audit report JSON).")
    if args.owner:
        owner = {"platform": "chess.com", "username": args.owner}

    profile = OrderedDict()
    profile["asOf"] = max((g["endTime"] for g in games if g.get("endTime")), default=None)
    profile["computed"] = profile_totals(games)
    if statistics:
        profile["chesskeyStatistics"] = {"sourceId": next(s["id"] for s in sources
                                                          if s["kind"] == "chesskey-archive-audit"),
                                         "asOf": iso(statistics.get("asOfMs")),
                                         "windows": statistics.get("windows")}
    bundle = OrderedDict()
    bundle["format"] = FORMAT
    bundle["formatVersion"] = FORMAT_VERSION
    bundle["createdAt"] = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    bundle["generator"] = GENERATOR
    bundle["owner"] = owner
    bundle["sources"] = sources
    bundle["engines"] = engines.export()
    bundle["stats"] = stats(games, engines)
    bundle["stats"]["crossCheck"] = checks
    bundle["profile"] = profile
    bundle["games"] = games
    return bundle


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--room", help="chesskey Room database copied from the phone (chesskey.db)")
    ap.add_argument("--audit", help="chesskey-archive-audit-<build>.json (default: newest found in Downloads)")
    ap.add_argument("--games", help="Chess.com raw games: chesscom.py SQLite or monthly-archive JSON file/dir")
    ap.add_argument("--worker-dir", help="chesskey Worker directory (default: %%LOCALAPPDATA%%\\Chesskey\\Worker)")
    ap.add_argument("--owner", help="Chess.com username to record as the owner when no Room DB names it")
    ap.add_argument("--out", default=str(DEFAULT_OUT), help="output directory (must be gitignored)")
    ap.add_argument("--name", help="output file name (default bundle-<UTC date>.json.gz)")
    ap.add_argument("--no-discover", action="store_true", help="use only explicitly given inputs")
    ap.add_argument("--allow-tracked", action="store_true", help="allow writing into a non-ignored git path")
    ap.add_argument("--quiet", action="store_true", help="do not print the summary")
    args = ap.parse_args(argv)

    out_dir = Path(args.out)
    ensure_private(out_dir, args.allow_tracked)
    bundle = build(args)
    name = args.name or "bundle-%s.json.gz" % dt.date.today().isoformat()  # local calendar date
    target = out_dir / name
    data = json.dumps(bundle, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    tmp_target = target.with_name(target.name + ".part")
    with gzip.open(tmp_target, "wb", compresslevel=9) as f:
        f.write(data)
    os.replace(tmp_target, target)
    summary = OrderedDict([("bundle", str(target)), ("bundleSha256", sha256_file(target)),
                           ("bytes", target.stat().st_size), ("uncompressedBytes", len(data)),
                           ("stats", bundle["stats"]), ("engines", bundle["engines"]),
                           ("sources", bundle["sources"])])
    summary_path = target.with_name(target.name.replace(".json.gz", "") + ".summary.json")
    summary_path.write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
    if not args.quiet:
        print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
