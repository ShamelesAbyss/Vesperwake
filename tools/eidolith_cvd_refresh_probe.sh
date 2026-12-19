#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail
umask 077
[[ -f /.dockerenv && "$(id -u)" = 65534 && "$(ls -1 /sys/class/net)" = lo ]]
grep -Eq '^CapEff:[[:space:]]+0+$' /proc/self/status
grep -Eq '^NoNewPrivs:[[:space:]]+1$' /proc/self/status
grep -Eq '^Seccomp:[[:space:]]+2$' /proc/self/status
for p in /dev/kvm /dev/vhost-vsock /dev/net/tun /dev/dri /var/run/docker.sock /eid/product; do
  [[ ! -e "$p" ]]
done
helper=/usr/lib/cuttlefish-common/bin/cvd_refresh_groups
[[ "$(realpath -e "$helper")" = "$helper" ]]
printf '%s  %s\n' 57e6d17fd502507e3da113fc73c8ffdee7a4f7029a379d0dff3a422ea93f9049 "$helper" | sha256sum --strict -c -
s=$(mktemp -d /tmp/cvd-refresh-probe.XXXXXX)
cd "$s"
ulimit -c 0
ulimit -f 1024
# The source-documented groups example only; never a guest launcher.
timeout -k 2s 4s /usr/bin/groups >"$s/direct" 2>"$s/direct.err"
if timeout -k 2s 4s "$helper" /usr/bin/groups groups >"$s/wrapped" 2>"$s/wrapped.err"; then rc=0; else rc=$?; fi
case "$rc" in
  0) if cmp -s "$s/direct" "$s/wrapped"; then result=exec-same-groups; else result=exec-different-groups; fi ;;
  124|137) result=timeout-or-killed ;;
  1) if grep -Fxq 'initgroups failed: Operation not permitted' "$s/wrapped.err"; then
       result=initgroups-permission-refused
     else
       result=normal-failure-unspecified
     fi ;;
  134) result=abort ;;
  *) result=unexpected-status ;;
esac
printf 'EIDOLITH_CVD_REFRESH_PROBE status=%s result=%s guest_boot_attempted=false app_installed=false\n' "$rc" "$result"
# This is a compatibility classification, not a VM or EIDOLITH gate.
[[ "$result" == initgroups-permission-refused || "$result" == exec-same-groups ]]
