# SPDX-License-Identifier: Apache-2.0
import json
import unittest
from verify_eidolith_fold_report import (SCHEMA, PACKAGE, SCOPE, EVENTS, COUNTS, DIMS, HEAT, ORDINALS, verify)

PIN="a"*40
def clean():
    b={"app_draw_intervals":0,"observed_ms":0,"longest_uninterrupted_ms":0,"intervals_over_250ms":0,
       "p50_ms_ceiling":None,"p95_ms_ceiling":None,"p99_ms_ceiling":None,"max_interval_ns":None}
    return {"schema":SCHEMA,"package":PACKAGE,"scope":SCOPE,"source_revision":PIN,"android_api":37,
            "latest_observed_backend":"NOT_OBSERVED","events":dict.fromkeys(EVENTS,0),
            "native_terrain_present":b.copy(),"canvas_terrain_only":b.copy(),
            **dict.fromkeys(COUNTS,0),**dict.fromkeys(DIMS+HEAT+ORDINALS,None),
            "automatic_upload":False,"sampling_cap_reached":False,"native_status_snapshot":None}

def native():
    r=clean()
    r["latest_observed_backend"]="NATIVE_TERRAIN"
    r["native_terrain_present"].update(app_draw_intervals=2,observed_ms=817,longest_uninterrupted_ms=817,
       intervals_over_250ms=1,p50_ms_ceiling=17,max_interval_ns=800_000_000)
    r["native_status_snapshot"]={"remaining_immutable_reservations":0,"endpoint_disabled":False,"last_native_status_code":-7}
    r["events"].update(OPEN_NEW=1,MINE=1,SAVE_VERIFIED=2,OPEN_EXACT=1)
    r["last_verified_write_ordinal"]=3
    r["last_reopened_matching_write_ordinal"]=2
    return r

def encoded(r): return json.dumps(r).encode()
class Scope(unittest.TestCase):
    def test_unobserved_format_not_pass(self):
        self.assertFalse(verify(encoded(clean()),PIN)["run_or_release_certified"])
    def test_native_and_older_reopen(self):
        self.assertEqual(verify(encoded(native()),PIN)["native_sample_intervals"],2)
    def test_world_unavailable_is_reportable(self):
        r=clean(); r["latest_observed_backend"]="WORLD_UNAVAILABLE"; r["events"]["OPEN_FAILED"]=1
        self.assertFalse(verify(encoded(r),PIN)["run_or_release_certified"])
    def test_reject_exact_contract_mutations(self):
        mutations=[
            lambda r:r.update(source_revision="b"*40),lambda r:r.update(schema="eidolith-owner-gameplay-v1"),
            lambda r:r.update(path="/some/path"),lambda r:r.update(automatic_upload=True),
            lambda r:r.update(android_api=True),lambda r:r.update(last_reopened_matching_write_ordinal=4),
            lambda r:r.update(latest_observed_backend="passed"),
            lambda r:r["events"].update(SAVE_COMMITTED=1),
            lambda r:r["native_status_snapshot"].update(remaining_immutable_reservations=49),
            lambda r:r["native_status_snapshot"].update(endpoint_disabled=0),
            lambda r:r["native_status_snapshot"].update(native_exception="text"),
            lambda r:r["native_terrain_present"].update(p95_ms_ceiling=250),
            lambda r:r["native_terrain_present"].update(longest_uninterrupted_ms=1),
            lambda r:r.update(viewport_width_px=1),lambda r:r.update(os_thermal_samples=1)]
        for i, mutate in enumerate(mutations):
            with self.subTest(i=i), self.assertRaises(ValueError):
                r=native();mutate(r);verify(encoded(r),PIN)
    def test_invalid_encoding_size_and_duplicate(self):
        value=encoded(clean())
        for payload in [b'"\xff"',b' '*16385,b'['*1400+b']'*1400,value[:-1]+b', "schema":"dup"}']:
            with self.subTest(length=len(payload)), self.assertRaises(ValueError):
                verify(payload,PIN)
