#!/usr/bin/env python3
"""Finds where this repository's copies of Jewelcase's code have drifted from Jewelcase.

    tools/check-upstream.py                 # summary of the copies and the Kotlin ports
    tools/check-upstream.py --diff          # also Jewelcase's changes since each copy (to port)
    tools/check-upstream.py --ours FILE     # this copy against Jewelcase at its commit
    tools/check-upstream.py --jewelcase DIR # Jewelcase elsewhere (default: ../jewelcase)

Copies: the table in rust/UPSTREAM.md (file here, Jewelcase file, commit copied from, checked
through). For each, the Jewelcase commits since that touched the file, and whether the copy still equals
Jewelcase's HEAD (a copy marked "(part)" is only part of its file: not compared). Ports: the
Jewelcase files the Kotlin code names in backticks (`core/src/spread.rs`), flagged when
Jewelcase changed one after the Kotlin file that names it was last committed here (a hint:
read both).

Only reads: git log, git show and git diff in Jewelcase's repository, which it never changes.
rust/UPSTREAM.md keeps, per copy and per port, the Jewelcase commit its changes were checked
through: what was read and left isn't flagged again.

Exit status 1 when anything has upstream changes not checked yet, 0 otherwise.
"""

import argparse
import difflib
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
KOTLIN = ROOT / "app/src/main/kotlin"
ROW = re.compile(
    r"^\|\s*`(src/[^`]+)`(\s*\(part\))?\s*\|\s*`([^`]+)`\s*\|\s*`([0-9a-f]+)`\s*\|\s*(?:`([0-9a-f]+)`)?\s*\|"
)
PORT_ROW = re.compile(r"^\|\s*`(\w+\.(?:kt|rs))`\s*\|\s*`([^`]+)`\s*\|\s*`([0-9a-f]+)`\s*\|")
PORT = re.compile(r"`((?:app|core|lyrics|metadata|spotify|nas|stream|soloist)/src/[\w/]+\.rs)`")


def git(repo, *args, check=True):
    result = subprocess.run(["git", "-C", str(repo), *args], capture_output=True, text=True)
    if check and result.returncode != 0:
        sys.exit(f"git {' '.join(args)} in {repo}: {result.stderr.strip()}")
    return result.stdout


def copies():
    """(file here, upstream file, commit copied from, checked through, part) from rust/UPSTREAM.md."""
    for line in (ROOT / "rust/UPSTREAM.md").read_text().splitlines():
        m = ROW.match(line)
        if m:
            yield m.group(1), m.group(3), m.group(4), m.group(5) or m.group(4), m.group(2) is not None


def ports_checked():
    """(file name, upstream file) → the commit its changes were read through (UPSTREAM.md, Ports)."""
    found = {}
    for line in (ROOT / "rust/UPSTREAM.md").read_text().splitlines():
        m = PORT_ROW.match(line)
        if m:
            found[(m.group(1), m.group(2))] = m.group(3)
    return found


def exists(repo, commit):
    return subprocess.run(["git", "-C", str(repo), "cat-file", "-e", f"{commit}^{{commit}}"],
                          capture_output=True).returncode == 0


def changed_lines(a, b):
    return sum(1 for line in difflib.unified_diff(a.splitlines(), b.splitlines(), lineterm="", n=0)
               if line[:1] in "+-" and not line.startswith(("+++", "---")))


def check_copies(jewelcase, show_diff):
    drifted = False
    print("Copies (rust/UPSTREAM.md):")
    for here, there, commit, checked, part in copies():
        if not exists(jewelcase, commit) or not exists(jewelcase, checked):
            print(f"  {here}: commit {commit} or {checked} not in Jewelcase's repository")
            drifted = True
            continue
        since = git(jewelcase, "log", "--oneline", f"{checked}..HEAD", "--", there).splitlines()
        ours = (ROOT / "rust" / here).read_text()
        if part:
            versus = "a part of its file: not compared"
        else:
            head = git(jewelcase, "show", f"HEAD:{there}")
            n = changed_lines(ours, head)
            versus = "identical to Jewelcase's HEAD" if n == 0 else f"{n} lines differ from Jewelcase's HEAD"
        if since:
            drifted = True
            print(f"  {here}: CHANGED upstream, {len(since)} commit(s) since {checked}; {versus}")
            for line in since:
                print(f"      {line}")
            if show_diff:
                print(git(jewelcase, "diff", checked, "HEAD", "--", there))
        else:
            print(f"  {here}: unchanged upstream since {checked}; {versus}")
    return drifted


def check_ports(jewelcase, show_diff):
    """Ports with a Checked commit: Jewelcase's commits since; others: a later change by date."""
    print("\nPorts (Jewelcase files named in the Kotlin code and the Rust front):")
    checked = ports_checked()
    flagged = False
    named = {}
    for path in [*sorted(KOTLIN.rglob("*.kt")), ROOT / "rust/src/lib.rs"]:
        for there in PORT.findall(path.read_text()):
            named.setdefault(there, set()).add(path)
    for there, paths in sorted(named.items()):
        upstream = git(jewelcase, "log", "-1", "--format=%ct %h %s", "--", there).strip()
        if not upstream:
            print(f"  {there}: not in Jewelcase's repository")
            continue
        up_time, up_line = int(upstream.split(" ", 1)[0]), upstream.split(" ", 1)[1]
        for path in sorted(paths):
            through = checked.get((path.name, there))
            if through:
                since = git(jewelcase, "log", "--oneline", f"{through}..HEAD", "--", there).splitlines()
                if since:
                    flagged = True
                    print(f"  {there} → {path.name}: CHANGED upstream since {through} (checked); read both")
                    for line in since:
                        print(f"      {line}")
                    if show_diff:
                        print(git(jewelcase, "diff", through, "HEAD", "--", there))
                else:
                    print(f"  {there} → {path.name}: unchanged upstream since {through} (checked)")
                continue
            rel = path.relative_to(ROOT)
            ours = git(ROOT, "log", "-1", "--format=%ct", "--", str(rel)).strip()
            if ours and up_time > int(ours):
                flagged = True
                print(f"  {there} → {path.name}: Jewelcase changed it after this was last committed "
                      f"({up_line}); read both, then add it to UPSTREAM.md's Ports")
            else:
                print(f"  {there} → {path.name}: no later change in Jewelcase")
    return flagged


def show_ours(jewelcase, name):
    for here, there, commit, _, _ in copies():
        if here == name or here.endswith("/" + name) or pathlib.Path(here).name == name:
            theirs = git(jewelcase, "show", f"{commit}:{there}")
            ours = (ROOT / "rust" / here).read_text()
            sys.stdout.writelines(difflib.unified_diff(
                theirs.splitlines(keepends=True), ours.splitlines(keepends=True),
                f"jewelcase/{there}@{commit}", f"rust/{here}"))
            return
    sys.exit(f"{name} isn't in rust/UPSTREAM.md's table")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--jewelcase", type=pathlib.Path, default=ROOT.parent / "jewelcase")
    parser.add_argument("--diff", action="store_true", help="show Jewelcase's changes since each copy")
    parser.add_argument("--ours", metavar="FILE", help="this copy against Jewelcase at its commit")
    args = parser.parse_args()
    if not (args.jewelcase / ".git").exists():
        sys.exit(f"no Jewelcase repository at {args.jewelcase} (--jewelcase)")
    if args.ours:
        show_ours(args.jewelcase, args.ours)
        return 0
    drifted = check_copies(args.jewelcase, args.diff)
    flagged = check_ports(args.jewelcase, args.diff)
    return 1 if drifted or flagged else 0


if __name__ == "__main__":
    sys.exit(main())
