# Reading novels (Ranobe mode)

Lume reads light novels, web novels and books in the same app as manga, with the same library, history, downloads, sync, backups and trackers. The **full** and **ranobe** builds have it; the manga build doesn't.

What you get in Ranobe mode:

- **Sources**: RanobeLib (Russian); Royal Road and Scribble Hub (English originals); NovelFull and NOVGO (Chinese, Korean and Japanese novels translated into English, light novels included); and your own EPUB, FB2/FB2.ZIP and TXT files.
- **A text reader** that scrolls or turns pages, with your choice of font, size, spacing, margins and theme.
- **Read aloud** with any text-to-speech engine on the phone, screen off included.
- **Translation** of chapters (English ↔ Russian): Google, DeepL, an AI service with your key, or offline on the phone. See [Translation and AI](translation-and-ai.md).
- **Name lookup and codex**: long-press a name to see who it is, without spoilers.
- **Saved words**: the lookup translates the pressed word; save it with its sentence and export the list for Anki.
- **"Previously…"**: a recap of where you stopped when you come back after a break.
- **Manga ↔ novel bridge** (full build): link a novel to its manga adaptation with chapter mapping anchors, and switch modes straight to the right chapter in one tap.
- **Trackers**: novel lists on AniList, MyAnimeList and Shikimori.

## Switching mode

Press and hold the logo in the bottom bar (or the side rail), or open the main menu and tap **Mode**, then choose **Ranobe**. Lume then shows novels instead of comics. Choose **Manga** to go back. Your library, history and progress for both modes are kept. The ranobe build starts in Ranobe mode and has no switcher.

## RanobeLib

RanobeLib is a source in Ranobe mode, like MangaLib in Manga mode: Catalog, search, the site's genres, tags and other filters, title details and chapters with their translation teams. Ranobe, light novels and web novels all open in the text reader, with the chapter's pictures.

- **Sign in** under Sources (the key icon on the RanobeLib row) to read chapters that need an account. **⋮ → Import bookmarks** then brings your RanobeLib bookmarks into the Ranobe library, folders as categories, as it does for MangaLib.
- Paid early-access chapters aren't listed until they open for everyone.
- When a chapter has several translation teams, the reader shows the team's name under the chapter name. Tap it to switch to another team's translation; the next chapters follow that team.
- RanobeLib links opened from the browser or shared to Lume open the title.

## Royal Road and Scribble Hub

Two English sources for original web fiction, in Ranobe mode: Catalog (popular and latest), search, title details and the chapter list, read in the text reader and downloadable like RanobeLib chapters.

- Both sites sometimes show a Cloudflare check. Lume opens it in its browser; once it passes, the source loads (see [Cloudflare or DDoS-Guard checks](troubleshooting.md#cloudflare-or-ddos-guard-checks)).
- Royal Road chapters you have to pay for (early access through the author's Patreon) aren't listed.
- Author's notes before or after a chapter aren't shown, only the story.
- Links to a title or a chapter, opened from the browser or shared to Lume, open the title.
- **Filters**: Royal Road has sort order, status, type (original or fan fiction), and genres, content warnings and tags to include or exclude. Scribble Hub has sort order, status, and genres and tags to include or exclude, matching any or all of them.

## NovelFull and NOVGO

Two English sources for translated novels: Chinese, Korean and Japanese web novels and light novels (for example Overlord, Classroom of the Elite, Lord of the Mysteries). Catalog (popular and latest), search, title details and the whole chapter list, read in the text reader and downloadable.

- **Filters**: a list (popular, latest updates, trending or completed) and a genre. The sites search by title only, so a search ignores the filters, and a genre ignores the list choice.
- Light novels are often split by volume, with chapter titles such as "Book 2: Chapter 3: part 1". Lume keeps the site's titles and numbers chapters in reading order.
- Links to a title or a chapter, opened from the browser or shared to Lume, open the title.

## Downloading chapters

Novel chapters download like manga chapters: from the chapter list (select chapters, or **Download next N / all unread**), with **Download new chapters** for titles with the bell, and with **Delete after reading**. A chapter is saved as its text with its pictures, in the download storage you chose; the Downloads screen marks it **Text**. The reader opens a downloaded chapter without the internet. If a picture can't be downloaded, the text is still saved and the picture loads from the site when you're online.

Downloaded novel chapters can be sent to a nearby phone like manga chapters, with their pictures. The other phone needs Lume 1.3.0 or later, full or ranobe build. An older version or the manga build receives only the manga chapters, and the ranobe build only the novel ones.

Downloaded novel chapters (and chapters of imported local books) can also be exported as an **EPUB 3** file from the title screen (**Export to EPUB**), the chapter list's Download or AI menus, or chapter multi-select (**Export selected to EPUB…**). You can choose whether to use saved AI translations, embed downloaded illustrations and include the cover, then save the file or share it.

## Importing books

- **Settings → Library and updates → Import books…** opens the file picker. Pick one or more `.epub`, `.fb2`, `.fb2.zip` or `.txt` files; each becomes a book. You see how many were imported, or **Nothing to import** if no file could be used. Picking the same file again doesn't copy it twice.
- **Import a folder from the device** and **watched folders** also copy `.epub`, `.fb2`, `.fb2.zip` and `.txt` files found in the folder or a few levels below it. A text file lying beside comic pages or comic archives is treated as a note, not a book, and `.fb2.zip` files are recognised as books rather than comic archives.
- **Open local titles** shows the books.

EPUB 2 and EPUB 3 are read, with the cover and the chapter names from the book. FictionBook 2 (`.fb2` and `.fb2.zip`) reads metadata, covers, inline illustrations, nested part/chapter sections, epigraphs, poems, footnotes, and legacy encodings such as `windows-1251`. For a TXT file Lume guesses the text encoding (UTF-8, windows-1251 and others) and splits it into chapters at heading lines such as "Chapter 12", "Глава 12" or "Prologue". A file with no such headings is cut into parts of about the same length, named "Part 1", "Part 2" and so on.

## The reader

The text scrolls vertically, or turns page by page (see below).

- Tap the middle to show or hide the bars.
- Tap the top or bottom of the screen to scroll up or down by about a screen.
- **Swipe up or down along the left edge** to make the screen brighter or dimmer. The level shows while you swipe and is kept for the next time. A tap on the edge still works as before.
- With **Volume keys turn pages** on, volume down goes forward and volume up goes back.
- The next chapter follows right after the end of the current one.
- The bottom bar has the chapter list, **Read aloud** (headphones), **auto-scroll** (▶, in scroll mode) and the reader settings. Auto-scroll moves the text at a steady speed. Tap the middle or drag the text to stop it.
- While the bars are hidden, a small **status line** under the text shows the time, book position, chapter progress, estimated reading time left (`~X min`) and the battery. The bottom bar shows the same chapter progress, reading time and book progress.
- The top bar has translate, **Title AI settings** (sparkle), **Glossary & Codex** (book icon), **"Previously…"** (⟲, when AI recap is enabled), and a **⋮** menu with **Saved words**, **Illustrations** (when the loaded chapters include pictures) and **Text cleanup**. Tap the title to open the title page.
- **Illustrations**: tap any inline picture (in scroll or page mode) to open a fullscreen viewer with pinch-to-zoom, double-tap zoom and swiping between illustrations; **⋮ → Illustrations** shows a thumbnail gallery.
- **Text cleanup**: **⋮ → Text cleanup** lets you add one-tap cleanup rules (dashes & ellipsis, extra spaces, site watermarks) or custom global / per-title plain or regex find-and-replace rules applied live while reading.

The settings panel has **Quick presets** (**Day**, **Night**, **Bedtime** — one-tap combinations of theme, brightness, extra dim and warm filter), **Text size**, **Line spacing**, **Side margins**, **Paragraph spacing**, **Font** (**Serif**, **Sans-serif**, **Monospace**, **System**, or **Import font (.ttf / .otf)**), **Justify text** (long words are hyphenated so lines don't get wide gaps), **Paragraph indent** (off, 1 or 2 em) and **Reader theme** (**App**, **Light**, **Sepia**, **Dark**, **Black**). **Page by page** turns the text into pages: swipe sideways, or tap the right or left edge, to turn them; a paragraph goes on over the next page, and each chapter starts on a new one. Changes show at once.

- **Chapter title in the text**: turn it off to hide the chapter number and title above the text. A title the chapter's own text starts with is hidden as well. The top bar still shows it.
- **Auto-scroll speed**: from 1 (slow) to 10.
- *Controls*: **Brightness on the left edge**, **Volume keys turn pages** and **Status line**. Once you set your own brightness, **Use system brightness** goes back to the phone's level.
- **Tap edges to scroll or turn pages**: in scroll mode, a tap on the top or bottom third scrolls by about a screen; in **Page by page** mode, the left or right third turns the page. The middle shows or hides the bars. With it off, every tap shows or hides the bars (dragging or swiping still scrolls or turns pages).
- **Keep screen on** (on by default): the screen doesn't dim or lock while a chapter is open.
- **Screen orientation**: **Auto**, **Portrait** or **Landscape** while reading. Lume goes back to automatic when you leave the reader.
- **Extra dim**: darkens the text and the background for night reading, up to 80%.
- **Warm filter**: tints the reader warm, with less blue light, for night reading.

- **Save for this title** keeps text size, theme and page mode for this novel only. Font, margins and spacing stay shared.
- **Reset to defaults** puts the reader settings back (and drops what was saved for the title). It asks first.
- The defaults for every novel are in **Settings → Reader** (in Ranobe mode).

## Name lookup and codex

Long-press a name or term in the text (scroll or page mode) to open the lookup sheet:

- where it **first appeared** and in **how many chapters** it is mentioned;
- its **latest mentions**; tap one to see the paragraphs around it (your reading spot stays put);
- its glossary translation, if it has one, and **Show original** in a translated chapter.

Names of several words ("Lin Feng") are picked up whole, and you can edit the search in the sheet.

- **No spoilers.** Lookup only searches chapters up to the paragraph you pressed, even if later chapters are downloaded.
- **Offline.** It searches an index of the chapters you have read or downloaded, kept on the phone (**Settings → Reader → Story index**; **Clear story index** empties it). Nothing is indexed in incognito.
- **Codex.** Save a name from the sheet with its kind (character, place, group, item, term), other spellings and a note. Each title has its own **Glossary & Codex** hub (book icon in the top bar) with four tabs (**Characters**, **Items**, **Organizations**, **Terms**): search, sort by importance, recent or name, pin important entries, filter minor characters or places, add, edit and delete. The codex is part of backups.

With AI turned on for the title, chapter indexing fills the codex automatically and builds structured AI recaps; see [Translation and AI](translation-and-ai.md#previously-ai-chapter-indexing-and-the-codex).

### Saved words

The lookup sheet also translates the pressed word with your translation engine (offline add-on, Google or DeepL; AI chat models are left out, one word isn't worth a paid request). **Save word** keeps it with the sentence it stands in. In a translated chapter the word is translated back into the original language.

**Saved words** opens from the reader's ⋮ menu in the top bar, the sheet's ⋮ menu, or **Menu → Saved words** (all titles). It lists them for this title or for **All titles**, newest first, as you saw them in the text ("Shi Feng" stays capitalised), with the translation and sentence; the bin icon removes one. The same word in another case is kept once. **Export** shares the list:

- **For Anki (TSV)**: a tab-separated file with the word, translation, sentence (the word in bold) and title. In Anki use **File → Import**; the separator and columns are set by the file.
- **As CSV**: the same columns for spreadsheets.

Saved words are part of backups and sync. Not there yet: imported dictionaries (StarDict, Yomitan) and a direct `.apkg` file.

## "Previously…" (AI recap)

**"Previously…"** is AI-only and stays hidden until you turn AI on for the title (**Title AI settings** in the reader's top bar) with an AI service key configured.

When enabled for the title and you come back after a break (**Settings → AI and translation → "Previously…" recap**: 6 hours, 1 day or 3 days, or off), a small **Back after a break. Recall where you stopped?** bar offers **Recap**, showing **Key points**, **Main characters**, and **Where you left off** from your indexed chapters (last 5 chapters by default, customizable per title). The ⟲ button in the top bar opens it any time.

After a long break (**Settings → AI and translation → Open the recap by itself**: 7, 14 or 30 days, or off; 14 by default) the AI recap opens on its own when AI recap is enabled for that title. **Don't show for this title** turns AI recap off for that title.

## Read aloud

The headphones button on the bottom bar reads the chapter aloud with Android's own text-to-speech, starting at the text on screen. When the chapter ends, it goes on with the next one.

- It keeps playing with the screen off and after you leave the reader. The notification and the lock screen have play/pause and back / forward one paragraph, and headphone buttons work too. Unplugging headphones pauses it, and so does a phone call.
- The sentence being read is highlighted, and the text scrolls (or turns pages) along with it. If you scroll away by hand, the text stays where you put it; **Back to the voice** returns to the sentence being read.
- The panel above the bottom bar has back / forward one paragraph, play/pause, the read aloud settings and stop.
- The settings have **Speed**, **Sleep timer** (**End of chapter**, or 15, 30, 45 or 60 minutes), **Voice** and, when the phone has more than one, **Engine**. **Default for the text's language** picks a Russian voice for Russian text and an English one for English text when the engine has them. Voices marked **Needs internet** stream from the engine's servers; the others work offline.
- The spot being read is saved like normal reading progress, so **Continue reading** opens the book at the sentence where it stopped. A chapter read to its end is marked read.
- It needs no Google services: any installed engine works (Google, Samsung, RHVoice, eSpeak…). If the phone has none, Lume says so and opens Android's text-to-speech settings, where you can install one or download voices.
- Paused for 10 minutes, read aloud turns itself off.
- Read aloud settings stay on the phone (voices differ between phones); they aren't in backups or sync.

## Progress and history

Lume remembers the paragraph you stopped at, also after rotating the phone or when Android closes the app. **Continue reading** on the title and in History opens the book at that place. A book in History opens in the text reader straight after a start of the app.

## Trackers for novels

In Ranobe mode, **AniList**, **MyAnimeList** and **Shikimori** keep novel lists. Kitsu and MangaUpdates have manga only, so they appear only in Manga mode.

- The **Trackers** button on a novel searches the tracker's novels. Each result shows its format and year ("Light novel · 2018"), so a novel isn't linked to its manga by mistake.
- Chapters you finish in the text reader update the chapter count on every linked tracker.
- **Settings → Trackers → Import reading list** in Ranobe mode brings in your novel list.
- AniList has no entries for many Korean and Chinese web novels; Shikimori often does.

See [Trackers](trackers.md) for signing in.

## Not there yet

- Trackers made for novels (NovelUpdates, RanobeDB, novels on MangaUpdates).
- Sites with translated novels (such as NovelBin).
- More offline translation languages than English → Russian.

See the [roadmap](../ROADMAP.md).

