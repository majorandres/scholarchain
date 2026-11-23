#!/usr/bin/env bash
# ScholarChain PreToolUse guard (constitutional; owner: factory-engineer).
#
# Registered in .claude/settings.json on PreToolUse for:
#   Bash, Write, Edit, MultiEdit, NotebookEdit, Read, Grep, Glob, mcp__aws-api__.*,
#   mcp__terraform__.*
# with onFailure "block", so a guard that cannot start or times out blocks the call.
# The terraform MCP server's execution tools are blocked for every actor (T1, X2). Only its
# documentation search tools pass.
#
# Input: the hook JSON on stdin (Claude Code 2.1.316): tool_name, tool_input, cwd,
# agent_id (present only inside a subagent), agent_type (subagent name).
# Output: exit 0 allows the call. Exit 2 blocks it, and stderr explains what was blocked,
# which class matched, and who must act. Unparseable input is blocked (fail closed).
#
# What it is: a lexical filter, one layer of defense in depth. It is not a shell parser, and it
# cannot see what a script or an interpreter (python -c, node -e, perl -e, awk system(), ...)
# does once it runs. The backstops are the default-mode permission prompts (settings.json
# allowlists no write command), the settings.json deny rules, and read-only IAM on
# scholarchain-ro. docs/agents.md, "Guard rules and known limits", lists the rules below and
# every known limit and false block.
#
# Classes: DT explicit deny table (checked first; one row per destructive Git, Neptune,
# DynamoDB and S3 Vectors category, plus the Windows or module launcher row for git.exe,
# aws.exe and python -m awscli, follow-up 02 HK-7; see DENY_TABLE); G1 general hazards;
# T1 Terraform apply, destroy and state; P1 push and force push,
# P2 git mutation, P3 gh mutation; S1, A1-A3, E1 destructive AWS, IAM, policy and EMR; F1 AWS
# profile separation; K1 secret reads, K2 environment and secret prints, K3 read roots; M1 test
# marker and local settings; C1 constitutional files; W1-W4 write fences; X1 indirect
# execution; X2 terraform MCP execution; D1 destructive database statements; J1, J2 fail closed.
#
# Read, Grep and Glob (K1, K3; repair-05 fix 1): the target is resolved with realpath and must
# lie inside a read root; secret names are checked on the raw and the resolved path.
# Bash secret reads (K1; fix 5, X-b13, X-b16): arguments are matched against the secret names;
# a glob or ~ argument is expanded and checked (a leading dot must be matched explicitly, and
# non-dot names count only when a matching file exists); a bare secret name counts only when
# such a file exists in a directory the command may run in; git-credential* commands block.
# Secret prints (K2): bare env, printenv, set, export -p and compgen -v/-e; every -p form of
# declare, typeset, local, export and readonly; bare declare -x; any ${!...}; and a $NAME or
# ${NAME} whose name is GITHUB_PERSONAL_ACCESS_TOKEN or GITHUB_MCP_AUTHORIZATION
# (SECRET_VAR_NAMES) or contains TOKEN, SECRET, PASSWORD, PASSWD, API_KEY, APIKEY, ACCESS_KEY
# or PRIVATE_KEY, after quotes are removed.
# Indirection (fix 4, decision E3): $ or a backtick in git's subcommand, terraform's
# subcommand, or aws's service or operation blocks; git -c and --config-env block; git run as a
# command must use an allowed inspection subcommand (GIT_ALLOWED); xargs may not feed git,
# terraform or aws; AWS_PROFILE may not be removed or overridden.
# Shell strings (X1, decision X-cl-A): for every actor, eval as a command word blocks, and so
# does sh, bash, dash, zsh or ksh (by name or absolute path) as a command word with a -c
# option in any cluster (-c, -lc, -ec). The command word is the first word of a segment after
# VAR=value assignments and WRAPPERS (sudo, env, xargs, timeout, nice, ...) with the dash
# options that follow them. A -c string is blocked rather than analysed, because the
# write-target, K2 command-word and eval checks never look inside it. `bash FILE` and
# `bash -n FILE` stay allowed. Not covered (known limit 1 in docs/agents.md): an eval or shell
# that another program starts (find -exec, ssh, parallel), one after a wrapper option with a
# separate value (xargs -n 1, sudo -u USER, nice -n 5), other shells, and interpreters.
# Also not covered (known limits 8 and 9 in docs/agents.md; follow-up 02, HK-3 and HK-4): the
# Neptune fast-reset HTTP form is matched only by the literal action names in the command
# text, so a request body read from a file (curl --data-binary @reset.json) or a URL-encoded
# action (initiate%44atabaseReset) passes; and an alias defined on an earlier line
# (shopt -s expand_aliases, alias gp='git push', then gp -f origin main) is expanded by bash,
# while the guard sees only the alias name and the quoted definition as one word.
#
# Quoting policy: two views of the text. (1) The phrase checks and the command-word checks
# (DT, G1, T1, P1-P3, F1, S1, A1-A3, E1, D1, M1, X1, and K1 and K2 for Bash, including the $NAME
# secret-variable rule and the git subcommand list) read the command after quotes and
# backslashes are removed. Where they need segments, the text is split at ; & | ( ),
# newlines, backticks and $( (the $-in-command-word part of the indirection check splits only
# at ; & | and newlines).
# A phrase rule therefore matches inside quotes, so
# `echo 'terraform destroy'` is blocked. A separator inside quotes starts a new segment, so
# `grep 'a|eval'` puts eval in command position and is blocked. A guarded word inside quotes
# with no separator before it is an argument: `echo 'eval is a word'` passes, and in
# `bash -c 'declare -p X'` the command word is bash, which is why a shell -c string is
# blocked as a whole (X-cl-A). (2) Write targets come from a lexer that keeps quotes, so a
# quoted string is one word and a redirect inside it is never a target. Use the Grep tool,
# not Bash grep, to search for guarded phrases.
#
# Bash write targets (W1-W4, C1, M1; heuristic). The command is split at unquoted newlines
# (decision E-c2-4) and at ; & | ( ), and lexed with quotes kept. Targets come from every
# redirect (>, >>, >|, &>, &>>, >&WORD, N>FILE and <>; a descriptor written against the
# operator, as in 2>, is not a target) and from tee, touch, rm, unlink, shred, mkdir, rmdir,
# cp, mv, install and ln (-t DIR, -tDIR, --target-directory=DIR, or the last operand), rsync,
# scp, truncate, chmod, chown, chgrp, setfacl, sed -i, perl -i, dd of=, tar (-C, or x into
# the cwd), unzip, curl (-o, -O, --output, -D, --dump-header, --trace, --trace-ascii,
# --output-dir) and wget (-O, -o, -a, -P and their long forms). A target with $, a backtick, a
# glob metacharacter or a brace blocks (W4). A target that is, or may become, a directory
# blocks when a path owned by someone else lies at or below it (fix 2; mkdir and rmdir are
# exempt). A literal `cd DIR` or `pushd DIR` earlier in the line is followed (X-b15); a
# directory change the guard cannot follow (an expansion in the argument, cd -, popd, a
# wrapper, CDPATH, or a pipeline, subshell, ||, &, newline, brace group or substitution in the
# line) makes relative targets W4 and makes bare-name and relative-glob reads K1.
#
# Tests: .claude/hooks/tests/run-hook-tests.py pipes each hook-input JSON case in
# .claude/hooks/tests/cases.jsonl into this script and compares the exit code. It never runs a
# case's command. Run it after every change to this file.
set -euo pipefail

if ! command -v python3 >/dev/null 2>&1; then
  echo "BLOCKED by .claude/hooks/guard-dangerous.sh: python3 is not available, so the guard cannot evaluate this tool call (fail closed). A human must install python3 or perform the operation manually." >&2
  exit 2
fi

read -r -d '' GUARD_PY <<'PY' || true
import fnmatch, glob, json, os, re, shlex, sys, urllib.parse

HOOK = ".claude/hooks/guard-dangerous.sh"
RO_PROFILE = "scholarchain-ro"

def block(cls, what, why, action):
    sys.stderr.write(
        "BLOCKED by %s\n"
        "What: %s\n"
        "Class: %s\n"
        "Why: %s\n"
        "Action: %s\n"
        "Do not retry or work around this block. Report it as STATUS: BLOCKED-ON with this "
        "message as evidence.\n" % (HOOK, what, cls, why, action))
    sys.exit(2)

HUMAN = ("A human must perform this operation, if it is needed at all, in a separate "
         "terminal outside the agent session.")
# awslabs.terraform-mcp-server 1.0.18 tools that only read public documentation.
TF_MCP_DOC_TOOLS = {"SearchAwsProviderDocs", "SearchAwsccProviderDocs",
                    "SearchSpecificAwsIaModules", "SearchUserProvidedModule"}
HUMAN_ADMIN = ("A human must perform this operation, if it is needed at all, in a separate "
               "terminal with the admin profile, after review.")

# ---------------------------------------------------------------- input (fail closed)
raw = sys.stdin.read()
try:
    data = json.loads(raw)
except Exception:
    block("J1 unparseable-input", "a tool call whose hook input is not valid JSON",
          "the guard cannot tell what the call does, so it fails closed",
          "A human must check the Claude Code hook input format. " + HUMAN)
if not isinstance(data, dict):
    block("J1 unparseable-input", "hook input that is not a JSON object",
          "the guard fails closed", HUMAN)
tool = data.get("tool_name")
ti = data.get("tool_input")
if not isinstance(tool, str) or not tool or not isinstance(ti, dict):
    block("J1 unparseable-input", "hook input without tool_name or tool_input",
          "the guard fails closed", HUMAN)

agent_id = data.get("agent_id")
agent_type = data.get("agent_type") if isinstance(data.get("agent_type"), str) else ""
is_sub = isinstance(agent_id, str) and agent_id != ""
actor = agent_type if is_sub else "main-thread"
cwd = data.get("cwd") if isinstance(data.get("cwd"), str) and data.get("cwd") else os.getcwd()
proj = os.environ.get("CLAUDE_PROJECT_DIR") or cwd
proj = os.path.realpath(proj)
home = os.path.expanduser("~")

# ---------------------------------------------------------------- ownership (docs/agents.md)
CONSTITUTIONAL = ["CLAUDE.md", "docs/agents.md", ".mcp.json", ".claude/agents/**",
                  ".claude/hooks/**", ".claude/commands/**", ".claude/settings.json"]
PROTECTED = {".claude/.last-test-run": "only the sbt markTestRun task writes the test marker",
             ".claude/settings.local.json": "human-local permission file; no agent writes it"}
# Write fences keyed on agent_type: (allowed globs, excluded globs). Mirrors the path
# ownership map in docs/agents.md. dependency-updater's fence is exactly the version ledger
# fixed by repair-06 (R2).
FENCES = {
    "factory-engineer": (CONSTITUTIONAL, []),
    "build-engineer": (["build.sbt", "project/**", ".scalafmt.conf", ".gitignore",
                        "compose.yaml", "docker-compose*.yml"], []),
    "dataset-engineer": (["datasets/**"], []),
    "domain-engineer": (["modules/core/**"], []),
    "hadoop-engineer": (["modules/hadoop/**"], []),
    "entity-resolution-engineer": (["modules/entity-resolution/**"], []),
    "spark-engineer": (["modules/spark/**"], []),
    "storage-engineer": (["modules/storage/**"], []),
    "rag-engineer": (["modules/rag/**", "prompts/**"], []),
    "service-engineer": (["modules/services/**"], []),
    "test-engineer": (["tests/**"], []),
    "code-reviewer": ([], []),
    "infra-engineer": (["infra/terraform/**", "scripts/**", ".github/workflows/**"], []),
    "deploy-engineer": (["reports/deployments/**"], []),
    "experiment-engineer": (["experiments/**", "load-tests/**"], []),
    "documentation-engineer": (["README.md", "docs/**", "reports/**"],
                               ["docs/agents.md", "docs/agent-runs/**", "docs/incidents/**",
                                "reports/deployments/**"]),
    "incident-responder": (["docs/incidents/**"], []),
    "dependency-updater": (["project/Dependencies.scala"], []),
}
MAIN_THREAD_FENCE = ["docs/agent-runs/phase-*/**"]
# Exact paths that R2 splits inside the file: build-engineer owns the structure and
# dependency-updater owns only the version string values. The guard fences by path, so both
# co-owners may write the whole file. That a dependency-updater diff changes only version
# values is checked by code-reviewer, not here. For a co-owner, the other co-owner's claim
# on the path is not foreign (check_subtree). Every other actor stays fenced out.
SHARED = {"project/Dependencies.scala": ("build-engineer", "dependency-updater")}

def glob_re(g):
    out, i = "", 0
    while i < len(g):
        if g.startswith("/**", i) and i + 3 == len(g):
            out += "(/.*)?"; i += 3
        elif g.startswith("**", i):
            out += ".*"; i += 2
        elif g[i] == "*":
            out += "[^/]*"; i += 1
        elif g[i] == "?":
            out += "[^/]"; i += 1
        else:
            out += re.escape(g[i]); i += 1
    return re.compile("^" + out + "$")

def matches(rel, globs):
    return any(glob_re(g).match(rel) for g in globs)

def owner_of(rel):
    if matches(rel, CONSTITUTIONAL):
        return "factory-engineer"
    if rel in PROTECTED:
        return "no agent (" + PROTECTED[rel] + ")"
    if rel in SHARED:
        return "build-engineer (structure) or dependency-updater (version values only), per R2"
    if matches(rel, ["docs/agent-runs/**"]):
        return "human (the orchestrator saves evidence under docs/agent-runs/phase-*/)"
    found = [a for a, (inc, exc) in FENCES.items()
             if a != "factory-engineer" and matches(rel, inc) and not matches(rel, exc)]
    if len(found) == 1:
        return found[0]
    return "ambiguous or unowned (route to factory-engineer for a path-map amendment)"

# Directory targets (repair-05 fix 2). A write, copy, move or delete target T is allowed only
# when T is inside the actor's fence AND no path owned by anyone else lies at or below T, for
# every actor. "Anyone else" is every row of the ownership tables above whose owner is not the
# actor: the constitutional files, the two protected files, docs/agent-runs/** (human; the main
# thread's own docs/agent-runs/phase-*/** is excepted for the main thread), and every agent
# fence with its exclusions. The test is static, on the ownership globs, so it does not depend
# on which paths exist today.
def seg_match(gsegs, tsegs):
    """True when the glob segments gsegs can match the path segments tsegs or a path below
    them. A segment containing ** matches any number of segments (fail closed)."""
    if not tsegs:
        return True
    if not gsegs:
        return False
    if "**" in gsegs[0]:
        return seg_match(gsegs[1:], tsegs) or seg_match(gsegs, tsegs[1:])
    return fnmatch.fnmatchcase(tsegs[0], gsegs[0]) and seg_match(gsegs[1:], tsegs[1:])

def covers(g, tsegs):
    """True when the exclusion glob g owns T and everything below it: g is `PREFIX/**` (or an
    exact path) and PREFIX matches T or an ancestor of T."""
    gs = g.split("/")
    if gs[-1] == "**":
        pre = gs[:-1]
    elif any(m in g for m in "*?["):
        return False
    else:
        pre = gs
    if len(pre) > len(tsegs) or any("**" in x for x in pre):
        return False
    return all(fnmatch.fnmatchcase(t, p) for t, p in zip(tsegs, pre))

def foreign_rows():
    """(owner, include globs, exclude globs) for every owner other than the actor."""
    rows = [("factory-engineer", CONSTITUTIONAL, [])]
    rows += [("no agent: " + why, [p], []) for p, why in PROTECTED.items()]
    rows.append(("human", ["docs/agent-runs/**"], [] if is_sub else MAIN_THREAD_FENCE))
    rows += [(a, inc, exc) for a, (inc, exc) in FENCES.items() if a != "factory-engineer"]
    me = agent_type if is_sub else None
    # A co-owner's shared path (SHARED, R2) is not foreign to the other co-owner: drop it
    # from the other co-owner's include globs and add it to that row's exclusions.
    mine = [p for p, owners in SHARED.items() if me in owners]
    if mine:
        rows = [(o, [g for g in inc if g not in mine], exc + mine) for o, inc, exc in rows]
    return [r for r in rows if r[0] != me]

def check_subtree(rel, absp, raw, what):
    """Block when another owner's path lies at or below rel. An existing regular file has
    nothing below it; anything else (a directory, a trailing slash, a path that does not exist
    yet and so may be created as a directory, or an error) is treated as a directory."""
    tsegs = rel.split("/")
    try:
        deep = raw.endswith("/") or raw.endswith("/.") or os.path.isdir(absp) or \
            not os.path.lexists(absp)
    except Exception:
        deep = True
    hits = []
    for owner, inc, exc in foreign_rows():
        for g in inc:
            if deep:
                hit = seg_match(g.split("/"), tsegs) and not any(covers(e, tsegs) for e in exc)
            else:
                hit = bool(glob_re(g).match(rel)) and not matches(rel, exc)
            if hit:
                hits.append("%s (%s)" % (g, owner))
    if hits:
        block("W1 path-fence (%s, directory target; repair-05 fix 2)" % actor, what,
              "paths owned by others lie at or below this target: %s" % "; ".join(hits),
              "Name a narrower target that holds only your own paths, or return BLOCKED-ON "
              "the owner through the orchestrator.")

# ---------------------------------------------------------------- paths
def expand(tok):
    t = tok
    for v in ("${HOME}", "$HOME"):
        t = t.replace(v, home)
    for v in ("${CLAUDE_PROJECT_DIR}", "$CLAUDE_PROJECT_DIR"):
        t = t.replace(v, proj)
    if t == "~" or t.startswith("~/"):
        t = home + t[1:]
    return t

def resolve(p, base):
    p = expand(p)
    if not os.path.isabs(p):
        p = os.path.join(base, p)
    return os.path.realpath(p)

def rel_to_proj(absp):
    if absp == proj:
        return "."
    if absp.startswith(proj + os.sep):
        return absp[len(proj) + 1:]
    return None

SECRET_SUFFIXES = (".pem", ".key", ".p12", ".pfx", ".jks", ".keystore", ".tfstate",
                   ".tfstate.backup")
# Exact secret names (lower case; matched case-insensitively, everywhere). Decision E list plus
# repair-05 fix 1b: .netrc, .git-credentials, .pgpass, ~/.claude/.credentials.json.
SECRET_NAMES = {"id_rsa", "id_dsa", "id_ecdsa", "id_ed25519", ".netrc", "_netrc", ".pgpass",
                ".git-credentials", "credentials", ".credentials.json"}
KEY_NAMES = ("id_rsa", "id_dsa", "id_ecdsa", "id_ed25519")
GLOB_META = "*?["

def static_prefix(s):
    """The leading path of s up to (not including) its first component with a glob
    metacharacter, and the components after it. "/" or "." when nothing is static."""
    comps = s.split("/")
    k = next((i for i, c in enumerate(comps) if any(m in c for m in GLOB_META)), len(comps))
    pre = "/".join(comps[:k]) or ("/" if s.startswith("/") else ".")
    return pre, comps[k:]

def inside_repo(s, base):
    """True when s (a path or glob pattern) lies inside the repository root. A glob pattern is
    judged by its static prefix. Anything that cannot be resolved counts as outside."""
    try:
        pre, _ = static_prefix(s) if any(m in s for m in GLOB_META) else (s, [])
        return rel_to_proj(resolve(pre, base)) is not None
    except Exception:
        return False

# Reference read roots (decision X-b3): the course specification and tutorial checkouts. The
# E2 in-repository exemption for non-dot *credential* names also applies inside them.
REF_ROOTS = ("/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain",
             "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial")

def inside_ref_roots(s, base):
    """True when s (a path or glob pattern, judged like inside_repo) lies inside a reference
    read root. The roots are compared literally. Anything unresolvable counts as outside."""
    try:
        pre, _ = static_prefix(s) if any(m in s for m in GLOB_META) else (s, [])
        rp = resolve(pre, base)
    except Exception:
        return False
    return any(rp == r or rp.startswith(r + "/") for r in REF_ROOTS)

def is_secret(path_like, base):
    """Decision E paths plus repair-05 fix 1b (decision E2). Works on concrete paths and on
    glob patterns. Name comparisons are case-insensitive, except the one below.
    - The exact names, suffixes and directories below apply everywhere.
    - The `credentials.*` prefix rule is case-sensitive inside the repository and inside
      the two reference read roots (credentials.json is secret, Credentials.scala is not),
      and case-insensitive everywhere else (decisions X-b2 and X-b8).
    - A name containing "credential" is secret when it is dot-prefixed (anywhere), or when
      the path lies outside the repository and outside the two reference read roots (E2,
      X-b3). Inside them a non-dot name such as CredentialsProvider.scala stays allowed."""
    s = expand(path_like).replace("\\", "/")
    parts = [x for x in s.split("/") if x not in ("", ".")]
    if not parts:
        return False
    low = [x.lower() for x in parts]
    in_repo = inside_repo(s, base)
    in_ref = inside_ref_roots(s, base)
    if ".aws" in low or ".ssh" in low or ".kube" in low:
        return True
    name = low[-1]
    bare = name.lstrip("*")
    if name.startswith(".env") or bare.startswith(".env"):
        return True
    if name.endswith(SECRET_SUFFIXES) or name.rstrip("*").endswith(SECRET_SUFFIXES):
        return True
    cred_prefix = parts[-1].startswith("credentials.") if (in_repo or in_ref) \
        else name.startswith("credentials.")
    if name in SECRET_NAMES or cred_prefix or \
            any(name.startswith(n + ".") for n in KEY_NAMES):
        return True
    if len(low) >= 2 and low[-2] == ".docker" and name == "config.json":
        return True
    if len(low) >= 2 and low[-2] == "gh" and name == "hosts.yml":
        return True
    if any(low[k] == ".config" and low[k + 1] == "gh" for k in range(len(low) - 1)):
        return True
    if any(x.startswith(".") and "credential" in x for x in low):
        return True
    if any("credential" in x for x in low) and not in_repo and not in_ref:
        return True
    if len(low) >= 3 and low[0] == "proc" and name == "environ":
        return True
    # repository-root secrets/**
    try:
        absp = resolve(s, base) if not any(c in s for c in "*?[") else None
    except Exception:
        absp = None
    if absp:
        rel = rel_to_proj(absp)
        if rel and (rel == "secrets" or rel.startswith("secrets/")):
            return True
    elif (not s.startswith("/") and parts[0] == "secrets") or \
            s.startswith(proj + "/secrets/"):
        return True
    return False

# Glob and ~ arguments (repair-05 fix 5, finding 5). For a Bash argument that contains a glob
# metacharacter or starts with ~: (1) ~ is expanded; (2) the pattern is matched against the
# protected paths and names with bash pathname rules, so a leading dot must be matched
# explicitly (`*` never matches `.env`); (3) the pattern is expanded with glob in every
# directory the command may run in (X-b15), and each result is checked with is_secret. Any hit
# blocks. Step 2 checks the secret directories, the dot-prefixed secret names, and the fixed
# secret paths below. Non-dot names (credentials, id_rsa, *.pem, ...) are caught by step 3 when
# such a file exists, the same rule decision X-b13 set for bare names, so `ls *` stays usable.
SECRET_DIRS = (".aws", ".ssh", ".kube")
DOT_SECRET_NAMES = (".env", ".env.local", ".netrc", ".pgpass", ".git-credentials",
                    ".credentials.json", ".credentials", ".credential")
GLOB_CAP = 10000

def secret_samples():
    h = home.rstrip("/")
    return [h + x for x in ("/.aws/credentials", "/.aws/config", "/.ssh/id_rsa",
                            "/.ssh/id_ed25519", "/.kube/config", "/.netrc", "/.git-credentials",
                            "/.pgpass", "/.config/gh/hosts.yml", "/.config/gh/config.yml",
                            "/.docker/config.json", "/.claude/.credentials.json")] + \
        [proj + "/.env"]   # repository secrets/** is a non-dot name: step 3 catches it

def bash_pat(p):
    """The fnmatch spelling of a bash glob: bash's [^...] negation is fnmatch's [!...]."""
    return p.replace("[^", "[!")

def seg_hits(name, pat):
    """True when the bash glob segment pat can match the file name `name`. A leading dot must be
    matched explicitly; a leading bracket is allowed to match it (fail closed). Case-insensitive
    (fail closed: bash itself is case-sensitive)."""
    if name.startswith(".") and pat[:1] in ("*", "?"):
        return False
    return fnmatch.fnmatchcase(name.lower(), bash_pat(pat).lower())

def glob_pattern_hit(pabs):
    """Step 2 on an absolute, normalised pattern. Returns a reason or None."""
    segs = [x for x in pabs.split("/") if x]
    for x in segs:
        if any(m in x for m in GLOB_META):
            for d in SECRET_DIRS:
                if seg_hits(d, x):
                    return "the pattern segment %r can match the %s directory" % (x, d)
    if segs and any(m in segs[-1] for m in GLOB_META):
        for n in DOT_SECRET_NAMES:
            if seg_hits(n, segs[-1]):
                return "the pattern %r can match the secret name %s" % (segs[-1], n)
    for sp in secret_samples():
        ss = [x for x in sp.split("/") if x]
        if len(segs) >= len(ss) and all(seg_hits(n, p) for n, p in zip(ss, segs)):
            return "the pattern can match the protected path %s" % sp
    return None

def check_glob_arg(piece, dirs, unknown, what):
    """Fix 5 steps 1 to 3 for one Bash argument piece. dirs is the set of directories the
    command may run in; unknown means a directory change could not be resolved (X-b15)."""
    def k1(detail):
        block("K1 secret-read (repair-05 fix 5: glob or ~ argument; floor 4)", what, detail,
              "Name the file literally. Secret and credential files are never read by agents. "
              + HUMAN)
    p = os.path.expanduser(piece) if piece.startswith("~") else piece
    if not any(m in p for m in GLOB_META):
        if p != piece and is_secret(p, cwd):
            k1("%r expands to the secret path %s" % (piece, p))
        return
    if os.path.isabs(p):
        bases = [None]
    elif unknown or not dirs:
        k1("the relative glob %r cannot be checked, because the directory it expands in "
           "cannot be resolved (fail closed; decisions X-b14 and X-b15)" % piece)
    else:
        bases = sorted(dirs)
    for b in bases:
        full = os.path.normpath(p if b is None else os.path.join(b, p))
        hit = glob_pattern_hit(full)
        if hit:
            k1("%r: %s" % (piece, hit))
        n = 0
        for r in glob.iglob(bash_pat(full)):
            n += 1
            if n > GLOB_CAP:
                k1("%r expands to more than %d paths, too many to check (fail closed)"
                   % (piece, GLOB_CAP))
            if is_secret(r, b or cwd) or is_secret(os.path.realpath(r), b or cwd):
                k1("%r expands to the secret path %s" % (piece, r))

# Read roots (repair-05 fix 1a, decision E1). Read, Grep and Glob may reach only these
# directories, for every actor including the main thread. The target is resolved with
# realpath first, so `..` and symlinks are followed before the check. The roots themselves are
# compared literally, NOT resolved, so replacing a root with a symlink cannot widen it.
READ_ROOTS = (proj,
              "/mnt/c/Users/junio/Desktop/cs441_project/ScholarChain",
              "/mnt/c/Users/junio/Desktop/cs441_project/AgenticScalaAppTutorial",
              "/tmp/claude-1001")
# Decision E6 / X-b1: Claude Code's saved large tool outputs for this project, for every actor.
# The one wildcard is exactly one path component (a session directory); it never matches "/".
# Matched against the realpath of the target. Session transcripts (*.jsonl directly under the
# project directory), subagents/ and everything else under ~/.claude stay outside every root.
READ_ROOT_PATTERNS = (
    re.compile(r"^/home/majorandres/\.claude/projects/-home-majorandres-scholarchain/"
               r"[^/]+/tool-results(?:/.*)?\Z", re.S),)

def resolve_read(p, base):
    """realpath of a Read/Grep/Glob target. Raises (so the caller fails closed) when a
    relative path has no absolute working directory, or on a symlink loop or other error."""
    p = expand(p)
    if not os.path.isabs(p):
        if not base:
            raise ValueError("relative path %r and no absolute cwd in the hook input" % p)
        p = os.path.join(base, p)
    try:
        return os.path.realpath(p, strict=True)
    except (FileNotFoundError, NotADirectoryError):
        # A path that does not exist (yet): resolve every existing component.
        return os.path.realpath(p)

def in_read_roots(absp):
    # A root that is empty or "/" (for example a missing project directory) is ignored, so it
    # cannot open the whole filesystem.
    return any(absp == r or absp.startswith(r + "/")
               for r in (x.rstrip("/") for x in READ_ROOTS) if r) or \
        any(rx.match(absp) for rx in READ_ROOT_PATTERNS)

def check_read(tool):
    """Read, Grep and Glob: secret names on the raw values, then on the resolved target, then
    the read roots. Grep and Glob without a path search the hook input's cwd."""
    keys = {"Read": ("file_path",), "Grep": ("path", "glob"), "Glob": ("path", "pattern")}[tool]
    for key in keys:
        v = ti.get(key)
        if isinstance(v, str) and v and is_secret(v, cwd):
            block("K1 secret-read (decision E and floor 4)", "%s of %s (actor: %s)" % (tool, v, actor),
                  "secret and credential paths are never read by agents", HUMAN)
    in_cwd = data.get("cwd")
    base = in_cwd if isinstance(in_cwd, str) and os.path.isabs(in_cwd) else None
    v = ti.get("file_path" if tool == "Read" else "path")
    target = v if isinstance(v, str) and v else (base if tool != "Read" else None)
    shown = target if target else "(no path)"
    def k3(why):
        block("K3 read-root (repair-05 fix 1a, decision E1)",
              "%s of %s (actor: %s)" % (tool, shown, actor), why,
              "Read only inside the repository, the course specification checkout, the tutorial "
              "checkout, /tmp/claude-1001/, or ~/.claude/projects/-home-majorandres-scholarchain/"
              "<session>/tool-results/. If your role needs another read root, return "
              "BLOCKED-ON factory-engineer; a human ratifies any new root.")
    if not target:
        k3("the target cannot be resolved: no path, and no absolute cwd in the hook input "
           "(fail closed)")
    targets = [target]
    if tool == "Glob":
        pat = ti.get("pattern")
        if isinstance(pat, str) and pat:
            pre, rest = static_prefix(expand(pat))
            if ".." in rest:
                k3("the Glob pattern %r has '..' after a wildcard, so where it reaches cannot "
                   "be resolved statically (fail closed)" % pat)
            if pre not in (".", ""):
                targets.append(pre if os.path.isabs(pre) else os.path.join(target, pre))
    for t in targets:
        try:
            rp = resolve_read(t, base)
        except Exception as e:
            k3("the target cannot be resolved (%s: %s), so the guard fails closed"
               % (type(e).__name__, e))
        if is_secret(rp, base or proj):
            block("K1 secret-read (decision E and floor 4)",
                  "%s of %s, which resolves to %s (actor: %s)" % (tool, shown, rp, actor),
                  "secret and credential paths are never read by agents, including through "
                  "symlinks", HUMAN)
        if not in_read_roots(rp):
            k3("%s resolves outside every read root" % rp)

def check_write_path(p, base, via, subtree=True):
    """subtree=False only for mkdir and rmdir, which cannot write, replace or delete anything
    below their target. Every other write also gets the fix 2 directory-target check."""
    absp = resolve(p, base)
    what = "%s to %s (actor: %s)" % (via, absp, actor)
    def allow():
        if subtree:
            check_subtree(rel, absp, p, what)
    if is_secret(p, base) or is_secret(absp, base):
        block("K1 secret-path (decision E)", what,
              "secret and credential files are never written or read by agents",
              HUMAN)
    rel = rel_to_proj(absp)
    if rel is None:
        if absp == "/tmp" or absp.startswith("/tmp/") or \
                absp in ("/dev/null", "/dev/stdout", "/dev/stderr") or absp.startswith("/dev/fd/"):
            return
        block("W3 write-outside-repository", what,
              "agents write only inside the repository (and under /tmp for scratch files)",
              HUMAN)
    if rel == ".":
        block("G1 general-hazard (repository root)", what,
              "writing, moving, or deleting the repository root itself", HUMAN)
    if rel == ".git" or rel.startswith(".git/"):
        block("P2 git-internals", what, "agents never modify .git", HUMAN)
    if rel in PROTECTED:
        block("M1 protected-generated-file (requirement c)", what, PROTECTED[rel],
              "Run `sbt check`; its markTestRun task updates the marker after tests pass. "
              "A human edits .claude/settings.local.json by hand if needed.")
    if matches(rel, CONSTITUTIONAL):
        if is_sub and agent_type == "factory-engineer":
            return allow()
        block("C1 constitutional-file (decision G)", what,
              "only the factory-engineer subagent prepares changes to constitutional files",
              "Return BLOCKED-ON factory-engineer through the orchestrator. Changes take "
              "effect only after human ratification and a session restart.")
    if matches(rel, ["docs/agent-runs/**"]):
        if not is_sub and matches(rel, MAIN_THREAD_FENCE):
            return allow()
        block("W2 agent-run-evidence (requirement d)", what,
              "docs/agent-runs/** is human-owned evidence. Only the orchestrator (main "
              "thread) saves reports, and only under docs/agent-runs/phase-*/",
              "Return the report as text. The orchestrator archives it.")
    if not is_sub:
        if matches(rel, MAIN_THREAD_FENCE):
            return allow()
        block("W1 path-fence (main thread)", what,
              "the orchestrator does not do specialist work inline",
              "Route the change to its owner through a work order: %s." % owner_of(rel))
    fence = FENCES.get(agent_type)
    if fence is None:
        block("W1 path-fence (unknown agent type)", what,
              "agent type %r has no row in the ownership map, so it may not write in the "
              "repository" % agent_type,
              "Use a ScholarChain agent. Owner of this path: %s." % owner_of(rel))
    inc, exc = fence
    if matches(rel, inc) and not matches(rel, exc):
        if agent_type == "dependency-updater" and via != "Edit":
            block("W1 path-fence (dependency-updater, Edit only; R2)", what,
                  "dependency-updater changes version values in the ledger with the Edit tool "
                  "only. It never creates, replaces, moves or deletes the file, and never "
                  "writes through the shell",
                  "Use Edit to replace the version string value, or return BLOCKED-ON "
                  "build-engineer for any structural change.")
        return allow()
    block("W1 path-fence (%s)" % agent_type, what,
          "the path is outside %s's owned paths in docs/agents.md" % agent_type,
          "Return BLOCKED-ON %s through the orchestrator." % owner_of(rel))

# ---------------------------------------------------------------- command analysis
def normalize(cmd):
    c = cmd.replace("\\\n", " ")
    c = c.replace("'", "").replace('"', "").replace("\\", "")
    return c

SEP_RE = re.compile(r"\|\||&&|;|\||&|\n|\(|\)|`|\$\(")

def segments(text):
    return [s.strip() for s in SEP_RE.split(text) if s.strip()]

WRAPPERS = {"sudo", "env", "command", "builtin", "exec", "nohup", "time", "nice", "ionice",
            "stdbuf", "xargs", "timeout", "doas", "then", "do", "else", "if", "while",
            "until", "!", "{", "}"}

def words_of(seg):
    try:
        return shlex.split(seg, posix=True)
    except Exception:
        return seg.split()

def cmd_word(ws):
    i = 0
    while i < len(ws):
        w = ws[i]
        if re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", w):
            i += 1; continue
        if w in WRAPPERS:
            i += 1
            if w == "timeout" and i < len(ws) and re.match(r"^[0-9.]+[smhd]?$", ws[i]):
                i += 1
            while i < len(ws) and ws[i].startswith("-"):
                i += 1
            continue
        return w, i
    return "", len(ws)

# K2: commands that print the environment, or expand a secret-bearing variable. `env` and
# `set` stay usable as a launcher (`env VAR=x cmd`) and for shell options (`set -euo pipefail`).
SECRET_VAR_RE = re.compile(r"TOKEN|SECRET|PASSWORD|PASSWD|API_?KEY|ACCESS_KEY|PRIVATE_KEY", re.I)
# Exact secret-bearing names that the pattern above may not match. GITHUB_MCP_AUTHORIZATION
# (phase-07 side wave E2) holds the whole GitHub MCP Authorization header value, "Bearer "
# plus the token, and its name contains none of the words above.
SECRET_VAR_NAMES = frozenset(("GITHUB_PERSONAL_ACCESS_TOKEN", "GITHUB_MCP_AUTHORIZATION"))
K2_WRAPPERS = WRAPPERS - {"env"}

def k2_words(seg):
    ws = words_of(re.sub(r"(\d*[<>]+&?)", r" \1 ", seg))
    i = 0
    while i < len(ws):
        w = ws[i]
        if re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", w):
            i += 1; continue
        if w in K2_WRAPPERS:
            i += 1
            if w == "timeout" and i < len(ws) and re.match(r"^[0-9.]+[smhd]?$", ws[i]):
                i += 1
            while i < len(ws) and ws[i].startswith("-"):
                i += 1
            continue
        break
    return ws[i:]

def strip_redirs(args):
    out, skip = [], False
    for a in args:
        if skip:
            skip = False
            continue
        if re.match(r"^\d*[<>]+&?$", a):
            skip = True
            continue
        out.append(a)
    return out

def check_env_dump(norm, segs, what):
    def k2(detail):
        block("K2 env-dump (floor 4)", what, detail,
              "Do not print the environment or secret values. Name the variable you need in your "
              "report; a human checks its value in a separate terminal.")
    if re.search(r"/proc/[^/\s]+/environ\b", norm):
        k2("reading a process environment from /proc/*/environ")
    # Repair-05 fix 5: ${!NAME} and ${!PREFIX*} indirect expansion names the variable through
    # another one, so the name check below cannot see it.
    if "${!" in norm:
        k2("${!...} indirect expansion can print any variable, including a secret "
           "(repair-05 fix 5)")
    for m in re.finditer(r"\$\{?[#!]?([A-Za-z_][A-Za-z0-9_]*)", norm):
        name = m.group(1)
        if name.upper() in SECRET_VAR_NAMES or SECRET_VAR_RE.search(name):
            k2("the command expands the secret-bearing variable $%s" % name)
    for s in segs:
        ws = k2_words(s)
        if not ws:
            continue
        w = os.path.basename(ws[0])
        args = strip_redirs(ws[1:])
        if w == "env":
            j, launches = 0, False
            while j < len(args):
                a = args[j]
                if a in ("-S", "--split-string") or a.startswith("--split-string=") or \
                        (a.startswith("-S") and not a.startswith("--")):
                    launches = True
                    break
                if a in ("-u", "--unset", "-C", "--chdir"):
                    j += 2
                    continue
                if a.startswith("-") or re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", a):
                    j += 1
                    continue
                launches = True
                break
            if not launches:
                k2("env without a command to run prints the whole environment")
        elif w == "printenv":
            k2("printenv prints environment variables")
        elif w == "set" and not args:
            k2("set without arguments prints every shell variable")
        elif w in ("export", "readonly"):
            # Repair-05 fix 5: -p prints, with or without a name.
            if any(re.match(r"^-[A-Za-z]*p", a) for a in args):
                k2("%s -p prints variables, with or without a name (repair-05 fix 5)" % w)
            if not [a for a in args if not a.startswith("-")]:
                k2("%s without a name prints variables" % w)
        elif w in ("declare", "typeset", "local"):
            opts = "".join(a.lstrip("-+") for a in args if a[:1] in ("-", "+"))
            names = [a for a in args if a[:1] not in ("-", "+")]
            # Repair-05 fix 5: -p prints, with or without a name (`declare -p NAME`).
            if "p" in opts:
                k2("%s -p prints variables, with or without a name (repair-05 fix 5)" % w)
            if not names and not (opts and set(opts) <= set("fF")):
                k2("%s without a name prints variables" % w)
        elif w == "compgen":
            if any(re.match(r"^-[A-Za-z]*[ve]", a) for a in args) or \
                    any(args[k] == "-A" and k + 1 < len(args) and args[k + 1] in ("variable", "export")
                        for k in range(len(args))):
                k2("compgen listing variables")
        elif w == "ps" and args and not args[0].startswith("-") and re.match(r"^[A-Za-z]*e[A-Za-z]*$", args[0]):
            k2("ps with the BSD e option prints process environments")

# Write-target parsers (repair-05 fix 3). Option grammar follows GNU getopt: a short option
# that takes a value uses the rest of its cluster, or the next argument when the rest is
# empty, so -tDIR, -t DIR and -rt DIR are the same; long options accept =VALUE or a separate
# value, and an unambiguous abbreviation (e.g. --target=DIR) counts as the full name.
CP_FAMILY = ("cp", "mv", "install", "ln")
CP_SHORT_ARG = {"cp": "St", "mv": "St", "ln": "St", "install": "Stmgo"}
CP_LONG_ARG = {"cp": ("--suffix", "--no-preserve", "--sparse"), "mv": ("--suffix",),
               "ln": ("--suffix",),
               "install": ("--suffix", "--mode", "--owner", "--group", "--strip-program")}
CP_LONG_FLAG = {"install": ("--strip",)}

def cp_family_targets(b, args):
    """cp, mv, install, ln: every -t DIR, -tDIR or --target-directory[=]DIR value; without
    one, the last operand (the destination)."""
    tdirs, operands, i, done = [], [], 0, False
    while i < len(args):
        a = args[i]
        if done or a == "-" or not a.startswith("-"):
            operands.append(a)
        elif a == "--":
            done = True
        elif a.startswith("--"):
            name, eq, val = a.partition("=")
            if len(name) >= 3 and "--target-directory".startswith(name):
                if eq:
                    tdirs.append(val)
                elif i + 1 < len(args):
                    tdirs.append(args[i + 1])
                    i += 1
            elif not eq and len(name) >= 3 and name not in CP_LONG_FLAG.get(b, ()) and \
                    any(o.startswith(name) for o in CP_LONG_ARG[b]):
                i += 1   # the option's separate value is not an operand
        else:
            for k in range(1, len(a)):
                if a[k] in CP_SHORT_ARG[b]:
                    v = a[k + 1:]
                    if not v and i + 1 < len(args):
                        v = args[i + 1]
                        i += 1
                    if a[k] == "t":
                        tdirs.append(v)
                    break
        i += 1
    return tdirs if tdirs else operands[-1:]

CURL_SHORT_ARG = "AbcCdDeEFHKmoPQrtTuUwxXyYz"

def curl_targets(args, what):
    """curl: -o FILE, -oFILE (also ending a cluster such as -sSLo FILE), --output FILE and
    --output=FILE; with -O, --remote-name or --remote-name-all, the remote file name (the last
    segment of each URL, with and without its query) in the working directory. A remote name
    with -J (chosen by the server) fails closed. "-" (stdout) is not a file.
    Decision X-c1: -D/--dump-header FILE, --trace FILE and --trace-ascii FILE are write targets
    too ("%" for a trace is stderr), and --output-dir DIR is joined to every -o/-O file."""
    outs, operands, remote, header_name, i = [], [], False, False, 0
    extras, outdirs = [], []
    while i < len(args):
        a = args[i]
        if a.startswith("--"):
            name, eq, val = a.partition("=")
            if name in ("--output", "--output-dir", "--dump-header", "--trace", "--trace-ascii"):
                v = None
                if eq:
                    v = val
                elif i + 1 < len(args):
                    v = args[i + 1]
                    i += 1
                if v is not None:
                    if name == "--output":
                        outs.append(v)
                    elif name == "--output-dir":
                        outdirs.append(v)
                    elif name == "--dump-header" or v != "%":
                        extras.append(v)
            elif name in ("--remote-name", "--remote-name-all"):
                remote = True
            elif name == "--remote-header-name":
                header_name = True
        elif a.startswith("-") and len(a) > 1:
            for k in range(1, len(a)):
                c = a[k]
                if c == "O":
                    remote = True
                elif c == "J":
                    header_name = True
                elif c in CURL_SHORT_ARG:
                    v = a[k + 1:]
                    if not v and i + 1 < len(args):
                        v = args[i + 1]
                        i += 1
                    if c == "o":
                        outs.append(v)
                    elif c == "D":
                        extras.append(v)
                    break
        else:
            operands.append(a)
        i += 1
    if remote:
        if header_name:
            block("W4 unresolvable-shell-write (curl -O with -J; repair-05 fix 3)", what,
                  "curl -J writes a file name chosen by the server",
                  "Use curl -o with a literal path inside your owned paths.")
        for u in [x for x in operands if "://" in x] or operands:
            raw = u.split("#", 1)[0].rsplit("/", 1)[-1]
            try:
                path = urllib.parse.urlsplit(u).path.rsplit("/", 1)[-1]
            except Exception:
                path = raw
            outs += [n for n in sorted({raw, path}) if n]
    outs = [o for o in outs if o != "-"]
    if outdirs:
        # Every --output-dir value (fail closed: not only the last). An absolute file name is
        # checked both as given and below the directory.
        joined = []
        for d in outdirs:
            for o in outs:
                joined.append(os.path.join(d, o.lstrip("/")))
                if o.startswith("/"):
                    joined.append(o)
        outs = joined
    return outs + [e for e in extras if e != "-"]

WGET_SHORT_ARG = "aABDeiIlnoOPQRtTUwX"
WGET_LONG_TARGETS = ("--output-document", "--output-file", "--append-output",
                     "--directory-prefix")

def wget_targets(args):
    """wget: -O FILE, -OFILE (also ending a cluster such as -qO FILE) and
    --output-document[=]FILE (and its abbreviations, including --output); -o FILE (the log
    file) as before. "-" (stdout) is not a file.
    Decision X-c1: -a FILE (append log) and -P DIR (directory prefix, checked as a directory
    target), with their long forms --append-output, --output-file and --directory-prefix."""
    outs, i = [], 0
    while i < len(args):
        a = args[i]
        if a.startswith("--"):
            name, eq, val = a.partition("=")
            if len(name) >= 3 and any(o.startswith(name) for o in WGET_LONG_TARGETS):
                if eq:
                    outs.append(val)
                elif i + 1 < len(args):
                    outs.append(args[i + 1])
                    i += 1
        elif a.startswith("-") and len(a) > 1:
            for k in range(1, len(a)):
                c = a[k]
                if c in WGET_SHORT_ARG:
                    v = a[k + 1:]
                    if not v and i + 1 < len(args):
                        v = args[i + 1]
                        i += 1
                    if c in "oOaP":
                        outs.append(v)
                    break
        i += 1
    return [o for o in outs if o != "-"]

def is_op(t):
    return bool(t) and set(t) <= set(";&|()<>")

def split_unquoted_newlines(cmd):
    """Decision E-c2-4 (repair-05d): cmd split at every newline that is outside quotes and
    outside a # comment. Backslash-newline is a line continuation. Not a shell parser: a
    heredoc body is read as commands (fail closed), and an unbalanced quote keeps the rest of
    the command in one piece, which lex_line then reads with its fallback."""
    parts, cur, q, comment, i = [], [], None, False, 0
    while i < len(cmd):
        c = cmd[i]
        if comment:
            if c == "\n":
                comment = False
                parts.append("".join(cur))
                cur = []
            else:
                cur.append(c)
        elif q == "'":
            cur.append(c)
            if c == "'":
                q = None
        elif q == '"':
            cur.append(c)
            if c == "\\" and i + 1 < len(cmd):
                cur.append(cmd[i + 1])
                i += 1
            elif c == '"':
                q = None
        elif c == "\\" and i + 1 < len(cmd):
            cur.append(" " if cmd[i + 1] == "\n" else c + cmd[i + 1])
            i += 1
        elif c in "'\"":
            q = c
            cur.append(c)
        elif c == "#" and (not cur or cur[-1] in " \t;&|()<>"):
            comment = True
            cur.append(c)
        elif c == "\n":
            parts.append("".join(cur))
            cur = []
        else:
            cur.append(c)
        i += 1
    parts.append("".join(cur))
    return parts

def lex_shell(cmd):
    """lex_line on each newline-separated part of cmd (decision E-c2-4), joined by a `;`
    separator token, so a command on a later line never joins the simple command before it."""
    toks, fused = [], set()
    for n, part in enumerate(split_unquoted_newlines(cmd)):
        if n:
            toks.append(";")
        t, f = lex_line(part)
        fused |= {len(toks) + x for x in f}
        toks += t
    return toks, fused

def lex_line(cmd):
    """Quote-aware tokens of cmd, plus the indices of all-digit words written directly against
    a redirect operator, as in `2>/dev/null`. Those are file descriptors, not arguments, so
    they are never write targets (X-c1). `2 >x` keeps "2" as an argument."""
    toks, fused = [], set()
    try:
        lx = shlex.shlex(cmd, posix=True, punctuation_chars=True)
        lx.whitespace_split = True
        while True:
            t = lx.get_token()
            if t == lx.eof:
                break
            if re.fullmatch(r"[0-9]+", t):
                pb = getattr(lx, "_pushback_chars", None)
                if pb and pb[-1] in "<>" and re.search(r"(^|[\s;&|()])%s[<>]" % t, cmd):
                    fused.add(len(toks))
            toks.append(t)
        return toks, fused
    except Exception:
        t2 = normalize(cmd)
        for ch in (">", ";", "|", "&", "(", ")"):
            t2 = t2.replace(ch, " %s " % ch)
        return t2.split(), set()

def shell_segments(raw_toks, fused):
    """Split tokens into simple commands: {"words", "redirs", "sep"}. words has the redirect
    operators, their targets and fused descriptors removed; redirs holds the redirect write
    targets (fix 3 forms, plus `<>` read-write, X-c1); sep is the operator that ends the
    command (None for the last). >&WORD writes to WORD unless WORD is a descriptor or -."""
    out, cur, skip = [], {"words": [], "redirs": [], "sep": None}, set()
    for idx, t in enumerate(raw_toks):
        if idx in skip or idx in fused:
            continue
        if is_op(t) and ">" in t:
            nxt = raw_toks[idx + 1] if idx + 1 < len(raw_toks) else None
            if nxt is None or is_op(nxt):
                continue
            skip.add(idx + 1)
            if t.endswith("&"):
                if not re.fullmatch(r"\d+-?|-", nxt):
                    cur["redirs"].append(nxt)
            elif not nxt.startswith("&"):
                cur["redirs"].append(nxt)
            continue
        if is_op(t) and "<" in t:
            continue
        if is_op(t):
            cur["sep"] = t
            out.append(cur)
            cur = {"words": [], "redirs": [], "sep": None}
            continue
        cur["words"].append(t)
    if cur["words"] or cur["redirs"]:
        out.append(cur)
    return out

# Decision X-b15: a literal `cd DIR` (or `pushd DIR`) earlier in the same command is tracked
# when resolving write targets and file-exists checks. A cd whose argument has any expansion
# fails closed, and so does every directory change the guard cannot follow: cd -, popd, pushd
# without a literal directory, a wrapper before cd, CDPATH, or a line with a subshell, a
# pipeline, ||, &, a newline, a brace group or command substitution.
DIR_CHANGERS = ("cd", "pushd", "popd")
CD_EXPANSION = "$`*?[]{}~"

def cd_arg(words, cmd):
    """The literal directory of a `cd` or `pushd` simple command, or None."""
    ws = list(words)
    while ws and ws[0] in ("builtin", "command"):
        ws = ws[1:]
    if not ws or ws[0] not in ("cd", "pushd"):
        return None
    rest, opts_done = [], False
    for a in ws[1:]:
        if not opts_done and a == "--":
            opts_done = True
        elif not opts_done and a.startswith("-") and a != "-":
            if ws[0] != "cd" or not re.fullmatch(r"-[LPe@]+", a):
                return None
        else:
            opts_done = True
            rest.append(a)
    if len(rest) > 1 or (not rest and (ws[0] == "pushd" or "HOME" in cmd)):
        return None
    a = rest[0] if rest else home
    if not a or a == "-" or (ws[0] == "pushd" and a[:1] in "+-") or \
            any(c in a for c in CD_EXPANSION):
        return None
    if not os.path.isabs(a) and not (a in (".", "..") or a.startswith(("./", "../"))) and \
            (os.environ.get("CDPATH") or "CDPATH" in cmd):
        return None
    return a

def cd_resolve(a, dirs):
    out = set()
    for d in dirs:
        j = os.path.join(d, a)
        out.add(os.path.realpath(os.path.normpath(j)))   # cd -L, bash's default
        out.add(os.path.realpath(j))                     # cd -P
    return out

def dir_states(segs_w, cmd, base):
    """(per-command directory sets, all directories, unknown). The per-command set is where
    that simple command may run; None means unresolvable, so relative write targets fail
    closed. After `cd X &&` only X is possible; after `cd X ;` the cd may have failed, so both
    the old and the new directory are checked. The second value over-approximates every
    directory the line may use, for file-exists and glob checks; unknown means some change
    could not be resolved."""
    n = len(segs_w)
    changer = [os.path.basename(cmd_word(s["words"])[0]) in DIR_CHANGERS for s in segs_w]
    if not any(changer):
        return [{base}] * n, {base}, False
    if not os.path.isabs(base):
        return [None] * n, set(), True
    cands, unknown = {base}, False
    for s, ch in zip(segs_w, changer):
        if ch:
            a = cd_arg(s["words"], cmd)
            if a is None:
                unknown = True
            else:
                cands |= cd_resolve(a, cands)
            if len(cands) > 64:
                unknown = True
                break
    simple = all(s["sep"] in (None, "&&", ";") for s in segs_w) and \
        not re.search(r"[\n`]|\$\(|[<>]\(", cmd) and \
        not any(w in ("{", "}") for s in segs_w for w in s["words"])
    if not simple:
        return [None] * n, cands, unknown
    dirs_at, possible, pending = [], {base}, []
    for s, ch in zip(segs_w, changer):
        dirs_at.append(set(possible) if possible is not None else None)
        if ch:
            a = cd_arg(s["words"], cmd) if possible is not None else None
            if a is None:
                possible = None
            else:
                pending.append(possible)
                possible = cd_resolve(a, possible)
        if s["sep"] == ";" and possible is not None:
            for p in pending:
                possible = possible | p
            pending = []
    return dirs_at, cands, unknown

# Repair-05 fix 4 (finding 4), narrowed by decision E3. These checks run after every literal
# class, on top of them:
# - $ or a backtick in a command-word position blocks: git's subcommand, terraform's (tofu's,
#   terragrunt's) subcommand, and aws's service and operation. $ elsewhere in those commands
#   (an option value, a path) stays allowed. The --profile, AWS_PROFILE and
#   AWS_DEFAULT_PROFILE values are F1 checks: anything other than the literal read-only
#   profile blocks, which includes $ and backticks.
# - git: the global options -c and --config-env block (they set configuration, including
#   aliases, for one command). When git runs as a command (the command word, or after a
#   wrapper, a shell's -c, or find -exec), its subcommand must be on the GIT_ALLOWED list of
#   inspection commands, so an alias from any source cannot stand in for push or commit.
# - xargs feeding git, terraform or aws blocks: the arguments come from its input.
# - eval as a command word, and sh, bash, dash, zsh or ksh with -c as a command word, are
#   already blocked in check_command (X1, decision X-cl-A). An eval or a shell that another
#   program starts (find -exec, or xargs after an option that takes a value) is not.
GIT_GLOBAL_ARG = ("-C", "-c", "--git-dir", "--work-tree", "--namespace", "--super-prefix",
                  "--config-env", "--attr-source")
GIT_ALLOWED = frozenset((
    "status", "diff", "log", "show", "rev-parse", "ls-files", "ls-tree", "cat-file", "blame",
    "annotate", "grep", "describe", "shortlog", "rev-list", "merge-base", "name-rev",
    "for-each-ref", "show-ref", "show-branch", "check-ignore", "check-attr", "diff-tree",
    "diff-files", "diff-index", "whatchanged", "range-diff", "cherry", "count-objects",
    "version", "help", "var", "branch", "remote", "config", "fsck", "verify-commit",
    "verify-tag", "check-ref-format", "ls-remote"))
TF_TOOLS = ("terraform", "tofu", "terragrunt")
SHELLS = ("sh", "bash", "zsh", "dash", "ksh")
GIT_LAUNCHERS = WRAPPERS | set(SHELLS) | {"-exec", "-execdir", "-ok", "-okdir"}
XARGS_LONG_ARG = ("--arg-file", "--delimiter", "--max-lines", "--max-args", "--max-procs",
                  "--max-chars", "--process-slot-var")
AWS_OPTS_WITH_VALUE = {"--region", "--profile", "--output", "--endpoint-url", "--query",
                       "--color", "--cli-read-timeout", "--cli-connect-timeout", "--ca-bundle",
                       "--cli-binary-format"}

def has_expansion(w):
    return "$" in w or "`" in w

def git_sub_index(rest):
    """Index of git's subcommand in the words after `git` (len(rest) when there is none)."""
    j = 0
    while j < len(rest) and rest[j].startswith("-") and rest[j] != "-":
        j += 2 if rest[j] in GIT_GLOBAL_ARG else 1
    return j

def aws_positionals(rest):
    pos, j = [], 0
    while j < len(rest) and len(pos) < 2:
        a = rest[j]
        if a.startswith("--"):
            j += 2 if (a in AWS_OPTS_WITH_VALUE and "=" not in a) else 1
            continue
        pos.append(a)
        j += 1
    return pos

def check_indirection(norm, segs, what):
    def blk(cls, detail):
        block(cls, what, detail,
              "Write the subcommand, service and operation as literal words, without $ or "
              "backticks. Push, commit, Terraform apply and destroy, and destructive AWS "
              "operations are human-only. " + HUMAN)
    # $ and backticks in command-word positions. The segments split only on ;, &, | and
    # newlines, so `$(...)` and backticks stay inside the word they replace.
    for s in re.split(r"\|\||&&|;|\||&|\n", norm):
        ws = words_of(s)
        bases = [os.path.basename(x).lower() for x in ws]
        cw = cmd_word(ws)[1]
        for k, b in enumerate(bases):
            rest = ws[k + 1:]
            if b == "git":
                j = git_sub_index(rest)
                if j < len(rest) and has_expansion(rest[j]):
                    blk("P1 git-indirection (repair-05 fix 4, decision E3; floor 7)",
                        "the git subcommand %r is not a literal word, so it may be push or "
                        "commit" % rest[j])
            elif b in TF_TOOLS or (b == "tf" and k == cw):
                j = 0
                while j < len(rest) and rest[j].startswith("-"):
                    j += 1
                if j < len(rest) and has_expansion(rest[j]):
                    blk("T1 terraform-indirection (repair-05 fix 4, decision E3; floor 1 and 5)",
                        "the %s subcommand %r is not a literal word, so it may be apply or "
                        "destroy" % (b, rest[j]))
            elif b == "aws":
                for p in aws_positionals(rest):
                    if has_expansion(p):
                        blk("A1 aws-indirection (repair-05 fix 4, decision E3; floor 1 and 6)",
                            "the aws service or operation %r is not a literal word, so it may "
                            "delete or change resources" % p)
    for s in segs:
        ws = words_of(s)
        cw = cmd_word(ws)[1]
        for k, w in enumerate(ws):
            b = os.path.basename(w).lower()
            if b == "xargs":
                j = k + 1
                while j < len(ws) and ws[j].startswith("-"):
                    a = ws[j]
                    if a.startswith("--"):
                        j += 2 if a in XARGS_LONG_ARG else 1
                    elif len(a) == 2 and a[1] in "adEILnPs":
                        j += 2
                    else:
                        j += 1
                fed = os.path.basename(cmd_word(ws[j:])[0]).lower()
                if fed in ("git", "aws", "tf") + TF_TOOLS:
                    blk("X1 xargs-indirection (repair-05 fix 4)",
                        "xargs feeds %s its arguments from input, so its subcommand or "
                        "operation cannot be checked" % fed)
            if b != "git":
                continue
            rest = ws[k + 1:]
            j = git_sub_index(rest)
            for o in rest[:j]:
                # Case-sensitive: -C (directory) stays allowed; -c sets configuration.
                if o.startswith("-c") or o.startswith("--config-env"):
                    blk("P1 git-config-injection (repair-05 fix 4; floor 7)",
                        "git %s sets configuration for one command, including an alias that "
                        "can run push or commit under another name" % o)
            launched = k == cw or any(os.path.basename(x).lower() in GIT_LAUNCHERS
                                      for x in ws[:k])
            if launched and j < len(rest) and rest[j] not in GIT_ALLOWED:
                blk("P1 git-subcommand (repair-05 fix 4; floor 7)",
                    "git %r is not an allowed inspection subcommand. Agents run only %s; any "
                    "other word may be push, commit or an alias for them"
                    % (rest[j], ", ".join(sorted(GIT_ALLOWED))))

# Repair-05 fix 4: every form of removing or overriding AWS_PROFILE (the literal regexes in
# check_command cover unset and the plain env forms): env -i, env - and env -u/--unset
# AWS_PROFILE in any option spelling; export -n, declare/typeset/local -n (nameref) or +x on
# AWS_PROFILE; and declare, typeset or local of AWS_PROFILE without a value.
def check_profile_removal(segs, what):
    def bad(detail):
        block("F1 aws-profile (decision F; repair-05 fix 4)", what,
              "%s would remove or override the read-only AWS profile" % detail,
              "Keep AWS_PROFILE=%s, which settings.json sets for every session. " % RO_PROFILE
              + HUMAN)
    for s in segs:
        ws = words_of(s)
        for k, w in enumerate(ws):
            b = os.path.basename(w)
            rest = ws[k + 1:]
            if b == "env":
                j = 0
                while j < len(rest):
                    a = rest[j]
                    if a in ("-", "--ignore-environment"):
                        bad("env %s" % a)
                    elif a.startswith("--"):
                        name, eq, val = a.partition("=")
                        if len(name) >= 4 and "--unset".startswith(name):
                            v = val if eq else (rest[j + 1] if j + 1 < len(rest) else "")
                            j += 0 if eq else 1
                            if v == "AWS_PROFILE":
                                bad("env %s AWS_PROFILE" % name)
                        elif not eq and len(name) >= 4 and any(
                                o.startswith(name) for o in ("--chdir", "--split-string")):
                            j += 1
                    elif a.startswith("-") and len(a) > 1:
                        for q in range(1, len(a)):
                            if a[q] == "i":
                                bad("env -i")
                            if a[q] in "uCS":
                                v = a[q + 1:]
                                if not v:
                                    v = rest[j + 1] if j + 1 < len(rest) else ""
                                    j += 1
                                if a[q] == "u" and v == "AWS_PROFILE":
                                    bad("env -u AWS_PROFILE")
                                break
                    elif not re.match(r"^[A-Za-z_][A-Za-z0-9_]*=", a):
                        break
                    j += 1
            elif b in ("export", "declare", "typeset", "local", "readonly"):
                names = [a for a in rest if a == "AWS_PROFILE" or a.startswith("AWS_PROFILE=")]
                if not names:
                    continue
                opts = [a for a in rest if a[:1] in ("-", "+") and a != "--"]
                if any(a.startswith("+") or "n" in a.lstrip("-") for a in opts):
                    bad("%s %s AWS_PROFILE" % (b, " ".join(opts)))
                if b in ("declare", "typeset", "local") and "AWS_PROFILE" in names:
                    bad("%s AWS_PROFILE without a value" % b)

# Decision X-cl-A (repair-07): a shell command word with -c. The options before the first
# operand are scanned. A single-dash or plus cluster that contains c (-c, -lc, -ec, -xc) means
# the next operand is a command string. -o, +o, -O and +O, alone or ending a cluster, take the
# next word as their value; --rcfile and --init-file take the next word; other long options
# take none. `--` or `-` ends the options, so a later -c is a script argument.
X1_STRING = "X1 shell-string-execution (decision X-cl-A)"
X1_STRING_ACTION = ("Do not wrap a command in eval or a shell -c string: run the command "
                    "directly, as its own Bash call, so the guard can check it. To run a script "
                    "file, use `bash FILE` or `sh FILE` without -c. If the direct command is "
                    "blocked too, a human performs it in a separate terminal.")
SHELL_LONG_ARG = ("--rcfile", "--init-file")

def shell_runs_string(args):
    j = 0
    while j < len(args):
        a = args[j]
        if a in ("--", "-"):
            return False
        if a.startswith("--"):
            j += 2 if a in SHELL_LONG_ARG else 1
            continue
        if len(a) > 1 and a[0] in "-+":
            if "c" in a[1:]:
                return True
            j += 2 if a[-1] in "oO" else 1
            continue
        return False
    return False

# ---------------------------------------------------------------- DT explicit deny table
# Phase-07 side wave E1. One row per destructive category, so a reader of this hook can see
# that each one is covered and each block message names its category. check_deny_table is
# the first check in check_command (Bash, and the aws-api MCP text). It adds explicit
# coverage and removes nothing: every rule after it is unchanged and still runs for every
# command the table lets through. Its rows also block, under P1, P2 and A1, the commands
# those rules already block, so the Class line keeps the older class name ("overlaps ...").
# Parsing follows the quoting policy above: the command after quotes and backslashes are
# removed, lowercased (fail closed), split into segments. Inside a segment, every word whose
# basename is git or git.exe (GIT_WORDS), or aws, aws.exe or awscli (python -m awscli;
# AWS_WORDS), starts a check, wherever it stands, as in P1 and A1. So wrappers (sudo, env,
# nohup, timeout, ...), absolute paths to the binary and quoted words are covered. git global
# options are skipped as in git_sub_index (-C DIR, --git-dir=DIR, ...). aws global options
# are skipped as in aws_positionals, wherever they stand. Option arguments are matched in any
# position (after the refspec too). A short-option cluster matches when it contains the
# letter in any order (-fd, -df, -fdx, -xdf, -uf). A long option matches its full name, a
# longer name that starts with it (--force-with-lease, --force-if-includes), and an
# abbreviation of at least two letters, because git accepts unambiguous abbreviations.
# The last row (windows-or-module-launcher, follow-up 02 HK-7) is checked in a second pass
# over every word of every segment, after all category rows, and denies git.exe, aws.exe and
# python -m awscli with any arguments (dt_launcher_word).
# Rows: (id, category shown in the message, older class this row overlaps, matcher).
GIT_WORDS = ("git", "git.exe")
AWS_WORDS = ("aws", "aws.exe", "awscli")

def dt_short(args, letters):
    return [a for a in args if re.match(r"^-[a-z0-9]+$", a) and any(c in a[1:] for c in letters)]

def dt_long(args, names):
    hits = []
    for a in args:
        n = a.split("=", 1)[0]
        if not n.startswith("--") or n == "--":
            continue
        if any(n.startswith(x) or (len(n) >= 4 and x.startswith(n)) for x in names):
            hits.append(a)
    return hits

def dt_git(sub, pred):
    return lambda kind, s, op, args: (pred(args) if kind == "git" and s == sub else [])

def dt_aws(services, ops):
    return lambda kind, s, op, args: ([op] if kind == "aws" and s in services and op in ops else [])

DENY_TABLE = (
    ("git-force-push", "Git force push (push with --force, --force-with-lease, "
     "--force-if-includes, -f in any option cluster, or a +refspec)",
     "P1 force-push (floor 7)",
     dt_git("push", lambda a: dt_short(a, "f") + dt_long(a, ("--force",)) +
            [x for x in a if x.startswith("+")])),
    ("git-push-delete", "Git push that deletes remote refs (--delete, -d, :refspec, --mirror, "
     "--prune)",
     "P1 force-push (floor 7)",
     dt_git("push", lambda a: dt_short(a, "d") + dt_long(a, ("--delete", "--mirror", "--prune")) +
            [x for x in a if x.startswith(":")])),
    ("git-reset-hard", "Git reset --hard (discards working-tree and index changes)",
     "P2 git-mutation",
     dt_git("reset", lambda a: dt_long(a, ("--hard",)))),
    ("git-clean", "Git clean (deletes untracked files: -f, -d, -x, -X or -i in any option "
     "cluster, --force, --interactive)",
     "P2 git-mutation",
     dt_git("clean", lambda a: dt_short(a, "fdxi") + dt_long(a, ("--force", "--interactive")))),
    ("git-branch-delete", "Git branch deletion (branch -D, -d or --delete)",
     "P2 git-mutation (branch)",
     dt_git("branch", lambda a: dt_short(a, "d") + dt_long(a, ("--delete",)))),
    # Neptune's management API is shared with RDS and DocumentDB, so the same operations under
    # aws rds and aws docdb can delete a Neptune cluster or instance.
    ("neptune-delete", "Neptune cluster or instance deletion (neptune, rds or docdb "
     "delete-db-cluster, delete-db-instance)",
     "A1 destructive-aws (floor 1 and 6)",
     dt_aws(("neptune", "rds", "docdb"), ("delete-db-cluster", "delete-db-instance"))),
    ("neptune-graph-delete", "Neptune Analytics graph deletion or reset (neptune-graph "
     "delete-graph, reset-graph)",
     "A1 destructive-aws (floor 1 and 6)",
     dt_aws(("neptune-graph",), ("delete-graph", "reset-graph"))),
    # The fast reset also has an HTTP form (POST /system with action=initiateDatabaseReset or
    # performDatabaseReset), matched by its action names in DT_FAST_RESET_RE below.
    ("neptune-fast-reset", "Neptune fast reset (neptunedata execute-fast-reset, or the "
     "initiateDatabaseReset / performDatabaseReset action of the /system endpoint), which "
     "deletes all graph data",
     "A1 destructive-aws (floor 1 and 6) for the CLI form; the HTTP form is new in this table",
     dt_aws(("neptunedata",), ("execute-fast-reset",))),
    ("dynamodb-delete", "DynamoDB table or backup deletion (dynamodb delete-table, "
     "delete-backup)",
     "A1 destructive-aws (floor 1 and 6)",
     dt_aws(("dynamodb",), ("delete-table", "delete-backup"))),
    ("s3vectors-delete", "S3 Vectors deletion (s3vectors delete-index, delete-vector-bucket, "
     "delete-vectors)",
     "A1 destructive-aws (floor 1 and 6)",
     dt_aws(("s3vectors",), ("delete-index", "delete-vector-bucket", "delete-vectors"))),
    # Phase-07 side wave E, follow-up 02 (HK-7, which also closes HK-1). Every rule after this
    # table keys on the basenames git and aws, so a Windows launcher reached through WSL
    # interop (git.exe, aws.exe, which also read the Windows-side configuration and profile)
    # or the AWS CLI run as a Python module (python -m awscli) escapes them. Agents have no
    # reason to use these launchers, so the row denies them outright, with any arguments.
    # It is checked in a second pass (check_deny_table), after every row above, so a launcher
    # command that also hits a destructive category keeps that category's message.
    ("windows-or-module-launcher", "Windows or module launcher (git.exe, aws.exe, or python "
     "-m awscli; any arguments)",
     "F1 AWS profile separation, P1, P2 and A1, which key on the basenames git and aws only",
     lambda kind, s, op, args: ([s] if kind == "launcher" else [])),
)
DT_FAST_RESET_RE = re.compile(r"\b(initiate|perform)databasereset\b")
# Launcher words (HK-7), matched on the lowercased basename of every word of a segment.
# Python spellings: python, python3, python3.12, python2.7, pythonw, pypy3, with an optional
# .exe, and the Windows launcher py or pyw (.exe optional). The module is awscli or a
# submodule (awscli.clidriver), given as -m MOD, -mMOD, or after a no-argument option
# cluster (-Im MOD, -ImMOD). A python word with -m awscli anywhere later in the segment
# counts (fail closed).
DT_LAUNCHER_EXE = ("git.exe", "aws.exe")
DT_PYTHON_RE = re.compile(r"^(python|pypy)[0-9.]*w?(\.exe)?$|^pyw?(\.exe)?$")
DT_AWSCLI_MOD_RE = re.compile(r"^awscli(\..*)?$")
DT_LAUNCHER_ACTION = ("Use the Linux git, or the Linux aws with the scholarchain-ro profile, "
                      "which the guard checks. Agents never use git.exe, aws.exe or python -m "
                      "awscli. " + HUMAN)

def dt_launcher_word(ws, k):
    """The launcher that word k of the segment words ws starts, or ''."""
    b = os.path.basename(ws[k])
    if b in DT_LAUNCHER_EXE:
        return b
    if DT_PYTHON_RE.match(b):
        rest = ws[k + 1:]
        for i, a in enumerate(rest):
            m = re.match(r"^-[a-z]*?m(.*)$", a)
            if not m:
                continue
            mod = m.group(1) or (rest[i + 1] if i + 1 < len(rest) else "")
            if DT_AWSCLI_MOD_RE.match(mod):
                return "%s -m %s" % (b, mod)
    return ""

def check_deny_table(norm, what):
    def deny(row, detail):
        rid, category, older, _ = row
        block("DT %s: %s [explicit deny table; overlaps %s]" % (rid, category, older), what,
              "%s is %s listed in the guard's explicit deny table "
              "(DENY_TABLE); matched %s" % (
                  category,
                  "a launcher that the rules after the deny table do not check,"
                  if rid == "windows-or-module-launcher" else "a destructive category",
                  detail),
              DT_LAUNCHER_ACTION if rid == "windows-or-module-launcher" else
              HUMAN if rid.startswith("git-") else HUMAN_ADMIN)
    low = norm.lower()
    m = DT_FAST_RESET_RE.search(low)
    if m:
        deny([r for r in DENY_TABLE if r[0] == "neptune-fast-reset"][0], repr(m.group(0)))
    for s in segments(low):
        ws = words_of(s)
        for k, w in enumerate(ws):
            b = os.path.basename(w)
            rest = ws[k + 1:]
            if b in GIT_WORDS:
                j = git_sub_index(rest)
                kind, svc, op, args = "git", (rest[j] if j < len(rest) else ""), "", rest[j + 1:]
            elif b in AWS_WORDS:
                pos = aws_positionals(rest)
                kind, svc, op, args = "aws", (pos[0] if pos else ""), \
                    (pos[1] if len(pos) > 1 else ""), []
            else:
                continue
            for row in DENY_TABLE:
                hits = row[3](kind, svc, op, args)
                if hits:
                    deny(row, "%s %s %s" % (b, svc, " ".join(hits)))
    # Second pass (HK-7): the launcher row, after every category row has had its chance.
    for s in segments(low):
        ws = words_of(s)
        for k in range(len(ws)):
            launcher = dt_launcher_word(ws, k)
            if launcher:
                for row in DENY_TABLE:
                    if row[3]("launcher", launcher, "", []):
                        deny(row, repr(launcher))

def check_command(cmd, check_writes):
    norm = normalize(cmd)
    low = norm.lower()
    segs = segments(norm)
    lsegs = [s.lower() for s in segs]
    what = "Bash command: %s" % (cmd if len(cmd) <= 300 else cmd[:300] + "...")

    # DT explicit deny table (phase-07 side wave E1): the first check, so its message names
    # the destructive category. Everything below is unchanged.
    check_deny_table(norm, what)

    # X1 indirect execution and nested agent sessions
    if "--dangerously-skip-permissions" in low:
        block("X1 permission-bypass", what, "nested sessions that skip permissions are forbidden", HUMAN)
    for s in segs:
        ws = words_of(s)
        w, wi = cmd_word(ws)
        base = os.path.basename(w).lower()
        if expand(w).startswith("$"):
            block("X1 indirect-execution", what,
                  "a variable used as the command word hides what runs", HUMAN)
        # Decision X-cl-A (repair-07): eval, or sh, bash, dash, zsh or ksh with a -c option, as
        # the command word (after assignments and WRAPPERS) runs a string as a new command,
        # which the write-target, K2 and eval checks above and below do not look into.
        if base == "eval":
            block(X1_STRING, what, "eval runs its arguments as a new command, which hides what "
                  "runs from the guard", X1_STRING_ACTION)
        if base in SHELLS and shell_runs_string(ws[wi + 1:]):
            block(X1_STRING, what, "%s with a -c option runs a string as a new command, which "
                  "hides what runs from the guard" % base, X1_STRING_ACTION)
        if base == "claude" or "claude-code" in s.lower():
            block("X1 nested-agent-session", what,
                  "agents never start another Claude Code session; routing passes through "
                  "the orchestrator", "Return BLOCKED-ON with the request.")
    if re.search(r"(^|[;&|(]|\n)\s*([A-Za-z_][A-Za-z0-9_]*=\S*\s+)*(\$\(|`|<\()", norm):
        block("X1 indirect-execution", what,
              "command substitution in command position hides what runs", HUMAN)
    if re.search(r"(?<!\|)\|(?!\|)\s*(sudo\s+)?(/[\w/]*/)?(sh|bash|zsh|dash|ksh|fish|source)\b", low) or \
            re.search(r"\b(source|\.)\s+/dev/stdin\b", low) or re.search(r"<\(\s*(curl|wget)\b", low):
        block("X1 pipe-to-shell", what, "piping text into a shell hides what runs", HUMAN)

    # G1 general hazards
    if re.search(r"\bmkfs(\.\w+)?\b|\bwipefs\b|\bfdisk\b|\bparted\b|\bsfdisk\b", low):
        block("G1 general-hazard (filesystem)", what, "filesystem creation or partitioning", HUMAN)
    if re.search(r"\bdd\b[^\n]*\bof=/dev/(?!null\b)", low) or \
            re.search(r">\s*/dev/(sd|hd|vd|xvd|nvme|mmcblk|disk|loop)", low):
        block("G1 general-hazard (raw device write)", what, "writing to a block device", HUMAN)
    if re.search(r"(\S+)\s*\(\)\s*\{[^}]*\1\s*\|\s*\1\s*&", norm) or ":(){" in norm.replace(" ", ""):
        block("G1 general-hazard (fork bomb)", what, "fork bomb pattern", HUMAN)
    for s in segs:
        ws = words_of(s)
        w, i = cmd_word(ws)
        b = os.path.basename(w).lower()
        if b in ("shutdown", "reboot", "poweroff", "halt", "init", "telinit"):
            block("G1 general-hazard (power)", what, "system power state change", HUMAN)
        if b == "rm":
            args = ws[i + 1:]
            recursive = any(re.match(r"^-[A-Za-z]*[rR]", a) or a == "--recursive" for a in args)
            if "--no-preserve-root" in args:
                block("G1 general-hazard (recursive delete of root)", what, "--no-preserve-root", HUMAN)
            if recursive:
                for a in args:
                    if a.startswith("-"):
                        continue
                    ea = expand(a).rstrip("/") or "/"
                    if a in ("/", "/*", "~", "~/", "~/*", "*", ".", "./", "..", "../", "./*", "../*") or \
                            ea in ("/", home, os.path.dirname(home)) or \
                            re.match(r"^/[^/]*/?\*?$", ea) or \
                            (ea.lower().startswith("/mnt/c") and ea.count("/") <= 4):
                        block("G1 general-hazard (recursive delete of root, home, or a top-level directory)",
                              what, "recursive delete of %s" % a, HUMAN)
        if b in ("chmod", "chown", "chgrp") and any(a in ("-R", "-r", "--recursive") for a in ws[i + 1:]) and \
                any(expand(a).rstrip("/") in ("", home) or a in ("/", "~") for a in ws[i + 1:] if not a.startswith("-")):
            block("G1 general-hazard (recursive permission change of root or home)", what, "", HUMAN)

    # T1 Terraform apply/destroy and state mutation (floor 1 and 5)
    for s in lsegs:
        if re.search(r"(^|[\s=/])(terraform|tofu|terragrunt|tf)(\s|$)", s) or \
                re.search(r"(^|[\s=/])(terraform|tofu|terragrunt)\b", s):
            if re.search(r"(^|\s)(apply|destroy|apply-all|destroy-all|run-all)(\s|$)", s) or \
                    "-auto-approve" in s:
                block("T1 terraform-apply-destroy (floor 1 and 5)", what,
                      "terraform apply and destroy, in any wrapped or aliased form, are human-only",
                      HUMAN_ADMIN + " The human reviews the plan checksum first.")
            if re.search(r"\bstate\s+(rm|mv|push|replace-provider)\b|\bforce-unlock\b|(^|\s)(taint|untaint|import)(\s|$)|\bworkspace\s+delete\b", s):
                block("T1 terraform-state-mutation", what, "Terraform state changes are human-only", HUMAN_ADMIN)
            if re.search(r"\bstate\s+pull\b", s):
                block("K1 secret-read (Terraform state)", what, "state may contain secrets (decision E)", HUMAN)
        if re.search(r"(^|\s)(make|just|task)\s+[^|;&]*\b(apply|destroy)\b", s):
            block("T1 terraform-apply-destroy (wrapped)", what, "build-tool target named apply or destroy", HUMAN_ADMIN)

    # P1 Git: force push (floor 7), any push, history and working-tree mutation
    for s in lsegs:
        ws = words_of(s)
        if "git" not in [os.path.basename(x) for x in ws]:
            continue
        gi = [os.path.basename(x) for x in ws].index("git")
        rest = ws[gi + 1:]
        j = 0
        while j < len(rest) and rest[j].startswith("-"):
            j += 2 if rest[j] in ("-c", "-C", "--git-dir", "--work-tree") else 1
        sub = rest[j] if j < len(rest) else ""
        args = rest[j + 1:]
        # Decisions X-b6 and X-b10: git credential and every git credential-* helper
        # (credential-store, credential-cache, credential-manager, ...), with any arguments.
        if sub == "credential" or sub.startswith("credential-"):
            block("K1 secret-read (decisions X-b6, X-b10 and floor 4)", what,
                  "git credential and the git credential-* helpers (any subcommand) read or "
                  "change stored credentials", HUMAN)
        if sub == "push":
            force = any(a in ("--force", "--force-with-lease", "--force-if-includes", "--mirror", "--delete", "--prune")
                        or a.startswith("--force") or re.match(r"^-[a-z]*[fd][a-z]*$", a)
                        or a.startswith("+") or a.startswith(":")
                        for a in args)
            if force:
                block("P1 force-push (floor 7)", what,
                      "force pushes, +refspec pushes, mirror pushes, and remote deletes are denied", HUMAN)
            block("P1 git-push", what, "agents never push; the human publishes each accepted phase", HUMAN)
        mut = {"commit", "tag", "rebase", "reset", "filter-branch", "filter-repo", "update-ref",
               "reflog", "replace", "am", "cherry-pick", "merge", "revert", "pull", "clean",
               "gc", "prune", "stash", "checkout", "switch", "restore", "rm", "mv", "apply",
               "worktree", "submodule", "notes", "init", "clone"}
        if sub in mut:
            block("P2 git-mutation", what,
                  "agents do not commit, tag, rewrite history, or rewrite the working tree through git",
                  "The human commits each accepted phase. File changes go through Write or Edit by the owner.")
        if sub == "remote" and args[:1] and args[0] in ("add", "remove", "rm", "rename", "set-url", "set-head", "prune"):
            block("P2 git-mutation (remote)", what, "remote configuration changes", HUMAN)
        if sub == "branch" and any(re.match(r"^-[a-z]*[dDmMcCf]", a) or a in ("--delete", "--force", "--move", "--copy") for a in args):
            block("P2 git-mutation (branch)", what, "branch deletion, rename, or force", HUMAN)
        # Repair-05 fix 4: an alias can rename push or commit, so git config never touches
        # alias.* in any mode (reads included; fail closed).
        if sub == "config" and any("alias" in a for a in args):
            block("P2 git-alias (repair-05 fix 4)", what,
                  "git config with alias.* can define an alias that runs push, commit or any "
                  "other git command under another name", HUMAN)
        if sub == "config" and not any(a in ("--get", "--get-all", "--list", "-l", "--get-regexp") for a in args):
            block("P2 git-mutation (config)", what, "git config writes can install aliases or hooks", HUMAN)
    for s in lsegs:
        ws = words_of(s)
        w, i = cmd_word(ws)
        if os.path.basename(w) == "gh":
            a = ws[i + 1:]
            # Decision X-b6: token-printing forms are secret reads (K1), checked before P3 so the
            # block holds independently of the gh read-only allowlist.
            if a[:2] == ["auth", "token"]:
                block("K1 secret-read (decision X-b6 and floor 4)", what,
                      "gh auth token prints the GitHub token", HUMAN)
            if a[:2] == ["auth", "status"] and any(
                    x == "--show-token" or x.startswith("--show-token=") or
                    re.match(r"^-[a-z]*t[a-z]*$", x) for x in a[2:]):
                block("K1 secret-read (decision X-b6 and floor 4)", what,
                      "gh auth status with --show-token or -t prints the GitHub token", HUMAN)
            ro = (len(a) >= 2 and a[0] in ("pr", "issue", "repo", "run", "release", "workflow")
                  and a[1] in ("view", "list", "diff", "checks", "status")) or (a[:1] == ["status"])
            if a[:1] == ["api"]:
                ro = not any(x in ("-x", "--method", "-f", "-F", "--field", "--raw-field", "--input") or
                             x.startswith("--method=") or x.startswith("-x") for x in a[1:])
            if not ro:
                block("P3 github-mutation", what, "agents use gh only for read-only inspection", HUMAN)

    # F1 AWS profile separation (decision F, requirement a). Case-sensitive values.
    for m in re.finditer(r"--profile(?:=|\s+)([^\s;&|)]*)", norm):
        if m.group(1) != RO_PROFILE:
            block("F1 aws-profile (decision F)", what,
                  "agents use only the %s profile; found --profile %r" % (RO_PROFILE, m.group(1)),
                  "Use --profile %s, or omit --profile (settings.json sets AWS_PROFILE). "
                  "Admin-profile operations are performed by the human in a separate terminal." % RO_PROFILE)
    if re.search(r"--profile\s*$", norm):
        block("F1 aws-profile (decision F)", what, "--profile without a value", HUMAN)
    for m in re.finditer(r"\bAWS_PROFILE\s*=\s*([^\s;&|)]*)", norm):
        if m.group(1) != RO_PROFILE:
            block("F1 aws-profile (decision F)", what,
                  "AWS_PROFILE may only be %s; found %r" % (RO_PROFILE, m.group(1)),
                  "Admin-profile operations are performed by the human in a separate terminal.")
    if re.search(r"\b(AWS_DEFAULT_PROFILE|AWS_ACCESS_KEY_ID|AWS_SECRET_ACCESS_KEY|AWS_SESSION_TOKEN|"
                 r"AWS_SHARED_CREDENTIALS_FILE|AWS_CONFIG_FILE|AWS_ROLE_ARN|AWS_WEB_IDENTITY_TOKEN_FILE|"
                 r"AWS_CONTAINER_CREDENTIALS_\w+|AWS_SECURITY_TOKEN)\s*=", norm):
        block("F1 aws-credential-override (decision F)", what,
              "agents may not inject AWS credentials or switch the credential source", HUMAN_ADMIN)
    if re.search(r"\bunset\b[^;&|]*\bAWS_PROFILE\b|\benv\b[^;&|]*\s-u\s*AWS_PROFILE\b|\benv\s+(-\S*\s+)*-i\b|\benv\s+--ignore-environment\b", norm):
        block("F1 aws-profile (decision F)", what,
              "removing AWS_PROFILE would fall back to another profile", HUMAN)
    check_profile_removal(segs, what)

    # K2 environment and secret dumps (floor 4; phase-01 repair round 1, item 3)
    check_env_dump(norm, segs, what)

    # AWS CLI classes (floor 1 and 6, decisions E and F)
    for s in lsegs:
        ws = words_of(s)
        bases = [os.path.basename(x) for x in ws]
        for tool_name in ("s5cmd", "rclone"):
            if tool_name in bases:
                k = bases.index(tool_name)
                if any(x in ("rm", "rb", "purge", "delete", "rmdir", "rmdirs", "sync", "move", "moveto")
                       for x in ws[k + 1:]):
                    block("S1 s3-deletion (floor 1)", what, "%s delete or sync" % tool_name, HUMAN_ADMIN)
        if "aws" not in bases:
            continue
        k = bases.index("aws")
        rest = ws[k + 1:]
        pos, j = [], 0
        opts_with_value = {"--region", "--profile", "--output", "--endpoint-url", "--query",
                           "--color", "--cli-read-timeout", "--cli-connect-timeout", "--ca-bundle",
                           "--cli-binary-format"}
        while j < len(rest):
            a = rest[j]
            if a.startswith("--"):
                j += 2 if (a in opts_with_value and "=" not in a) else 1
                continue
            pos.append(a); j += 1
            if len(pos) == 2:
                break
        svc = pos[0] if pos else ""
        op = pos[1] if len(pos) > 1 else ""
        tail = " ".join(rest)
        if svc == "configure":
            block("F1 aws-configure (requirement a)", what,
                  "agents never run aws configure", HUMAN)
        if svc == "sts" and op in ("assume-role", "assume-role-with-saml", "assume-role-with-web-identity",
                                   "get-session-token", "get-federation-token"):
            block("F1 aws-credential-escalation (decision F)", what,
                  "agents may not obtain other credentials", HUMAN_ADMIN)
        if svc == "s3" and op == "rm":
            if "--recursive" in tail:
                block("S1 s3-recursive-delete (floor 1)", what, "recursive S3 deletion", HUMAN_ADMIN)
            block("A1 destructive-aws (floor 6: remove)", what, "S3 object removal", HUMAN_ADMIN)
        if svc == "s3" and op == "rb":
            block("S1 s3-bucket-delete (floor 1)", what, "S3 bucket deletion", HUMAN_ADMIN)
        if svc == "s3" and op == "mv":
            block("A1 destructive-aws (floor 6: remove)", what, "S3 move removes the source objects", HUMAN_ADMIN)
        if svc == "s3" and op == "sync" and "--delete" in tail:
            block("S1 s3-deletion (floor 1)", what, "s3 sync --delete removes objects", HUMAN_ADMIN)
        if svc == "secretsmanager" and op in ("get-secret-value", "batch-get-secret-value"):
            block("K1 secret-read (decision E)", what, "reading secret values", HUMAN)
        if svc == "ssm" and op.startswith("get-parameter") and "--with-decryption" in tail:
            block("K1 secret-read (decision E)", what, "reading decrypted parameters", HUMAN)
        if svc == "kms" and op == "decrypt":
            block("K1 secret-read (decision E)", what, "KMS decrypt", HUMAN)
        if svc == "emr" and (op.startswith("terminate") or op in (
                "modify-instance-groups", "modify-instance-fleet", "add-instance-groups",
                "add-instance-fleet", "put-managed-scaling-policy", "put-auto-scaling-policy",
                "remove-managed-scaling-policy", "remove-auto-scaling-policy", "set-termination-protection",
                "set-keep-job-flow-alive-when-no-steps", "create-cluster", "run-job-flow", "modify-cluster")):
            block("E1 emr-termination-or-scale (floor 1)", what,
                  "EMR termination, capacity, or scaling changes need human review with a cost estimate",
                  HUMAN_ADMIN)
        if svc in ("iam", "sso-admin", "organizations", "identitystore") and op and not re.match(
                r"^(get|list|generate|simulate|describe)-", op):
            block("A2 iam-privilege-change (floor 6)", what, "IAM and identity changes", HUMAN_ADMIN)
        if re.match(r"^(delete|terminate|remove|deregister|purge|batch-delete|schedule-key-deletion|"
                    r"disable-key|revoke|detach|disassociate|reset|stop|reboot|failover|cancel)", op) or \
                op in ("rb", "rm", "batch-write-item", "execute-fast-reset"):
            block("A1 destructive-aws (floor 1 and 6)", what,
                  "aws %s %s deletes, terminates, removes, or disrupts resources or data" % (svc, op),
                  HUMAN_ADMIN)
        if re.match(r"^(put|set|update|add|create)-.*(policy|acl|permission|grant)s?$", op) or \
                op in ("put-public-access-block", "put-bucket-ownership-controls", "put-bucket-website",
                       "put-bucket-cors", "add-permission", "create-grant"):
            block("A3 access-policy-change (floor 6)", what,
                  "policy and ACL changes can open access; security changes need review", HUMAN_ADMIN)
        if svc == "dynamodb" and op == "update-table" and "--no-deletion-protection-enabled" in tail:
            block("A1 destructive-aws (DynamoDB deletion protection)", what, "", HUMAN_ADMIN)

    # Repair-05 fix 4 (decision E3): indirection in git, terraform and aws. Runs after the
    # literal-form classes above, so a literal force push still reports P1, and so on.
    check_indirection(norm, segs, what)

    # D1 destructive database statements (Neptune openCypher/Gremlin, SQL, PartiQL)
    if re.search(r"\bdrop\s+(table|database|schema|index|keyspace|graph|collection)\b|"
                 r"\btruncate\s+table\b|\bdelete\s+from\b|\bdetach\s+delete\b|"
                 r"\bmatch\b.{0,200}?\bdelete\b|\.drop\(\)|\bflushall\b|\bflushdb\b", low):
        block("D1 destructive-database-statement", what,
              "statement deletes or drops graph, table, or index data", HUMAN_ADMIN)

    # K1 secret reads through Bash (decision E)
    # Decision X-b16: the git-credential-* helper programs run directly as a command word
    # (git-credential-store, git-credential-cache, ...), not only through `git credential-*`.
    for s in segs:
        w, _ = cmd_word(words_of(s))
        if os.path.basename(w).lower().startswith("git-credential"):
            block("K1 secret-read (decision X-b16 and floor 4)", what,
                  "the git-credential-* helper programs read or change stored credentials", HUMAN)
    try:
        toks = shlex.split(cmd, posix=True)
    except Exception:
        toks = []
    # Simple commands and the directories they may run in (decision X-b15).
    raw_toks, fused = lex_shell(cmd)
    segs_w = shell_segments(raw_toks, fused)
    dirs_at, run_dirs, dirs_unknown = dir_states(segs_w, cmd, cwd)
    # Decision X-b13 (narrows X-b6): a bare token that exactly matches a secret name (for
    # example `cat credentials`) is checked only when an entry with that exact name exists in
    # the command's working directory, which is the hook input's cwd (for aws-api MCP text as
    # well). lstat semantics, as os.path.lexists, so a dangling symlink counts. Fail closed:
    # with no absolute cwd in the hook input, or an lstat error other than "not found", the
    # token is treated as present. Decision X-b15: every directory a literal cd earlier in the
    # line may lead to is checked too; an unresolvable directory change counts as present.
    in_cwd = data.get("cwd")
    cmd_cwd = in_cwd if isinstance(in_cwd, str) and os.path.isabs(in_cwd) else None
    def bare_name_present(piece):
        if cmd_cwd is None or dirs_unknown:
            return True
        for d in sorted(run_dirs):
            try:
                os.lstat(os.path.join(d, piece))
                return True
            except (FileNotFoundError, NotADirectoryError):
                continue
            except Exception:
                return True
        return False
    glob_seen = set()
    for t in toks + norm.split():
        for piece in re.split(r"[=,]|file://|fileb://", t):
            if not piece:
                continue
            # Pre-b-2 path-like tokens: checked unconditionally, unchanged.
            pathlike = ("/" in piece or piece.startswith(".") or piece.startswith("~") or
                        "." in piece or piece.startswith("id_"))
            bare = (not pathlike and piece.lower() in SECRET_NAMES and
                    bare_name_present(piece))
            if pathlike or bare:
                if is_secret(piece, cwd):
                    block("K1 secret-read (decision E and floor 4)", what,
                          "the command references a secret or credential path: %s" % piece, HUMAN)
            # Repair-05 fix 5: an argument with a glob metacharacter or a leading ~.
            if piece not in glob_seen and (piece.startswith("~") or
                                           any(m in piece for m in GLOB_META)):
                glob_seen.add(piece)
                check_glob_arg(piece, run_dirs if cmd_cwd else set(), dirs_unknown, what)

    # M1 test marker and local settings (requirement c)
    for name in (".last-test-run", "settings.local.json"):
        if name in norm:
            read_only = {"ls", "stat", "test", "[", "cat", "head", "tail", "wc", "file", "diff",
                         "cmp", "sha256sum", "md5sum", "jq", "git", "find", "grep", "sbt",
                         "echo", "printf", "true", "date"}
            bad = ">" in norm
            for s in segs:
                w, i = cmd_word(words_of(s))
                b = os.path.basename(w)
                if b not in read_only:
                    bad = True
                if b == "find" and re.search(r"-(delete|exec|execdir|ok|fprint)", s):
                    bad = True
                if b == "git":
                    bad = True if not re.search(r"\bgit\s+(status|diff|log|show|ls-files)\b", s) else bad
            if bad:
                block("M1 protected-generated-file (requirement c)", what,
                      "only the sbt markTestRun task writes .claude/.last-test-run, and only the "
                      "human edits .claude/settings.local.json",
                      "Run `sbt check` to update the marker. " + HUMAN)

    if not check_writes:
        return
    # W* shell-write path fences (heuristic). Tokens come from a quote-aware lexer on the
    # original command (lex_shell), so quoted sed scripts and file names stay single words.
    # Each simple command is checked with its own redirect targets (repair-05 fix 3, and `<>`
    # from X-c1) and the directories it may run in (X-b15).
    # lex_shell splits the command at unquoted newlines first (decision E-c2-4), so a command
    # on a later line is its own simple command.
    for seg, seg_dirs in zip(segs_w, dirs_at):
        targets = list(seg["redirs"])
        nosub = []   # mkdir and rmdir targets: fence-checked, exempt from the fix 2 subtree check
        ws = seg["words"]
        w, i = cmd_word(ws)
        b = os.path.basename(w)
        args = ws[i + 1:]
        nonopt = [a for a in args if not a.startswith("-")]
        if b in ("mkdir", "rmdir"):
            nosub += nonopt
        elif b in ("touch", "rm", "unlink", "shred", "tee"):
            targets += nonopt
        elif b in CP_FAMILY:
            targets += cp_family_targets(b, args)
            if b == "mv":   # mv also removes its sources
                targets += nonopt
        elif b == "truncate":
            skip = False
            for a in args:
                if skip:
                    skip = False
                    continue
                if a in ("-s", "--size", "-r", "--reference"):
                    skip = True
                    continue
                if not a.startswith("-"):
                    targets.append(a)
        elif b in ("chmod", "chown", "chgrp", "setfacl"):
            targets += nonopt[1:]
        elif b in ("rsync", "scp"):
            if nonopt:
                targets.append(nonopt[-1])
        elif b in ("sed", "perl") and any(re.match(r"^-[a-zA-Z]*i", a) or a.startswith("--in-place") for a in args):
            if any(a in ("-e", "-f") for a in args):
                targets += [a for k2, a in enumerate(args)
                            if not a.startswith("-") and (k2 == 0 or args[k2 - 1] not in ("-e", "-f"))]
            else:
                targets += nonopt[1:]
        elif b == "dd":
            targets += [a[3:] for a in args if a.startswith("of=")]
        elif b == "curl":
            targets += curl_targets(args, what)
        elif b == "wget":
            targets += wget_targets(args)
        elif b in ("tar", "unzip"):
            for k2, a in enumerate(args):
                if a in ("-C", "-d", "--directory") and k2 + 1 < len(args):
                    targets.append(args[k2 + 1])
            if b == "unzip" and "-d" not in args:
                targets.append(".")
            if b == "tar" and args and re.match(r"^-?[a-zA-Z]*x", args[0]) and "-C" not in args:
                targets.append(".")
        for t, sub in [(x, True) for x in targets] + [(x, False) for x in nosub]:
            t = t.strip()
            if not t or t in ("/dev/null", "/dev/stdout", "/dev/stderr"):
                continue
            # Fix 3: a write target with a $ expansion, a backtick, or a glob metacharacter
            # (* ? [ ]) is blocked before any expansion, so the shell's result never differs
            # from the path checked here. This includes $HOME and $CLAUDE_PROJECT_DIR.
            if "$" in t or "`" in t:
                block("W4 unresolvable-shell-write", what,
                      "the shell write target %r cannot be resolved statically" % t,
                      "Use the Write or Edit tool with an absolute path inside your owned paths.")
            if any(m in t for m in "*?[]"):
                block("W4 unresolvable-shell-write (glob target; repair-05 fix 3)", what,
                      "the shell write target %r contains a glob metacharacter, so the files it "
                      "reaches cannot be resolved statically" % t,
                      "Name each file literally, or use the Write or Edit tool with an absolute "
                      "path inside your owned paths.")
            # Decision X-c1: brace expansion is treated like a glob metacharacter.
            if "{" in t or "}" in t:
                block("W4 unresolvable-shell-write (brace target; decision X-c1)", what,
                      "the shell write target %r contains a brace, which the shell may expand "
                      "to other paths" % t,
                      "Name each file literally, or use the Write or Edit tool with an absolute "
                      "path inside your owned paths.")
            et = expand(t)
            if os.path.isabs(et):
                check_write_path(et, cwd, "shell write", subtree=sub)
            elif seg_dirs is None:
                block("W4 ambiguous-shell-write", what,
                      "a relative write target %r after a directory change the guard cannot "
                      "follow (an expansion in the cd argument, cd -, popd, a wrapper, or a "
                      "subshell, pipeline, ||, & or newline in the line; decision X-b15)" % t,
                      "Use a literal `cd DIR &&`, an absolute target, or the Write or Edit tool "
                      "with an absolute path inside your owned paths.")
            else:
                # Decision X-b15: check the target in every directory the command may run in.
                for d in sorted(seg_dirs):
                    check_write_path(et, d, "shell write", subtree=sub)

# ---------------------------------------------------------------- dispatch
def main():
    if tool == "Bash":
        cmd = ti.get("command")
        if not isinstance(cmd, str):
            block("J1 unparseable-input", "a Bash call without a command string", "fail closed", HUMAN)
        check_command(cmd, True)
    elif tool in ("Write", "Edit", "MultiEdit", "NotebookEdit"):
        p = ti.get("file_path") if tool != "NotebookEdit" else ti.get("notebook_path")
        if not isinstance(p, str) or not p:
            block("J1 unparseable-input", "a %s call without a path" % tool, "fail closed", HUMAN)
        check_write_path(p, cwd, tool)
    elif tool in ("Read", "Grep", "Glob"):
        check_read(tool)
    elif tool.startswith("mcp__aws-api__"):
        text = " ".join(str(v) for v in ti.values() if isinstance(v, (str, int, float)))
        if text.strip():
            check_command(text, False)
    elif tool.startswith("mcp__terraform__"):
        name = tool[len("mcp__terraform__"):]
        what = "%s call (actor: %s)" % (tool, actor)
        if name in ("ExecuteTerraformCommand", "ExecuteTerragruntCommand"):
            block("T1 terraform-apply-destroy (floor 1 and 5; terraform MCP)", what,
                  "this tool runs terraform or terragrunt, including apply and destroy with "
                  "auto-approve; Terraform execution through MCP is denied for every actor",
                  HUMAN_ADMIN + " For fmt, validate, or plan, route the work to infra-engineer.")
        if name not in TF_MCP_DOC_TOOLS:
            block("X2 mcp-local-execution (terraform MCP)", what,
                  "only the terraform MCP documentation search tools are allowed; %r runs a local "
                  "subprocess or is not a known documentation tool" % name,
                  "Route security scans to infra-engineer, whose gate includes a reviewed security "
                  "scan. " + HUMAN)

try:
    main()
except SystemExit:
    raise
except Exception as e:
    block("J2 guard-internal-error", "%s call (actor: %s)" % (tool, actor),
          "the guard raised %s: %s, so it fails closed" % (type(e).__name__, e),
          "A human must fix .claude/hooks/guard-dangerous.sh through factory-engineer. " + HUMAN)
sys.exit(0)
PY

exec python3 -I -c "$GUARD_PY"
