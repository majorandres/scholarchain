STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K34. Read-only review of the uncommitted change to scripts/smoke-test.sh (in-script SigV4 signer for --aws) and the new untracked scripts/lib/sigv4_botocore_check.py.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported by infra-engineer, not observed by me: bash -n OK, shellcheck -x clean, `--self-test` exit 0 with PASS for hmac-rfc4231-2, get-vanilla, signing-key-iam and the three canon-uri cases, and botocore-crosscheck SKIP.
VALIDATION RESULTS: I read both files in full, plus scripts/lib/common.sh (sc_fail, sc_refuse, sc_need_tool, sc_usage), scripts/deploy.sh lines 300-339, infra/terraform/modules/runtime_compute/main.tf (API Gateway resources) and core StableIds (job and evidence ID formulas). The checklist results are below.
 1. SigV4 layout is correct (smoke-test.sh:135-162).
    - The canonical request is METHOD, URI, query, headers each "name:value\n", a blank line, signed headers, then the payload hash. Headers are in sorted order: content-type, host, x-amz-date, x-amz-security-token.
    - The credential scope, the string to sign and the key chain (AWS4+secret, then date, region, service, aws4_request) are all correct.
    - The double encoding is right for execute-api: the sent path is encoded again, and '/', '-', '.', '_' and '~' are kept, so %3A becomes %253A. This matches botocore's quote(path, safe='/~') applied to an already-encoded path.
    - The signed host matches what curl sends. The API is an HTTP API (aws_apigatewayv2_api) with stage "$default" (main.tf:277, 321-323). deploy.sh passes the api_endpoint output, which has no stage path, and the URL check at line 267 refuses any path or port. So there is no stage prefix and no port to sign.
    - The signed content-type "application/json" is byte-identical to the header sent at line 308. curl's other headers (User-Agent, Accept, Content-Length, Idempotency-Key, Expect) do not need to be signed.
    - Job and evidence IDs use only ':' as a reserved character, and both are mapped to %3A (lines 361, 382).
 2. The payload hash is taken over exactly the bytes sent. The hash reads the body file from stdin (line 314), and curl sends the same file with --data-binary @file (line 308), which does not strip newlines. bad.json is written without a trailing newline.
 3. Secrets. No secret, derived key or token reaches a process's arguments. printf is a builtin, and openssl reads the key bytes only on stdin. Nothing is printed, set -x is not used, and smoke-record.json holds only status codes and IDs. The `-K -` quoting is safe: the AKID is alphanumeric, the signature is hex and STS tokens are base64, so no value contains '"' or '\'. The one gap is finding 4.
 4. HMAC is handled correctly.
    - Keys longer than 64 bytes are hashed first (line 83). That case cannot occur here anyway: the longest key is "AWS4" plus a 40-character secret, 44 bytes.
    - Binary data moves only through pipes, made by builtin printf "\xHH". Bash variables hold only hex. The RFC 4231 case passing supports this.
 5. The self-test calls the live functions (sigv4_hmac_hex, sigv4_signing_key_hex, sigv4_authorization, sigv4_uri_encode_path), not a parallel copy. It would fail if the second encoding were removed inside sigv4_uri_encode_path. It would not catch a bypass inside sigv4_authorization (finding 1).
 6. --local is fine. The local branch at line 328 is a plain curl, and the local URL check is intact. deploy.sh:333 calls `bash ".../smoke-test.sh"`, so mode 0644 is fine. --self-test exits inside the argument loop, because sc_fail exits.
 7. The python helper only feeds the offline check. Its absence, an ImportError or any non-zero exit turns the cross-check into SKIP (lines 193-204). Only an exit 0 with a different header fails --self-test, and --aws never runs the helper. scripts/** belongs to infra-engineer, so there is no ownership violation, but the file is outside the "only smoke-test.sh" wording of the work order (finding 5). It runs under `python3 -I`, which also keeps the script's directory and user site-packages off sys.path.
ASSUMPTIONS: The orchestrator did not supply a diff against HEAD. I reviewed the full current files instead, so "--local unchanged" is checked against the current code, not a baseline. I could not fetch AWS's published vectors. The expected values at lines 180, 183 and 186 match what I recognise as RFC 4231 case 2, the AWS get-vanilla signature and the AWS IAM signing-key example, and an independent implementation reproducing all three is strong evidence that they are right. I have not seen the signer work against live API Gateway.
RISKS: In the reported run, nothing offline covers the POST + content-type + session-token path that checks 3, 5 and 6 use, because the botocore cross-check was skipped. A defect there would show only as a live, billed 403. The first human --aws run is the real acceptance test.
MANUAL ACTION REQUIRED: The human runs `scripts/smoke-test.sh --aws <api_endpoint>` with the signing profile in a plain shell, and confirms that checks 3 and 4 no longer return 403.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human commit of K34 after the live --aws smoke run.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/scripts/smoke-test.sh:141, 182-190, 193-204 | Replace line 141 with `canon_uri="${path:-/}"`, or delete the token lines 151-154. Every case the reported run executes still passes: get-vanilla uses path "/" with no body and no token, and the canon-uri cases call the encoder directly. The only case that would catch this is the botocore cross-check, which is SKIP whenever botocore is not importable under `python3 -I` (AWS CLI v2 bundles its own botocore). | A regression in the live POST or %3A signing path passes --self-test and shows up only as a live 403. | infra-engineer | Re-read lines 141, 151-154 and 182-204. Suggested fix: a fixed expected Authorization value for the line-199 request, or the AWS suite's post-sts-token and post-header vectors. |
| 2 | MINOR | /home/majorandres/scholarchain/scripts/smoke-test.sh:181, 184 | The comments call the expected values "the orchestrator's recollection". | The evidence for "covered by AWS's published SigV4 vectors" is labelled unsourced. The values themselves appear correct (see ASSUMPTIONS). | infra-engineer | Re-read. Cite the AWS test-suite and "derive a signing key" sources instead. |
| 3 | MINOR | /home/majorandres/scholarchain/scripts/smoke-test.sh:143 | A query `a=1&a-b=2`: sorting whole "name=value" strings gives `a-b=2&a=1`, but SigV4 sorts by name and so wants `a=1&a-b=2`. Values are not re-encoded either. | Latent 403 for any future query-string request. No current request has a query. | infra-engineer | Re-read line 143 and all calls of request(). None passes a '?'. |
| 4 | MINOR | /home/majorandres/scholarchain/scripts/smoke-test.sh:291-296 vs 16-18, 282-284 | Running under bash 5.0 or older, such as Ubuntu 20.04: `jq ... <<< "${creds_json}"` is backed by a temporary file in TMPDIR that holds the SecretAccessKey and SessionToken. Bash 5.1 and later use a pipe when the JSON is smaller than the pipe buffer. | A short-lived on-disk copy of the credentials, which contradicts the "never a file" claim. Fix: `printf '%s' "${creds_json}" \| jq ...`. | infra-engineer | Re-read. Behaviour depends on the bash version. |
| 5 | MINOR | /home/majorandres/scholarchain/scripts/lib/sigv4_botocore_check.py:1-47 | It is a new file although the work order said to change only smoke-test.sh. | Scope disclosure only. It is inside infra-engineer's scripts/** fence, and its absence or failure only produces SKIP (smoke-test.sh:193-204), never a failure of --aws. | infra-engineer | Re-read both files. |

FINDINGS BY OWNER
infra-engineer: 1, 2, 3, 4, 5

---
Orchestrator notes (not part of the agent's report):
- VERDICT APPROVE, 5 MINOR findings, none blocking. Deferred to the gate list for a later infra-engineer pass:
  finding 1 (a fixed POST + token + %3A vector in the self-test), 2 (source citation in comments), 3 (query sort by
  name; no current query), 4 (here-string temp file on bash 5.0 or older).
- Finding 4 does not apply on this machine: the orchestrator observed GNU bash 5.1.16, which uses a pipe for a
  here-string of this size.
- Finding 5: the orchestrator recommends the human delete the untracked botocore helper and not commit it; the
  self-test then reports SKIP, as in the observed run.
- The previous approach (`curl --aws-sigv4` with `user = "AKID:SECRET"` through `-K -`) used the same printf/pipe
  mechanism; the signer adds no new exposure on bash 5.1.
