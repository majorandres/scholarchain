#!/usr/bin/env bash
# ScholarChain test-stop hook (constitutional; owner: factory-engineer).
#
# Registered in .claude/settings.json on BOTH Stop and SubagentStop (decision D).
# It never runs tests. It refuses completion (exit 2, message on stderr) when source files
# are newer than the test marker .claude/.last-test-run, or when source files exist and the
# marker does not. Only the sbt markTestRun task (run by `sbt check`) updates the marker.
#
# Loop guard: when the input has stop_hook_active == true, on either event, it exits 0.
# Claude Code 2.1.316 also caps consecutive Stop-hook blocks
# (CLAUDE_CODE_STOP_HOOK_BLOCK_CAP).
#
# Source files (inputs to `sbt check`), relative to the project root:
#   build.sbt, .scalafmt.conf, project/**, modules/**, tests/**, prompts/**
# excluding any path with a component named target, .bsp, .metals, .bloop, .idea, .git,
# or node_modules.
#
# No-source case (Group 1 human decision 5): if no source file exists yet, allow the stop.
#
# SubagentStop: if agent_transcript_path is readable, block only when that subagent's
# transcript shows a Write, Edit, MultiEdit, or NotebookEdit on a source file. So read-only
# agents (for example code-reviewer, which has no Bash) are not told to run sbt. If the
# transcript cannot be read, the repository-wide check applies.
# Stop (main thread): repository-wide check.
# Unparseable input is treated as stop_hook_active == false (fail closed). The harness block
# cap bounds any loop.
set -euo pipefail

if ! command -v python3 >/dev/null 2>&1; then
  echo "verify-tests-ran: python3 is not available, so the test-marker check cannot run. Run 'sbt check' before finishing, and ask a human to install python3." >&2
  exit 2
fi

read -r -d '' VERIFY_PY <<'PY' || true
import json, os, sys

raw = sys.stdin.read()
try:
    data = json.loads(raw)
    if not isinstance(data, dict):
        data = {}
except Exception:
    data = {}

if data.get("stop_hook_active") is True:
    sys.exit(0)

proj = os.path.realpath(os.environ.get("CLAUDE_PROJECT_DIR") or data.get("cwd") or os.getcwd())
marker = os.path.join(proj, ".claude", ".last-test-run")
EXCLUDE = {"target", ".bsp", ".metals", ".bloop", ".idea", ".git", "node_modules"}
ROOT_FILES = ("build.sbt", ".scalafmt.conf")
ROOT_DIRS = ("project", "modules", "tests", "prompts")

def is_source_rel(rel):
    parts = rel.split("/")
    if any(p in EXCLUDE for p in parts):
        return False
    return rel in ROOT_FILES or parts[0] in ROOT_DIRS and len(parts) > 1

def source_files():
    for f in ROOT_FILES:
        p = os.path.join(proj, f)
        if os.path.isfile(p):
            yield p
    for d in ROOT_DIRS:
        top = os.path.join(proj, d)
        if not os.path.isdir(top):
            continue
        for root, dirs, files in os.walk(top):
            dirs[:] = [x for x in dirs if x not in EXCLUDE]
            for f in files:
                yield os.path.join(root, f)

def stale_files():
    """Return (any_source_exists, newer_than_marker list)."""
    mtime = os.path.getmtime(marker) if os.path.isfile(marker) else None
    found, newer = False, []
    for p in source_files():
        found = True
        try:
            if mtime is None or os.path.getmtime(p) > mtime:
                newer.append(os.path.relpath(p, proj))
        except OSError:
            continue
    return found, newer

def transcript_source_writes(path):
    hits = []
    with open(path, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            try:
                rec = json.loads(line)
            except Exception:
                continue
            msg = rec.get("message") if isinstance(rec, dict) else None
            content = msg.get("content") if isinstance(msg, dict) else None
            if not isinstance(content, list):
                continue
            for item in content:
                if not isinstance(item, dict) or item.get("type") != "tool_use":
                    continue
                if item.get("name") not in ("Write", "Edit", "MultiEdit", "NotebookEdit"):
                    continue
                inp = item.get("input") or {}
                fp = inp.get("file_path") or inp.get("notebook_path")
                if not isinstance(fp, str):
                    continue
                ap = os.path.realpath(fp if os.path.isabs(fp) else os.path.join(proj, fp))
                if ap.startswith(proj + os.sep) and is_source_rel(os.path.relpath(ap, proj)):
                    hits.append(os.path.relpath(ap, proj))
    return hits

event = data.get("hook_event_name", "Stop")
tp = data.get("agent_transcript_path")
if event == "SubagentStop" and isinstance(tp, str) and os.path.isfile(tp):
    try:
        if not transcript_source_writes(tp):
            sys.exit(0)
    except OSError:
        pass

found, newer = stale_files()
if not found or not newer:
    sys.exit(0)

shown = ", ".join(sorted(newer)[:5]) + (" (and %d more)" % (len(newer) - 5) if len(newer) > 5 else "")
state = "is missing" if not os.path.isfile(marker) else "is older than these source files"
sys.stderr.write(
    "BLOCKED by .claude/hooks/verify-tests-ran.sh (%s): the test marker .claude/.last-test-run "
    "%s: %s.\n"
    "Run `sbt check` now. It runs the format check, compile, and tests, then its markTestRun "
    "task updates the marker. Fix any failures, then finish.\n"
    "Do not create, touch, or edit the marker yourself. If you cannot run `sbt check` (no Bash "
    "tool, or no build exists yet), end with STATUS: BLOCKED-ON and quote this message.\n"
    % (event, state, shown))
sys.exit(2)
PY

exec python3 -I -c "$VERIFY_PY"
