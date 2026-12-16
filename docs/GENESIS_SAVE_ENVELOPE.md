# Portable one-world envelope prototype

This core codec is a prerequisite for a possible user-driven transfer. It does not add Android import/export, change an existing save, or make differently signed apps share data.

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
