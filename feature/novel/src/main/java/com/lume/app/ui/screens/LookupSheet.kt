package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lume.app.R
import com.lume.app.data.db.BlockText
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexRelationEntity
import com.lume.app.data.story.AiRecapState
import com.lume.app.data.story.StoryContext
import com.lume.app.data.story.StoryMention
import com.lume.app.data.story.highlightRanges
import com.lume.app.data.story.snippetAround
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeBadge
import com.lume.app.ui.components.LumePillChip
import com.lume.app.ui.components.LumeSearchField
import com.lume.app.ui.components.ReaderSettingsCard
import com.lume.app.ui.components.SheetHeader
import com.lume.app.ui.theme.AppColors
import kotlinx.coroutines.launch

/**
 * What the lookup sheet shows: the searched [term], whether the search still runs, its result
 * ([context], null when it failed or has not come yet) and the pressed paragraph's [original] when
 * the text is shown translated.
 */
data class LookupState(
    val term: String,
    val busy: Boolean,
    val context: StoryContext?,
    val original: String?,
    /** AI notes on the found codex entry; null when the term has no entry. */
    val knowledge: CodexKnowledge? = null,
)

/**
 * The word-study part of the lookup: [translation] by the translation engine (while [translating]),
 * [sentence] where the word was pressed, and whether it is [saved] to the title's word list.
 * [noEngine]: no engine can translate a word here, so the sheet says where to pick one.
 */
data class WordPart(
    val translation: String? = null,
    val translating: Boolean = false,
    val noEngine: Boolean = false,
    val sentence: String = "",
    val saved: Boolean = false,
)

/**
 * The AI part of a codex entry for a reader at the lookup spot. [summary] and [relations] are only
 * what was written up to this spot; [summaryHidden] says there is one from further on. [facts] are
 * what story notes saw in each earlier chapter (chapter label to fact, in reading order).
 * [foundByAi]: the AI added the entry while reading.
 */
data class CodexKnowledge(
    val summary: String?,
    val summaryChapter: String?,
    val summaryHidden: Boolean,
    val relations: List<CodexRelationEntity>,
    val canSummarize: Boolean,
    val busy: Boolean = false,
    val error: String? = null,
    val facts: List<Pair<String, String>> = emptyList(),
    val foundByAi: Boolean = false,
)

/**
 * The content of the lookup sheet (tap on a highlighted codex term or long press on a name):
 * search field, word translation, card-grouped codex entry (summary, facts, relations),
 * and mentions with expandable surrounding paragraphs. Nothing here moves the reader.
 */
@Composable
internal fun LookupSheet(
    state: LookupState,
    onSearch: (String) -> Unit,
    loadContext: suspend (StoryMention) -> List<BlockText>,
    onSaveCodex: (existing: CodexEntryEntity?, name: String, kind: String, note: String, aliases: List<String>, translation: String) -> Unit,
    onDeleteCodex: (CodexEntryEntity) -> Unit,
    onShowOriginal: (() -> Unit)?,
    onAllEntries: () -> Unit,
    onRebuild: () -> Unit,
    onSummarize: () -> Unit = {},
    onDeleteRelation: (CodexRelationEntity) -> Unit = {},
    word: WordPart = WordPart(),
    onToggleSaveWord: () -> Unit = {},
    onSavedWords: () -> Unit = {},
    onPickEngine: () -> Unit = {},
) {
    val context = state.context
    var field by rememberSaveable(state.term) { mutableStateOf(state.term) }
    var menuOpen by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val showWordCard = word.translating || word.translation != null || word.noEngine || word.saved || word.sentence.isNotBlank()

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LumeSearchField(
                value = field,
                onValueChange = { field = it },
                placeholder = stringResource(R.string.lookup_term_hint),
                onSubmit = { onSearch(field) },
                modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                    if (e.key == Key.Enter && e.type == KeyEventType.KeyUp) {
                        onSearch(field)
                        true
                    } else {
                        e.key == Key.Enter
                    }
                },
            )
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.lookup_more), tint = AppColors.textSecondary)
            }
        }

        if (menuOpen) {
            LumeActionSheet(
                title = stringResource(R.string.lookup_more),
                onDismissRequest = { menuOpen = false },
            ) {
                if (onShowOriginal != null) {
                    ActionSheetRow(
                        icon = Icons.Outlined.Translate,
                        label = stringResource(R.string.lookup_show_original),
                        onClick = {
                            menuOpen = false
                            onShowOriginal()
                        },
                    )
                }
                ActionSheetRow(
                    icon = Icons.Outlined.AutoStories,
                    label = stringResource(R.string.lookup_all_entries),
                    onClick = {
                        menuOpen = false
                        onAllEntries()
                    },
                )
                ActionSheetRow(
                    icon = Icons.Outlined.Bookmarks,
                    label = stringResource(R.string.words_open),
                    onClick = {
                        menuOpen = false
                        onSavedWords()
                    },
                )
                ActionSheetRow(
                    icon = Icons.Outlined.Refresh,
                    label = stringResource(R.string.lookup_rebuild),
                    onClick = {
                        menuOpen = false
                        onRebuild()
                    },
                )
            }
        }

        if (showWordCard) {
            ReaderSettingsCard(title = stringResource(R.string.lookup_word_section)) {
                WordRow(word, onToggleSaveWord, onPickEngine)
            }
        }

        if (state.busy) {
            Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = AppColors.accent, strokeWidth = 3.dp)
            }
        }

        if (!state.busy) {
            val entry = context?.codexEntry
            if (entry != null) {
                CodexEntrySection(
                    entry = entry,
                    glossaryTarget = context.glossaryTarget,
                    knowledge = state.knowledge,
                    onEdit = { editing = true },
                    onAllEntries = onAllEntries,
                    onSummarize = onSummarize,
                    onDeleteRelation = onDeleteRelation,
                )
            } else {
                // Standalone glossary match & save-to-codex CTA when term is not yet saved.
                val glossary = context?.glossaryTarget
                if (glossary != null) {
                    ReaderSettingsCard(title = stringResource(R.string.codex_tab_terms)) {
                        Text(
                            text = stringResource(R.string.lookup_glossary_translation, glossary),
                            color = AppColors.accentText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                OutlinedButton(
                    onClick = { editing = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.lookup_codex_save), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (!state.busy && context != null) {
            val first = context.firstMention
            if (first == null) {
                ReaderSettingsCard(title = stringResource(R.string.lookup_mentions_section)) {
                    Text(
                        stringResource(R.string.lookup_not_found),
                        color = AppColors.textSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                }
            } else {
                ReaderSettingsCard(title = stringResource(R.string.lookup_mentions_section)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.lookup_first_appeared, first.chapter.title),
                                color = AppColors.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            LumeBadge(
                                text = pluralStringResource(R.plurals.lookup_mentioned_in, context.chapterCount, context.chapterCount),
                                containerColor = AppColors.card,
                                contentColor = AppColors.textSecondary,
                            )
                        }
                        Snippet(first, context.searchTerms, loadContext)

                        val recent = context.recentMentions
                        if (recent.isNotEmpty()) {
                            HorizontalDivider(color = AppColors.divider)
                            Text(
                                text = stringResource(R.string.lookup_recent),
                                color = AppColors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            recent.forEachIndexed { idx, m ->
                                if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.6f))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LumeBadge(
                                        text = m.chapter.title,
                                        containerColor = AppColors.card,
                                        contentColor = AppColors.textSecondary,
                                    )
                                    Snippet(m, context.searchTerms, loadContext)
                                }
                            }
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.lookup_coverage, context.coverage.indexed, context.coverage.total),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (!state.busy) {
            ReaderSettingsCard(title = stringResource(R.string.lookup_mentions_section)) {
                Text(stringResource(R.string.lookup_not_found), color = AppColors.textSecondary, fontSize = 14.sp)
            }
        }
    }

    if (editing) {
        CodexEditDialog(
            initial = context?.codexEntry,
            initialName = state.term,
            initialTranslation = context?.glossaryTarget.orEmpty(),
            onSave = { name, kind, note, aliases, translation ->
                editing = false
                onSaveCodex(context?.codexEntry?.entry, name, kind, note, aliases, translation)
            },
            onDelete = context?.codexEntry?.let { e ->
                {
                    editing = false
                    onDeleteCodex(e.entry)
                }
            },
            onDismiss = { editing = false },
        )
    }
}

/**
 * Header + grouped [ReaderSettingsCard] sections for a matched codex entry inside [LookupSheet],
 * matching the visual language of `NovelReaderSettingsSheet` and `CodexScreen`'s detail sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexEntrySection(
    entry: CodexEntryWithAliases,
    glossaryTarget: String?,
    knowledge: CodexKnowledge?,
    onEdit: () -> Unit,
    onAllEntries: () -> Unit,
    onSummarize: () -> Unit,
    onDeleteRelation: (CodexRelationEntity) -> Unit,
) {
    val primaryTitle = entry.entry.displayName?.takeIf { it.isNotBlank() }
        ?: glossaryTarget?.takeIf { it.isNotBlank() }
        ?: entry.entry.name
    val secondaryName = entry.entry.name.takeIf { !it.equals(primaryTitle, ignoreCase = true) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Entry header with generous space so long titles never squeeze against action buttons.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppColors.background)
                    .border(1.dp, AppColors.divider, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = codexKindIcon(entry.entry.kind),
                    contentDescription = null,
                    tint = AppColors.accentText,
                    modifier = Modifier.size(21.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = primaryTitle,
                    color = AppColors.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (secondaryName != null) {
                    Text(
                        text = secondaryName,
                        color = AppColors.accentText,
                        fontSize = 13.sp,
                    )
                }
            }
            LumeBadge(
                text = stringResource(codexKindLabel(entry.entry.kind)),
                containerColor = AppColors.accent.copy(alpha = 0.16f),
                contentColor = AppColors.accentText,
            )
        }

        // Action pills row
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LumePillChip(
                label = stringResource(R.string.lookup_codex_edit),
                selected = false,
                leadingIcon = Icons.Outlined.Edit,
                onClick = onEdit,
            )
            LumePillChip(
                label = stringResource(R.string.lookup_all_entries),
                selected = false,
                leadingIcon = Icons.Outlined.AutoStories,
                onClick = onAllEntries,
            )
        }

        // Aliases card
        if (entry.aliases.isNotEmpty()) {
            ReaderSettingsCard(title = stringResource(R.string.codex_aliases_label)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    entry.aliases.forEach { alias ->
                        LumeBadge(
                            text = alias.alias,
                            containerColor = AppColors.card,
                            contentColor = AppColors.textSecondary,
                        )
                    }
                }
            }
        }

        // User note card
        entry.entry.note?.takeIf { it.isNotBlank() }?.let { note ->
            ReaderSettingsCard(title = stringResource(R.string.codex_note)) {
                Text(
                    text = note,
                    color = AppColors.textPrimary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }

        if (knowledge != null) {
            CodexKnowledgeCards(entry.entry.name, knowledge, onSummarize, onDeleteRelation)
        }
    }
}

/** The AI summary, facts, and relations of a codex entry as grouped [ReaderSettingsCard]s. */
@Composable
private fun CodexKnowledgeCards(
    name: String,
    k: CodexKnowledge,
    onSummarize: () -> Unit,
    onDeleteRelation: (CodexRelationEntity) -> Unit,
) {
    val hasSummaryCard = k.summary != null || k.summaryHidden || k.busy || k.canSummarize || k.error != null
    if (hasSummaryCard) {
        val summaryTitle = k.summaryChapter?.let { c ->
            stringResource(R.string.codex_summary_label_upto, c)
        } ?: stringResource(R.string.codex_summary_label)

        ReaderSettingsCard(title = summaryTitle) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                k.summary?.let {
                    Text(it, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                }
                if (k.summaryHidden && k.summary == null) {
                    Text(
                        stringResource(R.string.codex_summary_hidden),
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
                when {
                    k.busy -> {
                        Text(stringResource(R.string.codex_summary_writing), color = AppColors.textSecondary, fontSize = 12.sp)
                        LinearProgressIndicator(
                            color = AppColors.accent,
                            trackColor = AppColors.divider,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        )
                    }
                    k.canSummarize -> {
                        OutlinedButton(
                            onClick = onSummarize,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(if (k.summary == null) R.string.codex_summarize else R.string.codex_summarize_again),
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                k.error?.let {
                    Text(stringResource(R.string.codex_summary_failed, it), color = AppColors.danger, fontSize = 12.sp)
                }
            }
        }
    }

    if (k.facts.isNotEmpty()) {
        var all by remember(name) { mutableStateOf(false) }
        val shown = if (all) k.facts else k.facts.takeLast(FACTS_SHOWN)
        ReaderSettingsCard(title = stringResource(R.string.codex_facts)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shown.size < k.facts.size) {
                    TextButton(
                        onClick = { all = true },
                        modifier = Modifier.align(Alignment.Start),
                    ) {
                        Text(stringResource(R.string.codex_facts_all, k.facts.size), color = AppColors.accentText, fontSize = 12.sp)
                    }
                }
                shown.forEachIndexed { idx, (chapter, fact) ->
                    if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.7f))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LumeBadge(
                            text = chapter,
                            containerColor = AppColors.card,
                            contentColor = AppColors.textSecondary,
                        )
                        Text(
                            text = fact,
                            color = AppColors.textPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
        }
    }

    if (k.relations.isNotEmpty()) {
        ReaderSettingsCard(title = stringResource(R.string.codex_relations)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                k.relations.forEachIndexed { idx, r ->
                    if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.7f))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val line = if (r.fromName.equals(name, true)) {
                            stringResource(R.string.codex_relation, r.toName, r.label)
                        } else {
                            stringResource(R.string.codex_relation_reverse, r.fromName, r.label)
                        }
                        Text(
                            text = line,
                            color = AppColors.textPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDeleteRelation(r) }) {
                            Icon(
                                Icons.Outlined.Close,
                                stringResource(R.string.codex_relation_remove),
                                tint = AppColors.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (k.foundByAi) {
        Text(
            text = stringResource(R.string.codex_found_by_ai),
            color = AppColors.textTertiary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/**
 * A mention's paragraph with the searched spellings highlighted in accent bold. A tap shows the
 * paragraph before and after it too (read from the index); another tap folds it back.
 */
@Composable
private fun Snippet(mention: StoryMention, terms: List<String>, loadContext: suspend (StoryMention) -> List<BlockText>) {
    var around by remember(mention) { mutableStateOf<List<BlockText>?>(null) }
    val scope = rememberCoroutineScope()
    val expanded = around != null
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(AppColors.card.copy(alpha = 0.55f))
            .clickable {
                if (around != null) {
                    around = null
                } else {
                    scope.launch { around = runCatching { loadContext(mention) }.getOrNull() }
                }
            }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val blocks = around
        if (blocks == null) {
            val (text, ranges) = remember(mention.text, terms) {
                snippetAround(mention.text, highlightRanges(mention.text, terms))
            }
            Text(
                highlighted(text, ranges),
                color = AppColors.textPrimary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        } else {
            blocks.forEach { b ->
                val ranges = remember(b.text, terms) { highlightRanges(b.text, terms) }
                Text(
                    highlighted(b.text, ranges),
                    color = if (b.block == mention.block) AppColors.textPrimary else AppColors.textSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = AppColors.textTertiary,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(if (expanded) R.string.lookup_snippet_collapse else R.string.lookup_snippet_expand),
                color = AppColors.textTertiary,
                fontSize = 11.sp,
            )
        }
    }
}

/** [text] with [ranges] in bold accent color with a soft tint so hits stand out immediately. */
@Composable
private fun highlighted(text: String, ranges: List<IntRange>): AnnotatedString {
    val accent = AppColors.accentText
    val bg = AppColors.accent.copy(alpha = 0.16f)
    return buildAnnotatedString {
        append(text)
        for (r in ranges) {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent, background = bg), r.first, r.last + 1)
        }
    }
}

/** The content of the AI-only "Previously…" sheet: key events, main character actions, and current situation. */
@Composable
internal fun RecapSheet(
    ai: AiRecapState?,
    lookbackChapters: Int,
    onContinue: () -> Unit,
    onRefresh: () -> Unit = {},
    onOpenTitleAi: () -> Unit = {},
    /** The AI recap is on for this title, but no AI service is set up: a link to the settings; null hides it. */
    onSetUpAi: (() -> Unit)? = null,
    /** Days away, when the recap opened by itself after a long break. */
    awayDays: Int? = null,
    /** This title's recap is turned off ("Don't show for this title"). */
    muted: Boolean = false,
    onMutedChange: ((Boolean) -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetHeader(stringResource(R.string.recap_title))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                pluralStringResource(R.plurals.recap_chapters_scope, lookbackChapters, lookbackChapters),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
            )
            if (awayDays != null) {
                Text(
                    pluralStringResource(R.plurals.recap_away_days, awayDays, awayDays),
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                )
            }
        }
        when (ai) {
            null -> Unit
            AiRecapState.Loading -> {
                ReaderSettingsCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.recap_ai_writing), color = AppColors.textSecondary, fontSize = 13.sp)
                        LinearProgressIndicator(
                            color = AppColors.accent,
                            trackColor = AppColors.divider,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        )
                    }
                }
            }
            is AiRecapState.Ready -> {
                val r = ai.result
                if (r.rawText.isNotBlank() && r.keyPoints.isEmpty() && r.characterActions.isEmpty() && r.currentSituation.isBlank()) {
                    ReaderSettingsCard {
                        Text(r.rawText, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                } else {
                    if (r.keyPoints.isNotEmpty()) {
                        ReaderSettingsCard(title = stringResource(R.string.recap_section_key_points)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                r.keyPoints.forEach { point ->
                                    Text("• $point", color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                                }
                            }
                        }
                    }
                    if (r.characterActions.isNotEmpty()) {
                        ReaderSettingsCard(title = stringResource(R.string.recap_section_characters)) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                r.characterActions.forEachIndexed { idx, act ->
                                    if (idx > 0) HorizontalDivider(color = AppColors.divider.copy(alpha = 0.7f))
                                    Text(
                                        buildAnnotatedString {
                                            pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = AppColors.textPrimary))
                                            append(act.name)
                                            pop()
                                            append(": ")
                                            append(act.action)
                                        },
                                        color = AppColors.textPrimary,
                                        fontSize = 14.sp,
                                        lineHeight = 20.sp,
                                    )
                                }
                            }
                        }
                    }
                    if (r.currentSituation.isNotBlank()) {
                        ReaderSettingsCard(title = stringResource(R.string.recap_section_situation)) {
                            Text(r.currentSituation, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                    }
                }
            }
            is AiRecapState.Failed -> {
                ReaderSettingsCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.recap_ai_failed, ai.message), color = AppColors.danger, fontSize = 13.sp)
                        TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_retry), color = AppColors.accentText) }
                    }
                }
            }
        }
        if (onSetUpAi != null) {
            ReaderSettingsCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.recap_ai_needs_setup), color = AppColors.textSecondary, fontSize = 13.sp)
                    TextButton(onClick = onSetUpAi) { Text(stringResource(R.string.ai_set_up), color = AppColors.accentText) }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (ai is AiRecapState.Ready) {
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.recap_refresh), color = AppColors.accentText) }
            }
            TextButton(onClick = onOpenTitleAi) { Text(stringResource(R.string.title_ai_configure), color = AppColors.accentText) }
        }
        Button(
            onClick = onContinue,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
        ) { Text(stringResource(R.string.recap_continue), fontWeight = FontWeight.SemiBold) }
        if (onMutedChange != null) {
            if (muted) Text(stringResource(R.string.recap_muted), color = AppColors.textTertiary, fontSize = 12.sp)
            TextButton(onClick = { onMutedChange(!muted) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(if (muted) R.string.recap_unmute_title else R.string.recap_mute_title))
            }
        }
    }
}

/** Facts shown before "show all": the latest ones. */
private const val FACTS_SHOWN = 4

/** The word's translation (or why there is none) and the button that saves it to the word list. */
@Composable
private fun WordRow(word: WordPart, onToggleSave: () -> Unit, onPickEngine: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            when {
                word.translating -> Text(stringResource(R.string.words_translating), color = AppColors.textTertiary, fontSize = 13.sp)
                word.translation != null -> Text(word.translation, color = AppColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                word.noEngine -> TextButton(onClick = onPickEngine) { Text(stringResource(R.string.words_pick_engine), color = AppColors.accentText) }
                else -> Text(stringResource(R.string.words_no_translation), color = AppColors.textTertiary, fontSize = 13.sp)
            }
        }
        if (word.saved) {
            TextButton(onClick = onToggleSave) { Text(stringResource(R.string.words_saved), color = AppColors.accentText) }
        } else {
            Button(
                onClick = onToggleSave,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
            ) { Text(stringResource(R.string.words_save), fontWeight = FontWeight.SemiBold) }
        }
    }
}
