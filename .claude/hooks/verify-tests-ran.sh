#!/usr/bin/env bash
# ScholarChain test-stop hook (constitutional; owner: factory-engineer).
#
# Registered in .claude/settings.json on BOTH Stop and SubagentStop (decision D).
# It never runs tests. It refuses completion (exit 2, message on stderr) when checked files
# changed after the test marker .claude/.last-test-run, or when checked files exist and the
# marker does not. Only the sbt markTestRun task (run by `sbt check`) updates the marker.
#
# Loop guard: when the input has stop_hook_active == true, on either event, it exits 0.
# Claude Code 2.1.316 also caps consecutive Stop-hook blocks
# (CLAUDE_CODE_STOP_HOOK_BLOCK_CAP).
#
# Checked paths (inputs to `sbt check`, decision E4), relative to the project root:
#   build.sbt, .scalafmt.conf, project/**, modules/**, tests/**, prompts/**
# excluding any path with a component named target, .bsp, .metals, .bloop, .idea, .git,
# or node_modules.
#
# No-source case (Group 1 human decision 5): if no checked file exists yet, allow the stop.
#
# Who the check applies to (repair-05 fix 6, decisions E4 and X2). It no longer depends on
# which tool made a change, so a change made through Bash (sbt scalafmt, a redirect) counts.
# - SubagentStop, read-only subagent: always allowed. Read-only means the tools field in
#   .claude/agents/<agent_type>.md lists none of Write, Edit, MultiEdit, NotebookEdit or Bash.
#   A missing or unreadable agent file, or no tools field, is not read-only (fail closed).
# - SubagentStop, any other subagent: refused when a checked file, or a directory under the
#   checked paths (directory mtimes catch deletions and renames inside an existing top-level
#   checked directory), has an mtime later than both the marker and the subagent's start
#   time. The start time is the earliest `timestamp` in its transcript
#   (agent_transcript_path). If the start time cannot be determined, the repository-wide
#   check below applies.
# - Stop (main thread): the repository-wide check, unchanged: refused when a checked file is
#   newer than the marker, or checked files exist and the marker is missing.
# Unparseable input is treated as a main-thread Stop with stop_hook_active == false (fail
# closed). The harness block cap bounds any loop.
#
# Known limits (docs/agents.md, known limit 6): a change that keeps an old mtime (cp -p,
# touch -d, tar or rsync preserving times) over an existing file, and deleting a root-level
# build.sbt or .scalafmt.conf, are not seen; deleting every checked file looks like the
# no-source case. Deleting a whole top-level checked directory (project, modules, tests or
# prompts), or renaming it out of the checked paths, while other checked files remain is not
# seen either: walk_checked skips a missing top-level directory, and the project root's mtime
# is never checked, so neither the SubagentStop check nor the repository-wide check sees it
# (for example rag-engineer's `rm -rf prompts`; decision X-cl-B).
set -euo pipefail

if ! command -v python3 >/dev/null 2>&1; then
  echo "verify-tests-ran: python3 is not available, so the test-marker check cannot run. Run 'sbt check' before finishing, and ask a human to install python3." >&2
  exit 2
fi

read -r -d '' VERIFY_PY <<'PY' || true
import datetime, json, os, re, sys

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
WRITE_TOOLS = {"Write", "Edit", "MultiEdit", "NotebookEdit", "Bash"}

def walk_checked():
    """Yield (path, is_dir) for every checked file and every directory under the checked
    paths, including the top-level checked directories themselves. A missing top-level
    directory yields nothing, so its deletion is not seen (known limit 6, decision X-cl-B)."""
    for f in ROOT_FILES:
        p = os.path.join(proj, f)
        if os.path.isfile(p):
            yield p, False
    for d in ROOT_DIRS:
        top = os.path.join(proj, d)
        if not os.path.isdir(top):
            continue
        for root, dirs, files in os.walk(top):
            dirs[:] = [x for x in dirs if x not in EXCLUDE]
            yield root, True
            for f in files:
                yield os.path.join(root, f), False

def mtime(p):
    try:
        return os.path.getmtime(p)
    except OSError:
        return None

def rel(p, is_dir):
    return os.path.relpath(p, proj) + ("/" if is_dir else "")

def refuse(event, why, paths):
    shown = ", ".join(sorted(paths)[:5]) + (
        " (and %d more)" % (len(paths) - 5) if len(paths) > 5 else "")
    sys.stderr.write(
        "BLOCKED by .claude/hooks/verify-tests-ran.sh (%s): %s: %s.\n"
        "Run `sbt check` now. It runs the format check, compile, and tests, then its markTestRun "
        "task updates the marker. Fix any failures, then finish.\n"
        "Do not create, touch, or edit the marker yourself. If you cannot run `sbt check` (no Bash "
        "tool, or no build exists yet), end with STATUS: BLOCKED-ON and quote this message.\n"
        % (event, why, shown))
    sys.exit(2)

def agent_tools(agent_type):
    """The tools named in .claude/agents/<agent_type>.md, or None when unknown."""
    if not isinstance(agent_type, str) or not re.fullmatch(r"[a-z0-9][a-z0-9-]*", agent_type):
        return None
    try:
        with open(os.path.join(proj, ".claude", "agents", agent_type + ".md"),
                  encoding="utf-8") as fh:
            text = fh.read()
    except OSError:
        return None
    m = re.match(r"---\r?\n(.*?)\r?\n---\r?\n", text, re.S)
    if not m:
        return None
    for line in m.group(1).splitlines():
        if line.startswith("tools:"):
            tools = [t.strip().split("(")[0].strip() for t in line[6:].split(",")]
            tools = [t for t in tools if t]
            return tools or None
    return None

def parse_ts(s):
    try:
        s = s.strip()
        if s.endswith("Z"):
            s = s[:-1] + "+00:00"
        d = datetime.datetime.fromisoformat(s)
    except Exception:
        return None
    return d.timestamp() if d.tzinfo is not None else None

def transcript_start(path):
    """Earliest `timestamp` in a transcript (JSON Lines), or None."""
    earliest = None
    with open(path, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            try:
                rec = json.loads(line)
            except Exception:
                continue
            ts = rec.get("timestamp") if isinstance(rec, dict) else None
            t = parse_ts(ts) if isinstance(ts, str) else None
            if t is not None and (earliest is None or t < earliest):
                earliest = t
    return earliest

entries = list(walk_checked())
if not any(not is_dir for _, is_dir in entries):
    sys.exit(0)   # no source yet
marker_t = mtime(marker) if os.path.isfile(marker) else None
event = data.get("hook_event_name", "Stop")

if event == "SubagentStop":
    tools = agent_tools(data.get("agent_type"))
    if tools is not None and not (set(tools) & WRITE_TOOLS):
        sys.exit(0)   # read-only subagent (decision X2)
    start = None
    tp = data.get("agent_transcript_path")
    if isinstance(tp, str) and tp:
        try:
            start = transcript_start(tp)
        except OSError:
            start = None
    if start is not None:
        since = start if marker_t is None else max(start, marker_t)
        changed = []
        for p, is_dir in entries:
            t = mtime(p)
            if t is not None and t > since:
                changed.append(rel(p, is_dir))
        if not changed:
            sys.exit(0)
        refuse(event, "these checked paths changed after this subagent started and after the "
               "test marker .claude/.last-test-run was last updated%s"
               % (" (the marker is missing)" if marker_t is None else ""), changed)

# Repository-wide check: the main-thread Stop, and a SubagentStop whose start time is unknown.
newer = []
for p, is_dir in entries:
    if is_dir:
        continue
    t = mtime(p)
    if marker_t is None or (t is not None and t > marker_t):
        newer.append(rel(p, False))
if not newer:
    sys.exit(0)
refuse(event, "the test marker .claude/.last-test-run %s"
       % ("is missing" if marker_t is None else "is older than these source files"), newer)
PY

exec python3 -I -c "$VERIFY_PY"
