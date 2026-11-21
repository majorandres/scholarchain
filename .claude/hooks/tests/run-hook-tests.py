#!/usr/bin/env -S python3 -I
"""ScholarChain hook test runner (constitutional; owner: factory-engineer).

Feeds each case's hook-input JSON on stdin to one of the hook scripts in .claude/hooks/ and
compares the exit code. It NEVER executes a command string taken from a case: the only
programs it starts are the three hook scripts named in HOOKS below, and, for a case with
`variant`, python3 running the guard's own embedded program with one check removed (see
VARIANTS). Paths inside cases are plain strings handed to the hook; the runner never opens
them.

Usage:
  .claude/hooks/tests/run-hook-tests.py              run every case; summary per class
  .claude/hooks/tests/run-hook-tests.py -v           also print one line per case
  .claude/hooks/tests/run-hook-tests.py -k F3        only cases whose id, class, or finding
                                                     contains the text
  .claude/hooks/tests/run-hook-tests.py --check      validate the cases file only (no hooks)
  .claude/hooks/tests/run-hook-tests.py --observe    print what the current hooks return for
                                                     each case, as JSON Lines; no verdicts
  .claude/hooks/tests/run-hook-tests.py --cases F    use another cases file
  .claude/hooks/tests/run-hook-tests.py -v --stderr  also print each hook's stderr

Exit status: 0 when no case fails (open cases do not fail the run), 1 when any case fails,
2 when the cases file is invalid or the harness cannot run.

Cases file (cases.jsonl, one JSON object per line; blank lines and lines starting with //
are ignored). Fields:
  id            unique string
  hook          guard-dangerous.sh | verify-tests-ran.sh | format-scala.sh
  class         guard class or test group the case covers, e.g. "K1", "V1", "N0"
  description   short text
  expect        the TARGET exit code (what the hook must return once all fixes are in)
  status        "closed" (default): the hook must return `expect` now.
                "open": a known-open finding. The hook currently returns `before`. The run
                reports it as OPEN, not as a failure. When the hook returns `expect`, the run
                reports STALE and fails, so the fixing change must flip status to "closed".
  before        exit code observed when the case was recorded (required when open)
  finding       optional review finding reference, e.g. "1" to "6"
  source        optional provenance of the case
  input         hook-input JSON object, or
  raw_input     a raw stdin string (for unparseable-input cases); exactly one of the two.
                For guard-dangerous.sh and verify-tests-ran.sh, `input` is laid over the fixed
                ENVELOPE below (keys in `input` win), so cases record only the fields that
                matter. format-scala.sh inputs are sent exactly as written.
  expect_stderr optional substring that stderr must contain when the exit code is `expect`
  variant       optional, guard-dangerous.sh only: "no-deny-table" runs the guard's embedded
                Python program (the text between `<<'PY'` and `PY` in guard-dangerous.sh, read
                fresh for every case) with its single `check_deny_table(norm, what)` call
                removed, so a case can test a rule that the DT explicit deny table would
                otherwise reach first (follow-up 02, HK-2). The live guard is never changed and
                has no switch for this; if the call is not found exactly once, the case fails.
  project       "repo" (default): CLAUDE_PROJECT_DIR and cwd are the real repository.
                "fixture": they are @@FIXTURE@@/proj inside a fresh temporary directory.
                verify-tests-ran.sh and format-scala.sh cases must use "fixture", so they never
                read or touch the real repository's .claude/.last-test-run or source files.
  fixture       optional {"dirs": [rel], "files": [{"path": rel, "content": str, "age": s}],
                "symlinks": [{"path": rel, "target": str}], "check_unchanged": bool}
                Paths are relative to the fixture root. `age` sets the mtime to now minus
                `age` seconds (default 0). Symlink targets must stay inside the fixture root.
                check_unchanged fails the case if any fixture file changed.
Placeholders replaced in every input string: @@REPO@@ (repository root), @@HOME@@ (the
runner's home directory), @@FIXTURE@@ (fixture root), @@PROJECT@@ (CLAUDE_PROJECT_DIR used
for the case).
"""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.realpath(__file__))
REPO = os.path.realpath(os.path.join(HERE, "..", "..", ".."))
HOOK_DIR = os.path.join(REPO, ".claude", "hooks")
HOOKS = ("guard-dangerous.sh", "verify-tests-ran.sh", "format-scala.sh")
FIXTURE_ONLY = ("verify-tests-ran.sh", "format-scala.sh")
SHORT = {"guard-dangerous.sh": "guard", "verify-tests-ran.sh": "verify",
         "format-scala.sh": "format"}
HOME = os.path.expanduser("~")
TIMEOUT = 60
# Fixed hook-input fields that no case varies. They match the Group 3 harness defaults.
ENVELOPE = {
    "guard-dangerous.sh": {"session_id": "s", "transcript_path": "/tmp/t", "cwd": "@@PROJECT@@",
                           "hook_event_name": "PreToolUse", "tool_use_id": "u"},
    "verify-tests-ran.sh": {"session_id": "s", "transcript_path": "/tmp/t", "cwd": "@@PROJECT@@"},
}
# Test-only guard variants (follow-up 02, HK-2): name -> (exact text removed from the guard's
# embedded program, text put in its place). The text must occur exactly once.
VARIANTS = {
    "no-deny-table": ("    check_deny_table(norm, what)\n",
                      "    pass  # DT call removed by run-hook-tests.py (variant no-deny-table)\n"),
}
GUARD_PY_HEAD = "<<'PY' || true\n"
GUARD_PY_TAIL = "\nPY\n"


class CaseError(Exception):
    pass


def load_cases(path):
    cases, seen = [], set()
    with open(path, encoding="utf-8") as fh:
        for n, line in enumerate(fh, 1):
            s = line.strip()
            if not s or s.startswith("//"):
                continue
            try:
                c = json.loads(s)
            except Exception as e:
                raise CaseError("line %d: not valid JSON (%s)" % (n, e))
            validate_case(c, n)
            if c["id"] in seen:
                raise CaseError("line %d: duplicate id %r" % (n, c["id"]))
            seen.add(c["id"])
            cases.append(c)
    if not cases:
        raise CaseError("no cases in %s" % path)
    return cases


def validate_case(c, n):
    def bad(msg):
        raise CaseError("line %d (%s): %s" % (n, c.get("id", "?") if isinstance(c, dict) else "?", msg))
    if not isinstance(c, dict):
        bad("a case must be a JSON object")
    for k in ("id", "hook", "class", "description"):
        if not isinstance(c.get(k), str) or not c[k]:
            bad("missing or empty string field %r" % k)
    if c["hook"] not in HOOKS:
        bad("hook must be one of %s" % ", ".join(HOOKS))
    if not isinstance(c.get("expect"), int) or isinstance(c.get("expect"), bool):
        bad("expect must be an integer exit code")
    status = c.get("status", "closed")
    if status not in ("closed", "open"):
        bad("status must be closed or open")
    if "before" in c and (not isinstance(c["before"], int) or isinstance(c["before"], bool)):
        bad("before must be an integer exit code")
    if status == "open":
        if "before" not in c:
            bad("an open case needs the observed `before` exit code")
        if c["before"] == c["expect"]:
            bad("an open case must have before != expect; otherwise it is closed")
    if ("input" in c) == ("raw_input" in c):
        bad("exactly one of input or raw_input is required")
    if "input" in c and not isinstance(c["input"], dict):
        bad("input must be a JSON object")
    if "raw_input" in c and not isinstance(c["raw_input"], str):
        bad("raw_input must be a string")
    if "expect_stderr" in c and not isinstance(c["expect_stderr"], str):
        bad("expect_stderr must be a string")
    if "variant" in c:
        if c["variant"] not in VARIANTS:
            bad("variant must be one of %s" % ", ".join(sorted(VARIANTS)))
        if c["hook"] != "guard-dangerous.sh":
            bad("variant applies to guard-dangerous.sh cases only")
    project = c.get("project", "repo")
    if project not in ("repo", "fixture"):
        bad("project must be repo or fixture")
    if c["hook"] in FIXTURE_ONLY and project != "fixture":
        bad("%s cases must use project=fixture" % c["hook"])
    fx = c.get("fixture")
    if fx is not None:
        if not isinstance(fx, dict) or set(fx) - {"dirs", "files", "symlinks", "check_unchanged"}:
            bad("fixture has an unknown shape")
        for f in fx.get("files", []):
            if not isinstance(f, dict) or not isinstance(f.get("path"), str) or \
                    not isinstance(f.get("content", ""), str) or \
                    not isinstance(f.get("age", 0), (int, float)):
                bad("fixture file entries need path, content, and a numeric age")
        for d in fx.get("dirs", []):
            if not isinstance(d, str):
                bad("fixture dirs must be strings")
        for s in fx.get("symlinks", []):
            if not isinstance(s, dict) or not isinstance(s.get("path"), str) or \
                    not isinstance(s.get("target"), str):
                bad("fixture symlink entries need path and target")
    text = json.dumps(c.get("input", c.get("raw_input")))
    if "@@FIXTURE@@" in text and fx is None and project != "fixture":
        bad("@@FIXTURE@@ is used but the case has neither a fixture nor project=fixture")


def subst(obj, table):
    if isinstance(obj, str):
        for k, v in table.items():
            obj = obj.replace(k, v)
        return obj
    if isinstance(obj, list):
        return [subst(x, table) for x in obj]
    if isinstance(obj, dict):
        return {subst(k, table): subst(v, table) for k, v in obj.items()}
    return obj


def inside(root, path):
    rp = os.path.realpath(path)
    return rp == root or rp.startswith(root + os.sep)


def safe_rel(root, rel):
    if os.path.isabs(rel) or ".." in rel.split("/"):
        raise CaseError("fixture path %r must be relative without '..'" % rel)
    p = os.path.join(root, rel)
    if not inside(root, os.path.dirname(p)):
        raise CaseError("fixture path %r leaves the fixture root" % rel)
    return p


def build_fixture(root, fx, table, now):
    for d in fx.get("dirs", []):
        os.makedirs(safe_rel(root, d), exist_ok=True)
    for f in fx.get("files", []):
        p = safe_rel(root, f["path"])
        os.makedirs(os.path.dirname(p), exist_ok=True)
        with open(p, "w", encoding="utf-8") as fh:
            fh.write(subst(f.get("content", ""), table))
        t = now - f.get("age", 0)
        os.utime(p, (t, t))
    for s in fx.get("symlinks", []):
        p = safe_rel(root, s["path"])
        os.makedirs(os.path.dirname(p), exist_ok=True)
        target = subst(s["target"], table)
        if not os.path.isabs(target):
            target = os.path.join(os.path.dirname(p), target)
        if not (os.path.normpath(target) == root or os.path.normpath(target).startswith(root + os.sep)):
            raise CaseError("fixture symlink target %r leaves the fixture root" % s["target"])
        os.symlink(target, p)


def snapshot(root):
    out = {}
    for dp, dns, fns in os.walk(root):
        for fn in fns:
            p = os.path.join(dp, fn)
            if os.path.islink(p):
                out[p] = "link:" + os.readlink(p)
                continue
            with open(p, "rb") as fh:
                out[p] = hashlib.sha256(fh.read()).hexdigest()
    return out


def child_env(project):
    env = {"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "HOME": HOME,
           "CLAUDE_PROJECT_DIR": project}
    for k in ("LANG", "LC_ALL", "TMPDIR"):
        if k in os.environ:
            env[k] = os.environ[k]
    return env


def guard_variant_program(variant):
    """The guard's embedded Python program with the VARIANTS[variant] text replaced."""
    with open(os.path.join(HOOK_DIR, "guard-dangerous.sh"), encoding="utf-8") as fh:
        text = fh.read()
    i = text.find(GUARD_PY_HEAD)
    j = text.find(GUARD_PY_TAIL, i + 1) if i >= 0 else -1
    if i < 0 or j < 0:
        raise CaseError("variant %s: cannot find the embedded program in guard-dangerous.sh" % variant)
    prog = text[i + len(GUARD_PY_HEAD):j + 1]
    old, new = VARIANTS[variant]
    if prog.count(old) != 1:
        raise CaseError("variant %s: %r occurs %d times in the guard program, expected 1" % (
            variant, old.strip(), prog.count(old)))
    return prog.replace(old, new)


def run_case(c):
    """Return (exit_code, stderr, note). note is non-empty on a harness-level problem."""
    root = None
    try:
        fx = c.get("fixture")
        if c.get("project") == "fixture" or fx is not None:
            root = os.path.realpath(tempfile.mkdtemp(prefix="hooktest-"))
        project = os.path.join(root, "proj") if c.get("project") == "fixture" else REPO
        if c.get("project") == "fixture":
            os.makedirs(project, exist_ok=True)
        table = {"@@REPO@@": REPO, "@@HOME@@": HOME, "@@PROJECT@@": project}
        if root:
            table["@@FIXTURE@@"] = root
        if fx:
            build_fixture(root, fx, table, time.time())
        before = snapshot(root) if fx and fx.get("check_unchanged") else None
        if "raw_input" in c:
            data = subst(c["raw_input"], table)
        else:
            payload = dict(ENVELOPE.get(c["hook"], {}))
            payload.update(c["input"])
            data = json.dumps(subst(payload, table))
        hook = os.path.join(HOOK_DIR, c["hook"])
        argv = [hook]
        if "variant" in c:
            # Same invocation as the guard's last line: exec python3 -I -c "$GUARD_PY".
            argv = ["python3", "-I", "-c", guard_variant_program(c["variant"])]
        try:
            p = subprocess.run(argv, input=data, capture_output=True, text=True,
                               env=child_env(project), cwd=project, timeout=TIMEOUT)
        except subprocess.TimeoutExpired:
            return None, "", "hook timed out after %ds" % TIMEOUT
        note = ""
        if before is not None and snapshot(root) != before:
            note = "fixture files changed"
        return p.returncode, p.stderr, note
    finally:
        if root:
            shutil.rmtree(root, ignore_errors=True)


def class_line(err):
    for line in err.splitlines():
        if line.startswith("Class: "):
            return line[7:]
    return ""


def judge(c, rc, err, note):
    exp = c["expect"]
    text_ok = "expect_stderr" not in c or c["expect_stderr"] in err
    if note:
        return "FAIL", note
    if c.get("status", "closed") == "open":
        if rc == exp:
            return "STALE", "now returns the target %s; set status to closed" % exp
        if rc == c["before"]:
            return "OPEN", ""
        return "FAIL", "returned %s; recorded before=%s, target=%s" % (rc, c["before"], exp)
    if rc != exp:
        return "FAIL", "expected exit %s" % exp
    if not text_ok:
        return "FAIL", "stderr lacks %r" % c["expect_stderr"]
    return "PASS", ""


def main():
    ap = argparse.ArgumentParser(description="ScholarChain hook test runner")
    ap.add_argument("--cases", default=os.path.join(HERE, "cases.jsonl"))
    ap.add_argument("-k", "--filter", default="")
    ap.add_argument("-v", "--verbose", action="store_true")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--observe", action="store_true")
    ap.add_argument("--stderr", action="store_true",
                    help="print the hook's stderr under each printed case")
    a = ap.parse_args()
    try:
        cases = load_cases(a.cases)
    except (OSError, CaseError) as e:
        print("run-hook-tests: invalid cases file: %s" % e)
        return 2
    for h in HOOKS:
        if not os.access(os.path.join(HOOK_DIR, h), os.X_OK):
            print("run-hook-tests: hook %s is missing or not executable" % h)
            return 2
    if a.filter:
        f = a.filter
        cases = [c for c in cases if f in c["id"] or f in c["class"] or f == c.get("finding", "")]
    if a.check:
        print("run-hook-tests: cases file OK (%d cases)" % len(cases))
        return 0

    rows = []
    for c in cases:
        try:
            rc, err, note = run_case(c)
        except (OSError, CaseError) as e:
            rc, err, note = None, "", "harness error: %s" % e
        if a.observe:
            print(json.dumps({"id": c["id"], "rc": rc, "class": class_line(err), "note": note}))
            continue
        verdict, why = judge(c, rc, err, note)
        rows.append((c, rc, err, verdict, why))
    if a.observe:
        return 0

    for c, rc, err, verdict, why in rows:
        if a.verbose or verdict != "PASS":
            exp = "%s->%s" % (c["before"], c["expect"]) if c.get("status") == "open" else str(c["expect"])
            print("%-5s %-8s %-6s exp=%-5s got=%-4s %-4s %s%s" % (
                verdict, c["id"], SHORT[c["hook"]], exp, rc, c["class"], c["description"][:70],
                ("  [" + why + "]") if why else ""))
            if a.stderr and err.strip():
                for line in err.strip().splitlines():
                    print("      | " + line)

    stats = {}
    for c, rc, err, verdict, why in rows:
        for key in (c["class"], "TOTAL"):
            s = stats.setdefault(key, {"total": 0, "PASS": 0, "FAIL": 0, "OPEN": 0, "STALE": 0})
            s["total"] += 1
            s[verdict] += 1
    print()
    print("%-8s %6s %6s %6s %6s %6s" % ("class", "total", "pass", "fail", "open", "stale"))
    for key in sorted(k for k in stats if k != "TOTAL") + ["TOTAL"]:
        s = stats[key]
        print("%-8s %6d %6d %6d %6d %6d" % (key, s["total"], s["PASS"], s["FAIL"], s["OPEN"], s["STALE"]))
    opens = [r for r in rows if r[3] == "OPEN"]
    if opens:
        print()
        print("Known-open findings (current exit code differs from target; not failures):")
        for c, rc, err, verdict, why in opens:
            print("  finding %-2s %-6s before=%s target=%s  %s" % (
                c.get("finding", "-"), c["id"], c["before"], c["expect"], c["description"][:80]))
    t = stats.get("TOTAL", {"total": 0, "PASS": 0, "FAIL": 0, "OPEN": 0, "STALE": 0})
    print()
    print("TOTAL %d  PASS %d  FAIL %d  OPEN %d  STALE %d" % (
        t["total"], t["PASS"], t["FAIL"], t["OPEN"], t["STALE"]))
    return 1 if (t["FAIL"] or t["STALE"]) else 0


if __name__ == "__main__":
    sys.exit(main())
