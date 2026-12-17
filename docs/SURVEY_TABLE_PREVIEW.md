# The Survey Table · developer sketch

**Choose the reach. Set the seed. Read the signal.** A Vesperwake world-selection proposal for the offline blueprint, not the current save selector or a working journey into finite new worlds.

## One entry, three deliberate choices

1. **Reach.** Six native radio rows, always ordered Tiny → Small → Medium → Large → Huge → Titanic. Put the selected row through to the preview supplier by actual profile ID; never reconstruct dimensions from the visible name. Display `width × height tiles` from the catalog as listed below. Behind each row draw that seed's thin sampled horizon over a faint vertical range mark, not a decorative icon that can contradict the seed. The small horizon strips use each option's own viewport and are deliberately **not to scale**; the printed tile counts are the comparison. Give the full, fixed-height specimen above the rows a separate toggle for actual scale or fit-to-panel.
2. **Seed.** Use a native text field labeled **Case-sensitive seed**. Preserve case, submit the exact accepted value through the existing parser, disable autocorrect/automatic capitalization in this field, and do not silently lower-case, normalize, or trim just for presentation. Show existing validation rather than guessing at accepted alphabet, byte count, or numeric parsing. Example UI text: “Dusk and dusk are different seed inputs.” Replay metadata displays the exact seed, generator version, profile ID and anomaly ID together. A copied identifier has no private metadata.
3. **Anomaly signal.** Keep three inspectable radio choices (None, Glassblight, Hushwell) with short text describing the actual anomaly. Each has both a shape key and written interpretation. Keep them visible in grayscale and accessible even if the user doesn't enter the visual specimen. Do not reuse the same shape for a biome, collectible, hazard, and research preview flag. A signal is a sampled 0–100 potential, never a prediction of damage, actual spread, ore presence, or playable effects.

Large type compact layout: scroll native rows; accessible order is selection → exact dimensions → short name and meaning of signal → next action. Pin only **Preview survey** (and Cancel) below the scrolling content; never place the size transport in a three-column art gallery that clips on 200% font. A world confirm/start action is not offered in this draft. Focus remains on the selected option when the preview changes. Optional raw text legend reads the same semantic values as the drawing.

| Reach | Exact footprint (tiles) |
|---|---:|
| Tiny | 512 × 192 |
| Small | 1,024 × 256 |
| Medium | 2,048 × 320 |
| Large | 4,096 × 416 |
| Huge | 8,192 × 544 |
| Titanic | 16,384 × 640 |

Source of catalog and signals: checkpoint `a1c9c46c6c9af96cebfb80c5eb7dbf53de6cc27b` (`LivingWorldDescriptor.kt`, `RegionAnomalies.kt`), relayed by integration lead. Bind labels to repository enums in implementation.

## Visual language

Use obsidian ground and a two-tone violet frame. Render sampled terrain with one muted solid contour and a simple undercut fill, so the two anomaly shapes remain the strongest marks. Where a classification doesn't exist in the provided sample, display no mark; don't place pretty fallback clouds over missing data. Encode location in the specimen only at public preview resolution—not a detailed underground ore map.

- **Glassblight · Shallow crust potential**: three broken ivory facets along the shallow strip only. Marker label example “Shallow crust potential: 34 / 100.” Do not draw a solid new crust or imply terrain transformation: the scalar is the signal, not material already present.
- **Hushwell · Deep attenuation potential**: nested open rings stepping deeper in the inset, with interrupted marks to communicate damping independent of pale-violet ink. Marker label example “Deep attenuation potential: 67 / 100.” This is not measured acoustic loss, weather, muffled device audio, or actual propagation. The fixed top and bottom density are illustrative until driven by real depth samples.
- **None**: plain profile, label “Anomaly signal off.” Distinguish a true zero reading (“0 / 100”) from None (off) and a missing sample (“Not sampled”). Do not imply “safe from all threats.” The numerical examples above illustrate labels only, not archived values.

## Evidence fences and checks

- Caption in every mode: **World blueprint preview · not a playable world**. If the displayed sampler currently offers only dry-run terrain and labels, keep anomaly verbs predictive (“marks”) rather than mechanics claims (“spreads,” “harms”) until simulated and verified.
- A 16,384 × 640 logical footprint is **not** a request to allocate or draw that many tiles. Use an existing bounded sampled-column model per visible specimen, cache on descriptor change, and give missing data an explicit state. Tile count is not advice about RAM, loading time, thermals, or Tensor throughput. Do not represent export size or row width as a physical device benchmark.
- Check that catalog order has six IDs with exact dimensional labels; re-render same seed/config twice identically; compare the case-sensitive parser inputs for `Dusk` and `dusk` with no frontend normalization; reject or visibly report invalid seeds using the same validator. Test both anomaly legend entries in a grayscale screenshot and accessible tree. Changing scope or seed never rewrites a legacy save. Preserve existing slot selector behavior.
