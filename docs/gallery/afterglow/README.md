# Afterglow · field photography

The [seven frames in the archived gallery](../../../PASTERN_README.md#gallery) are unmodified PNGs from [River gameplay and display regression · run 50919897909](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/50919897909). Each came from an Android 15 x86_64 emulator running the game. These are automation captures from **River QA 30046**. They do not measure physical phone performance.

The [tested merge](https://github.com/ShamelesAbyss/Vesperwake/commit/2e2acc362115e7c35b39b4dea70d18644054c5be) and [Afterglow source](https://github.com/ShamelesAbyss/Vesperwake/tree/a1cd009f5140c5db9938e389851ad507b0ccb097) share Git tree `d8f8c3a256afee0f018ae90609dc8e0e82b06fbc`. To reproduce the selection, open the matching `river-journey-*` artifact, check its `source.txt`, run `sha256sum -c captures.sha256` from the extracted directory and look under `files/journey/`. Actions artifacts expire. The checked-in frames keep the original bytes.

| Frame | Journey | Original filename |
| --- | --- | --- |
| [lanternfen](lanternfen.png) | classic | `1797894260458-fenwalk-lanternfen.png` |
| [steppe](steppe.png) | classic | `1797894260458-fenwalk-steppe.png` |
| [home](home.png) | lodge | `1797894143418-camp-home.png` |
| [spill](spill.png) | pool | `1797894132989-spill-runoff.png` |
| [shore](shore.png) | aurora | `coast-122-1797894360206-shore.png` |
| [supper](supper.png) | supper | `fish-1797894332456-caught-supper.png` |
| [bells](bells.png) | bells | `bell-1797894152611-upper.png` |

## Verify these copies

Run `sha256sum -c SHA256SUMS.txt` from this directory.

## Artwork

[Moonrise](moonrise.svg) and [Tide](tide.svg) are original vector illustrations for the README. The wordmark uses outlined Cormorant Garamond Bold by Christian Thalmann. The animation uses self-contained SVG paths, gradients and timing. The title and horizon remain visible in static viewers. These illustrations are separate from gameplay.
