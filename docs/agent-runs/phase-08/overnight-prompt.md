# Phase 08 — overnight run (2026-11-20 night)

The human is away from about 1 am until morning. Run the following without waiting for the human. Every rule of `prompt.md` applies, plus these standing rules.

## Order
1. **Reconcile.** Read `phase-07/decisions.md` (G1 to G18), `phase-07/human-gate.md` and `modules/storage/README.md`.
   - Where `phase-08/prompt.md` names a Phase 7 class, method or config key differently from the accepted code, the accepted code wins.
   - List each difference in `orchestrator-notes.md`.
   - Stop only if a difference changes a decision in `prompt.md`. A different name does not.
2. **Phase 8 waves 0, 1 and 2**, as `prompt.md` specifies, each with its `sbt check` gate.
3. **Stop before wave 3.** Wave 3 needs the human's Voyage key.
4. **Then side wave E,** `phase-07/housekeeping-prompt.md`, Parts 1 and 2 and its code-reviewer review. Phase 8 is idle at that point, so the guard change does not land mid-wave.

## Standing gate rules
- **A red `sbt check`.** The owning agent fixes it, then the check reruns. After 2 failed fixes on the same gate, stop.
- **A review verdict.**
  - **APPROVE, or minor and nit findings only:** record them in `orchestrator-notes.md` and go on.
  - **A major finding:** one repair round by the owner, then a re-review. If a major finding is still open after that, stop.
- **One sbt process at a time.** Before calling a check green, wait for the final `[success]` line.

## Never, even overnight
- No commit, push or other Git write.
- No AWS call.
- No Voyage or Anthropic call.
- No bypass mode.
- No change outside the owning agent's paths.
- No reading of `.env*` or key files.

A guard block is reported and not worked around. If a permission prompt appears, it waits for the human.

## Morning report
End with STATUS, the waves completed, each gate result, what is waiting on the human (the wave 3 commands, the housekeeping ratification) and every finding with its disposition.
