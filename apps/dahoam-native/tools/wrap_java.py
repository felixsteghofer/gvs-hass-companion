#!/usr/bin/env python3
"""Wrap long Java lines by inserting line breaks between tokens only (bytecode-neutral)."""
import sys
from format_java import tokenize

MAX = 140
CONT = " " * 8


def candidates(text):
    """(offset, depth) positions where a newline may be inserted before the token."""
    toks = tokenize(text)
    pos, depth, out = 0, 0, []
    prev = None
    ternary = {}  # depth -> open '?' count
    for kind, tok, ws in toks:
        pos += len(ws)
        if kind == "p" and tok in "([{":
            depth += 1
        if kind == "p" and tok in ")]}":
            depth -= 1
        if prev is not None and pos > 0:
            pk, pt = prev
            # break after a comma, or before && || ? : and before a method-chain dot
            if pk == "p" and pt == ",":
                out.append((pos, depth, 1))
            elif kind == "p" and tok in ("&", "|") and text[pos:pos + 2] in ("&&", "||") and not (pk == "p" and pt in ("&", "|")):
                out.append((pos, depth, 0))
            elif kind == "p" and tok == "?" and pk != "p":
                out.append((pos, depth, 0))
                ternary[depth] = ternary.get(depth, 0) + 1
            elif kind == "p" and tok == ":" and ternary.get(depth) and text[pos + 1:pos + 2] != ":" and not (pk == "p" and pt == ":"):
                out.append((pos, depth, 0))
                ternary[depth] -= 1
            elif kind == "p" and tok == "." and pk == "p" and pt == ")":
                out.append((pos, depth, 2))
        pos += len(tok)
        prev = (kind, tok)
    return out


def wrap(line):
    if len(line) <= MAX or "//" in line or "/*" in line or line.lstrip().startswith("*"):
        return [line]
    indent = line[:len(line) - len(line.lstrip())]
    text = line.strip()
    out = []
    first = True
    while True:
        prefix = indent if first else indent + CONT
        if len(prefix) + len(text) <= MAX:
            out.append(prefix + text)
            return out
        try:
            cands = [c for c in candidates(text) if c[0] > 8]
        except Exception:
            out.append(prefix + text)
            return out
        fitting = [c for c in cands if len(prefix) + c[0] <= MAX]
        if fitting:
            low = min(c[1] for c in fitting)
            pick = max(c[0] for c in fitting if c[1] == low)
        elif cands:
            pick = min(c[0] for c in cands)
        else:
            out.append(prefix + text)
            return out
        out.append(prefix + text[:pick].rstrip())
        text = text[pick:].lstrip()
        first = False


def main():
    for path in sys.argv[1:]:
        lines = open(path, encoding="utf-8").read().split("\n")
        res = []
        for l in lines:
            res.extend(wrap(l))
        open(path, "w", encoding="utf-8").write("\n".join(res))


if __name__ == "__main__":
    main()
