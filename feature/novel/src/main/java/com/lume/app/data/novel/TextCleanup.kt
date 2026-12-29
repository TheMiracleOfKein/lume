package com.lume.app.data.novel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * One text cleanup / find-and-replace rule applied when rendering novel chapters.
 * When [titleKey] is null the rule applies to every novel; otherwise only to that `"sourceId:titleId"`.
 */
data class TextCleanupRule(
    val id: String = UUID.randomUUID().toString(),
    val pattern: String,
    val replacement: String = "",
    val isRegex: Boolean = false,
    val ignoreCase: Boolean = true,
    val enabled: Boolean = true,
    val titleKey: String? = null,
)

enum class TextCleanupPreset { DashesAndEllipsis, ExtraSpaces, SiteWatermarks }

object TextCleanup {
    fun isValidPattern(pattern: String, isRegex: Boolean): Boolean {
        if (pattern.isEmpty()) return false
        if (!isRegex) return true
        return try {
            Regex(pattern)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun presetRules(preset: TextCleanupPreset): List<TextCleanupRule> = when (preset) {
        TextCleanupPreset.DashesAndEllipsis -> listOf(
            TextCleanupRule(pattern = "--", replacement = "—", isRegex = false, ignoreCase = false),
            TextCleanupRule(pattern = "...", replacement = "…", isRegex = false, ignoreCase = false),
        )
        TextCleanupPreset.ExtraSpaces -> listOf(
            TextCleanupRule(pattern = """[ \t]{2,}""", replacement = " ", isRegex = true, ignoreCase = false),
        )
        TextCleanupPreset.SiteWatermarks -> listOf(
            TextCleanupRule(
                pattern = """(?i)(read latest chapters at|find authorized novels in webnovel|this chapter is updated by)[^\n]*""",
                replacement = "",
                isRegex = true,
                ignoreCase = true,
            ),
        )
    }

    /** Applies all enabled rules matching [titleKey] (or global rules) to [blocks], preserving span styles. */
    fun apply(blocks: List<NovelBlock>, rules: List<TextCleanupRule>, titleKey: String): List<NovelBlock> =
        applyAligned(blocks, rules, titleKey).filterNotNull()

    /**
     * Like [apply], but returns a list of the exact same size as [blocks] with `null` in place of
     * blocks emptied by cleanup, so callers can keep block indices aligned with originals and TTS.
     */
    internal fun applyAligned(blocks: List<NovelBlock>, rules: List<TextCleanupRule>, titleKey: String): List<NovelBlock?> {
        val active = rules.filter { it.enabled && it.pattern.isNotEmpty() && (it.titleKey == null || it.titleKey == titleKey) }
        if (active.isEmpty() || blocks.isEmpty()) return blocks
        val transformers: List<(String) -> String> = active.mapNotNull { rule ->
            if (rule.isRegex) {
                val options = if (rule.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                val regex = runCatching { Regex(rule.pattern, options) }.getOrNull() ?: return@mapNotNull null
                { input -> runCatching { regex.replace(input, rule.replacement) }.getOrDefault(input) }
            } else {
                { input -> input.replace(rule.pattern, rule.replacement, ignoreCase = rule.ignoreCase) }
            }
        }
        if (transformers.isEmpty()) return blocks
        return blocks.map { block ->
            when (block) {
                is NovelBlock.Paragraph -> {
                    val spans = transformSpans(block.spans, transformers)
                    if (spans.isEmpty()) null else block.copy(spans = spans)
                }
                is NovelBlock.Heading -> {
                    val spans = transformSpans(block.spans, transformers)
                    if (spans.isEmpty()) null else block.copy(spans = spans)
                }
                is NovelBlock.Image, NovelBlock.Divider -> block
            }
        }
    }

    private fun transformSpans(spans: List<Span>, transformers: List<(String) -> String>): List<Span> {
        val out = ArrayList<Span>(spans.size)
        for (span in spans) {
            var text = span.text
            for (fn in transformers) text = fn(text)
            if (text.isNotEmpty()) out += span.copy(text = text)
        }
        return if (out.all { it.text.isBlank() }) emptyList() else out
    }
}

/** Persists [TextCleanupRule]s in a small JSON file inside app storage. */
class TextCleanupStore(
    private val file: File,
    initialRules: List<TextCleanupRule> = loadRules(file),
) {
    private val lock = Any()
    private val _rules = MutableStateFlow(initialRules)
    val rules: StateFlow<List<TextCleanupRule>> = _rules.asStateFlow()

    private data class RuleKey(
        val pattern: String,
        val replacement: String,
        val isRegex: Boolean,
        val ignoreCase: Boolean,
        val titleKey: String?,
    )

    private fun TextCleanupRule.dedupKey() = RuleKey(pattern, replacement, isRegex, ignoreCase, titleKey)

    fun reload() {
        val loaded = loadRules(file)
        synchronized(lock) { _rules.value = loaded }
    }

    fun add(rule: TextCleanupRule) {
        update { it + rule }
    }

    fun addAll(newRules: List<TextCleanupRule>) {
        update { current ->
            val existingKeys = current.map { it.dedupKey() }.toSet()
            val toAdd = newRules.filter { it.dedupKey() !in existingKeys }
            current + toAdd
        }
    }

    fun toggle(id: String) {
        update { list -> list.map { if (it.id == id) it.copy(enabled = !it.enabled) else it } }
    }

    fun delete(id: String) {
        update { list -> list.filterNot { it.id == id } }
    }

    private fun update(transform: (List<TextCleanupRule>) -> List<TextCleanupRule>) {
        synchronized(lock) {
            val updated = transform(_rules.value)
            _rules.value = updated
            save(updated)
        }
    }

    private fun save(rules: List<TextCleanupRule>) {
        runCatching {
            val dir = file.parentFile?.apply { mkdirs() } ?: return@runCatching
            val arr = buildJsonArray {
                for (r in rules) {
                    addJsonObject {
                        put("id", r.id)
                        put("pattern", r.pattern)
                        put("replacement", r.replacement)
                        put("isRegex", r.isRegex)
                        put("ignoreCase", r.ignoreCase)
                        put("enabled", r.enabled)
                        if (r.titleKey != null) put("titleKey", r.titleKey)
                    }
                }
            }
            val tmp = File.createTempFile("cleanup_", ".tmp", dir)
            try {
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
    }

    companion object {
        internal fun loadRules(file: File): List<TextCleanupRule> {
            if (!file.isFile) return emptyList()
            return runCatching {
                val arr = Json.parseToJsonElement(file.readText()) as? JsonArray ?: return emptyList()
                arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val pattern = (o["pattern"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (pattern.isEmpty()) return@mapNotNull null
                    TextCleanupRule(
                        id = (o["id"] as? JsonPrimitive)?.contentOrNull?.ifEmpty { null } ?: UUID.randomUUID().toString(),
                        pattern = pattern,
                        replacement = (o["replacement"] as? JsonPrimitive)?.contentOrNull.orEmpty(),
                        isRegex = (o["isRegex"] as? JsonPrimitive)?.booleanOrNull ?: false,
                        ignoreCase = (o["ignoreCase"] as? JsonPrimitive)?.booleanOrNull ?: true,
                        enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
                        titleKey = (o["titleKey"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() },
                    )
                }
            }.getOrDefault(emptyList())
        }
    }
}
