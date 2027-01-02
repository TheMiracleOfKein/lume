# Releasing Lume

Releases are signed with one key, so every APK installs over the previous one. Since v0.9.11 a
release is published by the **Release** workflow ([release.yml](../.github/workflows/release.yml))
when its tag is pushed, with the key kept in repository secrets. A release can still be built on
the maintainer's computer. Both paths make the same thing: one APK per build flavor,
`lume-vX.Y.Z-full.apk` (every mode), `lume-vX.Y.Z-manga.apk` (manga only) and
`lume-vX.Y.Z-ranobe.apk` (novels only), each with a
`.sha256` checksum (the `sha256sum` format), on a GitHub release titled `Lume X.Y.Z`, with the
notes from `docs/releases/vX.Y.Z.md`. Obtainium and other installers can check the APK
against the checksum file. The in-app updater downloads the APK of its own flavor; the full APK is
uploaded first, because updaters from before 1.0 take the first APK of a release.

## Before a release

1. `lume.versionCode` +1 and `lume.versionName` in `gradle.properties`.
2. Release notes in `docs/releases/vX.Y.Z.md` (full GitHub changelog) and `docs/releases/notes/vX.Y.Z.json` (short, user-facing localized in-app notes in `"en"` and `"ru"`), plus roadmap marks in [ROADMAP.md](ROADMAP.md).
3. The device check for what changed ([DEVICE_TESTING.md](DEVICE_TESTING.md)).
4. Merge to `main`, then tag the merge commit: `git tag vX.Y.Z <commit> && git push origin vX.Y.Z`.

## Local build

Signing reads `LUME_STORE_FILE`, `LUME_STORE_PASSWORD`, `LUME_KEY_ALIAS` and
`LUME_KEY_PASSWORD` from the user's `~/.gradle/gradle.properties`; the tracker app ids come from
`local.properties` (both stay out of the repository). Without all four signing values the release
build stays unsigned, as on CI.

```bash
./gradlew :app:clean :app:assembleFullRelease :app:assembleMangaRelease :app:assembleRanobeRelease
apksigner verify --print-certs -v app/build/outputs/apk/full/release/app-full-release.apk
apksigner verify --print-certs -v app/build/outputs/apk/manga/release/app-manga-release.apk
apksigner verify --print-certs -v app/build/outputs/apk/ranobe/release/app-ranobe-release.apk
```

The signer must be `CN=Lume App` with SHA-256
`b1594cec70301bfd0f66d73d82e9bdcea6355b8df8d2abe50e1fc022629bd565`.

A release published from a local build attaches the checksum files too, the full APK first:

```bash
for f in full manga ranobe; do
  cp app/build/outputs/apk/$f/release/app-$f-release.apk lume-vX.Y.Z-$f.apk
  sha256sum lume-vX.Y.Z-$f.apk > lume-vX.Y.Z-$f.apk.sha256
done
python3 .github/scripts/prepare_release_notes.py vX.Y.Z release-notes.md
gh release create vX.Y.Z lume-vX.Y.Z-full.apk lume-vX.Y.Z-full.apk.sha256 --title "Lume X.Y.Z" \
  --notes-file release-notes.md --verify-tag --latest
rm -f release-notes.md
gh release upload vX.Y.Z lume-vX.Y.Z-manga.apk lume-vX.Y.Z-manga.apk.sha256 \
  lume-vX.Y.Z-ranobe.apk lume-vX.Y.Z-ranobe.apk.sha256
```

## Lume Translate add-on

The offline translation add-on (`com.lume.translate`, `translate-addon/`) has releases of its
own, made only when it or `core/translate` changes. Lume releases don't carry it (up to v1.10.0
they did). Its releases are never marked as the latest, so Lume's own updater, which reads the
latest release, doesn't see them. Lume finds the add-on through the newest `translate-v*` tag.

1. `lume.translateVersionCode` +1 and `lume.translateVersionName` in `gradle.properties`.
   If the AIDL interface changed incompatibly, also raise `TranslateContract.API_VERSION` and
   release Lume with the matching change.
2. Notes in `docs/releases/translate-vX.Y.Z.md`.
3. Merge to `main`, then tag: `git tag translate-vX.Y.Z <commit> && git push origin translate-vX.Y.Z`.
   The **Translate release** workflow ([translate-release.yml](../.github/workflows/translate-release.yml))
   builds and checks the add-on and publishes `lume-translate-vX.Y.Z.apk` with its `.sha256`,
   titled `Lume Translate X.Y.Z`.

A local build needs the bergamot-translator submodule (`git submodule update --init --recursive`):

```bash
./gradlew :translate-addon:clean :translate-addon:assembleRelease
cp translate-addon/build/outputs/apk/release/translate-addon-release.apk lume-translate-vX.Y.Z.apk
sha256sum lume-translate-vX.Y.Z.apk > lume-translate-vX.Y.Z.apk.sha256
gh release create translate-vX.Y.Z lume-translate-vX.Y.Z.apk lume-translate-vX.Y.Z.apk.sha256 \
  --title "Lume Translate X.Y.Z" --notes-file docs/releases/translate-vX.Y.Z.md --verify-tag --latest=false
```

## Release workflow (optional)

### One-time setup

In the repository: Settings → Secrets and variables → Actions.

| Secret | Value |
| --- | --- |
| `LUME_KEYSTORE_BASE64` | The keystore file as base64 (`base64 -w0 <keystore>`) |
| `LUME_STORE_PASSWORD` | Keystore password |
| `LUME_KEY_ALIAS` | Key alias |
| `LUME_KEY_PASSWORD` | Key password |
| `LUME_ANILIST_CLIENT_ID`, `LUME_ANILIST_CLIENT_SECRET` | AniList app (optional) |
| `LUME_SHIKIMORI_CLIENT_ID`, `LUME_SHIKIMORI_CLIENT_SECRET` | Shikimori app (optional) |
| `LUME_MAL_CLIENT_ID` | MyAnimeList app (optional) |

Without the tracker ids the build works, but the matching sign-ins are off in that APK; the
workflow warns about it.

| Variable | Effect |
| --- | --- |
| `LUME_RELEASE_FROM_CI` | `true`: every pushed `v*` tag starts the Release workflow and every `translate-v*` tag the Translate release one. Unset: only a manual run does. |
| `LUME_CERT_SHA256` | Only if the signing key ever changes: the new certificate's SHA-256. |

### Running it

- **By hand:** Actions → Release → Run workflow, with the tag (it must already be pushed).
- **On every tag:** set `LUME_RELEASE_FROM_CI` to `true`, then pushing the tag is the release.

The workflow:
1. checks the tag (`vX.Y.Z`), the secrets, and that `versionName` matches the tag;
2. builds `:app:assembleFullRelease`, `:app:assembleMangaRelease` and `:app:assembleRanobeRelease`
   with the key from the secrets, then deletes the keystore file;
3. checks the signature and certificate, the version and the baseline profile of every APK;
4. keeps the APKs and their `.sha256` files as a workflow artifact;
5. prepares the release notes (validating `docs/releases/notes/$TAG.json` if present and rewriting relative `checks/` links to full tag URLs), creates the GitHub release with the full APK and the notes, then adds the manga and ranobe APKs, **only if
   the tag has no release yet**. An existing release (for example one published from the local build) is never changed.

A manual run for an older tag marks that release as the latest; edit the releases afterwards if
that isn't wanted.

### Keeping the key safe

- The keystore and passwords exist only in the secrets and, during a run, in the runner's
  temporary folder. GitHub hides secret values in logs.
- Workflows from forks get no secrets, so a pull request can't sign anything.
- Keep the offline copy of the keystore: a lost key means users must uninstall to update.
