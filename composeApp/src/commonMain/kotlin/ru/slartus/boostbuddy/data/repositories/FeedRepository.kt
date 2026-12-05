@file:OptIn(kotlin.time.ExperimentalTime::class)

package ru.slartus.boostbuddy.data.repositories

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import ru.slartus.boostbuddy.components.filter.AccessType
import ru.slartus.boostbuddy.components.filter.FeedOrder
import ru.slartus.boostbuddy.components.filter.Filter
import ru.slartus.boostbuddy.data.api.BoostyApi
import ru.slartus.boostbuddy.data.api.model.RemotePostResponse
import ru.slartus.boostbuddy.data.repositories.models.Posts
import ru.slartus.boostbuddy.utils.fetchOrError

internal class FeedRepository(
    private val boostyApi: BoostyApi,
) {
    private val oldestPosts = OldestPostsPaginator()

    suspend fun getData(offset: String?, filter: Filter, query: String = ""): Result<Posts> =
        fetchOrError {
            val from = filter.period?.from?.now()?.epochSeconds
            val to = filter.period?.to?.now()?.epochSeconds
            if (query.isEmpty() && filter.feedOrder == FeedOrder.OldestFirst) {
                val selection = OldestPostsPaginator.Selection(
                    accessType = filter.accessType,
                    tagIds = filter.tags.map { it.id }.toSet(),
                    from = from,
                    to = to,
                )
                oldestPosts.getPage(offset, selection) { limit, cursor, start, end ->
                    requestPage(filter, query, limit, cursor, start, end)
                }
            } else {
                requestPage(filter, query, PAGE_SIZE, offset, from, to).let { page ->
                    Posts(
                        page.data.orEmpty().mapNotNull { it.mapToPostOrNull() },
                        page.extra?.mapToExtraOrNull()
                    )
                }
            }
        }

    private suspend fun requestPage(
        filter: Filter,
        query: String,
        limit: Int,
        offset: String?,
        from: Long?,
        to: Long?,
    ): RemotePostResponse {
        currentCoroutineContext().ensureActive()
        val onlyBought = filter.accessType == AccessType.Bought
        val onlyAllowed = filter.accessType == AccessType.Allowed
        val tags = filter.tags.map { it.id }

        return if (query.isEmpty()) {
            val response =
                boostyApi.feed(limit, offset, 0, 0, onlyAllowed, onlyBought, from, to, tags)
            RemotePostResponse(response.data?.posts, response.extra)
        } else {
            val response = boostyApi.feedSearch(
                limit,
                offset,
                0,
                0,
                onlyAllowed,
                onlyBought,
                from,
                to,
                tags,
                query
            )
            RemotePostResponse(response.data?.searchPosts?.mapNotNull { it.post }, response.extra)
        }
    }

    private companion object {
        const val PAGE_SIZE = 10
    }
}
