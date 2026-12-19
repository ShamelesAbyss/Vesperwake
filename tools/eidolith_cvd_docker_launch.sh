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
install -m 444 "$boot" "$s/boot.sh"
chmod -R a+rX "$s/host" "$s/product"
name="eidolith-cvd-boot-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
trap 'timeout 10s docker rm -f "$name" >/dev/null 2>&1 || true' EXIT
timeout -k 8s 210s docker run --name "$name" --pull=never --rm --network none --cap-drop=ALL \
  --security-opt no-new-privileges --user 65534:65534 --group-add "$gid" \
  --device /dev/kvm:/dev/kvm:rw --read-only --memory 5200m --pids-limit 144 \
  --tmpfs /tmp:rw,nosuid,nodev,size=256m,mode=1777 \
  --tmpfs /run:rw,nosuid,nodev,size=768m,mode=1777 \
  --tmpfs /var/tmp:rw,nosuid,nodev,size=256m,mode=1777 \
  --mount "type=bind,source=$s/host,target=/eid/host,readonly" \
  --mount "type=bind,source=$s/product,target=/eid/product,readonly" \
  --mount "type=bind,source=$s/boot.sh,target=/eid/boot.sh,readonly" \
  --entrypoint /bin/bash "$image" /eid/boot.sh
