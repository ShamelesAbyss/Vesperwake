# Recovering an interrupted Genesis release

The one-shot publication gate deliberately refuses to overwrite or resume any
existing release record. A run that stops after creating a private draft has
not published a release. Do not delete the draft, replace its assets, move its
tag, make the repository public, or re-run publication merely to clear that
error.

## Recover without changing evidence

1. Check that the repository remains **private**. Keep the release a draft
   while investigating. If the record is already published, stop and assess
   the released bytes before any remediation.
2. From the original **qualified** workflow run, retain the signed artifact,
   signed installed-device runtime and gameplay evidence, the exact prepared
   release notes, and evidence that the standard Android push CI passed on
   exactly the same main commit. Do not substitute a fresh local debug APK.
3. Verify that the direct tag commit, the signed workflow's exact source
   commit, and `SOURCE-COMMIT.txt` all agree. Do not change an existing tag.
4. Download the existing draft into a new empty directory. Require exactly
   seven assets: `Vesperwake-v0.0.1-android.apk`, `APK-QUALIFICATION.json`,
   `SOURCE-COMMIT.txt`, `signed-runtime.json`, `signed-gameplay.png`,
   `signed-restored-slot.png`, and `SHA256SUMS.txt`. Compare the checksum
   file byte-for-byte with the qualified original and run a strict checksum
   check. Recheck the pinned owner certificate and exact APK identity. Compare
   the release title and notes with the qualified originals.
5. If any evidence is absent, unexplained, or mismatched, leave the draft
   alone and report the discrepancy. A matching hash does not replace the
   signed runtime, screenshots, exact-source CI, or authorization gates.
   Only an authorized maintainer with all gates satisfied should promote the
   recovered draft. Verify the published status, exact asset set and complete
   readback again afterward. Do not claim a release passed until readback does.

## Offline publication-gate regression

The release workflow is still tracked separately in private draft PR #61.
The test accepts a local copy of its review-pinned
`tools/publish_official_release.sh`. It uses temporary synthetic files and
mock `gh` and `git`, with no inherited GitHub credentials, real releases, or
actual APK signing:

```sh
python3 tools/test_official_publish_gate.py PATH_TO_PUBLISH_SCRIPT
```

The nine cases cover wrong visibility, existing records, unknown absence,
tag mismatch, interrupted draft download, tampered draft or published bytes,
and the successful existing-tag and newly tagged paths. A failed draft
readback never advances to publication. A failure after promotion is reported
as a readback failure and is not silently undone.

The official signing wrapper also has a credential-free preflight:

```sh
python3 tools/test_official_signing_gate.py PATH_TO_REVIEW_PINNED_SIGNING_SCRIPT
```

It runs the wrapper with a synthetic SDK and an inert file explicitly not a key.
The suite checks repository, ref and trigger inputs, missing credentials, alias and base64
refusals, signer failure, certificate pin and debug identity rejection, Android
version mismatches, checksums, and temporary cleanup. It cannot test owner-key
availability, actual signing, device installation, or GitHub publication.

## Preflight evidence is not a signed release

The offline standard-APK verifier allows the app's private AndroidX startup
provider, or no provider. A document-picker client needs no app-owned file or
documents provider. A different provider, public authority, or URI grant
declaration requires a deliberate policy review; it does not pass by default.
Tests reject an accidentally bundled fixture provider and multiple or
ambiguous provider declarations. Inspection uses the actual SDK manifest dump
and does not exercise the Android system picker.

The standard release variant at source
`586ca852d1b946dbb408fa2bf3b284b2d275657a` built locally as a non-debuggable,
**unsigned** APK with development version `0.1.0-dev`:
`0e2599fc17ee098dba21ac7f31bc120209482492479a7f1ccc014ad5e176bda0`.
A fresh source directory built the same APK byte-for-byte, and SDK 35
verified the private provider declaration in its manifest. This is not an
installable or publishable artifact. The signed APK, approved
exact-source hosted check, install and original gameplay screenshots are
still separate requirements. Local debug build evidence does not satisfy any
owner-signature requirement.

The component verifier also requires the standard MainActivity launcher to
declare only its MAIN/LAUNCHER filter. Its only allowed tooling receiver is the
observed AndroidX profile installer, guarded by Android's `DUMP` permission
and its exact existing actions. Services, aliases, extra activities or
receivers, additional launcher filters, and a missing caller guard are
rejected. The real standard debug, separate preview and unsigned APK
manifests passed this static check. This has not run the app, caller guard,
or any signed publication workflow.

The later unsigned build noted in the [verification ledger](GENESIS_VERIFICATION_LEDGER.md)
also reproduced byte-for-byte in a fresh project directory. All 356 checked
source and build inputs matched the exact private Git tree at
`82fd64955305d3a1a74a589a4f8a2f67f8d398fb` before the rebuild. It used the
same pinned local toolchain, not an independent hosted runner. Its SHA-256 is
`86ed46e395db3c8a7b0409ed5a72d87061138de6dd02f961293882541352c642`.

After the tracked-recipe shortcut and Vitrial Road preset, the standard
unsigned development APK at `293afbb2e5a77f00802a9415de19b79193fc57f8` was
also reproduced byte-for-byte in a fresh source path. Both builds passed
local release lint; the snapshot's 357 relevant source/build inputs matched
the private Git tree. The SHA-256 is
`20a7ee12cfb1835457af82186f6e27315afae2c2971b6120a7a1700f6f662fd9`.
It is still unsigned, standard (no preview package), and has not been
installed or qualified for release.

### Switchback unsigned and compile-only checkpoints

Two clean local builds from the exact 369 matched source/build inputs at
`9a46fccd3e824a3e806726a568cab6e7adbde28e` passed standard release lint.
Their unsigned APKs compared byte-for-byte:

`9c26f0eae690b19c06d9b1252de01ac579e31916b5c3ffe8e98d93993f54a4f7`

SDK 35 readback confirmed the expected standard package, launcher,
version code 1, development version name `0.1.0-dev`, minimum API 26,
target API 35, and four-byte ZIP alignment. Signing verification refused
this APK, as expected for an unsigned development build. The official
`0.0.1` signing workflow would reject this development version name.
The reviewed release tree must include the official version, rebuild
from that exact source, and pass native install and fresh gameplay
capture before publication. Earlier preview footage does not fill that
gate.

Separately, the compile-only fallback was rerun against all 187 Kotlin
source files at `f05975bbb143b23c813dcac11768bbf4b9dbefc7` with the
declared Switchback resource ID mapped in the fallback resource stub.
Pinned Kotlin 2.1.21, JVM 17 and Android API 35 produced core, app, and
instrumentation source modules with all checksum readbacks matching.
This fallback is not Gradle packaging, installation, or runtime evidence.

After grounded Survey arrival, Mosskipper motion, rain shelter and the
unlit camp fallback were integrated, the standard development release
variant at `3c3d2a9500d15947cfa290da81fdb098d9b40360` reproduced from two
fresh local paths. All 376 tracked build inputs matched the exact
private source tree before both builds. Release lint passed in each and
the APKs compared byte-for-byte:

`231eb8179cba8de04be5d8cc02e165ab4d58d83d84c1f06bd41a9243605b6fc0`

The SDK confirmed four-byte alignment, the standard launcher, development
version `0.1.0-dev`, code 1 and the same API 26–35 manifest bounds.
Signature verification rejected it as unsigned. This result does not
satisfy signing, a native installation, or official publication.

### Rebuilding from the exact tracked Android inputs

For a controlled local comparison, obtain the recursive Git tree for one
reviewed commit. Write the JSON result into a file, and take the expected tree
ID independently from that pinned commit. The same private source must be
checked out locally with the tracked file modes preserved. The copy helper
does not fetch, execute code from the manifest, or include untracked files.

```sh
python3 tools/stage_genesis_build_inputs.py TREE.json TREE_SHA SOURCE NEW_COPY_A
python3 tools/stage_genesis_build_inputs.py TREE.json TREE_SHA SOURCE NEW_COPY_B
(cd NEW_COPY_A && gradle --offline :app:lintRelease :app:assembleRelease)
(cd NEW_COPY_B && gradle --offline :app:lintRelease :app:assembleRelease)
cmp NEW_COPY_A/app/build/outputs/apk/release/app-release-unsigned.apk \
    NEW_COPY_B/app/build/outputs/apk/release/app-release-unsigned.apk
```

Run with the pinned Gradle, JDK, SDK and dependencies already available.
The helper checks Git blob identities and modes before creating either copy.
It shows what the Android developer build consumed; it does not qualify
the GitHub workflow, independently authenticate the manifest, use the owner
key, or prove Android installation. Run its local tests with
`(cd tools && python3 -m unittest -v test_stage_genesis_build_inputs)`.

The separated signing draft also requires complete PNG decoding at capture
and assembly. Each fresh screenshot binds its role, hash and dimensions to
the runtime source commit and workflow run. The assembler rejects a stale
run, duplicated or swapped role, or valid-looking file with different
bytes. This is transport integrity, not image attestation; the installed
app checks, exact signer, and actual scene inspection still matter.

The exact material-stack checkpoint `6e8536078e8453505fdbff3c277c8cb50f9039e7`
matched 397 tracked Android build and verifier inputs before each of two
clean builds. Both passed release lint and assembly in separate paths. The
standard development APKs reproduced byte-for-byte:
`b05989b30b70665e75a556b2b0e084aae5adae2977d6b8f87eed73d8d7ef1ec8`.
SDK readback found the expected launcher/package, four-byte alignment, code
1, name `0.1.0-dev`, minimum 26, and target 35. The expected unsigned
signature rejection was observed. This proof remains distinct from any
newer source, Android install, or release qualification.
