#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ "$$" = 1 && $# = 4 && "$1" = /* && "$2" =~ ^[0-9]+$ && "$3" =~ ^[0-9]+$ && "$4" =~ ^[0-9]+$ ]] || exit 1
s=$1 uid=$2 gid=$3 kvm_gid=$4
[[ -d "$s/host" && -d "$s/product" && -x "$s/front/bin/cvd" && -x "$s/host/bin/adb" ]] || exit 1
mount --make-rprivate /
mount -t tmpfs -o mode=1777,nosuid,nodev,size=128m tmpfs /var/tmp
mount -t tmpfs -o mode=1777,nosuid,nodev,size=128m tmpfs /tmp
mount -t tmpfs -o mode=755,nosuid,nodev,size=64m tmpfs /run
for dev in /dev/net/tun /dev/vhost-vsock; do
  if [[ -e "$dev" ]]; then mount --bind /dev/null "$dev"; fi
done
ip link set lo up
python3 - <<'PY'
import json,socket,subprocess
if [n for _,n in socket.if_nameindex()]!=["lo"]:raise SystemExit("EIDOLITH_BOOT_NONPASS_LINK")
for family in ("-4","-6"):
    if json.loads(subprocess.check_output(["/usr/sbin/ip",family,"-j","route","show","table","main"])):
        raise SystemExit("EIDOLITH_BOOT_NONPASS_ROUTE")
for p in (5037,15037,6520,8443):
    with socket.socket() as s:s.bind(("127.0.0.1",p))
print("EIDOLITH_AOSP_BOOT_NAMESPACE_NO_EXTERNAL_LINKS")
PY
mkdir -m 700 "$s/home" "$s/tmp" "$s/run"
chown "$uid:$gid" "$s/home" "$s/tmp" "$s/run"
export HOME="$s/home" USER=runner LOGNAME=runner TMPDIR="$s/tmp" XDG_RUNTIME_DIR="$s/run"
export ANDROID_HOST_OUT="$s/host" ANDROID_PRODUCT_OUT="$s/product" PATH="$s/front/bin:$s/host/bin:/usr/bin:/bin"
export ADB_USB=0 ADB_EMU=0 ADB_MDNS=0 ADB_LOCAL_TRANSPORT_MAX_PORT=0
export ADB_SERVER_SOCKET=tcp:127.0.0.1:15037 ANDROID_ADB_SERVER_PORT=15037
unset ANDROID_SERIAL ADB_VENDOR_KEYS HTTP_PROXY HTTPS_PROXY ALL_PROXY
asqa(){ setpriv --reuid "$uid" --regid "$gid" --groups "$kvm_gid" --no-new-privs -- "$@"; }
asqa python3 - <<'PY'
import fcntl,os
if os.getuid()==0:raise SystemExit("EIDOLITH_BOOT_NONPASS_ROOT_GUEST")
f=os.open("/dev/kvm",os.O_RDWR|os.O_CLOEXEC)
try:
    if fcntl.ioctl(f,0xae00,0)!=12:raise SystemExit("EIDOLITH_BOOT_NONPASS_KVM")
finally:os.close(f)
for name in ("/dev/net/tun","/dev/vhost-vsock"):
    if os.path.exists(name) and not os.path.samestat(os.stat(name),os.stat("/dev/null")):
        raise SystemExit("EIDOLITH_BOOT_NONPASS_DEVICE_MASK")
print("EIDOLITH_AOSP_BOOT_UNPRIV_KVM_READY")
PY
cvd="$s/front/bin/cvd"; adb="$s/host/bin/adb"
boot_pid=; adb_pid=
end(){ trap - EXIT; for p in "$adb_pid" "$boot_pid"; do [[ ! "$p" ]] || kill "$p" 2>/dev/null || true; done; }
trap end EXIT
ulimit -c 0
(
  ulimit -f 16384
  asqa "$cvd" create --host_path="$s/host" --product_path="$s/product" \
    --system_image_dir="$s/product" --vm_manager=crosvm --crosvm_binary="$s/host/bin/crosvm" \
    --num_instances=1 --cpus=2 --memory_mb=2048 --device_external_network=tap \
    --enable_tap_devices=false --start_webrtc=false --run_adb_connector=false \
    --adb_mode=vsock_half_tunnel --vhost_user_vsock=true --enable_virtiofs=false \
    --enable_usb=false --enable_wifi=false --report_anonymous_usage_stats=n \
    --use_overlay=true --gpu_mode=guest_swiftshader --enable_sandbox=true < /dev/null
) >"$s/cvd.out" 2>"$s/cvd.err" &
boot_pid=$!
ready_proxy(){
 python3 - "$uid" "$s/host" <<'PY'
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
      ( ulimit -f 1024; asqa "$adb" -L tcp:127.0.0.1:15037 nodaemon server ) >"$s/adb.out" 2>"$s/adb.err" &
      adb_pid=$!
      sleep 1
      kill -0 "$adb_pid" || exit 1
      asqa "$adb" -H 127.0.0.1 -P 15037 connect 127.0.0.1:6520 | grep -Fxq 'connected to 127.0.0.1:6520'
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
      printf 'EIDOLITH_AOSP_GUEST_BOOTED abi=%s api=%s app_installed=false native_game_verified=false\n' "$abi" "$api"
      exit 0
    fi
  fi
done
echo EIDOLITH_BOOT_NONPASS_NO_EXCLUSIVE_BOOT_PROOF
tail -c 5000 "$s/cvd.err" | sed -E 's@https?://[^[:space:]]+@<external-url>@g'
exit 1
