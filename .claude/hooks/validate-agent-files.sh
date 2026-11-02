#!/usr/bin/env bash
# ScholarChain agent-system validator (constitutional; owner: factory-engineer).
#
# Usage:
#   .claude/hooks/validate-agent-files.sh          full validation; exit 0 = pass, 1 = fail
#   .claude/hooks/validate-agent-files.sh --hook   PostToolUse hook mode (Write|Edit|MultiEdit).
#       It reads the hook JSON on stdin and validates only when the written path is an
#       agent-system file. Exit 2 shows the failures to the agent at once.
#
# Rules:
#   Agents (.claude/agents/*.md):
#     - YAML frontmatter delimited by '---' lines, with single-line `key: value` scalars;
#     - name, description, tools, and model are present and non-empty;
#     - name equals the file name and is lowercase kebab-case; names are unique;
#     - tools is an explicit comma-separated list of bare built-in tool names: no '*', no
#       rule-qualified entries such as Bash(...), no Agent or Task, no mcp__ tools (decision 3);
#     - reviewer-class agents (reviewer, auditor, critic, verifier) have no Write, Edit,
#       MultiEdit, NotebookEdit, or Bash;
#     - the keys hooks, permissionMode, and mcpServers, and any other key outside
#       name/description/tools/model, are flagged as unratified;
#     - the agent set equals the docs/agents.md matrix one-to-one, and each model equals the
#       matrix model pin.
#   Commands (.claude/commands/*.md): a description is present; no allowed-tools, agent,
#     context, model, hooks, or shell key; the body names at least one matrix agent.
#   Hooks (.claude/hooks/*.sh): executable and `bash -n` clean.
#   Hook tests (.claude/hooks/tests/): run-hook-tests.py and cases.jsonl exist; the runner is
#     executable and compiles as Python; any *.sh there is executable and `bash -n` clean;
#     any *.py compiles; any *.json parses; every *.jsonl line parses as an object with id,
#     hook, class, description, expect, and exactly one of input or raw_input, ids are
#     unique, and an open case records `before`. The cases are not run here; run
#     .claude/hooks/tests/run-hook-tests.py for that.
#   JSON: .claude/settings.json and .mcp.json parse; every hook script that settings.json
#     references exists and is executable.
# The built-in frontmatter parser needs no PyYAML. When PyYAML is installed, it is used as an
# extra cross-check; when it is not, the report says so.
set -euo pipefail

if ! command -v python3 >/dev/null 2>&1; then
  echo "validate-agent-files: python3 is required and was not found. Install python3, then rerun." >&2
  exit 1
fi

MODE="full"
if [ "${1:-}" = "--hook" ]; then
  MODE="hook"
fi
export VALIDATOR_MODE="$MODE"

read -r -d '' VALIDATE_PY <<'PY' || true
import json, os, re, subprocess, sys

mode = os.environ.get("VALIDATOR_MODE", "full")
proj = os.path.realpath(os.environ.get("CLAUDE_PROJECT_DIR") or os.getcwd())

if mode == "hook":
    try:
        data = json.loads(sys.stdin.read())
        fp = (data.get("tool_input") or {}).get("file_path") or ""
        cwd = data.get("cwd") or proj
    except Exception:
        sys.stderr.write("validate-agent-files: hook input was not valid JSON; skipped.\n")
        sys.exit(1)
    if not isinstance(fp, str) or not fp:
        sys.exit(0)
    ap = os.path.realpath(fp if os.path.isabs(fp) else os.path.join(cwd, fp))
    rel = os.path.relpath(ap, proj)
    watched = rel in ("CLAUDE.md", "docs/agents.md", ".mcp.json", ".claude/settings.json") or \
        rel.startswith((".claude/agents/", ".claude/commands/", ".claude/hooks/"))
    if not watched:
        sys.exit(0)

errors, notes = [], []
def err(m): errors.append(m)

try:
    import yaml  # optional cross-check only
    have_yaml = True
except Exception:
    have_yaml = False
    notes.append("PyYAML is not installed: frontmatter checked with the built-in parser only.")

def frontmatter(path):
    text = open(path, encoding="utf-8").read()
    lines = text.split("\n")
    if not lines or lines[0].rstrip("\r") != "---":
        return None, "no frontmatter: first line is not '---'"
    try:
        end = next(i for i in range(1, len(lines)) if lines[i].rstrip("\r") == "---")
    except StopIteration:
        return None, "frontmatter is not closed by a '---' line"
    fm, block = {}, lines[1:end]
    for ln in block:
        if not ln.strip() or ln.lstrip().startswith("#"):
            continue
        m = re.match(r"^([A-Za-z][A-Za-z0-9_-]*):(?:\s(.*))?$", ln.rstrip("\r"))
        if not m:
            return None, "unsupported frontmatter line (single-line key: value scalars only): %r" % ln
        k, v = m.group(1), (m.group(2) or "").strip()
        if k in fm:
            return None, "duplicate frontmatter key %r" % k
        if len(v) >= 2 and v[0] == v[-1] and v[0] in "'\"":
            v = v[1:-1]
        fm[k] = v
    if have_yaml:
        try:
            y = yaml.safe_load("\n".join(block))
            if not isinstance(y, dict) or set(y) != set(fm):
                err("%s: PyYAML cross-check disagrees with the built-in parse" % path)
        except Exception as e:
            err("%s: PyYAML cannot parse the frontmatter (%s)" % (path, str(e).splitlines()[0]))
    return fm, "\n".join(lines[end + 1:])

# ---------- matrix from docs/agents.md
matrix = {}
agents_md = os.path.join(proj, "docs", "agents.md")
try:
    txt = open(agents_md, encoding="utf-8").read()
    sec = txt.split("## Agent authority and ownership matrix", 1)[1].split("\n## ", 1)[0]
    for row in sec.split("\n"):
        m = re.match(r"^\|\s*`([a-z][a-z0-9-]*)`\s*\|", row)
        if m:
            cells = [c.strip() for c in row.strip().strip("|").split("|")]
            pin = re.search(r"`([^`]+)`", cells[-1])
            matrix[m.group(1)] = pin.group(1) if pin else ""
except Exception as e:
    err("docs/agents.md: cannot read the agent matrix (%s)" % e)
if not matrix:
    err("docs/agents.md: the agent matrix has no rows")

# ---------- agents
KNOWN_TOOLS = {"Read", "Grep", "Glob", "Write", "Edit", "MultiEdit", "NotebookEdit", "Bash",
               "WebFetch", "WebSearch"}
WRITE_TOOLS = {"Write", "Edit", "MultiEdit", "NotebookEdit", "Bash"}
ALLOWED_KEYS = {"name", "description", "tools", "model"}
UNRATIFIED = {"hooks", "permissionMode", "mcpServers"}
adir = os.path.join(proj, ".claude", "agents")
names = {}
files = sorted(f for f in os.listdir(adir) if f.endswith(".md")) if os.path.isdir(adir) else []
if not files:
    err(".claude/agents: no agent files")
for f in files:
    path = os.path.join(adir, f)
    fm, rest = frontmatter(path)
    tag = ".claude/agents/" + f
    if fm is None:
        err("%s: %s" % (tag, rest)); continue
    for k in ("name", "description", "tools", "model"):
        if not fm.get(k):
            err("%s: missing or empty %r" % (tag, k))
    for k in fm:
        if k in UNRATIFIED:
            err("%s: unratified frontmatter key %r" % (tag, k))
        elif k not in ALLOWED_KEYS:
            err("%s: unknown frontmatter key %r (not ratified)" % (tag, k))
    name = fm.get("name", "")
    if name != f[:-3]:
        err("%s: name %r does not equal the file name %r" % (tag, name, f[:-3]))
    if not re.match(r"^[a-z][a-z0-9-]*$", name or "-"):
        err("%s: name %r is not lowercase kebab-case" % (tag, name))
    names.setdefault(name, []).append(tag)
    tools = [t.strip() for t in fm.get("tools", "").split(",")]
    if any(t == "" for t in tools):
        err("%s: tools list has an empty entry" % tag)
    for t in tools:
        if "(" in t:
            err("%s: tools contains a rule-qualified entry %r, which grants the whole tool" % (tag, t))
        elif "*" in t:
            err("%s: tools contains a wildcard (%r), which grants every tool" % (tag, t))
        elif t in ("Agent", "Task"):
            err("%s: tools contains %r; subagents never invoke other agents" % (tag, t))
        elif t.startswith("mcp__"):
            err("%s: tools contains MCP tool %r; decision 3 gives agents no MCP tools" % (tag, t))
        elif t and t not in KNOWN_TOOLS:
            err("%s: unknown tool %r" % (tag, t))
    if re.search(r"(reviewer|auditor|critic|verifier)", name or ""):
        bad = sorted(set(tools) & WRITE_TOOLS)
        if bad:
            err("%s: reviewer-class agent has write-capable tools %s" % (tag, bad))
    if name in matrix and fm.get("model") and fm["model"] != matrix[name]:
        err("%s: model %r differs from the docs/agents.md pin %r" % (tag, fm["model"], matrix[name]))
for n, tags in names.items():
    if len(tags) > 1:
        err("duplicate agent name %r in %s" % (n, tags))
missing = sorted(set(matrix) - set(names))
extra = sorted(set(names) - set(matrix))
if missing:
    err("matrix agents without a file: %s" % missing)
if extra:
    err("agent files not in the docs/agents.md matrix: %s" % extra)

# ---------- commands
cdir = os.path.join(proj, ".claude", "commands")
cfiles = sorted(f for f in os.listdir(cdir) if f.endswith(".md")) if os.path.isdir(cdir) else []
for f in cfiles:
    tag = ".claude/commands/" + f
    fm, body = frontmatter(os.path.join(cdir, f))
    if fm is None:
        err("%s: %s" % (tag, body)); continue
    if not fm.get("description"):
        err("%s: missing description" % tag)
    for k in ("allowed-tools", "agent", "context", "model", "hooks", "shell"):
        if k in fm:
            err("%s: key %r is not allowed (commands never widen authority or bypass the orchestrator)" % (tag, k))
    if not any(re.search(r"\b%s\b" % re.escape(a), body) for a in matrix):
        err("%s: body names no responsible agent from the matrix" % tag)

# ---------- hooks
hdir = os.path.join(proj, ".claude", "hooks")
for f in sorted(os.listdir(hdir)) if os.path.isdir(hdir) else []:
    p = os.path.join(hdir, f)
    if not f.endswith(".sh"):
        continue
    if not os.access(p, os.X_OK):
        err(".claude/hooks/%s: not executable" % f)
    r = subprocess.run(["bash", "-n", p], capture_output=True, text=True)
    if r.returncode != 0:
        err(".claude/hooks/%s: bash -n failed: %s" % (f, r.stderr.strip()))

# ---------- hook tests (.claude/hooks/tests/)
tdir = os.path.join(hdir, "tests")
TEST_RUNNER, TEST_CASES = "run-hook-tests.py", "cases.jsonl"
n_cases = 0
if not os.path.isdir(tdir):
    err(".claude/hooks/tests: directory is missing")
else:
    for req in (TEST_RUNNER, TEST_CASES):
        if not os.path.isfile(os.path.join(tdir, req)):
            err(".claude/hooks/tests/%s: missing" % req)
    if os.path.isfile(os.path.join(tdir, TEST_RUNNER)) and not os.access(os.path.join(tdir, TEST_RUNNER), os.X_OK):
        err(".claude/hooks/tests/%s: not executable" % TEST_RUNNER)
    for f in sorted(os.listdir(tdir)):
        p = os.path.join(tdir, f)
        tag = ".claude/hooks/tests/" + f
        if not os.path.isfile(p):
            continue
        if f.endswith(".sh"):
            if not os.access(p, os.X_OK):
                err("%s: not executable" % tag)
            r = subprocess.run(["bash", "-n", p], capture_output=True, text=True)
            if r.returncode != 0:
                err("%s: bash -n failed: %s" % (tag, r.stderr.strip()))
        elif f.endswith(".py"):
            try:
                compile(open(p, encoding="utf-8").read(), p, "exec")
            except SyntaxError as e:
                err("%s: Python syntax error at line %s: %s" % (tag, e.lineno, e.msg))
        elif f.endswith(".json"):
            try:
                json.load(open(p, encoding="utf-8"))
            except Exception as e:
                err("%s: JSON parse error: %s" % (tag, e))
        elif f.endswith(".jsonl"):
            ids = set()
            for ln, line in enumerate(open(p, encoding="utf-8"), 1):
                s = line.strip()
                if not s or s.startswith("//"):
                    continue
                try:
                    c = json.loads(s)
                except Exception as e:
                    err("%s:%d: JSON parse error: %s" % (tag, ln, e)); continue
                if not isinstance(c, dict):
                    err("%s:%d: a case must be a JSON object" % (tag, ln)); continue
                missing_keys = [k for k in ("id", "hook", "class", "description", "expect") if k not in c]
                if missing_keys:
                    err("%s:%d: missing %s" % (tag, ln, ", ".join(missing_keys)))
                if ("input" in c) == ("raw_input" in c):
                    err("%s:%d: needs exactly one of input or raw_input" % (tag, ln))
                if c.get("status") == "open" and "before" not in c:
                    err("%s:%d: open case without `before`" % (tag, ln))
                if c.get("id") in ids:
                    err("%s:%d: duplicate id %r" % (tag, ln, c.get("id")))
                ids.add(c.get("id"))
                n_cases += 1

# ---------- JSON
for rel in (".claude/settings.json", ".mcp.json"):
    p = os.path.join(proj, rel)
    if not os.path.exists(p):
        notes.append("%s does not exist" % rel); continue
    try:
        obj = json.load(open(p, encoding="utf-8"))
    except Exception as e:
        err("%s: JSON parse error: %s" % (rel, e)); continue
    if rel == ".claude/settings.json":
        for event, groups in (obj.get("hooks") or {}).items():
            for g in groups:
                for h in g.get("hooks", []):
                    for ref in re.findall(r"\.claude/hooks/[A-Za-z0-9._-]+", h.get("command", "")):
                        hp = os.path.join(proj, ref)
                        if not os.path.isfile(hp):
                            err("settings.json %s references missing %s" % (event, ref))
                        elif not os.access(hp, os.X_OK):
                            err("settings.json %s references non-executable %s" % (event, ref))

for n in notes:
    print("note: " + n)
if errors:
    out = sys.stderr if mode == "hook" else sys.stdout
    out.write("validate-agent-files: %d failure(s)\n" % len(errors))
    for e in errors:
        out.write("FAIL " + e + "\n")
    sys.exit(2 if mode == "hook" else 1)
print("validate-agent-files: OK (%d agents, %d commands, matrix rows %d, hook test cases %d)" % (
    len(files), len(cfiles), len(matrix), n_cases))
sys.exit(0)
PY

exec python3 -I -c "$VALIDATE_PY"
