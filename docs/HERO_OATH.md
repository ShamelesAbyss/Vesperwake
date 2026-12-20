# Permanent Death in Deep Country

Choose a named Hero at the title screen. From the in-game Worlds menu, pick an empty numbered slot, select Continental and check **Permanent Death**. **Bind one life** confirms the exact Hero. The default stays off, including on Hard. The Classic start screen never binds an oath.

Binding reserves that Hero for this world. Earlier worlds using the same appearance use the original Surveyor on their next visit. Other Heroes keep their assignments. A lethal loss of Hearth Life retires the sworn Hero. Losing Resolve or withdrawing from a hunt has no such effect. **New scout** starts the original Saltglass Surveyor at the ordinary safe landing. The dropped pack is still in the world. Subsequent deaths use **Respawn**. No world or roster row is deleted.

## Save and recovery boundaries

- Rust creates the binding only on a new terrain v2 world. Normal worlds keep their exact HRT1 format. An oath uses HRT2 inside the existing bounded recovery page, with a required OAT1 trailer and a 16-byte Hero UUID distinct from the world UUID. The outer VPC1 format and limits are unchanged. Earlier readers reject HRT2.
- The first authoritative death increments the existing death serial. The same world snapshot holds zero Life, the pack, the world identity and the retirement evidence. The serial stays positive after succession. Attack difficulty and Ascension cannot change this policy.
- The ordered world worker reserves the UUID before publishing the slot. A failed creation releases its pending claim only after the files are confirmed vacant. Reopening Worlds also performs this check. A partially published slot retains the claim for safety.
- A fatal checkpoint commits and verifies the world before mirroring retirement in the local roster. A crash before a durable checkpoint leaves only the previous committed state. A crash after it can leave the roster marked bound until the next writable open repairs it. Succession waits for verification. If either write fails, keep the game open and retry. The world and preferences are separate stores.
- A conflicting Hero/world pair, a missing local oath counterpart on a previously bound world, an older live snapshot for an already retired Hero or a read-only oath session cannot enter play. Ordinary read-only recovery remains available. The app does not promote or overwrite backups to repair an oath. A lost writable primary can therefore leave its oath world unavailable. This is a local device ledger. A rollback of both world files and app data can roll back the evidence.

## Verification

The Rust test `permanent_hero_real_cave_in_and_surveyor_succession` starts Tiny 40101, gathers timber, opens the sand plug, reloads before and after the collapse, checks stale and repeated requests, and continues with the Surveyor. The FFI creation tests cover Easy, Medium and Hard with and without an oath. The Hearth tests cover invalid bindings, truncated trailers and terrain v1 refusal.

The host JVM checks use the application Kotlin sources. `HeroIdentityChecks.kt` covers old profile strings, UUID reconstruction and appearance variants. `HeroWardrobeChecks.kt` uses a temporary directory and an in-memory preferences stand-in with valid slot prefixes. It covers roster selection, interrupted creation, same-world header changes, backup rollback, unrelated Heroes and retirement labels. These checks do not exercise Android disk failures or an installed device.
