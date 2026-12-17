# Genesis draft cleanup

This is a review map, not an Android release or merge approval. No historical
branch heads or evidence were deleted.

- **Already on main by commit ancestry:** #3, #4, #5, #7, #8, #9, #10, #11,
  #12, #13, #14, #17, #18, #19, #20, #21, #22, #23, #25, #26, #33, #34,
  #37, #39.
- **Same development history, one newer review:** #57 and #63 are ancestors
  of `genesis/blueprint-and-fieldwork`. #16 is an ancestor of the still
  distinct Vulkan compute review in #32.
- **Superseded proposals, histories retained:** the active Bell trial (#46),
  quiet HUD (#53/#58), modal time gate (#54/#58), explicit diagnostics copy
  (#56), Windglass (#59), Veiled Ore (#60), and Field Pack/Workshop (#62)
  have maintained counterparts in main or the cumulative branch. The old
  drafts are not required to open those active implementations. Their exact
  proof and historical branches still matter and are not being erased.
- **Keep independent:** #28 preview packaging; #32/#35 separate Vulkan
  experiments; #43 fold posture; #51 Wisps; #55 cave pixel proof;
  #61 production signing gate.
- **#52 safety preserved:** slot, preview, and optional-input smoke scripts
  now verify an exact, pinned emulator serial and a QEMU property before
  any data clear. `python3 tools/verify_smoke_emulator_target.py tools`
  independently exercised all three helpers with mocked ADB: 9 accepted
  and 21 denied cases. No physical or hosted device was contacted.
  The old proposal's branch and evidence remain available.

Do not use an old draft’s green check as evidence for newer app code.
The current cumulative candidate and protected signing pipeline must
independently earn their own native qualification.
