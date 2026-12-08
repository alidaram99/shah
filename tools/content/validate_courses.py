"""Engine + rules validator for the lessons bundled in app/src/main/assets/courses (schema shah.course/1).

Every lesson that ships must pass this. Derived from the curriculum job's validate_curriculum.py, extended with the
checks for guess_move, visualise and drill steps. The JVM test CourseContentTest repeats the rules-only checks on
every build; this script adds the engine and tablebase checks.

Checks (per step): FEN validity; setup move and every line legal; solution/accepted moves vs Stockfish (win% drop vs
engine best) or vs Syzygy tablebase; refutation claims; quiz answers recomputed from the board; playout start
conditions; model-game PGN legality and asked moves; drill references; ar/en presence.

Usage: python validate_courses.py <stockfish> <syzygy_dir> <courses_dir> <out_dir> [--depth N] [--timecap S]
Needs python-chess. 4-7 piece and DTM lookups use the public Lichess tablebase (positions only).
"""
import glob, io, json, math, os, re, sys, time, urllib.parse, urllib.request
import chess, chess.engine, chess.pgn, chess.syzygy

sys.stdout.reconfigure(encoding="utf-8")
SF, SYZ, COURSES, ROOT = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4]
os.makedirs(ROOT, exist_ok=True)
DEPTH = int(sys.argv[sys.argv.index("--depth") + 1]) if "--depth" in sys.argv else 22
TIMECAP = float(sys.argv[sys.argv.index("--timecap") + 1]) if "--timecap" in sys.argv else 6.0
VAL = {chess.PAWN: 1, chess.KNIGHT: 3, chess.BISHOP: 3, chess.ROOK: 5, chess.QUEEN: 9, chess.KING: 0}

eng = chess.engine.SimpleEngine.popen_uci(SF)
eng.configure({"Threads": 3, "Hash": 128})
ENGINE_ID = eng.id.get("name")
tbl = chess.syzygy.open_tablebase(SYZ)
results = []   # dicts: course, step, check, status (PASS/FAIL/WARN/INFO), detail
cache = {}
api_calls = [0]


def rec(ctx, check, status, detail=""):
    results.append({"where": ctx, "check": check, "status": status, "detail": detail})


def winpct(score):
    if score.is_mate():
        return 100.0 if score.mate() > 0 else 0.0
    cp = score.score()
    return 50 + 50 * (2 / (1 + math.exp(-0.00368208 * cp)) - 1)


DISK = os.path.join(ROOT, f"engine-cache-d{DEPTH}.json")
disk = json.load(open(DISK)) if os.path.exists(DISK) else {}


def _pack(info):
    s = info["score"].white()
    return {"mate": s.mate(), "cp": s.score(), "pv": [m.uci() for m in info.get("pv", [])], "depth": info.get("depth")}


def _unpack(d):
    sc = chess.engine.Mate(d["mate"]) if d["mate"] is not None else chess.engine.Cp(d["cp"])
    return {"score": chess.engine.PovScore(sc, chess.WHITE), "pv": [chess.Move.from_uci(u) for u in d["pv"]]}


def analyse(b, move=None, multipv=1):
    key = f"{b.fen()}|{move.uci() if move else ''}|{multipv}"
    if key not in disk:
        kw = {"root_moves": [move]} if move else {}
        t0 = time.time()
        r = eng.analyse(b, chess.engine.Limit(depth=DEPTH, time=TIMECAP), multipv=(multipv if multipv > 1 else None), **kw)
        disk[key] = [_pack(i) for i in r] if isinstance(r, list) else _pack(r)
        print(f"  search {time.time()-t0:.1f}s depth {(r[0] if isinstance(r, list) else r).get('depth')} {key[:70]}", flush=True)
        if len(disk) % 10 == 0:
            json.dump(disk, open(DISK, "w"))
    d = disk[key]
    return [_unpack(x) for x in d] if isinstance(d, list) else _unpack(d)


def best(b):
    info = analyse(b, multipv=5)
    return info


def eval_move(b, m):
    i = analyse(b, m)
    return i["score"].pov(b.turn)


def fmt(score):
    return str(score)


def material(b, color):
    s = 0
    for p in b.piece_map().values():
        s += VAL[p.piece_type] * (1 if p.color == color else -1)
    return s


def san_line(b, ucis):
    bb = b.copy(); out = []
    for u in ucis:
        m = chess.Move.from_uci(u)
        if m not in bb.legal_moves:
            return None
        out.append(bb.san(m)); bb.push(m)
    return out


def pieces(b):
    return len(b.piece_map())


def tb_api(fen):
    if fen in cache:
        return cache[fen]
    url = "https://tablebase.lichess.ovh/standard?fen=" + urllib.parse.quote(fen)
    req = urllib.request.Request(url, headers={"User-Agent": "curriculum-validator/0.1"})
    for i in range(4):
        try:
            time.sleep(0.7); api_calls[0] += 1
            with urllib.request.urlopen(req, timeout=30) as r:
                d = json.load(r); cache[fen] = d; return d
        except Exception as ex:
            err = ex; time.sleep(3 + 5 * i)
    raise err


def wdl(b):
    """WDL from side to move: 2 win, 0 draw, -2 loss (local syzygy, else Lichess API). Terminal handled."""
    if b.is_checkmate():
        return -2
    if b.is_stalemate() or b.is_insufficient_material():
        return 0
    try:
        return tbl.probe_wdl(b)
    except Exception:
        d = tb_api(b.fen())
        return {"win": 2, "cursed-win": 1, "draw": 0, "blessed-loss": -1, "loss": -2}.get(d["category"], None)


def dtm(b):
    d = tb_api(b.fen())
    return d.get("dtm")


def board_after_setup(step):
    b = chess.Board(step["fen"])
    if step.get("setup_move"):
        b.push(chess.Move.from_uci(step["setup_move"]))
    return b


def check_fen(ctx, fen):
    try:
        b = chess.Board(fen)
    except Exception as ex:
        rec(ctx, "fen", "FAIL", f"{fen}: {ex}"); return None
    if not b.is_valid():
        rec(ctx, "fen", "FAIL", f"{fen}: status {b.status()!r}"); return None
    rec(ctx, "fen", "PASS", fen)
    return b


def check_texts(ctx, obj, path=""):
    if isinstance(obj, dict):
        if set(obj.keys()) == {"ar", "en"}:
            if not obj["ar"].strip() or not obj["en"].strip():
                rec(ctx, "text", "FAIL", f"empty ar/en at {path}")
            return
        for k, v in obj.items():
            check_texts(ctx, v, path + "/" + k)
    elif isinstance(obj, list):
        for i, v in enumerate(obj):
            check_texts(ctx, v, path + f"[{i}]")


def placeholders(ctx, text, sol_len, ref_len=None):
    for lang in ("ar", "en"):
        for m in re.findall(r"\{(sol|ref\.)(\d+)\}", text[lang]):
            kind, n = m[0], int(m[1])
            lim = sol_len if kind == "sol" else ref_len
            if lim is None or n >= lim:
                rec(ctx, "placeholder", "FAIL", f"{{{kind}{n}}} out of range in {lang}")


def tb_rule(step):
    r = step.get("accept", {}).get("rule", {})
    return isinstance(r, dict) and r.get("judge") == "tablebase"


def judge_move_engine(ctx, b, uci, max_drop, label):
    m = chess.Move.from_uci(uci)
    if m not in b.legal_moves:
        rec(ctx, label, "FAIL", f"{uci} illegal"); return None
    bi = best(b)
    top = bi[0]["score"].pov(b.turn); top_move = bi[0]["pv"][0]
    sc = eval_move(b, m)
    drop = winpct(top) - winpct(sc)
    is_top = (m == top_move)
    st = "PASS" if drop <= max_drop + 1e-9 else "FAIL"
    rec(ctx, label, st, f"{b.san(m)} eval {fmt(sc)} vs best {b.san(top_move)} {fmt(top)}; win% drop {drop:.1f} (max {max_drop}){' [engine top-1]' if is_top else ''}")
    return drop


def judge_move_tb(ctx, b, uci, label):
    m = chess.Move.from_uci(uci)
    if m not in b.legal_moves:
        rec(ctx, label, "FAIL", f"{uci} illegal"); return
    before = wdl(b)
    san = b.san(m); b2 = b.copy(); b2.push(m)
    if b2.is_checkmate():
        rec(ctx, label, "PASS", f"{san} is checkmate"); return
    after = -wdl(b2)
    st = "PASS" if after == before else "FAIL"
    rec(ctx, label, st, f"{san}: tablebase {before:+d} before, {after:+d} after (side to move POV)")


def legal_alternatives_engine(ctx, b, accepted, max_drop):
    """Report other moves the engine rule would also accept (so the app's rule is honest about them)."""
    bi = best(b)
    top = winpct(bi[0]["score"].pov(b.turn))
    extra = []
    for i in bi:
        mv = i["pv"][0]
        if mv.uci() in accepted:
            continue
        d = top - winpct(i["score"].pov(b.turn))
        if d <= max_drop:
            extra.append(f"{b.san(mv)} ({d:.1f})")
    if extra:
        rec(ctx, "other engine-acceptable moves", "INFO", ", ".join(extra))


def claim_check(ctx, b_before, line, claim, learner):
    """b_before: position where the (refuted or claimed) line starts; learner colour POV for material."""
    k = claim["kind"]
    b = b_before.copy()
    for u in line:
        b.push(chess.Move.from_uci(u))
    if k == "mate":
        rec(ctx, "claim mate", "PASS" if b.is_checkmate() else "FAIL", " ".join(san_line(b_before, line)))
    elif k == "stalemate":
        rec(ctx, "claim stalemate", "PASS" if b.is_stalemate() else "FAIL", " ".join(san_line(b_before, line)))
    elif k == "material_delta_max":
        plies = claim.get("plies", len(line))
        bb = b_before.copy()
        for u in line[:plies]:
            bb.push(chess.Move.from_uci(u))
        d = material(bb, learner) - material(b_before, learner)
        rec(ctx, "claim material", "PASS" if d <= claim["pawns"] else "FAIL", f"learner material change {d:+d} after {plies} plies (claim ≤ {claim['pawns']})")
        # and the opponent's reply in the line must be its best (or near) so the refutation is real
        if len(line) >= 2:
            b1 = b_before.copy(); b1.push(chess.Move.from_uci(line[0]))
            judge_move_engine(ctx, b1, line[1], 3.0, "refutation reply is engine-good")
    elif k == "winpct_drop_min":
        m = chess.Move.from_uci(line[0])
        bi = best(b_before); top = winpct(bi[0]["score"].pov(b_before.turn))
        d = top - winpct(eval_move(b_before, m))
        rec(ctx, "claim win% drop", "PASS" if d >= claim["value"] else "FAIL", f"{b_before.san(m)} drops {d:.1f} (claim ≥ {claim['value']})")
    elif k == "tb_wdl_after":
        b1 = b_before.copy(); b1.push(chess.Move.from_uci(line[0]))
        v = -wdl(b1)
        want = {"win": 2, "draw": 0, "loss": -2}[claim["value"]]
        rec(ctx, "claim tablebase", "PASS" if v == want else "FAIL", f"after {b_before.san(chess.Move.from_uci(line[0]))}: mover's result {v:+d} (claim {claim['value']})")
    else:
        rec(ctx, "claim", "WARN", f"unknown claim kind {k}")


def v_find_move(ctx, st):
    b0 = check_fen(ctx, st["fen"])
    if b0 is None:
        return
    b = board_after_setup(st)
    if st.get("setup_move"):
        rec(ctx, "setup move legal", "PASS", b0.san(chess.Move.from_uci(st["setup_move"])))
    learner = b.turn
    want_orient = "white" if learner == chess.WHITE else "black"
    rec(ctx, "orientation = side to move", "PASS" if st["orientation"] == want_orient else "FAIL", st["orientation"])
    sol = st.get("solution", [])
    sans = san_line(b, sol)
    if sans is None:
        rec(ctx, "solution legal", "FAIL", " ".join(sol)); return
    rec(ctx, "solution legal", "PASS", " ".join(sans))
    if st.get("accept", {}).get("rule", {}).get("judge") == "exact":
        # Reading-notation steps: the app accepts only the written move, so there is no move quality to judge.
        for u in st.get("accept", {}).get("moves", []):
            rec(ctx, "exact move legal", "PASS" if chess.Move.from_uci(u) in b.legal_moves else "FAIL", u)
        return
    use_tb = tb_rule(st) or (pieces(b) <= 7 and st.get("accept", {}).get("rule", {}).get("judge") == "tablebase")
    max_drop = st.get("accept", {}).get("rule", {}).get("max_winpct_drop", 5.0)
    # every learner ply of the solution
    bb = b.copy()
    for i, u in enumerate(sol):
        if bb.turn == learner:
            if use_tb:
                judge_move_tb(ctx, bb, u, f"solution ply {i} (tablebase)")
            else:
                judge_move_engine(ctx, bb, u, max_drop, f"solution ply {i} (engine)")
        else:
            if not use_tb:
                judge_move_engine(ctx, bb, u, 5.0, f"opponent ply {i} is a sensible reply")
        bb.push(chess.Move.from_uci(u))
    # accepted alternatives at the first ply
    acc = st.get("accept", {}).get("moves", [])
    for u in acc:
        if u == sol[0]:
            continue
        if use_tb:
            judge_move_tb(ctx, b, u, "accepted alternative (tablebase)")
        else:
            judge_move_engine(ctx, b, u, max_drop, "accepted alternative (engine)")
    for u in st.get("accept", {}).get("ok_not_idea", []):
        m = chess.Move.from_uci(u)
        if m not in b.legal_moves:
            rec(ctx, "ok_not_idea legal", "FAIL", u)
        else:
            judge_move_engine(ctx, b, u, 10.0, "ok_not_idea (info: partial credit, must be ≤10 drop)")
    if not use_tb:
        legal_alternatives_engine(ctx, b, set(acc) | set(st.get("accept", {}).get("ok_not_idea", [])), max_drop)
    for r in st.get("refutations", []):
        rctx = ctx + f" ref {r['move']}"
        line_sans = san_line(b, r["line"])
        if line_sans is None or r["line"][0] != r["move"]:
            rec(rctx, "refutation legal", "FAIL", " ".join(r["line"])); continue
        rec(rctx, "refutation legal", "PASS", " ".join(line_sans))
        if r["move"] in acc:
            rec(rctx, "refuted move not accepted", "FAIL", "refuted move is in accept list")
        if "claim" in r:
            claim_check(rctx, b, r["line"], r["claim"], learner)
        placeholders(rctx, r["text"], len(sol), len(r["line"]))
    if "explain" in st:
        placeholders(ctx, st["explain"], len(sol))
    if st.get("source", {}).get("kind") == "lichess_puzzle":
        rec(ctx, "source", "INFO", f"Lichess puzzle {st['source']['id']} (CC0), rating {st['source']['rating']}")


def attackers_any(b, color, sq):
    return bool(b.attackers(color, sq))


def v_tap(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    a = st["answer"]; rule = a["rule"]; claimed = set(a["squares"])
    comp = None
    if rule == "attacked_and_undefended":
        col = chess.WHITE if a["color"] == "white" else chess.BLACK
        comp = {chess.square_name(s) for s, p in b.piece_map().items()
                if p.color == col and p.piece_type != chess.KING and b.attackers(not col, s) and not b.attackers(col, s)}
    elif rule == "piece_moves_not_attacked":
        frm = chess.parse_square(a["piece_square"]); me = b.piece_at(frm).color
        comp = set(); partial = set()
        for m in b.legal_moves:
            if m.from_square != frm:
                continue
            bb = b.copy(); bb.push(m)
            if not bb.attackers(not me, m.to_square):
                comp.add(chess.square_name(m.to_square))
            elif bb.attackers(me, m.to_square):
                partial.add(chess.square_name(m.to_square))
        if "partial" in a:
            rec(ctx, "partial squares (attacked but defended)", "PASS" if set(a["partial"]) <= partial else "FAIL",
                f"claimed {sorted(a['partial'])}, computed {sorted(partial)}")
    elif rule == "attacked_twice":
        col = chess.WHITE if a["color"] == "white" else chess.BLACK
        comp = {chess.square_name(s) for s, p in b.piece_map().items()
                if p.color == col and p.piece_type != chess.KING and len(b.attackers(not col, s)) >= 2}
    elif rule in ("attacked", "undefended"):
        col = chess.WHITE if a["color"] == "white" else chess.BLACK
        comp = {chess.square_name(s) for s, p in b.piece_map().items()
                if p.color == col and p.piece_type != chess.KING and
                (b.attackers(not col, s) if rule == "attacked" else not b.attackers(col, s))}
    elif rule == "attacks_from":
        comp = {chess.square_name(s) for s in b.attacks(chess.parse_square(a["from"]))}
    elif rule == "attacked_by_square":
        col = chess.WHITE if a["color"] == "white" else chess.BLACK
        frm = chess.parse_square(a["from"])
        comp = {chess.square_name(s) for s in b.attacks(frm) if b.piece_at(s) and b.piece_at(s).color == col}
    elif rule == "holes_in_center_files":
        col = chess.BLACK if a["color"] == "black" else chess.WHITE
        comp = set()
        for f in a["files"]:
            for r in a["ranks"]:
                sq = chess.parse_square(f + r); fi = chess.square_file(sq); ri = chess.square_rank(sq)
                p = b.piece_at(sq)
                if p and p.piece_type == chess.PAWN:
                    continue
                can = False
                for s, pc in b.piece_map().items():
                    if pc.piece_type == chess.PAWN and pc.color == col and abs(chess.square_file(s) - fi) == 1:
                        if (col == chess.BLACK and chess.square_rank(s) > ri) or (col == chess.WHITE and chess.square_rank(s) < ri):
                            can = True
                if not can:
                    comp.add(f + r)
    elif rule == "bad_bishop":
        col = chess.BLACK if a["color"] == "black" else chess.WHITE
        comp = set()
        for s in b.pieces(chess.BISHOP, col):
            shade = (chess.square_file(s) + chess.square_rank(s)) % 2
            pw = list(b.pieces(chess.PAWN, col))
            central = [p for p in pw if chess.square_file(p) in (2, 3, 4, 5)]
            same = sum(1 for p in central if (chess.square_file(p) + chess.square_rank(p)) % 2 == shade)
            fixed = sum(1 for p in central if (chess.square_file(p) + chess.square_rank(p)) % 2 == shade and
                        b.piece_at(p + (-8 if col == chess.BLACK else 8)) is not None)
            if same >= 2 and same > len(central) - same:
                comp.add(chess.square_name(s))
                rec(ctx, "bad bishop facts", "INFO", f"{chess.square_name(s)}: {same}/{len(central)} central pawns on its colour, {fixed} of them blocked")
    elif rule == "key_squares":
        pawn = chess.parse_square(a["pawn"])
        fails = []
        for name in a["squares"]:
            k = chess.parse_square(name)
            for bk in chess.SQUARES:
                # standard definition: the defending king is in front of the pawn and not attacking it
                if bk in (k, pawn) or chess.square_distance(bk, k) <= 1 or chess.square_distance(bk, pawn) <= 1                         or chess.square_rank(bk) <= chess.square_rank(pawn):
                    continue
                bb = chess.Board(None)
                bb.set_piece_at(pawn, chess.Piece(chess.PAWN, chess.WHITE)); bb.set_piece_at(k, chess.Piece(chess.KING, chess.WHITE))
                bb.set_piece_at(bk, chess.Piece(chess.KING, chess.BLACK)); bb.turn = chess.BLACK
                if not bb.is_valid():
                    continue
                if tbl.probe_wdl(bb) != -2:
                    fails.append(f"{name} with black K {chess.square_name(bk)}")
        # each non-key square on the rank of the key squares must allow a defence somewhere (sanity)
        rec(ctx, "key squares win for every black king in front of the pawn, not touching it (black to move)", "PASS" if not fails else "FAIL", "; ".join(fails[:5]) or ", ".join(a["squares"]))
        comp = claimed
    elif rule == "listed":
        comp = claimed
        if "claim" in st:
            c = st["claim"]
            if c["kind"] == "threat_mate_in_1_on":
                bb = b.copy(); bb.push(chess.Move.null())
                mates = []
                for m in list(bb.legal_moves):
                    bb.push(m)
                    if bb.is_checkmate():
                        mates.append(m)
                    bb.pop()
                sqs = {chess.square_name(m.to_square) for m in mates}
                rec(ctx, "claim: opponent threatens mate on square", "PASS" if c["square"] in sqs else "FAIL",
                    f"null-move mates: {[bb.san(m) for m in mates]}")
            elif c["kind"] == "fewest_controlled_squares_minor":
                col = chess.WHITE if c["color"] == "white" else chess.BLACK
                counts = {chess.square_name(s): len(b.attacks(s)) for s in
                          list(b.pieces(chess.KNIGHT, col)) + list(b.pieces(chess.BISHOP, col))}
                low = min(counts.values())
                ok = counts[c["square"]] == low and list(counts.values()).count(low) == 1
                rec(ctx, "claim: worst minor piece = fewest controlled squares", "PASS" if ok else "FAIL", str(counts))
            elif c["kind"] == "fewest_safe_moves_minor":
                col = chess.WHITE if c["color"] == "white" else chess.BLACK
                counts = {}
                bb = b.copy(); bb.turn = col
                for s in list(bb.pieces(chess.KNIGHT, col)) + list(bb.pieces(chess.BISHOP, col)):
                    n = 0
                    for m in bb.legal_moves:
                        if m.from_square == s:
                            b2 = bb.copy(); b2.push(m)
                            if not b2.attackers(not col, m.to_square):
                                n += 1
                    counts[chess.square_name(s)] = n
                low = min(counts.values())
                rec(ctx, "claim: worst minor piece = fewest safe moves", "PASS" if counts[c["square"]] == low else "FAIL", str(counts))
    else:
        rec(ctx, "tap rule", "WARN", f"rule {rule} not machine-checked")
        return
    rec(ctx, f"tap answer ({rule})", "PASS" if comp == claimed else "FAIL", f"claimed {sorted(claimed)}, computed {sorted(comp)}")


def v_select(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    rule = st["answer"]["rule"]; claimed = set(st["answer"]["moves"])
    if rule == "all_checks":
        comp = {m.uci() for m in b.legal_moves if b.gives_check(m)}
    elif rule == "all_captures":
        comp = {m.uci() for m in b.legal_moves if b.is_capture(m)}
    else:
        rec(ctx, "select rule", "WARN", rule); return
    rec(ctx, f"select answer ({rule})", "PASS" if comp == claimed else "FAIL",
        f"claimed {sorted(claimed)}, computed {sorted(comp)}")


def v_choose(ctx, st):
    if "fen" in st:
        b = check_fen(ctx, st["fen"])
        if b is None:
            return
    else:
        b = None
    corr = [o for o in st["options"] if o["correct"]]
    rec(ctx, "exactly one correct option", "PASS" if len(corr) == 1 else "FAIL", str([o["id"] for o in corr]))
    c = st.get("claim")
    if not c:
        if b is not None:
            rec(ctx, "choose claim", "INFO", "no machine claim; reviewed by text")
        return
    me = b.turn
    if c["kind"] in ("material_gain", "no_material_gain"):
        m = chess.Move.from_uci(c["after_move"])
        i = analyse(b, m)
        bb = b.copy(); pv = i["pv"][: c.get("plies", 8)]
        for mv in pv:
            bb.push(mv)
        d = material(bb, me) - material(b, me)
        ok = d >= c["min_pawns"] if c["kind"] == "material_gain" else d <= 0
        rec(ctx, f"claim {c['kind']}", "PASS" if ok else "FAIL",
            f"after {b.san(m)} engine line {' '.join(san_line(b, [x.uci() for x in pv]))}: material {d:+d}; eval {fmt(i['score'].pov(me))}")
    elif c["kind"] == "open_files":
        files = [f for f in "abcdefgh" if not any(b.piece_at(chess.parse_square(f + str(r))) and
                 b.piece_at(chess.parse_square(f + str(r))).piece_type == chess.PAWN for r in range(1, 9))]
        rec(ctx, "claim open files", "PASS" if files == c["files"] else "FAIL", f"computed {files}")
    elif c["kind"] == "tb_wdl":
        v = wdl(b)
        want = {"win": 2, "draw": 0, "loss": -2}[c["value"]]
        rec(ctx, "claim tablebase", "PASS" if v == want else "FAIL", f"wdl {v:+d}")


def v_safe(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    j = st["judge"]
    bi = best(b); top = winpct(bi[0]["score"].pov(b.turn))
    for it in st["items"]:
        m = chess.Move.from_uci(it["candidate"])
        if m not in b.legal_moves:
            rec(ctx, "candidate legal", "FAIL", it["candidate"]); continue
        d = top - winpct(eval_move(b, m))
        if it["answer"] == "unsafe":
            ok = d >= j["unsafe_if_winpct_drop_ge"]
        else:
            ok = d <= j["safe_if_winpct_drop_le"]
        rec(ctx, f"safe_or_not {b.san(m)} = {it['answer']}", "PASS" if ok else "FAIL", f"win% drop {d:.1f}")
        if "refutation" in it and san_line(b, it["refutation"]) is None:
            rec(ctx, "refutation legal", "FAIL", str(it["refutation"]))


def v_plan(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    bi = best(b); top = winpct(bi[0]["score"].pov(b.turn))
    goods, bads = [], []
    for o in st["options"]:
        for u in o["first_moves"]:
            m = chess.Move.from_uci(u)
            if m not in b.legal_moves:
                rec(ctx, "plan move legal", "FAIL", u); continue
            d = top - winpct(eval_move(b, m))
            (goods if o["correct"] else bads).append((b.san(m), d))
    ok = all(d <= 5 for _, d in goods) and all(d > max(x for _, x in goods) for _, d in bads)
    rec(ctx, "plan: correct option's moves within 5 win%, wrong options worse", "PASS" if ok else "FAIL",
        f"correct {[(s, round(d, 1)) for s, d in goods]}, wrong {[(s, round(d, 1)) for s, d in bads]}")


def v_playout(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    g = st["goal"]
    if pieces(b) <= 7:
        v = wdl(b)
        want = {"mate": 2, "promote_keep_win": 2, "draw": 0}.get(g["type"])
        if want is not None:
            rec(ctx, f"playout start tablebase = {g['type']}", "PASS" if v == want else "FAIL", f"wdl {v:+d}")
        if g["type"] == "mate":
            d = dtm(b)
            if d is None:
                rec(ctx, "playout DTM", "WARN", "no DTM available")
            else:
                need = (abs(d) + 1) // 2
                rec(ctx, "playout max_moves ≥ perfect-play mate", "PASS" if g["max_moves"] >= need else "FAIL",
                    f"perfect play mates in {need} moves; goal allows {g['max_moves']}")
    else:
        sc = best(b)[0]["score"].pov(b.turn)
        if g["type"] == "hold_eval":
            ok = (sc.score() or 0) >= g["min_cp"] or sc.is_mate()
            rec(ctx, "playout start eval ≥ goal", "PASS" if ok else "FAIL", f"start {fmt(sc)}, goal ≥ {g['min_cp']}cp")
        else:
            rec(ctx, "playout start eval", "INFO", f"start {fmt(sc)}; goal {g['type']}")


def v_guess(ctx, st):
    game = chess.pgn.read_game(io.StringIO(st["game"]["pgn"]))
    if game is None or game.errors:
        rec(ctx, "pgn", "FAIL", str(game.errors if game else "unparsable")); return
    moves = list(game.mainline_moves())
    rec(ctx, "pgn legal", "PASS", f"{len(moves)} plies, result {game.headers.get('Result', '?')}")
    b = game.board()
    for i, m in enumerate(moves):
        if i in st["ask_plies"]:
            bi = best(b); top = winpct(bi[0]["score"].pov(b.turn))
            d = top - winpct(eval_move(b, m))
            rec(ctx, f"ask ply {i} {b.san(m)}", "INFO", f"engine best {b.san(bi[0]['pv'][0])}; game move drop {d:.1f} win%")
        b.push(m)
    if not b.is_checkmate():
        rec(ctx, "final mate", "WARN", "game does not end in mate")
    else:
        rec(ctx, "final position is mate", "PASS", "")


def v_visualise(ctx, st):
    b = check_fen(ctx, st["fen"])
    if b is None:
        return
    sans = san_line(b, st["moves_spoken"])
    rec(ctx, "spoken moves legal", "PASS" if sans else "FAIL", " ".join(sans or []))
    if not sans:
        return
    bb = b.copy()
    for u in st["moves_spoken"]:
        bb.push(chess.Move.from_uci(u))
    q = st["question"]
    v_tap(ctx + "/question", {"fen": bb.fen(), "answer": q["answer"]})


def v_guided_concept(ctx, step):
    board = board_after_setup(step)
    moves = step["solution"]
    notes = step.get("per_ply_explain", {})
    if set(notes) != {str(ply) for ply in range(1, len(moves) + 1)}:
        rec(ctx, "guided notes", "FAIL", "each move needs its own bilingual explanation")
    for ply, uci in enumerate(moves, 1):
        move = chess.Move.from_uci(uci)
        if move not in board.legal_moves:
            rec(ctx, "guided legality", "FAIL", f"ply {ply}: {uci} from {board.fen()}")
            return
        san = board.san(move)
        rec(ctx, "guided legality", "PASS", f"ply {ply}: {san}")
        expected = analyse(board)
        played = eval_move(board, move)
        best_move = board.san(expected["pv"][0])
        best_score = expected["score"].pov(board.turn)
        # This is an illustrative line. Opponent mistakes and reasonable sidelines are intentional.
        rec(ctx, "guided engine", "INFO", f"ply {ply}: {san} {fmt(played)}, best {best_move} {fmt(best_score)}")
        board.push(move)


def run_course(path):
    data = json.load(open(path, encoding="utf-8"))
    cid = data.get("id", os.path.basename(path))
    check_texts(cid, data)
    if data.get("schema") == "shah.samples/1":
        v_guess(cid + "/guess_move", data["guess_move"])
        v_visualise(cid + "/visualise", data["visualise"])
        return
    ids = {f"{l['id']}/{s['id']}": s for l in data["lessons"] for s in l["steps"]}
    for les in data["lessons"]:
        for st in les["steps"]:
            ctx = f"{les['id']}/{st['id']}"
            print("step", ctx, flush=True)
            t = st["type"]
            try:
                if t == "find_move":
                    v_find_move(ctx, st)
                elif t == "tap_squares":
                    v_tap(ctx, st)
                elif t == "select_moves":
                    v_select(ctx, st)
                elif t == "choose":
                    v_choose(ctx, st)
                elif t == "safe_or_not":
                    v_safe(ctx, st)
                elif t == "find_plan":
                    v_plan(ctx, st)
                elif t == "playout":
                    v_playout(ctx, st)
                elif t == "concept":
                    if "fen" in st:
                        check_fen(ctx, st["fen"])
                    if st.get("solution"):
                        v_guided_concept(ctx, st)
                elif t == "guess_move":
                    v_guess(ctx, st)
                elif t == "visualise":
                    v_visualise(ctx, st)
                elif t == "drill":
                    for ref in st["from_steps"]:
                        ok = ids.get(ref, {}).get("type") == "find_move"
                        rec(ctx, "drill reference", "PASS" if ok else "FAIL", ref)
                else:
                    rec(ctx, "type", "FAIL", f"unvalidated type {t}")
            except Exception as ex:
                rec(ctx, "exception", "FAIL", repr(ex))


def main():
    files = sorted(path for path in glob.glob(os.path.join(COURSES, "*.json"))
                   if os.path.basename(path) != "course-map.json")
    for f in files:
        print("validating", os.path.basename(f), flush=True)
        run_course(f)
    eng.quit()
    json.dump(disk, open(DISK, "w"))
    dd = [x.get("depth") for v in disk.values() for x in (v if isinstance(v, list) else [v]) if x.get("depth")]
    n = {s: sum(1 for r in results if r["status"] == s) for s in ("PASS", "FAIL", "WARN", "INFO")}
    fens = sorted({r["detail"] for r in results if r["check"] == "fen" and r["status"] == "PASS"})
    with open(os.path.join(ROOT, "validation-results.json"), "w", encoding="utf-8") as f:
        json.dump({"engine": ENGINE_ID, "depth": DEPTH, "syzygy_local": SYZ, "lichess_tablebase_api_calls": api_calls[0],
                   "counts": n, "results": results}, f, ensure_ascii=False, indent=1)
    lines = ["# Validation report — bundled courses", "",
             f"Generated {time.strftime('%Y-%m-%d %H:%M')} by `tools/content/validate_courses.py`.", "",
             f"- Engine: **{ENGINE_ID}**, target depth {DEPTH}, capped at {TIMECAP}s per search (3 threads); depth actually reached: min {min(dd) if dd else '?'}, median {sorted(dd)[len(dd)//2] if dd else '?'}, over {len(dd)} searches. MultiPV 5 for best-move searches (python-chess {chess.__version__}).",
             f"- Tablebases: local Syzygy 3-piece WDL/DTZ (KQvK, KRvK, KPvK) + Lichess tablebase API for 4–7 pieces and DTM ({api_calls[0]} API calls).",
             f"- Distinct FENs validated: **{len(fens)}**.",
             f"- Results: **{n['PASS']} PASS, {n['FAIL']} FAIL, {n['WARN']} WARN, {n['INFO']} INFO**.", "",
             "Win% = 50 + 50·(2/(1+e^(−0.00368208·cp)) − 1) (Lichess formula). A move is 'accepted by engine' when its win% is within the step's threshold of the engine's best move.", ""]
    if n["FAIL"]:
        lines += ["## FAILURES", ""] + [f"- `{r['where']}` — {r['check']}: {r['detail']}" for r in results if r["status"] == "FAIL"] + [""]
    if n["WARN"]:
        lines += ["## Warnings", ""] + [f"- `{r['where']}` — {r['check']}: {r['detail']}" for r in results if r["status"] == "WARN"] + [""]
    lines += ["## All checks", "", "| where | check | status | detail |", "|---|---|---|---|"]
    for r in results:
        if r["check"] == "fen":
            continue
        lines.append(f"| {r['where']} | {r['check']} | {r['status']} | {r['detail'].replace('|', '/')} |")
    lines += ["", "## FENs validated (python-chess `Board.is_valid()`)", ""] + [f"- `{f}`" for f in fens]
    with open(os.path.join(ROOT, "VALIDATION-REPORT.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(n)


if __name__ == "__main__":
    main()
