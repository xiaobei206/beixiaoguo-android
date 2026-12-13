package com.beixiaoguo.mobile.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.beixiaoguo.domain.WorkCard

enum class AppTab(val label: String) {
    FEED("推荐"),
    RANK("排行榜"),
    NEW("新剧"),
    SEARCH("搜索"),
    MINE("我的"),
}

sealed interface AppRoute {
    data class Series(val card: WorkCard) : AppRoute
}

class AppRouter {
    var tab by mutableStateOf(AppTab.FEED)
        private set
    private val stacks = AppTab.entries.associateWith { mutableStateListOf<AppRoute>() }

    var searchText by mutableStateOf("")
    var searchQuery by mutableStateOf("")

    fun path(target: AppTab): List<AppRoute> = stacks.getValue(target)
    val top: AppRoute? get() = stacks.getValue(tab).lastOrNull()
    val canGoBack: Boolean get() = stacks.getValue(tab).isNotEmpty() || tab != AppTab.FEED

    fun select(target: AppTab) {
        tab = target
    }

    fun reselect(target: AppTab) {
        if (tab != target) {
            tab = target
            return
        }
        stacks.getValue(target).clear()
    }

    fun openSeries(card: WorkCard) {
        val current = top as? AppRoute.Series
        if (current?.card?.hardKey == card.hardKey) return
        stacks.getValue(tab).add(AppRoute.Series(card))
    }

    fun submitSearch(raw: String) {
        val q = raw.trim()
        if (q.isEmpty()) return
        searchText = q
        searchQuery = q
    }

    fun back() {
        val stack = stacks.getValue(tab)
        if (stack.isNotEmpty()) {
            stack.removeAt(stack.lastIndex)
        } else if (tab != AppTab.FEED) {
            tab = AppTab.FEED
        }
    }
}
