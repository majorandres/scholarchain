# Entity-resolution evaluation

Labeled pairs used: 289, unsure (left out): 5

## researcher resolution

Unsure labels left out of every metric: 2

REJECTED on the exact-ID path (different identifiers, not scored): 10 pairs, of which labeled non-match 10, match 0. REJECTED by score: 51 pairs, of which labeled non-match 49, match 2.

| path | pairs | precision | recall (among candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| all | 168 | 0.959 | 0.485 | 0.644 | 0.720 |
| exact_id | 19 | 0.778 | 1.000 | 0.875 | 1.000 |
| deterministic_bibliographic | 20 | 1.000 | 0.950 | 0.974 | 1.000 |
| probabilistic | 70 | 1.000 | 0.667 | 0.800 | 1.000 |
| llm_adjudicated | 59 | 1.000 | 0.025 | 0.049 | 0.203 |

## work resolution

Unsure labels left out of every metric: 3

REJECTED on the exact-ID path (different identifiers, not scored): 23 pairs, of which labeled non-match 22, match 1. REJECTED by score: 35 pairs, of which labeled non-match 35, match 0.

| path | pairs | precision | recall (among candidate pairs) | F1 | coverage |
|---|---|---|---|---|---|
| all | 121 | 1.000 | 0.962 | 0.980 | 0.686 |
| exact_id | 48 | 1.000 | 0.962 | 0.980 | 1.000 |
| deterministic_bibliographic | 0 | n/a | n/a | n/a | n/a |
| probabilistic | 43 | n/a | n/a | n/a | 0.302 |
| llm_adjudicated | 30 | n/a | n/a | n/a | 0.733 |


## Label corrections (P5-17)

Corrections applied: 0 (no corrections file). The labels after corrections equal the frozen labels, so every `after` value below equals its `before` value.

Corrected labels are written to `labels-v2-corrected.csv` in this directory. Nothing is written next to the human labels.

## Before and after, with 95% Wilson intervals

Intervals are Wilson score intervals at 95%. `n` is the denominator: accepted pairs for precision, labeled matches for recall. Below n=30 the interval is marked `small n`. An interval with n=0 is undefined and is shown as such.

### researcher

| scope | metric | before (frozen labels) | after (corrected labels) |
|---|---|---|---|
| all | labeled pairs | 168 | 168 |
| all | precision | 0.959 [0.863, 0.989] n=49 | 0.959 [0.863, 0.989] n=49 |
| all | recall (among candidate pairs) | 0.485 [0.388, 0.583] n=97 | 0.485 [0.388, 0.583] n=97 |
| all | F1 | 0.644 | 0.644 |
| all | coverage | 0.720 | 0.720 |
| exact_id | labeled pairs | 19 | 19 |
| exact_id | precision | 0.778 [0.453, 0.937] n=9 (small n) | 0.778 [0.453, 0.937] n=9 (small n) |
| exact_id | recall (among candidate pairs) | 1.000 [0.646, 1.000] n=7 (small n) | 1.000 [0.646, 1.000] n=7 (small n) |
| exact_id | F1 | 0.875 | 0.875 |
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

### work

| scope | metric | before (frozen labels) | after (corrected labels) |
|---|---|---|---|
| all | labeled pairs | 121 | 121 |
| all | precision | 1.000 [0.867, 1.000] n=25 (small n) | 1.000 [0.867, 1.000] n=25 (small n) |
| all | recall (among candidate pairs) | 0.962 [0.811, 0.993] n=26 (small n) | 0.962 [0.811, 0.993] n=26 (small n) |
| all | F1 | 0.980 | 0.980 |
| all | coverage | 0.686 | 0.686 |
| exact_id | labeled pairs | 48 | 48 |
| exact_id | precision | 1.000 [0.867, 1.000] n=25 (small n) | 1.000 [0.867, 1.000] n=25 (small n) |
| exact_id | recall (among candidate pairs) | 0.962 [0.811, 0.993] n=26 (small n) | 0.962 [0.811, 0.993] n=26 (small n) |
| exact_id | F1 | 0.980 | 0.980 |
| exact_id | coverage | 1.000 | 1.000 |
| deterministic_bibliographic | labeled pairs | 0 | 0 |
| deterministic_bibliographic | precision | undefined (n=0) | undefined (n=0) |
| deterministic_bibliographic | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| deterministic_bibliographic | F1 | n/a | n/a |
| deterministic_bibliographic | coverage | n/a | n/a |
| probabilistic | labeled pairs | 43 | 43 |
| probabilistic | precision | undefined (n=0) | undefined (n=0) |
| probabilistic | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| probabilistic | F1 | n/a | n/a |
| probabilistic | coverage | 0.302 | 0.302 |
| llm_adjudicated | labeled pairs | 30 | 30 |
| llm_adjudicated | precision | undefined (n=0) | undefined (n=0) |
| llm_adjudicated | recall (among candidate pairs) | undefined (n=0) | undefined (n=0) |
| llm_adjudicated | F1 | n/a | n/a |
| llm_adjudicated | coverage | 0.733 | 0.733 |

## Held-out rule (P5-17)

All labels are held-out. The policy, thresholds, weights and prompt were frozen before labeling. This evaluation tunes nothing. The threshold tables are descriptive only. A threshold read from them would be chosen with gold labels and would need a new policy version, reported as such.

## LLM path (P5-19)

- researcher: applied in the resolve run 240 answers, abstention rate 0.842; cache entries 240, abstention rate 0.842. Abstain reason codes (cache): {"AFFILIATION_MATCH":7,"AFFILIATION_MISMATCH":24,"COAUTHOR_OVERLAP":79,"COMMON_NAME_RISK":200,"INSUFFICIENT_EVIDENCE":186,"NAME_COMPATIBLE":200,"NAME_CONFLICT":3,"NO_COAUTHOR_OVERLAP":124,"TITLE_MATCH":1,"TITLE_MISMATCH":86,"VENUE_MATCH":8,"VENUE_MISMATCH":173,"YEAR_CONSISTENT":36,"YEAR_INCONSISTENT":2}. Invalid reasons (cache): {"cited_field_not_in_input":1}
- work: applied in the resolve run 30 answers, abstention rate 0.267; cache entries 30, abstention rate 0.267. Abstain reason codes (cache): {"AUTHOR_LIST_MISMATCH":8,"COMMON_NAME_RISK":3,"INSUFFICIENT_EVIDENCE":8,"TITLE_MATCH":8,"VENUE_MISMATCH":3,"YEAR_CONSISTENT":1}. Invalid reasons (cache): {}

Details in `llm-path.json`.

False positives: 2 (see false-positives.csv). False negatives: 51 (see false-negatives.csv).
