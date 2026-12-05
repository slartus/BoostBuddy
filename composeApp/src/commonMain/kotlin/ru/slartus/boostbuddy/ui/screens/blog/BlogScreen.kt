package ru.slartus.boostbuddy.ui.screens.blog

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import ru.slartus.boostbuddy.components.blog.BlogComponent
import ru.slartus.boostbuddy.components.common.ProgressState
import ru.slartus.boostbuddy.ui.screens.PostsView
import ru.slartus.boostbuddy.ui.screens.TopAppBar
import ru.slartus.boostbuddy.ui.screens.filter.FilterDialogView
import ru.slartus.boostbuddy.ui.widgets.ErrorView
import ru.slartus.boostbuddy.ui.widgets.FeedBox
import ru.slartus.boostbuddy.ui.widgets.LoaderView
import ru.slartus.boostbuddy.data.repositories.models.LiveStream

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BlogScreen(component: BlogComponent) {
    val state by component.viewStates.subscribeAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.blog.title) },
                navigationIcon = {
                    IconButton(onClick = {
                        component.onBackClicked()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Назад"
                        )
                    }
                },
                actions = {},
                onRefreshClick = component::onRepeatClicked,
                onFilterClick = component::onFilterClick,
                onSearchQueryChange = component::onSearchQueryChange,
            )
        },
    ) { innerPadding ->
        FeedBox (
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            when (val progressState = state.progressState) {
                is ProgressState.Error -> ErrorView(
                    message = progressState.description,
                    onRepeatClick = { component.onRepeatClicked() }
                )

                ProgressState.Init,
                ProgressState.Loading -> LoaderView()

                is ProgressState.Loaded ->
                    PullToRefreshBox(
                        modifier = Modifier.fillMaxSize(),
                        isRefreshing = state.isRefreshing,
                        onRefresh = { component.onPullToRefresh() },
                    ) {
                        val liveStream: LiveStream? = state.liveStream
                        PostsView(
                            items = state.items,
                            showBlogInfo = false,
                            canLoadMore = state.hasMore && !state.isRefreshing,
                            onVideoItemClick = { post, data ->
                                component.onVideoItemClicked(
                                    post.post,
                                    data
                                )
                            },
                            onScrolledToEnd = { component.onScrolledToEnd() },
                            onErrorItemClick = { component.onErrorItemClicked() },
                            onCommentsClick = { component.onCommentsClicked(it) },
                            onPollOptionClick = { post, poll, option ->
                                component.onPollOptionClicked(post, poll, option)
                            },
                            onVoteClick = { post, poll -> component.onVoteClicked(post, poll) },
                            onDeleteVoteClick = { post, poll ->
                                component.onDeleteVoteClicked(
                                    post,
                                    poll
                                )
                            },
                            onBlogClick = {},
                            header = liveStream?.let { stream ->
                                {
                                    LiveStreamCard(
                                        stream = stream,
                                        onClick = component::onLiveStreamClicked,
                                        onLikeClick = component::onLiveStreamLikeClicked,
                                        onShareClick = component::onLiveStreamShareClicked,
                                        coverFallbackUrl = state.blog.owner.avatarUrl,
                                    )
                                }
                            },
                        )
                    }
            }
        }
    }

    val dialogSlot by component.dialogSlot.subscribeAsState()
    dialogSlot.child?.instance?.let { dialogComponent ->
        when (dialogComponent) {
            is BlogComponent.DialogChild.Filter -> FilterDialogView(
                component = dialogComponent.component,
                onDismissClicked = component::onDialogDismissed,
            )
        }
    }
}
