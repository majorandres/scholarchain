#!/usr/bin/env python3
"""Derive the Phase 15 summary tables from frozen raw run folders (L6, L13).

Python 3 standard library only (matplotlib is used for two optional PNG plots when it is importable). Run it as
`python3 -I experiments/scripts/derive_phase15_tables.py --out DIR [options]`. It only READS the raw run folders and
only WRITES inside --out. It makes no network call and no AWS call.

Options (each can be given more than once, LABEL is a short name used in the tables):
  --emr LABEL=RUN_FOLDER   an EMR pipeline run (experiment A or B): step times, nodes, estimated EMR cost
  --c   LABEL=RUN_FOLDER   an experiment C run folder (events.jsonl, queue-and-service-samples.jsonl)
  --c-extra DIR            the C collection folder (02-polls.jsonl, 05-alarm-history.json), read-only polls after the runner
  --d   RUN_FOLDER         the experiment D run folder (metrics/load-cN/requests-w*.tsv)
  --e   RUN_FOLDER         the experiment E run folder (metrics/load-MODE/requests-w*.tsv)
  --e-g-max-index N        question_index 0..N is group G, the rest is group T (default 7, load-tests/questions-e.txt)
  --f   LABEL=RUN_FOLDER   an experiment F (api task stop) run folder
  --no-plots               skip the PNG plots

Outputs in --out: emr-run-summary.csv, emr-steps.csv, emr-step-ratio.csv (when labels B2 and B4 are both given),
c-scale-events.csv, c-scale-durations.csv, d-per-level.csv, e-per-mode-group.csv, f-outage-and-jobs.csv, tables.md,
and plot-b-steps.png and plot-c-timeline.png when matplotlib is importable. Every written text is scrubbed of
12-digit numbers (account IDs).
"""
import argparse
import csv
import glob
import io
import json
import math
import os
import re
import sys
from datetime import datetime, timedelta, timezone

ACCOUNT_RE = re.compile(r"(?<![0-9A-Za-z])[0-9]{12}(?![0-9A-Za-z])")


def scrub(text):
    return ACCOUNT_RE.sub("<account-id>", text)


def read_json(path, default=None):
    try:
        with open(path, "r", encoding="utf-8") as fh:
            txt = fh.read()
        if not txt.strip():
            return default
        return json.loads(txt)
    except (OSError, ValueError):
        return default


def read_jsonl(path):
    rows = []
    try:
        with open(path, "r", encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if not line:
                    continue
                try:
                    rows.append(json.loads(line))
                except ValueError:
                    pass
    except OSError:
        pass
    return rows


def read_tsv(path):
    try:
        with open(path, "r", encoding="utf-8", newline="") as fh:
            return list(csv.DictReader(fh, delimiter="\t"))
    except OSError:
        return []


def parse_ts(s):
    """ISO-8601 with Z or an offset, to an aware UTC datetime."""
    if s is None or s == "":
        return None
    s = s.strip()
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    m = re.match(r"^(.*?\.)(\d+)(.*)$", s)
    if m:  # python 3.10 wants 3 or 6 fraction digits
        frac = (m.group(2) + "000000")[:6]
        s = m.group(1) + frac + m.group(3)
    try:
        d = datetime.fromisoformat(s)
    except ValueError:
        return None
    if d.tzinfo is None:
        d = d.replace(tzinfo=timezone.utc)
    return d.astimezone(timezone.utc)


def fmt_ts(d, ms=False):
    if d is None:
        return ""
    if ms:
        return d.strftime("%Y-%m-%dT%H:%M:%S.") + "%03dZ" % (d.microsecond // 1000)
    return d.strftime("%Y-%m-%dT%H:%M:%SZ")


def secs(a, b):
    if a is None or b is None:
        return None
    return round((b - a).total_seconds(), 1)


def pct(values, p):
    """Linear interpolation percentile (numpy default). p in 0..100."""
    v = sorted(values)
    if not v:
        return None
    if len(v) == 1:
        return v[0]
    k = (len(v) - 1) * p / 100.0
    lo = int(math.floor(k))
    hi = int(math.ceil(k))
    if lo == hi:
        return v[lo]
    return v[lo] + (v[hi] - v[lo]) * (k - lo)


def r2(x):
    return "" if x is None else ("%.2f" % x)


def counts_str(items):
    c = {}
    for i in items:
        c[i] = c.get(i, 0) + 1
    return "; ".join("%s x %d" % (k, c[k]) for k in sorted(c))


def find_run_folder(path):
    """Accept a run folder, or an experiment folder that holds exactly one run-* folder."""
    if os.path.isfile(os.path.join(path, "run-record.json")):
        return path
    subs = sorted(glob.glob(os.path.join(path, "run-*")))
    if len(subs) == 1 and os.path.isfile(os.path.join(subs[0], "run-record.json")):
        return subs[0]
    return path


def split_label(arg):
    if "=" not in arg:
        raise SystemExit("expected LABEL=PATH, got: " + arg)
    label, path = arg.split("=", 1)
    return label, find_run_folder(path)


def write_csv(path, header, rows):
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(header)
    for r in rows:
        w.writerow(r)
    with open(path, "w", encoding="utf-8", newline="") as fh:
        fh.write(scrub(buf.getvalue()))


def md_table(header, rows):
    out = ["| " + " | ".join(header) + " |", "|" + "|".join(["---"] * len(header)) + "|"]
    for r in rows:
        out.append("| " + " | ".join(str(x) for x in r) + " |")
    return "\n".join(out) + "\n"


# ---------------------------------------------------------------- EMR runs (A and B)

STAGE_ORDER = [
    "j01-dblp-extract", "j02-source-normalize", "j03-exact-identifier-index", "j04-exact-identifier-join",
    "j07-publication-team", "j08-coauthor-pair-expansion", "j05-blocking-key", "j06-candidate-join",
    "j09-graph-candidate-export", "entity-resolution", "spark", "exports",
]


def emr_run(label, folder):
    rec = read_json(os.path.join(folder, "run-record.json"), {})
    met = os.path.join(folder, "metrics")
    steps = (read_json(os.path.join(met, "emr-steps.json"), {}) or {}).get("Steps", [])
    pipe = read_json(os.path.join(met, "pipeline", "pipeline-record.json"), {}) or {}
    cost = read_json(os.path.join(met, "cost-inputs.json"), {}) or {}
    fixed = read_json(os.path.join(met, "scaling-fixed-size-evidence.json"), {}) or {}
    step_rows = []
    for s in steps:
        tl = (s.get("Status") or {}).get("Timeline") or {}
        a = parse_ts(tl.get("StartDateTime"))
        b = parse_ts(tl.get("EndDateTime"))
        step_rows.append({"step": s.get("Name"), "start": a, "end": b, "seconds": secs(a, b),
                          "state": (s.get("Status") or {}).get("State")})
    step_rows.sort(key=lambda r: (STAGE_ORDER.index(r["step"]) if r["step"] in STAGE_ORDER else 99))
    core_req = core_run = None
    for g in fixed.get("instanceGroups", []) or []:
        if g.get("type") == "CORE":
            core_req, core_run = g.get("requested"), g.get("running")
    samples = read_jsonl(os.path.join(met, "emr-capacity-samples.jsonl"))
    core_running_seen = sorted({g.get("running") for s in samples
                                for g in ((s.get("value") or {}).get("instanceGroups") or [])
                                if g.get("type") == "CORE"})
    p_start, p_end = parse_ts(pipe.get("startedUtc")), parse_ts(pipe.get("endedUtc"))
    r_start, r_end = parse_ts(rec.get("startedUtc")), parse_ts(rec.get("endedUtc"))
    first_step = min([r["start"] for r in step_rows if r["start"]] or [None]) if step_rows else None
    last_step = max([r["end"] for r in step_rows if r["end"]] or [None]) if step_rows else None
    summary = {
        "label": label, "experimentId": rec.get("experimentId"), "commit12": (rec.get("commit") or "")[:12],
        "slice": pipe.get("slice"), "profile": pipe.get("profile"), "state": rec.get("state"),
        "exit": rec.get("runnerExitCode"), "finalState": pipe.get("finalState"),
        "coreRequested": core_req, "coreRunning": core_run,
        "coreRunningValuesSampled": "/".join(str(x) for x in core_running_seen),
        "managedScalingPolicyPresent": fixed.get("managedScalingPolicyPresent"),
        "runnerStart": fmt_ts(r_start), "runnerEnd": fmt_ts(r_end), "runnerSeconds": secs(r_start, r_end),
        "pipelineStart": fmt_ts(p_start), "pipelineEnd": fmt_ts(p_end), "pipelineSeconds": secs(p_start, p_end),
        "firstStepStart": fmt_ts(first_step), "lastStepEnd": fmt_ts(last_step),
        "stepsFirstToLastSeconds": secs(first_step, last_step),
        "stepSecondsSum": round(sum(r["seconds"] or 0 for r in step_rows), 1),
        "stepsCompleted": "%d/%d" % (sum(1 for r in step_rows if r["state"] == "COMPLETED"), len(step_rows)),
        "capacitySamples": cost.get("samples"), "nodeHours": (round(cost["nodeHours"], 3) if isinstance(cost.get("nodeHours"), (int, float)) else cost.get("nodeHours")),
        "assumedNodeHourlyUsd": cost.get("assumedNodeHourlyUsd"),
        "estimatedEmrUsd": (round(cost["estimatedEmrUsd"], 3) if isinstance(cost.get("estimatedEmrUsd"), (int, float)) else cost.get("estimatedEmrUsd")),
        "manifestEstimateUsd": (rec.get("cost") or {}).get("estimateUsd"),
        "pipelineRunId": pipe.get("pipelineRunId"),
        "graphRunIdsFound": " ".join(pipe.get("runIdsFound") or []),
        "runId": os.path.basename(folder),
    }
    return summary, step_rows


EMR_SUMMARY_COLS = [
    "label", "runId", "experimentId", "commit12", "slice", "profile", "state", "exit", "finalState", "coreRequested",
    "coreRunning", "coreRunningValuesSampled", "managedScalingPolicyPresent", "runnerStart", "runnerEnd",
    "runnerSeconds", "pipelineStart", "pipelineEnd", "pipelineSeconds", "firstStepStart", "lastStepEnd",
    "stepsFirstToLastSeconds", "stepSecondsSum", "stepsCompleted", "capacitySamples", "nodeHours",
    "assumedNodeHourlyUsd", "estimatedEmrUsd", "manifestEstimateUsd", "pipelineRunId", "graphRunIdsFound",
]


# ---------------------------------------------------------------- experiment C

def c_run(label, folder, extra):
    met = os.path.join(folder, "metrics")
    rec = read_json(os.path.join(folder, "run-record.json"), {}) or {}
    events = read_jsonl(os.path.join(met, "events.jsonl"))
    samples = read_jsonl(os.path.join(met, "queue-and-service-samples.jsonl"))
    rows = []  # (datetime, source, text)
    for e in events:
        rows.append((parse_ts(e.get("utc")), "runner-event", "%s: %s" % (e.get("event"), e.get("detail", ""))))
    prev = None
    nulls = 0
    for s in samples:
        v = s.get("value") or {}
        q, sv = v.get("queue"), v.get("service")
        if not q or not sv:
            nulls += 1
            rows.append((parse_ts(s.get("utc")), "runner-sample", "read failed (queue or service null)"))
            continue
        key = (sv.get("desired"), sv.get("running"), sv.get("pending"), q.get("visible"))
        if key != prev:
            rows.append((parse_ts(s.get("utc")), "runner-sample",
                         "queue visible=%s inflight=%s / service desired=%s running=%s pending=%s" % (
                             q.get("visible"), q.get("inFlight"), sv.get("desired"), sv.get("running"), sv.get("pending"))))
            prev = key
    activities = {}
    alarms = []
    if extra:
        for poll in read_jsonl(os.path.join(extra, "02-polls.jsonl")):
            for a in poll.get("scalingActivities") or []:
                activities[(a.get("start"), a.get("description"))] = a
        hist = read_json(os.path.join(extra, "05-alarm-history.json"), {}) or {}
        for name, items in sorted(hist.items()):
            short = "AlarmHigh" if "AlarmHigh" in name else ("AlarmLow" if "AlarmLow" in name else name)
            for it in items:
                alarms.append((parse_ts(it.get("ts")), "cloudwatch-alarm", "%s: %s" % (short, it.get("summary"))))
    for a in activities.values():
        s_, e_ = parse_ts(a.get("start")), parse_ts(a.get("end"))
        cause = "AlarmHigh" if "AlarmHigh" in (a.get("cause") or "") else ("AlarmLow" if "AlarmLow" in (a.get("cause") or "") else "?")
        rows.append((s_, "scaling-activity", "START %s (%s)" % (a.get("description"), cause)))
        rows.append((e_, "scaling-activity", "END %s status %s" % (a.get("description"), a.get("status"))))
    rows.extend(alarms)
    rows = [r for r in rows if r[0] is not None]
    rows.sort(key=lambda r: r[0])
    info = {"label": label, "runId": os.path.basename(folder), "state": rec.get("state"),
            "exit": rec.get("runnerExitCode"), "commit12": (rec.get("commit") or "")[:12],
            "samples": len(samples), "nullSamples": nulls, "events": len(events)}
    return rows, activities, alarms, events, info


def first_event(events, name):
    for e in events:
        if e.get("event") == name:
            return parse_ts(e.get("utc"))
    return None


def c_durations(label, events, activities, alarms, samples):
    out = []
    seed_end = first_event(events, "seed-end")
    acts = sorted(((parse_ts(a.get("start")), a) for a in activities.values()), key=lambda t: t[0])
    def act(desc):
        for s_, a in acts:
            if a.get("description") == desc:
                return s_
        return None
    d2, d1, d0 = act("Setting desired count to 2."), act("Setting desired count to 1."), act("Setting desired count to 0.")
    running2 = first_event(events, "scale-out-reached")
    def alarm(name, to):
        for ts, _, txt in alarms:
            if txt.startswith(name + ":") and txt.endswith("to " + to):
                return ts
        return None
    high_alarm = alarm("AlarmHigh", "ALARM")
    high_ok = alarm("AlarmHigh", "OK")
    low_alarm = [ts for ts, _, txt in alarms if txt.startswith("AlarmLow:") and txt.endswith("to ALARM")]
    low_alarm = max(low_alarm) if low_alarm else None
    rows = [
        ("seed-end to scaling activity desired=2 starts", secs(seed_end, d2)),
        ("seed-end to runner sample running=2 (scale-out-reached event)", secs(seed_end, running2)),
        ("AlarmHigh ALARM to activity desired=2 starts", secs(high_alarm, d2)),
        ("AlarmHigh back to OK (queue emptied) to AlarmLow ALARM", secs(high_ok, low_alarm)),
        ("AlarmLow ALARM to activity desired=1 starts", secs(low_alarm, d1)),
        ("activity desired=1 starts to activity desired=0 starts", secs(d1, d0)),
        ("activity desired=2 starts to activity desired=0 starts (whole cycle)", secs(d2, d0)),
    ]
    return [(label,) + r for r in rows]


# ---------------------------------------------------------------- experiment D and E (load client TSVs)

def read_requests(dir_):
    rows = []
    for p in sorted(glob.glob(os.path.join(dir_, "requests-w*.tsv"))):
        rows.extend(read_tsv(p))
    return rows


def ffloat(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return None


def http_label(r):
    h = r.get("http_status") or ""
    return "000" if h in ("", "0", "000") else h


def lat_stats(rows):
    v = [ffloat(r.get("time_total_s")) for r in rows]
    v = [x for x in v if x is not None]
    return pct(v, 50), pct(v, 95), pct(v, 99), (max(v) if v else None)


def span_of(rows):
    starts, ends = [], []
    for r in rows:
        s = ffloat(r.get("start_epoch_s"))
        t = ffloat(r.get("time_total_s"))
        if s is not None:
            starts.append(s)
            if t is not None:
                ends.append(s + t)
    if not starts or not ends:
        return None
    return max(ends) - min(starts)


def d_levels(folder):
    met = os.path.join(folder, "metrics")
    out = []
    for d in sorted(glob.glob(os.path.join(met, "load-c*")), key=lambda p: int(re.sub(r"\D", "", os.path.basename(p)) or 0)):
        level = int(re.sub(r"\D", "", os.path.basename(d)))
        meta = read_json(os.path.join(d, "run-meta.json"), {}) or {}
        rows = read_requests(d)
        ok = [r for r in rows if http_label(r) == "200"]
        bad = [r for r in rows if http_label(r) != "200"]
        p50, p95, p99, mx = lat_stats(ok)
        q50, q95, q99, qmx = lat_stats(bad)
        sp = span_of(rows)
        out.append([
            level, meta.get("startedUtc", ""), meta.get("endedUtc", ""), meta.get("requestMode", ""),
            meta.get("maxRequests", ""), meta.get("durationSeconds", ""), len(rows),
            counts_str([http_label(r) for r in rows]),
            counts_str([r.get("answer_status") for r in rows if r.get("answer_status")]),
            counts_str([r.get("error_code") if r.get("error_code") else "(none)" for r in rows if http_label(r) != "200"]),
            counts_str(["curl_exit=" + r.get("curl_exit") for r in rows if r.get("curl_exit") not in ("0", "", None)]),
            counts_str([r.get("provider_signal") for r in rows if r.get("provider_signal")]) or "none",
            len(ok), r2(p50), r2(p95), r2(p99), r2(mx), len(bad), r2(q50), r2(q95), r2(q99), r2(qmx),
            r2(sp), ("" if not sp else "%.3f" % (len(rows) / sp)),
            "%.1f%%" % (100.0 * sum(1 for r in rows if http_label(r) == "429") / len(rows)) if rows else "",
        ])
    return out


D_COLS = ["concurrency", "startedUtc", "endedUtc", "requestMode", "maxRequests", "durationCapS", "attempted",
          "httpStatusCounts", "answerStatusCounts", "errorCodeCountsNon200", "curlFailures", "providerSignals",
          "n200", "lat200_p50_s", "lat200_p95_s", "lat200_p99_s", "lat200_max_s", "nNon200", "latNon200_p50_s",
          "latNon200_p95_s", "latNon200_p99_s", "latNon200_max_s", "spanS", "attemptedPerS", "share429"]


def e_modes(folder, gmax):
    met = os.path.join(folder, "metrics")
    out = []
    order = {"graph": 0, "vector": 1, "fused": 2}
    dirs = sorted(glob.glob(os.path.join(met, "load-*")), key=lambda p: order.get(os.path.basename(p)[5:], 9))
    for d in dirs:
        mode = os.path.basename(d)[5:]
        meta = read_json(os.path.join(d, "run-meta.json"), {}) or {}
        rows = read_requests(d)
        for grp in ("G", "T", "all"):
            sel = []
            for r in rows:
                qi = ffloat(r.get("question_index"))
                g = "G" if (qi is not None and qi <= gmax) else "T"
                if grp == "all" or g == grp:
                    sel.append(r)
            ok = [r for r in sel if http_label(r) == "200"]
            p50, p95, p99, mx = lat_stats(ok)
            claims = [ffloat(r.get("claims")) for r in ok]
            claims = [c for c in claims if c is not None]
            abst = [r for r in ok if r.get("error_code") == "INSUFFICIENT_EVIDENCE"]
            status = []
            for r in sel:
                h = http_label(r)
                if h != "200":
                    status.append("HTTP %s %s" % (h, r.get("state") or r.get("answer_status") or ""))
                elif r.get("error_code"):
                    status.append("%s + %s (claims %s)" % (r.get("answer_status") or "(none)", r.get("error_code"), r.get("claims")))
                else:
                    status.append(r.get("answer_status") or "(none)")
            out.append([mode, grp, meta.get("startedUtc", ""), meta.get("endedUtc", ""), len(sel),
                        counts_str([http_label(r) for r in sel]), counts_str(status), len(abst),
                        counts_str([r.get("provider_signal") for r in sel if r.get("provider_signal")]) or "none",
                        ("" if not claims else "%.2f" % (sum(claims) / len(claims))),
                        r2(p50), r2(p95), r2(mx)])
    return out


E_COLS = ["mode", "group", "startedUtc", "endedUtc", "n", "httpStatusCounts", "clientStatusCounts",
          "abstentionsInsufficientEvidence", "providerSignals", "meanClaimsPer200", "lat200_p50_s", "lat200_p95_s",
          "lat200_max_s"]


# ---------------------------------------------------------------- experiment F

def f_run(label, folder):
    met = os.path.join(folder, "metrics")
    rec = read_json(os.path.join(folder, "run-record.json"), {}) or {}
    events = read_jsonl(os.path.join(met, "events.jsonl"))
    stop = None
    for e in events:
        if e.get("event") == "stop-signalled":
            stop = parse_ts(e.get("humanStopReturnedAtUtc") or e.get("utc"))
    ev = {e.get("event"): e for e in events}
    ready = read_tsv(os.path.join(met, "api-probe", "ready-samples.tsv"))
    last200 = firstbad = first200 = None
    ready_codes = []
    if stop is not None:
        for r in ready:
            t = parse_ts(r.get("utc"))
            h = http_label(r)
            if t is None:
                continue
            ready_codes.append((t, h))
            if t <= stop and h == "200":
                last200 = t
        for t, h in ready_codes:
            if t > stop and h != "200" and firstbad is None:
                firstbad = t
            if firstbad is not None and t > firstbad and h == "200" and first200 is None:
                first200 = t
    reqs = []
    for p in sorted(glob.glob(os.path.join(met, "api-probe", "requests-w*.tsv"))):
        reqs.extend(read_tsv(p))
    polls = read_tsv(os.path.join(met, "api-probe", "job-polls.tsv"))
    replays = read_tsv(os.path.join(met, "api-probe", "replays.tsv"))
    nonok_ready = counts_str([h for _, h in ready_codes if h != "200"]) if ready_codes else ""
    return [
        label, os.path.basename(folder), rec.get("state"), rec.get("runnerExitCode"), rec.get("startedUtc", ""),
        rec.get("endedUtc", ""), fmt_ts(stop), len(ready), fmt_ts(last200, True), fmt_ts(firstbad, True),
        fmt_ts(first200, True), r2(secs(firstbad, first200)) if (firstbad and first200) else "",
        r2(secs(stop, first200)) if (stop and first200) else "", nonok_ready or "",
        len(reqs), counts_str([http_label(r) for r in reqs]), len(set(r.get("job_id") for r in reqs if r.get("job_id"))),
        len(polls), counts_str([http_label(r) for r in polls]), counts_str([r.get("state") or "(empty)" for r in polls]),
        (ev.get("jobs-polled") or {}).get("abandonedJobsObserved", ""),
        (ev.get("stop-signalled") or {}).get("nonTerminalJobsAtStop", ""),
        len(replays), counts_str([http_label(r) + " " + (r.get("state") or "") for r in replays]),
        counts_str([r.get("idempotent_replayed") or "" for r in replays]),
        counts_str([r.get("same_job") or "" for r in replays]),
    ]


F_COLS = ["label", "runId", "state", "exit", "startedUtc", "endedUtc", "stopSignalledUtc", "readySamples",
          "lastReady200BeforeStop", "firstReadyNon200AfterStop", "firstReady200AfterThat", "readyNon200ToFirst200_s",
          "stopToFirstReady200_s", "readyNon200Codes", "loadRequests", "loadHttpStatus", "loadDistinctJobIds",
          "jobPolls", "jobPollHttpStatus", "jobPollState", "runnerAbandonedObserved", "runnerNonTerminalAtStop",
          "replays", "replayHttpAndState", "replayIdempotentReplayed", "replaySameJob"]


# ---------------------------------------------------------------- plots (optional)

def make_plots(out, emr_runs, steps_by_label, c_data):
    try:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
    except Exception:
        return []
    made = []
    labels = [l for l in ("B2", "B4") if l in steps_by_label]
    if len(labels) == 2:
        names = [s["step"] for s in steps_by_label[labels[0]]]
        fig, ax = plt.subplots(figsize=(10, 5))
        w = 0.4
        for i, l in enumerate(labels):
            d = {s["step"]: (s["seconds"] or 0) for s in steps_by_label[l]}
            ax.bar([x + (i - 0.5) * w for x in range(len(names))], [d.get(n, 0) for n in names], w, label=l)
        ax.set_xticks(range(len(names)))
        ax.set_xticklabels(names, rotation=60, ha="right", fontsize=7)
        ax.set_ylabel("EMR step seconds")
        ax.set_title("B: EMR step time, 2 core (B2) vs 4 core (B4), same input")
        ax.legend()
        fig.tight_layout()
        p = os.path.join(out, "plot-b-steps.png")
        fig.savefig(p, dpi=110)
        plt.close(fig)
        made.append(p)
    if c_data:
        label, folder = c_data
        samples = read_jsonl(os.path.join(folder, "metrics", "queue-and-service-samples.jsonl"))
        t, vis, des, run_ = [], [], [], []
        for s in samples:
            v = s.get("value") or {}
            if v.get("queue") and v.get("service"):
                t.append(parse_ts(s.get("utc")))
                vis.append(v["queue"].get("visible"))
                des.append(v["service"].get("desired"))
                run_.append(v["service"].get("running"))
        if t:
            fig, ax = plt.subplots(figsize=(10, 4))
            ax.plot(t, des, label="desired", drawstyle="steps-post")
            ax.plot(t, run_, label="running", drawstyle="steps-post")
            ax.plot(t, vis, label="queue visible", drawstyle="steps-post", alpha=0.5)
            ax.set_title("C run samples (runner ended 19:48Z; scale-in is in c-scale-events.csv, not in this series)")
            ax.set_ylabel("count")
            ax.legend()
            fig.autofmt_xdate()
            fig.tight_layout()
            p = os.path.join(out, "plot-c-timeline.png")
            fig.savefig(p, dpi=110)
            plt.close(fig)
            made.append(p)
    return made


# ---------------------------------------------------------------- main

def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    ap.add_argument("--emr", action="append", default=[])
    ap.add_argument("--c", action="append", default=[])
    ap.add_argument("--c-extra", default=None)
    ap.add_argument("--d", action="append", default=[])
    ap.add_argument("--e", action="append", default=[])
    ap.add_argument("--e-g-max-index", type=int, default=7)
    ap.add_argument("--f", action="append", default=[])
    ap.add_argument("--no-plots", action="store_true")
    a = ap.parse_args(argv)
    os.makedirs(a.out, exist_ok=True)
    md = ["# Derived tables (generated by experiments/scripts/derive_phase15_tables.py; do not edit)\n"]
    written = []

    if a.emr:
        summaries, steps_by_label, step_csv = [], {}, []
        for arg in a.emr:
            label, folder = split_label(arg)
            s, steps = emr_run(label, folder)
            summaries.append(s)
            steps_by_label[label] = steps
            for r in steps:
                step_csv.append([label, r["step"], fmt_ts(r["start"]), fmt_ts(r["end"]), r["seconds"], r["state"]])
        write_csv(os.path.join(a.out, "emr-run-summary.csv"), EMR_SUMMARY_COLS,
                  [[s[c] if s[c] is not None else "" for c in EMR_SUMMARY_COLS] for s in summaries])
        write_csv(os.path.join(a.out, "emr-steps.csv"), ["label", "step", "startUtc", "endUtc", "seconds", "state"], step_csv)
        written += ["emr-run-summary.csv", "emr-steps.csv"]
        md.append("## EMR runs (A and B): summary\n")
        cols = ["label", "slice", "coreRunning", "runnerStart", "runnerEnd", "pipelineSeconds", "stepsFirstToLastSeconds",
                "stepSecondsSum", "stepsCompleted", "nodeHours", "estimatedEmrUsd", "finalState"]
        md.append(md_table(cols, [[s[c] if s[c] is not None else "" for c in cols] for s in summaries]))
        names = [n for n in STAGE_ORDER if any(r["step"] == n for st in steps_by_label.values() for r in st)]
        labels = list(steps_by_label)
        rows = []
        for n in names:
            row = [n]
            for l in labels:
                d = {r["step"]: r["seconds"] for r in steps_by_label[l]}
                row.append("" if d.get(n) is None else d.get(n))
            rows.append(row)
        md.append("\n## EMR step seconds (EMR step Timeline Start to End)\n")
        md.append(md_table(["step"] + labels, rows))
        if "B2" in steps_by_label and "B4" in steps_by_label:
            d2 = {r["step"]: r["seconds"] for r in steps_by_label["B2"]}
            d4 = {r["step"]: r["seconds"] for r in steps_by_label["B4"]}
            ratio_rows = []
            for n in names:
                x, y = d2.get(n), d4.get(n)
                ratio_rows.append([n, x, y, "" if not (x and y) else "%.2f" % (x / y)])
            write_csv(os.path.join(a.out, "emr-step-ratio.csv"), ["step", "B2_seconds", "B4_seconds", "B2_over_B4"], ratio_rows)
            written.append("emr-step-ratio.csv")
            md.append("\n## B: step time ratio, B2 over B4\n")
            md.append(md_table(["step", "B2 s", "B4 s", "B2/B4"], ratio_rows))
        if not a.no_plots:
            cdata = None
            if a.c:
                cl, cf = split_label(a.c[-1])
                cdata = (cl, cf)
            for p in make_plots(a.out, summaries, steps_by_label, cdata):
                written.append(os.path.basename(p))
    elif a.c and not a.no_plots:
        cl, cf = split_label(a.c[-1])
        for p in make_plots(a.out, [], {}, (cl, cf)):
            written.append(os.path.basename(p))

    if a.c:
        ev_rows, dur_rows, info_rows = [], [], []
        for arg in a.c:
            label, folder = split_label(arg)
            rows, activities, alarms, events, info = c_run(label, folder, a.c_extra if label == split_label(a.c[-1])[0] else None)
            info_rows.append([info[k] for k in ("label", "runId", "commit12", "state", "exit", "events", "samples", "nullSamples")])
            for ts, src, txt in rows:
                ev_rows.append([label, fmt_ts(ts, True), src, txt])
            if activities:
                dur_rows += c_durations(label, events, activities, alarms, [])
        write_csv(os.path.join(a.out, "c-scale-events.csv"), ["label", "utc", "source", "event"], ev_rows)
        write_csv(os.path.join(a.out, "c-scale-durations.csv"), ["label", "interval", "seconds"], dur_rows)
        written += ["c-scale-events.csv", "c-scale-durations.csv"]
        md.append("\n## C: runs\n")
        md.append(md_table(["label", "runId", "commit", "state", "exit", "runner events", "samples", "null samples"], info_rows))
        md.append("\n## C: scale events (runner events, change points of the runner samples, scaling activities, alarm transitions)\n")
        md.append(md_table(["label", "utc", "source", "event"], ev_rows))
        md.append("\n## C: intervals\n")
        md.append(md_table(["label", "interval", "seconds"], dur_rows))

    if a.d:
        rows = []
        for folder in a.d:
            rows += d_levels(find_run_folder(folder))
        write_csv(os.path.join(a.out, "d-per-level.csv"), D_COLS, rows)
        written.append("d-per-level.csv")
        cols_md = ["concurrency", "attempted", "httpStatusCounts", "answerStatusCounts", "errorCodeCountsNon200", "curlFailures",
                   "lat200_p50_s", "lat200_p95_s", "lat200_p99_s", "lat200_max_s", "latNon200_p50_s", "latNon200_p95_s",
                   "latNon200_max_s", "spanS", "attemptedPerS", "share429"]
        idx = [D_COLS.index(c) for c in cols_md]
        md.append("\n## D: per concurrency level (latency is client-side curl time_total_s; attempted requests, not goodput)\n")
        md.append(md_table(cols_md, [[r[i] for i in idx] for r in rows]))
        svc = []
        for folder in a.d:
            f = find_run_folder(folder)
            sm = read_jsonl(os.path.join(f, "metrics", "ecs-service-samples.jsonl"))
            des = sorted({(s.get("value") or {}).get("desired") for s in sm})
            run_ = sorted({(s.get("value") or {}).get("running") for s in sm})
            svc.append([os.path.basename(f), len(sm), "/".join(str(x) for x in des), "/".join(str(x) for x in run_)])
        write_csv(os.path.join(a.out, "d-api-service-samples.csv"), ["runId", "samples", "desiredValuesSeen", "runningValuesSeen"], svc)
        written.append("d-api-service-samples.csv")
        md.append("\n## D: api ECS service samples taken by the runner\n")
        md.append(md_table(["runId", "samples", "desired values seen", "running values seen"], svc))

    if a.e:
        rows = []
        for folder in a.e:
            rows += e_modes(find_run_folder(folder), a.e_g_max_index)
        write_csv(os.path.join(a.out, "e-per-mode-group.csv"), E_COLS, rows)
        written.append("e-per-mode-group.csv")
        md.append("\n## E: per retrieval mode and question group (G = question_index 0 to %d, T = the rest, 'all' = G and T)\n" % a.e_g_max_index)
        md.append(md_table(E_COLS, rows))

    if a.f:
        rows = []
        for arg in a.f:
            label, folder = split_label(arg)
            rows.append(f_run(label, folder))
        write_csv(os.path.join(a.out, "f-outage-and-jobs.csv"), F_COLS, rows)
        written.append("f-outage-and-jobs.csv")
        md.append("\n## F: outage and job outcome as the runner recorded it (the runner's job polls were all 403, see summary.md)\n")
        for r in rows:
            md.append(md_table(["field", "value"], [[F_COLS[i], r[i]] for i in range(len(F_COLS))]))
            md.append("\n")

    with open(os.path.join(a.out, "tables.md"), "w", encoding="utf-8") as fh:
        fh.write(scrub("\n".join(md)))
    written.append("tables.md")
    print("wrote: " + ", ".join(sorted(written)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
