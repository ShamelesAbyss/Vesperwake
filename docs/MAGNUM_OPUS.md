# Magnum Opus · field journal

## 27 December 2026 · The return route

**Live** [Vellum 0.0.42](https://github.com/ShamelesAbyss/Vesperwake/releases/tag/v0.0.42) · **Candidate** [Reliquary 0.0.43, PR 248](https://github.com/ShamelesAbyss/Vesperwake/pull/248) · **Next** [Nightjar](https://github.com/ShamelesAbyss/Vesperwake/tree/astra/magnum-opus-nightjar)

A dark shaft should look different on your way home. In Sporewood, the stone fittings that you passed on the descent turn out to be counterweights. Set two lamps in the chapel below and the winding house can carry you back. The player can stop in midair and step out into a room they missed.

[Compare the eight Sunscar rooflines](horizon/reliquary-crowns.png) · [Journal ink](horizon/reliquary-archive.png) · [The winding house in motion and at rest](horizon/reliquary-winding.png). These plates show the renderer under controlled conditions. They are separate from the Android captures.

The [first Android 15 run](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52176044667/job/161342198879) used native commands to pay both costs on Tiny 142, brake, resume, land at 302,6 and cold-open twice. All 22 manifest entries matched. The first tree passed 36 checks. Main then received the Nightwatch banner and field guide. We retained both in 479de171 and started [fresh Android checks](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52248473457). Protected signing and an in-place Vellum upgrade are still required. No physical Fold or sustained frame-rate result.

## Nightjar · a reason to replant

Moonfir already gives two seeds for the last bundle of logs under a lamp. Let a new living fir call a night bird. Its outstretched crescent wings should teach an aerial move without another permanent button. A second press of Jump will open the glide. Keeping the lantern in place and the new tree healthy will matter long after the player has left the lodge.

The goal is to use the existing grove record and physical lamp, without another inventory token or save format. Test the journey from empty hands on opposite coasts. A held jump must remain a normal jump. Keep grapples, rides, the shaft and trials in control of their own moves. Check remapped controls and compact and wide touch input at the winding house alongside the new artwork.

## 27 December · Both coasts

[PR 248 merged](https://github.com/ShamelesAbyss/Vesperwake/commit/a14cf5b4a2f281c70218b1e14e043e11468f4976) after 36 successful checks. The first emulator had a Pixel Launcher error over Vellum's Heroes menu. The identical baseline passed on a fresh runner. The reviewed tree matched 336 Android 15 and 178 Android 17 evidence files. [Production build](https://github.com/ShamelesAbyss/Vesperwake/actions/runs/52251532792) in progress. Keep Vellum as the public download until the direct signed upgrade passes.

[Nightjar's first flight](horizon.md#the-moonfir-nightjar) is now playable in the development code. The first landing test caught a disagreement between collision and the normal near-ground check. Using the same ground probe cleared the last false flight state. Seeds 21, 29 and 54 cover opposite lamp orientations and an ancient tree. A desktop JNI journey earned the light, planted the fir, glided, reopened midair, steered west and landed. The Android gesture journey still needs a hosted run.

![Native nightjar poses and reduced-motion comparison](horizon/nightjar.png)

Twelve cels fit the existing Vulkan visitor path. Host GCC and MSVC each checked 9,600 draws. Peak use was 190 of 192 quads. The roost's positional call shares the wildlife cooldown. A fresh controller press is required after a resize, remap or lost presentation. The local API 34 input checks passed for D-pad release, mirroring, resize, Jump, Brake, Glide and Fold.

Branch `astra/magnum-opus-nightjar` contains [the glide](https://github.com/ShamelesAbyss/Vesperwake/commit/4b72af1f) and [the native animation](https://github.com/ShamelesAbyss/Vesperwake/commit/48439e94). Rust passed 710 ordinary tests, 15 extended tests and 22 FFI tests. Strict Clippy passed. The ARM64 archive compiled. The next check follows the real Jump button through two paid landmarks in separate slots, switching display sizes at each cold restart. Physical fold behavior remains unmeasured.
