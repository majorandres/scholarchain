# Phase 17 — billed totals (human-supplied, recorded verbatim)

Recorded by the orchestrator on 2026-11-29 from the human's message. The figures are the human's reading of the
provider consoles; no agent made an AWS, Anthropic or Voyage call (Phase 17 rules). The orchestrator checked only the
arithmetic (below the quote). Use these for `docs/evaluation.md` 6.2, 9.1 and 9.3, the final report and A10.

## The human's text (verbatim)

> Billed totals (record verbatim in billed-totals.md; read on 2026-11-29 after 13:38 CST):
>
> AWS usage, November 2026 month to date, from the Billing console cost-by-service view: $50.87. Neptune $31.05, EC2 compute $6.90, tax $6.57, EC2 other $2.92, EMR $1.55, others $1.88. That's $44.30 before tax.
> Anthropic: $0.95 for November, month to date, console "data as of Nov 29, 6:33 PM UTC".
> Voyage: $0.00 for November (voyage-4-lite).
> AWS credits: an AWS Student Builder promotional credit of $50.00, with $0.57 remaining, so $49.43 applied. Out of pocket is about $1.44.
> Two bases, as in the Phase 15 gate (lines 62–66):
> Strict ("AWS before credits plus all API costs"): $50.87 + $0.95 + $0.00 = $51.82. A10 stays NOT MET on this basis.
> Project-only: the bill includes the Nov 21–22 accidental Neptune deploy outside the project ($27.86 pre-tax, per the Phase 15 gate). Without it, AWS is about $18.9 with tax, so about $19.85 with the API costs, under the $25 ceiling. The instructor has not agreed to that exclusion; do not claim so.
> The figures lag about a day and may not include today's cleanup hours. The November invoice is final only in December.
>
> Use these for evaluation 6.2, 9.1, 9.3, the final report and A10.

## Orchestrator arithmetic check (2026-11-29)
- By service: 31.05 + 6.90 + 2.92 + 1.55 + 1.88 = 44.30 (before tax); 44.30 + 6.57 tax = 50.87. Equal.
- Credits: 50.00 − 0.57 = 49.43 applied; 50.87 − 49.43 = 1.44 out of pocket. Equal.
- Strict basis: 50.87 + 0.95 + 0.00 = 51.82, above the $25 ceiling (instructor condition A10,
  `docs/agent-runs/instructor-approval-2026-11-19.md`). A10: NOT MET on the strict basis.
- Project-only basis: the tax rate of this bill is 6.57 / 44.30 = 14.83 %; the accident's $27.86 pre-tax is about
  $31.99 with tax; 50.87 − 31.99 = 18.88, "about $18.9"; plus 0.95 API is about $19.83 ($19.85 when rounded from
  $18.9). The instructor has not agreed to this exclusion (Phase 15 gate, lines 62-66).
- "Others $1.88" is not broken down further in the human's reading.
- Time basis: AWS figures are month to date as read after 13:38 CST on 2026-11-29 (about a day of lag; today's
  cleanup hours may be missing). The Anthropic figure is "data as of Nov 29, 6:33 PM UTC". The November invoice is
  final only in December.
