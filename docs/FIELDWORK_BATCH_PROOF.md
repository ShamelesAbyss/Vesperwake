# Fieldwork: exact-quantity Workshop batches

The Workshop's read-only stock projection and the authoritative Sandbox share
the same capacity rules. The worker-facing primitive accepts the exact
quantity or changes nothing. It never clamps a stale request silently.
No JNI, allocation per item, save fields, version bumps, inventory slots,
material grants, or terrain edits are introduced.

For each ingredient, an accepted batch must have the original input before
each craft and stay within the stock cap after it. A net-decreasing stock
limits the last possible craft, a net-increasing stock limits headroom, and
a zero-net stock only requires the starting ingredient. In Kindle Lumen the
existing one-Lumen prerequisite is reusable and each craft adds one net Lumen.
Press Stone has no such catalyst. Mossbound Pick remains one-time.

Tests compare 8,750 cases to a literal sequential recipe oracle and verify a
stale-view rejection leaves the entire encoded Sandbox unchanged. The native Workshop preserves the one-craft action and adds bounded quantity
controls when useful, including Set max, which never submits a craft.
The current dialog can submit to only its own Field's bounded queue. The
worker rechecks exact quantity under the live menu and lifecycle gate.
Kindle's text separates gross output from net stock gain.

Field Pack headings and grouped, non-clickable inventory summaries use
AndroidX accessibility roles on supported versions. Workshop actions expose
a spoken readiness or shortage separately from their labels. Native node
assertions are part of the Field Pack smoke; compiling those assertions
is not a TalkBack or device result.

The earned seed-8 check follows five legal aimed extractions, rejects an
oversubscribed order without changing bytes, crafts exactly two Stone, and
restores those counts with an unchanged terrain edit ledger. The parallel
Android probe requires an actual Set max and Craft ×2 tap sequence before
checking live counts and the save. It compiles but has not run on a device.

## First Lumen is earned, not bootstrapped by Kindle

A separate bounded fixture uses only the starter pick and the real ToolRay.
Seeds 0, 8 and 9 produced natural Lumen after six aimed digs; seed -19
after ten. Six other controlled seeds had no Lumen in the sampled starting
column and stopped at the configured bound. All ten replayed identically.
Static ore and physically legal mining are separate observations. This is
not a claim about overall ore rates, every world, or a safe return route.

## First Hearth

Accepted crafts use an original 0.36-second synthesized stone-and-overtone cue.
It uses the existing opt-in sound, volume and focus handling. Rejected
orders do not play it. The host PCM fixture verifies byte-level determinism,
relative spectral gesture, six distinct cues, peak headroom and silent edges.
Android playback routing compiled but no speaker, focus or audio-device
measurements were made.
