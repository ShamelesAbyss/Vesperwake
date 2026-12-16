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
stale-view rejection leaves the entire encoded Sandbox unchanged. The app
still offers the existing single-craft action until quantity controls and
worker admission have their own validation.

Field Pack headings and grouped, non-clickable inventory summaries use
AndroidX accessibility roles on supported versions. Workshop actions expose
a spoken readiness or shortage separately from their labels. Native node
assertions are part of the Field Pack smoke; compiling those assertions
is not a TalkBack or device result.
