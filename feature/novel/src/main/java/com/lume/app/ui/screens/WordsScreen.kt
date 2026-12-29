package com.lume.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Style
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import com.lume.app.R
import com.lume.app.data.db.SavedWordEntity
import com.lume.app.data.library.ReadingLists
import com.lume.app.domain.WordStudy
import com.lume.app.ui.components.ActionSheetRow
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.LumeActionSheet
import com.lume.app.ui.components.LumeEmptyState
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.LumePillChip
import com.lume.app.ui.components.shareFile
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.theme.AppColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Route of the saved words screen; [wordsRoute] builds it. Empty ids: every title. */
const val WORDS_ROUTE = Routes.Words

fun wordsRoute(sourceId: String = "", titleId: String = "", titleName: String = ""): String =
    Routes.words(sourceId, titleId, titleName)

/**
 * Words saved from the novel reader's lookup: this title's or every title's, newest first, with
 * the sentence each was met in. Export as a TSV file Anki imports, or CSV for spreadsheets.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordsScreen(nav: NavHostController, sourceId: String, titleId: String, titleName: String) {
    val app = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val forTitle = sourceId.isNotBlank() && titleId.isNotBlank()
    var allTitles by rememberSaveable { mutableStateOf(!forTitle) }
    val words by remember(sourceId, titleId, allTitles) {
        if (allTitles) app.dao.observeSavedWords(null, null) else app.dao.observeSavedWords(sourceId, titleId)
    }.collectAsStateWithLifecycle(emptyList())
    var exportMenu by remember { mutableStateOf(false) }
    val exportSubject = stringResource(R.string.words_title)

    fun export(tsv: Boolean) {
        val cards = words.map { WordStudy.Card(it.word, it.translation, it.sentence, it.titleName) }
        scope.launch {
            val file = runCatching {
                withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, ReadingLists.SHARED_DIR).apply { mkdirs() }
                    File(dir, if (tsv) "lume-words.txt" else "lume-words.csv").apply {
                        writeText(if (tsv) WordStudy.tsv(cards) else WordStudy.csv(cards))
                    }
                }
            }.getOrNull() ?: return@launch
            shareFile(context, file, if (tsv) "text/tab-separated-values" else "text/csv", exportSubject)
        }
    }

    Scaffold(
        containerColor = AppColors.background,
        contentWindowInsets = LumeInsets.scaffold,
        topBar = {
            TopAppBar(
                windowInsets = LumeInsets.topBar,
                title = {
                    Column {
                        Text(stringResource(R.string.words_title), color = AppColors.textPrimary)
                        val sub = if (allTitles) stringResource(R.string.words_all_titles) else titleName
                        if (sub.isNotBlank()) {
                            Text(sub, color = AppColors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                navigationIcon = { BackButton(onClick = { nav.popBackStack() }) },
                actions = {
                    IconButton(onClick = { exportMenu = true }, enabled = words.isNotEmpty()) {
                        Icon(
                            Icons.Outlined.IosShare,
                            stringResource(R.string.words_export),
                            tint = if (words.isNotEmpty()) AppColors.textPrimary else AppColors.textTertiary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppColors.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            if (forTitle) {
                item(key = "scope") {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LumePillChip(stringResource(R.string.words_this_title), selected = !allTitles, onClick = { allTitles = false })
                        LumePillChip(stringResource(R.string.words_all_titles), selected = allTitles, onClick = { allTitles = true })
                    }
                }
            }
            if (words.isEmpty()) {
                item(key = "empty") {
                    LumeEmptyState(
                        icon = Icons.Outlined.Translate,
                        title = stringResource(R.string.words_empty),
                    )
                }
            } else {
                item(key = "count") {
                    Text(
                        pluralStringResource(R.plurals.words_count, words.size, words.size),
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(words, key = { "${it.sourceId}\u0000${it.titleId}\u0000${it.word}" }) { w ->
                    WordItem(w, showTitle = allTitles) {
                        scope.launch { app.dao.deleteSavedWord(w.sourceId, w.titleId, w.word) }
                    }
                }
            }
        }
    }

    if (exportMenu) {
        LumeActionSheet(
            title = stringResource(R.string.words_export),
            subtitle = pluralStringResource(R.plurals.words_count, words.size, words.size),
            onDismissRequest = { exportMenu = false },
        ) {
            ActionSheetRow(
                icon = Icons.Outlined.Style,
                label = stringResource(R.string.words_export_anki),
                accent = true,
                onClick = {
                    exportMenu = false
                    export(tsv = true)
                },
            )
            ActionSheetRow(
                icon = Icons.Outlined.Description,
                label = stringResource(R.string.words_export_csv),
                onClick = {
                    exportMenu = false
                    export(tsv = false)
                },
            )
        }
    }
}

@Composable
private fun WordItem(w: SavedWordEntity, showTitle: Boolean, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(AppColors.surface)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    w.word,
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                w.translation?.let {
                    Text(
                        " — $it",
                        color = AppColors.accentText,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            if (w.sentence.isNotBlank()) {
                Text(w.sentence, color = AppColors.textSecondary, fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            if (showTitle && w.titleName.isNotBlank()) {
                Text(w.titleName, color = AppColors.textTertiary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, stringResource(R.string.words_remove), tint = AppColors.textTertiary)
        }
    }
}
