package com.beixiaoguo.mobile

internal val HOME_FEED_CHANNELS = listOf("推荐", "真人剧", "漫剧", "找剧")

internal fun normalizeHomeFeedChannel(channel: String): String =
    if (channel in HOME_FEED_CHANNELS) channel else "推荐"
