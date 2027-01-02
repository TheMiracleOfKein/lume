# Release notes

One file per version: `vX.Y.Z.md` for Lume and `translate-vX.Y.Z.md` for the Lume Translate add-on. The full technical changelog is published on the [GitHub releases](https://github.com/TheMiracleOfKein/lume/releases) page (with relative `checks/` links rewritten to full tag URLs by the release workflow).

- [notes/](notes/): short, user-facing localized in-app patch notes (`vX.Y.Z.json`, keyed by BCP-47 tag such as `"en"` and `"ru"`). Shown in Lume's update dialog matching the app language, falling back to `"en"` and then to the GitHub release body. Omit internal class/library names and test details; for purely technical releases, summarize the user-visible effect (e.g. stability and under-the-hood improvements).
- [checks/](checks/): the pre-release device check report of a version (`vX.Y.Z-check.md`): what changed, what was checked on the emulator, what passed and what wasn't checked.
- [ROADMAP_ARCHIVE.md](ROADMAP_ARCHIVE.md): the detailed roadmap up to v1.13.0, frozen. The current plans are in [ROADMAP.md](../ROADMAP.md).
