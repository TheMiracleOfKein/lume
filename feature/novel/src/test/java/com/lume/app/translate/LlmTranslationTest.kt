package com.lume.app.translate

import com.lume.app.llm.AiFeature
import com.lume.app.llm.ChatOptions
import com.lume.app.llm.LlmClient
import com.lume.app.llm.LlmConfig
import com.lume.app.llm.LlmPreset
import com.lume.app.llm.LlmUsage
import com.lume.app.llm.chatBody
import com.lume.app.llm.extractJsonObject
import com.lume.app.llm.llmError
import com.lume.app.llm.parseChat
import com.lume.app.llm.parseModels
import com.lume.app.llm.refusedParams
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LlmTranslationTest {
    @Test
    fun configNeedsKeyAndModel() {
        assertNull(LlmConfig.from("openrouter", null, null, emptyMap()))
        val c = LlmConfig.from("openrouter", null, null, mapOf("openrouter" to "k"))!!
        assertEquals("https://openrouter.ai/api/v1", c.baseUrl)
        assertEquals("google/gemini-2.5-flash", c.model)
        // Without a picked model, a service uses its fallback default.
        assertEquals("gpt-4.1-mini", LlmConfig.from("openai", null, null, mapOf("openai" to "k"))!!.model)
        // A custom server has no automatic model before a check.
        assertNull(LlmConfig.from("custom", "http://10.0.0.1/v1", null, emptyMap()))
        assertEquals("gpt-x", LlmConfig.from("openai", null, " gpt-x ", mapOf("openai" to "k"))!!.model)
        // Strips "models/" prefix from pasted model ids.
        assertEquals("gemini-2.5-flash", LlmConfig.from("gemini", null, "models/gemini-2.5-flash", mapOf("gemini" to "k"))!!.model)
    }

    @Test
    fun customServerNeedsAnAddressAndAcceptsOptionalKey() {
        assertNull(LlmConfig.from("custom", null, "llama3", emptyMap()))
        assertNull(LlmConfig.from("custom", "localhost:11434", "llama3", emptyMap()))
        val c = LlmConfig.from("custom", "http://192.168.1.5:11434/v1/", "llama3", emptyMap())!!
        assertEquals("http://192.168.1.5:11434/v1", c.baseUrl)
        assertNull(c.key)
        assertEquals(LlmPreset.Custom, c.preset)
        // Strips full endpoint suffixes when pasted by the user.
        val stripped = LlmConfig.from("custom", "https://proxy.example/v1/chat/completions", "qwen3", mapOf("custom" to "sk-local"))!!
        assertEquals("https://proxy.example/v1", stripped.baseUrl)
        assertEquals("sk-local", stripped.key)
    }

    @Test
    fun unknownPresetFallsBackToOpenRouter() {
        assertEquals(LlmPreset.OpenRouter, LlmPreset.fromId("gone"))
        assertEquals(LlmPreset.OpenRouter, LlmPreset.fromId(null))
    }

    private fun body(preset: LlmPreset, model: String, json: Boolean = true, maxTokens: Int? = 900, dropped: Set<String> = emptySet()) =
        Json.parseToJsonElement(chatBody(preset, model, "sys", "usr", ChatOptions(json, 0.3, maxTokens), dropped)).jsonObject

    @Test
    fun chatBodyAsksForJson() {
        val body = body(LlmPreset.DeepSeek, "m")
        assertEquals("m", body["model"]!!.jsonPrimitive.content)
        val messages = body["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("usr", messages[1].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("json_object", body["response_format"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("900", body["max_tokens"]!!.jsonPrimitive.content)
        assertEquals("0.3", body["temperature"]!!.jsonPrimitive.content)
        assertFalse(body.containsKey("reasoning_effort"))
        val plain = body(LlmPreset.DeepSeek, "m", json = false, maxTokens = null)
        assertFalse(plain.containsKey("response_format"))
        assertFalse(plain.containsKey("max_tokens"))
    }

    @Test
    fun chatBodyFitsEachService() {
        // OpenAI's reasoning models: no temperature, the cap under its new name, the least thinking.
        val gpt5 = body(LlmPreset.OpenAI, "gpt-5-mini")
        assertFalse(gpt5.containsKey("temperature"))
        assertFalse(gpt5.containsKey("max_tokens"))
        assertEquals("900", gpt5["max_completion_tokens"]!!.jsonPrimitive.content)
        assertEquals("minimal", gpt5["reasoning_effort"]!!.jsonPrimitive.content)
        val mini = body(LlmPreset.OpenAI, "gpt-4.1-mini")
        assertTrue(mini.containsKey("temperature"))
        assertFalse(mini.containsKey("reasoning_effort"))
        assertEquals("none", body(LlmPreset.Gemini, "gemini-2.5-flash")["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals("low", body(LlmPreset.Gemini, "gemini-3.8-flash")["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals("low", body(LlmPreset.Gemini, "gemini-2.5-pro")["reasoning_effort"]!!.jsonPrimitive.content)
        assertFalse(body(LlmPreset.Gemini, "gemini-1.5-flash").containsKey("reasoning_effort"))
        val or = body(LlmPreset.OpenRouter, "deepseek/deepseek-chat-v3-0324")
        assertEquals("none", or["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("true", or["usage"]!!.jsonObject["include"]!!.jsonPrimitive.content)
        // What a service refused once is left out.
        val without = body(LlmPreset.OpenRouter, "x", dropped = setOf("reasoning", "response_format"))
        assertFalse(without.containsKey("reasoning"))
        assertFalse(without.containsKey("response_format"))
        assertTrue(without.containsKey("usage"))
    }

    @Test
    fun refusedParametersAreFoundInTheError() {
        val sent = chatBody(LlmPreset.OpenAI, "gpt-5-mini", "s", "u", ChatOptions(true, 0.3, 100))
        assertEquals(
            setOf("reasoning_effort"),
            refusedParams(sent, """{"error":{"message":"Unsupported value: 'reasoning_effort' does not support 'minimal' with this model."}}"""),
        )
        // Gemini reports reasoning_effort rejections as "Thinking level ..." without naming reasoning_effort.
        val geminiSent = chatBody(LlmPreset.Gemini, "gemini-3.8-flash", "s", "u", ChatOptions(true, 0.3, 100))
        assertEquals(
            setOf("reasoning_effort"),
            refusedParams(geminiSent, """{"error":{"message":"Thinking level MINIMAL is not supported for this model. Please retry with other thinking level."}}"""),
        )
        // A parameter that wasn't sent isn't counted, even when the error names it.
        val plain = chatBody(LlmPreset.DeepSeek, "m", "s", "u", ChatOptions(false, 0.3, 100))
        assertEquals(
            emptySet<String>(),
            refusedParams(plain, "Thinking level MINIMAL is not supported for this model."),
        )
        assertEquals(
            setOf("max_tokens"),
            refusedParams(plain, "Unsupported parameter: 'max_tokens' is not supported with this model. Use 'max_completion_tokens' instead."),
        )
        assertEquals(emptySet<String>(), refusedParams(plain, "messages: too long"))
    }

    @Test
    fun clientDropsRefusedParametersAndRetriesABusyService() = runBlocking {
        val bodies = mutableListOf<String>()
        val answers = ArrayDeque(
            listOf(
                400 to """{"error":{"message":"Unsupported parameter: 'max_tokens'"}}""",
                429 to """{"error":{"message":"slow down"}}""",
                200 to """{"choices":[{"message":{"content":"ok"},"finish_reason":"stop"}],"usage":{"prompt_tokens":12,"completion_tokens":3}}""",
            ),
        )
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            bodies += buffer.readUtf8()
            val (code, text) = answers.removeFirst()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .header("Retry-After", "0")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val used = mutableListOf<Pair<AiFeature, LlmUsage>>()
        val client = LlmClient(http, LlmConfig(LlmPreset.Custom, "http://local/v1", "refuse-test-model", null)) { f, u -> used += f to u }
        val answer = client.chat("s", "u", json = false, maxTokens = 50, feature = AiFeature.Recap)
        assertEquals("ok", answer.content)
        assertEquals(3, bodies.size)
        assertTrue(bodies[0].contains("max_tokens"))
        assertFalse(bodies[1].contains("max_tokens"))
        assertEquals(listOf(AiFeature.Recap to LlmUsage(12, 3, null)), used)
    }

    @Test
    fun readsChatAnswers() {
        val a = parseChat("""{"choices":[{"message":{"role":"assistant","content":"{\"paragraphs\":[]}"},"finish_reason":"stop"}]}""")
        assertEquals("{\"paragraphs\":[]}", a.content)
        assertFalse(a.truncated)
        assertNull(a.usage)
        assertTrue(parseChat("""{"choices":[{"message":{"content":"{\"para"},"finish_reason":"length"}]}""").truncated)
        val withUsage = parseChat("""{"choices":[{"message":{"content":"x"}}],"usage":{"prompt_tokens":100,"completion_tokens":20,"cost":0.00042}}""")
        assertEquals(LlmUsage(100, 20, 0.00042), withUsage.usage)
    }

    @Test(expected = IOException::class)
    fun anErrorInsideA200IsAnError() {
        parseChat("""{"error":{"message":"Provider returned error","code":502}}""")
    }

    @Test
    fun errorsSayWhatToDo() {
        assertTrue(llmError(401, "{}").message!!.contains("key"))
        assertTrue(llmError(402, """{"error":{"message":"Insufficient credits"}}""").message!!.contains("Insufficient credits"))
        assertTrue(llmError(400, """[{"error":{"message":"Invalid argument"}}]""").message!!.contains("Invalid argument"))
        assertTrue(llmError(404, """{"detail":"Model not found"}""").message!!.contains("Model not found"))
        assertTrue(llmError(429, "").message!!.contains("limiting"))
        assertEquals("AI service: HTTP 500", llmError(500, "<html>").message)
    }

    @Test
    fun readsModelsWithOpenRouterPrices() {
        val models = parseModels(
            """{"data":[
                {"id":"b/model","name":"B","pricing":{"prompt":"0.0000003","completion":"0.0000025"}},
                {"id":"a/free","name":"A","pricing":{"prompt":"0","completion":"0"}},
                {"id":"c/plain"},
                {"id":"c/plain"}
            ]}""",
        )
        assertEquals(listOf("a/free", "b/model", "c/plain"), models.map { it.id })
        assertEquals(0.3, models[1].promptPrice!!, 1e-9)
        assertEquals(2.5, models[1].completionPrice!!, 1e-9)
        assertEquals(0.0, models[0].promptPrice!!, 0.0)
        assertNull(models[2].promptPrice)
    }

    @Test
    fun readsNativeGoogleAndOllamaModelLists() {
        val google = parseModels(
            """{"models":[
                {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","supportedGenerationMethods":["generateContent"]},
                {"name":"models/text-embedding-004","displayName":"Embedding","supportedGenerationMethods":["embedContent"]}
            ]}""",
        )
        assertEquals(listOf("gemini-2.5-flash"), google.map { it.id })
        assertEquals("Gemini 2.5 Flash", google.first().name)

        val ollama = parseModels("""{"models":[{"name":"qwen3:14b","model":"qwen3:14b"},{"name":"llama3.2:latest"}]}""")
        assertEquals(listOf("llama3.2:latest", "qwen3:14b"), ollama.map { it.id })

        val bareArray = parseModels("""[{"id":"my-local-llm"}]""")
        assertEquals(listOf("my-local-llm"), bareArray.map { it.id })
    }

    @Test
    fun modelsFallsBackToGoogleNativeAndOllamaTags() = runBlocking {
        val urls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            urls += url
            val (code, text) = when {
                url.endsWith("/v1beta/openai/models") -> 500 to """{"error":{"message":"unavailable"}}"""
                url.contains("/v1beta/models") -> {
                    assertEquals("g-key", chain.request().header("x-goog-api-key"))
                    200 to """{"models":[{"name":"models/gemini-3-flash","displayName":"Gemini 3 Flash","supportedGenerationMethods":["generateContent"]}]}"""
                }
                url == "http://local:11434/v1/models" -> 404 to """{"error":"not found"}"""
                url == "http://local:11434/api/tags" -> 200 to """{"models":[{"name":"qwen3:8b"}]}"""
                else -> 404 to "{}"
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }.build()

        val gModels = LlmClient(http, LlmConfig(LlmPreset.Gemini, LlmPreset.Gemini.baseUrl!!, "gemini-2.5-flash", "g-key")).models()
        assertEquals(listOf("gemini-3-flash"), gModels.map { it.id })

        val cModels = LlmClient(http, LlmConfig(LlmPreset.Custom, "http://local:11434/v1", "m", null)).models()
        assertEquals(listOf("qwen3:8b"), cModels.map { it.id })
    }

    @Test
    fun findsJsonInFencesAndChatter() {
        assertEquals("1", extractJsonObject("{\"a\":1}")["a"]!!.jsonPrimitive.content)
        assertEquals("2", extractJsonObject("```json\n{\"a\":2}\n```")["a"]!!.jsonPrimitive.content)
        assertEquals("3", extractJsonObject("Here you go: {\"a\":3} Hope it helps")["a"]!!.jsonPrimitive.content)
    }

    @Test(expected = IOException::class)
    fun noJsonIsAnError() {
        extractJsonObject("Sorry, I can't help with that.")
    }

    @Test
    fun parsesDelimitedBlocksAndTerms() {
        val t = parseLlmTranslation(
            """
            [0] Кирито пришёл в таверну.
            [1] <b>Привет</b>, — сказал он.
            [TERMS]
            Asuna = Асуна | character
            Iron Sect -> Железная Секта | group
            """.trimIndent(),
        )
        assertEquals(mapOf(0 to "Кирито пришёл в таверну.", 1 to "<b>Привет</b>, — сказал он."), t.paragraphs)
        assertEquals(
            listOf(
                SuggestedTerm("Asuna", "Асуна", "character"),
                SuggestedTerm("Iron Sect", "Железная Секта", "group"),
            ),
            t.terms,
        )
    }

    @Test
    fun parsesJsonFallbackWhenModelReturnsJson() {
        val t = parseLlmTranslation(
            """{"paragraphs":[{"id":1,"html":"<b>Б</b>"},{"id":"0","html":"Кирито пришёл."}],
               "terms":[{"source":"Asuna","target":"Асуна","kind":"character"},{"source":"x"}]}""",
        )
        assertEquals(mapOf(0 to "Кирито пришёл.", 1 to "<b>Б</b>"), t.paragraphs)
        assertEquals(listOf(SuggestedTerm("Asuna", "Асуна", "character")), t.terms)
    }

    @Test
    fun systemPromptCachesStyleAndCoreGlossary() {
        val s = systemPrompt(
            "en",
            "ru",
            "keep -san",
            coreGlossary = listOf(SuggestedTerm("Kirito", "Кирито", "character")),
        )
        assertTrue(s.contains("from English into Russian"))
        assertTrue(s.contains("keep -san"))
        assertTrue(s.contains("Kirito -> Кирито (character)"))
        assertFalse(systemPrompt("en", "ru", null).contains("Style guide:"))
    }

    @Test
    fun userPromptCarriesExtraGlossaryAndPrevious() {
        val p = userPrompt(
            listOf(3 to "Hi Kirito"),
            extraGlossary = listOf(SuggestedTerm("Asuna", "Асуна", "character")),
            previous = listOf("Раньше."),
        )
        assertTrue(p.contains("Asuna -> Асуна"))
        assertTrue(p.contains("> Раньше."))
        assertTrue(p.contains("[3] Hi Kirito"))
        assertFalse(userPrompt(listOf(0 to "x")).contains("glossary"))
    }

    @Test
    fun partialTruncationRecoversCompletedParagraphsInsteadOfWastingAll() = runBlocking {
        val calls = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            val user = Json.parseToJsonElement(buffer.readUtf8()).jsonObject["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content
            calls += user
            val (content, finish) = if (calls.size == 1) {
                "[0] Первый абзац.\n[1] Второй абзац.\n[2] Третий оборва" to "length"
            } else {
                "[2] Третий абзац целиком." to "stop"
            }
            val reply = buildJsonObject {
                putJsonArray("choices") {
                    addJsonObject {
                        putJsonObject("message") { put("content", content) }
                        put("finish_reason", finish)
                    }
                }
            }.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val provider = LlmProvider(LlmClient(http, LlmConfig(LlmPreset.Custom, "http://local/v1", "m", null)), emptyList(), emptyList(), null)
        val out = provider.translate("en", "ru", listOf("First.", "Second.", "Third."))
        assertEquals(listOf("Первый абзац.", "Второй абзац.", "Третий абзац целиком."), out)
        assertEquals(2, calls.size)
        assertFalse(calls[1].contains("[0]"))
        assertTrue(calls[1].contains("[2] Third."))
    }

    @Test
    fun newTermsExtractedDuringTranslationArePassedInLaterRequests() = runBlocking {
        val sent = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            val user = Json.parseToJsonElement(buffer.readUtf8()).jsonObject["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonPrimitive.content
            sent += user
            val content = if (sent.size == 1) {
                "[0] Кирито встретил Кляйна.\n[TERMS]\nKlein-san = Кляйн-сан | character"
            } else {
                "[0] Кляйн помахал Эгилю."
            }
            val reply = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", content) } } }
            }.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val glossary = listOf("Kirito" to "Кирито", "Agil" to "Эгиль").map { (s, t) ->
            com.lume.app.data.db.GlossaryTermEntity("src", "t", s, t)
        }
        val saved = mutableListOf<SuggestedTerm>()
        val provider = LlmProvider(LlmClient(http, LlmConfig(LlmPreset.Custom, "http://local/v1", "m", null)), glossary, emptyList(), null) { saved += it }
        provider.translate("en", "ru", listOf("Kirito met Klein-san."))
        provider.translate("en", "ru", listOf("Klein waved at Agil."))
        assertEquals(listOf(SuggestedTerm("Klein", "Кляйн", "character")), saved)
        assertTrue(sent[1].contains("Klein -> Кляйн"))
        assertTrue(provider.lastTranslated().last().contains("Кляйн"))
    }

    @Test
    fun keepsOnlyNewNamesFromTheText() {
        val original = "Asuna met Klein at the Town of Beginnings. The sword shone. Kirito laughed."
        val found = listOf(
            SuggestedTerm(" Asuna ", "Асуна", "Character"), // kept, trimmed, kind normalised
            SuggestedTerm("asuna", "Асуна", "character"), // duplicate
            SuggestedTerm("Klein", "Кляйн", "wizard"), // kept, unknown kind dropped
            SuggestedTerm("sword", "меч", "item"), // not a name
            SuggestedTerm("Kirito", "Кирито", "character"), // already in the glossary
            SuggestedTerm("Aincrad", "Айнкрад", "place"), // not in these paragraphs
            SuggestedTerm("Town", "Город", "place"), // a word inside the text is fine
            SuggestedTerm("Beginnings", "", "place"), // empty translation
            SuggestedTerm("Asu", "Асу", "character"), // only part of a word
        )
        val kept = filterSuggestions(found, original, setOf("kirito"))
        assertEquals(listOf(SuggestedTerm("Asuna", "Асуна", "character"), SuggestedTerm("Klein", "Кляйн", null), SuggestedTerm("Town", "Город", "place")), kept)
    }

    @Test
    fun formsOfOneNameBecomeOneTerm() {
        val original = "Yu San A-san bowed. \"Yu San A,\" said Lin. Yu San A's sword fell. Elder Mo-sama nodded."
        val found = listOf(
            SuggestedTerm("Yu San A", "Ю Сан А", "character"),
            SuggestedTerm("Yu San A-san", "Ю Сан А-сан", "character"),
            SuggestedTerm("Yu San A's", "Ю Сан А", "character"),
            SuggestedTerm("Mo-sama", "Мо-сама", "character"), // only the honorific form: kept as its base
            SuggestedTerm("Lin-san", "Лин-сан", "character"), // the base is known
        )
        val kept = filterSuggestions(found, original, setOf("lin"))
        assertEquals(listOf(SuggestedTerm("Yu San A", "Ю Сан А", "character"), SuggestedTerm("Mo", "Мо", "character")), kept)
    }

    @Test
    fun cjkNamesNeedNoWordBreaks() {
        val kept = filterSuggestions(listOf(SuggestedTerm("林风", "Лин Фэн", "character")), "林风走进了大厅。", emptySet())
        assertEquals(1, kept.size)
    }

    @Test
    fun cachedMarksSurviveGlossaryReordering() {
        val before = listOf(GlossaryEntry("Kirito", "Кирито"), GlossaryEntry("Asuna", "Асуна"))
        val html = "<span data-g=\"1\">Асуна</span> и <b><span data-g=\"0\">Кирито</span></b>"
        val stored = TranslationMarkup.marksToSources(html, before)
        assertFalse(stored.contains("data-g=\""))
        // A new term sorted first shifts every number.
        val after = listOf(GlossaryEntry("Agil", "Эгиль"), GlossaryEntry("Asuna", "Асуна Юки"), GlossaryEntry("Kirito", "Кирито"))
        val restored = TranslationMarkup.sourcesToMarks(stored, after)
        assertEquals("Асуна Юки и Кирито", TranslationMarkup.spans(restored, after).joinToString("") { it.text })
        // A removed term keeps the words the engine wrote.
        val without = listOf(GlossaryEntry("Kirito", "Кирито"))
        assertEquals("Асуна и Кирито", TranslationMarkup.spans(TranslationMarkup.sourcesToMarks(stored, without), without).joinToString("") { it.text })
    }

    @Test
    fun polishSystemPromptCarriesRussianRulesCodexAndGlossaryWithoutTermExtraction() {
        val s = polishSystemPrompt(
            lang = "ru",
            style = "ГГ говорит грубовато",
            coreGlossary = listOf(SuggestedTerm("Лин Фен", "Линь Фэн", "character")),
            codexCharacters = listOf("Линь Фэн: Главный герой, мужчина, мечник"),
        )
        assertTrue(s.contains("literary editor"))
        assertTrue(s.contains("Keep the text in Russian"))
        assertTrue(s.contains("For Russian:"))
        assertTrue(s.contains("ГГ говорит грубовато"))
        assertTrue(s.contains("Линь Фэн: Главный герой, мужчина, мечник"))
        assertTrue(s.contains("Лин Фен -> Линь Фэн (character)"))
        assertFalse(s.contains("[TERMS]"))
    }

    @Test
    fun codexCharacterLinesFilterAndPrioritizeCharacters() {
        fun entry(id: Long, name: String, kind: String, score: Double, note: String? = null, summary: String? = null) =
            com.lume.app.data.db.CodexEntryWithAliases(
                entry = com.lume.app.data.db.CodexEntryEntity(
                    id = id,
                    sourceId = "s",
                    titleId = "t",
                    name = name,
                    kind = kind,
                    note = note,
                    summary = summary,
                    importanceScore = score,
                ),
                aliases = emptyList(),
            )
        val lines = codexCharacterLines(
            listOf(
                entry(1, "Таверна", "place", 99.0, note = "Старая таверна"),
                entry(2, "Асуна", "character", 10.0, summary = "Фехтовальщица, девушка"),
                entry(3, "Кирито", "character", 25.0, note = "Главный герой, парень", summary = "Игнорируется при наличии заметки"),
            ),
        )
        assertEquals(
            listOf("Кирито: Главный герой, парень", "Асуна: Фехтовальщица, девушка"),
            lines,
        )
    }

    @Test
    fun polishProviderUsesDistinctCacheIdFeatureTemperatureAndSkipsTermExtraction() = runBlocking {
        val requests = mutableListOf<JsonObject>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            requests += Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            val content = "[0] Он взял свой меч и вышел.\n[TERMS]\nМеч = Клинок | item"
            val reply = buildJsonObject {
                putJsonArray("choices") { addJsonObject { putJsonObject("message") { put("content", content) } } }
                putJsonObject("usage") { put("prompt_tokens", 40); put("completion_tokens", 15) }
            }.toString()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(reply.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val usage = mutableListOf<AiFeature>()
        val client = LlmClient(http, LlmConfig(LlmPreset.Custom, "http://local/v1", "m", null)) { f, _ -> usage += f }
        val suggested = mutableListOf<SuggestedTerm>()
        val translateProvider = LlmProvider(client, emptyList(), emptyList(), null, mode = LlmTaskMode.Translate)
        val polishProvider = LlmProvider(
            client = client,
            glossary = emptyList(),
            knownSources = emptyList(),
            style = null,
            extractTerms = true,
            mode = LlmTaskMode.Polish,
            codexCharacters = listOf("Кирито: Парень, мечник"),
            onTerms = { suggested += it },
        )
        assertTrue(polishProvider.cacheId.contains(":polish"))
        assertFalse(translateProvider.cacheId.contains(":polish"))
        assertTrue(answerTokens(4_000, "ru", "ru") < answerTokens(4_000, "en", "ru"))

        val out = polishProvider.translate("ru", "ru", listOf("Он взяла его свой меч и вышли."))
        assertEquals(listOf("Он взял свой меч и вышел."), out)
        assertTrue(suggested.isEmpty())
        assertEquals(listOf(AiFeature.Polish), usage)
        assertEquals("0.2", requests.single()["temperature"]!!.jsonPrimitive.content)
        val sys = requests.single()["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
        assertTrue(sys.contains("Кирито: Парень, мечник"))
        assertTrue(sys.contains("Keep the text in Russian"))
    }

    @Test
    fun bracketedNumbersInsideParagraphDoNotSplitWhenAllowedIdsSet() {
        val raw = """
            [0] Система показала сообщение:
            [100] Золотых монет получено.
            [0] Продолжение первого абзаца.
            [1] Второй абзац.
        """.trimIndent()
        val parsed = parseLlmTranslation(raw, allowedIds = setOf(0, 1))
        assertEquals(2, parsed.paragraphs.size)
        assertTrue(parsed.paragraphs[0]!!.contains("[100] Золотых монет получено."))
        assertTrue(parsed.paragraphs[0]!!.contains("[0] Продолжение первого абзаца."))
        assertEquals("Второй абзац.", parsed.paragraphs[1])
    }
}
