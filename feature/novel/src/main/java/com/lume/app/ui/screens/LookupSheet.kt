package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.LumeActionSheet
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.lume.app.ui.components.LumeBadge
import com.lume.app.ui.components.LumeSearchField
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
 * The content of the lookup sheet (long press on a name): an editable search field, the glossary
 * translation, the codex entry, where the name first appeared and its latest mentions before this
 * spot. Tapping a snippet shows the paragraphs around it in place; nothing here moves the reader.
 */
@Composable
internal fun LookupSheet(
    state: LookupState,
    onSearch: (String) -> Unit,
    loadContext: suspend (StoryMention) -> List<BlockText>,
    onSaveCodex: (existing: CodexEntryEntity?, name: String, kind: String, note: String, aliases: List<String>) -> Unit,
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
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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

        WordRow(word, onToggleSaveWord, onPickEngine)

        if (state.busy) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(28.dp), color = AppColors.accent, strokeWidth = 3.dp)
            }
        }
        context?.glossaryTarget?.let {
            Text(stringResource(R.string.lookup_glossary_translation, it), color = AppColors.accentText, fontSize = 14.sp)
        }

        if (!state.busy) {
            val entry = context?.codexEntry
            if (entry != null) {
                CodexCard(entry, state.knowledge, onEdit = { editing = true }, onSummarize = onSummarize, onDeleteRelation = onDeleteRelation)
            } else {
                TextButton(onClick = { editing = true }) { Text(stringResource(R.string.lookup_codex_save)) }
            }
        }

        if (!state.busy && context != null) {
            val first = context.firstMention
            if (first == null) {
                Text(stringResource(R.string.lookup_not_found), color = AppColors.textSecondary, fontSize = 14.sp)
            } else {
                Text(
                    stringResource(R.string.lookup_first_appeared, first.chapter.title),
                    color = AppColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Snippet(first, context.searchTerms, loadContext)
                Text(
                    pluralStringResource(R.plurals.lookup_mentioned_in, context.chapterCount, context.chapterCount),
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                )
                val recent = context.recentMentions
                if (recent.isNotEmpty()) {
                    Text(stringResource(R.string.lookup_recent), color = AppColors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    recent.forEach { m ->
                        Text(m.chapter.title, color = AppColors.textTertiary, fontSize = 12.sp)
                        Snippet(m, context.searchTerms, loadContext)
                    }
                }
            }
            Text(
                stringResource(R.string.lookup_coverage, context.coverage.indexed, context.coverage.total),
                color = AppColors.textTertiary,
                fontSize = 12.sp,
            )
        } else if (!state.busy) {
            Text(stringResource(R.string.lookup_not_found), color = AppColors.textSecondary, fontSize = 14.sp)
        }
    }

    if (editing) {
        CodexEditDialog(
            initial = context?.codexEntry,
            initialName = state.term,
            initialTranslation = context?.glossaryTarget.orEmpty(),
            onSave = { name, kind, note, aliases, _ ->
                editing = false
                onSaveCodex(context?.codexEntry?.entry, name, kind, note, aliases)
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

@Composable
private fun CodexCard(
    entry: CodexEntryWithAliases,
    knowledge: CodexKnowledge?,
    onEdit: () -> Unit,
    onSummarize: () -> Unit,
    onDeleteRelation: (CodexRelationEntity) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.card)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AppColors.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = codexKindIcon(entry.entry.kind),
                    contentDescription = null,
                    tint = AppColors.accentText,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                entry.entry.name,
                color = AppColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            LumeBadge(
                text = stringResource(codexKindLabel(entry.entry.kind)),
                containerColor = AppColors.accent.copy(alpha = 0.16f),
                contentColor = AppColors.accentText,
            )
            TextButton(onClick = onEdit) { Text(stringResource(R.string.lookup_codex_edit), color = AppColors.accentText) }
        }
        if (entry.aliases.isNotEmpty()) {
            Text(entry.aliases.joinToString(", ") { it.alias }, color = AppColors.textSecondary, fontSize = 13.sp)
        }
        entry.entry.note?.let { Text(it, color = AppColors.textPrimary, fontSize = 14.sp) }
        if (knowledge != null) CodexKnowledgePart(entry.entry.name, knowledge, onSummarize, onDeleteRelation)
    }
}

/** The AI summary and relations of a codex entry, with the button that writes them. */
@Composable
private fun CodexKnowledgePart(
    name: String,
    k: CodexKnowledge,
    onSummarize: () -> Unit,
    onDeleteRelation: (CodexRelationEntity) -> Unit,
) {
    k.summary?.let {
        Text(
            k.summaryChapter?.let { c -> stringResource(R.string.codex_summary_label_upto, c) } ?: stringResource(R.string.codex_summary_label),
            color = AppColors.textTertiary,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(it, color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp)
    }
    if (k.summaryHidden && k.summary == null) {
        Text(stringResource(R.string.codex_summary_hidden), color = AppColors.textTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (k.facts.isNotEmpty()) {
        var all by remember { mutableStateOf(false) }
        Text(stringResource(R.string.codex_facts), color = AppColors.textTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        // The latest few first come last, as the story goes; older ones on a tap.
        val shown = if (all) k.facts else k.facts.takeLast(FACTS_SHOWN)
        if (shown.size < k.facts.size) {
            TextButton(onClick = { all = true }) { Text(stringResource(R.string.codex_facts_all, k.facts.size)) }
        }
        shown.forEach { (chapter, fact) ->
            Text(
                stringResource(R.string.codex_fact, chapter, fact),
                color = AppColors.textPrimary, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
    }
    if (k.foundByAi) {
        Text(stringResource(R.string.codex_found_by_ai), color = AppColors.textTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
    if (k.relations.isNotEmpty()) {
        Text(stringResource(R.string.codex_relations), color = AppColors.textTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        k.relations.forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val line = if (r.fromName.equals(name, true)) {
                    stringResource(R.string.codex_relation, r.toName, r.label)
                } else {
                    stringResource(R.string.codex_relation_reverse, r.fromName, r.label)
                }
                Text(line, color = AppColors.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { onDeleteRelation(r) }) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.codex_relation_remove), tint = AppColors.textTertiary)
                }
            }
        }
    }
    when {
        k.busy -> {
            Text(stringResource(R.string.codex_summary_writing), color = AppColors.textTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        k.canSummarize -> TextButton(onClick = onSummarize) {
            Text(stringResource(if (k.summary == null) R.string.codex_summarize else R.string.codex_summarize_again))
        }
    }
    k.error?.let { Text(stringResource(R.string.codex_summary_failed, it), color = AppColors.textTertiary, fontSize = 12.sp) }
}

/**
 * A mention's paragraph with the searched spellings in bold. A tap shows the paragraph before and
 * after it too (read from the index); another tap folds it back.
 */
@Composable
private fun Snippet(mention: StoryMention, terms: List<String>, loadContext: suspend (StoryMention) -> List<BlockText>) {
    var around by remember(mention) { mutableStateOf<List<BlockText>?>(null) }
    val scope = rememberCoroutineScope()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable {
                if (around != null) {
                    around = null
                } else {
                    scope.launch { around = runCatching { loadContext(mention) }.getOrNull() }
                }
            }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val blocks = around
        if (blocks == null) {
            val (text, ranges) = snippetAround(mention.text, highlightRanges(mention.text, terms))
            Text(highlighted(text, ranges), color = AppColors.textPrimary, fontSize = 14.sp)
        } else {
            blocks.forEach { b ->
                Text(
                    highlighted(b.text, highlightRanges(b.text, terms)),
                    color = if (b.block == mention.block) AppColors.textPrimary else AppColors.textSecondary,
                    fontSize = 14.sp,
                )
            }
        }
    }
}

/** [text] with [ranges] in bold. */
private fun highlighted(text: String, ranges: List<IntRange>): AnnotatedString =
    buildAnnotatedString {
        append(text)
        for (r in ranges) addStyle(SpanStyle(fontWeight = FontWeight.Bold), r.first, r.last + 1)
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
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetHeader(stringResource(R.string.recap_title))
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
        when (ai) {
            null -> Unit
            AiRecapState.Loading -> {
                Text(stringResource(R.string.recap_ai_writing), color = AppColors.textTertiary, fontSize = 13.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is AiRecapState.Ready -> {
                val r = ai.result
                if (r.rawText.isNotBlank() && r.keyPoints.isEmpty() && r.characterActions.isEmpty() && r.currentSituation.isBlank()) {
                    Text(r.rawText, color = AppColors.textPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                } else {
                    if (r.keyPoints.isNotEmpty()) {
                        Text(stringResource(R.string.recap_section_key_points), color = AppColors.textTertiary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        r.keyPoints.forEach { point ->
                            Text("• $point", color = AppColors.textPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                        }
                    }
                    if (r.characterActions.isNotEmpty()) {
                        HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
                        Text(stringResource(R.string.recap_section_characters), color = AppColors.textTertiary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        r.characterActions.forEach { act ->
                            Text(
                                buildAnnotatedString {
                                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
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
                    if (r.currentSituation.isNotBlank()) {
                        HorizontalDivider(color = AppColors.textTertiary.copy(alpha = 0.2f))
                        Text(stringResource(R.string.recap_section_situation), color = AppColors.textTertiary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text(r.currentSituation, color = AppColors.textPrimary, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                }
            }
            is AiRecapState.Failed -> {
                Text(stringResource(R.string.recap_ai_failed, ai.message), color = AppColors.textTertiary, fontSize = 13.sp)
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.action_retry)) }
            }
        }
        if (onSetUpAi != null) {
            Text(stringResource(R.string.recap_ai_needs_setup), color = AppColors.textTertiary, fontSize = 13.sp)
            TextButton(onClick = onSetUpAi) { Text(stringResource(R.string.ai_set_up)) }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (ai is AiRecapState.Ready) {
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.recap_refresh)) }
            }
            TextButton(onClick = onOpenTitleAi) { Text(stringResource(R.string.title_ai_configure)) }
        }
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
        ) { Text(stringResource(R.string.recap_continue)) }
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            when {
                word.translating -> Text(stringResource(R.string.words_translating), color = AppColors.textTertiary, fontSize = 13.sp)
                word.translation != null -> Text(word.translation, color = AppColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                word.noEngine -> TextButton(onClick = onPickEngine) { Text(stringResource(R.string.words_pick_engine)) }
                else -> Text(stringResource(R.string.words_no_translation), color = AppColors.textTertiary, fontSize = 13.sp)
            }
        }
        if (word.saved) {
            TextButton(onClick = onToggleSave) { Text(stringResource(R.string.words_saved)) }
        } else {
            Button(
                onClick = onToggleSave,
                colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.onAccent),
            ) { Text(stringResource(R.string.words_save)) }
        }
    }
}
