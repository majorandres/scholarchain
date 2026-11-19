# Entity-resolution evaluation

Labeled pairs used: 289, unsure (left out): 5

## researcher resolution

Unsure labels left out of every metric: 2

REJECTED on the exact-ID path (different identifiers, not scored): 10 pairs, of which labeled non-match 10, match 0. REJECTED by score: 51 pairs, of which labeled non-match 49, match 2.

Candidate pairs only: the rows below count the labeled pairs that have a decision record. The exact_group_check row holds the labeled pairs with no decision record (cluster-level checks on complete J04 exact groups), counted in no other row.

| path | pairs | precision | recall (among candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| all | 159 | 1.000 | 0.444 | 0.615 | 0.704 |
| exact_id | 10 | n/a | n/a | n/a | 1.000 |
| deterministic_bibliographic | 20 | 1.000 | 0.950 | 0.974 | 1.000 |
| probabilistic | 70 | 1.000 | 0.667 | 0.800 | 1.000 |
| llm_adjudicated | 59 | 1.000 | 0.025 | 0.049 | 0.203 |

| scope | pairs | precision | recall (cluster-level, not candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| exact_group_check | 9 | 0.778 | 1.000 | 0.875 | 1.000 |

## work resolution

Unsure labels left out of every metric: 3

REJECTED on the exact-ID path (different identifiers, not scored): 23 pairs, of which labeled non-match 22, match 1. REJECTED by score: 56 pairs, of which labeled non-match 56, match 0.

Candidate pairs only: the rows below count the labeled pairs that have a decision record. The exact_group_check row holds the labeled pairs with no decision record (cluster-level checks on complete J04 exact groups), counted in no other row.

| path | pairs | precision | recall (among candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| all | 96 | n/a | 0.000 | n/a | 0.823 |
| exact_id | 23 | n/a | 0.000 | n/a | 1.000 |
| deterministic_bibliographic | 0 | n/a | n/a | n/a | n/a |
| probabilistic | 13 | n/a | n/a | n/a | 1.000 |
| llm_adjudicated | 60 | n/a | n/a | n/a | 0.717 |

| scope | pairs | precision | recall (cluster-level, not candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| exact_group_check | 25 | 1.000 | 1.000 | 1.000 | 1.000 |


## Label corrections (P5-17)

Corrections applied: 0 (no corrections file). The labels after corrections equal the frozen labels, so every `after` value below equals its `before` value.

Corrected labels are written to `labels-v2-corrected.csv` in this directory. Nothing is written next to the human labels.

## Before and after, with 95% Wilson intervals

Intervals are Wilson score intervals at 95%. `n` is the denominator: accepted pairs for precision, labeled matches for recall. Below n=30 the interval is marked `small n`. An interval with n=0 is undefined and is shown as such. `all` and each path count only pairs with a decision record; `exact_group_check` holds the labeled pairs with no decision record (cluster-level checks on complete J04 exact groups).

### researcher

| scope | metric | before (frozen labels) | after (corrected labels) |
|---|---|---|---|
| all | labeled pairs | 159 | 159 |
| all | precision | 1.000 [0.912, 1.000] n=40 | 1.000 [0.912, 1.000] n=40 |
| all | recall (among candidate pairs) | 0.444 [0.346, 0.547] n=90 | 0.444 [0.346, 0.547] n=90 |
| all | F1 | 0.615 | 0.615 |
| all | coverage | 0.704 | 0.704 |
| exact_id | labeled pairs | 10 | 10 |
| exact_id | precision | undefined (n=0) | undefined (n=0) |
| exact_id | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| exact_id | F1 | n/a | n/a |
| exact_id | coverage | 1.000 | 1.000 |
| deterministic_bibliographic | labeled pairs | 20 | 20 |
| deterministic_bibliographic | precision | 1.000 [0.832, 1.000] n=19 (small n) | 1.000 [0.832, 1.000] n=19 (small n) |
| deterministic_bibliographic | recall (among candidate pairs) | 0.950 [0.764, 0.991] n=20 (small n) | 0.950 [0.764, 0.991] n=20 (small n) |
| deterministic_bibliographic | F1 | 0.974 | 0.974 |
| deterministic_bibliographic | coverage | 1.000 | 1.000 |
| probabilistic | labeled pairs | 70 | 70 |
| probabilistic | precision | 1.000 [0.839, 1.000] n=20 (small n) | 1.000 [0.839, 1.000] n=20 (small n) |
| probabilistic | recall (among candidate pairs) | 0.667 [0.488, 0.808] n=30 | 0.667 [0.488, 0.808] n=30 |
| probabilistic | F1 | 0.800 | 0.800 |
| probabilistic | coverage | 1.000 | 1.000 |
| llm_adjudicated | labeled pairs | 59 | 59 |
| llm_adjudicated | precision | 1.000 [0.207, 1.000] n=1 (small n) | 1.000 [0.207, 1.000] n=1 (small n) |
| llm_adjudicated | recall (among candidate pairs) | 0.025 [0.004, 0.129] n=40 | 0.025 [0.004, 0.129] n=40 |
| llm_adjudicated | F1 | 0.049 | 0.049 |
| llm_adjudicated | coverage | 0.203 | 0.203 |
| exact_group_check | labeled pairs | 9 | 9 |
| exact_group_check | precision | 0.778 [0.453, 0.937] n=9 (small n) | 0.778 [0.453, 0.937] n=9 (small n) |
| exact_group_check | recall (cluster-level, not candidate pairs) | 1.000 [0.646, 1.000] n=7 (small n) | 1.000 [0.646, 1.000] n=7 (small n) |
| exact_group_check | F1 | 0.875 | 0.875 |
| exact_group_check | coverage | 1.000 | 1.000 |

### work

| scope | metric | before (frozen labels) | after (corrected labels) |
|---|---|---|---|
| all | labeled pairs | 96 | 96 |
| all | precision | undefined (n=0) | undefined (n=0) |
| all | recall (among candidate pairs) | 0.000 [0.000, 0.793] n=1 (small n) | 0.000 [0.000, 0.793] n=1 (small n) |
| all | F1 | n/a | n/a |
| all | coverage | 0.823 | 0.823 |
| exact_id | labeled pairs | 23 | 23 |
| exact_id | precision | undefined (n=0) | undefined (n=0) |
| exact_id | recall (among candidate pairs) | 0.000 [0.000, 0.793] n=1 (small n) | 0.000 [0.000, 0.793] n=1 (small n) |
| exact_id | F1 | n/a | n/a |
| exact_id | coverage | 1.000 | 1.000 |
| deterministic_bibliographic | labeled pairs | 0 | 0 |
| deterministic_bibliographic | precision | undefined (n=0) | undefined (n=0) |
| deterministic_bibliographic | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| deterministic_bibliographic | F1 | n/a | n/a |
| deterministic_bibliographic | coverage | n/a | n/a |
| probabilistic | labeled pairs | 13 | 13 |
| probabilistic | precision | undefined (n=0) | undefined (n=0) |
| probabilistic | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| probabilistic | F1 | n/a | n/a |
| probabilistic | coverage | 1.000 | 1.000 |
| llm_adjudicated | labeled pairs | 60 | 60 |
| llm_adjudicated | precision | undefined (n=0) | undefined (n=0) |
| llm_adjudicated | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| llm_adjudicated | F1 | n/a | n/a |
| llm_adjudicated | coverage | 0.717 | 0.717 |
| exact_group_check | labeled pairs | 25 | 25 |
| exact_group_check | precision | 1.000 [0.867, 1.000] n=25 (small n) | 1.000 [0.867, 1.000] n=25 (small n) |
| exact_group_check | recall (cluster-level, not candidate pairs) | 1.000 [0.867, 1.000] n=25 (small n) | 1.000 [0.867, 1.000] n=25 (small n) |
| exact_group_check | F1 | 1.000 | 1.000 |
| exact_group_check | coverage | 1.000 | 1.000 |

## Held-out rule (P5-17)

All labels are held-out. The policy, thresholds, weights and prompt were frozen before labeling. This evaluation tunes nothing. The threshold tables are descriptive only. A threshold read from them would be chosen with gold labels and would need a new policy version, reported as such.

## LLM path (P5-19)

- researcher: applied in the resolve run 241 answers (1 by shared key), abstention rate 0.838; cache entries (one per call) 240, abstention rate 0.842. Abstain reason codes (cache): {"AFFILIATION_MATCH":7,"AFFILIATION_MISMATCH":24,"COAUTHOR_OVERLAP":79,"COMMON_NAME_RISK":200,"INSUFFICIENT_EVIDENCE":186,"NAME_COMPATIBLE":200,"NAME_CONFLICT":3,"NO_COAUTHOR_OVERLAP":124,"TITLE_MATCH":1,"TITLE_MISMATCH":86,"VENUE_MATCH":8,"VENUE_MISMATCH":173,"YEAR_CONSISTENT":36,"YEAR_INCONSISTENT":2}. Invalid reasons (cache): {"cited_field_not_in_input":1}
- work: applied in the resolve run 60 answers (30 by shared key), abstention rate 0.283; cache entries (one per call) 30, abstention rate 0.267. Abstain reason codes (cache): {"AUTHOR_LIST_MISMATCH":8,"COMMON_NAME_RISK":3,"INSUFFICIENT_EVIDENCE":8,"TITLE_MATCH":8,"VENUE_MISMATCH":3,"YEAR_CONSISTENT":1}. Invalid reasons (cache): {}

Rule: answers applied ≥ calls. A cached answer is applied to every unresolved-band candidate whose canonical input equals the entry's (`applied_by_shared_key`), selected or not, so the answers applied can exceed the calls made. Details in `llm-path.json`.

Note: blocking recall on silver pairs is not informative by construction (J05 collapses complete groups before J06, so those pairs are never candidates).

False positives: 2 (see false-positives.csv). False negatives: 51 (see false-negatives.csv). Of these, 2 false positives and 0 false negatives have no decision record (exact_group_check).
