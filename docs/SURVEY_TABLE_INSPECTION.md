# Survey Table: inspect an observed column

A retained 48- or 96-column contour frame and its inspector share horizontal
geometry, drawing eligibility, and the same actual transect records. The
caller uses a common progressive sample frame for both. Out-of-bounds taps,
missing columns, insufficient sizes, cancellation, extra pointers, and a
drag away and back do not change selection. Nothing is interpolated.

The independent inspector exposes the exact world X, sampled surface row,
belt and shallow/deep scores in visible and spoken text. Zero differs from
Not sampled. Left/Right, Home/End and native Previous/Next buttons can
move among observed columns without requiring fine touch. Only selection
changes cause new status text after initial binding.

Host checks cover exact sample selection for 864 columns over six world
sizes, sparse and malformed frames, distinct zero and missing values,
touch geometry and navigation. The native offscreen layout and node
smoke compile; device execution is still required. This developer preview
does not change live navigation, world generation, inventory or saves.
