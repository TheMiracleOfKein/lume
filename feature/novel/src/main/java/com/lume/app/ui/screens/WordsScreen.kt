package com.lume.app.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.lume.app.ui.components.BackButton
import com.lume.app.ui.components.ChoiceChip
import com.lume.app.ui.components.LumeInsets
import com.lume.app.ui.components.shareFile
import com.lume.app.ui.theme.AppColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Route of the saved words screen; [wordsRoute] builds it. Empty ids: every title. */
const val WORDS_ROUTE = "novel_words?sourceId={sourceId}&titleId={titleId}&name={name}"

fun wordsRoute(sourceId: String = "", titleId: String = "", titleName: String = ""): String =
    "novel_words?sourceId=${Uri.encode(sourceId)}&titleId=${Uri.encode(titleId)}&name=${Uri.encode(titleName)}"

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
                        Icon(Icons.Outlined.IosShare, stringResource(R.string.words_export), tint = AppColors.textSecondary)
                    }
                    DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.words_export_anki)) },
                            onClick = { exportMenu = false; export(tsv = true) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.words_export_csv)) },
                            onClick = { exportMenu = false; export(tsv = false) },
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
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceChip(stringResource(R.string.words_this_title), selected = !allTitles, onClick = { allTitles = false })
                        ChoiceChip(stringResource(R.string.words_all_titles), selected = allTitles, onClick = { allTitles = true })
                    }
                }
            }
            item(key = "count") {
                Text(
                    if (words.isEmpty()) stringResource(R.string.words_empty) else pluralStringResource(R.plurals.words_count, words.size, words.size),
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                    textAlign = if (words.isEmpty()) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (words.isEmpty()) 48.dp else 8.dp),
                )
            }
            items(words, key = { "${it.sourceId}\u0000${it.titleId}\u0000${it.word}" }) { w ->
                WordItem(w, showTitle = allTitles) {
                    scope.launch { app.dao.deleteSavedWord(w.sourceId, w.titleId, w.word) }
                }
                HorizontalDivider(color = AppColors.divider, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun WordItem(w: SavedWordEntity, showTitle: Boolean, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(w.word, color = AppColors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                w.translation?.let {
                    Text(" — $it", color = AppColors.accentText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (w.sentence.isNotBlank()) {
                Text(w.sentence, color = AppColors.textSecondary, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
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
