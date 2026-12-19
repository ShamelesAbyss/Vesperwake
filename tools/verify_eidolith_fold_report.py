# SPDX-License-Identifier: Apache-2.0
"""Validate an explicit owner Fold gameplay report's shape; never accept runtime on shape alone."""
import argparse
import json
import re

SCHEMA = "eidolith-owner-gameplay-v2"
PACKAGE = "com.shamelessabyss.vesperwake.preview.eidolithcandidate"
SCOPE = ("Current gameplay terrain; native terrain may be mixed with Canvas. Observed app redraw intervals, "
         "not panel FPS or isolated GPU time. Android thermal severity is not degrees.")
EVENTS = set("PAUSE RESUME VIEWPORT MINE SAVE_VERIFIED SAVE_FAILED OPEN_EXACT OPEN_COMMITTED OPEN_NEW OPEN_FAILED".split())
BACKENDS = set("NOT_OBSERVED NO_ENDPOINT NO_NATIVE_DRAW UNKNOWN NATIVE_TERRAIN WORLD_UNAVAILABLE".split())
COUNTS = "backend_transitions interrupted_segments display_changes unobserved_gaps_over_1s os_thermal_samples".split()
DIMS = "viewport_width_px viewport_height_px last_sampled_display_mode_millihz".split()
HEAT = "os_thermal_initial os_thermal_latest os_thermal_peak".split()
ORDINALS = "last_verified_write_ordinal last_reopened_matching_write_ordinal".split()
KEYS = set(("schema source_revision package android_api latest_observed_backend events native_terrain_present "
            "canvas_terrain_only sampling_cap_reached automatic_upload scope native_status_snapshot").split()
           + COUNTS + DIMS + HEAT + ORDINALS)
BUCKET = set(("app_draw_intervals observed_ms longest_uninterrupted_ms p50_ms_ceiling p95_ms_ceiling "
              "p99_ms_ceiling max_interval_ns intervals_over_250ms").split())
NATIVE = set("remaining_immutable_reservations endpoint_disabled last_native_status_code".split())
CAP = 16_384

def need(ok, label):
    if not ok:
        raise ValueError(label)

def record(x, keys):
    return type(x) is dict and x.keys() == keys

def whole(x, lo=0, hi=(1 << 63)-1, nullable=False):
    return (nullable and x is None) or type(x) is int and lo <= x <= hi

def pairs(items):
    result = {}
    for k, v in items:
        need(k not in result, "duplicate key")
        result[k] = v
    return result

MS = 1_000_000

def duration_range(n, t, maximum, over, ranks):
    """Bound the sum of sorted integer ns intervals without expanding the histogram."""
    if not n:
        return 0, 0
    # Each percentile constrains all earlier values from above and all later
    # values from below. Split immediately before and after each pinned rank.
    ranks = [*ranks, (n, maximum, maximum)]
    ordinary = n - over
    cuts = {0, ordinary, n}
    for rank, _, _ in ranks:
        cuts.update((rank-1, rank))
    lower = upper = start = 0
    for end in sorted(cuts - {0}):
        lo, hi = (1, 250*MS) if end <= ordinary else (250*MS+1, maximum)
        for rank, first, last in ranks:
            if rank <= end:
                lo = max(lo, first)
            if rank > start:
                hi = min(hi, last)
        need(lo <= hi, "incompatible percentile ranks")
        lower += lo * (end-start)
        upper += hi * (end-start)
        start = end
    lower = max(lower, t*MS)
    upper = min(upper, (t+1)*MS-1)
    need(lower <= upper, "incompatible histogram duration")
    return lower, upper

def bucket(b):
    need(record(b, BUCKET), "draw bucket keys")
    n,t,longest,over,m = [b[k] for k in ("app_draw_intervals","observed_ms","longest_uninterrupted_ms",
                                         "intervals_over_250ms","max_interval_ns")]
    need(whole(n,0,216000) and whole(t,0,901000) and whole(longest,0,t) and whole(over,0,n), "bucket counts")
    need(whole(m,1,1_000_000_000,True) and ((m is None)==(n==0)), "interval max")
    if n:
        need((m>250_000_000)==(over>0) and longest>=m//1_000_000, "interval overflow")
        need((t+1)*1_000_000>m+n-1 and t*1_000_000<=m*n, "interval volume")
    else:
        need(t==longest==0, "unobserved bucket must have zero time")
    ranks=[]
    previous=0
    for p in (50,95,99):
        q=b[f"p{p}_ms_ceiling"]
        available=n>0 and (n*p+99)//100<=n-over
        need((q is not None)==available, "percentile availability")
        if available:
            need(whole(q,max(1,previous),min(250,(m+999_999)//1_000_000)), "percentile order")
            previous=q
            ranks.append(((n*p+99)//100, (q-1)*MS+1, q*MS))
    return n, duration_range(n, t, m, over, ranks)

def verify(data, source):
    need(type(data) is bytes and 0<len(data)<=CAP, "report size")
    need(type(source) is str and bool(re.fullmatch("[0-9a-f]{40}",source)), "source pin")
    try:
        r=json.loads(data.decode("utf-8"),object_pairs_hook=pairs)
    except (UnicodeError,RecursionError) as err:
        raise ValueError("report encoding/depth") from err
    need(record(r,KEYS), "report keys")
    need(r["schema"]==SCHEMA and r["package"]==PACKAGE and r["scope"]==SCOPE, "schema/package/scope")
    need(r["source_revision"]==source and whole(r["android_api"],29,1000), "source or SDK")
    need(r["automatic_upload"] is False and type(r["sampling_cap_reached"]) is bool, "scope flags")
    backend=r["latest_observed_backend"]
    need(type(backend) is str and backend in BACKENDS, "backend")
    e=r["events"]
    need(record(e,EVENTS) and all(whole(v) for v in e.values()), "event counts")
    written,restored=[r[k] for k in ORDINALS]
    need(whole(written,1,nullable=True) and whole(restored,1,nullable=True), "receipt types")
    need((written is not None)==(e["SAVE_VERIFIED"]>0) and (restored is not None)==(e["OPEN_EXACT"]>0), "receipt counts")
    need(restored is None or written is not None and restored<=written, "receipt order")
    need(all(whole(r[k],0,(1<<31)-1) for k in COUNTS), "observation counts")
    w,h,refresh=[r[k] for k in DIMS]
    need(whole(w,1,(1<<31)-1,True) and whole(h,1,(1<<31)-1,True) and whole(refresh,10000,500000,True), "dimensions")
    need((w is None)==(h is None) and (w is not None or refresh is None), "display availability")
    first,last,peak=[r[k] for k in HEAT]
    heat=r["os_thermal_samples"]>0
    need(all(whole(v,0,6,True) and (v is not None)==heat for v in (first,last,peak)), "thermal availability")
    need(not heat or peak>=max(first,last), "thermal range")
    health=r["native_status_snapshot"]
    if health is not None:
        need(record(health,NATIVE) and whole(health["remaining_immutable_reservations"],0,48)
             and type(health["endpoint_disabled"]) is bool
             and whole(health["last_native_status_code"],-(1 << 31),(1 << 31)-1), "native status snapshot")
    n1,t1=bucket(r["native_terrain_present"])
    n2,t2=bucket(r["canvas_terrain_only"])
    lower, upper = t1[0]+t2[0], t1[1]+t2[1]
    # Recording stops on the crossing interval, which lasts at most one second.
    largest = max(r[key]["max_interval_ns"] or 0
                  for key in ("native_terrain_present", "canvas_terrain_only"))
    need(n1+n2<=216000 and lower-largest<900000*MS, "combined totals")
    if r["sampling_cap_reached"]:
        need(n1+n2==216000 or upper>=900000*MS, "unreachable sampling cap")
    else:
        need(n1+n2<216000 and lower<900000*MS, "missing sampling cap")
    return {"scope":"report-format-only","source_revision":source,"latest_observed_backend":backend,
            "native_sample_intervals":n1,"canvas_sample_intervals":n2,"run_or_release_certified":False}

if __name__ == "__main__":
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--source",required=True)
    p.add_argument("report")
    args=p.parse_args()
    try:
        with open(args.report,"rb") as f:
            print(json.dumps(verify(f.read(CAP+1),args.source),sort_keys=True))
    except (OSError,ValueError) as err:
        p.exit(1,f"EIDOLITH_REPORT_FORMAT_NONPASS: {err}\n")
