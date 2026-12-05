@file:OptIn(kotlin.time.ExperimentalTime::class)

package ru.slartus.boostbuddy.data.repositories

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.datetime.Instant
import ru.slartus.boostbuddy.components.filter.AccessType
import ru.slartus.boostbuddy.data.api.model.RemotePostResponse
import ru.slartus.boostbuddy.data.repositories.models.Extra
import ru.slartus.boostbuddy.data.repositories.models.Post
import ru.slartus.boostbuddy.data.repositories.models.Posts

internal class OldestPostsPaginator {
    private var oldestBoundary: OldestBoundary? = null

    suspend fun getPage(
        offset: String?,
        selection: Selection,
        upperBound: Long? = null,
        request: suspend (Int, String?, Long?, Long?) -> RemotePostResponse,
    ): Posts {
        val from = selection.from
        val to = selection.to
        val maxDate = offset?.substringAfter(':')?.toLong() ?: run {
            val newest = request(1, null, from, to).data?.firstOrNull()
                ?: return Posts(emptyList(), null)
            val publishedAt = newest.publishTime?.takeIf { it > 0 } ?: checkNotNull(newest.createdAt)
            upperBound?.let { maxOf(it, publishedAt) } ?: publishedAt
        }
        var start = offset?.substringBefore(':')?.toLong() ?: from ?: 1L
        var end = minOf(start + WEEK_SECONDS - 1, maxDate)

        var intervalHasPosts = false
        if (offset == null) {
            val cached = oldestBoundary?.takeIf { it.selection == selection }?.emptyThrough
                ?.coerceAtMost(maxDate)
            val cutoff = cached ?: BOOSTY_LAUNCH.takeIf { from == null }
            if (cutoff != null && cutoff in start..maxDate) {
                // Recheck the entire earlier range in case an older post has become visible.
                intervalHasPosts = request(1, null, start, cutoff).data.orEmpty().isNotEmpty()
                if (intervalHasPosts) {
                    end = cutoff
                } else {
                    start = cutoff + 1
                    end = minOf(start + WEEK_SECONDS - 1, maxDate)
                }
            }
        }

        while (start <= maxDate) {
            if (!intervalHasPosts && request(1, null, start, end).data.orEmpty().isEmpty()) {
                if (end == maxDate || request(1, null, end + 1, maxDate).data.orEmpty().isEmpty()) break
                start = end + 1
                end = maxDate
            }

            // Narrow a nonempty interval to the first week with posts.
            while (end - start >= WEEK_SECONDS) {
                val middle = start + (end - start) / 2
                if (request(1, null, start, middle).data.orEmpty().isEmpty()) {
                    start = middle + 1
                } else {
                    end = middle
                }
            }

            val posts = loadInterval(start, end, request)
            val next = if (end < maxDate) Extra("${end + 1}:$maxDate", isLast = false) else null
            if (posts.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                if (offset == null) oldestBoundary = OldestBoundary(selection, start - 1)
                return Posts(posts, next)
            }

            start = end + 1
            end = minOf(start + WEEK_SECONDS - 1, maxDate)
            intervalHasPosts = false
        }
        return Posts(emptyList(), null)
    }

    private suspend fun loadInterval(
        start: Long,
        end: Long,
        request: suspend (Int, String?, Long?, Long?) -> RemotePostResponse,
    ): List<Post> {
        val posts = linkedMapOf<String, Post>()
        val seenCursors = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = request(INTERVAL_PAGE_SIZE, cursor, start, end)
            page.data.orEmpty().mapNotNull { it.mapToPostOrNull() }.forEach { posts[it.id] = it }
            cursor = page.extra?.takeIf { it.isLast == false }?.let {
                val next = it.offset
                check(!next.isNullOrEmpty() && seenCursors.add(next)) {
                    "Сервер вернул некорректный курсор ленты"
                }
                next
            }
        } while (cursor != null)
        return posts.values.sortedWith(compareBy(Post::publishedAt, Post::intId))
    }

    data class Selection(
        val blogUrl: String? = null,
        val accessType: AccessType,
        val tagIds: Set<String>,
        val from: Long?,
        val to: Long?,
    )

    private data class OldestBoundary(val selection: Selection, val emptyThrough: Long)

    private companion object {
        const val INTERVAL_PAGE_SIZE = 50
        const val WEEK_SECONDS = 7L * 24 * 60 * 60
        val BOOSTY_LAUNCH = Instant.parse("2019-05-22T00:00:00Z").epochSeconds
    }
}
