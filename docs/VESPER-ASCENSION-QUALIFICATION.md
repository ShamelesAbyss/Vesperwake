# Vesper Ascension qualification

The branch preflight installs a **non-production** certificate build of the standard release APK. It tests native media completion, replay, pause/resume, skip, settings, and movement/save reload on a disposable Android emulator. It verifies the exact master bytes inside the package both before and after signing. A disposable second build has only the movie entry removed; the real launcher must report the expected error and present Enter expedition. Neither test APK is a release asset.

Once the candidate passes Android foundation and launch preflight, run the **Official Android qualification** workflow on the reviewed main commit. Only its protected release environment may access the existing keystore. It also starts from a fresh install of the pinned official v0.0.1 APK, creates and moves in seed 8, upgrades in place, and verifies that the same world and position return under v0.0.2. Publication verifies the production certificate, APK hash, cinematic hash, source revision and exact emulator captures again. A second signing request is not necessary just to retrieve evidence or diagnose a publication-only failure.

These checks are emulator evidence, not physical Pixel 10 Pro Fold, Tensor GPU throughput, power or sustained thermal evidence. Capture those separately without altering the released binary.
