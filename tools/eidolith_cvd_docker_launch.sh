#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted && $# == 2 ]]
[[ "${GITHUB_RUN_ID:-}" =~ ^[0-9]+$ && "${GITHUB_RUN_ATTEMPT:-}" =~ ^[0-9]+$ ]]
s=$(realpath "$1")
boot=$(realpath "$2")
[[ "$s" == "$RUNNER_TEMP"/eidolith-cvd-docker-boot.* && -d "$s/host" && -d "$s/product" ]]
[[ ! -L "$s/host" && ! -L "$s/product" && -f "$boot" && "$boot" == "$GITHUB_WORKSPACE"/tools/eidolith_cvd_docker_guest.sh ]]
[[ -c /dev/kvm ]]
gid=$(stat -c %g /dev/kvm)
[[ "$gid" =~ ^[0-9]+$ && "$gid" != 0 ]]
image='us-docker.pkg.dev/android-cuttlefish-artifacts/cuttlefish-orchestration/cuttlefish-orchestration@sha256:ad68e3fe332d410ed5ee94ebe6f7e98bef3d72bd87cb27c629c4d9c72dcd9f44'
test "$(docker image inspect --format '{{.Architecture}} {{.Os}}' "$image")" = 'amd64 linux'
observer="$GITHUB_WORKSPACE/tools/eidolith_cvd_observe.py"
[[ -f "$observer" && ! -L "$observer" ]]
install -m 444 "$boot" "$s/boot.sh"
install -m 444 "$observer" "$s/proc-observe.py"
# Cuttlefish's official frontend stages framework tooling by updating the
# newly extracted host tree. Expose only an owned working copy, never inputs.
[[ ! -e "$s/host-work" && ! -L "$s/host-work" ]]
available=$(df -PB1 "$s" | awk 'NR==2{print $4}')
required=$(du -sb "$s/host" | awk '{print $1}')
[[ "$available" =~ ^[0-9]+$ && "$required" =~ ^[0-9]+$ ]]
(( available > required + 2147483648 ))
cp -a --reflink=auto "$s/host" "$s/host-work"
sudo -n chown -hR 65534:65534 "$s/host-work"
# Image normalization may create adjacent files before atomically replacing an input.
# The verified extraction remains outside the writable container mount.
[[ ! -e "$s/product-work" && ! -L "$s/product-work" ]]
python3 - "$s/product" <<'PYDISK'
from pathlib import Path
import os, struct, sys
root=Path(sys.argv[1])
copy_bytes=raw_bytes=sparse_count=0
for p in sorted(root.iterdir()):
    if p.is_symlink() or not p.is_file():
        raise SystemExit("unexpected guest input type")
    copy_bytes += p.stat().st_size
    with p.open("rb") as f:
        header=f.read(28)
    if header[:4] != bytes.fromhex("3aff26ed"):
        continue
    magic,major,minor,fh,ch,block,blocks,chunks,crc=struct.unpack("<IHHHHIIII",header)
    size=block*blocks
    if major!=1 or minor!=0 or fh<28 or ch<12 or block%4 or not 0<size<=16*2**30 or not 0<chunks<=1000000:
        raise SystemExit("unqualified Android sparse header")
    raw_bytes += size
    sparse_count += 1
    print(f"EIDOLITH_CVD_SPARSE_INPUT {p.name} expanded_bytes={size}")
s=os.statvfs(root)
available=s.f_bavail*s.f_frsize
if not sparse_count or raw_bytes>24*2**30 or available <= copy_bytes+raw_bytes+2*2**30:
    raise SystemExit(f"EIDOLITH_CVD_PRODUCT_SPACE_NONPASS free={available} copy={copy_bytes} raw={raw_bytes}")
print(f"EIDOLITH_CVD_PRODUCT_SPACE_OK free={available} copy={copy_bytes} raw={raw_bytes}")
PYDISK
cp -a --reflink=auto --sparse=always "$s/product" "$s/product-work"
sudo -n chown -hR 65534:65534 "$s/product-work"
name="eidolith-cvd-boot-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
runtime="$s/runtime-var-tmp"
mkdir -m 700 "$runtime"
cleanup(){
  local rc=$?
  trap - EXIT
  timeout 10s docker rm -f "$name" >/dev/null 2>&1 || true
  if mountpoint -q "$runtime"; then
    if ! sudo -n umount -- "$runtime"; then rc=1; fi
  fi
  return "$rc"
}
trap cleanup EXIT
# Reproduce only the instance-one file layout provisioned by the pinned
# Cuttlefish host-resources service; the real cvd exclusive flock is unchanged.
sudo -n mount -t tmpfs -o mode=1777,nosuid,nodev,size=256m tmpfs "$runtime"
sudo -n install -d -m 0755 -o 0 -g 0 "$runtime/cvd"
sudo -n install -d -m 0755 -o 0 -g 0 "$runtime/cvd/lock"
sudo -n install -m 0666 -o 0 -g 0 /dev/null "$runtime/cvd/lock/local-instance-1.lock"
sudo -n chmod 1777 "$runtime/cvd"

timeout -k 8s 210s docker run --name "$name" --pull=never --rm --network none --cap-drop=ALL \
  --security-opt no-new-privileges --user 65534:65534 --group-add "$gid" \
  --device /dev/kvm:/dev/kvm:rw --read-only --memory 5200m --pids-limit 144 \
  --tmpfs /tmp:rw,nosuid,nodev,size=256m,mode=1777 \
  --tmpfs /run:rw,nosuid,nodev,size=768m,mode=1777 \
  --mount "type=bind,source=$runtime,target=/var/tmp,bind-propagation=rprivate" \
  --mount "type=bind,source=$s/host-work,target=/eid/host" \
  --mount "type=bind,source=$s/product-work,target=/eid/product" \
  --mount "type=bind,source=$s/boot.sh,target=/eid/boot.sh,readonly" \
  --mount "type=bind,source=$s/proc-observe.py,target=/eid/proc-observe.py,readonly" \
  --workdir /tmp --entrypoint /bin/bash "$image" /eid/boot.sh
