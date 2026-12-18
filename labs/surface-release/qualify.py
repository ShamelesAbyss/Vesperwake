"""Check exact standalone envelope, never reads or extracts raw data."""
import sys
import hashlib
from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZipFile

a = "{http://schemas.android.com/apk/res/android}"
p = "com.shamelessabyss.eidolith.syntheticlayer"
prefix = "com.shamelessabyss.vesperwake.eidolith."
m = ET.parse(sys.argv[1]).getroot()
assert m.get("package") == p
assert set(n.tag for n in m) == {"uses-sdk", "application", "instrumentation"}
assert len(m.findall("application")) == len(m.findall("instrumentation")) == 1
app = m.find("application")
assert app.attrib[a + "allowBackup"] == "false"
assert len(app) == 1 and app[0].tag == "activity" and len(app[0]) == 0
assert app[0].attrib[a + "name"] == prefix + "SyntheticLayerActivity"
assert app[0].attrib[a + "exported"] == "false"
i = m.find("instrumentation")
assert i.attrib[a + "targetPackage"] == p
assert i.attrib[a + "name"] == prefix + "LayerReleaseInstrumentation"
sdk = m.find("uses-sdk")
assert sdk.attrib[a + "minSdkVersion"] == "33" and sdk.attrib[a + "targetSdkVersion"] == "35"
with ZipFile(sys.argv[2]) as apk:
    names = apk.namelist()
    assert len(names) == len(set(names))
    assert "classes.dex" in names and not any(n.startswith("lib/") for n in names)
    pinned = {}
    for line in Path(sys.argv[3]).read_text().splitlines():
        digest, path = line.split()
        prefix = "src/main/assets/"
        if path.startswith(prefix):
            pinned["assets/" + path[len(prefix):]] = digest
    assert len(pinned) == 8
    assert {n for n in names if n.startswith("assets/")} == pinned.keys()
    assert all(hashlib.sha256(apk.read(n)).hexdigest() == digest for n,digest in pinned.items())
print("EIDOLITH_APPROVED_COMPACT_APK_ENVELOPE_PASS_NO_APK_UPLOAD")
