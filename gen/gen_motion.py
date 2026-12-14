#!/usr/bin/env python3
"""Generates the CBMotion mod's locomotion program from the EMF pack's source (scripts/cbmotion/build.py).

build.py's animations() is an ordered list of `target = expression` lines in EMF's expression language, evaluated once
per frame per player. This translates them to Java, so the mod and the resource pack move exactly alike and there is
one place to tune. Output (package com.createbuilders.cbmotion.client.motion.gen):
  MotionProgram.java  run(MotionVars s, PartPose p, MotionInputs in): the lines in order, split into chunks
  MotionVars.java     every var.* (persistent per player, start at 0 like EMF's)
  PartPose.java       every model-part attribute read or written (tx..rz, sx..sz, visible)
  MotionInputs.java   every EMF built-in the lines read (filled by the mod from the entity each frame)

usage: gen_motion.py [--src scripts/cbmotion] [--out src/main/java/.../gen] [--list-inputs]
EMF semantics kept: numbers are float in EMF and double here; if(c1, v1, c2, v2, ..., else) picks the first true
condition; min/max take any number of arguments; booleans used as numbers are 1/0; a part attribute read before this
frame's assignment is the value vanilla's setupAnim left there.
"""
import os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
MDK = os.path.dirname(HERE)
SRC = os.path.normpath(os.path.join(MDK, "..", "..", "cbmotion"))
OUT = os.path.join(MDK, "src", "main", "java", "com", "createbuilders", "cbmotion", "client", "motion", "gen")
PKG = "com.createbuilders.cbmotion.client.motion.gen"
CHUNK = 60   # statements per method: keeps every method far below the JVM's 64 KB bytecode limit

PART_ATTRS = {"tx", "ty", "tz", "rx", "ry", "rz", "sx", "sy", "sz", "visible"}

# ---------------------------------------------------------------- lexer + Pratt parser
TOK = re.compile(r"\s*(?:(\d+\.\d*|\.\d+|\d+)(?:[eE][-+]?\d+)?|([A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*)?)|(&&|\|\||<=|>=|==|!=|[-+*/%(),<>!]))")


def lex(s):
    out, i = [], 0
    s = s.strip()
    while i < len(s):
        m = TOK.match(s, i)
        if not m or m.end() == i:
            raise SyntaxError(f"bad token at {i}: {s[i:i + 30]!r}")
        whole = m.group(0).strip()
        if m.group(1) is not None:
            out.append(("num", whole))
        elif m.group(2) is not None:
            out.append(("id", whole))
        else:
            out.append(("op", whole))
        i = m.end()
    out.append(("end", ""))
    return out


BIN = {"||": 1, "&&": 2, "==": 3, "!=": 3, "<": 4, ">": 4, "<=": 4, ">=": 4, "+": 5, "-": 5, "*": 6, "/": 6, "%": 6}


class Parser:
    def __init__(self, s):
        self.t, self.i, self.src = lex(s), 0, s

    def peek(self):
        return self.t[self.i]

    def take(self, kind=None, val=None):
        k, v = self.t[self.i]
        if (kind and k != kind) or (val is not None and v != val):
            raise SyntaxError(f"expected {kind} {val!r}, got {k} {v!r} in {self.src[:120]!r}")
        self.i += 1
        return k, v

    def expr(self, rbp=0):
        left = self.unary()
        while True:
            k, v = self.peek()
            if k != "op" or v not in BIN or BIN[v] <= rbp:
                return left
            self.take()
            left = ("bin", v, left, self.expr(BIN[v]))

    def unary(self):
        k, v = self.peek()
        if k == "op" and v in ("-", "+", "!"):
            self.take()
            return ("un", v, self.unary())
        return self.atom()

    def atom(self):
        k, v = self.take()
        if k == "num":
            return ("num", v)
        if k == "op" and v == "(":
            e = self.expr()
            self.take("op", ")")
            return e
        if k == "id":
            if self.peek() == ("op", "("):
                self.take()
                args = []
                if self.peek() != ("op", ")"):
                    while True:
                        args.append(self.expr())
                        if self.peek() == ("op", ","):
                            self.take()
                            continue
                        break
                self.take("op", ")")
                return ("call", v, args)
            return ("id", v)
        raise SyntaxError(f"unexpected {k} {v!r} in {self.src[:120]!r}")


def parse(s):
    p = Parser(s)
    e = p.expr()
    p.take("end")
    return e


# ---------------------------------------------------------------- Java emitter (typed: 'd' double, 'b' boolean)
class Ctx:
    def __init__(self, parts):
        self.vars, self.parts, self.inputs = set(), parts, {}

    def ident(self, name):
        if name in ("true", "false"):
            return name, "b"
        if name.startswith("var."):
            v = name[4:]
            self.vars.add(v)
            return f"s.{jname(v)}", "d"
        if "." in name:
            part, attr = name.split(".", 1)
            if attr not in PART_ATTRS:
                raise NameError(f"unknown part attribute {name}")
            self.parts.setdefault(part, set()).add(attr)
            return f"p.{part}_{attr}", "b" if attr == "visible" else "d"
        typ = "b" if name.startswith("is_") else "d"
        self.inputs[name] = typ
        return f"in.{name}", typ


JAVA_KW = {"do", "if", "in", "int", "for", "new", "try", "case", "char", "else", "enum", "goto", "long", "this", "void",
           "byte", "true", "null", "break", "catch", "class", "const", "final", "float", "short", "super", "throw",
           "while", "double", "import", "native", "public", "return", "static", "switch", "throws", "boolean", "default",
           "extends", "finally", "package", "private", "abstract", "continue", "strictfp", "volatile", "interface",
           "protected", "transient", "implements", "instanceof", "synchronized", "assert", "var", "record", "yield"}


def jname(v):
    return v + "_" if v in JAVA_KW else v


def D(code, t):
    return f"({code} ? 1.0 : 0.0)" if t == "b" else code


def B(code, t):
    return code if t == "b" else f"({code} != 0.0)"


FN1 = {"sin": "Math.sin", "cos": "Math.cos", "tan": "Math.tan", "asin": "Math.asin", "acos": "Math.acos",
       "atan": "Math.atan", "sqrt": "Math.sqrt", "abs": "Math.abs", "exp": "Math.exp", "floor": "Math.floor",
       "ceil": "Math.ceil", "signum": "Math.signum", "log": "Math.log", "round": "Math.rint",
       "torad": "Math.toRadians", "todeg": "Math.toDegrees", "frac": "M.frac"}


def emit(e, c):
    kind = e[0]
    if kind == "num":
        v = e[1]
        return (v if ("." in v or "e" in v.lower()) else v + ".0"), "d"
    if kind == "id":
        return c.ident(e[1])
    if kind == "un":
        code, t = emit(e[2], c)
        if e[1] == "!":
            return f"(!{B(code, t)})", "b"
        return f"({e[1]}{D(code, t)})", "d"
    if kind == "bin":
        op = e[1]
        (a, ta), (b, tb) = emit(e[2], c), emit(e[3], c)
        if op in ("&&", "||"):
            return f"({B(a, ta)} {op} {B(b, tb)})", "b"
        if op in ("==", "!="):
            if ta == tb == "b":
                return f"({a} {op} {b})", "b"
            return f"({D(a, ta)} {op} {D(b, tb)})", "b"
        if op in ("<", ">", "<=", ">="):
            return f"({D(a, ta)} {op} {D(b, tb)})", "b"
        return f"({D(a, ta)} {op} {D(b, tb)})", "d"
    if kind == "call":
        fn, args = e[1], [emit(a, c) for a in e[2]]
        if fn == "if":
            if len(args) < 3 or len(args) % 2 == 0:
                raise SyntaxError(f"if() needs an odd number >= 3 of arguments, got {len(args)}")
            allb = all(t == "b" for _, t in args[1::2]) and args[-1][1] == "b"
            conv = (lambda x: B(*x)) if allb else (lambda x: D(*x))
            out = conv(args[-1])
            for i in range(len(args) - 3, -1, -2):
                out = f"({B(*args[i])} ? {conv(args[i + 1])} : {out})"
            return out, "b" if allb else "d"
        ds = [D(*a) for a in args]
        if fn in FN1:
            assert len(ds) == 1, fn
            return f"{FN1[fn]}({ds[0]})", "d"
        if fn in ("min", "max"):
            out = ds[0]
            for x in ds[1:]:
                out = f"Math.{fn}({out}, {x})"
            return out, "d"
        if fn == "pow":
            return f"Math.pow({ds[0]}, {ds[1]})", "d"
        if fn == "atan2":
            return f"Math.atan2({ds[0]}, {ds[1]})", "d"
        if fn == "clamp":
            return f"M.clamp({ds[0]}, {ds[1]}, {ds[2]})", "d"
        if fn == "fmod":
            return f"M.fmod({ds[0]}, {ds[1]})", "d"
        if fn == "print":
            return "0.0", "d"
        raise NameError(f"unknown function {fn}")
    raise ValueError(kind)


def main():
    args = sys.argv[1:]
    src = args[args.index("--src") + 1] if "--src" in args else SRC
    out = args[args.index("--out") + 1] if "--out" in args else OUT
    sys.path.insert(0, src)
    saved = sys.argv
    sys.argv = [os.path.join(src, "build.py")]   # build.py reads its flags at import: default (no --debug) build
    import build
    sys.argv = saved
    lines = build.animations()[0]
    parts = {}
    c = Ctx(parts)
    stmts = []
    for target, expr in lines.items():
        code, t = emit(parse(str(expr)), c)
        tcode, tt = c.ident(target)
        stmts.append(f"{tcode} = {B(code, t) if tt == 'b' else D(code, t)};")
    if "--list-inputs" in args:
        for k, t in sorted(c.inputs.items()):
            print(t, k)
        return
    os.makedirs(out, exist_ok=True)
    hdr = (f"// GENERATED by scripts/cbmotion-mod/mdk/gen/gen_motion.py from scripts/cbmotion/build.py: do not edit.\n"
           f"package {PKG};\n\n")
    chunks = [stmts[i:i + CHUNK] for i in range(0, len(stmts), CHUNK)]
    body = [hdr, "/** CBMotion locomotion: build.py's EMF animation lines, in order. */\n",
            "@SuppressWarnings(\"all\")\npublic final class MotionProgram {\n    private MotionProgram() {}\n\n",
            "    public static void run(MotionVars s, PartPose p, MotionInputs in) {\n"]
    body += [f"        c{i}(s, p, in);\n" for i in range(len(chunks))]
    body.append("    }\n")
    for i, ch in enumerate(chunks):
        body.append(f"\n    private static void c{i}(MotionVars s, PartPose p, MotionInputs in) {{\n")
        body += [f"        {st}\n" for st in ch]
        body.append("    }\n")
    body.append(f"\n    public static final int LINES = {len(stmts)};\n}}\n")
    files = {"MotionProgram.java": "".join(body)}
    files["MotionVars.java"] = (hdr + "/** Per-player state (EMF var.*): every value starts at 0. */\n@SuppressWarnings(\"all\")\n"
                                "public final class MotionVars {\n"
                                + "".join(f"    public double {jname(v)};\n" for v in sorted(c.vars)) + "}\n")
    pf = []
    for part in sorted(parts):
        for attr in sorted(parts[part]):
            pf.append(f"    public boolean {part}_{attr} = true;\n" if attr == "visible" else f"    public double {part}_{attr};\n")
    nums = [f"{part}_{attr}" for part in sorted(parts) for attr in sorted(parts[part]) if attr != "visible"]
    bools = [f"{part}_{attr}" for part in sorted(parts) for attr in sorted(parts[part]) if attr == "visible"]
    helpers = ("\n    /** copy every attribute of o */\n    public void copyFrom(PartPose o) {\n"
               + "".join(f"        {n} = o.{n};\n" for n in nums + bools) + "    }\n"
               "\n    /** move every number toward o by w (0 = keep, 1 = o); booleans switch to o's past halfway */\n"
               "    public void lerpTo(PartPose o, double w) {\n"
               + "".join(f"        {n} += (o.{n} - {n}) * w;\n" for n in nums)
               + "        if (w >= 0.5) {\n" + "".join(f"            {n} = o.{n};\n" for n in bools) + "        }\n    }\n")
    files["PartPose.java"] = (hdr + "/** Model-part attributes the program reads or writes (vanilla part x/y/z = tx/ty/tz). */\n"
                              "@SuppressWarnings(\"all\")\npublic final class PartPose {\n" + "".join(pf) + helpers + "}\n")
    files["MotionInputs.java"] = (hdr + "/** EMF built-ins the program reads; MotionInputsFiller sets them each frame. */\n"
                                  "@SuppressWarnings(\"all\")\npublic final class MotionInputs {\n"
                                  + "".join(f"    public {'boolean' if t == 'b' else 'double'} {k};\n" for k, t in sorted(c.inputs.items()))
                                  + "}\n")
    files["M.java"] = (hdr + "/** EMF helper functions. */\npublic final class M {\n    private M() {}\n"
                       "    public static double clamp(double x, double lo, double hi) { return x < lo ? lo : (x > hi ? hi : x); }\n"
                       "    public static double frac(double x) { return x - Math.floor(x); }\n"
                       "    /** EMF fmod: whole-number remainder (kept for parity; build.py never calls it). */\n"
                       "    public static double fmod(double a, double b) { return (double) ((long) a % (long) b); }\n}\n")
    for name, text in files.items():
        p = os.path.join(out, name)
        with open(p + ".tmp", "w") as f:
            f.write(text)
        os.replace(p + ".tmp", p)
    print(f"{len(stmts)} lines, {len(c.vars)} vars, {sum(len(v) for v in parts.values())} part attrs in {len(parts)} parts,"
          f" {len(c.inputs)} inputs, {len(chunks)} chunks -> {out}")


if __name__ == "__main__":
    main()
