#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""svg2vd.py - convert (simple, static) SVG files to Android VectorDrawable XML.

Stdlib only. Written for the Shah app to convert the lichess "cburnett" and
"merida" chess piece sets; general enough for similar icon-style SVGs.

Supported:
  * <path d>, <circle>, <ellipse>, <rect> (incl. rx/ry), <line>, <polyline>,
    <polygon> -> one VectorDrawable <path> each
  * nested <g>/<svg> with inheritance of presentation attributes and
    style="..." declarations (style wins over attributes, per CSS rules)
  * fill / stroke colours (#rgb, #rrggbb, #rrggbbaa, rgb()/rgba(), named
    colours, none, currentColor), fill-opacity, stroke-opacity, opacity,
    stroke-width, stroke-linecap, stroke-linejoin, stroke-miterlimit,
    fill-rule (evenodd -> android:fillType="evenOdd")
  * linear/radial gradients (url(#id)) -> <aapt:attr> inline gradients,
    incl. gradientUnits=userSpaceOnUse, gradientTransform, spreadMethod and
    xlink:href inheritance
  * transform="..." (matrix/translate/scale/rotate/skewX/skewY) and
    non-zero viewBox origin: always BAKED into path coordinates (the output
    has no <group> transforms); stroke widths are scaled explicitly by
    sqrt(|det|) of the transform.
  * Arcs are kept as arcs when the transform is identity or a similarity
    (exact); under non-uniform/skew transforms they are converted to cubics.

Anything not understood produces a WARNING on stderr (never silently dropped).
<metadata>, <title>, <desc> and editor namespaces are stripped silently.

Usage:
  python -I svg2vd.py IN.svg OUT.xml [--size-dp 45] [--comment TEXT]...
  python -I svg2vd.py --batch IN_DIR OUT_DIR --set NAME --author A \
        --license L --source-base URL [--size-dp 45]
"""
import argparse
import math
import re
import sys
import xml.etree.ElementTree as ET

SVG_NS = "http://www.w3.org/2000/svg"
XLINK_NS = "http://www.w3.org/1999/xlink"
ANDROID_NS = "http://schemas.android.com/apk/res/android"
AAPT_NS = "http://schemas.android.com/aapt"

PIECES = ["wK", "wQ", "wR", "wB", "wN", "wP", "bK", "bQ", "bR", "bB", "bN", "bP"]

WARNINGS = []


def warn(msg):
    WARNINGS.append(msg)
    print("WARNING: " + msg, file=sys.stderr)


# --------------------------------------------------------------------------
# colours
NAMED = {
    "black": (0, 0, 0), "white": (255, 255, 255), "red": (255, 0, 0),
    "lime": (0, 255, 0), "green": (0, 128, 0), "blue": (0, 0, 255),
    "yellow": (255, 255, 0), "cyan": (0, 255, 255), "aqua": (0, 255, 255),
    "magenta": (255, 0, 255), "fuchsia": (255, 0, 255), "gray": (128, 128, 128),
    "grey": (128, 128, 128), "silver": (192, 192, 192), "maroon": (128, 0, 0),
    "olive": (128, 128, 0), "purple": (128, 0, 128), "teal": (0, 128, 128),
    "navy": (0, 0, 128), "orange": (255, 165, 0),
    "darkgray": (169, 169, 169), "darkgrey": (169, 169, 169),
    "lightgray": (211, 211, 211), "lightgrey": (211, 211, 211),
    "dimgray": (105, 105, 105), "dimgrey": (105, 105, 105),
    "whitesmoke": (245, 245, 245), "gainsboro": (220, 220, 220),
}


def parse_color(s, current_color="#000"):
    """Return ('none',) | ('rgb', r, g, b, a) | ('url', id) or None if unknown."""
    s = s.strip()
    low = s.lower()
    if low == "none" or low == "transparent":
        return ("none",)
    if low.startswith("url("):
        m = re.match(r"url\(\s*['\"]?#([^)'\"]+)['\"]?\s*\)", s)
        if m:
            return ("url", m.group(1))
        return None
    if low == "currentcolor":
        return parse_color(current_color)
    if low.startswith("#"):
        h = low[1:]
        if re.fullmatch(r"[0-9a-f]{3}", h):
            return ("rgb",) + tuple(int(c * 2, 16) for c in h) + (1.0,)
        if re.fullmatch(r"[0-9a-f]{4}", h):
            v = [int(c * 2, 16) for c in h]
            return ("rgb", v[0], v[1], v[2], v[3] / 255.0)
        if re.fullmatch(r"[0-9a-f]{6}", h):
            return ("rgb", int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), 1.0)
        if re.fullmatch(r"[0-9a-f]{8}", h):
            return ("rgb", int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16),
                    int(h[6:8], 16) / 255.0)
        return None
    m = re.fullmatch(r"rgba?\(([^)]*)\)", low)
    if m:
        parts = [p.strip() for p in re.split(r"[,\s/]+", m.group(1)) if p.strip()]
        if len(parts) in (3, 4):
            vals = []
            for p in parts[:3]:
                vals.append(round(float(p[:-1]) * 2.55) if p.endswith("%") else int(round(float(p))))
            a = 1.0
            if len(parts) == 4:
                a = float(parts[3][:-1]) / 100 if parts[3].endswith("%") else float(parts[3])
            return ("rgb", vals[0], vals[1], vals[2], a)
        return None
    if low in NAMED:
        return ("rgb",) + NAMED[low] + (1.0,)
    return None


def argb(r, g, b, a):
    a8 = max(0, min(255, int(round(a * 255))))
    if a8 == 255:
        return "#%02X%02X%02X" % (r, g, b)
    return "#%02X%02X%02X%02X" % (a8, r, g, b)


# --------------------------------------------------------------------------
# affine matrices (a, b, c, d, e, f) as in SVG: x' = a x + c y + e
IDENT = (1.0, 0.0, 0.0, 1.0, 0.0, 0.0)


def mmul(m1, m2):
    a1, b1, c1, d1, e1, f1 = m1
    a2, b2, c2, d2, e2, f2 = m2
    return (a1 * a2 + c1 * b2, b1 * a2 + d1 * b2,
            a1 * c2 + c1 * d2, b1 * c2 + d1 * d2,
            a1 * e2 + c1 * f2 + e1, b1 * e2 + d1 * f2 + f1)


def apply(m, x, y):
    return (m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5])


def is_identity(m, eps=1e-12):
    return all(abs(u - v) <= eps for u, v in zip(m, IDENT))


def is_similarity(m, eps=1e-9):
    a, b, c, d = m[:4]
    return (abs(a - d) <= eps and abs(b + c) <= eps) or (abs(a + d) <= eps and abs(b - c) <= eps)


def det(m):
    return m[0] * m[3] - m[1] * m[2]


def parse_transform(s):
    m = IDENT
    for name, args in re.findall(r"([a-zA-Z]+)\s*\(([^)]*)\)", s):
        v = [float(x) for x in re.findall(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?", args)]
        if name == "matrix" and len(v) == 6:
            t = tuple(v)
        elif name == "translate" and len(v) in (1, 2):
            t = (1, 0, 0, 1, v[0], v[1] if len(v) == 2 else 0.0)
        elif name == "scale" and len(v) in (1, 2):
            t = (v[0], 0, 0, v[1] if len(v) == 2 else v[0], 0, 0)
        elif name == "rotate" and len(v) in (1, 3):
            r = math.radians(v[0])
            t = (math.cos(r), math.sin(r), -math.sin(r), math.cos(r), 0, 0)
            if len(v) == 3:
                t = mmul((1, 0, 0, 1, v[1], v[2]), mmul(t, (1, 0, 0, 1, -v[1], -v[2])))
        elif name == "skewX" and len(v) == 1:
            t = (1, 0, math.tan(math.radians(v[0])), 1, 0, 0)
        elif name == "skewY" and len(v) == 1:
            t = (1, math.tan(math.radians(v[0])), 0, 1, 0, 0)
        else:
            warn("unsupported transform %s(%s) ignored" % (name, args))
            continue
        m = mmul(m, tuple(float(x) for x in t))
    return m


# --------------------------------------------------------------------------
# path data
NUM_RE = re.compile(r"[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?")
ARGC = {"M": 2, "L": 2, "H": 1, "V": 1, "C": 6, "S": 4, "Q": 4, "T": 2, "A": 7, "Z": 0}


def tokenize_path(d):
    """Return list of (cmd, [(float, text), ...]) with implicit repeats expanded."""
    i, n = 0, len(d)
    out = []
    cmd = None

    def skip_ws(i):
        while i < n and (d[i].isspace() or d[i] == ","):
            i += 1
        return i

    def read_num(i):
        m = NUM_RE.match(d, i)
        if not m:
            raise ValueError("bad number at %d in path %r" % (i, d[:60]))
        return m.end(), (float(m.group(0)), m.group(0))

    def read_flag(i):
        if i < n and d[i] in "01":
            return i + 1, (float(d[i]), d[i])
        raise ValueError("bad arc flag at %d in path %r" % (i, d[:60]))

    while True:
        i = skip_ws(i)
        if i >= n:
            break
        ch = d[i]
        if ch.isalpha():
            if ch.upper() not in ARGC:
                raise ValueError("unknown path command %r" % ch)
            cmd = ch
            i += 1
            if cmd.upper() == "Z":
                out.append((cmd, []))
                continue
        elif cmd is None:
            raise ValueError("path data does not start with a command: %r" % d[:40])
        elif cmd.upper() == "Z":
            raise ValueError("numbers after Z in path %r" % d[:60])
        # read one argument group for cmd
        args = []
        k = ARGC[cmd.upper()]
        for j in range(k):
            i = skip_ws(i)
            if cmd.upper() == "A" and j in (3, 4):
                i, v = read_flag(i)
            else:
                i, v = read_num(i)
            args.append(v)
        out.append((cmd, args))
        # implicit repeat: after M -> L, after m -> l
        if cmd == "M":
            cmd = "L"
        elif cmd == "m":
            cmd = "l"
    return out


def norm_num_text(t):
    """Normalise an original number token for Android's parser (explicit leading 0)."""
    neg = t.startswith("-")
    if t[0] in "+-":
        t = t[1:]
    if t.startswith("."):
        t = "0" + t
    if t.endswith(".") :
        t = t[:-1]
    if "e" in t.lower():
        t = fmt(float(t))
        return ("-" + t) if neg and not t.startswith("-") else t
    return ("-" + t) if neg else t


def fmt(x, nd=4):
    if abs(x) < 0.5 * 10 ** -nd:
        return "0"
    s = ("%." + str(nd) + "f") % x
    s = s.rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def arc_to_cubics(x1, y1, rx, ry, phi_deg, fa, fs, x2, y2):
    """SVG arc (endpoint parameterisation) -> list of cubic control point triples."""
    if (x1, y1) == (x2, y2):
        return []
    rx, ry = abs(rx), abs(ry)
    if rx == 0 or ry == 0:
        return [((x1, y1), (x2, y2), (x2, y2))]
    phi = math.radians(phi_deg % 360)
    cp, sp = math.cos(phi), math.sin(phi)
    dx2, dy2 = (x1 - x2) / 2.0, (y1 - y2) / 2.0
    x1p = cp * dx2 + sp * dy2
    y1p = -sp * dx2 + cp * dy2
    lam = x1p * x1p / (rx * rx) + y1p * y1p / (ry * ry)
    if lam > 1:
        s = math.sqrt(lam)
        rx, ry = rx * s, ry * s
    num = rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = math.sqrt(max(0.0, num / den)) if den else 0.0
    if fa == fs:
        coef = -coef
    cxp = coef * rx * y1p / ry
    cyp = -coef * ry * x1p / rx
    cx = cp * cxp - sp * cyp + (x1 + x2) / 2.0
    cy = sp * cxp + cp * cyp + (y1 + y2) / 2.0

    def ang(ux, uy, vx, vy):
        a = math.atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        return a

    t1 = ang(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
    dt = ang((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
    if not fs and dt > 0:
        dt -= 2 * math.pi
    elif fs and dt < 0:
        dt += 2 * math.pi
    nseg = max(1, int(math.ceil(abs(dt) / (math.pi / 2) - 1e-9)))
    d = dt / nseg
    alpha = 4.0 / 3.0 * math.tan(d / 4)

    def mp(x, y):
        return (cx + rx * cp * x - ry * sp * y, cy + rx * sp * x + ry * cp * y)

    out = []
    t = t1
    for _ in range(nseg):
        ta, tb = t, t + d
        ca, sa, cb, sb = math.cos(ta), math.sin(ta), math.cos(tb), math.sin(tb)
        c1 = mp(ca - alpha * sa, sa + alpha * ca)
        c2 = mp(cb + alpha * sb, sb - alpha * cb)
        p = mp(cb, sb)
        out.append((c1, c2, p))
        t = tb
    out[-1] = (out[-1][0], out[-1][1], (x2, y2))
    return out


def path_to_absolute(tokens):
    """Tokens -> absolute segments (CMD, [floats]), CMD in M L C Q A Z (H/V -> L, S -> C, T -> Q)."""
    out = []
    cx = cy = sx = sy = 0.0
    for cmd, args in tokens:
        prev = out[-1] if out else None
        v = [a[0] for a in args]
        rel = cmd.islower()
        C = cmd.upper()
        if C == "Z":
            out.append(("Z", []))
            cx, cy = sx, sy
            continue
        if C == "H":
            x = v[0] + (cx if rel else 0)
            out.append(("L", [x, cy]))
            cx = x
            continue
        if C == "V":
            y = v[0] + (cy if rel else 0)
            out.append(("L", [cx, y]))
            cy = y
            continue
        if C == "A":
            x, y = v[5] + (cx if rel else 0), v[6] + (cy if rel else 0)
            out.append(("A", [v[0], v[1], v[2], v[3], v[4], x, y]))
            cx, cy = x, y
            continue
        pts = []
        for k in range(0, len(v), 2):
            pts += [v[k] + (cx if rel else 0), v[k + 1] + (cy if rel else 0)]
        # Expand smooth curves to explicit ones so that the reflected control point
        # stays correct even if a preceding arc is later turned into cubics.
        if C == "S":
            if prev and prev[0] == "C":
                rx_, ry_ = 2 * cx - prev[1][2], 2 * cy - prev[1][3]
            else:
                rx_, ry_ = cx, cy
            C, pts = "C", [rx_, ry_] + pts
        elif C == "T":
            if prev and prev[0] == "Q":
                rx_, ry_ = 2 * cx - prev[1][0], 2 * cy - prev[1][1]
            else:
                rx_, ry_ = cx, cy
            C, pts = "Q", [rx_, ry_] + pts
        out.append((C, pts))
        cx, cy = pts[-2], pts[-1]
        if C == "M":
            sx, sy = cx, cy
    return out


def transform_abs(segs, m):
    """Apply affine m to absolute segments. Returns absolute segments."""
    out = []
    sim = is_similarity(m)
    s = math.sqrt(abs(det(m)))
    cur = (0.0, 0.0)
    start = (0.0, 0.0)
    for C, v in segs:
        if C == "Z":
            out.append(("Z", []))
            cur = start
            continue
        if C == "A":
            rx, ry, rot, fa, fs, x, y = v
            if sim:
                ux, uy = m[0] * math.cos(math.radians(rot)) + m[2] * math.sin(math.radians(rot)), \
                    m[1] * math.cos(math.radians(rot)) + m[3] * math.sin(math.radians(rot))
                nrot = math.degrees(math.atan2(uy, ux))
                nfs = fs if det(m) > 0 else 1 - fs
                px, py = apply(m, x, y)
                out.append(("A", [abs(rx) * s, abs(ry) * s, nrot, fa, nfs, px, py]))
            else:
                for c1, c2, p in arc_to_cubics(cur[0], cur[1], rx, ry, rot, int(fa), int(fs), x, y):
                    out.append(("C", list(apply(m, *c1)) + list(apply(m, *c2)) + list(apply(m, *p))))
            cur = (x, y)
            continue
        pts = []
        for k in range(0, len(v), 2):
            pts += list(apply(m, v[k], v[k + 1]))
        out.append((C, pts))
        cur = (v[-2], v[-1])
        if C == "M":
            start = cur
    return out


def serialize_tokens(tokens):
    """Serialise original tokens (identity transform): keep commands & numbers verbatim."""
    parts = []
    for cmd, args in tokens:
        if cmd.upper() == "A":
            a = [norm_num_text(t) for _, t in args]
            parts.append("%s%s,%s %s %s,%s %s,%s" % (cmd, a[0], a[1], a[2], a[3], a[4], a[5], a[6]))
        elif args:
            nums = [norm_num_text(t) for _, t in args]
            if len(nums) >= 2:
                pairs = ["%s,%s" % (nums[k], nums[k + 1]) for k in range(0, len(nums), 2)]
                parts.append(cmd + " ".join(pairs))
            else:
                parts.append(cmd + nums[0])
        else:
            parts.append(cmd)
    return " ".join(parts)


def serialize_abs(segs):
    parts = []
    for C, v in segs:
        if C == "Z":
            parts.append("Z")
        elif C == "A":
            parts.append("A%s,%s %s %d,%d %s,%s" % (fmt(v[0]), fmt(v[1]), fmt(v[2]), int(v[3]), int(v[4]),
                                                    fmt(v[5]), fmt(v[6])))
        else:
            pairs = ["%s,%s" % (fmt(v[k]), fmt(v[k + 1])) for k in range(0, len(v), 2)]
            parts.append(C + " ".join(pairs))
    return " ".join(parts)


# --------------------------------------------------------------------------
# shapes -> absolute path tokens
def L(x):
    return [(float(x), repr(float(x)))]


def num_attr(el, name, default=0.0):
    v = el.get(name)
    if v is None:
        return default
    v = v.strip()
    m = re.fullmatch(r"([-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?)(px)?", v)
    if not m:
        warn("unsupported length %s=%r on <%s>, treated as %s" % (name, v, local(el.tag), default))
        return default
    return float(m.group(1))


def tok(cmd, *vals):
    return (cmd, [(float(v), fmt(float(v), 6)) for v in vals])


def shape_tokens(el):
    tag = local(el.tag)
    if tag == "path":
        d = el.get("d", "")
        if not d.strip():
            warn("<path> without d ignored")
            return None
        return tokenize_path(d)
    if tag == "circle":
        cx, cy, r = num_attr(el, "cx"), num_attr(el, "cy"), num_attr(el, "r")
        if r <= 0:
            warn("<circle> with r<=0 not rendered")
            return None
        # SVG 2 start point (cx+r, cy), positive (clockwise in y-down) direction
        return [tok("M", cx + r, cy), tok("A", r, r, 0, 0, 1, cx - r, cy),
                tok("A", r, r, 0, 0, 1, cx + r, cy), ("Z", [])]
    if tag == "ellipse":
        cx, cy = num_attr(el, "cx"), num_attr(el, "cy")
        rx, ry = num_attr(el, "rx", None), num_attr(el, "ry", None)
        if rx is None and ry is None:
            warn("<ellipse> without rx/ry not rendered")
            return None
        rx = ry if rx is None else rx
        ry = rx if ry is None else ry
        if rx <= 0 or ry <= 0:
            return None
        return [tok("M", cx + rx, cy), tok("A", rx, ry, 0, 0, 1, cx - rx, cy),
                tok("A", rx, ry, 0, 0, 1, cx + rx, cy), ("Z", [])]
    if tag == "rect":
        x, y = num_attr(el, "x"), num_attr(el, "y")
        w, h = num_attr(el, "width"), num_attr(el, "height")
        if w <= 0 or h <= 0:
            return None
        rx, ry = el.get("rx"), el.get("ry")
        rx = num_attr(el, "rx") if rx is not None else None
        ry = num_attr(el, "ry") if ry is not None else None
        if rx is None and ry is None:
            rx = ry = 0.0
        elif rx is None:
            rx = ry
        elif ry is None:
            ry = rx
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        if rx <= 0 or ry <= 0:
            return [tok("M", x, y), tok("H", x + w), tok("V", y + h), tok("H", x), ("Z", [])]
        return [tok("M", x + rx, y), tok("H", x + w - rx), tok("A", rx, ry, 0, 0, 1, x + w, y + ry),
                tok("V", y + h - ry), tok("A", rx, ry, 0, 0, 1, x + w - rx, y + h),
                tok("H", x + rx), tok("A", rx, ry, 0, 0, 1, x, y + h - ry),
                tok("V", y + ry), tok("A", rx, ry, 0, 0, 1, x + rx, y), ("Z", [])]
    if tag == "line":
        return [tok("M", num_attr(el, "x1"), num_attr(el, "y1")),
                tok("L", num_attr(el, "x2"), num_attr(el, "y2"))]
    if tag in ("polyline", "polygon"):
        v = [float(x) for x in NUM_RE.findall(el.get("points", ""))]
        if len(v) % 2:
            warn("<%s> with odd number of coordinates; last one dropped" % tag)
            v = v[:-1]
        if len(v) < 4:
            return None
        t = [tok("M", v[0], v[1])] + [tok("L", v[k], v[k + 1]) for k in range(2, len(v), 2)]
        if tag == "polygon":
            t.append(("Z", []))
        return t
    return None


# --------------------------------------------------------------------------
# style handling
def local(tag):
    return tag.split("}", 1)[1] if "}" in tag else tag


INHERITED = {"fill", "fill-opacity", "fill-rule", "stroke", "stroke-width", "stroke-opacity",
             "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "color", "visibility",
             "stroke-dasharray", "stroke-dashoffset", "clip-rule", "paint-order"}
NON_INHERITED = {"opacity", "display", "transform"}
# Attributes that are harmless / meaningless for VectorDrawable output (ignored with no effect).
IGNORED_OK = {"id", "version", "x", "y", "width", "height", "viewBox", "baseProfile",
              "image-rendering", "shape-rendering", "text-rendering", "color-rendering",
              "preserveAspectRatio", "xml:space", "data-name", "enable-background",
              "color-scheme"}
GEOM_ATTRS = {"d", "cx", "cy", "r", "rx", "ry", "x1", "y1", "x2", "y2", "points"}
DEFAULTS = {"fill": "#000", "fill-opacity": "1", "fill-rule": "nonzero", "stroke": "none",
            "stroke-width": "1", "stroke-opacity": "1", "stroke-linecap": "butt",
            "stroke-linejoin": "miter", "stroke-miterlimit": "4", "color": "#000",
            "visibility": "visible", "clip-rule": "nonzero", "paint-order": "normal",
            "stroke-dasharray": "none", "stroke-dashoffset": "0"}


def element_props(el):
    """Presentation attributes + style declarations of one element (style has priority)."""
    props = {}
    tag = local(el.tag)
    for k, v in el.attrib.items():
        if k.startswith("{"):
            ns, ln = k[1:].split("}", 1)
            if ns == XLINK_NS and ln == "href":
                continue
            if ns == "http://www.w3.org/XML/1998/namespace":
                continue
            # editor namespaces (inkscape, sodipodi, ...) are metadata
            continue
        if k == "style":
            continue
        if k in INHERITED or k in NON_INHERITED:
            props[k] = v
        elif k in IGNORED_OK or (k in GEOM_ATTRS and tag in ("path", "circle", "ellipse", "rect",
                                                            "line", "polyline", "polygon")):
            pass
        elif k in ("clip-path", "mask", "filter", "marker-start", "marker-mid", "marker-end",
                   "vector-effect", "class", "mix-blend-mode"):
            warn("attribute %s=%r on <%s> is not supported by VectorDrawable conversion; IGNORED"
                 % (k, v, tag))
        else:
            warn("unknown attribute %s=%r on <%s> ignored" % (k, v, tag))
    style = el.get("style")
    if style:
        for decl in style.split(";"):
            if not decl.strip():
                continue
            if ":" not in decl:
                warn("malformed style declaration %r" % decl)
                continue
            k, v = [x.strip() for x in decl.split(":", 1)]
            v = re.sub(r"\s*!important\s*$", "", v)
            if k in INHERITED or k in NON_INHERITED:
                props[k] = v
            elif k == "color-scheme":
                pass  # only affects UA system colours; no effect on explicit colours
            elif k in IGNORED_OK:
                pass
            else:
                warn("unsupported style property %s:%s on <%s> ignored" % (k, v, tag))
    return props


# --------------------------------------------------------------------------
class Converter:
    def __init__(self, root):
        self.root = root
        self.gradients = {}
        for el in root.iter():
            if local(el.tag) in ("linearGradient", "radialGradient") and el.get("id"):
                self.gradients[el.get("id")] = el
        self.paths = []  # list of dicts
        self.n_shapes = 0
        self.baked = False  # True if any transform was baked into coordinates

    # ---- gradients
    def _grad_attr(self, el, name, seen=None):
        if el.get(name) is not None:
            return el.get(name)
        href = el.get("{%s}href" % XLINK_NS) or el.get("href")
        if href and href.startswith("#") and href[1:] in self.gradients:
            seen = seen or set()
            if href in seen:
                return None
            seen.add(href)
            return self._grad_attr(self.gradients[href[1:]], name, seen)
        return None

    def _grad_stops(self, el, seen=None):
        stops = [s for s in el if local(s.tag) == "stop"]
        if stops:
            return stops
        href = el.get("{%s}href" % XLINK_NS) or el.get("href")
        if href and href.startswith("#") and href[1:] in self.gradients:
            seen = seen or set()
            if href in seen:
                return []
            seen.add(href)
            return self._grad_stops(self.gradients[href[1:]], seen)
        return []

    def gradient(self, gid, ctm, opacity, bbox_fn):
        el = self.gradients.get(gid)
        if el is None:
            warn("reference to unknown paint server #%s; painted as none" % gid)
            return None
        kind = local(el.tag)
        for k in el.attrib:
            kk = local(k) if k.startswith("{") else k
            if kk not in ("id", "x1", "y1", "x2", "y2", "cx", "cy", "r", "fx", "fy", "fr",
                          "gradientUnits", "gradientTransform", "spreadMethod", "href"):
                warn("unknown gradient attribute %s on #%s ignored" % (k, gid))
        units = self._grad_attr(el, "gradientUnits") or "objectBoundingBox"
        gt = parse_transform(self._grad_attr(el, "gradientTransform") or "")
        spread = self._grad_attr(el, "spreadMethod") or "pad"
        tile = {"pad": "clamp", "reflect": "mirror", "repeat": "repeat"}.get(spread)
        if tile is None:
            warn("unknown spreadMethod %r -> clamp" % spread)
            tile = "clamp"
        m = ctm
        if units == "objectBoundingBox":
            x0, y0, x1, y1 = bbox_fn()
            warn("gradient #%s uses objectBoundingBox units; bbox computed from path "
                 "control points (exact only if extremes are on-curve points)" % gid)
            m = mmul(m, (x1 - x0, 0, 0, y1 - y0, x0, y0))
        m = mmul(m, gt)

        def frac(name, default):
            v = self._grad_attr(el, name)
            if v is None:
                v = default
            v = v.strip()
            if v.endswith("%"):
                return float(v[:-1]) / 100.0
            return float(v)

        items = []
        last = 0.0
        for s in self._grad_stops(el):
            off = s.get("offset", "0").strip()
            off = float(off[:-1]) / 100 if off.endswith("%") else float(off)
            off = max(last, min(1.0, max(0.0, off)))
            last = off
            col = s.get("stop-color", "#000")
            sop = float(s.get("stop-opacity", "1"))
            if s.get("style"):
                for decl in s.get("style").split(";"):
                    if ":" in decl:
                        k, v = [x.strip() for x in decl.split(":", 1)]
                        if k == "stop-color":
                            col = v
                        elif k == "stop-opacity":
                            sop = float(v)
            c = parse_color(col)
            if c is None or c[0] != "rgb":
                warn("unsupported stop-color %r in #%s -> black" % (col, gid))
                c = ("rgb", 0, 0, 0, 1.0)
            items.append((off, argb(c[1], c[2], c[3], c[4] * sop * opacity)))
        if not items:
            warn("gradient #%s has no stops; painted as none" % gid)
            return None
        g = {"tile": tile, "items": items}
        if kind == "linearGradient":
            x1, y1 = frac("x1", "0%"), frac("y1", "0%")
            x2, y2 = frac("x2", "100%"), frac("y2", "0%")
            # Exact mapping of a linear gradient under an affine map m:
            # t(p) = <m^-1 p - P1, D>/|D|^2 is affine in p; find S,E in output space
            # with t(p) = <p - S, E - S>/|E - S|^2.
            dx, dy = x2 - x1, y2 - y1
            dd = dx * dx + dy * dy
            a, b, c, d = m[:4]
            dt = a * d - b * c
            # inverse linear part
            ia, ib, ic, id_ = d / dt, -b / dt, -c / dt, a / dt
            # gradient vector gv = (m^-1)^T D / |D|^2
            gx = (ia * dx + ib * dy) / dd
            gy = (ic * dx + id_ * dy) / dd
            gg = gx * gx + gy * gy
            sx, sy = apply(m, x1, y1)
            g.update(type="linear", startX=sx, startY=sy, endX=sx + gx / gg, endY=sy + gy / gg)
        else:
            cx, cy, r = frac("cx", "50%"), frac("cy", "50%"), frac("r", "50%")
            fx, fy = self._grad_attr(el, "fx"), self._grad_attr(el, "fy")
            if (fx is not None and frac("fx", "0") != cx) or (fy is not None and frac("fy", "0") != cy):
                warn("radial gradient #%s focal point differs from centre; not supported, ignored" % gid)
            if not is_similarity(m):
                warn("radial gradient #%s under non-uniform transform; approximated as circle" % gid)
            pcx, pcy = apply(m, cx, cy)
            g.update(type="radial", centerX=pcx, centerY=pcy, gradientRadius=r * math.sqrt(abs(det(m))))
        return g

    # ---- tree walk
    def walk(self, el, inherited, ctm, opacity):
        tag = local(el.tag)
        if not el.tag.startswith("{%s}" % SVG_NS) and "}" in el.tag:
            return  # foreign (editor) namespace element: metadata
        if tag in ("metadata", "title", "desc"):
            return
        if tag in ("defs", "linearGradient", "radialGradient", "stop"):
            # gradients collected separately; check defs for other content
            if tag == "defs":
                for ch in el:
                    if local(ch.tag) not in ("linearGradient", "radialGradient"):
                        self.walk_defs_child(ch)
            return
        props = element_props(el)
        if props.get("display", "").strip() == "none":
            return
        cur = dict(inherited)
        for k, v in props.items():
            if k in INHERITED and v.strip() != "inherit":
                cur[k] = v
        m = ctm
        if "transform" in props:
            m = mmul(ctm, parse_transform(props["transform"]))
        op = opacity * float(props.get("opacity", "1"))
        if tag in ("svg", "g"):
            if tag == "svg" and el is not self.root:
                warn("nested <svg> treated as <g> (x/y/viewBox of nested svg ignored)")
            children = [c for c in el if local(c.tag) not in ("metadata", "title", "desc", "defs")]
            if "opacity" in props and float(props["opacity"]) < 1 and len(children) > 1:
                warn("group opacity on <%s> with %d children approximated by per-path alpha"
                     % (tag, len(children)))
            for ch in el:
                self.walk(ch, cur, m, op)
            return
        if tag in ("path", "circle", "ellipse", "rect", "line", "polyline", "polygon"):
            self.n_shapes += 1
            self.emit(el, tag, cur, m, op, props)
            return
        warn("element <%s> is not supported and was IGNORED" % tag)

    def walk_defs_child(self, el):
        warn("element <%s> inside <defs> is not supported and was IGNORED" % local(el.tag))

    def emit(self, el, tag, st, m, op, props):
        if st.get("visibility", "visible") in ("hidden", "collapse"):
            return
        toks = shape_tokens(el)
        if not toks:
            return
        if st.get("stroke-dasharray", "none").strip() not in ("none", ""):
            warn("stroke-dasharray %r not supported by VectorDrawable; drawn solid"
                 % st["stroke-dasharray"])
        if st.get("paint-order", "normal").strip() not in ("normal", "fill stroke", "fill"):
            warn("paint-order %r not supported; fill drawn before stroke" % st["paint-order"])
        if float(props.get("opacity", "1")) < 1 and st.get("stroke", "none") != "none" \
                and st.get("fill", "#000") != "none":
            warn("element opacity on a shape with both fill and stroke is approximated "
                 "by separate fill/stroke alpha")
        if is_identity(m):
            data = serialize_tokens(toks)
            absegs = path_to_absolute(toks)
        else:
            self.baked = True
            absegs = transform_abs(path_to_absolute(toks), m)
            data = serialize_abs(absegs)

        def bbox():
            xs, ys = [], []
            for C, v in path_to_absolute(toks):
                if C == "A":
                    xs.append(v[5]); ys.append(v[6])
                else:
                    xs += v[0::2]; ys += v[1::2]
            return min(xs), min(ys), max(xs), max(ys)

        p = {"pathData": data, "tag": tag}
        cur_color = st.get("color", "#000")
        # fill
        fill = "none" if tag == "line" else st.get("fill", "#000")
        fc = parse_color(fill, cur_color)
        if fc is None:
            warn("unsupported fill %r -> black" % fill)
            fc = ("rgb", 0, 0, 0, 1.0)
        fo = float(st.get("fill-opacity", "1")) * op
        if fc[0] == "rgb":
            p["fillColor"] = argb(fc[1], fc[2], fc[3], fc[4])
            if fo < 1:
                p["fillAlpha"] = fo
        elif fc[0] == "url":
            g = self.gradient(fc[1], m, 1.0, bbox)
            if g:
                p["fillGradient"] = g
                if fo < 1:
                    p["fillAlpha"] = fo
        if p.get("fillColor") or p.get("fillGradient"):
            if st.get("fill-rule", "nonzero").strip() == "evenodd":
                p["fillType"] = "evenOdd"
        # stroke
        sc = parse_color(st.get("stroke", "none"), cur_color)
        if sc is None:
            warn("unsupported stroke %r -> none" % st.get("stroke"))
            sc = ("none",)
        if sc[0] != "none":
            sw = num_attr_str(st.get("stroke-width", "1"))
            if not is_identity(m):
                a, b, c, d = m[:4]
                s1 = math.hypot(a, b)
                s2 = math.hypot(c, d)
                if abs(s1 - s2) > 1e-6 or abs(a * c + b * d) > 1e-6:
                    warn("stroke under non-uniform transform: width scaled by sqrt(|det|) "
                         "(VectorDrawable cannot draw anisotropic strokes)")
                sw *= math.sqrt(abs(det(m)))
            so = float(st.get("stroke-opacity", "1")) * op
            if sc[0] == "rgb":
                p["strokeColor"] = argb(sc[1], sc[2], sc[3], sc[4])
            else:
                g = self.gradient(sc[1], m, 1.0, bbox)
                if g:
                    p["strokeGradient"] = g
            if "strokeColor" in p or "strokeGradient" in p:
                if so < 1:
                    p["strokeAlpha"] = so
                p["strokeWidth"] = sw
                lc = st.get("stroke-linecap", "butt").strip()
                lj = st.get("stroke-linejoin", "miter").strip()
                if lc not in ("butt", "round", "square"):
                    warn("unknown stroke-linecap %r -> butt" % lc); lc = "butt"
                if lj not in ("miter", "round", "bevel"):
                    warn("stroke-linejoin %r not supported -> miter" % lj); lj = "miter"
                p["strokeLineCap"] = lc
                p["strokeLineJoin"] = lj
                p["strokeMiterLimit"] = float(st.get("stroke-miterlimit", "4"))
        if not any(k in p for k in ("fillColor", "fillGradient", "strokeColor", "strokeGradient")):
            warn("<%s> has neither fill nor stroke; emitted anyway (invisible)" % tag)
        self.paths.append(p)


def num_attr_str(v):
    m = re.fullmatch(r"\s*([-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?)(px)?\s*", v)
    if not m:
        warn("unsupported stroke-width %r -> 1" % v)
        return 1.0
    return float(m.group(1))


# --------------------------------------------------------------------------
def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace('"', "&quot;")


def gradient_xml(attr, g, ind):
    lines = ['%s<aapt:attr name="android:%s">' % (ind, attr)]
    if g["type"] == "linear":
        geo = 'android:type="linear" android:startX="%s" android:startY="%s" android:endX="%s" ' \
              'android:endY="%s"' % (fmt(g["startX"]), fmt(g["startY"]), fmt(g["endX"]), fmt(g["endY"]))
    else:
        geo = 'android:type="radial" android:centerX="%s" android:centerY="%s" ' \
              'android:gradientRadius="%s"' % (fmt(g["centerX"]), fmt(g["centerY"]), fmt(g["gradientRadius"]))
    lines.append('%s    <gradient %s android:tileMode="%s">' % (ind, geo, g["tile"]))
    for off, col in g["items"]:
        lines.append('%s        <item android:offset="%s" android:color="%s"/>' % (ind, fmt(off), col))
    lines.append("%s    </gradient>" % ind)
    lines.append("%s</aapt:attr>" % ind)
    return lines


def convert(svg_path, out_path, size_dp=45.0, comment_lines=()):
    global WARNINGS
    WARNINGS = []
    tree = ET.parse(svg_path)
    root = tree.getroot()
    if local(root.tag) != "svg":
        raise ValueError("root element is not <svg>")
    vb = root.get("viewBox")
    if vb:
        vx, vy, vw, vh = [float(x) for x in re.split(r"[\s,]+", vb.strip())]
    else:
        vx, vy = 0.0, 0.0
        vw, vh = num_attr(root, "width", 0.0), num_attr(root, "height", 0.0)
        if not vw or not vh:
            raise ValueError("no viewBox and no usable width/height")
    par = root.get("preserveAspectRatio")
    if par and par.strip() != "xMidYMid meet" and vb:
        warn("preserveAspectRatio=%r ignored (VectorDrawable maps viewport to full size)" % par)
    conv = Converter(root)
    ctm = (1.0, 0.0, 0.0, 1.0, -vx, -vy)
    conv.walk(root, dict(DEFAULTS), ctm, 1.0)

    comment_lines = [c.replace("{GEOMETRY}", "transforms baked into path coordinates"
                               if conv.baked else "path geometry copied unchanged")
                     for c in comment_lines]
    w_dp = size_dp
    h_dp = size_dp * vh / vw
    out = []
    for c in comment_lines:
        out.append("<!-- %s -->" % c.replace("--", "- -"))
    uses_aapt = any("fillGradient" in p or "strokeGradient" in p for p in conv.paths)
    ns = 'xmlns:android="%s"' % ANDROID_NS
    if uses_aapt:
        ns += '\n    xmlns:aapt="%s"' % AAPT_NS
    out.append("<vector %s" % ns)
    out.append('    android:width="%sdp"' % fmt(w_dp))
    out.append('    android:height="%sdp"' % fmt(h_dp))
    out.append('    android:viewportWidth="%s"' % fmt(vw))
    out.append('    android:viewportHeight="%s">' % fmt(vh))
    for p in conv.paths:
        attrs = ['android:pathData="%s"' % esc(p["pathData"])]
        if "fillColor" in p:
            attrs.append('android:fillColor="%s"' % p["fillColor"])
        if "fillAlpha" in p:
            attrs.append('android:fillAlpha="%s"' % fmt(p["fillAlpha"]))
        if "fillType" in p:
            attrs.append('android:fillType="%s"' % p["fillType"])
        if "strokeColor" in p:
            attrs.append('android:strokeColor="%s"' % p["strokeColor"])
        if "strokeWidth" in p:
            attrs.append('android:strokeWidth="%s"' % fmt(p["strokeWidth"]))
            if "strokeAlpha" in p:
                attrs.append('android:strokeAlpha="%s"' % fmt(p["strokeAlpha"]))
            attrs.append('android:strokeLineCap="%s"' % p["strokeLineCap"])
            attrs.append('android:strokeLineJoin="%s"' % p["strokeLineJoin"])
            attrs.append('android:strokeMiterLimit="%s"' % fmt(p["strokeMiterLimit"]))
        grads = [("fillColor", p["fillGradient"])] if "fillGradient" in p else []
        if "strokeGradient" in p:
            grads.append(("strokeColor", p["strokeGradient"]))
        head = "    <path\n" + "\n".join("        " + a for a in attrs)
        if grads:
            out.append(head + ">")
            for attr, g in grads:
                out += gradient_xml(attr, g, "        ")
            out.append("    </path>")
        else:
            out.append(head + " />")
    out.append("</vector>")
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(out) + "\n")
    return conv, list(WARNINGS)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("input", nargs="?")
    ap.add_argument("output", nargs="?")
    ap.add_argument("--batch", nargs=2, metavar=("IN_DIR", "OUT_DIR"))
    ap.add_argument("--set")
    ap.add_argument("--author")
    ap.add_argument("--license")
    ap.add_argument("--source-base", help="URL of the directory the SVGs came from (incl. commit)")
    ap.add_argument("--size-dp", type=float, default=45.0)
    ap.add_argument("--comment", action="append", default=[])
    a = ap.parse_args()
    total_warn = 0
    if a.batch:
        import os
        in_dir, out_dir = a.batch
        for name in PIECES:
            src = os.path.join(in_dir, name + ".svg")
            dst = os.path.join(out_dir, "piece_%s_%s.xml" % (a.set, name.lower()))
            comments = [
                "Chess piece '%s' from the '%s' set." % (name, a.set),
                "Author: %s. Licence: %s." % (a.author, a.license),
                "Source: %s/%s.svg" % (a.source_base.rstrip("/"), name),
                "Converted to VectorDrawable with third_party/pieces/tools/svg2vd.py "
                "(metadata stripped, {GEOMETRY}). See third_party/pieces/%s/LICENSE.txt." % a.set,
            ] + a.comment
            print("== %s -> %s" % (src, dst), file=sys.stderr)
            conv, w = convert(src, dst, a.size_dp, comments)
            print("%s: %d shape elements -> %d paths, %d warnings"
                  % (name, conv.n_shapes, len(conv.paths), len(w)))
            total_warn += len(w)
    else:
        if not a.input or not a.output:
            ap.error("need INPUT and OUTPUT or --batch")
        conv, w = convert(a.input, a.output, a.size_dp, a.comment)
        print("%d shape elements -> %d paths, %d warnings" % (conv.n_shapes, len(conv.paths), len(w)))
        total_warn += len(w)
    print("total warnings: %d" % total_warn)


if __name__ == "__main__":
    main()
