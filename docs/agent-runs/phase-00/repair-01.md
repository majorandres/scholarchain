# Phase 00 — Repair 01

## Reason
Human review of the first factory-engineer.md draft found four gaps against the course spec:
1. Report contract lacked the project-wide required fields (STATUS, OWNER, BLOCKED-ON, NEXT GATE, etc.).
2. Test-stop invariant said the hook runs tests; the spec requires a marker-file check (.claude/.last-test-run) with a stop_hook_active loop guard.
3. Formatter invariant did not require exiting 0 harmlessly when no Scala file changed.
4. Dangerous-command guard examples were generic; they lacked the project's destructive classes (Terraform, S3, DynamoDB, Neptune, S3 Vectors, ECR, KMS, EMR).

## Repair work order (sent verbatim in the same session)
```text
<paste the exact "Repair round 1..." message you sent>
```

## Result
All four gaps fixed. Only .claude/agents/factory-engineer.md was edited. Re-reviewed by human: accepted.
