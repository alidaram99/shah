"""Tests for chesskey_export.py on synthetic data only (no personal games).

Run: python -m unittest -v test_chesskey_export   (from tools/chesskey-import)
"""
import gzip
import hashlib
import json
import os
import shutil
import sqlite3
import subprocess
import tempfile
import unittest
from pathlib import Path

import chesskey_export as ce

START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"
UUID = "aaaaaaaa-0000-4000-8000-000000000001"
GID = "g-1"
REV = "rev-1"
EVID = GID + ":" + REV + ":STANDARD:cfg"
JOB = EVID + "/derived/ck-class-7/ck-acc-4/review-7/cie-1.3"
DESKTOP = ("desktop/Stockfish 19/" + "a" * 64 + "/nn-1a298aa575a0.nnue/4/256")
CONFIG = "ck-class-2:" + DESKTOP + ";nodes=1000000;ms=6000;pv=1;quality=STANDARD"

SCHEMA = """
CREATE TABLE source_account(id TEXT, profileId TEXT, platform TEXT, providerId TEXT, username TEXT, status TEXT, role TEXT);
CREATE TABLE source_game(accountId TEXT, providerGameId TEXT, url TEXT, month TEXT, endTime INTEGER, timeControl TEXT,
  timeClass TEXT, rated INTEGER, ownerColor TEXT, gameId TEXT);
CREATE TABLE game(id TEXT, origin TEXT, fingerprint TEXT, rawRecord TEXT, white TEXT, black TEXT, result TEXT,
  timeControl TEXT, startFen TEXT, termination TEXT, whiteElo INTEGER, blackElo INTEGER, plies INTEGER, createdAt INTEGER);
CREATE TABLE game_review(gameId TEXT, revision TEXT, profileId TEXT, pass TEXT, jobKey TEXT, criteriaVersion TEXT,
  engineId TEXT, whiteAccuracy REAL, blackAccuracy REAL, reportJson TEXT, ownerColor TEXT, endTime INTEGER,
  timeClass TEXT, humanEligible INTEGER, createdAt INTEGER);
CREATE TABLE review_run(id TEXT, gameId TEXT, revision TEXT, config TEXT, report TEXT, moves TEXT, createdAt INTEGER, evidenceKey TEXT);
CREATE TABLE analysis_job(key TEXT, configKey TEXT);
CREATE TABLE review_root(runId TEXT, ply INTEGER, linesJson TEXT, roots TEXT, depth INTEGER, nodes INTEGER,
  elapsedMs INTEGER, termination TEXT, side TEXT, coversAlternatives INTEGER);
CREATE TABLE position_eval(jobKey TEXT, ply INTEGER, fen TEXT, linesJson TEXT, nodes INTEGER, depth INTEGER, status TEXT);
CREATE TABLE review_decision(gameId TEXT, revision TEXT, ply INTEGER, opening TEXT, spentMs INTEGER, remainingMs INTEGER, clockReliable INTEGER);
CREATE TABLE move_review(gameId TEXT, revision TEXT, ply INTEGER, side TEXT, ownerMove INTEGER, uci TEXT, san TEXT,
  classification TEXT, state TEXT, pass TEXT, winBefore REAL, winAfter REAL, loss REAL, accuracy REAL, bestUci TEXT,
  themes TEXT, phase TEXT, previousClassification TEXT, criteriaVersion TEXT);
CREATE TABLE personal_exercise(id TEXT, gameId TEXT, revision TEXT, ply INTEGER, fen TEXT, solutions TEXT, line TEXT,
  secondSolutions TEXT, theme TEXT, classification TEXT, playedUci TEXT, state TEXT);
CREATE TABLE player_metric(jobKey TEXT, version TEXT, side TEXT, kind TEXT, label TEXT, decisions INTEGER, examplePly INTEGER);
"""


def line(rank, kind, s, pv, depth=20):
    return {"r": rank, "d": depth, "k": kind, "s": s, "b": "EXACT", "pv": pv, "wdl": {"win": 50, "draw": 900, "loss": 50}}


def make_room(path):
    con = sqlite3.connect(path)
    con.executescript(SCHEMA)
    con.execute("PRAGMA user_version=15")
    con.execute("INSERT INTO source_account VALUES('acc','p','CHESSCOM','x','fixtureowner','ACTIVE','OWNER')")
    con.execute("INSERT INTO source_game VALUES('acc',?,?,'2026/12',1796000000,'600','rapid',1,'WHITE',?)",
                (UUID, "https://www.chess.com/game/live/123", GID))
    pgn = '[White "fixtureowner"]\n[Black "Rival"]\n[Result "1-0"]\n\n1. e4 e5 1-0\n'
    con.execute("INSERT INTO game VALUES(?, 'CHESSCOM', ?, ?, 'fixtureowner', 'Rival', '1-0', '600', ?, NULL, 1500, 1490, 2, 1)",
                (GID, REV, pgn, START))
    con.execute("INSERT INTO game VALUES('seed', 'AUTHORED', 'r', 'x', 'a', 'b', '*', NULL, ?, NULL, NULL, NULL, 1, 0)", (START,))
    report = {"accuracy": {"WHITE": 90.0, "BLACK": 80.0}, "winGraph": [50, 51, 49], "critical": [2], "missed": [],
              "turning": [], "strong": [1], "defence": [], "conversions": []}
    con.execute("INSERT INTO game_review VALUES(?,?,'p','STANDARD',?, 'ck-class-7', ?, 90.0, 80.0, ?, 'WHITE', 1796000000000, 'rapid', 0, 1796000001000)",
                (GID, REV, JOB, DESKTOP, json.dumps(report)))
    con.execute("INSERT INTO review_run VALUES(?,?,?,?,'{}','[]',0,?)", (JOB, GID, REV, CONFIG, EVID))
    con.execute("INSERT INTO analysis_job VALUES(?,?)", (EVID, CONFIG))
    # ply 1 has both an original and a deeper adaptive root: the adaptive one must win.
    con.execute("INSERT INTO review_root VALUES(?,1,?,'',13,1,1,'RESTRICTED_MATCHED','WHITE',1)",
                (EVID, json.dumps([line(1, "CP", 7, ["e2e4", "e7e5"], 13), line(2, "CP", -5, ["d2d4"], 13)])))
    con.execute("INSERT INTO review_root VALUES(?,1,?,'',20,1,1,'ADAPTIVE_MATCHED','WHITE',1)",
                (EVID + "/desktop-adaptive-1", json.dumps([line(1, "CP", 30, ["e2e4", "e7e5"]), line(2, "CP", 20, ["d2d4"])])))
    # ply 2 (Black to move): played move is rank 2, White-POV mate score for the best line.
    con.execute("INSERT INTO review_root VALUES(?,2,?,'',18,1,1,'DISCOVERY_MATCHED','BLACK',1)",
                (EVID, json.dumps([line(1, "MATE", -3, ["d8h4"], 18), line(2, "CP", 40, ["e7e5", "g1f3"], 18)])))
    con.execute("INSERT INTO position_eval VALUES(?,0,?,?,1,15,'OK')", (EVID, START, json.dumps([line(1, "CP", 25, ["e2e4"])])))
    con.execute("INSERT INTO position_eval VALUES(?,1,?,?,1,15,'OK')", (EVID, AFTER_E4, json.dumps([line(1, "CP", 31, ["e7e5"])])))
    con.execute("INSERT INTO review_decision VALUES(?,?,1,'King''s Pawn Game',1200,598000,1)", (GID, REV))
    con.execute("INSERT INTO review_decision VALUES(?,?,2,'King''s Pawn Game',NULL,NULL,0)", (GID, REV))
    con.execute("INSERT INTO move_review VALUES(?,?,1,'WHITE',1,'e2e4','e4','BOOK','VERIFIED','STANDARD',50,52,0,99,'e2e4','KEPT_ADVANTAGE','OPENING',NULL,'ck-class-7')", (GID, REV))
    con.execute("INSERT INTO move_review VALUES(?,?,2,'BLACK',0,'e7e5','e5','BLUNDER','VERIFIED','STANDARD',48,10,38,20,'d8h4','','OPENING',NULL,'ck-class-7')", (GID, REV))
    con.execute("INSERT INTO personal_exercise VALUES('x',?,?,2,?,'d8h4,d8g5','d8h4 g2g3','', 'MISSED_MATE','BLUNDER','e7e5','ACTIVE')",
                (GID, REV, AFTER_E4))
    con.execute("INSERT INTO player_metric VALUES(?,'review-7/cie-1.3','WHITE','finding','fork',2,1)", (JOB,))
    con.execute("INSERT INTO player_metric VALUES(?,'review-6/cie-1.2','WHITE','finding','pin',5,1)", (JOB,))
    con.execute("INSERT INTO player_metric VALUES(?,'review-7/cie-1.3','BLACK','finding','pin',9,2)", (JOB,))
    con.commit()
    con.close()


def make_audit(path, classification_ply1="BOOK"):
    games = [
        {"game": GID, "sourceId": UUID, "platform": "CHESSCOM", "revision": REV, "side": "WHITE", "rated": True,
         "endTimeMs": 1796000000000, "accuracy": 90.0, "ownerMoves": [[1, "VERIFIED", classification_ply1]],
         "after": {"engine": DESKTOP, "pass": "STANDARD", "classifier": "ck-class-7", "accuracy": "ck-acc-4",
                   "teaching": "review-7/cie-1.3", "published": 1796000001000, "evidence": EVID, "complete": True,
                   "jobs": [{"key": EVID, "configuration": CONFIG, "saved": 3, "nodes": 3000000, "cpuMs": 10, "updated": 1}]}},
        {"game": "g-2", "sourceId": "bbbbbbbb-0000-4000-8000-000000000002", "platform": "CHESSCOM", "revision": "r2",
         "side": "BLACK", "rated": True, "endTimeMs": 1690000000000, "accuracy": 70.5,
         "ownerMoves": [[2, "VERIFIED", "BEST"], [4, "FORCED", "BEST"], [6, "VERIFIED", "BLUNDER"]],
         "after": {"engine": "stockfish-sf_15.1-758f9c93-nnue-ad9b42354671", "pass": "DEEP", "classifier": "ck-class-7",
                   "accuracy": "ck-acc-4", "teaching": "review-7/cie-1.3", "published": 1, "evidence": "e2", "complete": True,
                   "jobs": [{"key": "e2", "configuration": "ck-class-2:stockfish-sf_15.1-758f9c93-nnue-ad9b42354671;T1;H32;MPV3;nodes=1000000;ms=30000"}]}},
    ]
    stats = {"asOfMs": 1796000002000, "windows": {"lifetime": {"games": 2, "classes": {"BEST": 2}}}}
    Path(path).write_text(json.dumps({"build": 40, "schema": 1, "started": 1, "finished": 2, "snapshotAt": 1,
                                      "synced": 2, "replayable": 2, "games": games, "statistics": stats}), encoding="utf-8")


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


class ExportTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp(prefix="ck-test-"))
        self.room = self.dir / "chesskey.db"
        self.audit = self.dir / "chesskey-archive-audit-40.json"
        make_room(self.room)
        make_audit(self.audit)

    def tearDown(self):
        shutil.rmtree(self.dir, ignore_errors=True)

    def run_export(self, *extra):
        out = self.dir / "out"
        ce.main(["--no-discover", "--out", str(out), "--name", "b.json.gz", "--allow-tracked", "--quiet", *extra])
        with gzip.open(out / "b.json.gz", "rt", encoding="utf-8") as f:
            return json.load(f)

    def test_room_full_analysis(self):
        b = self.run_export("--room", str(self.room))
        self.assertEqual((b["format"], b["formatVersion"]), ("shah.chesskey-import", 1))
        self.assertEqual(len(b["games"]), 1, "AUTHORED seed content must be excluded")
        g = b["games"][0]
        self.assertEqual(g["key"], "chesscom:" + UUID)
        self.assertEqual(g["chesscom"]["numericId"], "123")
        self.assertEqual(g["ownerColor"], "white")
        self.assertIn("1. e4 e5", g["pgn"])
        self.assertEqual(b["owner"], {"platform": "chess.com", "username": "fixtureowner"})
        a = g["analysis"]
        self.assertEqual(a["level"], "full")
        m1, m2 = a["moves"]
        # Adaptive root wins over the shallower original root.
        self.assertEqual((m1["evalBefore"], m1["evalAfter"], m1["depth"], m1["playedRank"]), ({"cp": 30}, {"cp": 30}, 20, 1))
        self.assertEqual(m1["fenBefore"], START)
        self.assertEqual(m1["clockMsAfter"], 598000)
        self.assertEqual(m1["themes"], ["KEPT_ADVANTAGE"])
        # Black move: scores stay White-POV, mate preserved, played line found at rank 2.
        self.assertEqual((m2["evalBefore"], m2["evalAfter"], m2["playedRank"]), ({"mate": -3}, {"cp": 40}, 2))
        self.assertIsNone(m2["clockMsAfter"], "unreliable clocks are dropped")
        kinds = sorted((m["ply"], m["kind"]) for m in a["moments"])
        self.assertEqual(kinds, [(1, "strong"), (2, "critical"), (2, "exercise")])
        ex = [m for m in a["moments"] if m["kind"] == "exercise"][0]
        self.assertEqual((ex["theme"], ex["solutions"], ex["line"]), ("MISSED_MATE", ["d8h4", "d8g5"], ["d8h4", "g2g3"]))
        self.assertEqual(a["ownerFindings"], {"fork": 2}, "latest version, owner side only")
        eng = b["engines"][a["engineRef"]]
        self.assertEqual((eng["version"], eng["device"], eng["nodesPerPosition"], eng["quality"]), ("19", "desktop", 1000000, "STANDARD"))
        self.assertEqual(b["stats"]["movesWithEval"], 2)

    def test_audit_merge_and_crosscheck(self):
        make_audit(self.audit, classification_ply1="BEST")  # disagrees with the Room DB on ply 1
        b = self.run_export("--room", str(self.room), "--audit", str(self.audit))
        self.assertEqual(len(b["games"]), 2)
        self.assertEqual(b["stats"]["crossCheck"], {"bothSources": 1, "ownerClassMismatches": 1, "auditOnly": 1})
        old = b["games"][0]  # sorted by end time
        self.assertEqual(old["analysis"]["level"], "classifications")
        self.assertEqual([m["side"] for m in old["analysis"]["moves"]], ["black"] * 3)
        self.assertEqual(old["analysis"]["accuracy"]["black"], 70.5)
        self.assertEqual(b["engines"][old["analysis"]["engineRef"]]["device"], "phone")
        self.assertEqual(sorted(b["games"][1]["sourceIds"]), ["S1", "S2"])
        p = b["profile"]
        self.assertEqual(p["computed"]["classes"]["BEST"], 2)
        self.assertEqual(p["computed"]["states"], {"FORCED": 1, "VERIFIED": 3})
        self.assertEqual(p["chesskeyStatistics"]["windows"]["lifetime"]["games"], 2)

    def test_pgn_attach_from_monthly_archive(self):
        archive = self.dir / "monthly"
        archive.mkdir()
        (archive / "2023-07.json").write_text(json.dumps({"games": [{
            "uuid": "bbbbbbbb-0000-4000-8000-000000000002", "url": "https://www.chess.com/game/live/77",
            "pgn": '[Result "0-1"]\n\n1. e4 e5 0-1', "end_time": 1690000000, "time_class": "blitz",
            "time_control": "180", "white": {"username": "A", "rating": 1}, "black": {"username": "B", "rating": 2}}]}),
            encoding="utf-8")
        b = self.run_export("--audit", str(self.audit), "--games", str(archive))
        g = [g for g in b["games"] if g["chesscom"]["uuid"].startswith("bbbb")][0]
        self.assertEqual((g["result"], g["timeClass"], g["chesscom"]["numericId"]), ("0-1", "blitz", "77"))
        self.assertEqual(b["stats"]["gamesWithPgn"], 1)

    def test_inputs_are_untouched(self):
        before = (digest(self.room), os.path.getmtime(self.room), digest(self.audit))
        self.run_export("--room", str(self.room), "--audit", str(self.audit))
        self.assertEqual(before, (digest(self.room), os.path.getmtime(self.room), digest(self.audit)))
        self.assertEqual(sorted(p.name for p in self.dir.iterdir()), ["chesskey-archive-audit-40.json", "chesskey.db", "out"])

    @unittest.skipUnless(shutil.which("git"), "git not installed")
    def test_refuses_tracked_output(self):
        repo = self.dir / "repo"
        repo.mkdir()
        subprocess.run(["git", "init", "-q", str(repo)], check=True)
        with self.assertRaises(SystemExit):
            ce.ensure_private(repo / "out", allow_tracked=False)
        (repo / ".gitignore").write_text("private/\n", encoding="utf-8")
        ce.ensure_private(repo / "private" / "import", allow_tracked=False)  # ignored: allowed


if __name__ == "__main__":
    unittest.main()
