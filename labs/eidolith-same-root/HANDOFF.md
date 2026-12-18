# Guarded same-root compositor candidate, host only

Strictly isolated diagnostic: no production source or released APK, no Android
run or remote action. Input is the unmodified approved compact bitmap fixture
referenced by APPROVED-SOURCE-PIN.txt. Keep prior calibrated 974x654 pose,
only four immutable HardwareBuffer allocations at most (10,191,936 logical
bytes), 1 background + 2 one-shot terrain slots + 1 foreground. Only terrain0
is submitted to composition. No writer after initial checked producer work;
no release, reuse, recycling, or consumer fence experiment. A failed recorder
or eventual process exit is not a proof that the consumer released anything.

After exact HOME and onDraw readiness, the same pinned pose and sticky scope
are checked before every allocation, before each enqueue and after each
producer fence. The Android lifecycle may change between worker checkpoints;
a producer operation already issued is quarantined, never relabeled/retried
or submitted after a revoked gate. Kotlin waits for producer fence off UI.
Scene requires exact full A0/B/without-actor/without-background/restored/A1
display pixels and independent Window PixelCopy root black during B, then
full accepted A1 underlay before conceal. No raw image is stored or emitted.
Previous panel root failure is not assumed fixed. Public API capability,
geometry, fence or comparison uncertainty remains a reported nonpass.

Trusted sole entry: on a future authorized disposable API35 x86_64 ranchu,
install the exact isolated fixture (this stage does not build or install);
use tools/run_exact_same_root.py from this sealed source. It recognizes one
explicit emulator serial, Android user0, fixed package/runner, exact pinned
parser bytes and two fresh matching resolved/awake/focused snapshots. It
re-resolves HOME every sample and refuses changed/duplicate-ambiguous source
material; raw temporary material stays in bounded memory. No input injection,
system configuration, unlock, or dismissal. One fixed instrumentation
invocation, no CLI evidence boolean, no retry. This is trusted-host fixture
execution control, not cryptographic Android attestation: directly invoking
instrumentation out of band is not qualifying evidence, even with a PASS
marker. Only combined exact host HOME_READY and result-code-concordant marker
from this runner qualify a future isolated synthetic result. No stock
implementation, production cutover, performance or physical device inference.

Kotlin SDK -Werror, pinned parser host tests, fake transport negative/sequence
tests, frozen-root lifecycle and scene-phase host proofs were run locally.

Hosted assembly is staged locally only. Curated base a28aecd exact immutable
tree, one new branch restricted by repository/ref/event and workflow path,
SHA-256 allowlist, independent Gradle 8.11.1 / Android SDK 35 project. Fixed
read-only GitHub token only for artifact downloads at exact existing IDs
17212022823 and 17210007523; stage compact inputs only with the original
pinned approved painters and PNGs; no raw screenshots, executable capsules,
generated binary fixtures or uploaded outputs. One boot/one instrumentation,
no actions retry, device phone, forced focus, portrait/rotation override,
config edits inside guest, or input injection. Package verifier rejects
all launcher filters, services, permissions, extra activities, native libs
and unexpected APK assets. No signing secrets, release infrastructure,
private owner corpus or game packages are touched.
