"""Verify one synthetic report on stdin; never print or retain the report itself."""
import hashlib
import json
from pathlib import Path
import re
import sys

MAX_BYTES = 524288

def validate(data, mode, transcript, expected_length):
    if not 0 < len(data) <= MAX_BYTES or len(data) != expected_length:
        raise ValueError("file length")
    report = json.loads(data)
    if not isinstance(report, dict):
        raise ValueError("schema root")
    if report.get("schema") != "vesperwake-eidolith-diagnostic-v1":
        raise ValueError("schema")
    if report.get("app_package") != "com.shamelessabyss.vesperwake.preview.interop":
        raise ValueError("package")
    if report.get("report_transport") != "local; shared only by owner":
        raise ValueError("transport")
    interop = report.get("gpu_interop")
    if not isinstance(interop, dict) or not isinstance(report.get("frame_memory_thermal"), dict):
        raise ValueError("sections")
    if mode == "unsupported":
        native = interop.get("native_buffer")
        if report.get("run_outcome") != "completed" or not isinstance(native, dict) or native.get("status") != "not_supported":
            raise ValueError("unsupported outcome")
    elif mode == "tap":
        if report.get("run_outcome") != "interrupted":
            raise ValueError("interrupted outcome")
        matches = re.findall(r"EIDOLITH_AVD_PHASE: Expected clipboard SHA256: ([0-9a-f]{64})", transcript)
        if len(matches) != 1 or hashlib.sha256(data).hexdigest() != matches[0]:
            raise ValueError("same-run clipboard digest")
    else:
        raise ValueError("mode")

def main():
    if len(sys.argv) != 4:
        return 2
    try:
        mode, transcript_path, length = sys.argv[1:]
        with Path(transcript_path).open(encoding="utf-8") as source:
            transcript = source.read(MAX_BYTES + 1)
        if len(transcript) > MAX_BYTES:
            raise ValueError("transcript length")
        validate(sys.stdin.buffer.read(MAX_BYTES + 1), mode, transcript, int(length))
    except (ValueError, OSError, TypeError, UnicodeError):
        print("AVD-only exported JSON failed bounded readback, schema, or same-run digest validation.", file=sys.stderr)
        return 1
    print("EIDOLITH_INTEROP_AVD_SAF_READBACK_PASS")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
