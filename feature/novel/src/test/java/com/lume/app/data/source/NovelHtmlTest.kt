package com.lume.app.data.source

import org.junit.Assert.assertEquals
import org.junit.Test

class NovelHtmlTest {
    @Test
    fun hiddenClassesOnlyDropsTargetSelectorAndIgnoresMediaAndComments() {
        val css = """
            /* .commented-out { display: none; } */
            .chapter-content .watermark-hidden { display: none; }
            .a, .parent > .b { display: none !important; }
            .hover-only:hover { display: none; }
            @media print {
                .no-print { display: none; }
                .nested { color: red; }
            }
            .solo { display: none; }
        """.trimIndent()

        assertEquals(
            setOf("watermark-hidden", "a", "b", "solo"),
            NovelHtml.hiddenClasses(listOf(css)),
        )
    }
}
