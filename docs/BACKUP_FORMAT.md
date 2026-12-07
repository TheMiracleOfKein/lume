# Lume backup format

A Lume backup is one UTF-8 JSON file (`LUME_backup_<yyyyMMdd_HHmmss>.json`, or `LUME_auto_…` for
scheduled backups). It holds the library and reading state. It never holds downloaded pages,
imported local files, sign-ins or tokens.

This page is the reference for the format and the promise behind it: **every backup an older Lume
made keeps loading in every newer Lume.** The code is `data/backup/BackupRepository.kt`
(`BackupPayload` and the `…Dto` classes). The test `BackupFormatTest` pins the field names and
loads one saved sample file per version from `core/data/src/test/resources/backups/`.

## Compatibility rules

1. **Fields are only added, never renamed, removed or retyped.** Every new field has a default, so
   files without it still load. A list defaults to empty, a number to `0`, a text to `null` or `""`.
2. **`version` goes up by one** when a release adds something a reader should know about. Lume
   doesn't refuse any version. The number says which parts the file can have.
3. **Unknown fields are ignored.** A file from a newer Lume loads in an older one; the older app
   just skips what it doesn't know.
4. **A restore merges, it doesn't wipe.** Rows are written over the existing ones by their key.
   Progress is kept when the phone's copy is newer. Page bookmarks and reading sessions aren't
   added twice when the same file is restored again. The database part runs in one transaction,
   so a broken file changes nothing.
5. **Files up to 64 MB** are read (a 600-title library is a few MB).
6. **A new version comes with a saved sample** `lume-vN.json` in the test resources. The old
   samples are never edited.

## Top level

| Field | Type | Since | Notes |
| --- | --- | --- | --- |
| `version` | int | 1 | Format version, currently **12**. Always written since v0.9.10; files from before that often leave it out, and a missing value reads as the current version. |
| `createdAt` | long | 1 | When the backup was made, in milliseconds since 1970 (UTC). Always written since v0.9.10. |
| `bookmarks` | list | 1 | Titles in the library. |
| `progress` | list | 1 | The "Continue" point of each title. |
| `categories` | list | 1 | Library categories. |
| `sourcePacks` | list | 1 | Installed JSON source packs. |
| `titlePrefs` | list | 1 | Per-title settings. |
| `trackerLinks` | list | 1 | Links between titles and tracker entries. |
| `chapterProgress` | list | 2 | Position inside each started chapter. |
| `pageBookmarks` | list | 2 | Page bookmarks. |
| `chapterRead` | list | 2 | Read marks. |
| `settings` | list | 3 | App settings. |
| `titleSources` | list | 4 | Other sources of a title. |
| `readingSessions` | list | 5 | Reading time for the statistics. |
| `glossaryTerms` | list | 6 | Per-title glossary of chapter translation. |
| `codexEntries` | list | 7 | Saved names of a title (characters, places, terms) with notes and aliases. |
| `chapterDigests` | list | 9 | AI summaries of read chapters (story notes). |
| `codexFacts` | list | 9 | What each chapter showed about a name (story notes). |
| `codexRelations` | list | 9 | Relations between codex names, as the AI saw them up to a chapter. |
| `savedWords` | list | 10 | Words saved from the novel reader's lookup, for learning. |
| `crossModeLinks` | list | 12 | Links between manga titles and their novels, with chapter mapping anchors. |

Every list may be missing or empty. A title is always named by `sourceId` (Lume's source id, for
example `mangadex`) and `titleId` (the source's own id for the title). A chapter adds `chapterId`.
Times are milliseconds since 1970 (UTC). A `?` in the tables below marks a field that may be left
out; the default is shown.

## Lists

**`bookmarks`**: `sourceId`, `titleId`, `titleName`, `coverUrl?` (null), `typeLabel?` (null, e.g.
"Manga"), `createdAt?` (0), `categoryIdsJson?` (`"[]"`, a JSON array of category ids as a string),
`genresJson?` (`"[]"`, a JSON array of genre names as a string; added in v0.9.13 without a version
bump, older files load with no genres and Lume fills them in later).

**`progress`**: `sourceId`, `titleId`, `titleName`, `coverUrl?`, `typeLabel?`, `chapterId`,
`chapterName`, `chapterUrl`, `pageIndex?` (0), `pageCount?` (0), `updatedAt?` (0), `pageOffset?`
(0.0, 0–1 within the page, since version 2).

**`categories`**: `id?` (0), `name`, `sortOrder?` (0), `skipUpdates?` (false: automatic updates leave the category out).
Bookmarks point at categories by `id`.

**`sourcePacks`**: `id`, `json` (the pack as a JSON string), `installedAt?` (0). Packs whose id
matches a built-in source, or isn't a valid pack id, are skipped on restore.

**`titlePrefs`**: `sourceId`, `titleId`, `readerMode?` (null = app default), `readerTheme?`
(null), `gap?` (null), `chapterFilter?` (0), `chapterSortAsc?` (false), `branch?` (null, the
picked translation team), `showDuplicates?` (false), `autoDownload?` (false), `novelFontSize?` (null, text reader size for this title), `novelTheme?`
(null, text reader colours as a theme index), `novelPaged?` (null, text reader paged or scroll).
The three `novel*` fields were added without a version bump; older files leave them null.
Version 6 adds `novelTranslateTo?` (null = off, the language this title's chapters are translated
into on the phone, ISO 639-1 such as `ru`).

**`trackerLinks`**: `sourceId`, `titleId`, `tracker` (e.g. `anilist`, `myanimelist`, `kitsu`),
`remoteId`, `remoteUrl?`, `status?`, `score?`, `lastSync?` (0). Tokens are never included.

**`chapterProgress`**: `sourceId`, `titleId`, `chapterId`, `pageIndex?` (0), `pageOffset?` (0.0),
`pageCount?` (0), `completed?` (false), `pageAspectsJson?` (`"[]"`, page shapes as a JSON array
string), `updatedAt?` (0).

**`pageBookmarks`**: `sourceId`, `titleId`, `chapterId`, `chapterName`, `pageIndex`,
`pageOffset?` (0.0), `pageImageUrl?` (null), `note?` (null), `createdAt?` (0).

**`chapterRead`**: `sourceId`, `titleId`, `chapterId`, `readAt?` (0).

**`settings`**: `key`, `type`, `value`. `type` is one of `bool`, `int`, `long`, `double`, `float`,
`string` or `set`. `value` is always text; a `set` is a JSON array of strings. Unknown types and
values that don't parse are skipped. Private keys (tokens, secrets, passwords, sync settings, the
backup folder, tracker accounts) are never written and are ignored when found. Setting keys can
come and go between versions: a key Lume no longer knows is stored but has no effect.

**`titleSources`**: `sourceId`, `titleId` (the library title), `linkSourceId`, `linkTitleId`,
`linkTitleName`, `coverUrl?`, `state?` (`linked`), `priority?` (0), `addedAt?` (0).

**`readingSessions`**: `sourceId`, `titleId`, `titleName?` (""), `chapterId`, `startedAt`,
`durationMs?` (0), `pagesRead?` (0).

**`glossaryTerms`**: `sourceId`, `titleId`, `source` (the term as written in the original),
`target` (how it must read in the translation), `updatedAt?` (0), `status?` (`confirmed`; or
`suggested`, proposed by AI translation and already used, or `rejected`, not used and never
proposed again), `kind?` (null; a codex kind when AI translation named one). Files before version
8 have only confirmed terms.

**`titlePrefs.translateStyle?`** (null, version 8): the title's style note for AI translation.

**`titlePrefs.skipUpdates?`** (false): automatic library updates leave the title out.

**`titlePrefs.keepAhead?`** (null, added in v1.21.0 without a version bump): how many next
unread chapters stay downloaded for the title (0 = off); null follows the global setting.

**`codexEntries`**: `sourceId`, `titleId`, `name`, `kind?` (`other`; one of `character`, `place`,
`group`, `item`, `term`, `other`), `note?` (null), `aliases?` (`[]`, other spellings of the name),
`createdAt?` (0), `updatedAt?` (0). Version 9 adds `origin?` (`user`; `ai` for a name AI story
notes added, `ignored` for one of those the reader removed, which is hidden and not added again),
`firstChapterId?` (null; the chapter an `ai` entry was first seen in, so a reader before it doesn't
see it), and the AI summary: `summary?`, `summaryOrigin?` and `summaryUpToChapterId?` (all null).
Restoring overwrites the entry of the same name unless the phone's copy is newer. The searchable
chapter text behind story lookup is not backed up: it is rebuilt as chapters are read or downloaded.

**AI story knowledge** (version 9). It costs requests to write again, so it is kept:

- **`chapterDigests`**: `sourceId`, `titleId`, `chapterId`, `lang`, `text`, `model?` (`""`),
  `createdAt?` (0). One per chapter and language; restoring replaces the phone's.
- **`codexFacts`**: `sourceId`, `titleId`, `nameKey` (the name in its normalized form: lower case,
  without honorifics or possessives), `chapterId`, `lang`, `text`, `origin?` (`""`), `createdAt?`
  (0). One per name and chapter; restoring replaces the phone's.
- **`codexRelations`**: `sourceId`, `titleId`, `fromName`, `toName`, `label`, `upToChapterId`,
  `origin?` (`""`; `notes:…` from story notes, `llm:…` from a summary), `createdAt?` (0). Restoring
  adds the ones the phone doesn't have.

**`savedWords`** (version 10): `sourceId`, `titleId`, `word` (lower case; one per word and
title), `lemma?` (the word), `titleName?` (`""`), `chapterId?` (`""`), `sentence?` (`""`, where the
word was met), `translation?` (null), `lang?` (null, the title's language), `createdAt?` (0).
Restoring replaces the phone's copy of the same word.

**`crossModeLinks`** (version 12): `mangaSourceId`, `mangaTitleId`, `mangaTitleName?` (`""`),
`mangaCoverUrl?` (null), `novelSourceId`, `novelTitleId`, `novelTitleName?` (`""`), `novelCoverUrl?`
(null), `anchorsJson?` (`"[]"`, JSON array of `{mangaChapter, novelVolume?, novelChapter}` anchor
pairs), `createdAt?` (0), `updatedAt?` (0). Restoring overwrites the phone's copy unless the phone's
`updatedAt` is newer.

## Example

A small version 7 file:

```json
{
  "version": 7,
  "createdAt": 1762000000000,
  "bookmarks": [
    { "sourceId": "mangadex", "titleId": "t1", "titleName": "First Title", "categoryIdsJson": "[1]" }
  ],
  "categories": [ { "id": 1, "name": "Reading" } ],
  "chapterRead": [ { "sourceId": "mangadex", "titleId": "t1", "chapterId": "c1", "readAt": 1759000000000 } ],
  "settings": [ { "key": "reader_mode", "type": "int", "value": "2" } ]
}
```

## Version history

| Version | Lume | Added |
| --- | --- | --- |
| 1 | first releases | `bookmarks`, `progress`, `categories`, `sourcePacks`, `titlePrefs`, `trackerLinks` |
| 2 | exact resume | `chapterProgress`, `pageBookmarks`, `chapterRead`, `progress.pageOffset` |
| 3 | settings in backups | `settings` |
| 4 | several sources per title | `titleSources` |
| 5 | v0.9.6 | `readingSessions` |
| 6 | v1.7.0 | `glossaryTerms`, `titlePrefs.novelTranslateTo` |
| 7 | v1.8.0 | `codexEntries` |
| 8 | v1.9.0 | `glossaryTerms.status`, `glossaryTerms.kind`, `titlePrefs.translateStyle` |
| 9 | v1.12.0 | `codexEntries.origin`, `firstChapterId` and summary fields, `chapterDigests`, `codexFacts`, `codexRelations` |
| 10 | v1.20.0 | `savedWords` |
| 11 | v1.23.0 | per-title AI opt-in (`titlePrefs.aiEnabled`, …), `chapterDigests.structuredJson`, `codexFacts.prominence`/`chapterOrder`, `codexEntries.pinned`/`displayName`/`importanceScore`/`mentionCount` |
| 12 | v1.24.0 | `crossModeLinks` (manga ↔ novel bridge links and chapter mapping anchors) |

Some optional fields inside the lists (for example `titlePrefs.branch`, `showDuplicates` and
`autoDownload`) came between version bumps. Following rule 1, older files without them load with
the defaults.

## Other backup formats

Lume also reads backups of other apps. It doesn't write them:
- **Mihon / Tachiyomi** (`.tachibk`, gzipped protobuf): titles of sources Lume has, categories,
  tracker links and read chapters (`MihonBackup.kt`).
- **Kotatsu** (`.bk.zip`): favourites and categories (`KotatsuBackup.kt`).

The file type is found from the content, not the name: a zip is Kotatsu, gzip is unpacked first,
and text that starts with `{` is a Lume backup.
