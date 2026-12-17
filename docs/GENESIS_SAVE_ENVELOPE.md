# Portable one-world envelope prototype

The core codec and local slot transaction are prerequisites for a possible user-driven transfer. They do not add Android import/export, change an existing save, or make differently signed apps share data.

Envelope version 1 is exactly 41 bytes of big-endian header followed by one verbatim supported Sandbox save:

| Byte range | Meaning |
| --- | --- |
| 0–3 | ASCII `VWSE` |
| 4 | Envelope version `1` |
| 5–8 | Exact payload length |
| 9–40 | SHA-256 of the payload |
| 41 onward | Original save bytes, exactly the specified length |

The full envelope is at most 73,843 bytes. No padding, paths, device IDs or transfer origin are stored. The codec checks bounds and checksum and then runs the actual Sandbox decoder. A checksum is not encryption, authentication or proof of where the save came from. The codec preserves valid v1–v3 payloads byte-for-byte instead of re-encoding them.

A future document flow must read at most the bound plus one byte, require explicit approval before publication, refuse any occupied or staged destination, leave the active slot and the source untouched, and verify the committed copy. It must guard against canceled or stale document results and disclose normal lifecycle effects before opening the picker. No player-facing migration is supported until that real application flow is tested.

The core transaction accepts a verified envelope only for a vacant nonlegacy slot. It uses exclusive file creation and compares the original raw bytes after writing. Cancellation before publication leaves the vacant slot untouched. Cancellation after primary readback leaves both files as interrupted evidence, and the slot reopens read-only. The returned result carries only status, slot state and seed; it cannot activate a world. These are host-tested outcomes, not an Android or power-loss guarantee.

The core can also prepare a read-only export snapshot from a committed primary or valid backup and requires a fresh read matching the same slot, seed, origin and SHA-256 before returning the envelope. Pending-only saves are never treated as committed. The bounded stream reader caps reads at the envelope limit plus one byte, honors cooperative cancellation at read boundaries and does not own the stream. It cannot interrupt an operating-system provider blocked inside a read; that cancellation responsibility belongs to the future Android document flow. See the [native acceptance matrix](GENESIS_TRANSFER_QUALIFICATION.md).

The host integration regression runs a donor and recipient in separate disposable directories. It harvests real Moss, preserves the exact original v2 bytes through a fragmented input stream, rejects an oversized input before admission, imports the verified save into an unused slot, and matches 720 subsequent simulated ticks. This verifies the local backend end to end, not an Android document picker or transfer between app signatures.
