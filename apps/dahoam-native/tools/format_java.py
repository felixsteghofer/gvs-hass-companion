#!/usr/bin/env python3
"""Whitespace-only Java reformatter: one statement per line, block indentation.

Only whitespace between tokens is changed, so compiled bytecode (minus line
numbers) must stay identical. Verified separately with javap.
"""
import re
import sys

WORD = re.compile(r"[A-Za-z0-9_$]+")
INDENT = "    "


def tokenize(src):
    toks = []
    i, n = 0, len(src)
    ws_start = 0
    while i < n:
        c = src[i]
        if c in " \t\r\n\f":
            i += 1
            continue
        ws = src[ws_start:i]
        if src.startswith("//", i):
            j = src.find("\n", i)
            j = n if j < 0 else j
            toks.append(("lc", src[i:j].rstrip(), ws))
            i = j
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2)
            if j < 0:
                raise ValueError("unterminated comment")
            toks.append(("bc", src[i:j + 2], ws))
            i = j + 2
        elif c in "\"'":
            j = i + 1
            while True:
                if src[j] == "\\":
                    j += 2
                    continue
                if src[j] == c:
                    break
                if src[j] == "\n":
                    raise ValueError("newline in literal")
                j += 1
            toks.append(("lit", src[i:j + 1], ws))
            i = j + 1
        else:
            m = WORD.match(src, i)
            if m:
                toks.append(("w", m.group(0), ws))
                i = m.end()
            else:
                toks.append(("p", c, ws))
                i += 1
        ws_start = i
    return toks


class Frame:
    def __init__(self, kind, parent=None):
        self.kind = kind  # block, class, switch, do, init, paren
        self.parent = parent
        self.label = False  # inside switch: current line follows a case label


def fmt(src):
    toks = tokenize(src)
    out = []
    line = []
    stack = []
    stmt = []  # significant tokens since the last statement boundary
    state = {"blank": False, "cont": False}

    def depth():
        d = 0
        for f in stack:
            if f.kind in ("block", "class", "switch", "do"):
                d += 1
        return d

    def top():
        return stack[-1] if stack else None

    def in_paren():
        return bool(stack) and stack[-1].kind in ("paren", "init")

    def flush(extra=0):
        text = "".join(line).strip()
        if text:
            d = depth() + extra
            t = top()
            if t and t.kind == "switch" and not re.match(r"(case\b|default\s*:)", text):
                d += 1
            if state["cont"]:
                d += 2
            out.append(INDENT * d + text)
        line.clear()
        state["cont"] = False

    def newline(extra=0):
        if line:
            flush(extra)

    def blank():
        if out and out[-1] != "" and not out[-1].rstrip().endswith("{"):
            out.append("")

    def peek(k):
        return toks[k] if k < len(toks) else None

    def trailing_comment(k):
        nxt = peek(k + 1)
        if nxt and nxt[0] == "lc" and "\n" not in nxt[2]:
            line.append(" " + nxt[1])
            return k + 1
        return k

    KW = ("if", "for", "while", "catch", "switch", "synchronized", "try")

    def sep(ws, cur=None):
        if not line:
            state.pop("force_space", None)
            return ""
        if state.pop("force_space", False):
            return " "
        if ws:
            return " "
        last = state.get("last")
        if last and cur:
            lk, lt = last
            ck, ct = cur
            if lt == ",":
                return " "
            if lk == "w" and lt in KW and ct == "(":
                return " "
            if lt == ")" and (ck == "w" or ct == "{"):
                return " "
            if ct == "{" and lk == "w" and lt not in ("new",):
                return " "
        return ""

    def after_close(k):
        """k is the index of the closing brace that was just placed on the line."""
        closed = state.pop("closed", None)
        stmt.clear()
        nxt = peek(k + 1)
        if nxt and nxt[0] == "lc" and "\n" not in nxt[2]:
            k = trailing_comment(k)
            newline()
            return k + 1
        if nxt and nxt[0] == "p" and nxt[1] in ").,;]":
            return k + 1
        if nxt and nxt[0] == "w" and (nxt[1] in ("else", "catch", "finally") or (nxt[1] == "while" and closed is not None and closed.kind == "do")):
            state["force_space"] = True
            return k + 1
        newline()
        t = top()
        if closed is not None and closed.kind in ("block", "class") and t is not None and t.kind == "class" and nxt and not (nxt[0] == "p" and nxt[1] == "}"):
            out.append("")
        return k + 1

    prev = None  # previous significant token text
    k = 0
    while k < len(toks):
        kind, text, ws = toks[k]
        nl_before = ws.count("\n")
        # Preserve author line breaks (and at most one blank line).
        if nl_before and line:
            if in_paren():
                flush()
                state["cont"] = True
            else:
                flush()
        if nl_before >= 2 and not line:
            blank()
        if kind == "lc":
            line.append(sep(ws or " ") + text)
            flush()
            k += 1
            continue
        if kind == "bc":
            lines = text.split("\n")
            if len(lines) == 1:
                line.append(sep(ws) + text)
            else:
                newline()
                d = INDENT * (depth() + (1 if top() and top().kind == "switch" else 0))
                out.append(d + lines[0].strip())
                for rest in lines[1:]:
                    r = rest.strip()
                    out.append(d + (" " + r if r.startswith("*") else r))
            k += 1
            continue

        if kind == "p" and text == "{":
            nxt = peek(k + 1)
            if nxt and nxt[0] == "p" and nxt[1] == "}":
                line.append(sep(ws, ("p", "{")) + "{}")
                state["last"] = ("p", "}")
                state["closed"] = Frame("init" if prev in ("]", "=", ",", "(") else "block", top())
                k = after_close(k + 1)
                prev = "}"
                continue
            t = top()
            if prev in ("]", "=", ",", "(") or (prev == "{" and t and t.kind == "init") or (t and t.kind == "init"):
                stack.append(Frame("init", t))
                line.append(sep(ws) + "{")
                state["last"] = ("p", "{")
                prev = "{"
                k += 1
                continue
            words = [s for s in stmt]
            if any(w in ("class", "interface", "enum") and (i == 0 or words[i - 1] != ".") for i, w in enumerate(words)) and "new" not in words:
                fk = "class"
            elif state.get("switch_pending"):
                fk = "switch"
            elif prev == "do":
                fk = "do"
            else:
                fk = "block"
            state["switch_pending"] = False
            line.append(sep(ws, ("p", "{")) + "{")
            state["last"] = ("p", "{")
            k = trailing_comment(k)
            newline()
            stack.append(Frame(fk, t))
            stmt.clear()
            prev = "{"
            k += 1
            continue

        if kind == "p" and text == "}":
            t = top()
            if t and t.kind == "init":
                stack.pop()
                line.append(sep(ws) + "}")
                state["last"] = ("p", "}")
                prev = "}"
                k += 1
                continue
            newline()
            closed = stack.pop() if stack else None
            line.append("}")
            state["last"] = ("p", "}")
            state["closed"] = closed
            k = after_close(k)
            prev = "}"
            continue

        if kind == "p" and text in "([":
            stack.append(Frame("paren", top()))
        elif kind == "p" and text in ")]":
            if stack and stack[-1].kind == "paren":
                stack.pop()
            if text == ")" and state.get("switch_paren") is not None and len([f for f in stack if f.kind == "paren"]) == state["switch_paren"]:
                state["switch_pending"] = True
                state["switch_paren"] = None
        if kind == "w" and text == "switch" and prev != ".":
            state["switch_paren"] = len([f for f in stack if f.kind == "paren"])

        line.append(sep(ws, (kind, text)) + text)
        state["last"] = (kind, text)
        stmt.append(text)

        if kind == "p" and text == ";" and not in_paren():
            k = trailing_comment(k)
            newline()
            stmt.clear()
        elif kind == "p" and text == ":" and top() and top().kind == "switch" and stmt and stmt[0] in ("case", "default"):
            k = trailing_comment(k)
            newline()
            stmt.clear()
        prev = text
        k += 1

    newline()
    # Strip trailing blank lines.
    while out and out[-1] == "":
        out.pop()
    return "\n".join(out) + "\n"


def main():
    for path in sys.argv[1:]:
        src = open(path, encoding="utf-8").read()
        open(path, "w", encoding="utf-8").write(fmt(src))


if __name__ == "__main__":
    main()
