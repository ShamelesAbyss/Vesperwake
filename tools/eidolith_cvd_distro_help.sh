#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ -f /.dockerenv && "$(id -u)" = 65534 && "$(ls -1 /sys/class/net)" = lo ]]
grep -Eq '^CapEff:[[:space:]]+0+$' /proc/self/status
grep -Eq '^NoNewPrivs:[[:space:]]+1$' /proc/self/status
grep -Eq '^Seccomp:[[:space:]]+2$' /proc/self/status
for p in /dev/kvm /dev/vhost-vsock /dev/net/tun /dev/dri /var/run/docker.sock; do
  [[ ! -e "$p" ]]
done
root=/usr/lib/cuttlefish-common
[[ "$(realpath -e /usr/bin/cvd)" = "$root/bin/cvd" ]]
cd "$root"
sha256sum --strict -c - <<'HASHES'
f2be3785cc3de8f57d26e1d7ab20c7421446a57fdea5cffbd3fea15a462da6e7  bin/cvd
a80bfb15acc16a9855ae6a8b9694188a908c7cf376ff164e6911ee34be453edf  bin/cvd_internal_start
f52346fe906b5593e6131e8b96e02135ec2b8319c05ce81c643feb1b4aed1672  bin/assemble_cvd
3055c209f850b2f8d60ac293daecb83e833be769fe679a09275be8138c3ffe9b  bin/run_cvd
57e6d17fd502507e3da113fc73c8ffdee7a4f7029a379d0dff3a422ea93f9049  bin/cvd_refresh_groups
HASHES
test -r /eid/product/super.img
scratch=$(mktemp -d /tmp/cvd-help.XXXXXX)
mkdir -m 700 "$scratch"/{home,tmp,run}
cd "$scratch/home"
export HOME="$scratch/home" TMPDIR="$scratch/tmp" XDG_RUNTIME_DIR="$scratch/run"
export USER=nobody LOGNAME=nobody ANDROID_HOST_OUT="$root" ANDROID_SOONG_HOST_OUT="$root" ANDROID_PRODUCT_OUT=/eid/product
export PATH=/usr/bin:/bin
unset ANDROID_SERIAL ADB_VENDOR_KEYS HTTP_PROXY HTTPS_PROXY ALL_PROXY
ulimit -c 0
# Stock frontend help uses the distro sibling flag-discovery path, never create/start.
( ulimit -f 1024; /usr/bin/cvd help start --system_image_dir=/eid/product </dev/null ) >"$scratch/out" 2>"$scratch/err" &
help_pid=$!
python3 -B /eid/proc-observe.py "$help_pid" >"$scratch/observation" 2>&1 &
observer_pid=$!
if wait "$help_pid"; then rc=0; else rc=$?; fi
wait "$observer_pid" || true
grep -E '^EIDOLITH_CVD_PROCESS( |_SAMPLE_DONE )' "$scratch/observation" | head -65 || true
python3 -B - "$scratch" "$rc" <<'PYHELP'
import pathlib,re,sys
path=pathlib.Path(sys.argv[1])
status=int(sys.argv[2])
with (path/"out").open("rb") as f: out=f.read(2**20).decode("utf-8","replace")
with (path/"err").open("rb") as f: err=f.read(2**20).decode("utf-8","replace")
body=out+"\n"+err
flags={name: bool(re.search(r"(?<![a-z_])"+name+r"(?![a-z_])",out)) for name in
       ("vm_manager","gpu_mode","enable_sandbox")}
observations=(path/"observation").read_text()
actually_seen='"exe": "distro/cvd_internal_start"' in observations
print("EIDOLITH_CVD_DISTRO_HELP_STATUS",
      "shell_status="+str(status),
      "signal_candidate="+str(status-128 if 129<=status<=192 else 0),
      "launcher_observed="+str(actually_seen).lower(),
      "known_flags="+str(sum(flags.values())),
      "libc_abort="+str("libc++abi: terminating" in body).lower(),
      "missing_exec="+str(bool(re.search(r"execv.*No such file",body,re.I))).lower(),
      "invalid_help_xml="+str("Could not parse xml" in body).lower(),
      "permission_denied="+str(bool(re.search(r"Permission denied|Operation not permitted",body,re.I))).lower(),
      "file_write_limit="+str(bool(re.search(r"File too large|SIGXFSZ|EFBIG",body,re.I))).lower(),
      "guest_boot_attempted=false", "app_installed=false")
if status!=0 or not all(flags.values()):
    raise SystemExit("EIDOLITH_CVD_DISTRO_HELP_NONPASS")
print("EIDOLITH_CVD_DISTRO_HELP_FLAG_DISCOVERY_PASS_NO_BOOT")
PYHELP
