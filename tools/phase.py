#!/usr/bin/env python3
"""Phase board for docs/phases/P*.md: picks, claims, closes and audits phases so no agent has to read every file.

  python3 tools/phase.py list                 one line per open phase
  python3 tools/phase.py next [--agent X]     the phase to run now (X: claude (default) or antigravity)
  python3 tools/phase.py set P07 CLAIMED      also: TODO, PARTIAL, DONE (CLAIMED stamps the UTC time)
  python3 tools/phase.py lint                 plan problems: weak specs, wrong model, overlaps, rework
  python3 tools/phase.py archive              move DONE phases to docs/phases/archive/

Exit codes: 0 ok, 1 nothing ready or lint found problems, 2 usage error. Standard library only.
"""
import argparse, collections, datetime as dt, pathlib, re, sys

FIELDS = ("Status", "Needs", "Touches", "Model", "Chain", "Deploy")
STALE_H = 3          # a claim older than this was abandoned
REWORK = 3           # this many phases on one file means its target was never locked


def load(root):
    out = []
    for f in sorted((root / "docs/phases").glob("P*.md"), key=lambda p: [int(x) for x in re.findall(r"\d+", p.name)[:1]] or [0]):
        text = f.read_text(encoding="utf-8")
        d = {k: "" for k in FIELDS}
        for k in FIELDS:
            m = re.search(rf"^{k}:[ \t]*(.*)$", text, re.M)
            if m:
                d[k] = m.group(1).split(" # ")[0].strip()
        m = re.search(r"^# (.+)$", text, re.M)
        pid = re.match(r"P\d+[a-z]?", f.name).group(0)
        d.update(id=pid, file=f, text=text, title=re.sub(rf"^{pid}\s*[·:-]*\s*", "", m.group(1)) if m else f.stem)
        d["state"] = (d["Status"].split() or ["TODO"])[0].upper()
        d["needs"] = re.findall(r"P\d+[a-z]?", d["Needs"])
        # split on commas outside parentheses, then drop the "(...)" notes
        d["touches"] = [t for t in (re.sub(r"\(.*?\)", "", x).strip().strip("`") for x in re.split(r",(?![^(]*\))", d["Touches"])) if re.search(r"[/.*]", t)]
        out.append(d)
    return out


def prefix(glob):
    return re.split(r"[*?{\[]", glob)[0]


def overlap(a, b):
    for x in a["touches"]:
        for y in b["touches"]:
            p, q = prefix(x), prefix(y)
            if p.startswith(q) or q.startswith(p):
                return x if len(x) >= len(y) else y
    return None


def stale(p):
    m = re.search(r"(\d{4}-\d\d-\d\d)[T ](\d\d:\d\d)", p["Status"])
    if not m:
        return False
    t = dt.datetime.fromisoformat(f"{m[1]}T{m[2]}").replace(tzinfo=dt.timezone.utc)
    return dt.datetime.now(dt.timezone.utc) - t > dt.timedelta(hours=STALE_H)


def agent_of(p):
    return "antigravity" if re.search(r"antigravity|gemini", p["Model"], re.I) else "claude"


def ready(ps, agent):
    state = {p["id"]: p["state"] for p in ps}
    busy = [p for p in ps if p["state"] == "CLAIMED" and not stale(p)]
    ok = []
    for p in ps:
        if p["state"] == "DONE" or p in busy or (agent and agent_of(p) != agent):
            continue
        if any(state.get(n, "DONE") != "DONE" for n in p["needs"]):      # a missing file is archived, so done
            continue
        if any(overlap(p, b) for b in busy):
            continue
        ok.append(p)
    rank = {"PARTIAL": 0, "CLAIMED": 1}
    return sorted(ok, key=lambda p: rank.get(p["state"], 2))             # stable: keeps number order


def line(p):
    return f"{p['id']} · {p['state']} · {p['title']} · {p['Model'].split(' — ')[0]}"


def lint(ps):
    todo = [p for p in ps if p["state"] != "DONE"]
    bad = []
    if len(todo) > 5:
        bad.append(f"{len(todo)} open phases: merge neighbours that share a model and files")
    for p in todo:
        w = lambda s: bad.append(f"{p['id']}: {s}")
        if not p["touches"]: w("no Touches")
        if "—" not in p["Model"]: w("Model line has no reason after —")
        if re.search(r"sonnet.*\b(high|xhigh|max)\b", p["Model"].split(" — ")[0], re.I):
            w("Sonnet above medium costs as much as Opus · low and scores lower: use Opus · low or medium")
        if re.search(r"\bmax\b|ultracode", p["Model"].split(" — ")[0], re.I): w("max effort: not worth it")
        done = re.search(r"^## Done when\s*\n(.*?)(?=^## |\Z)", p["text"], re.M | re.S)
        if not done or "- [" not in done[1]: w("no checkable 'Done when' items")
        elif re.search(r"by eye|looks? (good|nice|right)|visually", done[1], re.I): w("'Done when' relies on looking: name the check or the reference image")
        for n in p["needs"]:
            if n == p["id"]: w("needs itself")
    for a, b in zip(todo, todo[1:]):
        if not overlap(a, b) and b["id"] not in a["needs"] and a["id"] not in b["needs"]:
            bad.append(f"note: {a['id']} ∥ {b['id']} can run in parallel")
    hits = collections.defaultdict(list)
    for p in ps:
        for t in {t for t in p["touches"] if "*" not in t and re.search(r"\.(tsx?|jsx?|py|kt|gd|css)$", t) and "config" not in t}:
            hits[t].append(p)
    hot = [(t, l) for t, l in sorted(hits.items(), key=lambda x: -len(x[1])) if len(l) >= REWORK and any(p["state"] != "DONE" for p in l)]
    for t, l in hot[:3]:                                                   # a hint: glue files show up here too
        bad.append(f"note: {t}: phase {len(l)} on this file ({', '.join(p['id'] for p in l)}): if it is a rework, lock the target with the user first")
    return bad


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("cmd", choices=["list", "next", "set", "lint", "archive"])
    ap.add_argument("args", nargs="*")
    ap.add_argument("--agent", default="claude", choices=["claude", "antigravity", "any"])
    ap.add_argument("--root", default=".")
    a = ap.parse_args()
    root = pathlib.Path(a.root)
    ps = load(root)
    if a.cmd == "list":
        shown = [p for p in ps if p["state"] != "DONE"]
        print("\n".join(line(p) + (f" · needs {','.join(p['needs'])}" if p["needs"] else "") for p in shown) or "no open phases")
        print(f"({sum(p['state'] == 'DONE' for p in ps)} done)")
    elif a.cmd == "next":
        r = ready(ps, None if a.agent == "any" else a.agent)
        if not r:
            print("nothing ready"); return 1
        p = r[0]
        print(line(p)); print("file:", p["file"].relative_to(root))
        par = [q["id"] for q in r[1:] if q["state"] == "TODO" and not overlap(p, q)]
        if par: print("parallel with:", ", ".join(par))
        if p["Chain"]: print("chain:", p["Chain"])
    elif a.cmd == "set":
        if len(a.args) != 2 or a.args[1].upper() not in ("TODO", "CLAIMED", "PARTIAL", "DONE"):
            print("usage: phase.py set P07 TODO|CLAIMED|PARTIAL|DONE", file=sys.stderr); return 2
        p = next((p for p in ps if p["id"] == a.args[0].upper()), None)
        if not p:
            print(f"no phase {a.args[0]}", file=sys.stderr); return 2
        s = a.args[1].upper()
        if s == "CLAIMED": s += dt.datetime.now(dt.timezone.utc).strftime(" %Y-%m-%dT%H:%MZ")
        p["file"].write_text(re.sub(r"^Status:.*$", f"Status: {s}", p["text"], count=1, flags=re.M), encoding="utf-8")
        print(p["id"], s)
    elif a.cmd == "lint":
        bad = lint(ps)
        print("\n".join(bad) or "plan ok")
        return 1 if any(not b.startswith("note") for b in bad) else 0
    elif a.cmd == "archive":
        dst = root / "docs/phases/archive"; dst.mkdir(parents=True, exist_ok=True)
        done = [p for p in ps if p["state"] == "DONE"]
        for p in done: p["file"].rename(dst / p["file"].name)
        print(f"archived {len(done)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
