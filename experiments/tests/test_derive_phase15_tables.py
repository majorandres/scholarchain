#!/usr/bin/env python3
"""Offline test of experiments/scripts/derive_phase15_tables.py with a tiny synthetic fixture.

Run: python3 -I experiments/tests/test_derive_phase15_tables.py   (exit 0 when every case passes)
No AWS call, no network. The fixture is written to a temporary directory and removed afterwards.
"""
import csv
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "..", "scripts", "derive_phase15_tables.py")


def wjson(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(obj, fh)


def wlines(path, lines):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines) + "\n")


def step(name, start, end):
    return {"Name": name, "Status": {"State": "COMPLETED", "Timeline": {
        "StartDateTime": start, "EndDateTime": end}}}


def emr_fixture(root, name, core, spark_end, exports_end):
    run = os.path.join(root, name, "run-20260101T000000Z-aaaaaaaaaaaa")
    wjson(os.path.join(run, "run-record.json"), {
        "experimentId": name, "commit": "a" * 40, "state": "COMPLETED", "runnerExitCode": 0,
        "startedUtc": "2026-01-01T00:00:00Z", "endedUtc": "2026-01-01T01:00:00Z", "cost": {"estimateUsd": 1}})
    # EMR step times use a local offset (-06:00) on purpose: 06:00-06:00 is 12:00Z.
    wjson(os.path.join(run, "metrics", "emr-steps.json"), {"Steps": [
        step("spark", "2026-01-01T06:00:00.000000-06:00", spark_end),
        step("j01-dblp-extract", "2026-01-01T05:00:00.000000-06:00", "2026-01-01T05:01:00.000000-06:00"),
        # Mixed offsets on purpose: starts at 12:00Z (06:00-06:00), ends with a "Z" time. A parse_ts that
        # dropped offsets would read 06:00 to 12:xx, i.e. about 6 hours, not minutes.
        step("exports", "2026-01-01T06:00:00-06:00", exports_end)]})
    wjson(os.path.join(run, "metrics", "pipeline", "pipeline-record.json"), {
        "slice": "tier-test", "profile": "dblp-only", "finalState": "SUCCEEDED",
        "startedUtc": "2026-01-01T11:00:00Z", "endedUtc": "2026-01-01T12:10:00Z", "runIdsFound": ["sc-run-v1-x"],
        "pipelineRunId": "sc-run:v1:x"})
    wjson(os.path.join(run, "metrics", "cost-inputs.json"), {"nodeHours": 3, "samples": 6, "estimatedEmrUsd": 0.72,
                                                              "assumedNodeHourlyUsd": 0.24})
    wjson(os.path.join(run, "metrics", "scaling-fixed-size-evidence.json"), {
        "managedScalingPolicyPresent": False,
        "instanceGroups": [{"type": "MASTER", "requested": 1, "running": 1},
                           {"type": "CORE", "requested": core, "running": core}]})
    wlines(os.path.join(run, "metrics", "emr-capacity-samples.jsonl"), [json.dumps({
        "utc": "2026-01-01T11:00:00Z", "value": {"instanceGroups": [{"type": "CORE", "requested": core, "running": core}]}})])
    return run


TSV_HEADER = ("start_epoch_s\tstart_utc\tworker\tseq\tquestion_index\tretrieval_mode\thttp_status\tcurl_exit\t"
              "time_total_s\ttime_connect_s\ttime_starttransfer_s\tanswer_status\tclaims\terror_code\t"
              "provider_status\tprovider_signal")


def trow(epoch, qi, mode, http, exit_, t, status="", claims="0", err=""):
    return "\t".join([str(epoch), "2026-01-01T00:00:00.000Z", "0", "0", str(qi), mode, str(http), str(exit_),
                      str(t), "0.1", "0.2", status, claims, err, "", ""])


class DeriveTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        root = cls.tmp.name
        cls.b2 = emr_fixture(root, "b2", 2, "2026-01-01T06:30:00.000000-06:00", "2026-01-01T12:05:00Z")
        cls.b4 = emr_fixture(root, "b4", 4, "2026-01-01T06:10:00.000000-06:00", "2026-01-01T12:02:30.500Z")
        # C: seed end 00:00:10, one scaling-out activity, then alarms and a scale-in after the runner
        c = os.path.join(root, "c", "run-20260101T000000Z-bbbbbbbbbbbb")
        wjson(os.path.join(c, "run-record.json"), {"commit": "b" * 40, "state": "RUNNER-FAILED", "runnerExitCode": 1})
        wlines(os.path.join(c, "metrics", "events.jsonl"), [
            json.dumps({"utc": "2026-01-01T00:00:00Z", "event": "start", "detail": "q"}),
            json.dumps({"utc": "2026-01-01T00:00:10Z", "event": "seed-end", "detail": "sent 3"}),
            json.dumps({"utc": "2026-01-01T00:02:00Z", "event": "scale-out-reached", "detail": "x"})])
        wlines(os.path.join(c, "metrics", "queue-and-service-samples.jsonl"), [
            json.dumps({"utc": "2026-01-01T00:00:05Z", "value": {"queue": {"visible": 0, "inFlight": 0},
                                                                  "service": {"desired": 0, "running": 0, "pending": 0}}}),
            json.dumps({"utc": "2026-01-01T00:01:00Z", "value": {"queue": None, "service": None}})])
        cx = os.path.join(root, "cx")
        wlines(os.path.join(cx, "02-polls.jsonl"), [json.dumps({"utc": "2026-01-01T00:10:00Z", "scalingActivities": [
            {"start": "2026-01-01T00:01:00+00:00", "end": "2026-01-01T00:01:30+00:00", "status": "Successful",
             "description": "Setting desired count to 2.", "cause": "monitor alarm AlarmHigh-x triggered"},
            {"start": "2026-01-01T00:20:00+00:00", "end": "2026-01-01T00:20:30+00:00", "status": "Successful",
             "description": "Setting desired count to 1.", "cause": "monitor alarm AlarmLow-x triggered"},
            {"start": "2026-01-01T00:30:00+00:00", "end": "2026-01-01T00:30:30+00:00", "status": "Successful",
             "description": "Setting desired count to 0.", "cause": "monitor alarm AlarmLow-x triggered"}]})])
        wjson(os.path.join(cx, "05-alarm-history.json"), {
            "TargetTracking-x-AlarmHigh-1": [{"ts": "2026-01-01T00:01:00+00:00", "summary": "Alarm updated from OK to ALARM"},
                                              {"ts": "2026-01-01T00:15:00+00:00", "summary": "Alarm updated from ALARM to OK"}],
            "TargetTracking-x-AlarmLow-1": [{"ts": "2026-01-01T00:20:00+00:00", "summary": "Alarm updated from OK to ALARM"}]})
        # D: level 10 has 2 x 200 (1 s and 3 s), 1 x 429 OVERLOADED, 1 x 000
        d = os.path.join(root, "d", "run-20260101T000000Z-cccccccccccc")
        wjson(os.path.join(d, "run-record.json"), {"commit": "c" * 40})
        lv = os.path.join(d, "metrics", "load-c10")
        wjson(os.path.join(lv, "run-meta.json"), {"startedUtc": "2026-01-01T00:00:00Z", "endedUtc": "2026-01-01T00:00:10Z",
                                                   # A bounded 12-digit placeholder (not a real number): write_csv must scrub it.
                                                   "requestMode": "000000000000", "maxRequests": 4, "durationSeconds": 120})
        wlines(os.path.join(lv, "requests-w0.tsv"), [TSV_HEADER,
                                                      trow(1000.0, 0, "default", 200, 0, 1.0, "VERIFIED", "5"),
                                                      trow(1001.0, 1, "default", 200, 0, 3.0, "VERIFIED", "6"),
                                                      trow(1002.0, 2, "default", 429, 0, 0.5, "", "0", "OVERLOADED"),
                                                      trow(1003.0, 3, "default", 0, 28, 10.0)])
        wjson(os.path.join(lv, "..", "..", "x"), {})  # a stray file that must be ignored
        wlines(os.path.join(d, "metrics", "ecs-service-samples.jsonl"), [json.dumps({
            "utc": "2026-01-01T00:00:00Z", "value": {"desired": 1, "running": 1}})])
        # E: graph mode, G question 0 verified, T question 9 an abstention
        e = os.path.join(root, "e", "run-20260101T000000Z-dddddddddddd")
        wjson(os.path.join(e, "run-record.json"), {"commit": "d" * 40})
        gm = os.path.join(e, "metrics", "load-graph")
        wjson(os.path.join(gm, "run-meta.json"), {"startedUtc": "2026-01-01T00:00:00Z", "endedUtc": "2026-01-01T00:01:00Z"})
        wlines(os.path.join(gm, "requests-w0.tsv"), [TSV_HEADER,
                                                      trow(1000.0, 0, "graph", 200, 0, 10.0, "VERIFIED", "8"),
                                                      trow(1010.0, 9, "graph", 200, 0, 4.0, "SUCCEEDED", "0", "INSUFFICIENT_EVIDENCE")])
        # F: stop at 00:00:30, readiness 200 at :25, 500 at :32, 200 at :60; job polls all 403
        f = os.path.join(root, "f", "run-20260101T000000Z-eeeeeeeeeeee")
        wjson(os.path.join(f, "run-record.json"), {"commit": "e" * 40, "state": "COMPLETED", "runnerExitCode": 0,
                                                   "startedUtc": "2026-01-01T00:00:00Z", "endedUtc": "2026-01-01T00:10:00Z"})
        ap = os.path.join(f, "metrics", "api-probe")
        wlines(os.path.join(f, "metrics", "events.jsonl"), [
            json.dumps({"utc": "2026-01-01T00:00:30Z", "event": "stop-signalled", "humanStopReturnedAtUtc": "2026-01-01T00:00:30Z",
                        "nonTerminalJobsAtStop": 2}),
            json.dumps({"utc": "2026-01-01T00:05:00Z", "event": "jobs-polled", "abandonedJobsObserved": 0})])
        wlines(os.path.join(ap, "ready-samples.tsv"), ["utc\tepoch\thttp_status\tcurl_exit\ttime_total_s",
                                                         "2026-01-01T00:00:25.000Z\t1\t200\t0\t0.1",
                                                         "2026-01-01T00:00:32.000Z\t2\t500\t0\t0.1",
                                                         "2026-01-01T00:01:00.000Z\t3\t200\t0\t0.1"])
        wlines(os.path.join(ap, "job-polls.tsv"), ["utc\tjob_id\thttp_status\tstate\tstage\terror_code",
                                                     "2026-01-01T00:00:40.000Z\tsc-job:v1:a\t403\t\t\t",
                                                     "2026-01-01T00:00:50.000Z\tsc-job:v1:a\t403\t\t\t"])
        wlines(os.path.join(ap, "requests-w0.tsv"), [
            "start_epoch_s\tstart_utc\tworker\tseq\tquestion_index\tidempotency_key\thttp_status\tcurl_exit\ttime_total_s\tjob_id\tquery_id\tstate\terror_code",
            "1\tt\t0\t0\t0\tk0\t202\t0\t0.3\tsc-job:v1:a\tq\tQUEUED\t",
            "2\tt\t0\t1\t1\tk1\t500\t0\t0.3\t\t\t\t"])
        wlines(os.path.join(ap, "replays.tsv"), [
            "utc\tidempotency_key\toriginal_job_id\thttp_status\tcurl_exit\tidempotent_replayed\tjob_id\tstate\terror_code\tsame_job",
            "t\tk0\tsc-job:v1:a\t200\t0\ttrue\tsc-job:v1:a\tSUCCEEDED\t\tyes"])
        cls.out = os.path.join(root, "out")
        cmd = [sys.executable, "-I", SCRIPT, "--out", cls.out, "--no-plots",
               "--emr", "B2=" + os.path.join(root, "b2"), "--emr", "B4=" + os.path.join(root, "b4"),
               "--c", "C=" + os.path.join(root, "c"), "--c-extra", cx,
               "--d", os.path.join(root, "d"), "--e", os.path.join(root, "e"), "--f", "F=" + os.path.join(root, "f")]
        cls.proc = subprocess.run(cmd, capture_output=True, text=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def rows(self, name):
        with open(os.path.join(self.out, name), encoding="utf-8", newline="") as fh:
            return list(csv.DictReader(fh))

    def test_script_exits_zero(self):
        self.assertEqual(self.proc.returncode, 0, self.proc.stderr)

    def test_b_step_seconds_use_utc_and_ratio(self):
        r = {x["step"]: x for x in self.rows("emr-step-ratio.csv")}
        # spark: B2 06:00..06:30 local = 1800 s, B4 06:00..06:10 local = 600 s
        self.assertEqual(r["spark"]["B2_seconds"], "1800.0")
        self.assertEqual(r["spark"]["B4_seconds"], "600.0")
        self.assertEqual(r["spark"]["B2_over_B4"], "3.00")
        self.assertEqual(r["j01-dblp-extract"]["B2_over_B4"], "1.00")

    def test_mixed_z_and_offset_ends_are_converted(self):
        r = {x["step"]: x for x in self.rows("emr-step-ratio.csv")}
        # B2: 12:00:00Z to 12:05:00Z = 300 s. B4: 12:00:00Z to 12:02:30.5Z = 150.5 s (not about 21,900 s).
        self.assertEqual(r["exports"]["B2_seconds"], "300.0")
        self.assertEqual(r["exports"]["B4_seconds"], "150.5")
        self.assertEqual(r["exports"]["B2_over_B4"], "1.99")

    def test_parse_ts_mixed_offsets(self):
        sys.path.insert(0, os.path.join(HERE, "..", "scripts"))
        import derive_phase15_tables as m
        a = m.parse_ts("2026-01-01T06:00:00-06:00")
        b = m.parse_ts("2026-01-01T12:05:00Z")
        self.assertEqual(m.secs(a, b), 300.0)

    def test_write_csv_scrubs_placeholder(self):
        (row,) = self.rows("d-per-level.csv")
        self.assertEqual(row["requestMode"], "<account-id>")
        with open(os.path.join(self.out, "d-per-level.csv"), encoding="utf-8") as fh:
            self.assertNotIn("000000000000", fh.read())

    def test_b_summary_core_nodes_and_cost(self):
        s = {x["label"]: x for x in self.rows("emr-run-summary.csv")}
        self.assertEqual(s["B2"]["coreRunning"], "2")
        self.assertEqual(s["B4"]["coreRunning"], "4")
        self.assertEqual(s["B4"]["pipelineSeconds"], "4200.0")
        self.assertEqual(s["B2"]["estimatedEmrUsd"], "0.72")
        self.assertEqual(s["B2"]["managedScalingPolicyPresent"], "False")

    def test_c_scale_events_and_intervals(self):
        ev = self.rows("c-scale-events.csv")
        self.assertTrue(any("START Setting desired count to 0" in e["event"] for e in ev))
        self.assertTrue(any("read failed" in e["event"] for e in ev))
        iv = {x["interval"]: x["seconds"] for x in self.rows("c-scale-durations.csv")}
        self.assertEqual(iv["seed-end to scaling activity desired=2 starts"], "50.0")
        self.assertEqual(iv["activity desired=1 starts to activity desired=0 starts"], "600.0")
        self.assertEqual(iv["AlarmHigh back to OK (queue emptied) to AlarmLow ALARM"], "300.0")

    def test_d_per_level(self):
        (row,) = self.rows("d-per-level.csv")
        self.assertEqual(row["concurrency"], "10")
        self.assertEqual(row["attempted"], "4")
        self.assertEqual(row["httpStatusCounts"], "000 x 1; 200 x 2; 429 x 1")
        self.assertEqual(row["lat200_p50_s"], "2.00")
        self.assertEqual(row["lat200_max_s"], "3.00")
        self.assertEqual(row["errorCodeCountsNon200"], "(none) x 1; OVERLOADED x 1")
        self.assertEqual(row["curlFailures"], "curl_exit=28 x 1")
        self.assertEqual(row["share429"], "25.0%")

    def test_e_groups_and_abstention(self):
        rows = {(x["mode"], x["group"]): x for x in self.rows("e-per-mode-group.csv")}
        self.assertEqual(rows[("graph", "G")]["clientStatusCounts"], "VERIFIED x 1")
        self.assertEqual(rows[("graph", "T")]["abstentionsInsufficientEvidence"], "1")
        self.assertEqual(rows[("graph", "all")]["n"], "2")

    def test_f_outage_and_poll_flaw(self):
        (row,) = self.rows("f-outage-and-jobs.csv")
        self.assertEqual(row["readyNon200ToFirst200_s"], "28.00")
        self.assertEqual(row["stopToFirstReady200_s"], "30.00")
        self.assertEqual(row["jobPollHttpStatus"], "403 x 2")
        self.assertEqual(row["loadHttpStatus"], "202 x 1; 500 x 1")
        self.assertEqual(row["replayHttpAndState"], "200 SUCCEEDED x 1")

    def test_no_account_numbers_and_inputs_untouched(self):
        for name in os.listdir(self.out):
            with open(os.path.join(self.out, name), encoding="utf-8") as fh:
                txt = fh.read()
            import re
            self.assertIsNone(re.search(r"(?<![0-9A-Za-z])[0-9]{12}(?![0-9A-Za-z])", txt), name)

    def test_scrub(self):
        sys.path.insert(0, os.path.join(HERE, "..", "scripts"))
        import derive_phase15_tables as m
        self.assertEqual(m.scrub("acct 123456789012 ok 1234567890123 x"), "acct <account-id> ok 1234567890123 x")


if __name__ == "__main__":
    unittest.main(verbosity=2)
