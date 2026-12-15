package com.beixiaoguo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger

class CoreCatalogTest {
    @Test fun hardKeysAreSourceScoped() {
        assertNotEquals(ContentIdentity.hardWorkKey("a", "42"), ContentIdentity.hardWorkKey("b", "42"))
        assertNotEquals(ContentIdentity.hardEpisodeKey("a", "ep1"), ContentIdentity.hardEpisodeKey("b", "ep1"))
    }
    @Test fun softDedupIsConservative() {
        assertEquals(ContentIdentity.softDedupKey(" 重生后，我成了总裁！ ", 24),
            ContentIdentity.softDedupKey("重生后，我成了总裁", 24))
        assertNotEquals(ContentIdentity.softDedupKey("同名短剧", 24), ContentIdentity.softDedupKey("同名短剧", 25))
        assertEquals("", ContentIdentity.softDedupKey("同名但集数未知", 0))
    }

    @Test fun sourceReportedEpisodeCountWinsOverOnlyPlayableEpisodes() {
        assertEquals(60, EpisodeCountResolution.resolve(reported = 60, parsedPlayableEpisodes = 12, fallback = 48))
        assertEquals(12, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 12, fallback = 48))
        assertEquals(48, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 0, fallback = 48))
        assertEquals(0, EpisodeCountResolution.resolve(reported = 0, parsedPlayableEpisodes = 0, fallback = 0))
    }

    @Test fun shortRankGroupIdsKeepContentAndBoardBoundTogether() {
        val id = ShortRankGroupId.encode("human", "human_hot_play")
        assertEquals(ShortRankGroupSelection("human", "human_hot_play"), ShortRankGroupId.decode(id))
        assertEquals(ShortRankGroupSelection("all", ""), ShortRankGroupId.decode(ShortRankGroupId.encode("all", "")))
        assertEquals(null, ShortRankGroupId.decode("7224069876808155173"))
    }

    @Test fun detailLoadCoordinatorDeduplicatesCachesAndSurvivesWaiterCancellation() = runBlocking {
        var now = 1_000L
        val requests = AtomicInteger()
        val release = CompletableDeferred<String>()
        val coordinator = DetailLoadCoordinator<String>(
            ttlMs = 30_000L,
            maxEntries = 4,
            clockMs = { now }
        )
        val first = async {
            coordinator.load("work-1", cacheable = { it.isNotBlank() }) {
                requests.incrementAndGet()
                release.await()
            }
        }
        val second = async {
            coordinator.load("work-1", cacheable = { it.isNotBlank() }) {
                requests.incrementAndGet()
                "unexpected second request"
            }
        }
        withTimeout(3_000L) {
            while (requests.get() == 0) delay(5L)
        }
        assertEquals(1, requests.get())
        first.cancelAndJoin()
        release.complete("loaded-detail")
        assertEquals("loaded-detail", second.await())
        assertEquals("loaded-detail", coordinator.load("work-1") {
            requests.incrementAndGet()
            "cached-detail-miss"
        })
        assertEquals(1, requests.get())
        now += 30_001L
        assertEquals("fresh-detail", coordinator.load("work-1") {
            requests.incrementAndGet()
            "fresh-detail"
        })
        assertEquals(2, requests.get())
    }

    @Test fun detailDiagnosticSummaryContainsOnlyPayloadSizeAndDigest() {
        val privateDescription = "PRIVATE_DETAIL_TEXT_" + "x".repeat(20_000)
        val raw = """{"id":"work-1","title":"demo","description":"$privateDescription","video_list":[{"url":"https://cdn.example.invalid/video.mp4?n80_tk=private-token"}]}"""

        val summary = detailDiagnosticSummary(raw)

        assertTrue(summary.startsWith("detailPayload=json bytes="))
        assertTrue(summary.contains("sha256="))
        assertFalse(summary.contains("PRIVATE_DETAIL_TEXT"))
        assertFalse(summary.contains("private-token"))
        assertFalse(summary.contains("video_list"))
        assertTrue(summary.length < 128)
    }

    @Test fun rankGroupFallbackIsOnlyForTheKnownCoreTreeParserError() {        assertTrue(RankGroupFallbackPolicy.shouldFallback("beixiaoguo:catalog.rank_groups.tree:protocol"))
        assertTrue(RankGroupFallbackPolicy.shouldFallback("beixiaoguo:catalog.rank_groups.tress:protocol"))
        assertFalse(RankGroupFallbackPolicy.shouldFallback("HTTP timeout while loading catalog.rank_groups"))
        assertEquals(listOf(ShortRankGroupId.encode("all", "all_hot")), RankGroupFallbackPolicy.fallbackGroups().map { it.id })
        assertTrue(RankGroupFallbackPolicy.fallbackGroups().all { it.isFallback })
    }

    @Test fun shortSearchExpansionOnlyRunsForEmptyFirstPageAndMatchingSuggestions() {
        assertTrue(CatalogSearchExpansion.shouldExpand("伪人", "", emptyList()))
        assertFalse(CatalogSearchExpansion.shouldExpand("伪人", "cursor", emptyList()))
        assertFalse(CatalogSearchExpansion.shouldExpand("伪人", "", listOf(WorkCard("1", "伪人降临"))))
        assertEquals(
            listOf("伪人降临", "降临伪人"),
            CatalogSearchExpansion.matchingTerms("伪人", listOf("伪人降临", "降临伪人", "其他剧名", "伪人降临"))
        )
        assertEquals(
            3,
            CatalogSearchExpansion.matchingTerms("小", listOf("小猫", "小狗", "小山", "小海", "小鱼")).size
        )
    }

    @Test fun seasonOrderNumbersFullTitleRowsAndTreatsUnnumberedSeasonAsFirst() {
        val seasons = listOf(
            WorkCard(id = "s2", title = "伪人降临第二季"),
            WorkCard(id = "s1", title = "伪人降临"),
            WorkCard(id = "s3", title = "伪人降临第三季"),
        )
        assertEquals(listOf("s1", "s2", "s3"), CatalogSeasonOrder.order(seasons).map { it.id })
    }

    @Test fun searchPageParserReadsCoreCatalogPageAndCursor() {
        val page = CatalogSearchPayloadParser.parsePage(
            """{"items":[{"id":"42","title":"测试短剧","cover_url":"https://img.invalid/a.jpg","episode_count":24}],"cursor":"30","has_more":true}"""
        )
        assertEquals(1, page.items.size)
        assertEquals("42", page.items.single().id)
        assertEquals("测试短剧", page.items.single().title)
        assertEquals(24, page.items.single().episodeCount)
        assertEquals("30", page.cursor)
        assertTrue(page.hasMore)
    }

    @Test fun searchPageParserKeepsValidItemsWhenHasMoreHasNoCursor() {
        val page = CatalogSearchPayloadParser.parsePage(
            """{"items":[{"id":"91","title":"伪人降临"}],"has_more":true}"""
        )
        assertEquals("91", page.items.single().id)
        assertFalse(page.hasMore)
        assertEquals("", page.cursor)
    }

    @Test fun searchPageParserSupportsWrappedAndDirectArrayPayloads() {
        val wrapped = CatalogSearchPayloadParser.parsePage(
            """{"success":true,"data":{"data":{"items":[{"series_id":"73","series_title":"套壳结果"}],"has_more":false}}}"""
        )
        assertEquals("73", wrapped.items.single().id)
        assertFalse(wrapped.hasMore)
        val direct = CatalogSearchPayloadParser.parsePage(
            """[{"id":"81","name":"数组结果"}]"""
        )
        assertEquals("数组结果", direct.items.single().title)
    }

    @Test fun searchPageParserDoesNotSilentlyAcceptMalformedResultRows() {
        val error = runCatching {
            CatalogSearchPayloadParser.parsePage("""{"items":[{"id":"42","cover_url":"https://img.invalid/a.jpg"}]}""")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }

    @Test fun searchPageParserSkipsEmptyOuterArraysForNestedUsableShortPlayResults() {
        val page = CatalogSearchPayloadParser.parsePage(
            """{"items":[],"data":{"items":[],"result":{"series_list":[{"series_id_str":"723","video_title":"嵌套可用结果","cover_url":"https://img.invalid/723.jpg"},{"series_id":"724","series_title":"第二部结果"}],"cursor":"12","has_more":true}}}"""
        )

        assertEquals(listOf("723", "724"), page.items.map { it.id })
        assertEquals("嵌套可用结果", page.items.first().title)
        assertEquals("12", page.cursor)
        assertTrue(page.hasMore)
    }

    @Test fun searchPageParserChoosesMostCompleteRecognizedResultArray() {
        val page = CatalogSearchPayloadParser.parsePage(
            """{"items":[{"id":"empty-metadata","title":"metadata only"}],"data":{"results":[{"series_id":"91","series_title":"真实结果一"},{"series_id":"92","series_title":"真实结果二"},{"series_id":"93","series_title":"真实结果三"}],"cursor":"3","has_more":false}}"""
        )

        assertEquals(listOf("91", "92", "93"), page.items.map { it.id })
        assertFalse(page.hasMore)
        assertEquals("", page.cursor)
    }

    @Test fun hotSearchParserReadsRustGuessesBoardsAndTopics() {
        val terms = CatalogSearchPayloadParser.parseTerms(
            """{"guesses":[{"title":"热门猜剧"}],"boards":[{"name":"热门榜","items":[{"title":"榜单短剧"}],"topics":[{"title":"话题展示名","query":"话题搜索词"}]}]}"""
        )
        assertTrue(terms.contains("热门猜剧"))
        assertTrue(terms.contains("榜单短剧"))
        assertTrue(terms.contains("话题搜索词"))
        assertFalse(terms.contains("话题展示名"))
    }

    @Test fun suggestionsParserSupportsDirectStringsAndDeduplicatesCaseInsensitively() {
        val terms = CatalogSearchPayloadParser.parseTerms("""["Alpha","alpha","测试剧"]""")
        assertEquals(listOf("Alpha", "测试剧"), terms)
    }


    @Test fun rankContentTabParserKeepsTheTwoLevelShortDramaHierarchy() {
        val tabs = CatalogSearchPayloadParser.parseRankContentTabs(
            """{"data":{"data":{"contents":[{"id":"short","name":"短剧","selected":true,"boards":[{"id":"hot","name":"热度榜","selected":true},{"id":"new","name":"新剧榜"}]}]}}}"""
        )
        assertEquals(1, tabs.size)
        assertEquals("短剧", tabs.single().name)
        assertTrue(tabs.single().selected)
        assertEquals(listOf("热度榜", "新剧榜"), tabs.single().boards.map { it.name })
        assertEquals(ShortRankGroupId.encode("short", "hot"), tabs.single().boards.first().groupId)
        assertTrue(tabs.single().boards.first().selected)
    }

    @Test fun rankContentTabParserReturnsAValidSelectorFallback() {
        val tabs = CatalogSearchPayloadParser.parseRankContentTabs("""{"data":{"contents":[]}}""")
        assertEquals(1, tabs.size)
        assertEquals("短剧", tabs.single().name)
        assertEquals(ShortRankGroupId.encode("all", "all_hot"), tabs.single().boards.single().groupId)
    }

    @Test fun hotSearchBoardParserPreservesRankedWorksAndHeat() {
        val boards = CatalogSearchPayloadParser.parseHotBoards(
            """{"data":{"boards":[{"name":"热度榜","items":[{"series_id":"42","series_title":"热搜短剧","position":3,"heat":"12.3万","cover_url":"https://img.invalid/42.jpg","episode_count":24}]}]}}"""
        )
        assertEquals(1, boards.size)
        assertEquals("热度榜", boards.single().name)
        assertEquals(1, boards.single().items.size)
        assertEquals("42", boards.single().items.single().card.id)
        assertEquals(3, boards.single().items.single().rank)
        assertEquals("12.3万", boards.single().items.single().score)
    }

    @Test fun searchPageParserTraversesPageAndSearchWrappersAndNestedBookInfo() {
        val page = CatalogSearchPayloadParser.parsePage(
            """{"data":{"search":{"page":{"book_data":[{"book_info":{"book_id":"47","book_name":"嵌套书目结果","cover_url":"https://img.invalid/47.jpg","episode_count":18}}],"cursor":"next-1","has_more":true}}}}"""
        )
        assertEquals(1, page.items.size)
        assertEquals("47", page.items.single().id)
        assertEquals("嵌套书目结果", page.items.single().title)
        assertEquals("https://img.invalid/47.jpg", page.items.single().coverUrl)
        assertEquals(18, page.items.single().episodeCount)
        assertEquals("next-1", page.cursor)
        assertTrue(page.hasMore)
    }


    @Test fun rankContentTabParserSkipsEmptyOuterContents() {
        val tabs = CatalogSearchPayloadParser.parseRankContentTabs(
            """{"contents":[],"data":{"contents":[{"id":"short","name":"短剧","boards":[{"id":"hot","name":"热度榜"}]}]}}"""
        )
        assertEquals(1, tabs.size)
        assertEquals("short", tabs.single().id)
        assertEquals("热度榜", tabs.single().boards.single().name)
    }

    @Test fun hotSearchBoardParserSkipsEmptyOuterBoardArray() {
        val boards = CatalogSearchPayloadParser.parseHotBoards(
            """{"boards":[],"data":{"boards":[{"name":"热搜榜","items":[{"series_id":"88","series_title":"真实热搜作品"}]}]}}"""
        )
        assertEquals(1, boards.size)
        assertEquals("88", boards.single().items.single().card.id)
    }

}
