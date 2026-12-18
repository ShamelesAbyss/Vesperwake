# SPDX-License-Identifier: Apache-2.0
"""Qualify the exact no-launcher SDK/test application; never emits private or raw inputs."""
import sys
from pathlib import Path
from hashlib import sha256
from zipfile import ZipFile
import xml.etree.ElementTree as ET

A="{http://schemas.android.com/apk/res/android}"
PKG="com.shamelessabyss.eidolith.syntheticlayer"
PREFIX="com.shamelessabyss.vesperwake.eidolith."
m=ET.parse(sys.argv[1]).getroot()
assert m.tag=="manifest" and m.get("package")==PKG
assert sorted(n.tag for n in m)==["application","instrumentation","uses-sdk"]
sdk=m.find("uses-sdk")
assert (sdk.get(A+"minSdkVersion"),sdk.get(A+"targetSdkVersion"))==("34","35")
app=m.find("application")
assert all(app.get(A+k)==v for k,v in (("allowBackup","false"),("debuggable","true"),("hardwareAccelerated","true")))
assert len(app)==1 and app[0].tag=="activity" and len(app[0])==0
assert app[0].get(A+"name")==PREFIX+"ExactSameRootFixtureActivity" and app[0].get(A+"exported")=="false"
i=m.find("instrumentation")
assert i.get(A+"name")==PREFIX+"ExactSameRootFixtureInstrumentation"
assert i.get(A+"targetPackage")==PKG and len(i)==0
pinned={}
for row in Path(sys.argv[3]).read_text().splitlines():
    value,path=row.split()
    assert path.startswith("src/main/assets/")
    name=path.removeprefix("src/main/")
    assert name not in pinned
    pinned[name]=value
assert len(pinned)==8
with ZipFile(sys.argv[2]) as apk:
    names=apk.namelist()
    assert len(names)==len(set(names)) and "classes.dex" in names and not any(n.startswith("lib/") for n in names)
    assert {n for n in names if n.startswith("assets/")}==pinned.keys()
    assert all(sha256(apk.read(n)).hexdigest()==d for n,d in pinned.items())
print("EIDOLITH_SAME_ROOT_ISOLATED_APK_ENVELOPE_PASS")
