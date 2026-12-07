package com.lume.app.data.bridge

import com.lume.app.domain.MediaKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossModeDiscoveryTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `parses AniList SOURCE novel relation for a manga`() {
        val response = """
            {
              "data": {
                "Media": {
                  "id": 105398,
                  "format": "MANGA",
                  "title": { "english": "Solo Leveling", "romaji": "Na Honjaman Level Up", "native": "나 혼자만 레벨업" },
                  "synonyms": ["Only I Level Up"],
                  "relations": {
                    "edges": [
                      {
                        "relationType": "ADAPTATION",
                        "node": {
                          "id": 151807,
                          "type": "ANIME",
                          "format": "TV",
                          "title": { "english": "Solo Leveling", "romaji": "Ore dake Level Up na Ken" },
                          "synonyms": []
                        }
                      },
                      {
                        "relationType": "ALTERNATIVE",
                        "node": {
                          "id": 999999,
                          "type": "MANGA",
                          "format": "NOVEL",
                          "title": { "english": "Solo Leveling Side Story", "romaji": null, "native": null },
                          "synonyms": []
                        }
                      },
                      {
                        "relationType": "SOURCE",
                        "node": {
                          "id": 105399,
                          "type": "MANGA",
                          "format": "NOVEL",
                          "title": { "english": "Solo Leveling", "romaji": "Na Honjaman Level Up", "native": "나 혼자만 레벨업" },
                          "synonyms": ["I Alone Level-Up"],
                          "coverImage": { "large": "https://s4.anilist.co/cover.jpg" },
                          "siteUrl": "https://anilist.co/manga/105399",
                          "isAdult": false
                        }
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val hosts = parseAniListRelations(json, response, targetKind = MediaKind.Novel)
        assertEquals(1, hosts.size)
        val related = hosts.single().related
        assertEquals(2, related.size)
        // SOURCE is prioritized before ALTERNATIVE; ANIME edge is skipped.
        assertEquals("105399", related[0].remoteId)
        assertEquals("SOURCE", related[0].relationType)
        assertEquals("Solo Leveling", related[0].title)
        assertTrue("I Alone Level-Up" in related[0].allNames)
        assertEquals("https://s4.anilist.co/cover.jpg", related[0].coverUrl)
        assertEquals("999999", related[1].remoteId)
    }

    @Test
    fun `parses AniList ADAPTATION manga relation from search for a novel`() {
        val response = """
            {
              "data": {
                "Page": {
                  "media": [
                    {
                      "id": 85135,
                      "format": "NOVEL",
                      "title": { "english": "Mushoku Tensei: Jobless Reincarnation", "romaji": "Mushoku Tensei" },
                      "synonyms": [],
                      "relations": {
                        "edges": [
                          {
                            "relationType": "ADAPTATION",
                            "node": {
                              "id": 85564,
                              "type": "MANGA",
                              "format": "MANGA",
                              "title": { "english": "Mushoku Tensei: Jobless Reincarnation", "romaji": "Mushoku Tensei" },
                              "synonyms": [],
                              "coverImage": { "large": "https://img/manga.jpg" },
                              "siteUrl": "https://anilist.co/manga/85564",
                              "isAdult": false
                            }
                          }
                        ]
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val hosts = parseAniListRelations(json, response, targetKind = MediaKind.Comics)
        assertEquals(1, hosts.size)
        val rel = hosts.single().related.single()
        assertEquals("85564", rel.remoteId)
        assertEquals("ADAPTATION", rel.relationType)
        assertEquals("AniList", rel.from)
    }

    @Test
    fun `parses Shikimori related novel and manga entries`() {
        val response = """
            [
              {
                "relation": "Adaptation",
                "relation_russian": "Адаптация",
                "anime": { "id": 500, "name": "Some Anime" },
                "manga": null
              },
              {
                "relation": "Adaptation",
                "relation_russian": "Адаптация",
                "anime": null,
                "manga": {
                  "id": 121496,
                  "name": "Solo Leveling",
                  "russian": "Поднятие уровня в одиночку",
                  "image": { "original": "/system/mangas/original/121496.jpg" },
                  "url": "/ranobe/121496-solo-leveling",
                  "kind": "light_novel"
                }
              },
              {
                "relation": "Sequel",
                "manga": {
                  "id": 999,
                  "name": "Ragnarok",
                  "kind": "light_novel"
                }
              }
            ]
        """.trimIndent()

        val novels = parseShikimoriRelated(json, response, targetKind = MediaKind.Novel)
        assertEquals(1, novels.size)
        val item = novels.single()
        assertEquals("121496", item.remoteId)
        assertEquals("Solo Leveling", item.title)
        assertEquals(listOf("Solo Leveling", "Поднятие уровня в одиночку"), item.allNames)
        assertEquals("https://shikimori.io/system/mangas/original/121496.jpg", item.coverUrl)
        assertEquals("https://shikimori.io/ranobe/121496-solo-leveling", item.url)

        // When targeting Comics, light_novel entries are ignored.
        assertTrue(parseShikimoriRelated(json, response, targetKind = MediaKind.Comics).isEmpty())
    }

    @Test
    fun `aniListRelationsSearchBody filters by source kind`() {
        val mangaQuery = aniListRelationsSearchBody(json, "Test", MediaKind.Comics)
        assertTrue(mangaQuery.contains("format_not_in:[NOVEL]"))
        val novelQuery = aniListRelationsSearchBody(json, "Test", MediaKind.Novel)
        assertTrue(novelQuery.contains("format_in:[NOVEL]"))
    }
}
