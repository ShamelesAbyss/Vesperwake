# Side-by-side Android debug preview

The optional `-PvesperSidePreview=true` build installs as **Vesperwake Preview** with its own Android application ID, app storage, and launcher label. It is not an update and does not read, move, or replace an existing Vesperwake world. It uses ordinary isolated Android app data and the same source and gameplay tests. It cannot create a release variant.

The preview remains a private debug artifact, not production signing. If different CI identities sign two copies of the Preview itself, they cannot update each other either. No installer should ask players to uninstall a prior package to test this build. The standard main branch package and release gate remain separate.
