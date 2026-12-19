#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ -f /.dockerenv && "$(id -u)" = 65534 && "$(ls -1 /sys/class/net)" = lo ]]
grep -Eq '^CapEff:[[:space:]]+0+$' /proc/self/status
grep -Eq '^NoNewPrivs:[[:space:]]+1$' /proc/self/status
grep -Eq '^Seccomp:[[:space:]]+2$' /proc/self/status
[[ ! -e /dev/vhost-vsock && ! -e /dev/net/tun && ! -S /var/run/docker.sock ]]
uid=$(id -u)
s=/run/eidolith
mkdir -m 700 "$s" "$s/home" "$s/tmp" "$s/run"
export USER=nobody LOGNAME=nobody HOME="$s/home" TMPDIR="$s/tmp" XDG_RUNTIME_DIR="$s/run"
# The frontend forwards its process working directory when launching its host tool.
cd -- "$HOME"
[[ "$(pwd -P)" = /run/eidolith/home ]]
python3 - <<'PYIMAGE'
from pathlib import Path
import struct
p=Path('/eid/product/super.img')
with p.open('rb') as f:
    magic=struct.unpack('<I',f.read(4))[0]
    geometry=[]
    for off in (4096,8192):
        f.seek(off)
        geometry.append(struct.unpack('<I',f.read(4))[0])
print('EIDOLITH_CVD_SUPER_HEADER magic=%08x geo_a=%08x geo_b=%08x size=%d' %
      (magic,*geometry,p.stat().st_size))
PYIMAGE

export ANDROID_HOST_OUT=/eid/host ANDROID_PRODUCT_OUT=/eid/product
export PATH="/eid/host/bin:/usr/bin:/bin"
export ADB_USB=0 ADB_EMU=0 ADB_MDNS=0 ADB_LOCAL_TRANSPORT_MAX_PORT=0
export ADB_SERVER_SOCKET=tcp:127.0.0.1:15037 ANDROID_ADB_SERVER_PORT=15037
unset ANDROID_SERIAL ADB_VENDOR_KEYS HTTP_PROXY HTTPS_PROXY ALL_PROXY
cvd=/usr/bin/cvd
adb=/eid/host/bin/adb
printf '%s  %s\n' f2be3785cc3de8f57d26e1d7ab20c7421446a57fdea5cffbd3fea15a462da6e7 "$cvd" | sha256sum --strict -c -
python3 - <<'PYKVM'
import os,fcntl
with open('/dev/kvm','r+b', buffering=0) as fd:
    if fcntl.ioctl(fd,0xae00,0)!=12: raise SystemExit('EIDOLITH_NONPASS_KVM')
PYKVM
test "$(stat -c '%u:%g:%a' /var/tmp/cvd)" = 0:0:1777
test "$(stat -c '%u:%g:%a' /var/tmp/cvd/lock)" = 0:0:755
lockfile=/var/tmp/cvd/lock/local-instance-1.lock
[[ ! -L "$lockfile" && -f "$lockfile" && ! -s "$lockfile" ]]
test "$(stat -c '%u:%g:%a:%h' "$lockfile")" = 0:0:666:1
(
  flock -nx 9
  if flock -nx "$lockfile" true; then
    echo EIDOLITH_INSTANCE_LOCK_NONPASS; exit 1
  fi
) 9<>"$lockfile"
flock -nx "$lockfile" true
echo EIDOLITH_CVD_INSTANCE_ONE_LOCK_READY
boot_pid=; adb_pid=; observer_pid=
end(){ trap - EXIT; for p in "$adb_pid" "$boot_pid"; do [[ ! "$p" ]] || kill "$p" 2>/dev/null || true; done; }
trap end EXIT
ulimit -c 0
(
  ulimit -f 16384
  "$cvd" create --verbosity=DEBUG --daemon=false --host_path=/eid/host --product_path=/eid/product \
    --system_image_dir=/eid/product --vm_manager=crosvm --crosvm_binary=/eid/host/bin/crosvm \
    --num_instances=1 --cpus=2 --memory_mb=2048 --device_external_network=tap \
    --enable_tap_devices=false --start_webrtc=false --run_adb_connector=false \
    --adb_mode=vsock_half_tunnel --vhost_user_vsock=true --enable_virtiofs=false \
    --enable_usb=false --enable_wifi=false --report_anonymous_usage_stats=n \
    --use_overlay=true --gpu_mode=guest_swiftshader --enable_sandbox=true < /dev/null
) >"$s/cvd.out" 2>"$s/cvd.err" &
boot_pid=$!
# This evidence is independent of boot qualification, not a prerequisite.
python3 -B /eid/proc-observe.py "$boot_pid" >"$s/cvd.process" 2>&1 &
observer_pid=$!
ready_proxy(){
 python3 - "$uid" /eid/host <<'PY'
import os,re,sys
uid=int(sys.argv[1]);root=sys.argv[2];sockets=set()
for p in ("/proc/net/tcp","/proc/net/tcp6"):
    for l in open(p).read().splitlines()[1:]:
        row=l.split();addr,port=row[1].split(":");p=int(port,16)
        if row[3]!="0A" or p not in (5037,6520,8443):continue
        if p!=6520 or addr not in ("0100007F","00000000000000000000000001000000") or int(row[7])!=uid:sys.exit(1)
        sockets.add(row[9])
if not sockets:sys.exit(1)
matched=set()
for pid in os.listdir("/proc"):
    if not pid.isnumeric():continue
    try:
        exe=os.readlink(f"/proc/{pid}/exe")
        if not exe.startswith(root+"/bin/"):continue
        if not any(n in os.path.basename(exe).lower() for n in ("proxy","socket","vsock")):continue
        for fd in os.listdir(f"/proc/{pid}/fd"):
            m=re.fullmatch(r"socket:\[(\d+)\]",os.readlink(f"/proc/{pid}/fd/{fd}"))
            if m:matched.add(m[1])
    except OSError:continue
sys.exit(0 if sockets<=matched else 1)
PY
}
for _ in {1..80}; do
  sleep 2
  if [[ -z "$adb_pid" ]]; then
    if ready_proxy; then
      ( ulimit -f 1024; "$adb" -L tcp:127.0.0.1:15037 nodaemon server ) >"$s/adb.out" 2>"$s/adb.err" &
      adb_pid=$!
      sleep 1
      kill -0 "$adb_pid" || exit 1
      "$adb" -H 127.0.0.1 -P 15037 connect 127.0.0.1:6520 | grep -Fxq 'connected to 127.0.0.1:6520'
    elif ! kill -0 "$boot_pid" 2>/dev/null; then
      break
    fi
  else
    ready_proxy || exit 1
    devices=$(timeout 3s "$adb" -H 127.0.0.1 -P 15037 devices | tail -n +2 | sed '/^$/d' || true)
    [[ "$devices" =~ ^127\.0\.0\.1:6520[[:blank:]]+device$ ]] || continue
    target=( -H 127.0.0.1 -P 15037 -s 127.0.0.1:6520 )
    val=$(timeout 3s "$adb" "${target[@]}" shell getprop sys.boot_completed 2>/dev/null || true)
    if [[ "$val" = 1 ]]; then
      abi=$("$adb" "${target[@]}" shell getprop ro.product.cpu.abi | tr -d '\r')
      api=$("$adb" "${target[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
      [[ "$abi" = x86_64 && "$api" =~ ^[0-9]{2}$ ]] || exit 1
      for k in ro.build.type ro.build.version.incremental ro.build.fingerprint ro.product.name; do
        prop=$(timeout 3s "$adb" "${target[@]}" shell getprop "$k" | tr -d '\r')
        [[ "$prop" =~ ^[a-zA-Z0-9_.:/+-]{1,180}$ ]] || exit 1
        printf 'EIDOLITH_GUEST_PROPERTY %s=%s\n' "$k" "$prop"
        if [[ "$k" = ro.build.type ]]; then [[ "$prop" = userdebug ]] || exit 1; fi
      done
      printf 'EIDOLITH_AOSP_GUEST_BOOTED abi=%s api=%s app_installed=false native_game_verified=false\n' "$abi" "$api"
      exit 0
    fi
  fi
done
echo EIDOLITH_BOOT_NONPASS_NO_EXCLUSIVE_BOOT_PROOF
wait "$observer_pid" || true
observer_pid=
grep -E '^EIDOLITH_CVD_PROCESS( |_SAMPLE_DONE )' "$s/cvd.process" | head -65 || true
# Debug output can contain full command strings. Public CI emits only bounded classifications.
python3 - "$s" <<'PYREPORT'
import pathlib, re, sys

root = pathlib.Path(sys.argv[1])
sources = [(label, root / path) for label, path in
           (("cvd-err", "cvd.err"), ("cvd-out", "cvd.out"), ("adb-err", "adb.err"))]
patterns = {
    "launch-command": r"launch command:",
    "launcher-internal": r"(?<![a-z_])cvd_internal_start(?![a-z_])",
    "launcher-legacy": r"(?<![a-z_])launch_cvd(?![a-z_])",
    "refresh-groups": r"cvd_refresh_groups",
    "assembler": r"assemble_cvd",
    "runner": r"run_cvd",
    "crosvm": r"crosvm",
    "substitution": r"substitut",
    "logical-partition-geometry": r"logical partition metadata",
    "operator-socket": r"Failed to (?:pre-register|connect to control socket)",
    "file-size-limit": r"file (?:size )?limit|file too large|SIGXFSZ",
    "permission-denied": r"permission denied|operation not permitted",
    "shared-library": r"error while loading shared libraries|undefined symbol",
    "process-missing": r"execv.*no such file or directory",
    "libc-abort": r"libc\+\+abi: terminating",
    "signal-6": r"(?:Quit with code|Exited with signal) '6'",
}
for label, path in sources:
    if path.is_symlink() or not path.is_file():
        continue
    with path.open("rb") as f:
        body = f.read(2**20).decode("utf-8", "replace")
    counts = {name: len(re.findall(pattern, body, re.I)) for name, pattern in patterns.items()}
    print("EIDOLITH_CVD_DIAGNOSTIC", label,
          " ".join(f"{k}={v}" for k,v in counts.items() if v))
    for line in body.splitlines():
        if not re.search(patterns["launch-command"], line, re.I):
            continue
        matches = [name for name, expr in patterns.items() if name != "launch-command" and re.search(expr, line, re.I)]
        print("EIDOLITH_CVD_COMMAND_CLASSES", ",".join(matches) or "unclassified")
        break
for name in ("cvd", "cvd_internal_start", "launch_cvd", "assemble_cvd", "run_cvd", "cvd_refresh_groups"):
    p = pathlib.Path("/eid/host/bin") / name
    try:
        target = p.resolve(strict=True)
    except OSError:
        scope = "unavailable"
    else:
        parent = str(target.parent)
        scope = {"/eid/host/bin": "guest-tools", "/usr/lib/cuttlefish-common/bin": "distro",
                 "/usr/bin": "system"}.get(parent, "other")
    print("EIDOLITH_CVD_TOOL_SCOPE", name, scope)
PYREPORT
exit 1
