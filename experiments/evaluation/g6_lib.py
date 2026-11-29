"""Group 6 (agentic software factory): corpus reading and the rule-based parsers.

Standard library only. Every function is pure over the text it is given, so a rerun on the same
files gives the same rows. Nothing here reads a file that is not handed in by g6_factory.py,
which gets its file list from inputcheck.verify().
"""
import re

PHASE_PATH = re.compile(r"^docs/agent-runs/phase-(\d\d)/(.+)$")

SEVERITY_WORDS = ("CRITICAL", "BLOCKER", "MAJOR", "MINOR", "NIT", "NOTE")
AGENT_RE = re.compile(r"[a-z]+(?:-[a-z]+)*-(?:engineer|reviewer|responder|updater)")

# ---------------------------------------------------------------- sanitising text for CSV output
_RE_ACCOUNT = re.compile(r"(?<![0-9A-Za-z])[0-9]{12}(?![0-9A-Za-z])")
_RE_EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+")
_RE_AKIA = re.compile(r"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b")
_RE_SK = re.compile(r"\bsk-[A-Za-z0-9_-]{20,}")
_RE_HOME_REPO = re.compile(r"/home/[A-Za-z0-9._-]+/scholarchain")
_RE_TMP = re.compile(r"/tmp/[A-Za-z0-9._-]+(?:/[A-Za-z0-9._<>/-]*)?")
_RE_HOME = re.compile(r"/home/[A-Za-z0-9._-]+")
MASK_COUNTS = {"account-id": 0, "email": 0, "key": 0}


def sanitize(text, limit=220):
    """Mask 12-digit numbers, emails and key shapes; cut to `limit` characters."""
    text = text.replace("\r", "").replace("\t", " ").strip()
    text = _RE_HOME_REPO.sub("<repo>", text)
    text = _RE_HOME.sub("/home/<user>", text)
    text = _RE_TMP.sub("<tmp>", text)
    text, n = _RE_ACCOUNT.subn("<account-id>", text)
    MASK_COUNTS["account-id"] += n
    text, n = _RE_EMAIL.subn("<email>", text)
    MASK_COUNTS["email"] += n
    text, n = _RE_AKIA.subn("<key>", text)
    MASK_COUNTS["key"] += n
    text, n = _RE_SK.subn("<key>", text)
    MASK_COUNTS["key"] += n
    if len(text) > limit:
        text = text[:limit] + "..."
    return text


# ---------------------------------------------------------------- corpus
def read_lines(path):
    with open(path, encoding="utf-8", errors="replace") as f:
        data = f.read()
    return [l.rstrip("\r") for l in data.split("\n")]


def split_path(rel):
    """'docs/agent-runs/phase-05/x/y.md' -> (5, 'x/y.md'); None when not under a phase folder."""
    m = PHASE_PATH.match(rel)
    if not m:
        return None
    return int(m.group(1)), m.group(2)


# ---------------------------------------------------------------- agent names, repair names
def agent_from_owner(lines):
    """First `OWNER:` line (within the first 200 lines) -> agent name, or None."""
    for l in lines[:200]:
        m = re.match(r"^[\W_]*OWNER[\W_]*:?\s*(.*)$", l)
        if m:
            a = AGENT_RE.search(m.group(1).lower())
            if a:
                return a.group(0)
    return None


def agent_from_filename(base):
    stem = base[len("agent-report-"):-3] if base.startswith("agent-report-") else base
    a = AGENT_RE.match(stem)
    return a.group(0) if a else None


_REPAIR_NAME = re.compile(r"(^|-)(repair|fix|fixes|review-fixes)(-|$)|(^|-)r[0-9]+[a-z]?(-|$)")


def is_repair_name(base):
    stem = base
    if stem.startswith("agent-report"):
        stem = stem[len("agent-report"):]
    if stem.endswith(".md"):
        stem = stem[:-3]
    stem = stem.strip("-")
    return bool(_REPAIR_NAME.search(stem))


def first_status(lines):
    for l in lines[:300]:
        m = re.match(r"^[*_ >#-]*STATUS[*_]*\s*:\s*[*_]*\s*([A-Za-z-]+)", l)
        if m:
            return m.group(1).upper()
    return None


# ---------------------------------------------------------------- count 2: BLOCKED-ON events
_RE_BLOCKED = re.compile(r"^[*_ >#-]*STATUS[*_]*\s*:\s*[*_]*\s*BLOCKED-ON\b")


def blocked_on_lines(lines):
    """Line numbers (1-based) of lines that start with 'STATUS: BLOCKED-ON'."""
    return [i + 1 for i, l in enumerate(lines) if _RE_BLOCKED.match(l)]


def blocked_on_owner_text(lines, start):
    """The `BLOCKED-ON OWNER:` value (the line, plus up to three following lines when it is empty)."""
    for i in range(start, min(len(lines), start + 400)):
        m = re.match(r"^[*_ >#-]*BLOCKED-ON OWNER[*_]*\s*:\s*(.*)$", lines[i])
        if m:
            val = m.group(1).strip()
            k = i + 1
            while not val and k < min(len(lines), i + 4):
                val = lines[k].strip()
                k += 1
            return i + 1, val
    return 0, ""


def owner_targets(val, self_agent):
    """Agents named in an OWNER value, other than the reporting agent."""
    found = set(AGENT_RE.findall(val.lower()))
    found.discard(self_agent)
    return sorted(found)


def owner_category(val, self_agent):
    v = val.lower().strip()
    others = owner_targets(val, self_agent)
    if others:
        return "names-another-agent"
    if v.startswith("human"):
        return "human"
    if v.startswith("orchestrator"):
        return "orchestrator"
    if not v or v.startswith("none"):
        return "none"
    return "other"


# ---------------------------------------------------------------- count 3: guard blocks
_RE_BLOCKED_BY = re.compile(r"BLOCKED by\b")
_RE_CLASS = re.compile(r"(?:\bClass:?|\bclass)\s*[`'\"(]*\s*([A-Z]{1,3}[0-9]?)\b")


def fenced_flags(lines):
    """True for each line that sits inside a ``` fence (the fence lines too)."""
    n_fences = sum(1 for l in lines if l.lstrip().startswith("```"))
    if n_fences % 2 == 1:
        # unbalanced fences: do not trust them (the rest of the file would be wrongly skipped)
        return [False] * len(lines)
    flags = []
    inside = False
    for l in lines:
        if l.lstrip().startswith("```"):
            flags.append(True)
            inside = not inside
        else:
            flags.append(inside)
    return flags


def guard_block_lines(lines):
    """Rows for lines that record a guard or hook block.

    A line counts when it holds 'BLOCKED by' and is not a diff line (+/-), not inside a fenced block,
    and not a table row. Class code from 'Class: X1' or 'class X1' on the same line, else ''."""
    flags = fenced_flags(lines)
    out = []
    for i, l in enumerate(lines):
        if flags[i]:
            continue
        s = l.lstrip()
        if s.startswith(("+", "-- ", "|")) or l.startswith("-    ") or l.startswith("+ "):
            continue
        if not _RE_BLOCKED_BY.search(l):
            continue
        m = _RE_CLASS.search(l)
        hook = "guard-dangerous.sh" if "guard" in l.lower() else (
            "verify-tests-ran.sh" if "verify-tests-ran" in l else "unstated")
        out.append((i + 1, m.group(1) if m else "", hook))
    return out


_RE_OWNERSHIP = re.compile(
    r"ownership (violation|refusal)|path-fence|outside (my|its|their) (owned )?paths|"
    r"not (mine|my path)|owned by (another|the [a-z-]+-engineer)|W1 path",
    re.I)


def ownership_phrase_lines(lines):
    flags = fenced_flags(lines)
    return [i + 1 for i, l in enumerate(lines) if not flags[i] and _RE_OWNERSHIP.search(l)]


_RE_GUARD_MENTION = re.compile(r"guard[- ]blocks?\b|false blocks?\b|hook blocks?\b", re.I)


def guard_mention_lines(lines):
    flags = fenced_flags(lines)
    return [i + 1 for i, l in enumerate(lines)
            if not flags[i] and _RE_GUARD_MENTION.search(l) and not l.lstrip().startswith(("+", "|"))]


# ---------------------------------------------------------------- count 4: reviewer findings
_SEV_ALT = "|".join(SEVERITY_WORDS)
_RE_TABLE_SEV = re.compile(r"^[*_`]*(%s)\b" % _SEV_ALT, re.I)
_RE_LIST_SEV = re.compile(r"^\s*[*_-]*\s*[0-9]+[.)]\s*[*_]*\s*(%s)\b" % _SEV_ALT)
_RE_HEAD_SEV = re.compile(r"^\s*[*_]{2}\s*[0-9]+[.)]\s*(%s)\b" % _SEV_ALT)


def review_findings(lines):
    """Finding rows: (line, severity). Table rows with a severity word in one of the first
    three cells, or numbered list items that start with a severity word."""
    out = []
    for i, l in enumerate(lines):
        if l.lstrip().startswith("|"):
            cells = [c.strip() for c in l.strip().strip("|").split("|")]
            for c in cells[:3]:
                m = _RE_TABLE_SEV.match(c)
                if m:
                    out.append((i + 1, m.group(1).upper()))
                    break
            continue
        m = _RE_LIST_SEV.match(l) or _RE_HEAD_SEV.match(l)
        if m:
            out.append((i + 1, m.group(1)))
    return out


def verdict_lines(lines):
    out = []
    for i, l in enumerate(lines):
        if re.match(r"^[*_ >#-]*(Verdict|VERDICT)\b[*_]*\s*:?", l) and re.search(r"APPROVE|REQUEST_CHANGES", l):
            out.append((i + 1, l.strip()))
    return out


# ---------------------------------------------------------------- count 5: repair rounds
_WORDNUM = {"one": 1, "two": 2, "three": 3, "four": 4, "five": 5}


def decision_line(lines):
    """(line_no, text) of the gate decision: the line after '## Decision', or a '**Decision:' line."""
    for i, l in enumerate(lines):
        if re.match(r"^#+\s*Decision\s*$", l):
            for j in range(i + 1, min(len(lines), i + 6)):
                if lines[j].strip():
                    return j + 1, lines[j].strip()
        if re.match(r"^\*\*Decision\b", l):
            return i + 1, l.strip()
    return 0, ""


def stated_repair_rounds(text):
    """Number of repair rounds the decision text states, or None when it does not state one."""
    t = text.lower()
    if "part " in t and "repair" in t:
        return None
    m = re.search(r"\b(one|two|three|four|five|[0-9]+)\s+repair\s+rounds?\b", t)
    if m:
        w = m.group(1)
        return _WORDNUM.get(w, int(w) if w.isdigit() else None)
    nums = [int(x) for x in re.findall(r"repair-([0-9]+)", t)]
    if nums:
        return max(nums)
    if re.search(r"\bits repair round\b", t):
        return 1
    return None


def repair_numbers_in_names(basenames):
    nums = set()
    for b in basenames:
        for m in re.finditer(r"repair-([0-9]+)", b):
            nums.add(int(m.group(1)))
    return nums


# ---------------------------------------------------------------- count 6: manual changes
def manual_sections(lines):
    """Yield (line_no, text) for the entries under any '## Manual changes' heading.
    Entry = a top-level bullet line. A section whose text begins with 'None' has no entries."""
    out = []
    in_sec = False
    for i, l in enumerate(lines):
        if re.match(r"^#+\s", l):
            in_sec = bool(re.match(r"^#+\s*Manual changes\b", l, re.I))
            continue
        if in_sec and re.match(r"^[-*]\s+\S", l):
            out.append((i + 1, l.strip()))
    return out


def manual_section_present(lines):
    return any(re.match(r"^#+\s*Manual changes\b", l, re.I) for l in lines)


_RE_MANUAL = re.compile(r"\bmanual(ly)?\b|\bby hand\b|outside Terraform", re.I)


def manual_candidates(lines):
    """Lines elsewhere (not in a 'Manual changes' section) that mention a manual action."""
    out = []
    in_sec = False
    for i, l in enumerate(lines):
        if re.match(r"^#+\s", l):
            in_sec = bool(re.match(r"^#+\s*Manual changes\b", l, re.I))
            continue
        if not in_sec and _RE_MANUAL.search(l) and l.strip():
            out.append((i + 1, l.strip()))
    return out


# ---------------------------------------------------------------- count 8: rewrite statements
_RE_REWRITE = re.compile(
    r"rewr(ote|itten|ite)\b|hand-edit|edited by hand|copied by hand|by hand|"
    r"the human (wrote|edited|replaced|rewrote|corrected)|saved by the human", re.I)


def rewrite_candidates(lines):
    return [(i + 1, l.strip()) for i, l in enumerate(lines) if _RE_REWRITE.search(l) and l.strip()]
