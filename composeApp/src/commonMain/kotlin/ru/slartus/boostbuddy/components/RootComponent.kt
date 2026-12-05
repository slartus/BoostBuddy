package ru.slartus.boostbuddy.components

import androidx.compose.runtime.Stable
import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.slot.ChildSlot
import com.arkivanov.decompose.router.slot.SlotNavigation
import com.arkivanov.decompose.router.slot.activate
import com.arkivanov.decompose.router.slot.childSlot
import com.arkivanov.decompose.router.slot.dismiss
import com.arkivanov.decompose.router.stack.ChildStack
import com.arkivanov.decompose.router.stack.StackNavigation
import com.arkivanov.decompose.router.stack.childStack
import com.arkivanov.decompose.router.stack.navigate
import com.arkivanov.decompose.router.stack.popTo
import com.arkivanov.decompose.router.stack.popWhile
import com.arkivanov.decompose.router.stack.push
import com.arkivanov.decompose.router.stack.pushNew
import com.arkivanov.decompose.router.stack.pushToFront
import com.arkivanov.decompose.router.stack.replaceAll
import com.arkivanov.decompose.value.Value
import com.arkivanov.essenty.statekeeper.SerializableContainer
import com.arkivanov.essenty.statekeeper.consumeRequired
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ru.slartus.boostbuddy.components.auth.AuthComponent
import ru.slartus.boostbuddy.components.auth.AuthComponentImpl
import ru.slartus.boostbuddy.components.blog.BlogComponent
import ru.slartus.boostbuddy.components.blog.BlogComponentImpl
import ru.slartus.boostbuddy.components.blog.VideoTypeComponent
import ru.slartus.boostbuddy.components.blog.VideoTypeComponentImpl
import ru.slartus.boostbuddy.components.filter.FilterComponent
import ru.slartus.boostbuddy.components.filter.FilterComponentImpl
import ru.slartus.boostbuddy.components.filter.FilterParams
import ru.slartus.boostbuddy.components.filter.FilterScreenEntryPoint
import ru.slartus.boostbuddy.components.main.MainComponent
import ru.slartus.boostbuddy.components.main.MainComponentImpl
import ru.slartus.boostbuddy.components.pairsend.PairSendComponent
import ru.slartus.boostbuddy.components.pairsend.PairSendComponentImpl
import ru.slartus.boostbuddy.components.pairsend.PairSendDeepLinkDecision
import ru.slartus.boostbuddy.components.pairsend.PairSendViewState
import ru.slartus.boostbuddy.components.pairsend.resolvePairSendDeepLink
import ru.slartus.boostbuddy.components.post.PostComponent
import ru.slartus.boostbuddy.components.post.PostComponentImpl
import ru.slartus.boostbuddy.components.qrlogin.QrLoginComponent
import ru.slartus.boostbuddy.components.qrlogin.QrLoginComponentImpl
import ru.slartus.boostbuddy.components.settings.SettingsComponent
import ru.slartus.boostbuddy.components.settings.SettingsComponentImpl
import ru.slartus.boostbuddy.components.settings.SettingsComponentImpl.Companion.DONATE_URL
import ru.slartus.boostbuddy.components.subscribes.LogoutDialogComponent
import ru.slartus.boostbuddy.components.subscribes.LogoutDialogComponentImpl
import ru.slartus.boostbuddy.components.subscribes.SubscribesComponent
import ru.slartus.boostbuddy.components.subscribes.SubscribesComponentImpl
import ru.slartus.boostbuddy.components.video.VideoComponent
import ru.slartus.boostbuddy.components.video.VideoComponentImpl
import ru.slartus.boostbuddy.data.Inject
import ru.slartus.boostbuddy.data.analytic.analytics
import ru.slartus.boostbuddy.data.auth.migrateWebSessionDeviceId
import ru.slartus.boostbuddy.data.pairing.PairingTarget
import ru.slartus.boostbuddy.data.repositories.AppSettings
import ru.slartus.boostbuddy.data.repositories.Blog
import ru.slartus.boostbuddy.data.repositories.GithubRepository
import ru.slartus.boostbuddy.data.repositories.ReleaseInfo
import ru.slartus.boostbuddy.data.repositories.SettingsRepository
import ru.slartus.boostbuddy.components.video.pickPlayerUrl
import ru.slartus.boostbuddy.data.repositories.models.Content
import ru.slartus.boostbuddy.data.repositories.models.PlayerUrl
import ru.slartus.boostbuddy.data.repositories.models.Post
import ru.slartus.boostbuddy.navigation.NavigationRouter
import ru.slartus.boostbuddy.navigation.NavigationTree
import ru.slartus.boostbuddy.navigation.Screen
import ru.slartus.boostbuddy.navigation.ScreenAction
import ru.slartus.boostbuddy.navigation.persistableStack
import ru.slartus.boostbuddy.navigation.navigateTo
import ru.slartus.boostbuddy.utils.Permission
import ru.slartus.boostbuddy.utils.Permissions
import ru.slartus.boostbuddy.utils.Platform
import ru.slartus.boostbuddy.utils.PlatformConfiguration
import ru.slartus.boostbuddy.utils.VersionsComparer.greaterThan
import ru.slartus.boostbuddy.utils.VideoPlayer
import ru.slartus.boostbuddy.utils.WebManager
import ru.slartus.boostbuddy.utils.unauthorizedError
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@Stable
interface RootComponent : AppComponent<RootViewAction> {
    val stack: Value<ChildStack<*, Child>>
    val dialogSlot: Value<ChildSlot<*, DialogChild>>
    val viewStates: Value<RootViewState>

    fun onBackClicked(toIndex: Int)
    fun showAuthorizeComponent()
    fun onDialogVersionAcceptClicked(child: DialogChild.NewVersion)
    fun onDialogVersionCancelClicked()
    fun onErrorReceived(ex: Throwable)
    fun onDialogDismissed()
    fun onDonateClick()
    fun onDeepLink(url: String)

    sealed class Child {
        class AuthChild(val component: AuthComponent) : Child()
        class MainChild(val component: MainComponent) : Child()
        class SubscribesChild(val component: SubscribesComponent) : Child()
        class BlogChild(val component: BlogComponent) : Child()
        class VideoChild(val component: VideoComponent) : Child()
        class PostChild(val component: PostComponent) : Child()
        class QrLoginChild(val component: QrLoginComponent) : Child()
        class PairSendChild(val component: PairSendComponent) : Child()
    }

    sealed class DialogChild {
        data class NewVersion(val version: String, val info: String, val releaseInfo: ReleaseInfo) :
            DialogChild()

        data class Error(val message: String) : DialogChild()

        data class AppSettings(val component: SettingsComponent) : DialogChild()
        data class Logout(val component: LogoutDialogComponent) : DialogChild()
        data class Qr(val title: String, val url: String) : DialogChild()
        data class VideoType(val component: VideoTypeComponent) : DialogChild()
        data class Filter(val component: FilterComponent) : DialogChild()
    }
}

data class RootViewState(
    val appSettings: AppSettings
)

sealed class RootViewAction {
    data class ShowSnackBar(val message: String) : RootViewAction()
    object ShowDonateSnackBar : RootViewAction()
}

class RootComponentImpl(
    componentContext: ComponentContext,
) : BaseComponent<RootViewState, RootViewAction>(
    componentContext,
    RootViewState(appSettings = AppSettings.Default)
),
    RootComponent {
    private val navigation = StackNavigation<Config>()
    private val dialogNavigation = SlotNavigation<DialogConfig>()
    private val navigationRouter by Inject.lazy<NavigationRouter>()
    private val settingsRepository by Inject.lazy<SettingsRepository>()
    private val githubRepository by Inject.lazy<GithubRepository>()
    private val platformConfiguration by Inject.lazy<PlatformConfiguration>()
    private val permissions by Inject.lazy<Permissions>()
    private val json by Inject.lazy<Json>()
    private var fetchVersionJob: Job = Job()

    // Лямбда не сериализуется и поэтому не лежит в DialogConfig.Filter. Живёт в памяти процесса:
    // переживёт обычное конфиг-чейндж, но не process death. Если процесс пересоздался —
    // dialogChild увидит null и сразу закроет диалог фильтра (см. dialogChild).
    private var pendingFilterCallback: ((ru.slartus.boostbuddy.components.filter.Filter) -> Unit)? =
        null

    override val dialogSlot: Value<ChildSlot<*, RootComponent.DialogChild>> =
        childSlot(
            key = "dialogSlot",
            source = dialogNavigation,
            serializer = DialogConfig.serializer(),
            handleBackButton = true,
            childFactory = ::dialogChild
        )

    override val stack: Value<ChildStack<*, RootComponent.Child>> =
        childStack(
            key = "DefaultChildStack",
            source = navigation,
            initialStack = { listOf(Config.Main) },
            saveStack = ::saveStack,
            restoreStack = { it.consumeRequired(ListSerializer(Config.serializer())) },
            handleBackButton = true,
            childFactory = ::child,
        )

    private fun saveStack(stack: List<Config>): SerializableContainer? =
        persistableStack(stack) { it is Config.PairSend }
            ?.let { SerializableContainer(value = it, strategy = ListSerializer(Config.serializer())) }

    init {
        scope.launch { migrateWebSessionDeviceId(settingsRepository, json) }
        subscribeSettings()
        scope.launch { donateNotify() }
        fetchLastReleaseInfo()
        subscribeToRouter()
    }

    private fun subscribeSettings() {
        scope.launch {
            settingsRepository.appSettingsFlow.collect {
                viewState = viewState.copy(appSettings = it)
            }
        }
    }

    private fun subscribeToRouter() {
        scope.launch {
            navigationRouter.screensStack
                .filterNotNull()
                .collect { action ->
                    navigationRouter.actionInvoked()
                    when (action) {
                        is ScreenAction -> navigateToScreen(action.screen)
                    }
                }
        }
    }

    private fun navigateToScreen(screen: Screen) {
        when (screen) {
            is NavigationTree.Blog -> navigation.push(Config.BlogConfig(blog = screen.blog))
            is NavigationTree.BlogPost -> navigation.push(
                Config.PostConfig(
                    post = screen.post
                )
            )

            NavigationTree.Main -> navigation.pushToFront(Config.Main)
            is NavigationTree.Video -> playVideo(
                blogUrl = screen.blogUrl,
                postId = screen.postId,
                postData = screen.postData,
                playerUrl = screen.playerUrl
            )

            NavigationTree.AppSettings -> dialogNavigation.activate(
                DialogConfig.AppSettings
            )

            NavigationTree.Logout -> dialogNavigation.activate(DialogConfig.Logout)
            is NavigationTree.Qr -> dialogNavigation.activate(
                DialogConfig.Qr(
                    title = screen.title,
                    url = screen.url
                )
            )

            is NavigationTree.VideoType -> resolveVideoType(
                blogUrl = screen.blogUrl,
                postId = screen.postId,
                postData = screen.postData
            )

            is NavigationTree.LiveStream -> resolveLiveStream(
                blogUrl = screen.blogUrl,
                streamId = screen.streamId,
                postData = screen.postData,
                startedAtSeconds = screen.startedAtSeconds,
            )

            is NavigationTree.Filter -> {
                pendingFilterCallback = screen.onFilter
                dialogNavigation.activate(DialogConfig.Filter(screen.filter, screen.showFeedOrder))
            }
        }
    }

    private fun fetchLastReleaseInfo() {
        fetchVersionJob.cancel()
        fetchVersionJob = scope.launch {
            runCatching {
                val lastReleaseInfo =
                    githubRepository.getLastReleaseInfo().getOrNull() ?: return@launch
                val lastReleaseVersion = lastReleaseInfo.version

                if (!lastReleaseVersion.greaterThan(platformConfiguration.appVersion)) {
                    return@launch
                }

                ensureActive()
                dialogNavigation.activate(
                    DialogConfig.NewVersion(releaseInfo = lastReleaseInfo)
                )
            }
        }
    }

    private suspend fun donateNotify() {
        val lastDonateNotifyVersion = settingsRepository.getLastDonateNotifyVersion()
        if (lastDonateNotifyVersion != null &&
            !platformConfiguration.appVersion.greaterThan(lastDonateNotifyVersion)
        ) return

        analytics.trackEvent("root", mapOf("action" to "donate_info"))
        settingsRepository.setLastDonateNotifyVersion(platformConfiguration.appVersion)
        viewAction = RootViewAction.ShowDonateSnackBar
    }

    private fun downloadAndInstallNewVersion(releaseInfo: ReleaseInfo) {
        scope.launch {
            val url = when (platformConfiguration.platform) {
                Platform.Android,
                Platform.AndroidTV -> releaseInfo.androidDownloadUrl

                Platform.iOS -> null
            } ?: return@launch

            viewAction = RootViewAction.ShowSnackBar("Загрузка файла началась")
            runCatching {
                val path = githubRepository.downloadFile(url).getOrThrow()
                platformConfiguration.installApp(path)
            }.onFailure {
                viewAction = RootViewAction.ShowSnackBar("Ошибка загрузки файла")
            }
        }
    }

    override fun showAuthorizeComponent() {
        navigation.replaceAll(Config.Auth)
    }

    private fun child(config: Config, componentContext: ComponentContext): RootComponent.Child =
        when (config) {
            is Config.Auth -> RootComponent.Child.AuthChild(authComponent(componentContext))
            is Config.Subscribes -> RootComponent.Child.SubscribesChild(
                subscribesComponent(componentContext)
            )

            is Config.BlogConfig -> RootComponent.Child.BlogChild(
                blogComponent(componentContext, config)
            )

            is Config.VideoConfig -> RootComponent.Child.VideoChild(
                videoComponent(componentContext, config)
            )

            is Config.PostConfig -> RootComponent.Child.PostChild(
                postComponent(componentContext, config)
            )

            Config.Main -> RootComponent.Child.MainChild(
                mainComponent(componentContext)
            )

            Config.QrLogin -> RootComponent.Child.QrLoginChild(
                qrLoginComponent(componentContext)
            )

            is Config.PairSend -> RootComponent.Child.PairSendChild(
                pairSendComponent(componentContext, config)
            )
        }

    private fun dialogChild(
        config: DialogConfig,
        componentContext: ComponentContext
    ): RootComponent.DialogChild =
        when (config) {
            is DialogConfig.NewVersion -> RootComponent.DialogChild.NewVersion(
                config.version,
                config.info,
                config.releaseInfo
            )

            is DialogConfig.Error -> RootComponent.DialogChild.Error(config.message)
            DialogConfig.AppSettings -> RootComponent.DialogChild.AppSettings(
                settingsComponent(
                    componentContext
                )
            )

            DialogConfig.Logout -> RootComponent.DialogChild.Logout(
                LogoutDialogComponentImpl(
                    onDismissed = dialogNavigation::dismiss,
                    onAcceptClicked = ::logout,
                    onCancelClicked = dialogNavigation::dismiss
                )
            )

            is DialogConfig.Qr -> RootComponent.DialogChild.Qr(
                title = config.title,
                url = config.url
            )

            is DialogConfig.VideoType -> RootComponent.DialogChild.VideoType(
                VideoTypeComponentImpl(
                    componentContext = this,
                    postData = config.postData,
                    onDismissed = dialogNavigation::dismiss,
                    onItemClicked = { playerUrl ->
                        dialogNavigation.dismiss()
                        navigationRouter.navigateTo(
                            NavigationTree.Video(
                                blogUrl = config.blogUrl,
                                postId = config.postId,
                                postData = config.postData,
                                playerUrl = playerUrl
                            )
                        )
                    }
                )
            )

            is DialogConfig.Filter -> {
                val callback = pendingFilterCallback
                if (callback == null) {
                    // process death: лямбда потеряна, диалог без обратной связи бесполезен
                    scope.launch { dialogNavigation.dismiss() }
                }
                RootComponent.DialogChild.Filter(
                    FilterComponentImpl(
                        componentContext = componentContext,
                        params = FilterParams(
                            filter = config.filter,
                            onFilter = callback ?: {},
                            entryPoint = FilterScreenEntryPoint.Feed,
                            showFeedOrder = config.showFeedOrder,
                        ),
                    )
                )
            }
        }

    private fun logout() {
        scope.launch {
            settingsRepository.putAccessToken(null)
            settingsRepository.putRefreshToken(null)
            settingsRepository.putTokenExpiresAt(null)
            WebManager.clearWebViewCookies()
            WebManager.clearWebViewStorage()
            unauthorizedError()
        }
    }

    private fun settingsComponent(componentContext: ComponentContext): SettingsComponent =
        SettingsComponentImpl(componentContext = componentContext, onVersionClickedHandler = {
            fetchLastReleaseInfo()
        })

    private fun authComponent(componentContext: ComponentContext): AuthComponent =
        AuthComponentImpl(
            componentContext = componentContext,
            onLogined = {
                navigation.replaceAll(Config.Main)
            },
            onQrLogin = { navigation.pushNew(Config.QrLogin) },
        )

    private fun qrLoginComponent(componentContext: ComponentContext): QrLoginComponent =
        QrLoginComponentImpl(
            componentContext = componentContext,
            onLogined = { navigation.replaceAll(Config.Main) },
            onBackClicked = { navigation.popWhile { it == Config.QrLogin } },
            onOtherMethodClicked = { navigation.popWhile { it == Config.QrLogin } },
        )

    private fun pairSendComponent(
        componentContext: ComponentContext,
        config: Config.PairSend,
    ): PairSendComponent {
        return PairSendComponentImpl(
            componentContext = componentContext,
            target = checkNotNull(config.target),
            onTransferred = { navigation.replaceAll(Config.Auth) },
            onCancelled = { navigation.popWhile { it == config } },
        )
    }

    override fun onDeepLink(url: String) {
        val isLoginInProgress = stack.value.items.any {
            it.configuration == Config.Auth || it.configuration == Config.QrLogin
        }
        scope.launch {
            val isLoggedIn = !isLoginInProgress && !settingsRepository.getAccessToken().isNullOrEmpty()
            val decision = resolvePairSendDeepLink(
                url = url,
                allowLoopback = platformConfiguration.isDebug,
                isLoggedIn = isLoggedIn,
            )
            when (decision) {
                is PairSendDeepLinkDecision.Open -> openPairSend(decision.target)
                PairSendDeepLinkDecision.InvalidLink ->
                    dialogNavigation.activate(DialogConfig.Error(PAIR_LINK_INVALID_MESSAGE))

                PairSendDeepLinkDecision.NotLoggedIn ->
                    dialogNavigation.activate(DialogConfig.Error(PAIR_NOT_LOGGED_IN_MESSAGE))
            }
        }
    }

    private fun openPairSend(target: PairingTarget) {
        val active = stack.value.active.instance
        if (active is RootComponent.Child.PairSendChild &&
            active.component.viewStates.value is PairSendViewState.Sending
        ) {
            dialogNavigation.activate(DialogConfig.Error(PAIR_SEND_IN_PROGRESS_MESSAGE))
            return
        }
        navigation.navigate { stack -> stack.filterNot { it is Config.PairSend } + Config.PairSend(target) }
    }

    private fun subscribesComponent(componentContext: ComponentContext): SubscribesComponent =
        SubscribesComponentImpl(componentContext)

    private fun mainComponent(componentContext: ComponentContext): MainComponent =
        MainComponentImpl(componentContext)

    private fun blogComponent(
        componentContext: ComponentContext,
        config: Config.BlogConfig
    ): BlogComponent =
        BlogComponentImpl(
            componentContext = componentContext,
            blog = config.blog,
            onBackClicked = {
                navigation.popWhile { it == config }
            }
        )

    private fun postComponent(
        componentContext: ComponentContext,
        config: Config.PostConfig
    ): PostComponent =
        PostComponentImpl(
            componentContext = componentContext,
            post = config.post,
            onBackClicked = { navigation.popWhile { it == config } }
        )

    private fun resolveVideoType(
        blogUrl: String,
        postId: String,
        postData: Content.OkVideo,
    ) {
        scope.launch {
            val settings = settingsRepository.getSettings()
            if (settings.useSystemVideoPlayer) {
                dialogNavigation.activate(
                    DialogConfig.VideoType(
                        blogUrl = blogUrl,
                        postId = postId,
                        postData = postData
                    )
                )
                return@launch
            }
            val autoPick = postData.playerUrls.pickPlayerUrl(settings.preferredQuality)
            if (autoPick != null) {
                navigation.push(
                    Config.VideoConfig(
                        blogUrl = blogUrl,
                        postId = postId,
                        postData = postData,
                        playerUrl = autoPick
                    )
                )
            } else {
                dialogNavigation.activate(
                    DialogConfig.VideoType(
                        blogUrl = blogUrl,
                        postId = postId,
                        postData = postData
                    )
                )
            }
        }
    }

    private fun playVideo(
        blogUrl: String,
        postId: String,
        postData: Content.OkVideo,
        playerUrl: PlayerUrl
    ) {
        scope.launch {
            val settings = settingsRepository.getSettings()
            if (settings.useSystemVideoPlayer) {
                val player = VideoPlayer()
                player.playUrl(
                    platformConfiguration = platformConfiguration,
                    title = postData.title,
                    url = playerUrl.url,
                    mimeType = "video/*",
                    posterUrl = postData.previewUrl
                )
            } else {
                navigation.push(
                    Config.VideoConfig(
                        blogUrl = blogUrl,
                        postId = postId,
                        postData = postData,
                        playerUrl = playerUrl
                    )
                )
            }
        }
    }

    private fun resolveLiveStream(
        blogUrl: String,
        streamId: String,
        postData: Content.OkVideo,
        startedAtSeconds: Long?,
    ) {
        scope.launch {
            val settings = settingsRepository.getSettings()
            val playerUrl = postData.playerUrls.pickPlayerUrl(settings.preferredQuality)
                ?: postData.playerUrls.firstOrNull()
                ?: return@launch
            navigation.push(
                Config.VideoConfig(
                    blogUrl = blogUrl,
                    postId = streamId,
                    postData = postData,
                    playerUrl = playerUrl,
                    liveBlogUrl = blogUrl,
                    liveStartedAtSeconds = startedAtSeconds,
                )
            )
        }
    }

    private fun videoComponent(
        componentContext: ComponentContext,
        config: Config.VideoConfig
    ): VideoComponent =
        VideoComponentImpl(
            componentContext = componentContext,
            blogUrl = config.blogUrl,
            postId = config.postId,
            postData = config.postData,
            playerUrl = config.playerUrl,
            liveBlogUrl = config.liveBlogUrl,
            liveStartedAtSeconds = config.liveStartedAtSeconds,
            onStopClicked = { navigation.popWhile { it == config } }
        )

    override fun onBackClicked(toIndex: Int) {
        navigation.popTo(index = toIndex)
    }

    override fun onDialogVersionAcceptClicked(child: RootComponent.DialogChild.NewVersion) {
        dialogNavigation.dismiss()
        scope.launch {
            if (!permissions.isPermissionGranted(Permission.InstallApplication)) {
                runCatching {
                    permissions.providePermission(Permission.InstallApplication)
                    downloadAndInstallNewVersion(child.releaseInfo)
                }.onFailure {
                    dialogNavigation.activate(
                        DialogConfig.NewVersion(
                            releaseInfo = child.releaseInfo
                        )
                    )
                }
            } else {
                downloadAndInstallNewVersion(child.releaseInfo)
            }
        }
    }

    override fun onDialogVersionCancelClicked() {
        dialogNavigation.dismiss()
    }

    override fun onErrorReceived(ex: Throwable) {
        viewAction = RootViewAction.ShowSnackBar(ex.message ?: ex.toString())
    }

    override fun onDialogDismissed() {
        dialogNavigation.dismiss()
    }

    override fun onDonateClick() {
        analytics.trackEvent("root", mapOf("action" to "donate"))
        when (platformConfiguration.platform) {
            Platform.Android,
            Platform.iOS -> platformConfiguration.openBrowser(
                url = DONATE_URL,
                onError = {
                    activateDonateQr()
                }
            )

            Platform.AndroidTV -> {
                activateDonateQr()
            }
        }
    }

    private fun activateDonateQr() {
        navigationRouter.navigateTo(NavigationTree.Qr("Поддержать проект", DONATE_URL))
    }

    @Serializable
    @OptIn(ExperimentalUuidApi::class)
    private sealed interface Config {
        @Serializable
        data object Auth : Config

        @Serializable
        data object Main : Config

        @Serializable
        data object Subscribes : Config

        @Serializable
        data class BlogConfig(
            val blog: Blog,
            val id: String = Uuid.random().toString()
        ) : Config

        @Serializable
        data class VideoConfig(
            val blogUrl: String,
            val postId: String,
            val postData: Content.OkVideo,
            val playerUrl: PlayerUrl,
            val liveBlogUrl: String? = null,
            val liveStartedAtSeconds: Long? = null,
            val id: String = Uuid.random().toString()
        ) : Config

        @Serializable
        data class PostConfig(val post: Post) : Config

        @Serializable
        data object QrLogin : Config

        @Serializable
        data class PairSend(
            @Transient val target: PairingTarget? = null,
            val id: String = Uuid.random().toString(),
        ) : Config
    }

    private companion object {
        const val PAIR_LINK_INVALID_MESSAGE =
            "Ссылка для передачи входа повреждена или устарела. Отсканируйте QR-код ещё раз"
        const val PAIR_NOT_LOGGED_IN_MESSAGE =
            "Сначала войдите в аккаунт на этом устройстве, затем отсканируйте QR снова"
        const val PAIR_SEND_IN_PROGRESS_MESSAGE = "Передача входа уже выполняется"
    }

    @Serializable
    private sealed interface DialogConfig {
        @Serializable
        data class NewVersion(val releaseInfo: ReleaseInfo) : DialogConfig {
            val version: String = releaseInfo.version
            val info: String = releaseInfo.info.orEmpty()
        }

        @Serializable
        data class Error(val message: String) : DialogConfig

        @Serializable
        data object AppSettings : DialogConfig

        @Serializable
        data object Logout : DialogConfig

        @Serializable
        data class Qr(val title: String, val url: String) : DialogConfig

        @Serializable
        data class VideoType(
            val blogUrl: String,
            val postId: String,
            val postData: Content.OkVideo,
        ) : DialogConfig

        @Serializable
        data class Filter(
            val filter: ru.slartus.boostbuddy.components.filter.Filter,
            val showFeedOrder: Boolean = false,
        ) : DialogConfig
    }
}