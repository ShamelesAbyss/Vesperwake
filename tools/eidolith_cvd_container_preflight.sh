#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ "${EIDOLITH_EPHEMERAL_HOSTED_PROBE:-}" == 1 && "${GITHUB_ACTIONS:-}" == true ]]
image='us-docker.pkg.dev/android-cuttlefish-artifacts/cuttlefish-orchestration/cuttlefish-orchestration@sha256:ad68e3fe332d410ed5ee94ebe6f7e98bef3d72bd87cb27c629c4d9c72dcd9f44'
[[ -c /dev/kvm ]]
test "$(docker image inspect --format '{{.Architecture}} {{.Os}}' "$image")" = 'amd64 linux'
gid="$(stat -c %g /dev/kvm)"
[[ "$gid" =~ ^[0-9]+$ && "$gid" != 0 ]]
[[ "${GITHUB_RUN_ID:-}" =~ ^[0-9]+$ && "${GITHUB_RUN_ATTEMPT:-}" =~ ^[0-9]+$ ]]
name="eidolith-cvd-preflight-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
trap 'timeout 8s docker rm -f "$name" >/dev/null 2>&1 || true' EXIT
timeout -k 5s 25s docker run --name "$name" --pull=never --rm --network none --cap-drop=ALL \
  --security-opt no-new-privileges --user 65534:65534 --group-add "$gid" \
  --device /dev/kvm:/dev/kvm:rw --read-only --memory 512m --pids-limit 32 \
  --tmpfs /tmp:rw,nosuid,nodev,size=32m,mode=1777 \
  --tmpfs /var/tmp:rw,nosuid,nodev,size=32m,mode=1777 --entrypoint /bin/sh "$image" -ec '
  test -f /.dockerenv
  test "$(id -u)" = 65534
  grep -Eq "^CapEff:[[:space:]]+0000000000000000$" /proc/self/status
  test "$(ls -1 /sys/class/net)" = lo
  test ! -e /dev/vhost-vsock
  test ! -e /dev/net/tun
  test ! -S /var/run/docker.sock
  v=$(command -v cvd)
  printf "%s  %s\n" f2be3785cc3de8f57d26e1d7ab20c7421446a57fdea5cffbd3fea15a462da6e7 "$v" | sha256sum --strict -c -
  python3 -c "import fcntl,os; f=os.open(\"/dev/kvm\",os.O_RDWR|os.O_CLOEXEC); assert fcntl.ioctl(f,0xae00,0)==12; os.close(f)"
  echo EIDOLITH_CVD_CONTAINER_KVM_API_12_VERIFIED
  "$v" version
  echo EIDOLITH_CVD_CONTAINER_KVM_PREFLIGHT_PASSED_NO_GUEST
'
