package com.lume.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.lume.app.R
import com.lume.app.LocalAppContainer
import com.lume.app.data.library.parseCategoryIds
import com.lume.app.domain.LibraryMarkIndex
import com.lume.app.domain.LibraryStatus
import com.lume.app.domain.libraryStatusOf
import com.lume.app.ui.theme.AppColors

/** The colour bar for a library title of this status. */
@Composable
fun libraryStatusColor(status: LibraryStatus): Color = when (status) {
    LibraryStatus.Reading -> AppColors.statusReading
    LibraryStatus.Planned -> AppColors.statusPlanned
    LibraryStatus.Dropped -> AppColors.statusDropped
    LibraryStatus.Completed -> AppColors.statusCompleted
    LibraryStatus.Other -> AppColors.accent
}

/**
 * Library titles with their status, found by source and id, by a linked source, or by name
 * ([LibraryMarkIndex]), so a title saved from another source is marked too.
 */
@Composable
fun rememberLibraryMarks(): LibraryMarkIndex {
    val dao = LocalAppContainer.current.dao
    val bookmarks by remember(dao) { dao.observeBookmarks() }.collectAsState(initial = emptyList())
    val categories by remember(dao) { dao.observeCategories() }.collectAsState(initial = emptyList())
    val links by remember(dao) { dao.observeLinkedTitleSources() }.collectAsState(initial = emptyList())
    return remember(bookmarks, categories, links) {
        val names = categories.associate { it.id to it.name }
        LibraryMarkIndex(
            entries = bookmarks.map { b ->
                LibraryMarkIndex.Entry(
                    b.sourceId,
                    b.titleId,
                    b.titleName,
                    libraryStatusOf(parseCategoryIds(b.categoryIdsJson).mapNotNull { names[it] }),
                )
            },
            links = links.map { LibraryMarkIndex.Link(it.sourceId, it.titleId, it.linkSourceId, it.linkTitleId, it.linkTitleName) },
        )
    }
}

/** The spoken form of the colour bar for a library title of this status. */
@Composable
fun libraryStatusLabel(status: LibraryStatus): String = stringResource(
    when (status) {
        LibraryStatus.Reading -> R.string.track_status_reading
        LibraryStatus.Planned -> R.string.track_status_planned
        LibraryStatus.Dropped -> R.string.track_status_dropped
        LibraryStatus.Completed -> R.string.track_status_completed
        LibraryStatus.Other -> R.string.cd_in_library
    },
)
