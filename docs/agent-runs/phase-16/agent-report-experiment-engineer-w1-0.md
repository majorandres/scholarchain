STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: phase-16 W1-0

FILES CREATED:
- /home/majorandres/scholarchain/experiments/evaluation/inputs/pinned.sha256 (26 lines, R4 expanded)
- /home/majorandres/scholarchain/experiments/evaluation/inputs/g0-common.list (26 `file` entries)
- /home/majorandres/scholarchain/experiments/evaluation/inputcheck.py
- /home/majorandres/scholarchain/experiments/evaluation/inputs.py
FILES MODIFIED: none
OUTPUTS (written by the scripts):
- /home/majorandres/scholarchain/experiments/results/phase-16/INPUTS.sha256
- /home/majorandres/scholarchain/experiments/results/phase-16/ENVIRONMENT.txt
(Temporary, outside repo: /tmp/claude-1001/neg/{negtest.py,neg.list,INPUTS.altered}, /tmp/claude-1001/pinned.tmp)

COMMANDS RUN:
- grep/sed read of the orchestrator notes and prompt
- `sed` of the pinned block into /tmp/claude-1001/pinned.tmp (to expand R4 for comparison); the repo file was written with Write
- python3 -B experiments/evaluation/inputs.py build / check / environment
- sha256sum -c experiments/results/phase-16/INPUTS.sha256
- python3 -B /tmp/claude-1001/neg/negtest.py (negative check)
- git status --short

TEST RESULTS: no unit test suite; see validation.

VALIDATION RESULTS:
- build: g0-common.list 26 files; total 26 unique; exit 0; INPUTS.sha256 written (all 26 pinned hashes matched).
- check: "26 entries, 0 differences"; exit 0.
- environment: wrote ENVIRONMENT.txt (python 3.10.12, Linux WSL2 platform, matplotlib 3.10.6, numpy 2.2.6, jq-1.6).
- sha256sum -c from the repo root: all OK (tail shown OK, exit 0).
- Negative check: temp copy of INPUTS.sha256 with the questions-e.txt hash zeroed, selected through env var SC_INPUTS_SHA256 (test-only; real file untouched). verify on /tmp list naming load-tests/questions-e.txt printed "inputcheck: hash differs: ..." to stderr and exited with code 2.
- git status shows only the new untracked experiments/evaluation/ and experiments/results/phase-16/.

ASSUMPTIONS:
- `-I` is NOT used. Scripts are run as `python3 -B experiments/evaluation/<x>.py`, and inputs.py also inserts its own directory into sys.path explicitly. Later scripts must do the same sys.path insert (or run without -I) to `import inputcheck`.
- `verify()` takes a repo-relative list path (an absolute list path also works, which the negative test used). Entries stay repo-relative and are validated (absolute, `..`, outside-repo via realpath, and missing files raise ValueError; `verify` turns these into exit 2).
- Test-only override: env var `SC_INPUTS_SHA256` (absolute or repo-relative path) replaces INPUTS.sha256 in `verify`. `inputs.py build/check` use the real path and ignore it.
- `tree` entries: os.walk, fnmatchcase on the basename, skip `*.crc`.
- Only a `g*.list` glob is expanded by `build`; pinned.sha256 is checked in full regardless of lists.
- Later groups add their own `gN-*.list` and rerun `build`; INPUTS.sha256 is then regenerated (atomic, sorted, unique).

RISKS:
- Rebuilding INPUTS.sha256 after Wave 1 would replace the file, so a later group's list added after the freeze changes it. Rebuild before the Y9 freeze only.
- The g0 inputs under modules/*/target are untracked build outputs and could be cleaned by sbt; the hashes would then fail loudly (exit 2), not silently.
- ENVIRONMENT.txt includes `python: 3.10.12 (main, Aug 31 2026 ...)` as given by sys.version.
- No guard blocks occurred.

MANUAL ACTION REQUIRED: none. The orchestrator should independently recompute the pinned hashes as planned.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 1 groups 1 to 7 may start. Each adds its own list under experiments/evaluation/inputs/ and calls `inputcheck.verify("experiments/evaluation/inputs/<list>")` at start.

Run record: no manifest or AWS run. Local-only, no sbt/AWS/Anthropic/Voyage call, no pip install. Commit SHA not recorded (tooling step only).
Raw result locations: n/a (hash index only, experiments/results/phase-16/INPUTS.sha256).
Observed measurements: 26 files hashed, 0 differences.
Failed runs: none

---
Orchestrator check (2026-11-29): the 26 hashes in `experiments/evaluation/inputs/pinned.sha256` equal the 26 in
`orchestrator-notes.md` (sorted diff empty). `sha256sum -c` passes for both `pinned.sha256` and
`experiments/results/phase-16/INPUTS.sha256`. One X1 guard block on the orchestrator's first comparison command
(`$(...)` in an echo). Rerun without it.
