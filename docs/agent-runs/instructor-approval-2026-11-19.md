# Instructor approval of the scaled-down AWS experiments (2026-11-19)

Human-owned record. The request was sent by Andres Popoca on 2026-11-19. The instructor replied the same day: **approved, with conditions**. Every phase from 7 onward, the run procedure and the final report follow the conditions below.

## What was requested
1. Integrated AWS runs at about 10k and about 50k real DBLP works, instead of 100k, with bounded OpenAlex, Crossref and ORCID enrichment.
2. At most 10k vectors in S3 Vectors, embedded with Voyage AI `voyage-4-lite`.
3. An elasticity experiment on two EMR cluster sizes with the same 50k-work job.
4. The 294-pair gold set (289 usable) as the held-out entity-resolution evaluation.
5. Anthropic API (Claude Haiku 5.5) for adjudication and synthesis, Voyage AI for embeddings, with the Bedrock switch kept.

## Instructor's reply (verbatim, except one paraphrased sentence marked [paraphrased])

> Hello Popoca, Andres,
>
> your progress on the local pipeline is encouraging, particularly the successful execution of all nine MapReduce jobs and entity resolution on approximately 102K real DBLP works. However, local execution does not substitute for demonstrating the integrated application on AWS.
> Your proposed adjustments are approved, subject to the following requirements.
>
> 1. Integrated experiments: run the complete AWS pipeline at approximately 10K and 50K real DBLP works instead of the original 100K requirement. Both experiments must exercise the required components, including Hadoop MapReduce on EMR, Spark graph analytics, Neptune, DynamoDB, S3 Vectors, and the HTTP service. Document execution times, resource utilization, costs, and scalability differences. The bounded OpenAlex, Crossref, and ORCID enrichment is acceptable, provided that you explain the selection methodology and report the actual coverage.
> 2. S3 Vectors: use up to 10K real vectors generated with Voyage AI voyage-4-lite. A smaller number is acceptable if justified by the available meaningful data or resource constraints. Document the actual count, embedding methodology, and successful ingestion and retrieval. The 10K-vector limit is independent of the 10K and 50K DBLP work counts.
> 3. Elasticity experiment: of course, comparing the same 50K-work workload on two different EMR cluster sizes is acceptable. However, the experiment must demonstrate meaningful differences in allocated resources and their effects on execution time, utilization, and cost. Keep the workload, software configuration, and input data identical across both experiments so that the comparison is valid. Explain the limitations of evaluating only two cluster configurations. Note that changing cluster sizes demonstrates resource scaling and its performance effects; it does not, by itself, establish automatic elasticity.
> 4. Entity-resolution gold set: your 294 manually reviewed candidate pairs, including 289 usable pairs after excluding uncertain cases, exceed the original 200-pair requirement and are acceptable. Since you have not used these pairs for threshold selection, weight optimization, or prompt tuning, they may serve as an independent held-out evaluation set. No additional calibration split is necessary if all configuration choices were made independently of these pairs. Report the positive and negative counts, including hard negatives, the confusion matrix, precision, recall, F1, and 95% confidence intervals. Explain how uncertain pairs were excluded and discuss the limitations of the sample size and selection process. Do not use the held-out results for subsequent tuning without establishing a new independent evaluation set.
> 5. Models: using the Anthropic API for adjudication and answer synthesis and Voyage AI for embeddings is acceptable, provided that the Bedrock implementation remains configurable. Document the exact model identifiers, configurations, and API costs, and demonstrate the relevant functionality using the selected providers.
>
> The $25 spending limit remains unchanged. It includes AWS resource consumption before credits are applied and all external API expenses. Continue monitoring your costs carefully and terminate unnecessary resources after each experiment.
>
> Your required next steps are to complete and validate the integrated AWS deployment, demonstrate the entire pipeline on a small real DBLP dataset, and then conduct the approved 10K and 50K experiments. Subsequently, complete the two-configuration EMR scaling experiment, vector retrieval evaluation, and entity-resolution analysis.
>
> In your final report, clearly distinguish between local execution, fixture-based testing, and functionality demonstrated on AWS using real data. Include actual dataset sizes, experimental configurations, measurements, costs before and after credits, and limitations. Your 102K-work local execution provides useful additional evidence, but it does not replace the required cloud experiments.
>
> [paraphrased] Finally, the approval of reduced experimental scales removes no required functionality, and it does not by itself guarantee a top grade. Your project will be evaluated based on implementation correctness, completeness, reproducibility, and the quality of your experimental evidence.
> You may proceed with the proposed adjustments.

## Conditions and where each is met
| # | Condition | Where | Status |
|---|---|---|---|
| A1 | A **small real-DBLP run first**, end to end on AWS, before the 10k run. | Phase 14. Same deployment as the 10k run, so Neptune and NAT hours are not paid twice. A small slice still has to be cut. | New; open |
| A2 | 10k and 50k runs each use EMR Hadoop, Spark, Neptune, DynamoDB, S3 Vectors and the HTTP service. | Phases 14–15 | Open |
| A3 | Per run: execution time per stage, resource use (YARN and CloudWatch), cost, and the differences between scales. | `run-bounded-pipeline.sh` (Phase 13) captures them; report | Open |
| A4 | Enrichment: explain how the subset was chosen and report the actual coverage per source (OpenAlex, Crossref, ORCID). | Phase 3–4 records give the method; the report gives coverage per run | Partly recorded |
| A5 | Vectors: at most 10k real `voyage-4-lite` vectors, with the actual count, the embedding method, and evidence of ingestion and retrieval. Fewer only with a stated reason. | Phase 8; retrieval evaluation in Phase 15 | Open |
| A6 | Elasticity: the same 50k input, the same jar and the same configuration on two cluster sizes that differ meaningfully. Each size is fixed for its run (no managed scaling during the comparison). Report time, utilization and cost, and the limits of two points. Call it resource scaling, not automatic elasticity. | Phase 15 | Open |
| A7 | ER: positive and negative counts **including hard negatives**, confusion matrix, precision, recall, F1, 95% intervals; how the 5 unsure pairs were left out; limits of the sample and of how it was selected. | `phase-05/b3-results-final/evaluation.md` has counts, confusion matrices, P/R/F1 and Wilson intervals for P and R. **Missing: a hard-negative count and an F1 interval.** Both are computed at report time from the frozen labels and outputs. | Partly met |
| A8 | **The gold set is frozen.** No threshold, weight, prompt or policy change may use the held-out results. Any later ER change needs a new, independent evaluation set. Repair-01 (P5-20, P5-21) changed only how the evaluation counts and how the run is identified, not the matching. | All later phases | In force |
| A9 | Models: exact identifiers (`claude-haiku-5-5`, `voyage-4-lite`), configurations and API costs; Bedrock stays configurable; the chosen providers are shown working. | Phases 9–10; report | Open |
| A10 | $25 ceiling unchanged: AWS before credits plus all API costs. Tear down after each experiment. | Budget alarms (Phase 12); `cleanup.sh` after each run | In force |
| A11 | Report keeps local, fixture and real-AWS evidence apart, with dataset sizes, configurations, measurements, costs before and after credits, and limitations. The 102k local run is extra evidence only. | Phase 16 report | Open |
