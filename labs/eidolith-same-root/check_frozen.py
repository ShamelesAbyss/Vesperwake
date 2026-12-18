import hashlib
from pathlib import Path
import re
import sys
from zipfile import ZipFile
p=Path(sys.argv[1])
assert p.stat().st_size==4234
assert hashlib.sha256(p.read_bytes()).hexdigest()=="bfff7458fdc1c371deda0d52724a91d3a3323292ed854233c91cdfb35def35e6"
expected="EIDOLITH_FROZEN_LAYER_ORDER_PASS: 2547984 exact A0/B/A1 bytes, actorOcclusion=1071 and lamp/AIR/clip/epoch controls; software Canvas only sha=9b62f3d0e066ea9140785a001bbb9f1accaaec1620790a25a0aff3a8fb698bf1"
with ZipFile(p) as z:
    assert z.testzip() is None
    [entry]=[n for n in z.namelist() if re.fullmatch(r"(?:[A-Za-z0-9_-]+/)*frozen-layer-order[.]txt",n)]
    lines=z.read(entry).decode("utf8").splitlines()
    # The receipt may include a DUT harness prefix, but the exact attested string cannot vary.
    assert lines.count(expected)==1
    assert lines.count("INSTRUMENTATION_CODE: -1")==1
    assert not any("EIDOLITH_FROZEN_LAYER_ORDER_FAIL" in line or "INSTRUMENTATION_FAILED" in line for line in lines)
print("EIDOLITH_FROZEN_APPROVED_PROVENANCE_PASS")
