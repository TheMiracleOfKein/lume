# Translation and AI

These features are for novels (Ranobe mode). All of them are optional, and nothing is sent anywhere until you pick a service.

| Feature | What it needs | What leaves the phone |
| --- | --- | --- |
| Translation with **Google** | Nothing | Chapter text, to Google |
| Translation with **DeepL** | Your DeepL API key (free plan) | Chapter text, to DeepL |
| Translation with **AI** | An AI service with your key, or your own server | Chapter text, glossary and style note, to that service |
| **Fix translation (AI)** | An AI service with your key, or your own server | Chapter text, glossary, style note and known codex characters, to that service |
| Translation **on the phone** | The Lume Translate add-on and a language pack | Nothing |
| **AI story notes**, recap and codex summaries | An AI service with your key | Text of chapters you have read, up to your spot |

## Setting up an AI service

Open **Settings → AI and translation** (shown in Ranobe mode).

1. Under **Active AI service**, pick **OpenRouter**, **OpenAI**, **DeepSeek**, **Gemini** or **Own server** (any OpenAI-compatible address, such as Ollama or LM Studio on your computer).
2. Paste the service's API key. Lume checks it at once and shows the result under the service's name: **Key works · N models available**, **The service refused this key**, **no credits left**, and so on. **Check now** checks again.
3. Choose two models:
   - **Model** (used for AI chapter translation): **Automatic** by default, or **Choose a model…** for a stronger prose model.
   - **Indexing & recap model** (used for chapter indexing, codex summaries, and recaps): **Same as translation model** by default, **Automatic** for a fast, inexpensive utility model, or pick a model of its own.
4. Under **Defaults for AI-enabled titles**, set your defaults for chapter indexing (**After each chapter**, **Manual only**, **Off**), **Chapters in recap** (default **5**), and break recap timing. Every title keeps AI turned off until you enable it for that title.

The same page has the **DeepL API key** and **Used this month**: requests, tokens and (on OpenRouter) cost, for translation, story notes, the recap and codex summaries.

Keys are stored encrypted on the phone and are never part of backups or sync. The key check sends only the key to its own service, never chapter text.

## Translating chapters

English titles (Royal Road, Scribble Hub, NovelFull, NOVGO, English books you imported) can be read in Russian, and Russian ones (RanobeLib) in English. Tap the translate button in the reader's top bar and pick **How to translate**:

- **Google Translate**: online, free, nothing to set up. The chapter text goes to Google.
- **DeepL**: online, with your own key from a free DeepL API account (500,000 characters a month). The key is stored encrypted and never leaves the phone in a backup.
- **AI (your key)**: online, with a language model and your own API key. It handles names, tone and dialogue best, keeps grammatical endings natural, translates chapter titles, and keeps names consistent across chapters (see below). Turning on AI translation enables AI features for that title; next-chapter AI pre-translation stays off unless you enable **Pre-translate next chapter** in **Title AI settings**. Pick a service: **OpenRouter** (one key for many models; **Automatic** takes a cheap, fast model), **OpenAI**, **DeepSeek**, **Gemini**, or **Other (URL)** for any OpenAI-compatible server, such as Ollama or LM Studio on your computer (no key needed). **Choose…** lists the service's models, with prices on OpenRouter. It costs what the service charges, usually cents per chapter. Settings → AI and translation → **Used this month** shows how many requests and tokens translation, story notes, the recap and codex summaries used, and the cost when the service reports it (OpenRouter does). The key is stored encrypted and is never part of backups or sync. The chapter text goes to the service you picked.
- **On the phone**: offline and private, with the open-source models Firefox uses (English → Russian for now). It needs no Google services and sends no chapter text anywhere. The steps below set it up.

- With **On the phone**, the first time it offers **Install Lume Translate**: a small separate app (about 8 MB) from the same Lume release. Android asks you to confirm the install. Only Lume can use it. Its own icon opens a short page with the downloaded language packs and a button back to Lume.
- Then **Download language pack** fetches the English → Russian model (about 24 MB) from Mozilla's model storage. After that, translation works without internet. **Delete language pack** frees the space again.
- **Read in Russian** is saved for the title. The chapter appears in English first and turns into Russian from the paragraph you're on; the top bar shows how far it has got. Translated chapters are kept for a while, so going back is instant.
- Long-press a paragraph to see the original. The original can be selected and copied, and **Add to glossary** adds a name or term from it.
- **Glossary**: names and terms that must read the same in every chapter of this title, for example "Shirou → Широ" or "mana core → ядро маны". It works with every engine (including CJK names without spaces) while keeping grammatical endings natural in AI translations. It is part of backups and sync.
- **Glossary & Codex** (the book icon in the reader, or the Terms tab) puts **Characters**, **Items**, **Organizations** and **Terms** in one four-tab hub: search, sort by importance, newest or name, filter minor entries or places, tap a term to edit or delete it, **+** to add one, paste a whole list ("Shirou = Широ", one per line) and copy all terms to share them.
- With **AI (your key)**, translation also lists the names it meets for the first time (characters, places, organizations, items, techniques) with the translation it used when **Auto-update glossary & codex** is on for the title. They go into **Suggested** under **Terms** and take effect straight away. **Accept**, edit or **Reject** each one, or **Accept all**. An accepted character, place, group or item also links to its codex entry. A rejected name isn't suggested again.
- Forms of one name count as one: "Yu San A-san" and "Yu San A's" are suggested as "Yu San A", which already covers them in the text. Suggestions from older versions that repeat a name are cleared when the title or its glossary opens. If your own terms hold two forms of a name, the glossary shows them under **Same name, several forms** with **Merge**.
- **Style note** (AI only): a short note for this title, for example "keep -san and -sama" or "the friends talk informally". Changing it translates the chapters again.
- **Translate this chapter again** (AI only) asks the model again for the chapter you're reading, for example after accepting or editing names.
- Read aloud reads the translated text, with a Russian voice when the engine has one.
- Machine translation makes mistakes, mostly with genders and slang. The original is a long press away.

## Fixing rough or machine translations (AI)

For titles that are already in your language (from RanobeLib, imported EPUB/TXT files, or any other novel source) but suffer from rough machine translation, broken word endings, confused pronouns or awkward phrasing, open the translate sheet in the reader and turn on **Fix translation (AI)**:

- It always uses your configured AI service (without changing your engine for foreign-language translation) and edits chapters in their original language while preserving every plot detail, paragraph break and inline formatting.
- It uses the title's **Glossary** (for consistent term/name replacements), **Style note**, rolling context from previous paragraphs, and known **Codex** characters (to keep genders and names consistent).
- Cleaned chapters are saved locally alongside AI translations, work with **Read aloud**, and can also be processed in bulk from the title's chapter list (**AI actions → AI fix downloaded** or via chapter selection).
- Long-press any paragraph to inspect the original unedited text.

## "Previously…", AI chapter indexing and the codex

All AI features start **turned off for every title**. Tap the sparkle icon in the reader's top bar (**Title AI settings**) to turn AI on for the current novel, choose its indexing mode, AI recap window, glossary auto-update and next-chapter pre-translation, or run **Index recent chapters** manually.

When enabled for the title, AI chapter indexing uses your **Indexing & recap model** to turn each read chapter once into structured key points, main character actions, open threads, entities and relations—stored locally and written in the title's translation language (or the app language):

- **After each chapter**: a chapter is indexed once when you finish it.
- **Manual only**: nothing is sent while reading; tap **Index recent chapters** in Title AI settings or open **Previously…** when you want an index and recap built up to your current spot.
- **Off**: no chapter indexing runs for this title.
- **"Previously…" (AI recap)**: visible in the reader's top bar only when AI and AI recap are enabled for the title. It synthesizes the structured indexes of the last N chapters (default **5**; customizable to **3**, **5**, **8** or **10** per title) and top main characters into **Key points**, **Main characters**, and **Where you left off** without feeding raw full chapters again. Opening it at the same spot reuses the cached summary.
- **Glossary & Codex hub**: **Characters**, **Items**, **Organizations**, and **Terms** live in one unified screen sorted by hidden spoiler-safe importance (mention frequency, prominence, recency, and pinned entries). Toggle **Show minor** or **Include places** as needed, tap an entry for facts, relations, pinning, editing or deletion, and sync/back up all fields cleanly. Nothing is sent in incognito. **Clear story index** in **Settings → Reader** removes the indexed chapter digests and summaries.

