"""Group 5, performance and elasticity (phase 16, Y8 and A6). Standard library plus matplotlib (Agg).

Run:  python3 -B experiments/evaluation/g5_performance.py [--out-root DIR]

Writes only <out-root>/5-performance/. Everything is labelled aws: it comes from the Phase 15 runs.
One run per level or size, so no interval is given for latency, delay or throughput.
"""
import argparse
import collections
import csv
import datetime
import io
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import inputcheck  # noqa: E402
import g4_util as U  # noqa: E402

LIST_REL = "experiments/evaluation/inputs/g5.list"
GROUP_DIR = "5-performance"
LABEL = "aws"
E15 = "docs/agent-runs/phase-15/evidence/"
W2X = E15 + "p15-w2/experiments/"
W1X = E15 + "p15-w1/experiments/"
D_RUN = W2X + "exp-d-query-load/run-20261127T195349Z-60cd923344d3/"
D_X = W2X + "exp-d-query-load-extra/"
C_RUN = W2X + "exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3/"
C_RUN1 = W2X + "exp-c-embedding-backlog/run-20261127T191454Z-69d41a627267/"
C_X = W2X + "exp-c-embedding-backlog-extra/"
F_RUN = W2X + "exp-f-api-task-stop/run-20261128T033117Z-60cd923344d3/"
F_RUN1 = W2X + "exp-f-api-task-stop/run-20261128T032630Z-60cd923344d3/"
F_X = W2X + "exp-f-api-task-stop-extra/"
EMR = {
    "A": W1X + "exp-a-baseline/run-20261126T175609Z-fbe11ac9839e/",
    "B2": W2X + "exp-b-scale-2core/run-20261127T151033Z-69d41a627267/",
    "B4": W2X + "exp-b-scale-4core/run-20261127T162519Z-69d41a627267/",
}
P15 = "experiments/results/phase-15/"
SUMMARY15 = P15 + "summary.md"
COSTLOG = "docs/agent-runs/phase-15/cost-log.md"

ALLOWED = set()
ROOT = inputcheck.repo_root()
M = U.measure


def rd(rel):
    if rel not in ALLOWED:
        raise SystemExit("g5: read of a file that is not in g5.list: %s" % rel)
    with open(os.path.join(ROOT, rel), encoding="utf-8", newline="") as f:
        return f.read()


def rd_json(rel):
    return json.loads(rd(rel))


def rd_jsonl(rel):
    return [json.loads(x) for x in rd(rel).split("\n") if x.strip()]


def rd_tsv(rel):
    return list(csv.DictReader(io.StringIO(rd(rel)), delimiter="\t"))


def rd_csv(rel):
    return list(csv.DictReader(io.StringIO(rd(rel))))


def files_under(prefix, pattern_re):
    return sorted(p for p in ALLOWED if p.startswith(prefix) and re.search(pattern_re, p[len(prefix):]))


def find_line(rel, needle):
    for i, line in enumerate(rd(rel).split("\n"), 1):
        if needle in line:
            return i
    raise SystemExit("g5: cannot cite %r in %s" % (needle, rel))


def line_text(rel, n):
    return rd(rel).split("\n")[n - 1]


def ts(s):
    """ISO 8601 with Z or an offset to an aware UTC datetime."""
    if s is None or s == "":
        return None
    s = s.strip()
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    m = re.match(r"^(.*?\.)(\d+)(.*)$", s)
    if m:
        s = m.group(1) + (m.group(2) + "000000")[:6] + m.group(3)
    d = datetime.datetime.fromisoformat(s)
    if d.tzinfo is None:
        d = d.replace(tzinfo=datetime.timezone.utc)
    return d.astimezone(datetime.timezone.utc)


def secs(a, b):
    return None if a is None or b is None else (b - a).total_seconds()


def tstr(d):
    return "" if d is None else d.strftime("%Y-%m-%dT%H:%M:%S.") + "%03dZ" % (d.microsecond // 1000)


def ff(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return None


def close(a, b, tol):
    return a is not None and b is not None and abs(a - b) <= tol


# =============================================================================================
# D, query load
def http_label(r):
    h = (r.get("http_status") or "").strip()
    return "000" if h in ("", "0", "000") else h


def d_levels(measures, out):
    levels = {}
    for lv in (1, 10, 50):
        prefix = D_RUN + "metrics/load-c%d/" % lv
        rows = []
        for p in files_under(prefix, r"^requests-w\d+\.tsv$"):
            rows.extend(rd_tsv(p))
        meta = rd_json(prefix + "run-meta.json")
        levels[lv] = (rows, meta, prefix)
    stats15 = rd_json(D_X + "02-per-level-stats.json")
    csv15 = {int(r["concurrency"]): r for r in rd_csv(P15 + "derived/d-per-level.csv")}
    gw = rd_json(D_X + "03-gateway-attribution.json")["counts"]
    table = []
    plot_rows = []
    tot_app = tot_gw = 0
    for lv in (1, 10, 50):
        rows, meta, prefix = levels[lv]
        n = len(rows)
        starts = [ff(r["start_epoch_s"]) for r in rows]
        ends = [ff(r["start_epoch_s"]) + ff(r["time_total_s"]) for r in rows]
        wall = max(ends) - min(starts)
        completed = [r for r in rows if r.get("curl_exit") in ("0", "") and http_label(r) != "000"]
        ok2 = [r for r in rows if http_label(r).startswith("2")]
        ok200 = [r for r in rows if http_label(r) == "200"]
        lat200 = [ff(r["time_total_s"]) for r in ok200]
        latall = [ff(r["time_total_s"]) for r in completed]
        app429 = [r for r in rows if http_label(r) == "429" and r.get("error_code") == "OVERLOADED"]
        gw429 = [r for r in rows if http_label(r) == "429" and r.get("error_code") != "OVERLOADED"]
        h000 = [r for r in rows if http_label(r) == "000"]
        other = [r for r in rows if not http_label(r).startswith("2") and r not in app429 and r not in gw429 and r not in h000]
        sc = dict(sorted(collections.Counter(http_label(r) for r in rows).items()))
        src = [prefix + "requests-w*.tsv", prefix + "run-meta.json"]
        scope = "experiment D, concurrency %d, sync request mode, one run (19:53:49Z to 19:57:17Z)" % lv
        pre = "d.c%d" % lv
        measures.append(M(pre + ".requests", n, "requests", n, "rows of requests-w*.tsv", LABEL, scope, src, note="HTTP status counts: " + json.dumps(sc, sort_keys=True) + "; request cap %s, duration cap %s s" % (meta.get("maxRequests"), meta.get("durationSeconds"))))
        measures.append(M(pre + ".wall_s", wall, "s", n, "first request start to last response end: max(start_epoch_s + time_total_s) - min(start_epoch_s), client clock", LABEL, scope, src))
        measures.append(M(pre + ".throughput.completed_per_s", len(completed) / wall, "requests/s", len(completed),
                          "completed requests / wall time. Completed = an HTTP status was received (curl exit 0, status other than 000), whatever the status.", LABEL, scope, src,
                          note="This is admission-limited traffic: most requests at c10 and c50 were refused with 429 within seconds, so this figure measures the refusal rate, not served throughput. Single run, no interval."))
        measures.append(M(pre + ".throughput.attempted_per_s", n / wall, "requests/s", n, "all requests recorded / wall time (the definition of Phase 15 attemptedPerS)", LABEL, scope, src))
        measures.append(M(pre + ".throughput.http2xx_per_s", len(ok2) / wall, "requests/s", len(ok2), "HTTP 2xx responses (200 answers and 202 accepted jobs) / wall time", LABEL, scope, src,
                          note="202 means a job was accepted, not that an answer was served"))
        measures.append(M(pre + ".throughput.http200_answers_per_s", len(ok200) / wall, "requests/s", len(ok200), "HTTP 200 responses (a full answer in the response) / wall time", LABEL, scope, src))
        for kind, vals, nm in (("http200", lat200, "HTTP 200 responses"), ("all_completed", latall, "all completed requests (including fast 429 refusals)")):
            for p in (50, 95, 99):
                v = U.percentile(vals, p) if vals else None
                note = "latency is the client's curl time_total_s (includes connect and TLS). Linear interpolation between order statistics (numpy default). "
                if vals and len(vals) < 100:
                    note += "n=%d is below 100, so p99 is an interpolation between the two largest observations and says no more than the maximum (%s). " % (len(vals), "%.3f" % max(vals) if vals else "none")
                note += "One run per level: no interval."
                measures.append(M("%s.latency.%s.p%d" % (pre, kind, p), v, "s", len(vals), "percentile of time_total_s over " + nm, LABEL, scope, src, note=note,
                                  status=None if vals else "not measured: no %s at this level" % nm))
            if vals:
                plot_rows.append([lv, kind, len(vals)] + [U.percentile(vals, p) for p in (50, 95, 99)] + [max(vals)])
            else:
                plot_rows.append([lv, kind, 0, None, None, None, None])
        rate_src = src
        for nm, rs, what in (("non_2xx", [r for r in rows if not http_label(r).startswith("2")], "all non-2xx responses and failures"),
                             ("app_429", app429, "HTTP 429 with error_code OVERLOADED (the application's admission limit)"),
                             ("gateway_429", gw429, "HTTP 429 with an empty error_code (API Gateway throttling; the gateway log shows these as 31-byte bodies)"),
                             ("http_000", h000, "no HTTP status (curl exit code not 0)"),
                             ("other_non_2xx", other, "any other non-2xx status")):
            measures.append(M("%s.error_rate.%s" % (pre, nm), len(rs) / n, "share of requests", n, "%d of %d requests: %s" % (len(rs), n, what), LABEL, scope, rate_src,
                              interval=U.wilson(len(rs), n, unit="requests"), note="Wilson interval treats requests as independent; at c10 and c50 they were not (a burst against one admission limit)."))
        tot_app += len(app429)
        tot_gw += len(gw429)
        table.append([lv, n, tstr(ts(meta["startedUtc"])), tstr(ts(meta["endedUtc"])), len(completed), len(ok200), len(ok2), len(app429), len(gw429), len(h000), wall,
                      len(completed) / wall, n / wall, U.percentile(lat200, 50) if lat200 else None, U.percentile(lat200, 95) if lat200 else None, U.percentile(lat200, 99) if lat200 else None,
                      U.percentile(latall, 50), U.percentile(latall, 95), U.percentile(latall, 99), json.dumps(sc, sort_keys=True)])
        # reconcile with Phase 15
        r15 = csv15[lv]
        st = stats15[str(lv)]
        cmp = []
        okc = True
        for col, mine in (("lat200_p50_s", U.percentile(lat200, 50) if lat200 else None), ("lat200_p95_s", U.percentile(lat200, 95) if lat200 else None), ("lat200_p99_s", U.percentile(lat200, 99) if lat200 else None)):
            theirs = ff(r15[col])
            good = (theirs is None and mine is None) or close(mine, theirs, 0.0051)
            okc = okc and good
            cmp.append("%s %s vs %s" % (col, "none" if mine is None else "%.2f" % mine, r15[col] or "none"))
        span_ok = close(wall, ff(r15["spanS"]), 0.0051)
        rate_ok = close(n / wall, ff(r15["attemptedPerS"]), 0.0006)
        att_ok = int(r15["attempted"]) == n and int(st["attempted"]) == n and {k: v for k, v in st["status_counts"].items()} == {k: v for k, v in sc.items() if k != "000"} or (st["status_counts"] == sc)
        measures.append(M("recon.d.c%d" % lv, bool(okc and span_ok and rate_ok), "boolean (recomputed equals Phase 15)", n,
                          "latency percentiles of HTTP 200 responses, span and attempted/s recomputed from the raw request files and compared with derived/d-per-level.csv (2-decimal rounding) and 02-per-level-stats.json",
                          LABEL, scope, [P15 + "derived/d-per-level.csv", D_X + "02-per-level-stats.json"],
                          note="; ".join(cmp) + "; span %.2f vs %s; attempted/s %.3f vs %s; request count %d vs %s; status counts equal 02-per-level-stats.json: %s" % (wall, r15["spanS"], n / wall, r15["attemptedPerS"], n, r15["attempted"], bool(att_ok))))
    # 429 attribution against the gateway log counts
    gw_app = gw.get("429|190")
    gw_gw = gw.get("429|31")
    measures.append(M("recon.d.429_attribution", (tot_app, tot_gw) == (gw_app, gw_gw), "boolean (recomputed equals the gateway log counts)", tot_app + tot_gw,
                      "client-side split of 429 by error_code compared with the API Gateway access log counts by response length (190 bytes application, 31 bytes gateway)", LABEL,
                      "experiment D, all levels", [D_X + "03-gateway-attribution.json#/counts"], note="client: application %d, gateway %d; gateway log: %s application, %s gateway (Phase 15 summary.md:%d)" % (
                          tot_app, tot_gw, gw_app, gw_gw, find_line(SUMMARY15, "429 attribution (collection report)"))))
    U.write_csv(os.path.join(out, "d-per-level.csv"),
                ["concurrency", "requests", "startedUtc", "endedUtc", "completed", "http200", "http2xx", "app_429", "gateway_429", "http_000", "wall_s", "completed_per_s", "attempted_per_s",
                 "lat200_p50_s", "lat200_p95_s", "lat200_p99_s", "latall_p50_s", "latall_p95_s", "latall_p99_s", "http_status_counts"], table)
    U.write_csv(os.path.join(out, "plot-latency-vs-concurrency.csv"), ["concurrency", "population", "n", "p50_s", "p95_s", "p99_s", "max_s"], plot_rows)
    return plot_rows


def d_scaling(measures):
    sc = rd_json(D_X + "05-scaling-and-cpu.json")
    samples = rd_jsonl(D_RUN + "metrics/ecs-service-samples.jsonl")
    n_s = len(samples)
    all1 = all(s["value"]["desired"] == 1 and s["value"]["running"] == 1 for s in samples)
    cpu = sc["cloudwatch1min"]["cpumax"]
    win = [(t, v) for t, v in cpu if "19:53" <= t <= "19:58"]
    mx = max(win, key=lambda x: x[1])
    tg = sc["scalingPolicies"][0]["config"]
    src = [D_X + "05-scaling-and-cpu.json#/cloudwatch1min/cpumax", D_RUN + "metrics/ecs-service-samples.jsonl"]
    measures.append(M("d.api_scaling_delay", None, "s", n_s, "alarm breach to new task running", LABEL, "experiment D, api service", src,
                      note=("not observed: the API did not scale out. desired = running = 1 on all %d runner samples (%s); no scaling activity (scalingActivitiesApi: %d). Maximum 1-minute CPU %.2f percent at %sZ, against a target-tracking value of %s; AlarmHigh stayed OK. "
                            "The load ended before CPU could stay above target for the 3 x 60 s the policy needs.") % (n_s, "all samples" if all1 else "NOT all samples", len(sc["scalingActivitiesApi"]["ScalingActivities"]), mx[1], mx[0], tg["TargetValue"]),
                      status="not observed: the API did not scale out"))
    measures.append(M("d.api_cpu_max_percent", mx[1], "percent", len(win), "maximum of the 1-minute CPUUtilization Maximum series, 19:53 to 19:58 UTC", LABEL, "experiment D, api service", src,
                      note="api task 0.5 vCPU, 1 GiB; CloudWatch export read by Phase 15, not recomputed from the raw datapoints"))
    measures.append(M("d.c100", None, "n/a", 0, "concurrency level 100", LABEL, "experiment D", [SUMMARY15 + ":%d" % find_line(SUMMARY15, "Not run: `exp-d-query-load-c100`")],
                      note="not run, by decision (Phase 15). D has three levels, one fewer than the spec's 'at least four'.", status="not measured: not run, by decision"))


# =============================================================================================
# C, embedding backlog
def c_experiment(measures, out):
    events = rd_jsonl(C_RUN + "metrics/events.jsonl")
    samples = rd_jsonl(C_RUN + "metrics/queue-and-service-samples.jsonl")
    polls = rd_jsonl(C_X + "02-polls.jsonl")
    alarms = rd_json(C_X + "05-alarm-history.json")
    cw = rd_json(C_X + "04-cloudwatch-window.json")
    rec2 = rd_json(C_RUN + "run-record.json")
    rec1 = rd_json(C_RUN1 + "run-record.json")
    ev = {e["event"]: ts(e["utc"]) for e in events}
    seed_end = None
    for e in events:
        if e["event"] == "seed-end":
            seed_end = ts(e["utc"])
    acts = {}
    sev = {}
    for p in polls:
        for a in p.get("scalingActivities", []):
            acts[(a["start"], a["description"])] = a
        for e in p.get("serviceEvents", []):
            sev[(e["createdAt"], e["message"])] = e
    an = [k for k in alarms if "AlarmHigh" in k][0]
    al = [k for k in alarms if "AlarmLow" in k][0]

    def alarm_to(name, summary):
        for x in alarms[name]:
            if x["summary"].endswith(summary):
                return ts(x["ts"])
        return None

    high = alarm_to(an, "OK to ALARM")
    high_ok = alarm_to(an, "ALARM to OK")
    low = alarm_to(al, "OK to ALARM")

    def act(n):
        for (st, d), a in acts.items():
            if d.strip() == "Setting desired count to %d." % n:
                return ts(a["start"]), ts(a["end"]), a
        return None, None, None

    a2s, a2e, a2 = act(2)
    a1s, a1e, a1 = act(1)
    a0s, a0e, a0 = act(0)

    def sev_time(substr, after=None, nth=0):
        c = sorted(ts(k[0]) for k in sev if substr in k[1] and (after is None or ts(k[0]) > after))
        return c[nth] if len(c) > nth else None

    started2 = sev_time("has started 2 tasks")
    stopped_after_low = sev_time("has stopped 1 running tasks", after=low)
    stopped_second = sev_time("has stopped 1 running tasks", after=a0s - datetime.timedelta(seconds=1))
    samp = []
    for s in samples:
        v = s["value"]
        if v.get("queue") is None or v.get("service") is None:
            continue
        samp.append((ts(s["utc"]), v["service"]["desired"], v["service"]["running"], v["queue"]["visible"], v["queue"]["inFlight"]))
    first_d2 = next((t for t, d, r, q, i in samp if d >= 2), None)
    first_r2 = next((t for t, d, r, q, i in samp if r >= 2), None)
    poll_pts = [(ts(p["utc"]), p["service"]["desired"], p["service"]["running"], p["queue"]["visible"], p["queue"]["inFlight"]) for p in polls if p.get("queue")]
    first_poll_d1 = next((t for t, d, r, q, i in sorted(poll_pts) if t > low and d == 1), None)
    first_poll_d0 = next((t for t, d, r, q, i in sorted(poll_pts) if t > low and d == 0 and r == 0), None)
    # manual purge: the first minute of the SQS Visible series that is 0 after it was 30
    series = [m for m in cw["MetricDataResults"] if "Visible" in m["Label"]][0]
    pairs = sorted(zip([ts(t) for t in series["Timestamps"]], series["Values"]))
    purge_min = None
    seen30 = False
    for t, v in pairs:
        if v and v >= 30:
            seen30 = True
        if seen30 and v == 0:
            purge_min = t
            break
    S = [C_RUN + "metrics/events.jsonl", C_RUN + "metrics/queue-and-service-samples.jsonl", C_X + "02-polls.jsonl", C_X + "05-alarm-history.json"]
    scope = "experiment C run 2 (run-20261127T193336Z-60cd923344d3), the L7 scaling-policy test, one run"

    def d_(mid, a, b, method, extra="", srcs=S, ub=False):
        v = secs(a, b)
        measures.append(M("c." + mid, v, "s", 1, method, LABEL, scope, srcs, note=(extra + (" Upper bound: the runner sampled every 30 s." if ub else "")).strip(),
                          status=None if v is not None else "not measured: the event was not observed"))

    d_("scale_out.seed_end_to_alarm_high_s", seed_end, high, "AlarmHigh OK to ALARM minus the end of seeding (30 messages sent 19:34:47Z to 19:34:49Z)", "Detection delay of the target-tracking alarm: the queue read 30 (target 10) from the 19:35Z minute.")
    d_("scale_out.alarm_high_to_activity_desired2_start_s", high, a2s, "scaling activity 'Setting desired count to 2' start minus AlarmHigh OK to ALARM", "Scaling delay from the alarm breach to desired count 2.")
    d_("scale_out.alarm_high_to_ecs_started_2_tasks_s", high, started2, "ECS service event 'has started 2 tasks' minus AlarmHigh OK to ALARM", "Tasks were created; the event does not say they were RUNNING.")
    d_("scale_out.alarm_high_to_first_sample_desired2_s", high, first_d2, "first runner sample with desired >= 2 minus AlarmHigh", "Upper bound for desired count 2 as the runner saw it.", ub=True)
    d_("scale_out.alarm_high_to_first_sample_running2_s", high, first_r2, "first runner sample with running >= 2 minus AlarmHigh (the new tasks running)", "The task RUNNING time was not read directly; this is the first sample that showed 2 running.", ub=True)
    d_("scale_out.alarm_high_to_activity_end_s", high, a2e, "scaling activity end minus AlarmHigh")
    d_("scale_in.alarm_high_ok_to_alarm_low_s", high_ok, low, "AlarmLow OK to ALARM minus AlarmHigh ALARM to OK (the queue was emptied by the manual purge)", "AlarmHigh returned to OK at 19:53:13Z, after the human's purge.")
    d_("scale_in.alarm_low_to_activity_desired1_start_s", low, a1s, "scaling activity 'Setting desired count to 1' start minus AlarmLow OK to ALARM", "Scale-in delay from the alarm to desired 1.")
    d_("scale_in.alarm_low_to_ecs_stopped_first_task_s", low, stopped_after_low, "ECS 'has stopped 1 running tasks' event minus AlarmLow")
    d_("scale_in.alarm_low_to_first_poll_desired1_s", low, first_poll_d1, "first read-only poll with desired 1 minus AlarmLow", "Upper bound: polls ran about every 150 s.", ub=False)
    d_("scale_in.alarm_low_to_activity_desired0_start_s", low, a0s, "scaling activity 'Setting desired count to 0' start minus AlarmLow OK to ALARM", "Scale-in delay from the alarm to desired 0 (the policy stepped 2 to 1 to 0; the alarm stayed in ALARM).")
    d_("scale_in.alarm_low_to_ecs_stopped_last_task_s", low, stopped_second, "ECS 'has stopped 1 running tasks' event of the second step minus AlarmLow")
    d_("scale_in.alarm_low_to_first_poll_desired0_running0_s", low, first_poll_d0, "first read-only poll with desired 0 and running 0 minus AlarmLow", "Upper bound by the poll interval.")
    d_("scale_in.activity_desired1_to_desired0_start_s", a1s, a0s, "activity start (to 0) minus activity start (to 1)")
    measures.append(M("c.manual_purge.first_visible_zero_minute_utc", tstr(purge_min), "UTC minute", 1, "first minute of the CloudWatch SQS Visible series with value 0 after the series reached 30", LABEL, scope,
                      [C_X + "04-cloudwatch-window.json"], note="The purge was a manual action by the human (disclosed intervention W2-C2): the runner's purge failed on a read timeout. The purge took effect inside the preceding minute, so the human's 'about 19:51Z' is consistent."))
    stuck = [(t, d, r, q, i) for t, d, r, q, i in samp if r >= 2 and t < (purge_min or t)]
    measures.append(M("c.queue_not_drained", all(q == 30 and i == 0 for t, d, r, q, i in stuck), "boolean", len(stuck),
                      "all runner samples with 2 running tasks before the purge show visible = 30 and in-flight = 0", LABEL, scope, [C_RUN + "metrics/queue-and-service-samples.jsonl"],
                      note="C measures the scaling policy, not drain time (phase-13 H1): the seeded messages are markers that the workers do not consume, so the queue stayed at 30 until the manual purge. No drain time is reported."))
    measures.append(M("c.run1", None, "n/a", 1, "run 1 (run-20261127T191454Z-69d41a627267)", LABEL, "experiment C run 1", [C_RUN1 + "run-record.json"],
                      note=("run 1 failed with a runner fault: state %s, exit %s, %s to %s. Cause (Phase 15 summary.md:%d, W2-C1): the sampler file already existed and the runner refused to overwrite it; no samples, no seed, no AWS write. Kept as a failed run.") % (
                          rec1["state"], rec1["runnerExitCode"], rec1["startedUtc"], rec1["endedUtc"], find_line(SUMMARY15, "W2-C1")),
                      status="failed run (runner fault); no measurement"))
    measures.append(M("c.run2.state", rec2["state"], "run state", 1, "run-record.json state of run 2", LABEL, scope, [C_RUN + "run-record.json"],
                      note="RUNNER-FAILED, exit %s: the runner's purge and reset hit read timeouts (about 19:43Z to 19:47Z) and step 6 ended in 0 s. The scale-in was observed afterwards by read-only polls; no desired-count reset was made. Not the C result the runner intended." % rec2["runnerExitCode"]))
    # reconcile with Phase 15 c-scale-durations.csv
    d15 = {r["interval"]: float(r["seconds"]) for r in rd_csv(P15 + "derived/c-scale-durations.csv")}
    chk = [("AlarmHigh ALARM to activity desired=2 starts", secs(high, a2s)), ("AlarmLow ALARM to activity desired=1 starts", secs(low, a1s)),
           ("activity desired=1 starts to activity desired=0 starts", secs(a1s, a0s)), ("seed-end to scaling activity desired=2 starts", secs(seed_end, a2s)),
           ("AlarmHigh back to OK (queue emptied) to AlarmLow ALARM", secs(high_ok, low))]
    bad = ["%s: %.1f vs %.1f" % (k, v, d15[k]) for k, v in chk if not close(v, d15[k], 0.06)]
    measures.append(M("recon.c.durations", not bad, "boolean (recomputed equals Phase 15)", len(chk), "five intervals of derived/c-scale-durations.csv recomputed from 02-polls.jsonl, 05-alarm-history.json and events.jsonl (1-decimal rounding)",
                      LABEL, scope, [P15 + "derived/c-scale-durations.csv"], note="equal" if not bad else "; ".join(bad)))
    # timeline csv and plot
    rows = []
    for t, d, r, q, i in samp:
        rows.append([tstr(t), "runner-sample", d, r, q])
    for t, d, r, q, i in sorted(poll_pts):
        rows.append([tstr(t), "read-only-poll", d, r, q])
    for t, v in pairs:
        rows.append([tstr(t), "cloudwatch-visible-1min-max", None, None, v])
    rows.sort(key=lambda x: (x[0], x[1]))
    U.write_csv(os.path.join(out, "plot-c-timeline.csv"), ["utc", "source", "desired", "running", "queue_visible"], rows)
    marks = [("seed end", seed_end), ("AlarmHigh", high), ("manual purge (minute)", purge_min), ("AlarmLow", low), ("desired 0 activity", a0s)]
    U.write_csv(os.path.join(out, "plot-c-markers.csv"), ["event", "utc"], [[k, tstr(v)] for k, v in marks])
    return samp, sorted(poll_pts), marks, ev["start"], pairs


def c_plot(out, samp, polls, marks, t0, cwpairs):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    pts = sorted(samp + polls)
    # break the lines where no reading exists for more than 200 s (the runner sampled every 30 s, the polls every about 150 s)
    segs = [[pts[0]]]
    for a, b in zip(pts, pts[1:]):
        if (b[0] - a[0]).total_seconds() > 200:
            segs.append([])
        segs[-1].append(b)
    fig, ax = plt.subplots(figsize=(10, 5.2))
    ax2 = ax.twinx()
    for k, sg in enumerate(segs):
        xs = [(p[0] - t0).total_seconds() / 60.0 for p in sg]
        ax.step(xs, [p[1] for p in sg], where="post", color="#1f77b4", label="desired tasks" if k == 0 else None)
        ax.step(xs, [p[2] for p in sg], where="post", color="#d62728", linestyle="--", label="running tasks" if k == 0 else None)
        ax2.plot(xs, [p[3] for p in sg], color="#2ca02c", marker=".", markersize=3, linewidth=1, label="queue visible (runner samples and polls)" if k == 0 else None)
    cx = [(t - t0).total_seconds() / 60.0 for t, v in cwpairs]
    ax2.plot(cx, [v for t, v in cwpairs], color="#98df8a", linewidth=0.8, label="queue visible (CloudWatch 1-min max)")
    ax.set_ylabel("worker-service tasks")
    ax.set_ylim(-0.2, 2.6)
    ax.set_xlabel("minutes after run start (%s); lines break where no reading exists" % t0.strftime("%H:%M:%SZ"))
    ax2.set_ylabel("SQS messages visible")
    ax2.set_ylim(-1.5, 35)
    for name, t in marks:
        if t is not None:
            ax.axvline((t - t0).total_seconds() / 60.0, color="gray", linestyle=":", linewidth=0.8)
            ax.text((t - t0).total_seconds() / 60.0, 2.45, name, rotation=90, va="top", ha="right", fontsize=7)
    h1, l1 = ax.get_legend_handles_labels()
    h2, l2 = ax2.get_legend_handles_labels()
    ax.legend(h1 + h2, l1 + l2, loc="upper center", bbox_to_anchor=(0.5, -0.17), ncol=4, fontsize=7)
    ax.set_title("Experiment C run 2: desired and running tasks, queue depth (runner samples and read-only polls; one run)")
    ax.title.set_fontsize(9)
    fig.tight_layout()
    fig.savefig(os.path.join(out, "plot-c-timeline.png"), dpi=110, metadata={"Software": None})
    plt.close(fig)


def d_plot(out, plot_rows):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    fig, ax = plt.subplots(figsize=(7, 4.6))
    levels = [1, 10, 50]
    pos = {lv: i for i, lv in enumerate(levels)}
    styles = {"http200": ("-", "o", "HTTP 200 only"), "all_completed": ("--", "s", "all completed requests")}
    colors = {"p50": "#1f77b4", "p95": "#ff7f0e", "p99": "#d62728"}
    for pop, (ls, mk, lab) in styles.items():
        for j, pn in enumerate(("p50", "p95", "p99")):
            xs, ys = [], []
            for r in plot_rows:
                if r[1] == pop and r[2] > 0:
                    xs.append(pos[r[0]])
                    ys.append(r[3 + j])
            ax.plot(xs, ys, linestyle=ls, marker=mk, color=colors[pn], label="%s, %s" % (pn, lab), linewidth=1.2)
    ax.set_xticks(range(3))
    ax.set_xticklabels(["c1", "c10", "c50"])
    ax.set_xlabel("concurrency level (one run each)")
    ax.set_ylabel("client latency, time_total_s (s)")
    ax.set_yscale("log")
    n200 = {r[0]: r[2] for r in plot_rows if r[1] == "http200"}
    nall = {r[0]: r[2] for r in plot_rows if r[1] == "all_completed"}
    ax.set_title("Experiment D latency percentiles. n(200) = %s, n(all) = %s; c50 has no 200 response" % (
        "/".join(str(n200[l]) for l in levels), "/".join(str(nall[l]) for l in levels)), fontsize=8)
    ax.legend(fontsize=7)
    ax.grid(True, which="both", alpha=0.25)
    fig.tight_layout()
    fig.savefig(os.path.join(out, "plot-latency-vs-concurrency.png"), dpi=110, metadata={"Software": None})
    plt.close(fig)


# =============================================================================================
# F-api
def f_experiment(measures, out):
    tasks = rd_json(F_X + "02-ecs-describe-tasks.json")["tasks"]
    old = [t for t in tasks if t.get("stopCode") == "UserInitiated"][0]
    new = [t for t in tasks if t is not old][0]
    stopping = ts(old["stoppingAt"])
    created = ts(new["createdAt"])
    started = ts(new["startedAt"])
    sev = rd_json(F_X + "01-ecs-service-events.json")["events"]
    steady = min([ts(e["createdAt"]) for e in sev if "reached a steady state" in e["message"] and ts(e["createdAt"]) > stopping])
    gw = []
    for x in rd_json(F_X + "03-apigw-access-log.json"):
        m = json.loads(x["message"])
        gw.append((ts(x["ts"]), int(m["status"]), float(m["latency"])))
    gw.sort()
    fail5 = [(t, s) for t, s, l in gw if s >= 500]
    first5, last5 = fail5[0][0], fail5[-1][0]
    # Phase 15 definition: request start of the first 5xx to request start of the first 200 after the last 5xx.
    first_ok = next(t for t, s, l in gw if t > last5 and s == 200)
    # by completion time (start + gateway latency): the first 2xx that completed after the last 5xx, 202 included
    comp5 = min(t + datetime.timedelta(milliseconds=l) for t, s, l in gw if s >= 500)
    comp_ok = min(t + datetime.timedelta(milliseconds=l) for t, s, l in gw if t > last5 and s in (200, 202))
    held = [(t, l) for t, s, l in gw if t > last5 and s == 202 and t < first_ok]
    api = None
    for x in rd_json(F_X + "04-api-log.json"):
        if "de366061ad9a" in x["stream"] and '"route":"GET /readyz"' in x["message"] and '"status":200' in x["message"]:
            api = ts(x["ts"])
            break
    rs = rd_tsv(F_RUN + "metrics/api-probe/ready-samples.tsv")
    marker = ts(rd(F_RUN + "metrics/stop-marker.txt").split("\n")[0].strip())
    rs_t = [(ts(r["utc"]), r["http_status"]) for r in rs]
    first_non = next(t for t, h in rs_t if t > marker and h != "200")
    last_good = max(t for t, h in rs_t if t < first_non and h == "200")
    first_200 = next(t for t, h in rs_t if t > first_non and h == "200")
    codes = collections.Counter(h for t, h in rs_t if h != "200")
    S_ecs = [F_X + "02-ecs-describe-tasks.json", F_X + "01-ecs-service-events.json"]
    scope = "experiment F-api attempt 2 (run-20261128T033117Z-60cd923344d3), one api task stopped by the human, one run"

    def mm(mid, v, method, srcs, note="", n=1):
        measures.append(M("f." + mid, v, "s", n, method, LABEL, scope, srcs, note=note, status=None if v is not None else "not measured: the event was not observed"))

    mm("gateway_outage_s", secs(first5, first_ok), "start of the first API Gateway 5xx to the start of the first 200 after the last 5xx, from the gateway access log (AWS-side clock; the Phase 15 definition)", [F_X + "03-apigw-access-log.json"],
       "%d gateway 5xx (statuses %s) between %s and %s; first 200 %s. The log also holds 403 job polls, which are a client signing flaw and are ignored here." % (
           len(fail5), json.dumps(dict(sorted(collections.Counter(s for t, s in fail5).items()))), tstr(first5), tstr(last5), tstr(first_ok)))
    mm("gateway_outage_by_completion_s", secs(comp5, comp_ok), "completion time (start + gateway latency) of the first 5xx to the completion of the first 2xx after the last 5xx (a 202 included)", [F_X + "03-apigw-access-log.json"],
       "%d POST request(s) accepted with 202 after the last 5xx but before the first 200 were held by the gateway for %s ms (they started %s)" % (
           len(held), "/".join("%d" % l for t, l in held), "/".join(tstr(t) for t, l in held)))
    mm("stop_to_first_app_readyz_200_s", secs(stopping, api), "ECS stoppingAt to the first 'GET /readyz' 200 in the replacement task's application log", S_ecs + [F_X + "04-api-log.json"], "first readyz 200 at %s" % tstr(api))
    mm("stop_to_replacement_created_s", secs(stopping, created), "replacement task createdAt minus old task stoppingAt (ECS describe-tasks)", S_ecs, "stoppingAt %s, createdAt %s" % (tstr(stopping), tstr(created)))
    mm("replacement_created_to_started_s", secs(created, started), "replacement task startedAt minus createdAt", S_ecs, "startedAt %s" % tstr(started))
    mm("stop_to_replacement_started_s", secs(stopping, started), "replacement task startedAt minus old task stoppingAt", S_ecs)
    mm("stop_to_service_steady_state_s", secs(stopping, steady), "first ECS 'has reached a steady state' event after the stop minus stoppingAt", S_ecs, "steady state at %s" % tstr(steady))
    mm("runner_first_non200_to_first_200_s", secs(first_non, first_200), "runner readiness samples (every about 5 s, client clock): first non-200 after the stop to the next 200", [F_RUN + "metrics/api-probe/ready-samples.tsv"],
       "last 200 %s, first non-200 %s, first 200 %s; non-200 codes %s. Client clock is 0.4 to 2.8 s off the AWS clock (Phase 15)." % (tstr(last_good), tstr(first_non), tstr(first_200), json.dumps(dict(sorted(codes.items())))))
    mm("runner_stop_marker_to_first_200_s", secs(marker, first_200), "human's stop marker (%s, WSL clock) to the first 200 sample" % tstr(marker), [F_RUN + "metrics/api-probe/ready-samples.tsv", F_RUN + "metrics/stop-marker.txt"])
    mm("runner_last_good_to_first_200_s", secs(last_good, first_200), "last 200 before the failure to the first 200 after it (upper bound)", [F_RUN + "metrics/api-probe/ready-samples.tsv"], "upper bound by the sample interval")
    # jobs
    jobs = rd_json(F_X + "11-job-rows.json")
    a2 = [j for j in jobs if j["attempt"] == "attempt2" and j["source"] == "request"]
    inflight = [j for j in a2 if ts(j["createdAt"]) < stopping and (ts(j["updatedAt"]) > stopping or j["state"] != "SUCCEEDED")]
    succ = [j for j in inflight if j["state"] == "SUCCEEDED"]
    aband = [j for j in inflight if j["state"] != "SUCCEEDED"]
    measures.append(M("f.jobs_in_flight_at_stop", len(inflight), "jobs", len(a2), "attempt-2 jobs created before stoppingAt whose QuerySession row was updated after it or is not SUCCEEDED (QuerySession rows read after the run)", LABEL, scope,
                      [F_X + "11-job-rows.json", F_X + "02-ecs-describe-tasks.json"],
                      note="%d stored SUCCEEDED, %d not (%s: stored %s; a read shows '%s'; it has no audit row). The runner's own count (36 non-terminal at the stop, 0 abandoned) is not a measurement: every job poll returned 403 (see f.job_poll_403_flaw)." % (
                          len(succ), len(aband), ",".join(j["jobId"][10:18] for j in aband), ",".join(j["state"] for j in aband), ",".join(j["getViewNow"] for j in aband))))
    jr = collections.Counter((j["attempt"], j["source"]) for j in jobs)
    measures.append(M("f.jobs_tracked", len(jobs), "jobs", len(jobs), "all QuerySession job rows read for attempts 1 and 2", LABEL, scope, [F_X + "11-job-rows.json"], note=json.dumps({"%s/%s" % k: v for k, v in sorted(jr.items())}, sort_keys=True)))
    # requests
    reqs = []
    for p in files_under(F_RUN + "metrics/api-probe/", r"^requests-w\d+\.tsv$"):
        reqs.extend(rd_tsv(p))
    rc = collections.Counter(r["http_status"] for r in reqs)
    measures.append(M("f.load_requests", len(reqs), "requests", len(reqs), "rows of requests-w*.tsv (async mode, 2 clients every 8 s)", LABEL, scope, [F_RUN + "metrics/api-probe/requests-w*.tsv"],
                      note="HTTP status counts %s: the 500 responses were refused by API Gateway during the outage and were replayed into new jobs afterwards" % json.dumps(dict(sorted(rc.items())), sort_keys=True)))
    rep = rd_tsv(F_RUN + "metrics/api-probe/replays.tsv")
    repc = collections.Counter((r["http_status"], r["state"], r["same_job"]) for r in rep)
    measures.append(M("f.replays", len(rep), "requests", len(rep), "rows of replays.tsv (same idempotency key and body, once each)", LABEL, scope, [F_RUN + "metrics/api-probe/replays.tsv"],
                      note="(http, state, same job): " + json.dumps({"%s %s %s" % k: v for k, v in sorted(repc.items())}, sort_keys=True)))
    # polls
    pol1 = rd_tsv(F_RUN1 + "metrics/api-probe/job-polls.tsv")
    pol2 = rd_tsv(F_RUN + "metrics/api-probe/job-polls.tsv")
    allp = pol1 + pol2
    pc = collections.Counter(r["http_status"] for r in allp)
    states = sum(1 for r in allp if r["state"])
    measures.append(M("f.job_poll_403_flaw", pc.get("403", 0), "polls", len(allp), "job polls (attempt 1 and attempt 2) with HTTP status 403", LABEL, scope,
                      [F_RUN1 + "metrics/api-probe/job-polls.tsv", F_RUN + "metrics/api-probe/job-polls.tsv"],
                      note="all %d of %d polls returned 403 (%d attempt 1, %d attempt 2), none with a job state (%d with a non-empty state). Measurement limit: the job observation of the runner is not valid; the colon in the job path signed by curl --aws-sigv4 is the HYPOTHESIS (Phase 15, by elimination, not reproduced). Job outcomes above come from QuerySession rows read afterwards." % (
                          pc.get("403", 0), len(allp), len(pol1), len(pol2), states)))
    rec1 = rd_json(F_RUN1 + "run-record.json")
    rec2 = rd_json(F_RUN + "run-record.json")
    measures.append(M("f.attempt1", None, "n/a", 1, "attempt 1 (run-20261128T032630Z-60cd923344d3)", LABEL, "experiment F-api attempt 1", [F_RUN1 + "run-record.json", F_X + "02-ecs-describe-tasks.json"],
                      note="attempt 1 failed: state %s, exit %s, %s to %s. The 'stop one task' block went only to runner.log, the 150 s gate timed out, nothing was stopped (the only stopped task has stoppingAt %s, after attempt 1 ended). Its 60 jobs are still answers and are counted in group 4." % (
                          rec1["state"], rec1["runnerExitCode"], rec1["startedUtc"], rec1["endedUtc"], tstr(stopping)), status="failed run; no recovery measurement"))
    measures.append(M("f.attempt2.state", rec2["state"], "run state", 1, "run-record.json state of attempt 2", LABEL, scope, [F_RUN + "run-record.json"], note="exit %s, %s to %s" % (rec2["runnerExitCode"], rec2["startedUtc"], rec2["endedUtc"])))
    # reconcile
    f15 = {r["label"]: r for r in rd_csv(P15 + "derived/f-outage-and-jobs.csv")}["F2"]
    l_out = find_line(SUMMARY15, "Outage: first gateway 500 to first 200")
    txt = line_text(SUMMARY15, l_out)
    exp = {"gateway": 34.0, "readyz": 36.2, "started": 36.8}
    mine = {"gateway": secs(first5, first_ok), "readyz": secs(stopping, api), "started": secs(stopping, started)}
    ok = all(close(mine[k], exp[k], 0.051) for k in exp) and all(("%.1f s" % exp[k]) in txt for k in exp)
    ok2 = close(secs(first_non, first_200), ff(f15["readyNon200ToFirst200_s"]), 0.051) and close(secs(marker, first_200), ff(f15["stopToFirstReady200_s"]), 0.051)
    measures.append(M("recon.f.outage", bool(ok and ok2), "boolean (recomputed equals Phase 15)", 1, "gateway outage, stop to readyz 200 and stop to started recomputed from the AWS-side records and the runner samples", LABEL, scope,
                      ["%s:%d" % (SUMMARY15, l_out), P15 + "derived/f-outage-and-jobs.csv"],
                      note="gateway %.3f (34.0), readyz %.3f (36.2), started %.3f (36.8) against the text of summary.md:%d; runner %.2f (%s) and %.2f (%s) against f-outage-and-jobs.csv F2" % (
                          mine["gateway"], mine["readyz"], mine["started"], l_out, secs(first_non, first_200), f15["readyNon200ToFirst200_s"], secs(marker, first_200), f15["stopToFirstReady200_s"])))
    meas = [["gateway outage (first 5xx to first success)", secs(first5, first_ok)], ["stop to first app readyz 200", secs(stopping, api)], ["stop to replacement created", secs(stopping, created)],
            ["replacement created to started", secs(created, started)], ["stop to replacement started", secs(stopping, started)], ["stop to service steady state", secs(stopping, steady)],
            ["runner: first non-200 to first 200", secs(first_non, first_200)], ["runner: stop marker to first 200", secs(marker, first_200)]]
    U.write_csv(os.path.join(out, "f-recovery.csv"), ["measure", "seconds"], meas)
    U.write_csv(os.path.join(out, "f-jobs-at-stop.csv"), ["job", "created", "updated", "stored_state", "view_now"],
                [[j["jobId"][10:18], j["createdAt"], j["updatedAt"], j["state"], j["getViewNow"]] for j in sorted(inflight, key=lambda j: j["createdAt"])])


# =============================================================================================
# EMR (A6)
def emr_experiment(measures, out):
    res = {}
    for lab, base in EMR.items():
        steps = rd_json(base + "metrics/emr-steps.json")["Steps"]
        pipe = rd_json(base + "metrics/pipeline/pipeline-record.json")
        cost = rd_json(base + "metrics/cost-inputs.json")
        rec = rd_json(base + "run-record.json")
        fixed = rd_json(base + "metrics/scaling-fixed-size-evidence.json")
        st = {}
        for s in steps:
            tl = s["Status"]["Timeline"]
            st[s["Name"]] = (secs(ts(tl["StartDateTime"]), ts(tl["EndDateTime"])), s["Status"]["State"], ts(tl["StartDateTime"]), ts(tl["EndDateTime"]))
        core = [g for g in fixed["instanceGroups"] if g["type"] == "CORE"][0]
        res[lab] = {"pipe": secs(ts(pipe["startedUtc"]), ts(pipe["endedUtc"])), "steps": st, "cost": cost, "rec": rec, "core": core["running"], "pipe_rec": pipe,
                    "first_last": secs(min(v[2] for v in st.values()), max(v[3] for v in st.values())), "sum": sum(v[0] for v in st.values())}
    spark_line = find_line(SUMMARY15, "HYPOTHESIS H1 (executor slots)")
    cap_line = find_line(SUMMARY15, "Managed scaling was never exercised")
    scope_of = {"A": "experiment A, 10k works, 2 core nodes, one run", "B2": "experiment B, about 56k works, 2 core nodes, one run", "B4": "experiment B, about 56k works, 4 core nodes, one run"}
    ra = "Resource scaling, not automatic elasticity (A6): the cluster was fixed-size, managed scaling was never exercised (summary.md:%d)." % cap_line
    rows = []
    for lab in ("A", "B2", "B4"):
        r = res[lab]
        base = EMR[lab]
        S = [base + "metrics/pipeline/pipeline-record.json", base + "metrics/emr-steps.json"]
        measures.append(M("emr.%s.pipeline_s" % lab, r["pipe"], "s", 1, "pipeline-record endedUtc minus startedUtc", LABEL, scope_of[lab], S, note="core nodes running: %s. %s" % (r["core"], ra)))
        measures.append(M("emr.%s.spark_step_s" % lab, r["steps"]["spark"][0], "s", 1, "EMR step Timeline EndDateTime minus StartDateTime of the 'spark' step", LABEL, scope_of[lab], S, note="all 12 steps COMPLETED: %s" % (all(v[1] == "COMPLETED" for v in r["steps"].values()) and len(r["steps"]) == 12)))
        measures.append(M("emr.%s.steps_sum_s" % lab, r["sum"], "s", 12, "sum of the 12 step durations", LABEL, scope_of[lab], S))
        measures.append(M("emr.%s.estimated_emr_usd" % lab, r["cost"]["estimatedEmrUsd"], "USD (estimated)", r["cost"]["samples"], "runner's cost-inputs.json: node-hours from capacity samples x assumed $%s per node-hour (EC2 plus EMR fee)" % r["cost"]["assumedNodeHourlyUsd"],
                          LABEL, scope_of[lab], [base + "metrics/cost-inputs.json"], note="node-hours %.3f over the pipeline window only; excludes EBS, NAT and cluster time outside the pipeline. Estimated, not billed." % r["cost"]["nodeHours"]))
        rows.append([lab, r["core"], r["pipe"], r["steps"]["spark"][0], r["first_last"], r["sum"], r["cost"]["nodeHours"], r["cost"]["estimatedEmrUsd"]])
    rp = res["B2"]["pipe"] / res["B4"]["pipe"]
    rs = res["B2"]["steps"]["spark"][0] / res["B4"]["steps"]["spark"][0]
    sb = [EMR["B2"] + "metrics/emr-steps.json", EMR["B4"] + "metrics/emr-steps.json"]
    measures.append(M("emr.b2_over_b4.pipeline_ratio", rp, "ratio", 2, "pipeline seconds B2 / B4 (same input, jar and stage arguments, two core node counts)", LABEL, "experiment B, two points", sb,
                      note=ra + " One run per size: no variance. The curve between and beyond the two sizes is unknown."))
    measures.append(M("emr.b2_over_b4.spark_ratio", rs, "ratio", 2, "Spark step seconds B2 / B4", LABEL, "experiment B, two points", sb,
                      note=("HYPOTHESIS H1 (executor slots, summary.md:%d): the 2.33x Spark speed-up exceeds the 2x node ratio because B2 had 1 executor (4 slots) and B4 had 3 (12 slots). An inference from one run per size, not established. " + ra) % spark_line))
    measures.append(M("emr.a_to_b2.pipeline_ratio", res["B2"]["pipe"] / res["A"]["pipe"], "ratio", 2, "pipeline seconds B2 / A (10k to about 56k works, both 2 core nodes)", LABEL, "experiments A and B2", [EMR["A"] + "metrics/pipeline/pipeline-record.json", EMR["B2"] + "metrics/pipeline/pipeline-record.json"],
                      note="not a clean comparison: A ran at a different commit and with a different entity-resolution jar (Phase 15 summary.md:%d)" % find_line(SUMMARY15, "The comparison is not clean")))
    # reconcile
    p15 = {r["label"]: r for r in rd_csv(P15 + "derived/emr-run-summary.csv")}
    s15 = collections.defaultdict(dict)
    for r in rd_csv(P15 + "derived/emr-steps.csv"):
        s15[r["label"]][r["step"]] = float(r["seconds"])
    bad = []
    for lab in ("A", "B2", "B4"):
        if not close(res[lab]["pipe"], float(p15[lab]["pipelineSeconds"]), 0.051):
            bad.append("%s pipeline %.1f vs %s" % (lab, res[lab]["pipe"], p15[lab]["pipelineSeconds"]))
        for name, v in res[lab]["steps"].items():
            if not close(v[0], s15[lab].get(name), 0.051):
                bad.append("%s %s %.1f vs %s" % (lab, name, v[0], s15[lab].get(name)))
    measures.append(M("recon.emr", not bad, "boolean (recomputed equals Phase 15)", 3 * 13, "pipeline seconds and 12 step seconds per run recomputed from the raw records, compared with derived/emr-run-summary.csv and emr-steps.csv", LABEL, "experiments A, B2, B4",
                      [P15 + "derived/emr-run-summary.csv", P15 + "derived/emr-steps.csv"], note="equal (pipeline 2453.0, 3467.0, 2069.0; spark 1200.1, 1966.2, 842.1)" if not bad else "; ".join(bad)))
    U.write_csv(os.path.join(out, "emr-runs.csv"), ["label", "core_nodes", "pipeline_s", "spark_step_s", "first_to_last_step_s", "steps_sum_s", "node_hours", "estimated_emr_usd"], rows)
    stepnames = list(res["A"]["steps"])
    U.write_csv(os.path.join(out, "emr-steps.csv"), ["step", "A_s", "B2_s", "B4_s"], [[n] + [res[l]["steps"][n][0] for l in ("A", "B2", "B4")] for n in stepnames])
    return res


# =============================================================================================
# cost
def cost_experiment(measures, out, emr):
    recs = {
        "A (EMR)": EMR["A"] + "run-record.json", "B2 (EMR)": EMR["B2"] + "run-record.json", "B4 (EMR)": EMR["B4"] + "run-record.json",
        "C run 2": C_RUN + "run-record.json", "D": D_RUN + "run-record.json", "E": W2X + "exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267/run-record.json", "F-api attempt 2": F_RUN + "run-record.json",
    }
    spend_d = rd_json(D_X + "04-spend-D-and-jobs-summary.json")["total"]
    spend_e = rd_json(W2X + "exp-e-retrieval-modes-2rep-extra/04-spend-E.json")["total"]
    cl = {
        "A (EMR)": "A's cluster about 1.1 h x 3 x $0.24",
        "B2 (EMR)": "B-2core cluster about 15:05Z to 16:15Z",
        "B4 (EMR)": "B-4core cluster about 16:15Z to 17:28Z",
        "C run 2": "C about 1 h of runtime 0.43",
    }
    rows = []
    for name, rel in recs.items():
        rec = rd_json(rel)
        est = rec.get("cost", {}).get("estimateUsd")
        ceil = rec.get("cost", {}).get("hardCeilingUsd")
        scope = "estimated cost of %s (manifest estimate and run-record ceiling; not billed)" % name
        measures.append(M("cost.%s.manifest_estimate_usd" % name.replace(" ", "_").replace("(", "").replace(")", ""), est, "USD (estimated)", 1, "run-record.json cost.estimateUsd, the manifest's pre-run estimate", LABEL, scope, [rel + "#/cost"], note="ceiling %s USD" % ceil))
        line = ""
        if name in cl:
            try:
                n = find_line(COSTLOG, cl[name])
                line = "cost-log.md:%d: %s" % (n, line_text(COSTLOG, n).strip()[:260])
            except SystemExit:
                line = ""
        spend = ""
        if name == "D":
            spend = spend_d["costUsd"]
        if name == "E":
            spend = spend_e["costUsd"] if "costUsd" in spend_e else ""
        emrusd = ""
        if name.endswith("(EMR)"):
            emrusd = emr[name.split(" ")[0]]["cost"]["estimatedEmrUsd"]
        rows.append([name, est, ceil, emrusd, spend, line])
    measures.append(M("cost.model_spend.D", spend_d["costUsd"], "USD (estimated)", spend_d["admittedJobs"], "audit tokens x manifest price, from the Phase 15 collection (04-spend-D-and-jobs-summary.json)", LABEL, "experiment D, 42 admitted jobs",
                      [D_X + "04-spend-D-and-jobs-summary.json#/total"], note="only 42 of 280 requests were admitted; Voyage excluded; estimated"))
    if "costUsd" in spend_e:
        measures.append(M("cost.model_spend.E", spend_e["costUsd"], "USD (estimated)", 96, "audit tokens x manifest price, from the Phase 15 collection (04-spend-E.json)", LABEL, "experiment E, 96 requests",
                          [W2X + "exp-e-retrieval-modes-2rep-extra/04-spend-E.json#/total"], note="Voyage excluded; estimated"))
    measures.append(M("cost.billed_total", None, "USD", 0, "Cost Explorer or invoice", LABEL, "Phase 15 windows 1 and 2", [COSTLOG], note="billed totals are added by the human at the gate (decision H-5); every figure in this folder is an estimate",
                      status="added by the human at the gate (H-5)"))
    U.write_csv(os.path.join(out, "cost-per-run.csv"), ["run", "manifest_estimate_usd", "run_record_ceiling_usd", "runner_estimated_emr_usd", "model_spend_estimated_usd", "cost_log_line"], rows)


def main():
    global ALLOWED
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=os.path.join(ROOT, "experiments", "results", "phase-16"))
    ap.add_argument("--list", default=LIST_REL)
    args = ap.parse_args()
    ALLOWED = set(inputcheck.verify(args.list))
    out = os.path.join(os.path.abspath(args.out_root), GROUP_DIR)
    os.makedirs(out, exist_ok=True)
    measures = []
    plot_rows = d_levels(measures, out)
    d_scaling(measures)
    d_plot(out, plot_rows)
    samp, polls, marks, t0, cwp = c_experiment(measures, out)
    c_plot(out, samp, polls, marks, t0, cwp)
    f_experiment(measures, out)
    emr = emr_experiment(measures, out)
    cost_experiment(measures, out, emr)
    measures.append(M("variability", None, "n/a", 0, "run-to-run variability", LABEL, "all of group 5", [], note="one run per concurrency level, per EMR size, one successful C run (run 2) and one successful F-api run (attempt 2): no interval is given for any latency, delay, throughput or cost",
                      status="not measured: one run per level"))
    measures.sort(key=lambda m: m["id"])
    U.write_json(os.path.join(out, "summary.json"), measures)
    print("g5: wrote %d measures to %s" % (len(measures), GROUP_DIR))


if __name__ == "__main__":
    main()
