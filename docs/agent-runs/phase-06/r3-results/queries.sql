-- schemas_collab
DESCRIBE metrics_type_collaboration
-- schemas_communities_membership
DESCRIBE communities_type_membership
-- schemas_communities_summary
DESCRIBE communities_type_summary
-- distributions
SELECT window, 'P_r publicationCount' AS metric, count(1) AS n, min(publicationCount) AS minimum, percentile(publicationCount, array(0.5, 0.9, 0.99)) AS p50_p90_p99, max(publicationCount) AS maximum FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'C_r distinctCoauthorCount', count(1), min(distinctCoauthorCount), percentile(distinctCoauthorCount, array(0.5, 0.9, 0.99)), max(distinctCoauthorCount) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'T_r totalCoauthorOccurrences', count(1), min(totalCoauthorOccurrences), percentile(totalCoauthorOccurrences, array(0.5, 0.9, 0.99)), max(totalCoauthorOccurrences) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'A_r averageCoauthorsPerPaper', count(averageCoauthorsPerPaper), min(averageCoauthorsPerPaper), percentile(averageCoauthorsPerPaper, array(0.5, 0.9, 0.99)), max(averageCoauthorsPerPaper) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'M_r maxCoauthorsOnOnePaper', count(1), min(maxCoauthorsOnOnePaper), percentile(maxCoauthorsOnOnePaper, array(0.5, 0.9, 0.99)), max(maxCoauthorsOnOnePaper) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'W_r weightedDegree', count(1), min(weightedDegree), percentile(weightedDegree, array(0.5, 0.9, 0.99)), max(weightedDegree) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'oversizeWorkCount', count(1), min(oversizeWorkCount), percentile(oversizeWorkCount, array(0.5, 0.9, 0.99)), max(oversizeWorkCount) FROM metrics_type_collaboration GROUP BY window
UNION ALL
SELECT window, 'coreness', count(1), min(coreness), percentile(coreness, array(0.5, 0.9, 0.99)), max(coreness) FROM metrics_type_kcore GROUP BY window
UNION ALL
SELECT window, 'participationCoefficient', count(participationCoefficient), min(participationCoefficient), percentile(participationCoefficient, array(0.5, 0.9, 0.99)), max(participationCoefficient) FROM metrics_type_bridge GROUP BY window
UNION ALL
SELECT window, 'crossCommunityDegree', count(1), min(crossCommunityDegree), percentile(crossCommunityDegree, array(0.5, 0.9, 0.99)), max(crossCommunityDegree) FROM metrics_type_bridge GROUP BY window
UNION ALL
SELECT window, 'externalCommunitiesTouched', count(1), min(externalCommunitiesTouched), percentile(externalCommunitiesTouched, array(0.5, 0.9, 0.99)), max(externalCommunitiesTouched) FROM metrics_type_bridge GROUP BY window
UNION ALL
SELECT window, 'communitiesTouched', count(1), min(communitiesTouched), percentile(communitiesTouched, array(0.5, 0.9, 0.99)), max(communitiesTouched) FROM metrics_type_bridge GROUP BY window
-- oversize_rows_per_window
SELECT window, count(1) AS metricRows, sum(CASE WHEN oversizeWorkCount > 0 THEN 1 ELSE 0 END) AS rowsWithOversizeWorks, sum(CASE WHEN oversizeWorkCount > 0 AND oversizeWorkCount = publicationCount THEN 1 ELSE 0 END) AS rowsAllWorksOversize, sum(oversizeWorkCount) AS oversizeWorkIncidences, max(oversizeWorkCount) AS maxOversizeWorkCount FROM metrics_type_collaboration GROUP BY window ORDER BY window
-- distributions_resolved_only
SELECT window, 'C_r distinctCoauthorCount (resolved researchers only)' AS metric, count(1) AS n, min(distinctCoauthorCount) AS minimum, percentile(distinctCoauthorCount, array(0.5, 0.9, 0.99)) AS p50_p90_p99, max(distinctCoauthorCount) AS maximum FROM metrics_type_collaboration WHERE resolved GROUP BY window
UNION ALL
SELECT window, 'W_r weightedDegree (resolved researchers only)', count(1), min(weightedDegree), percentile(weightedDegree, array(0.5, 0.9, 0.99)), max(weightedDegree) FROM metrics_type_collaboration WHERE resolved GROUP BY window
-- components_summary
SELECT * FROM components_type_summary ORDER BY window, scope
-- communities_summary
SELECT * FROM communities_type_summary ORDER BY window, scope
-- communities_by_scope
SELECT window, scope, count(1) AS communities, sum(CASE WHEN resolvedMembers = communitySize THEN 1 ELSE 0 END) AS fully_resolved_communities, max(communitySize) AS largest, percentile(communitySize, array(0.5, 0.9, 0.99)) AS size_p50_p90_p99 FROM communities_type_community GROUP BY window, scope ORDER BY window, scope
-- path_pairs
SELECT pairId, nodeA, nodeB, origin, status, hopDistance, size(pathNodeIds) AS pathNodes, pathNodeIds FROM path_evidence_type_pair ORDER BY pairId
-- path_status
SELECT status, origin, count(1) AS pairs FROM path_evidence_type_pair GROUP BY status, origin ORDER BY status, origin
-- path_hop_histogram_pairs
SELECT hopDistance, count(1) AS pairs FROM path_evidence_type_pair GROUP BY hopDistance ORDER BY hopDistance
-- path_benchmark_distinct_researchers
SELECT count(DISTINCT n) AS distinctResearchers, count(1) AS endpointsListed FROM (SELECT nodeA AS n FROM path_evidence_type_pair WHERE origin = 'benchmark' UNION ALL SELECT nodeB FROM path_evidence_type_pair WHERE origin = 'benchmark') t
-- path_diameter
SELECT window, windowStart, windowEnd, scope, componentId, componentSize, requestedSampleSize, sampleSize, seed, exact, percentile, reachablePairs, averagePathLength, effectiveDiameter, maxObservedDistance, bfsExhausted, maxPathHops, hopHistogram, metricVersion, runId FROM path_evidence_type_diameter
-- path_steps_per_pair
SELECT pairId, count(1) AS steps, sum(jointPublicationCount) AS jointPublications, sum(size(supportingWorkIds)) AS supportingWorkIds FROM path_evidence_type_step GROUP BY pairId ORDER BY pairId
-- summaries_by_type
SELECT summaryType, count(1) AS summaries, min(length(text)) AS min_chars, max(length(text)) AS max_chars, count(DISTINCT contentHash) AS distinct_hashes FROM semantic_summaries_all GROUP BY summaryType ORDER BY summaryType
-- summary_oversize_sentence
SELECT count(1) AS researcherSummaries, sum(CASE WHEN text LIKE '% Works with more than %' THEN 1 ELSE 0 END) AS withOversizeSentence FROM semantic_summaries_summaryType_researcher
-- summary_samples
SELECT summaryType, summaryId, window, selectionRank, text, contentHash, size(sourceIds) AS sourceIds FROM semantic_summaries_summaryType_researcher WHERE selectionRank <= 2
UNION ALL
SELECT summaryType, summaryId, window, selectionRank, text, contentHash, size(sourceIds) FROM semantic_summaries_summaryType_community WHERE selectionRank <= 2
UNION ALL
SELECT summaryType, summaryId, window, selectionRank, text, contentHash, size(sourceIds) FROM semantic_summaries_summaryType_path WHERE selectionRank <= 2
UNION ALL
SELECT summaryType, summaryId, window, selectionRank, text, contentHash, size(sourceIds) FROM semantic_summaries_summaryType_work WHERE selectionRank <= 2
-- summary_oversize_samples
SELECT summaryId, window, selectionRank, text FROM semantic_summaries_summaryType_researcher WHERE text LIKE '% Works with more than %' ORDER BY selectionRank LIMIT 3
-- rejects_by_stage_reason
SELECT stage, reason, count(1) AS rejects FROM rejects_all GROUP BY stage, reason
-- researcher_nodes
SELECT resolved, count(1) AS researchers FROM nodes_type_researcher GROUP BY resolved ORDER BY resolved
-- coauthor_edges
SELECT window, count(1) AS coauthorEdges, sum(jointPublicationCount) AS jointPublications, sum(CASE WHEN bothResolved THEN 1 ELSE 0 END) AS bothResolvedEdges, max(jointPublicationCount) AS maxJointPublications FROM edges_type_coauthored_with GROUP BY window ORDER BY window
-- researchers_per_window_resolved
SELECT window, resolved, count(1) AS researchers FROM metrics_type_collaboration GROUP BY window, resolved ORDER BY window, resolved
