package com.lume.app.ui.screens

import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.lume.app.domain.MediaKind
import com.lume.app.translate.GLOSSARY_ROUTE
import com.lume.app.translate.GlossaryScreen
import com.lume.app.translate.AiSettingsScreen
import com.lume.app.ui.screens.settings.SettingsPage
import com.lume.app.ui.shell.ContentScreens

/** The novel reader, opened for titles of novel sources, its defaults in Settings → Reader, Settings → AI and translation, the glossary and the codex. */
val NovelScreens = ContentScreens { graph, nav ->
    graph.readerSettings(MediaKind.Novel) { NovelReaderDefaults() }
    graph.settingsPage(SettingsPage.Ai.key) { AiSettingsScreen() }
    graph.reader(MediaKind.Novel) { navController, args ->
        NovelReaderScreen(
            nav = navController,
            sourceId = args.sourceId,
            titleId = args.titleId,
            chapterId = args.chapterId,
            block = args.page,
            offset = args.offset,
        )
    }
    graph.screen(
        GLOSSARY_ROUTE,
        arguments = listOf(
            navArgument("sourceId") { type = NavType.StringType },
            navArgument("titleId") { type = NavType.StringType },
            navArgument("name") { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val args = entry.arguments
        GlossaryScreen(
            nav = nav,
            sourceId = args?.getString("sourceId").orEmpty(),
            titleId = args?.getString("titleId").orEmpty(),
            titleName = args?.getString("name").orEmpty(),
        )
    }
    graph.screen(
        CODEX_ROUTE,
        arguments = listOf(
            navArgument("sourceId") { type = NavType.StringType },
            navArgument("titleId") { type = NavType.StringType },
            navArgument("name") { type = NavType.StringType; defaultValue = "" },
            navArgument("tab") { type = NavType.StringType; defaultValue = CodexTab.Characters.id },
            navArgument("chapterId") { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val args = entry.arguments
        CodexScreen(
            nav = nav,
            sourceId = args?.getString("sourceId").orEmpty(),
            titleId = args?.getString("titleId").orEmpty(),
            titleName = args?.getString("name").orEmpty(),
            initialTab = args?.getString("tab") ?: CodexTab.Characters.id,
            currentChapterId = args?.getString("chapterId").orEmpty().ifBlank { null },
        )
    }
    graph.screen(
        WORDS_ROUTE,
        arguments = listOf(
            navArgument("sourceId") { type = NavType.StringType; defaultValue = "" },
            navArgument("titleId") { type = NavType.StringType; defaultValue = "" },
            navArgument("name") { type = NavType.StringType; defaultValue = "" },
        ),
    ) { entry ->
        val args = entry.arguments
        WordsScreen(
            nav = nav,
            sourceId = args?.getString("sourceId").orEmpty(),
            titleId = args?.getString("titleId").orEmpty(),
            titleName = args?.getString("name").orEmpty(),
        )
    }
}
