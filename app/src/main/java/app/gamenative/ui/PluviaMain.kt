package app.gamenative.ui
import app.gamenative.service.RuntimeDownloads

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import app.gamenative.BuildConfig
import app.gamenative.Constants
import app.gamenative.MainActivity
import app.gamenative.NetworkMonitor
import app.gamenative.PluviaApp
import app.gamenative.PrefManager
import app.gamenative.R
import app.gamenative.data.GameSource
import app.gamenative.enums.AppTheme
import app.gamenative.enums.LoginResult
import app.gamenative.enums.PathType
import app.gamenative.enums.SaveLocation
import app.gamenative.enums.SyncResult
import app.gamenative.events.AndroidEvent
import app.gamenative.library.LibraryRepository
import app.gamenative.gamefixes.GameFixesRegistry
import app.gamenative.optimize.OptimizeController
import app.gamenative.service.ActiveGameRegistry
import app.gamenative.theme.ThemeManager
import app.gamenative.utils.ConversionTracker
import app.gamenative.ui.component.AchievementOverlay
import app.gamenative.ui.component.ConnectionStatusBanner
import app.gamenative.api.AccountApi
import app.gamenative.billing.Membership
import app.gamenative.billing.PlayBilling
import app.gamenative.api.DebugReportApi
import app.gamenative.api.SupportApi
import app.gamenative.ui.component.dialog.AccountSignInDialog
import app.gamenative.ui.component.dialog.OptimizeCardHost
import app.gamenative.ui.component.dialog.ContainerConfigDialog
import app.gamenative.ui.component.dialog.DebugPreRunDialog
import app.gamenative.ui.component.dialog.DebugReportDialog
import app.gamenative.ui.component.dialog.DebugReportSignInBenefits
import app.gamenative.ui.component.dialog.DebugReportSignInHero
import app.gamenative.ui.component.dialog.debugReportUsesApp
import app.gamenative.ui.component.dialog.GameFeedbackDialog
import app.gamenative.ui.component.dialog.LoadingDialog
import app.gamenative.ui.component.dialog.MessageDialog
import app.gamenative.ui.component.dialog.state.DebugReportDialogState
import app.gamenative.ui.component.dialog.state.GameFeedbackDialogState
import app.gamenative.ui.component.dialog.state.MessageDialogState
import app.gamenative.ui.components.BootingSplash
import app.gamenative.ui.enums.AppOptionMenuType
import app.gamenative.ui.enums.ConnectionState
import app.gamenative.launch.LaunchReadiness
import app.gamenative.ui.enums.DialogType
import app.gamenative.ui.enums.Orientation
import app.gamenative.ui.model.MainViewModel
import app.gamenative.ui.screen.DebugPaywallScreen
import app.gamenative.ui.screen.HomeScreen
import app.gamenative.ui.screen.PluviaScreen
import app.gamenative.ui.screen.settings.SettingsScreen
import app.gamenative.ui.screen.support.SnackbarActionContent
import app.gamenative.ui.screen.support.SupportAppliedRun
import app.gamenative.ui.screen.support.SupportReplyEffects
import app.gamenative.ui.screen.support.SupportReportSubmitter
import app.gamenative.ui.screen.support.SupportScreen
import app.gamenative.ui.screen.support.SupportRunFollowUp
import app.gamenative.ui.screen.support.SupportSession
import app.gamenative.ui.screen.support.SupportUpgradeDialog
import app.gamenative.ui.screen.xserver.XServerScreen
import app.gamenative.ui.theme.PluviaTheme
import app.gamenative.ui.util.LocalSnackbarHostController
import app.gamenative.ui.util.ErrorSoundOnDialog
import app.gamenative.ui.screen.cerberus.CerberusNavigation
import app.gamenative.ui.util.SnackbarManager
import app.gamenative.ui.util.UiSoundCues
import app.gamenative.ui.util.UiSoundLifecycle
import app.gamenative.utils.BestConfigService
import app.gamenative.utils.ContainerUtils
import app.gamenative.utils.DebugReportUtils
import app.gamenative.utils.DebugRunParamsHolder
import app.gamenative.utils.HardwareUtils
import app.gamenative.utils.GameSessionId
import app.gamenative.utils.SessionReport
import app.gamenative.utils.CustomGameScanner
import app.gamenative.utils.ManifestInstaller
import app.gamenative.utils.GameFeedbackUtils
import app.gamenative.utils.IntentLaunchManager
import app.gamenative.utils.UpdateChecker
import app.gamenative.utils.UpdateInfo
import app.gamenative.utils.UpdateInstaller
import app.gamenative.utils.LaunchDependencies
import app.gamenative.utils.LaunchSkip
import com.google.android.play.core.splitcompat.SplitCompat
import com.winlator.container.Container
import com.winlator.container.ContainerData
import com.winlator.container.ContainerManager
import com.winlator.core.StringUtils
import com.winlator.core.TarCompressorUtils
import com.winlator.xenvironment.ImageFSLegacyMigrator
import com.winlator.xenvironment.ImageFs
import com.winlator.xenvironment.ImageFsInstaller
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.security.SecureRandom
import java.util.Locale
import java.util.Date
import java.util.EnumSet
import kotlin.reflect.KFunction2
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

private const val PENDING_LAUNCH_TIMEOUT_MS = 10_000L
private const val STEAM_APP_INFO_AWAIT_MS = 30_000L
private const val PENDING_AFTER_SIGN_IN = "user is now logged in"
private const val SNACKBAR_SHOW_TIMEOUT_MS = 15_000L

/** Live offline flag of the Home entry; starts from its `offline` argument. */
private const val HOME_OFFLINE_STATE_KEY = "home_offline"

/** Used to suspend preLaunchApp while the user decides on large workshop updates. */
private var workshopUpdateDeferred: CompletableDeferred<Boolean>? = null

/** Used to suspend preLaunchApp while the user decides on a pending update for a real-Steam launch. */
private var steamUpdateDeferred: CompletableDeferred<Boolean>? = null

/** Valve Windows client tree (build 1788652215, 2026-09-03) + headless steam.exe for Real Steam mode; see extractSteamFiles. */
const val REAL_STEAM_CLIENT_ARCHIVE = "steamhost-20261130.2.tzst"

/** gbe_fork release-2026_09_27 experimental steamclient + ColdClientLoader, plus StubDRM64; see SteamUtils.replaceSteamclientDll. */
const val STEAM_EMULATOR_ARCHIVE = "experimental-drm-20261029.tzst"

private fun NavHostController.navigateFromLoginIfNeeded(
    targetRoute: String,
    logTag: String = "PluviaMain",
) {
    val currentRoute = currentDestination?.route
    if (currentRoute == PluviaScreen.LoginUser.route) {
        Timber.tag(logTag).i("Navigating from LoginUser to $targetRoute")
        navigate(targetRoute) {
            popUpTo(PluviaScreen.LoginUser.route) {
                inclusive = true
            }
        }
    }
}

private sealed class GameResolutionResult {
    data class Success(
        val finalAppId: String,
        val gameId: Int,
        val isSteamInstalled: Boolean,
        val isCustomGame: Boolean,
    ) : GameResolutionResult()
    data class NotFound(
        val gameId: Int,
        val originalAppId: String,
    ) : GameResolutionResult()
}

private fun resolveGameAppId(context: Context, appId: String): GameResolutionResult {
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
    if (gameSource != GameSource.CUSTOM_GAME || !CustomGameScanner.isGameInstalled(gameId)) {
        return GameResolutionResult.NotFound(gameId = gameId, originalAppId = appId)
    }
    return GameResolutionResult.Success(
        finalAppId = appId,
        gameId = gameId,
        isSteamInstalled = false,
        isCustomGame = true,
    )
}

/** Check if launch should be deferred — Steam needs login, GOG/Epic/Amazon need service startup */
private fun needsDeferLaunch(context: Context, appId: String): Boolean = false

/** Store name when a deferred launch waits on a sign-in only the user can do, else null. */
private fun signInNeededFor(context: Context, appId: String): String? = null

/** Show snackbar for a deferred launch based on what it waits for. Returns true if shown. */
private fun showDeferredLaunchSnackbar(context: Context, appId: String): Boolean {
    val store = signInNeededFor(context, appId)
    SnackbarManager.show(
        if (store != null) {
            context.getString(R.string.intent_launch_sign_in_required, store)
        } else {
            context.getString(R.string.intent_launch_service_pending)
        },
    )
    return true
}

/** Consume pending launch request only if it's a Steam login failure, and show failure snackbar. */
private fun consumePendingSteamLoginError(context: Context) {
}

private const val LAUNCH_PITCH_COOLDOWN_MS = 5 * 24 * 60 * 60 * 1000L

private fun trackMembershipPrompt(event: String, trigger: String) {
    if (PrefManager.usageAnalyticsEnabled) {
    }
}

private const val SUPPORT_PROMPT_SIGN_IN = "sign_in"

private fun trackAiDebugOffer(event: String, appId: String, trigger: String) {
    if (PrefManager.usageAnalyticsEnabled) {
    }
}

private fun aiDebugContext(): Map<String, Any> = mapOf(
    "install_source" to if (PlayBilling.isPlayInstall()) "play" else "other",
    "signed_in" to PrefManager.gameNativeSignedIn.value,
    "plan" to Membership.aiPlan(),
)

fun trackAiDebug(event: String, properties: Map<String, Any> = emptyMap()) {
    if (PrefManager.usageAnalyticsEnabled) {
    }
}

private fun trackGameLaunched(context: Context, appId: String) {
    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    val gameName = ContainerUtils.resolveGameName(appId)
    val attribution = if (gameSource == GameSource.STEAM) {
        ConversionTracker.campaignAttribution(runCatching { ContainerUtils.extractGameIdFromContainerId(appId) }.getOrNull())
    } else {
        emptyMap()
    }
}

private fun CoroutineScope.markAppliedReported(context: Context, state: DebugReportDialogState) {
    if (state.phase != DebugReportDialogState.PHASE_COMPOSE && state.phase != DebugReportDialogState.PHASE_ERROR) return
    launch(Dispatchers.IO) { SupportAppliedRun.markReported(context, state.appId) }
}

private fun startDebugRun(
    context: Context,
    viewModel: MainViewModel,
    appId: String,
    isOffline: Boolean,
    setMessageDialogState: (MessageDialogState) -> Unit,
) {
    if (appId.isEmpty()) return
    trackGameLaunched(context, appId)
    viewModel.setLaunchedAppId(appId)
    viewModel.setBootToContainer(false)
    viewModel.setTestGraphics(false)
    viewModel.setDiagnostics(false)
    viewModel.setDebugRun(true)
    val offline = isLaunchOffline(isOffline)
    viewModel.setOffline(offline)
    preLaunchApp(
        context = context,
        appId = appId,
        setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
        setLoadingProgress = viewModel::setLoadingDialogProgress,
        setLoadingMessage = viewModel::setLoadingDialogMessage,
        setMessageDialogState = setMessageDialogState,
        onSuccess = viewModel::launchApp,
        isOffline = offline,
        bootToContainer = false,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluviaMain(
    viewModel: MainViewModel = hiltViewModel(),
    navController: NavHostController = rememberNavController(),
    lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    val state by viewModel.state.collectAsStateWithLifecycle()

    var msgDialogState by rememberSaveable(stateSaver = MessageDialogState.Saver) {
        mutableStateOf(MessageDialogState(false))
    }
    val setMessageDialogState: (MessageDialogState) -> Unit = { msgDialogState = it }
    var membershipPitchTrigger by rememberSaveable { mutableStateOf("launch") }

    var gameFeedbackState by rememberSaveable(stateSaver = GameFeedbackDialogState.Saver) {
        mutableStateOf(GameFeedbackDialogState(false))
    }

    var debugReportState by rememberSaveable(stateSaver = DebugReportDialogState.Saver) {
        mutableStateOf(DebugReportDialogState(false))
    }
    var debugPaywallReason by rememberSaveable { mutableStateOf<String?>(null) }
    var membershipPlansVisible by rememberSaveable { mutableStateOf(false) }
    var membershipSignInVisible by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { Membership.refresh() }
    val plansRequested by Membership.plansRequested
    LaunchedEffect(plansRequested) {
        if (plansRequested) {
            Membership.plansRequested.value = false
            membershipPlansVisible = true
        }
    }
    var debugAccountPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var aiDebugOfferAppId by rememberSaveable { mutableStateOf("") }
    var aiDebugOfferTrigger by rememberSaveable { mutableStateOf("") }
    var debugPreRunVisible by rememberSaveable { mutableStateOf(false) }
    var debugPreRunAppId by rememberSaveable { mutableStateOf("") }
    var debugPreRunOffline by rememberSaveable { mutableStateOf(false) }
    val discordTokenPresent by PrefManager.discordRelayTokenPresent
    // "Use Discord instead" applies to the report being written; it is reset whenever the dialog opens.
    var debugReportUseDiscord by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!PrefManager.discordRelayTokenPresent.value) {
            PrefManager.discordRelayTokenPresent.value = withContext(Dispatchers.IO) {
                PrefManager.discordRelayToken.isNotEmpty()
            }
        }
    }

    var hasBack by rememberSaveable { mutableStateOf(navController.previousBackStackEntry?.destination?.route != null) }

    var isConnecting by rememberSaveable { mutableStateOf(false) }
    var shownPendingLaunchSnackbar by rememberSaveable { mutableStateOf(false) }
    // incremented each time a launch is deferred, so the timeout restarts per request
    var pendingLaunchGeneration by rememberSaveable { mutableIntStateOf(0) }

    var gameBackAction by remember { mutableStateOf<() -> Unit?>({}) }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }

    var openContainerConfigForAppId by rememberSaveable { mutableStateOf<String?>(null) }

    // Track if connection banner was dismissed by user
    var connectionBannerDismissed by rememberSaveable { mutableStateOf(false) }

    // suppress CONNECTING banner during first attempt; DISCONNECTED always shows
    var initialConnectDone by rememberSaveable { mutableStateOf(true) }

    // Track previous connection state to detect actual changes (not just recomposition)
    val previousConnectionState = remember { mutableStateOf(state.connectionState) }

    // Reset dismissed state only when connection state actually changes
    LaunchedEffect(state.connectionState) {
        if (previousConnectionState.value != state.connectionState) {
            connectionBannerDismissed = false
            previousConnectionState.value = state.connectionState
        }
        // first attempt resolved (connected or failed)
        if (state.connectionState != ConnectionState.CONNECTING) {
            initialConnectDone = true
        }
    }

    // Check for updates on app start
    LaunchedEffect(Unit) {
        if (BuildConfig.MODERN_ANDROID || BuildConfig.XR_BUILD) return@LaunchedEffect
        val checkedUpdateInfo = UpdateChecker.checkForUpdate(context)
        if (checkedUpdateInfo != null) {
            val appVersionCode = BuildConfig.VERSION_CODE
            val serverVersionCode = checkedUpdateInfo.versionCode
            Timber.i("Update check: app versionCode=$appVersionCode, server versionCode=$serverVersionCode")
            if (appVersionCode < serverVersionCode) {
                updateInfo = checkedUpdateInfo
                viewModel.setUpdateInfo(checkedUpdateInfo)
            }
        }
    }

    // shared intent-launch path. resolves isOffline at the call site because intent launches can
    // arrive pre-login (cold-boot via stored creds) and downstream cloud-sync needs a settled answer.
    val launchIntentApp: (resolvedAppId: String, hasTemporaryOverride: Boolean, execArgs: String?) -> Unit = { resolvedAppId, hasTemporaryOverride, execArgs ->
        val requestedGameId = runCatching { ContainerUtils.extractGameIdFromContainerId(resolvedAppId) }.getOrNull()
        if (PluviaApp.xEnvironment != null && requestedGameId != null && ActiveGameRegistry.getAppId() == requestedGameId) {
            Timber.i("[PluviaMain]: Game $resolvedAppId already running; bringing XServer screen forward")
            viewModel.setLoadingDialogVisible(false)
            if (navController.currentDestination?.route != PluviaScreen.XServer.route) {
                navController.navigate(PluviaScreen.XServer.route)
            }
        } else {
            MainActivity.wasLaunchedViaExternalIntent = true
            trackGameLaunched(context, resolvedAppId)
            viewModel.setLaunchedAppId(resolvedAppId)
            viewModel.setBootToContainer(false)
            scope.launch(Dispatchers.IO) {
                val gameSource = ContainerUtils.extractGameSourceFromContainerId(resolvedAppId)
                // resolveIntentLaunch already gave Steam its chance to log in
                val isOffline = isLaunchOffline(true)
                // sync viewModel — dialog retries + replaceSteamApi read isOffline.value
                viewModel.setOffline(isOffline)
                preLaunchApp(
                    context = context,
                    appId = resolvedAppId,
                    useTemporaryOverride = hasTemporaryOverride,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = { launchContext, launchAppId ->
                        viewModel.launchAppWithArgs(launchContext, launchAppId, execArgs)
                    },
                    isOffline = isOffline,
                )
            }
        }
    }

    // Steam answers "is it installed" from its service, so a launch with saved creds waits for
    // the login first; before that a game with no container yet reads as not installed.
    // afterSignIn: the library is still syncing right after a sign-in, and a launch before the
    // game's info arrives starts the container with no executable.
    val resolveIntentLaunch: (appId: String, afterSignIn: Boolean, onInstalled: (finalAppId: String) -> Unit) -> Unit = { appId, afterSignIn, onInstalled ->
        val resolve = {
            when (val resolution = resolveGameAppId(context, appId)) {
                is GameResolutionResult.Success -> onInstalled(resolution.finalAppId)

                is GameResolutionResult.NotFound -> {
                    val appName = ContainerUtils.resolveGameName(resolution.originalAppId)
                    Timber.tag("IntentLaunch").w("Game not installed: $appName ($appId)")
                    viewModel.setLoadingDialogVisible(false)
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.SYNC_FAIL,
                        title = context.getString(R.string.game_not_installed_title),
                        message = context.getString(R.string.game_not_installed_message, appName),
                        dismissBtnText = context.getString(R.string.ok),
                    )
                }
            }
        }
        resolve()
    }

    val openLibraryLauncher: (String) -> Unit = { libraryId ->
        MainActivity.wasLaunchedViaExternalIntent = true
        val playing = LibraryRepository.playingLibraryId()
        if (PluviaApp.xEnvironment != null && playing == libraryId) {
            viewModel.setLoadingDialogVisible(false)
            if (navController.currentDestination?.route != PluviaScreen.XServer.route) {
                navController.navigate(PluviaScreen.XServer.route)
            }
        } else if (PluviaApp.xEnvironment != null) {
            viewModel.setLoadingDialogVisible(false)
            SnackbarManager.show(context.getString(R.string.cerberus_launcher_other_session))
        } else {
            CerberusNavigation.requestLibraryLaunch(libraryId)
            val homeRoute = PluviaScreen.Home.route + "?offline={offline}"
            if (navController.currentDestination?.route != homeRoute) {
                navController.navigate(PluviaScreen.Home.route + "?offline=false") {
                    popUpTo(navController.graph.startDestinationId) { saveState = false }
                }
            }
        }
    }

    // process pending launch request from cold start (event bus has no replay)
    LaunchedEffect(Unit) {
        MainActivity.consumePendingLaunchRequest()?.let { launchRequest ->
            val libraryId = launchRequest.libraryId
            if (!libraryId.isNullOrBlank()) {
                Timber.i("[PluviaMain]: Processing pending library launch for $libraryId")
                openLibraryLauncher(libraryId)
                return@let
            }
            Timber.i("[PluviaMain]: Processing pending launch request for app ${launchRequest.appId}")
            // defer if service isn't ready yet — will be processed on ServiceReady/OnLogonEnded
            // consume+requeue is safe: both calls are non-suspending, so no other coroutine
            // can interleave between them on the main dispatcher (cooperative scheduling).
            if (needsDeferLaunch(context, launchRequest.appId)) {
                MainActivity.setPendingLaunchRequest(launchRequest)
                pendingLaunchGeneration++
                shownPendingLaunchSnackbar = showDeferredLaunchSnackbar(context, launchRequest.appId)
                return@let
            }
            resolveIntentLaunch(launchRequest.appId, false) { finalAppId ->
                if (launchRequest.containerConfig != null) {
                    IntentLaunchManager.applyTemporaryConfigOverride(
                        context, launchRequest.appId, launchRequest.containerConfig,
                    )
                }
                launchIntentApp(finalAppId, launchRequest.containerConfig != null, launchRequest.execArgs)
            }
        }
    }

    // timeout stale pending requests — if service never starts, don't hang indefinitely
    // keyed on generation so timeout restarts each time a new request is deferred
    LaunchedEffect(pendingLaunchGeneration) {
        if (pendingLaunchGeneration == 0) return@LaunchedEffect
        delay(PENDING_LAUNCH_TIMEOUT_MS)
        MainActivity.peekPendingLaunchRequest()?.let { request ->
            val waitsOnSignIn = signInNeededFor(context, request.appId) != null
            // a Steam sign-in takes the user longer than this; the request stays until they finish
            if (waitsOnSignIn && ContainerUtils.extractGameSourceFromContainerId(request.appId) == GameSource.STEAM) return@let
            if (needsDeferLaunch(context, request.appId)) {
                Timber.tag("IntentLaunch").w("Pending launch timed out for ${request.appId}")
                MainActivity.consumePendingLaunchRequest()
                // the sign-in snackbar already named the cause
                if (!waitsOnSignIn) SnackbarManager.show(context.getString(R.string.intent_launch_service_timeout))
            }
        }
    }

    // shared handler for deferred intent launches (Steam login, GOG/Epic/Amazon service startup)
    val processPendingLaunch: (String) -> Unit = { reason ->
        MainActivity.consumePendingLaunchRequest()?.let { launchRequest ->
            val libraryId = launchRequest.libraryId
            if (!libraryId.isNullOrBlank()) {
                Timber.tag("IntentLaunch").i("Processing deferred library launch for $libraryId ($reason)")
                openLibraryLauncher(libraryId)
                return@let
            }
            Timber.tag("IntentLaunch")
                .i("Processing pending launch for ${launchRequest.appId} ($reason)")
            resolveIntentLaunch(launchRequest.appId, reason == PENDING_AFTER_SIGN_IN) { finalAppId ->
                if (launchRequest.containerConfig != null) {
                    IntentLaunchManager.applyTemporaryConfigOverride(
                        context, launchRequest.appId, launchRequest.containerConfig,
                    )
                }
                val homeRoute = PluviaScreen.Home.route + "?offline={offline}"
                if (navController.currentDestination?.route != homeRoute) {
                    navController.navigate(PluviaScreen.Home.route + "?offline=false") {
                        popUpTo(navController.graph.startDestinationId) { saveState = false }
                    }
                }
                // finalAppId — track what actually launched (may differ from launchRequest.appId after resolution)
                launchIntentApp(finalAppId, launchRequest.containerConfig != null, launchRequest.execArgs)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.uiEvent.collect { event ->
            when (event) {
                MainViewModel.MainUiEvent.LaunchApp -> {
                    navController.navigate(PluviaScreen.XServer.route)
                }

                is MainViewModel.MainUiEvent.ExternalGameLaunch -> {
                    val libraryId = event.libraryId
                    if (!libraryId.isNullOrBlank()) {
                        Timber.i("[PluviaMain]: Received library launch for $libraryId")
                        openLibraryLauncher(libraryId)
                        return@collect
                    }
                    Timber.i("[PluviaMain]: Received ExternalGameLaunch UI event for app ${event.appId}")

                    // defer if service isn't ready yet
                    if (needsDeferLaunch(context, event.appId)) {
                        // preserve any container config override already applied by handleLaunchIntent
                        MainActivity.setPendingLaunchRequest(
                            IntentLaunchManager.LaunchRequest(
                                appId = event.appId,
                                containerConfig = IntentLaunchManager.getTemporaryOverride(event.appId),
                                execArgs = event.execArgs,
                            )
                        )
                        pendingLaunchGeneration++
                        shownPendingLaunchSnackbar = showDeferredLaunchSnackbar(context, event.appId)
                        return@collect
                    }

                    resolveIntentLaunch(event.appId, false) { finalAppId ->
                        launchIntentApp(
                            finalAppId,
                            IntentLaunchManager.hasTemporaryOverride(finalAppId),
                            event.execArgs,
                        )
                    }
                }

                MainViewModel.MainUiEvent.OnBackPressed -> {
                    if (debugPaywallReason != null) {
                        debugPaywallReason = null
                        debugReportState = debugReportState.copy(
                            visible = true,
                            phase = DebugReportDialogState.PHASE_COMPOSE,
                        )
                    } else if (debugReportState.visible) {
                        if (debugReportState.phase != DebugReportDialogState.PHASE_SENDING) {
                            debugReportState = debugReportState.copy(visible = false)
                            scope.markAppliedReported(context, debugReportState)
                        }
                    } else if (PluviaApp.xEnvironment != null) {
                        gameBackAction?.invoke() ?: run { navController.popBackStack() }
                    } else if (hasBack) {
                        // TODO: check if back leads to log out and present confidence modal
                        navController.popBackStack()
                    } else {
                        // TODO: quit app?
                    }
                }

                MainViewModel.MainUiEvent.OnLoggedOut -> {
                    // Clear persisted route so next login starts fresh from Home
                    viewModel.clearPersistedRoute()
                    // Pop stack and go back to login
                    navController.popBackStack(
                        route = PluviaScreen.LoginUser.route,
                        inclusive = false,
                        saveState = false,
                    )
                }

                is MainViewModel.MainUiEvent.OnLogonEnded -> {
                    when (event.result) {
                        LoginResult.Success -> {
                            val pending = MainActivity.peekPendingLaunchRequest()
                            if (pending != null && !needsDeferLaunch(context, pending.appId)) {
                                processPendingLaunch(PENDING_AFTER_SIGN_IN)
                            } else if (pending == null && PluviaApp.xEnvironment == null) {
                                val currentRoute = navController.currentDestination?.route
                                val targetRoute = viewModel.getPersistedRoute() ?: PluviaScreen.Home.route
                                if (currentRoute == PluviaScreen.LoginUser.route) {
                                    navController.navigateFromLoginIfNeeded(targetRoute, "LogonEnded")
                                } else if (currentRoute == PluviaScreen.Home.route + "?offline={offline}") {
                                    // Go online in place: re-navigating would rebuild Home and
                                    // flash the library back to its loading state.
                                    val homeEntry = navController.currentBackStackEntry
                                    val isCurrentlyOffline = homeEntry?.savedStateHandle?.get<Boolean>(HOME_OFFLINE_STATE_KEY)
                                        ?: homeEntry?.arguments?.getBoolean("offline")
                                        ?: false
                                    if (isCurrentlyOffline) {
                                        homeEntry?.savedStateHandle?.set(HOME_OFFLINE_STATE_KEY, false)
                                    }
                                }
                            }
                        }

                        LoginResult.Failed -> {
                            Timber.i("Login failed: ${event.result}")
                            consumePendingSteamLoginError(context)
                        }

                        else -> {
                            Timber.i("Received non-result: ${event.result}")
                        }
                    }
                }

                is MainViewModel.MainUiEvent.SteamDisconnected -> {
                    if (event.isTerminal) {
                        shownPendingLaunchSnackbar = false
                        consumePendingSteamLoginError(context)
                    } else if (!shownPendingLaunchSnackbar) {
                        val appId = MainActivity.peekPendingLaunchRequest()?.appId
                        if (appId != null && needsDeferLaunch(context, appId)) {
                            shownPendingLaunchSnackbar = true
                            SnackbarManager.show(context.getString(R.string.intent_launch_steam_pending))
                        }
                    }
                }

                MainViewModel.MainUiEvent.ServiceReady -> {
                    val pending = MainActivity.peekPendingLaunchRequest()
                    // a Steam request is released by the logon result, not by a store service starting
                    // mid sign-in (creds are saved before the logon completes)
                    if (pending != null && !needsDeferLaunch(context, pending.appId) &&
                        ContainerUtils.extractGameSourceFromContainerId(pending.appId) != GameSource.STEAM
                    ) {
                        processPendingLaunch("service now ready")
                    }
                }

                MainViewModel.MainUiEvent.ShowDiscordSupportDialog -> {
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.DISCORD,
                        title = context.getString(R.string.main_discord_support_title),
                        message = context.getString(R.string.main_discord_support_message),
                        confirmBtnText = context.getString(R.string.main_open_discord),
                        dismissBtnText = context.getString(R.string.close),
                    )
                }

                is MainViewModel.MainUiEvent.ShowGameFeedbackDialog -> {
                    gameFeedbackState = GameFeedbackDialogState(
                        visible = true,
                        appId = event.appId,
                    )
                }

                is MainViewModel.MainUiEvent.ShowMembershipPitch -> {
                    val gameName = ContainerUtils.resolveGameName(event.appId)
                    PrefManager.lastWarmPitchTime = System.currentTimeMillis()
                    membershipPitchTrigger = event.trigger
                    trackMembershipPrompt("membership_prompt_shown", event.trigger)
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.SUPPORT,
                        title = if (event.trigger == "five_star") {
                            context.getString(R.string.pitch_five_star_title, gameName)
                        } else {
                            context.getString(R.string.pitch_session_title, gameName)
                        },
                        message = Membership.pitchMessage(context),
                        confirmBtnText = context.getString(R.string.main_join_kofi),
                        dismissBtnText = context.getString(R.string.close),
                    )
                }

                is MainViewModel.MainUiEvent.ShowDebugReportDialog -> {
                    val runConversationId = SupportSession.conversationForRun(event.appId)
                    if (runConversationId != null) {
                        SupportRunFollowUp.start(context, event.appId, runConversationId, viewModel.pendingDebugReport(event.appId))
                        SupportSession.pendingConversationId.value = runConversationId
                    } else {
                        debugReportState = DebugReportDialogState(
                            visible = true,
                            appId = event.appId,
                            gameName = withContext(Dispatchers.IO) { ContainerUtils.resolveGameName(event.appId) },
                            deviceName = HardwareUtils.getMachineName(),
                            issueText = withContext(Dispatchers.IO) { SupportAppliedRun.pending(context, event.appId)?.issueText }.orEmpty(),
                            preparing = true,
                        )
                        scope.launch {
                            AccountApi.loadSignedInState()
                            SupportApi.checkAvailability()
                        }
                        trackAiDebug(
                            "ai_debug_report_shown",
                            mapOf("discord_linked" to PrefManager.discordRelayTokenPresent.value),
                        )
                    }
                }

                is MainViewModel.MainUiEvent.ShowAiDebugOffer -> {
                    aiDebugOfferAppId = event.appId
                    aiDebugOfferTrigger = event.trigger
                    AccountApi.loadSignedInState()
                    trackAiDebugOffer("ai_debug_offer_shown", event.appId, event.trigger)
                    val offerMessage = context.getString(
                        R.string.debug_offer_message,
                        ContainerUtils.resolveGameName(event.appId),
                    )
                    val trialNote = if (Membership.aiTrialOffered()) " " + context.getString(R.string.debug_trial_note) else ""
                    msgDialogState = MessageDialogState(
                        visible = true,
                        type = DialogType.AI_DEBUG_OFFER,
                        title = context.getString(R.string.debug_offer_title),
                        message = offerMessage + trialNote,
                        confirmBtnText = context.getString(R.string.debug_offer_confirm),
                        dismissBtnText = context.getString(R.string.close),
                    )
                }
            }
        }
    }

    LaunchedEffect(navController) {
        Timber.i("navController changed")

        if (!state.hasLaunched) {
            viewModel.setHasLaunched(true)

            Timber.i("Creating on destination changed listener")

            PluviaApp.onDestinationChangedListener = NavController.OnDestinationChangedListener { _, destination, _ ->
                Timber.i("onDestinationChanged to ${destination.route}")
                // in order not to trigger the screen changed launch effect
                viewModel.setCurrentScreen(destination.route)
            }
            PluviaApp.events.emit(AndroidEvent.StartOrientator)
        } else {
            PluviaApp.onDestinationChangedListener?.let {
                navController.removeOnDestinationChangedListener(it)
            }
        }

        PluviaApp.onDestinationChangedListener?.let {
            navController.addOnDestinationChangedListener(it)
        }
    }

    // TODO merge to VM?
    LaunchedEffect(state.currentScreen) {
        // do the following each time we navigate to a new screen
        if (state.resettedScreen != state.currentScreen) {
            viewModel.setScreen()
            // Log.d("PluviaMain", "Screen changed to $currentScreen, resetting some values")
            // TODO: remove this if statement once XServerScreen orientation change bug is fixed
            if (state.currentScreen != PluviaScreen.XServer) {
                PluviaApp.events.emit(AndroidEvent.SetSystemUIVisibility(true))

                // reset system ui visibility based on user preference
                // TODO: add option for user to set
                // reset available orientations
                PluviaApp.events.emit(AndroidEvent.SetAllowedOrientation(EnumSet.of(Orientation.UNSPECIFIED)))
            }
            // find out if back is available
            hasBack = navController.previousBackStackEntry?.destination?.route != null
        }
    }

    // Listen for connection state changes - reset local isConnecting flag
    LaunchedEffect(state.isSteamConnected) {
        if (state.isSteamConnected) {
            isConnecting = false
        }
    }

    // Listen for save container config prompt
    var pendingSaveAppId by rememberSaveable { mutableStateOf<String?>(null) }
    val onPromptSaveConfig: (AndroidEvent.PromptSaveContainerConfig) -> Unit = { event ->
        pendingSaveAppId = event.appId
        msgDialogState = MessageDialogState(
            visible = true,
            type = DialogType.SAVE_CONTAINER_CONFIG,
            title = context.getString(R.string.save_container_settings_title),
            message = context.getString(R.string.save_container_settings_message),
            confirmBtnText = context.getString(R.string.save),
            dismissBtnText = context.getString(R.string.discard),
        )
    }

    // Listen for game feedback request
    val onShowGameFeedback: (AndroidEvent.ShowGameFeedback) -> Unit = { event ->
        gameFeedbackState = GameFeedbackDialogState(
            visible = true,
            appId = event.appId,
        )
    }

    LaunchedEffect(Unit) {
        PluviaApp.events.on<AndroidEvent.PromptSaveContainerConfig, Unit>(onPromptSaveConfig)
        PluviaApp.events.on<AndroidEvent.ShowGameFeedback, Unit>(onShowGameFeedback)
    }

    DisposableEffect(Unit) {
        onDispose {
            PluviaApp.events.off<AndroidEvent.PromptSaveContainerConfig, Unit>(onPromptSaveConfig)
            PluviaApp.events.off<AndroidEvent.ShowGameFeedback, Unit>(onShowGameFeedback)
        }
    }

    ErrorSoundOnDialog(msgDialogState.visible, msgDialogState.type)
    val onDismissRequest: (() -> Unit)?
    val onDismissClick: (() -> Unit)?
    val onConfirmClick: (() -> Unit)?
    var onActionClick: (() -> Unit)? = null
    when (msgDialogState.type) {
        DialogType.DISCORD -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                uriHandler.openUri("https://discord.gg/2hKv4VfZfE")
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.SUPPORT -> {
            onConfirmClick = {
                trackMembershipPrompt("membership_prompt_clicked", membershipPitchTrigger)
                msgDialogState = MessageDialogState(visible = false)
                membershipPlansVisible = true
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(visible = false)
            }
            onDismissClick = {
                msgDialogState = MessageDialogState(visible = false)
            }
        }

        DialogType.SYNC_CONFLICT -> {
            onConfirmClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    preferredSave = SaveLocation.Remote,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    preferredSave = SaveLocation.Local,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(false)
            }
        }

        DialogType.EA_SYNC_CONFLICT -> {
            onConfirmClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    eaPreferredSave = SaveLocation.Remote,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    eaPreferredSave = SaveLocation.Local,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(false)
            }
        }

        DialogType.ROCKSTAR_SYNC_CONFLICT -> {
            onConfirmClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    rockstarPreferredSave = SaveLocation.Remote,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    rockstarPreferredSave = SaveLocation.Local,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(false)
            }
        }

        DialogType.UBISOFT_SYNC_CONFLICT -> {
            onConfirmClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ubisoftPreferredSave = SaveLocation.Remote,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissClick = {
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ubisoftPreferredSave = SaveLocation.Local,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
                msgDialogState = MessageDialogState(false)
            }
            onDismissRequest = {
                msgDialogState = MessageDialogState(false)
            }
        }

        DialogType.SYNC_FAIL -> {
            onConfirmClick = null
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.EXECUTABLE_NOT_FOUND -> {
            onConfirmClick = null
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onActionClick = {
                setMessageDialogState(MessageDialogState(false))
                openContainerConfigForAppId = state.launchedAppId
            }
        }

        DialogType.SYNC_IN_PROGRESS -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    skipCloudSync = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.PENDING_UPLOAD_IN_PROGRESS -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.PENDING_UPLOAD -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_SESSION_ACTIVE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.ACCOUNT_SESSION_ACTIVE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                viewModel.viewModelScope.launch {
                    preLaunchApp(
                        context = context,
                        appId = state.launchedAppId,
                        setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                        setLoadingProgress = viewModel::setLoadingDialogProgress,
                        setLoadingMessage = viewModel::setLoadingDialogMessage,
                        setMessageDialogState = setMessageDialogState,
                        onSuccess = viewModel::launchApp,
                        isOffline = viewModel.isOffline.value,
                    )
                }
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_SESSION_SUSPENDED -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.PENDING_OPERATION_NONE -> {
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = null
        }

        DialogType.MULTIPLE_PENDING_OPERATIONS -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                preLaunchApp(
                    context = context,
                    appId = state.launchedAppId,
                    ignorePendingOperations = true,
                    setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                    setLoadingProgress = viewModel::setLoadingDialogProgress,
                    setLoadingMessage = viewModel::setLoadingDialogMessage,
                    setMessageDialogState = setMessageDialogState,
                    onSuccess = viewModel::launchApp,
                    isOffline = viewModel.isOffline.value,
                    bootToContainer = state.bootToContainer,
                )
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.CRASH -> {
            onDismissClick = null
            onDismissRequest = {
                viewModel.setHasCrashedLastStart(false)
                setMessageDialogState(MessageDialogState(false))
            }
            onConfirmClick = {
                viewModel.setHasCrashedLastStart(false)
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.SAVE_CONTAINER_CONFIG -> {
            onConfirmClick = {
                // Save the container config permanently
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.getEffectiveContainerConfig(context, appId)?.let { config ->
                        ContainerUtils.applyToContainer(context, appId, config)
                        Timber.i("[PluviaMain]: Saved container configuration for app $appId")
                    }
                    // Clear the temporary override after saving
                    IntentLaunchManager.clearTemporaryOverride(appId)
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissClick = {
                // Discard the temporary config and restore original
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.restoreOriginalConfiguration(context, appId)
                    IntentLaunchManager.clearTemporaryOverride(appId)
                    Timber.i("[PluviaMain]: Discarded temporary config and restored original for app $appId")
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                // Treat closing dialog as discard
                pendingSaveAppId?.let { appId ->
                    IntentLaunchManager.restoreOriginalConfiguration(context, appId)
                    IntentLaunchManager.clearTemporaryOverride(appId)
                }
                pendingSaveAppId = null
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.APP_UPDATE -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                val updateInfo = viewModel.updateInfo.value
                if (updateInfo != null) {
                    scope.launch {
                        viewModel.setLoadingDialogVisible(true)
                        viewModel.setLoadingDialogMessage("Downloading update...")
                        viewModel.setLoadingDialogProgress(0f)

                        val success = UpdateInstaller.downloadAndInstall(
                            context = context,
                            downloadUrl = updateInfo.downloadUrl,
                            versionName = updateInfo.versionName,
                            onProgress = { progress ->
                                viewModel.setLoadingDialogProgress(progress)
                            },
                        )

                        viewModel.setLoadingDialogVisible(false)
                        if (!success) {
                            msgDialogState = MessageDialogState(
                                visible = true,
                                type = DialogType.SYNC_FAIL,
                                title = context.getString(R.string.main_update_failed_title),
                                message = context.getString(R.string.main_update_failed_message),
                                dismissBtnText = context.getString(R.string.ok),
                            )
                        }
                    }
                }
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
            }
        }

        DialogType.AI_DEBUG_OFFER -> {
            onConfirmClick = {
                setMessageDialogState(MessageDialogState(false))
                if (aiDebugOfferAppId.isNotEmpty()) {
                    trackAiDebugOffer("ai_debug_offer_accepted", aiDebugOfferAppId, aiDebugOfferTrigger)
                    SupportSession.clearRun(aiDebugOfferAppId)
                    debugPreRunAppId = aiDebugOfferAppId
                    debugPreRunOffline = viewModel.isOffline.value
                    debugPreRunVisible = true
                }
            }
            onDismissClick = {
                setMessageDialogState(MessageDialogState(false))
                if (aiDebugOfferAppId.isNotEmpty()) {
                    trackAiDebugOffer("ai_debug_offer_dismissed", aiDebugOfferAppId, aiDebugOfferTrigger)
                }
            }
            onDismissRequest = {
                setMessageDialogState(MessageDialogState(false))
                if (aiDebugOfferAppId.isNotEmpty()) {
                    trackAiDebugOffer("ai_debug_offer_dismissed", aiDebugOfferAppId, aiDebugOfferTrigger)
                }
            }
        }

        DialogType.WORKSHOP_UPDATE_PROMPT -> {
            onConfirmClick = {
                workshopUpdateDeferred?.complete(true)
            }
            onDismissClick = {
                workshopUpdateDeferred?.complete(false)
            }
            onDismissRequest = {
                workshopUpdateDeferred?.complete(false)
            }
        }

        DialogType.STEAM_UPDATE_PROMPT -> {
            onConfirmClick = {
                steamUpdateDeferred?.complete(true)
            }
            onDismissClick = {
                steamUpdateDeferred?.complete(false)
            }
            onDismissRequest = {
                steamUpdateDeferred?.complete(false)
            }
        }

        else -> {
            onDismissRequest = null
            onDismissClick = null
            onConfirmClick = null
        }
    }

    val snackbarController = LocalSnackbarHostController.current
    var exitSnackbarVisible by remember { mutableStateOf(false) }

    LaunchedEffect(snackbarController) {
        SnackbarManager.messages.collect { message ->
            if (
                withTimeoutOrNull(SNACKBAR_SHOW_TIMEOUT_MS) {
                    snackbarController.hostState.showSnackbar(message)
                } == null
            ) {
                Timber.w("[Snackbar]: Display timed out before dismissal")
            }
            // snackbar dismissed (timeout or new message) — reset exit flag
            exitSnackbarVisible = false
        }
    }

    UiSoundLifecycle(gameRunning = state.currentScreen == PluviaScreen.XServer)
    LaunchedEffect(state.currentScreen == PluviaScreen.XServer) {
        ThemeManager.setGameRunning(state.currentScreen == PluviaScreen.XServer)
    }
    SupportReplyEffects(
        gameRunning = state.currentScreen == PluviaScreen.XServer,
        canOpenSupport = state.currentScreen == PluviaScreen.Home ||
            state.currentScreen == PluviaScreen.Settings ||
            state.currentScreen == PluviaScreen.Chat,
        hostState = snackbarController.hostState,
        onOpenConversation = { conversationId ->
            SupportSession.pendingConversationId.value = conversationId
            navController.navigate(PluviaScreen.Support.route) { launchSingleTop = true }
        },
    )

    BackHandler(enabled = state.loadingDialogVisible && PluviaApp.xEnvironment == null) {
        // TODO: Make prelaunch/loading operations cancellable so Back can exit safely.
    }

    PluviaTheme(
        isDark = when (state.appTheme) {
            AppTheme.AUTO -> isSystemInDarkTheme()
            AppTheme.DAY -> false
            AppTheme.NIGHT -> true
            AppTheme.AMOLED -> true
        },
        isAmoled = (state.appTheme == AppTheme.AMOLED),
        style = state.paletteStyle,
        spec = ThemeManager.activeSpec.collectAsStateWithLifecycle().value,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LoadingDialog(
                visible = state.loadingDialogVisible,
                progress = state.loadingDialogProgress,
                message = state.loadingDialogMessage,
                onSkip = LaunchSkip.action.collectAsStateWithLifecycle().value,
            )

            MessageDialog(
                visible = msgDialogState.visible,
                onDismissRequest = onDismissRequest,
                onConfirmClick = onConfirmClick,
                confirmBtnText = msgDialogState.confirmBtnText,
                onDismissClick = onDismissClick,
                dismissBtnText = msgDialogState.dismissBtnText,
                onActionClick = onActionClick,
                actionBtnText = msgDialogState.actionBtnText,
                icon = msgDialogState.type.icon,
                title = msgDialogState.title,
                message = msgDialogState.message,
                defaultFocus = msgDialogState.type.defaultFocus,
            )

            val scope = rememberCoroutineScope()
            var containerConfigForDialog by remember(openContainerConfigForAppId) { mutableStateOf<ContainerData?>(null) }
            LaunchedEffect(openContainerConfigForAppId) {
                val appId = openContainerConfigForAppId
                if (appId == null) {
                    containerConfigForDialog = null
                    return@LaunchedEffect
                }
                containerConfigForDialog = withContext(Dispatchers.IO) {
                    val container = ContainerUtils.getOrCreateContainer(context, appId)
                    ContainerUtils.toContainerData(container)
                }
            }
            openContainerConfigForAppId?.let { appId ->
                containerConfigForDialog?.let { config ->
                    ContainerConfigDialog(
                        visible = true,
                        title = context.getString(R.string.container_config_title),
                        initialConfig = config,
                        onDismissRequest = { openContainerConfigForAppId = null },
                        onSave = { newConfig ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    ContainerUtils.applyToContainer(context, appId, newConfig)
                                }
                                openContainerConfigForAppId = null
                            }
                        },
                        // not probed here: the html5 entry shows only for a container that is already html5.
                        html5 = app.gamenative.ui.component.dialog.Html5DialogOptions(
                            appId = appId,
                            available = false,
                            onSave = { newConfig, onComplete ->
                                // the helper shows the rejection snackbar; the caller only decides dialog fate.
                                scope.launch {
                                    try {
                                        if (ContainerUtils.applyToContainerGated(context, appId, newConfig)) {
                                            openContainerConfigForAppId = null
                                        }
                                    } finally {
                                        onComplete()
                                    }
                                }
                            },
                        ),
                    )
                }
            }

            GameFeedbackDialog(
                state = gameFeedbackState,
                onStateChange = { gameFeedbackState = it },
                onSubmit = { feedbackState ->
                    Timber.d(
                        "GameFeedback: onSubmit called with rating=${feedbackState.rating}, tags=${feedbackState.selectedTags}, text=${
                            feedbackState.feedbackText.take(
                                20,
                            )
                        }",
                    )
                    try {
                        // Get the container for the app
                        val appId = feedbackState.appId
                        Timber.d("GameFeedback: Got appId=$appId")

                        // Submit feedback via worker API
                        Timber.d("GameFeedback: Starting coroutine for submission")
                        viewModel.viewModelScope.launch {
                            Timber.d("GameFeedback: Inside coroutine scope")
                            try {
                                Timber.d("GameFeedback: Calling submitGameFeedback with rating=${feedbackState.rating}")
                                val result = GameFeedbackUtils.submitGameFeedback(
                                    context = context,
                                    appId = appId,
                                    rating = feedbackState.rating,
                                    tags = feedbackState.selectedTags.toList(),
                                    notes = feedbackState.feedbackText.takeIf { it.isNotBlank() },
                                )

                                Timber.d("GameFeedback: Submission returned $result")
                                if (result) {
                                    Timber.d("GameFeedback: Showing success snackbar")
                                    SnackbarManager.show("Thank you for your feedback!")
                                } else {
                                    Timber.d("GameFeedback: Showing failure snackbar")
                                    SnackbarManager.show("Failed to submit feedback")
                                }
                            } catch (e: Exception) {
                                Timber.e(e, "GameFeedback: Error submitting game feedback")
                                SnackbarManager.show("Error submitting feedback")
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "GameFeedback: Error preparing game feedback")
                        SnackbarManager.show("Failed to submit feedback")
                    } finally {
                        // Close the dialog regardless of success
                        Timber.d("GameFeedback: Closing dialog")
                        gameFeedbackState = GameFeedbackDialogState(visible = false)
                        viewModel.onGameFeedbackResolved(context, feedbackState.rating, feedbackState.selectedTags)
                    }
                },
                onDismiss = {
                    gameFeedbackState = GameFeedbackDialogState(visible = false)
                    viewModel.onGameFeedbackResolved(context, null)
                },
                onDiscordSupport = {
                    uriHandler.openUri("https://discord.gg/2hKv4VfZfE")
                },
            )

            val openDiscordConnect: () -> Unit = {
                val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02x".format(it) }
                PrefManager.discordOauthNonce = nonce
                trackAiDebug(
                    "ai_debug_discord_connect_clicked",
                    mapOf("surface" to if (debugPaywallReason != null) "paywall" else "report"),
                )
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(context, Uri.parse("${DebugReportApi.OAUTH_START_URL}?app_state=$nonce"))
            }

            val shareDebugLog: () -> Unit = {
                val reportDir = File(debugReportState.reportDir)
                val files = listOf(
                    DebugReportUtils.logFile(reportDir),
                    DebugReportUtils.perfFile(reportDir),
                    DebugReportUtils.logcatFile(reportDir),
                    DebugReportUtils.cpuProfileFile(reportDir),
                    DebugReportUtils.exitTraceFile(reportDir),
                )
                    .filter { it.exists() }
                if (files.isNotEmpty()) {
                    val uris = files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) }
                    val intent = if (uris.size == 1) {
                        Intent(Intent.ACTION_SEND).apply {
                            type = if (files.single().name.endsWith(".gz")) "application/gzip" else "application/json"
                            putExtra(Intent.EXTRA_STREAM, uris.single())
                        }
                    } else {
                        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "*/*"
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                        }
                    }
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(
                        Intent.createChooser(intent, context.getString(R.string.debug_report_share_log_title)),
                    )
                }
            }

            val submitViaDiscord: () -> Unit = submit@{
                val current = debugReportState
                if (current.reportDir.isEmpty()) return@submit
                debugReportState = current.copy(visible = true, phase = DebugReportDialogState.PHASE_SENDING)
                scope.launch {
                    val dir = File(current.reportDir)
                    val header = withContext(Dispatchers.IO) {
                        if (DebugReportUtils.writeIssueText(dir, current.issueText)) {
                            DebugReportUtils.readHeader(dir)
                        } else {
                            null
                        }
                    }
                    val logFile = DebugReportUtils.logFile(dir)
                    if (header == null || !logFile.exists()) {
                        debugReportState = debugReportState.copy(phase = DebugReportDialogState.PHASE_ERROR)
                        return@launch
                    }
                    val perfFile = DebugReportUtils.perfFile(dir)
                    val logcatFile = DebugReportUtils.logcatFile(dir)
                    when (val result = DebugReportApi.submit(header, logFile, PrefManager.discordRelayToken, perfFile, logcatFile)) {
                        is DebugReportApi.SubmitResult.Success -> {
                            trackAiDebug("ai_debug_report_result", mapOf("result" to "success", "path" to "discord"))
                            withContext(Dispatchers.IO) {
                                DebugReportUtils.deleteReport(dir)
                                SupportAppliedRun.recordReportedRun(context, current.appId, header)
                            }
                            debugReportState = debugReportState.copy(
                                phase = DebugReportDialogState.PHASE_SUCCESS,
                                threadUrl = result.threadUrl,
                            )
                        }

                        is DebugReportApi.SubmitResult.Forbidden -> {
                            debugReportState = debugReportState.copy(visible = false)
                            val reason = result.reason.ifEmpty { "no_subscription" }
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "forbidden", "reason" to reason, "path" to "discord"),
                            )
                            if (reason == "not_linked" && !PrefManager.discordRelayTokenPresent.value) {
                                debugPaywallReason = reason
                            } else {
                                membershipPlansVisible = true
                            }
                        }

                        is DebugReportApi.SubmitResult.Failure -> {
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "failure", "reason" to result.message, "path" to "discord"),
                            )
                            debugReportState = debugReportState.copy(phase = DebugReportDialogState.PHASE_ERROR)
                        }
                    }
                }
            }

            val submitDebugReport: () -> Unit = submit@{
                val current = debugReportState
                if (current.reportDir.isEmpty()) return@submit
                if (SupportApi.available.value == false) {
                    submitViaDiscord()
                    return@submit
                }
                if (!PrefManager.gameNativeSignedIn.value) {
                    debugAccountPrompt = SUPPORT_PROMPT_SIGN_IN
                    return@submit
                }
                debugReportState = current.copy(visible = true, phase = DebugReportDialogState.PHASE_SENDING)
                scope.launch {
                    val outcome = SupportReportSubmitter.submit(context, current)
                    val composeAgain = { debugReportState = debugReportState.copy(visible = true, phase = DebugReportDialogState.PHASE_COMPOSE) }
                    when (outcome) {
                        is SupportReportSubmitter.Outcome.Sent -> {
                            trackAiDebug("ai_debug_report_result", mapOf("result" to "success", "path" to "app"))
                            withContext(Dispatchers.IO) {
                                val dir = File(current.reportDir)
                                val header = DebugReportUtils.readHeader(dir)
                                DebugReportUtils.deleteReport(dir)
                                SupportAppliedRun.recordReportedRun(context, current.appId, header)
                            }
                            debugReportState = debugReportState.copy(visible = false)
                            SupportSession.pendingConversationId.value = outcome.conversationId
                            navController.navigate(PluviaScreen.Support.route) { launchSingleTop = true }
                        }
                        SupportReportSubmitter.Outcome.Unavailable -> {
                            if (PrefManager.discordRelayTokenPresent.value) submitViaDiscord() else composeAgain()
                        }
                        SupportReportSubmitter.Outcome.SignedOut -> {
                            composeAgain()
                            debugAccountPrompt = SUPPORT_PROMPT_SIGN_IN
                        }
                        is SupportReportSubmitter.Outcome.Forbidden -> {
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "forbidden", "reason" to outcome.reason, "path" to "app"),
                            )
                            composeAgain()
                            debugAccountPrompt = outcome.reason
                        }
                        SupportReportSubmitter.Outcome.PlanPending -> {
                            composeAgain()
                            SnackbarManager.show(context.getString(R.string.support_plan_pending))
                        }
                        SupportReportSubmitter.Outcome.LimitReached -> {
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "failure", "reason" to SupportApi.REASON_FAIR_USE, "path" to "app"),
                            )
                            composeAgain()
                            SnackbarManager.show(SupportReportSubmitter.limitReachedText(context))
                        }
                        SupportReportSubmitter.Outcome.RateLimited -> {
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "failure", "reason" to SupportApi.REASON_RATE_LIMITED, "path" to "app"),
                            )
                            debugReportState = debugReportState.copy(phase = DebugReportDialogState.PHASE_ERROR)
                            SnackbarManager.show(context.getString(R.string.support_problem_rate_limited))
                        }
                        is SupportReportSubmitter.Outcome.Failed -> {
                            trackAiDebug(
                                "ai_debug_report_result",
                                mapOf("result" to "failure", "reason" to outcome.reason, "path" to "app"),
                            )
                            debugReportState = debugReportState.copy(phase = DebugReportDialogState.PHASE_ERROR)
                        }
                    }
                }
            }

            LaunchedEffect(debugPreRunVisible) {
                if (!debugPreRunVisible) return@LaunchedEffect
                if (AccountApi.loadSignedInState() && AccountApi.account.value == null) AccountApi.fetchAccount()
                SupportApi.checkAvailability()
            }

            DebugPreRunDialog(
                visible = debugPreRunVisible,
                runParams = DebugRunParamsHolder.get(debugPreRunAppId),
                onStart = {
                    debugPreRunVisible = false
                    startDebugRun(context, viewModel, debugPreRunAppId, debugPreRunOffline, setMessageDialogState)
                },
                onDismiss = {
                    debugPreRunVisible = false
                    DebugRunParamsHolder.clear(debugPreRunAppId)
                },
            )

            LaunchedEffect(debugReportState.preparing, debugReportState.appId) {
                if (!debugReportState.preparing) return@LaunchedEffect
                val appId = debugReportState.appId
                val pending = viewModel.pendingDebugReport(appId)
                val dir = if (pending != null) {
                    pending.await()
                } else {
                    withContext(Dispatchers.IO) { DebugReportUtils.newestReport(context, appId) }
                }
                val header = dir?.let { withContext(Dispatchers.IO) { DebugReportUtils.readHeader(it) } }
                if (debugReportState.appId != appId) return@LaunchedEffect
                debugReportState = if (dir == null) {
                    debugReportState.copy(preparing = false, phase = DebugReportDialogState.PHASE_NO_LOG)
                } else {
                    debugReportState.copy(
                        preparing = false,
                        reportDir = dir.absolutePath,
                        gameName = header?.optString("gameName").takeUnless { it.isNullOrEmpty() } ?: debugReportState.gameName,
                        deviceName = header?.optString("deviceName").takeUnless { it.isNullOrEmpty() } ?: debugReportState.deviceName,
                    )
                }
            }

            LaunchedEffect(debugReportState.visible) {
                if (debugReportState.visible) debugReportUseDiscord = false
            }

            val debugFlowActive = debugReportState.visible || debugPaywallReason != null
            LaunchedEffect(debugFlowActive) {
                if (debugFlowActive) {
                }
            }

            DebugReportDialog(
                state = debugReportState,
                hasDiscordToken = discordTokenPresent,
                appChatEnabled = SupportApi.available.value != false,
                accountSignedIn = PrefManager.gameNativeSignedIn.value,
                useDiscord = debugReportUseDiscord,
                sendProgress = SupportReportSubmitter.progress.value,
                onStateChange = { debugReportState = it },
                onSend = {
                    val usesApp = debugReportUsesApp(
                        appChatEnabled = SupportApi.available.value != false,
                        accountSignedIn = PrefManager.gameNativeSignedIn.value,
                        hasDiscordToken = discordTokenPresent,
                        useDiscord = debugReportUseDiscord,
                    )
                    if (usesApp) submitDebugReport() else submitViaDiscord()
                },
                onShare = shareDebugLog,
                onConnectDiscord = openDiscordConnect,
                onSignInForApp = {
                    debugReportUseDiscord = false
                    submitDebugReport()
                },
                onUseDiscordChange = { debugReportUseDiscord = it },
                onOpenThread = {
                    if (debugReportState.threadUrl.isNotEmpty()) {
                        uriHandler.openUri(debugReportState.threadUrl)
                    }
                },
                onDismiss = {
                    debugReportState = debugReportState.copy(visible = false)
                    scope.markAppliedReported(context, debugReportState)
                    if (debugPaywallReason == null) {
                    }
                },
            )

            AccountSignInDialog(
                visible = debugAccountPrompt == SUPPORT_PROMPT_SIGN_IN,
                hero = { DebugReportSignInHero() },
                benefits = { DebugReportSignInBenefits() },
                onSignedIn = {
                    debugAccountPrompt = null
                    submitDebugReport()
                },
                onDismiss = { debugAccountPrompt = null },
            )

            SupportUpgradeDialog(
                visible = debugAccountPrompt != null && debugAccountPrompt != SUPPORT_PROMPT_SIGN_IN,
                reason = debugAccountPrompt,
                onPlanChanged = {
                    debugAccountPrompt = null
                    submitDebugReport()
                },
                onDismiss = { debugAccountPrompt = null },
                onConnectDiscord = openDiscordConnect,
            )

            // Discord linked while the plan picker is up: resend the report at once. The create
            // call carries the relay token, so the server merges the Discord plan into the
            // account and judges it in the same request; a 403 simply reopens the picker.
            LaunchedEffect(discordTokenPresent) {
                val prompt = debugAccountPrompt
                if (!discordTokenPresent || prompt == null || prompt == SUPPORT_PROMPT_SIGN_IN) return@LaunchedEffect
                if (!withContext(Dispatchers.IO) { PrefManager.discordMergePending }) return@LaunchedEffect
                Timber.i("[AiSupport] Discord linked with the plan picker open (reason=%s); resending the report", prompt)
                debugAccountPrompt = null
                submitDebugReport()
            }

            SupportUpgradeDialog(
                visible = membershipPlansVisible,
                reason = SupportApi.REASON_MEMBERSHIP,
                onPlanChanged = { membershipPlansVisible = false },
                onDismiss = { membershipPlansVisible = false },
                onSignIn = {
                    membershipPlansVisible = false
                    membershipSignInVisible = true
                },
                onConnectDiscord = openDiscordConnect,
            )

            AccountSignInDialog(
                visible = membershipSignInVisible,
                onSignedIn = {
                    membershipSignInVisible = false
                    if (!Membership.isMember()) membershipPlansVisible = true
                },
                onDismiss = {
                    membershipSignInVisible = false
                    if (!Membership.isMember()) membershipPlansVisible = true
                },
            )

            OptimizeCardHost(
                gameRunning = state.currentScreen == PluviaScreen.XServer,
                blocked = msgDialogState.visible || gameFeedbackState.visible || debugReportState.visible ||
                    membershipPlansVisible || membershipSignInVisible || debugAccountPrompt != null,
            )

            debugPaywallReason?.let { reason ->
                Box(modifier = Modifier.zIndex(5f)) {
                    DebugPaywallScreen(
                        gameName = debugReportState.gameName,
                        deviceName = debugReportState.deviceName,
                        reason = reason,
                        hasDiscordToken = discordTokenPresent,
                        onSubscribe = {
                            trackAiDebug("ai_debug_paywall_subscribe_clicked", mapOf("store" to "plans", "reason" to reason))
                            debugPaywallReason = null
                            membershipPlansVisible = true
                        },
                        onConnectDiscord = openDiscordConnect,
                        onRetry = {
                            debugPaywallReason = null
                            submitViaDiscord()
                        },
                        onDismiss = {
                            debugPaywallReason = null
                            debugReportState = debugReportState.copy(
                                visible = true,
                                phase = DebugReportDialogState.PHASE_COMPOSE,
                            )
                        },
                    )
                }
            }

            Box(modifier = Modifier.zIndex(10f)) {
                BootingSplash(
                    visible = state.showBootingSplash,
                    text = state.bootingSplashText,
                    progress = state.bootingSplashProgress,
                    heroImageUrl = state.bootingSplashHeroImageUrl,
                    bootAd = state.bootAd,
                    onAbort = { viewModel.abortBoot() },
                    onDismissAd = { optOut -> viewModel.dismissBootAd(optOut) },
                )
            }

            val startDestination = rememberSaveable {
                PluviaScreen.Home.route + "?offline=true"
            }

            NavHost(
                navController = navController,
                startDestination = startDestination,
            ) {
                composable(route = PluviaScreen.LoginUser.route) {
                    LaunchedEffect(Unit) {
                        navController.navigate(PluviaScreen.Home.route + "?offline=true") {
                            popUpTo(PluviaScreen.LoginUser.route) { inclusive = true }
                        }
                    }
                }
                /** Library, Downloads **/
                composable(
                    route = PluviaScreen.Home.route + "?offline={offline}",
                    deepLinks = listOf(navDeepLink { uriPattern = "pluvia://home" }),
                    arguments = listOf(
                        navArgument("offline") {
                            type = NavType.BoolType
                            defaultValue = false // default when the query param isn’t present
                        },
                    ),
                ) { backStackEntry ->
                    val offlineArg = backStackEntry.arguments?.getBoolean("offline") ?: false
                    // Steam signing in flips this in place (see OnLogonEnded), so the library
                    // keeps its view model, list, scroll and focus instead of being rebuilt.
                    val isOffline by backStackEntry.savedStateHandle
                        .getStateFlow(HOME_OFFLINE_STATE_KEY, offlineArg)
                        .collectAsStateWithLifecycle()

                    // Show update/crash/support dialogs when Home is first displayed
                    // Skip when offline with Steam credentials (avoid flash when Steam reconnects)
                    LaunchedEffect(isOffline) {
                        if (!state.annoyingDialogShown && PluviaApp.xEnvironment == null && !MainActivity.wasLaunchedViaExternalIntent) {
                            val currentUpdateInfo = updateInfo
                            if (currentUpdateInfo != null) {
                                viewModel.setAnnoyingDialogShown(true)
                                msgDialogState = MessageDialogState(
                                    visible = true,
                                    type = DialogType.APP_UPDATE,
                                    title = context.getString(R.string.main_update_available_title),
                                    message = context.getString(
                                        R.string.main_update_available_message,
                                        currentUpdateInfo.versionName,
                                        currentUpdateInfo.releaseNotes?.let { "\n\n$it" } ?: "",
                                    ),
                                    confirmBtnText = context.getString(R.string.main_update_button),
                                    dismissBtnText = context.getString(R.string.main_later_button),
                                )
                            } else if (state.hasCrashedLastStart) {
                                viewModel.setAnnoyingDialogShown(true)
                                msgDialogState = MessageDialogState(
                                    visible = true,
                                    type = DialogType.CRASH,
                                    title = context.getString(R.string.main_recent_crash_title),
                                    message = context.getString(R.string.main_recent_crash_message),
                                    confirmBtnText = context.getString(R.string.ok),
                                )
                            } else if (Membership.canPitch() &&
                                PrefManager.hasAttemptedGameLaunch &&
                                !MainViewModel.gamePlayedThisSession &&
                                System.currentTimeMillis() - PrefManager.lastLaunchPitchTime >= LAUNCH_PITCH_COOLDOWN_MS
                            ) {
                                viewModel.setAnnoyingDialogShown(true)
                                PrefManager.lastLaunchPitchTime = System.currentTimeMillis()
                                membershipPitchTrigger = "launch"
                                trackMembershipPrompt("membership_prompt_shown", "launch")
                                msgDialogState = MessageDialogState(
                                    visible = true,
                                    type = DialogType.SUPPORT,
                                    title = context.getString(R.string.main_thank_you_title),
                                    message = Membership.pitchMessage(context),
                                    confirmBtnText = context.getString(R.string.main_join_kofi),
                                    dismissBtnText = context.getString(R.string.close),
                                )
                            }
                        }
                    }

                    HomeScreen(
                        onClickPlay = { appId, asContainer ->
                            trackGameLaunched(context, appId)
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(asContainer)
                            viewModel.setTestGraphics(false)
                            viewModel.setDiagnostics(false)
                            viewModel.setDebugRun(false)
                            val offline = isLaunchOffline(isOffline)
                            viewModel.setOffline(offline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = offline,
                                bootToContainer = asContainer,
                            )
                        },
                        onTestGraphics = { appId ->
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(true)
                            viewModel.setTestGraphics(true)
                            viewModel.setDiagnostics(false)
                            viewModel.setDebugRun(false)
                            val offline = isLaunchOffline(isOffline)
                            viewModel.setOffline(offline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = offline,
                                bootToContainer = true,
                            )
                        },
                        onPlayWithDiagnostics = { appId ->
                            trackGameLaunched(context, appId)
                            viewModel.setLaunchedAppId(appId)
                            viewModel.setBootToContainer(false)
                            viewModel.setTestGraphics(false)
                            viewModel.setDiagnostics(true)
                            viewModel.setDebugRun(false)
                            val offline = isLaunchOffline(isOffline)
                            viewModel.setOffline(offline)
                            preLaunchApp(
                                context = context,
                                appId = appId,
                                setLoadingDialogVisible = viewModel::setLoadingDialogVisible,
                                setLoadingProgress = viewModel::setLoadingDialogProgress,
                                setLoadingMessage = viewModel::setLoadingDialogMessage,
                                setMessageDialogState = { msgDialogState = it },
                                onSuccess = viewModel::launchApp,
                                isOffline = offline,
                                bootToContainer = false,
                            )
                        },
                        onAiDebugRun = { appId ->
                            SupportSession.clearRun(appId)
                            debugPreRunAppId = appId
                            debugPreRunOffline = isOffline
                            debugPreRunVisible = true
                        },
                        onClickExit = {
                            if (!PrefManager.warnBeforeExit) {
                                PluviaApp.events.emit(AndroidEvent.EndProcess)
                            } else if (exitSnackbarVisible) {
                                PluviaApp.events.emit(AndroidEvent.EndProcess)
                            } else {
                                exitSnackbarVisible = true
                                SnackbarManager.show(context.getString(R.string.back_press_exit_warning))
                            }
                        },
                        onChat = {
                            navController.navigate(PluviaScreen.Chat.route(it))
                        },
                        onNavigateRoute = {
                            navController.navigate(it)
                        },
                        onOpenContainer = { appId -> openContainerConfigForAppId = appId },
                        onLogout = { },
                        onGoOnline = {
                            navController.navigate(PluviaScreen.Home.route + "?offline=true")
                        },
                        isOffline = isOffline,
                        isSteamConnected = state.isSteamConnected,
                    )
                }

                /** Full Screen Chat **/
                // Chat feature temporarily disabled - screen component removed
                /* composable(
                    route = "chat/{id}",
                    arguments = listOf(
                        navArgument(PluviaScreen.Chat.ARG_ID) {
                            type = NavType.LongType
                        },
                    ),
                ) {
                    val id = it.arguments?.getLong(PluviaScreen.Chat.ARG_ID) ?: throw RuntimeException("Unable to get ID to chat")
                    ChatScreen(
                        friendId = id,
                        onBack = {
                            CoroutineScope(Dispatchers.Main).launch {
                                navController.popBackStack()
                            }
                        },
                    )
                } */

                /** Game Screen **/
                composable(route = PluviaScreen.XServer.route) {
                    val xServerIsOffline by viewModel.isOffline.collectAsStateWithLifecycle()
                    val launchedAppId = state.launchedAppId
                    val hasContainer = remember(launchedAppId) {
                        launchedAppId.isNotEmpty() && ContainerUtils.hasContainer(context, launchedAppId)
                    }
                    if (!hasContainer) {
                        LaunchedEffect(launchedAppId) {
                            Timber.w("XServer route entered without a container for '$launchedAppId', returning home")
                            if (!navController.popBackStack()) {
                                navController.navigate(PluviaScreen.Home.route + "?offline=$xServerIsOffline") {
                                    popUpTo(PluviaScreen.XServer.route) { inclusive = true }
                                }
                            }
                        }
                        return@composable
                    }
                    XServerScreen(
                        appId = state.launchedAppId,
                        execArgs = state.execArgs,
                        bootToContainer = state.bootToContainer,
                        testGraphics = state.testGraphics,
                        diagnostics = state.diagnostics,
                        debugRun = state.debugRun,
                        isOffline = xServerIsOffline,
                        registerBackAction = { cb ->
                            Timber.d("registerBackAction called: $cb")
                            gameBackAction = cb
                        },
                        navigateBack = {
                            CoroutineScope(Dispatchers.Main).launch {
                                val currentRoute = navController.currentBackStackEntry
                                    ?.destination
                                    ?.route

                                if (currentRoute == PluviaScreen.XServer.route) {
                                    if (MainActivity.wasLaunchedViaExternalIntent) {
                                        Timber.d("[IntentLaunch]: Finishing activity to return to external launcher")
                                        MainActivity.wasLaunchedViaExternalIntent = false
                                        (context as? android.app.Activity)?.finish()
                                    } else {
                                        navController.popBackStack()
                                    }
                                }
                            }
                        },
                        onWindowMapped = { context, window ->
                            viewModel.onWindowMapped(context, window, state.launchedAppId)
                        },
                        onExit = { onComplete ->
                            viewModel.exitSteamApp(context, state.launchedAppId, onComplete)
                        },
                        onGameLaunchError = { error ->
                            viewModel.onGameLaunchError(error)
                        },
                    )
                }

                /** Settings **/
                composable(route = PluviaScreen.Settings.route) {
                    SettingsScreen(
                        appTheme = state.appTheme,
                        paletteStyle = state.paletteStyle,
                        onAppTheme = viewModel::setTheme,
                        onPaletteStyle = viewModel::setPalette,
                        onBack = { navController.navigateUp() },
                    )
                }

                composable(route = PluviaScreen.Support.route) {
                    SupportScreen(
                        onBack = { navController.navigateUp() },
                        onStartDebugRun = { appId ->
                            startDebugRun(context, viewModel, appId, viewModel.isOffline.value, setMessageDialogState)
                        },
                    )
                }
            }

            if (snackbarController.rootOwnsHost) {
                SnackbarHost(
                    hostState = snackbarController.hostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility)
                        .padding(bottom = 16.dp),
                ) { data ->
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shadowElevation = 4.dp,
                        ) {
                            val actionLabel = data.visuals.actionLabel
                            if (actionLabel == null) {
                                Text(
                                    text = data.visuals.message,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            } else {
                                SnackbarActionContent(
                                    message = data.visuals.message,
                                    actionLabel = actionLabel,
                                    onAction = { data.performAction() },
                                )
                            }
                        }
                    }
                }
            }

            AchievementOverlay()
        }
    }
}

/**
 * The library's offline flag follows the Steam logon at startup only. A launch also counts as
 * offline when the device has no internet now.
 */
fun isLaunchOffline(isOffline: Boolean): Boolean = isOffline || !NetworkMonitor.hasInternet.value

fun preLaunchApp(
    context: Context,
    appId: String,
    ignorePendingOperations: Boolean = false,
    preferredSave: SaveLocation = SaveLocation.None,
    eaPreferredSave: SaveLocation = SaveLocation.None,
    rockstarPreferredSave: SaveLocation = SaveLocation.None,
    ubisoftPreferredSave: SaveLocation = SaveLocation.None,
    useTemporaryOverride: Boolean = false,
    skipCloudSync: Boolean = false,
    setLoadingDialogVisible: (Boolean) -> Unit,
    setLoadingProgress: (Float) -> Unit,
    setLoadingMessage: (String) -> Unit,
    setMessageDialogState: (MessageDialogState) -> Unit,
    onSuccess: (Context, String) -> Unit,
    retryCount: Int = 0,
    isOffline: Boolean = false,
    bootToContainer: Boolean = false,
) {
    if (retryCount == 0) UiSoundCues.launch()
    setLoadingDialogVisible(true)

    val gameSource = ContainerUtils.extractGameSourceFromContainerId(appId)
    if (gameSource != GameSource.CUSTOM_GAME) {
        setLoadingDialogVisible(false)
        setMessageDialogState(
            MessageDialogState(
                visible = true,
                type = DialogType.SYNC_FAIL,
                title = context.getString(R.string.launch_dependency_failed_title),
                message = "This build only launches a local Windows game.",
                dismissBtnText = context.getString(R.string.ok),
            ),
        )
        return
    }

    CoroutineScope(Dispatchers.IO).launch {
        if (LaunchReadiness.pending) {
            setLoadingDialogVisible(false)
            (context as? Activity)?.let { LaunchReadiness.resolve(it) }
            return@launch
        }

        val containerManager = ContainerManager(context)
        val container = try {
            if (useTemporaryOverride) {
                ContainerUtils.getOrCreateContainerWithOverride(context, appId)
            } else {
                ContainerUtils.getOrCreateContainer(context, appId)
            }
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "Could not create the container for $appId")
            if (useTemporaryOverride) {
                IntentLaunchManager.restoreOriginalConfiguration(context, appId)
                IntentLaunchManager.clearTemporaryOverride(appId)
            }
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.container_create_failed_title),
                    message = context.getString(R.string.container_create_failed_message, e.message ?: e.toString()),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        app.gamenative.install.GameInstaller.applyLaunchPreferences(context, container)
        container.clearSessionMetadata()
        try {
            GameFixesRegistry.applyFor(context, appId, container)
        } catch (e: Exception) {
            Timber.tag("GameFixes").w(e, "Game fixes failed in preLaunchApp")
        }

        if (!bootToContainer) {
            val effectiveExe = CustomGameScanner.getLaunchExecutable(container)
            if (effectiveExe.isBlank()) {
                Timber.tag("preLaunchApp").w("Cannot launch $appId: no executable found")
                setLoadingDialogVisible(false)
                setMessageDialogState(
                    MessageDialogState(
                        visible = true,
                        type = DialogType.EXECUTABLE_NOT_FOUND,
                        title = context.getString(R.string.game_executable_not_found_title),
                        message = context.getString(R.string.game_executable_not_found),
                        dismissBtnText = context.getString(R.string.ok),
                        actionBtnText = context.getString(AppOptionMenuType.EditContainer.title),
                    ),
                )
                return@launch
            }
        }

        if (!bootToContainer && !useTemporaryOverride) {
            OptimizeController.beforeLaunch(context, appId, container) { progress, label ->
                setLoadingMessage(context.getString(R.string.main_downloading_entry, label))
                setLoadingProgress(if (progress < 0) -1f else progress)
            }
        } else {
            OptimizeController.resetTelemetry()
        }

        val legacyImageFsRoot = File(context.filesDir, "imagefs")
        val migrationOk = ImageFSLegacyMigrator.migrateLegacyDirsIfNeeded(
            context,
            legacyImageFsRoot,
            container.wineVersion,
        )
        if (!migrationOk) {
            Timber.tag("preLaunchApp").e("Legacy ImageFS migration failed: ${legacyImageFsRoot.absolutePath}")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.install_failed_title),
                    message = context.getString(R.string.install_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        val gameId = ContainerUtils.extractGameIdFromContainerId(appId)
        try {
            val configJson = Json.parseToJsonElement(container.containerJson).jsonObject
            val missingRequests = BestConfigService.resolveMissingManifestInstallRequests(
                context, configJson, "exact_gpu_match",
            )
            for (request in missingRequests) {
                setLoadingMessage(context.getString(R.string.main_downloading_entry, request.entry.name))
                try {
                    ManifestInstaller.installManifestEntry(
                        context, request.entry, request.isDriver, request.contentType,
                    ) { progress -> setLoadingProgress(progress.coerceIn(0f, 1f)) }
                } catch (e: Exception) {
                    Timber.e(e, "Failed to install ${request.entry.name}, continuing")
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Failed to install manifest components")
            setLoadingDialogVisible(false)
            return@launch
        }

        SplitCompat.install(context)
        try {
            LaunchDependencies().ensureLaunchDependencies(
                context = context,
                container = container,
                gameSource = gameSource,
                gameId = gameId,
                setLoadingMessage = setLoadingMessage,
                setLoadingProgress = setLoadingProgress,
            )
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "ensureLaunchDependencies failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.launch_dependency_failed_title),
                    message = e.message ?: context.getString(R.string.launch_dependency_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        try {
            if (!RuntimeDownloads.isImageFsInstallable(context, container.containerVariant)) {
                setLoadingMessage("Downloading first-time files")
                RuntimeDownloads.downloadImageFs(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    variant = container.containerVariant,
                    context = context,
                ).await()
            }
            if (container.containerVariant.equals(Container.GLIBC) &&
                !RuntimeDownloads.isFileInstallable(context, "imagefs_patches_gamenative.tzst")
            ) {
                setLoadingMessage("Downloading Wine")
                RuntimeDownloads.downloadImageFsPatches(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                ).await()
            }
            if (!container.isUseLegacyDRM && !container.isLaunchRealSteam &&
                !RuntimeDownloads.isFileInstallable(context, STEAM_EMULATOR_ARCHIVE)
            ) {
                setLoadingMessage("Downloading extras")
                RuntimeDownloads.downloadFile(
                    onDownloadProgress = { setLoadingProgress(it / 1.0f) },
                    this,
                    context = context,
                    STEAM_EMULATOR_ARCHIVE,
                ).await()
            }
        } catch (e: Exception) {
            Timber.tag("preLaunchApp").e(e, "File download failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.download_failed_title),
                    message = e.message ?: context.getString(R.string.download_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        val loadingMessage = if (container.containerVariant.equals(Container.GLIBC)) {
            context.getString(R.string.main_installing_glibc)
        } else {
            context.getString(R.string.main_installing_bionic)
        }
        setLoadingMessage(loadingMessage)
        val imageFsInstallSuccess =
            ImageFsInstaller.installIfNeededFuture(context, context.assets, container) { progress ->
                setLoadingProgress(progress / 100f)
            }.get()
        if (!imageFsInstallSuccess) {
            Timber.tag("preLaunchApp").e("ImageFS installation failed")
            setLoadingDialogVisible(false)
            setMessageDialogState(
                MessageDialogState(
                    visible = true,
                    type = DialogType.SYNC_FAIL,
                    title = context.getString(R.string.install_failed_title),
                    message = context.getString(R.string.install_failed_message),
                    dismissBtnText = context.getString(R.string.ok),
                ),
            )
            return@launch
        }

        containerManager.activateContainer(container)
        setLoadingDialogVisible(false)
        onSuccess(context, appId)
    }
}
