#!/usr/bin/env bash
# ScholarChain Scala formatter hook (constitutional; owner: factory-engineer).
#
# Registered in .claude/settings.json on PostToolUse for Write, Edit, and MultiEdit.
# It formats the single written file when all of these hold:
#   - the file path ends in .scala or .sbt and the file exists inside the project;
#   - the scalafmt CLI is on PATH;
#   - the project has .scalafmt.conf (so the Scala 3 dialect from Phase 2 is used).
# In every other case it does nothing. It ALWAYS exits 0 and never blocks an agent.
# `sbt check` (format check) remains the enforcing gate for formatting.
set -uo pipefail

main() {
  local payload file proj
  payload="$(cat 2>/dev/null)" || return 0
  command -v python3 >/dev/null 2>&1 || return 0
  file="$(printf '%s' "$payload" | python3 -I -c '
import json, sys
try:
    d = json.load(sys.stdin)
    p = (d.get("tool_input") or {}).get("file_path") or ""
    print(p if isinstance(p, str) else "")
except Exception:
    print("")
' 2>/dev/null)" || return 0

  case "$file" in
    *.scala|*.sbt) ;;
    *) return 0 ;;
  esac
  [ -f "$file" ] || return 0

  proj="${CLAUDE_PROJECT_DIR:-$(pwd)}"
  case "$(realpath -m -- "$file" 2>/dev/null)" in
    "$(realpath -m -- "$proj" 2>/dev/null)"/*) ;;
    *) return 0 ;;
  esac
  [ -f "$proj/.scalafmt.conf" ] || return 0
  command -v scalafmt >/dev/null 2>&1 || return 0

  timeout 90 scalafmt --quiet --config "$proj/.scalafmt.conf" -- "$file" >/dev/null 2>&1 || true
  return 0
}

main "$@" || true
exit 0
