package com.example

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppUser
import com.example.data.model.UserProfile
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.components.*
import com.example.ui.screens.*
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.HbkViewModel
import com.example.util.PrivacyPolicyManager
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Immutable
private data class RootUserGateState(
    val id: String,
    val isAuthenticated: Boolean,
    val isBlocked: Boolean,
    val isDeleted: Boolean,
    val isProfileCompleted: Boolean,
    val name: String,
    val isOwnerDeveloper: Boolean,
    val isUserAdminOrDev: Boolean,
    val isTesterOrAdmin: Boolean,
    val isPowerSaveMode: Boolean
)

private fun UserProfile.toRootGateState(): RootUserGateState {
    val isOwnerDev = userRole == UserRole.OWNER ||
        isDeveloper ||
        email.equals(HbkRepository.DEVELOPER_EMAIL, ignoreCase = true)
    val isAdminDev = isAdmin ||
        isDeveloper ||
        userRole.hasAdminPanelAccess ||
        role.contains("Владелец", ignoreCase = true) ||
        role.contains("Администратор", ignoreCase = true) ||
        role.contains("Модератор", ignoreCase = true) ||
        role.contains("Разработчик", ignoreCase = true) ||
        email.equals(HbkRepository.DEVELOPER_EMAIL, ignoreCase = true) ||
        HbkRepository.isUserAdminOrDev()
    return RootUserGateState(
        id = id,
        isAuthenticated = isAuthenticated,
        isBlocked = isBlocked,
        isDeleted = isDeleted,
        isProfileCompleted = isProfileCompleted,
        name = name,
        isOwnerDeveloper = isOwnerDev,
        isUserAdminOrDev = isAdminDev,
        isTesterOrAdmin = userRole.isTester || isAdminDev,
        isPowerSaveMode = isPowerSaveMode
    )
}

class MainActivity : ComponentActivity() {

    private val viewModel: HbkViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        enableMaxDisplayRefreshRate(this)
        applyFullscreenSystemBars(window = window, view = window.decorView)
        HbkRepository.init(applicationContext)
        com.example.data.repository.AppNewsRepository.init(applicationContext)
        com.example.data.repository.TeacherRepository.init(applicationContext)
        com.example.data.repository.ClassroomRepository.init(applicationContext)
        com.example.util.RadioManager.init(applicationContext)

        setContent {
            val effectiveThemeMode by viewModel.effectiveAppThemeMode.collectAsStateWithLifecycle()
            val newYearState by viewModel.newYearState.collectAsStateWithLifecycle()
            val uiCustomization by viewModel.uiCustomization.collectAsStateWithLifecycle()
            val maintenanceMode by viewModel.maintenanceMode.collectAsStateWithLifecycle()

            val rootUserGate by remember(viewModel) {
                viewModel.userProfile
                    .map { it.toRootGateState() }
                    .distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = viewModel.userProfile.value.toRootGateState())

            val isOwnerDeveloper = rootUserGate.isOwnerDeveloper
            val isUserAdminOrDev = rootUserGate.isUserAdminOrDev
            val isTesterOrAdmin = rootUserGate.isTesterOrAdmin

            var showSplash by rememberSaveable { mutableStateOf(true) }
            var shouldAnimateScheduleEntrance by rememberSaveable { mutableStateOf(false) }
            var isPrivacyConsentRequired by rememberSaveable {
                mutableStateOf(PrivacyPolicyManager.isConsentRequired(applicationContext))
            }

            // Notification permission launcher for Android 13+ on first startup
            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ -> }

            LaunchedEffect(isPrivacyConsentRequired) {
                if (!isPrivacyConsentRequired && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val prefs = getSharedPreferences("hbk_permissions_prefs", Context.MODE_PRIVATE)
                    val hasRequested = prefs.getBoolean("has_requested_initial_permissions", false)
                    if (!hasRequested) {
                        prefs.edit().putBoolean("has_requested_initial_permissions", true).apply()
                        permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner, rootUserGate.isAuthenticated, rootUserGate.id) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    when (event) {
                        androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                            HbkRepository.setAppInForeground(true)
                            viewModel.refreshNewYearCalendarTick()
                            if (rootUserGate.isAuthenticated) {
                                viewModel.touchUserActivity(forceSync = true)
                            }
                        }
                        androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                            HbkRepository.setAppInForeground(false)
                            if (rootUserGate.isAuthenticated && !this@MainActivity.isChangingConfigurations) {
                                viewModel.markUserOffline()
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    HbkRepository.setAppInForeground(false)
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            MyApplicationTheme(
                themeMode = effectiveThemeMode,
                uiCustomization = uiCustomization
            ) {
                ProvideAdaptiveWindowInfo { windowInfo ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        val isMaintenanceBlocking by produceState(
                                initialValue = !isOwnerDeveloper && maintenanceMode.isCurrentlyBlocking(),
                                maintenanceMode.isActive,
                                maintenanceMode.endsAtEpochMs,
                                maintenanceMode.autoDisable,
                                isOwnerDeveloper
                            ) {
                                if (isOwnerDeveloper || !maintenanceMode.isActive) {
                                    value = false
                                    return@produceState
                                }
                                while (maintenanceMode.isActive) {
                                    val now = System.currentTimeMillis()
                                    val blocking = maintenanceMode.isCurrentlyBlocking(now)
                                    value = blocking
                                    if (!blocking) break
                                    viewModel.refreshMaintenanceMode()
                                    kotlinx.coroutines.delay(5000L)
                                }
                            }

                            when {
                                // 1. Maintenance Mode (ONLY Owner-Developer bypasses)
                                isMaintenanceBlocking -> {
                                    MaintenanceScreen(
                                        message = maintenanceMode.message,
                                        time = maintenanceMode.time,
                                        reason = maintenanceMode.reason,
                                        startedAtEpochMs = maintenanceMode.startedAtEpochMs,
                                        endsAtEpochMs = maintenanceMode.endsAtEpochMs,
                                        autoDisable = maintenanceMode.autoDisable
                                    )
                                }

                            // 2. Blocked account
                            rootUserGate.isBlocked -> {
                                BlockedAccountGateHost(viewModel = viewModel)
                            }

                            // 3. Account deleted
                            rootUserGate.isDeleted -> {
                                AccountDeletedScreen(
                                    onResetAndCreateNew = { viewModel.resetAndCreateNewAccount() }
                                )
                            }

                            // 4. Google Sign In Gate
                            !rootUserGate.isAuthenticated -> {
                                GoogleSignInGateScreen(viewModel = viewModel)
                            }

                            // 5. Student Registration
                            (!rootUserGate.isProfileCompleted || rootUserGate.name.isBlank() || rootUserGate.name == "Пользователь Google") -> {
                                StudentRegistrationDialog(
                                    viewModel = viewModel
                                )
                            }

                            // 6. Main App Content with Adaptive Navigation (BottomBar on phones, NavigationRail on tablets/wide screens)
                            else -> {
                                val primaryTabs = remember {
                                    listOf(
                                        HbkNavScreen.SCHEDULE,
                                        HbkNavScreen.GROUPS,
                                        HbkNavScreen.APP_NEWS,
                                        HbkNavScreen.PROFILE
                                    )
                                }
                                var currentScreen by rememberSaveable { mutableStateOf(HbkNavScreen.SCHEDULE) }
                                var viewingPublicProfileUser by remember { mutableStateOf<AppUser?>(null) }
                                 var editingNewsPostId by rememberSaveable { mutableStateOf<String?>(null) }

                                val pagerState = rememberPagerState(
                                    initialPage = primaryTabs.indexOf(currentScreen).coerceAtLeast(0),
                                    pageCount = { primaryTabs.size }
                                )
                                var wasOnPrimaryTab by remember { mutableStateOf(true) }

                                LaunchedEffect(currentScreen) {
                                    val targetIdx = primaryTabs.indexOf(currentScreen)
                                    if (targetIdx >= 0) {
                                        if (pagerState.currentPage != targetIdx) {
                                            val jumpDistance = kotlin.math.abs(pagerState.currentPage - targetIdx)
                                            if (wasOnPrimaryTab && jumpDistance == 1) {
                                                pagerState.animateScrollToPage(
                                                    page = targetIdx,
                                                    animationSpec = HbkMotionSpecs.PagerSnapSpring
                                                )
                                            } else {
                                                pagerState.scrollToPage(targetIdx)
                                            }
                                        }
                                        wasOnPrimaryTab = true
                                    } else {
                                        wasOnPrimaryTab = false
                                    }
                                }

                                LaunchedEffect(pagerState) {
                                    snapshotFlow { pagerState.settledPage }.collect { page ->
                                        if (currentScreen in primaryTabs) {
                                            val settledTab = primaryTabs.getOrNull(page)
                                            if (settledTab != null && settledTab != currentScreen) {
                                                currentScreen = settledTab
                                            }
                                        }
                                    }
                                }

                                fun navigateBackFromSecondary() {
                                    when {
                                        viewingPublicProfileUser != null -> viewingPublicProfileUser = null
                                        currentScreen == HbkNavScreen.APP_NEWS_DEV -> currentScreen = HbkNavScreen.APP_NEWS
                                        currentScreen == HbkNavScreen.USERS_LIST ||
                                            currentScreen == HbkNavScreen.FRIENDS ||
                                            currentScreen == HbkNavScreen.STUDENT_PASS ||
                                            currentScreen == HbkNavScreen.TEACHERS ||
                                            currentScreen == HbkNavScreen.ADMIN -> currentScreen = HbkNavScreen.PROFILE
                                        else -> currentScreen = HbkNavScreen.SCHEDULE
                                    }
                                }

                                // Back press navigation logic
                                BackHandler(enabled = currentScreen != HbkNavScreen.SCHEDULE || viewingPublicProfileUser != null) {
                                    navigateBackFromSecondary()
                                }

                                val showNavChrome = currentScreen != HbkNavScreen.ADMIN
                                val showBottomBar = showNavChrome && !windowInfo.useNavigationRail
                                val showSideRail = showNavChrome && windowInfo.useNavigationRail

                                Scaffold(
                                    modifier = Modifier.fillMaxSize(),
                                    containerColor = com.example.ui.theme.HbkTheme.colors.background,
                                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                                    bottomBar = {
                                        if (showBottomBar) {
                                            MainBottomNavHost(
                                                viewModel = viewModel,
                                                currentScreen = currentScreen,
                                                isAdminMode = isUserAdminOrDev,
                                                onNavigate = { targetScreen -> currentScreen = targetScreen }
                                            )
                                        }
                                    }
                                ) { innerPadding ->
                                    val bottomInset = innerPadding.calculateBottomPadding()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(bottom = bottomInset)
                                            .consumeWindowInsets(PaddingValues(bottom = bottomInset))
                                    ) {
                                        if (showSideRail) {
                                            MainSideRailHost(
                                                viewModel = viewModel,
                                                currentScreen = currentScreen,
                                                onNavigate = { targetScreen -> currentScreen = targetScreen }
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .then(
                                                    if (!showBottomBar) {
                                                        Modifier.navigationBarsPadding()
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .imePadding()
                                        ) {
                                            // Screen Content: swipeable HorizontalPager on primary pages + edge swipe-back on secondary screens
                                            val isOnPrimaryTab = currentScreen in primaryTabs
                                            AnimatedContent(
                                                targetState = isOnPrimaryTab,
                                                transitionSpec = { HbkMotionSpecs.screenCrossfade() },
                                                label = "primary_vs_secondary_transition"
                                            ) { primaryMode ->
                                                if (primaryMode) {
                                                    HorizontalPager(
                                                        state = pagerState,
                                                        beyondViewportPageCount = 1,
                                                        flingBehavior = PagerDefaults.flingBehavior(
                                                            state = pagerState,
                                                            snapAnimationSpec = HbkMotionSpecs.PagerSnapSpring
                                                        ),
                                                        modifier = Modifier.fillMaxSize()
                                                    ) { page ->
                                                        when (primaryTabs[page]) {
                                                            HbkNavScreen.SCHEDULE -> {
                                                                SectionLockGate(
                                                                    sectionKey = "schedule",
                                                                    sectionTitle = "Расписание",
                                                                    isTesterOrAdmin = isTesterOrAdmin,
                                                                    viewModel = viewModel,
                                                                    onNavigateBack = { currentScreen = HbkNavScreen.PROFILE }
                                                                ) {
                                                                    MainDashboardScreen(
                                                                        viewModel = viewModel,
                                                                        onOpenNotifications = { currentScreen = HbkNavScreen.NOTIFICATIONS },
                                                                        onOpenProfile = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onOpenGroups = { currentScreen = HbkNavScreen.GROUPS },
                                                                        animateEntrance = shouldAnimateScheduleEntrance,
                                                                        onEntranceConsumed = { shouldAnimateScheduleEntrance = false }
                                                                    )
                                                                }
                                                            }
                                                            HbkNavScreen.GROUPS -> {
                                                                SectionLockGate(
                                                                    sectionKey = "groups",
                                                                    sectionTitle = "Группы",
                                                                    isTesterOrAdmin = isTesterOrAdmin,
                                                                    viewModel = viewModel,
                                                                    onNavigateBack = { currentScreen = HbkNavScreen.PROFILE }
                                                                ) {
                                                                    GroupsScreen(
                                                                        viewModel = viewModel,
                                                                        onGroupSelected = { grpName ->
                                                                            viewModel.selectGroup(grpName)
                                                                            currentScreen = HbkNavScreen.SCHEDULE
                                                                        }
                                                                    )
                                                                }
                                                            }
                                                            HbkNavScreen.APP_NEWS -> {
                                                                SectionLockGate(
                                                                    sectionKey = "news",
                                                                    sectionTitle = "Новости",
                                                                    isTesterOrAdmin = isTesterOrAdmin,
                                                                    viewModel = viewModel,
                                                                    onNavigateBack = { currentScreen = HbkNavScreen.PROFILE }
                                                                ) {
                                                                    AppNewsScreen(
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onOpenDeveloperPanel = { postId -> editingNewsPostId = postId; currentScreen = HbkNavScreen.APP_NEWS_DEV },
                                                                        onOpenUserProfile = { targetUser ->
                                                                            viewingPublicProfileUser = targetUser
                                                                        },
                                                                        isActivePage = currentScreen == HbkNavScreen.APP_NEWS
                                                                    )
                                                                }
                                                            }
                                                            HbkNavScreen.PROFILE -> {
                                                                ProfileScreen(
                                                                    viewModel = viewModel,
                                                                    onOpenAdminPanel = { currentScreen = HbkNavScreen.ADMIN },
                                                                    onOpenAppNews = { currentScreen = HbkNavScreen.APP_NEWS },
                                                                    onOpenUsersList = { currentScreen = HbkNavScreen.USERS_LIST },
                                                                    onOpenFriends = { currentScreen = HbkNavScreen.FRIENDS },
                                                                    onOpenStudentPass = { currentScreen = HbkNavScreen.STUDENT_PASS },
                                                                    onOpenTeachers = { currentScreen = HbkNavScreen.TEACHERS },
                                                                    onNavigateBack = { currentScreen = HbkNavScreen.SCHEDULE }
                                                                )
                                                            }
                                                            else -> Unit
                                                        }
                                                    }
                                                } else {
                                                    SwipeBackGestureContainer(
                                                        enabled = true,
                                                        onBack = { navigateBackFromSecondary() }
                                                    ) {
                                                        AnimatedContent(
                                                            targetState = currentScreen,
                                                            transitionSpec = { HbkMotionSpecs.screenCrossfade() },
                                                            label = "secondary_screen_transition"
                                                        ) { screen ->
                                                            when (screen) {
                                                                HbkNavScreen.SUBSTITUTIONS -> {
                                                                    SectionLockGate(
                                                                        sectionKey = "substitutions",
                                                                        sectionTitle = "Замены",
                                                                        isTesterOrAdmin = isTesterOrAdmin,
                                                                        viewModel = viewModel,
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.PROFILE }
                                                                    ) {
                                                                        SubstitutionsScreen(
                                                                            viewModel = viewModel
                                                                        )
                                                                    }
                                                                }
                                                                HbkNavScreen.NOTIFICATIONS -> {
                                                                    NotificationsScreen(
                                                                        viewModel = viewModel,
                                                                        onBack = { currentScreen = HbkNavScreen.SCHEDULE },
                                                                        onNavigateTarget = { target, _ ->
                                                                            when (target) {
                                                                                "substitutions" -> currentScreen = HbkNavScreen.SUBSTITUTIONS
                                                                                "news" -> currentScreen = HbkNavScreen.APP_NEWS
                                                                                else -> currentScreen = HbkNavScreen.SCHEDULE
                                                                            }
                                                                        }
                                                                    )
                                                                }
                                                                HbkNavScreen.ADMIN -> {
                                                                    AdminPanelScreen(
                                                                        viewModel = viewModel,
                                                                        onNavigateToGroups = { currentScreen = HbkNavScreen.GROUPS },
                                                                        onNavigateToSubstitutions = { currentScreen = HbkNavScreen.SUBSTITUTIONS },
                                                                        onNavigateToNews = { currentScreen = HbkNavScreen.APP_NEWS },
                                                                        onNavigateToProfile = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onNavigateToSchedule = { currentScreen = HbkNavScreen.SCHEDULE }
                                                                    )
                                                                }
                                                                HbkNavScreen.APP_NEWS_DEV -> {
                                                                    AppNewsDeveloperPanel(
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.APP_NEWS }
                                                                    )
                                                                }
                                                                HbkNavScreen.USERS_LIST -> {
                                                                    SocialUsersScreen(
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onSelectUser = { targetUser ->
                                                                            viewingPublicProfileUser = targetUser
                                                                        }
                                                                    )
                                                                }
                                                                HbkNavScreen.FRIENDS -> {
                                                                    FriendsScreen(
                                                                        viewModel = viewModel,
                                                                        onBack = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onOpenPublicProfile = { targetUser ->
                                                                            viewingPublicProfileUser = targetUser
                                                                        }
                                                                    )
                                                                }
                                                                HbkNavScreen.STUDENT_PASS -> {
                                                                    StudentPassScreen(
                                                                        viewModel = viewModel,
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.PROFILE }
                                                                    )
                                                                }
                                                                HbkNavScreen.TEACHERS -> {
                                                                    TeachersScreen(
                                                                        viewModel = viewModel,
                                                                        onNavigateBack = { currentScreen = HbkNavScreen.PROFILE },
                                                                        onOpenUserProfile = { targetUser ->
                                                                            viewingPublicProfileUser = targetUser
                                                                        }
                                                                    )
                                                                }
                                                                else -> Unit
                                                            }
                                                        }
                                                    }
                                                }
                                            }

                                            // In-App Banner Notification overlay (isolated collector)
                                            InAppBannerOverlayHost(
                                                viewModel = viewModel,
                                                onNavigateTarget = { target ->
                                                    when (target) {
                                                        "substitutions" -> currentScreen = HbkNavScreen.SUBSTITUTIONS
                                                        "news" -> currentScreen = HbkNavScreen.APP_NEWS
                                                        else -> currentScreen = HbkNavScreen.SCHEDULE
                                                    }
                                                },
                                                modifier = Modifier.align(Alignment.TopCenter)
                                            )

                                            // Public user profile overlay with edge swipe-back
                                            if (viewingPublicProfileUser != null) {
                                                SwipeBackGestureContainer(
                                                    enabled = true,
                                                    onBack = { viewingPublicProfileUser = null }
                                                ) {
                                                    PublicUserProfileScreen(
                                                        user = viewingPublicProfileUser!!,
                                                        onNavigateBack = { viewingPublicProfileUser = null }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Full-screen 5-minute end-of-lesson timer + Mozyr GPS bus route trigger (isolated collector)
                                if (!showSplash) {
                                    EndOfLessonsOverlayHost(viewModel = viewModel)

                                    // Centered admin/role grant popup notification
                                    RoleGrantedPopupHost(viewModel = viewModel)
                                }
                            }
                        }

                        // Atmospheric snowfall and borderless top neon garland (below SplashScreen, non-intercepting)
                        NewYearAtmosphereOverlay(
                            isEnabled = !showSplash && !isMaintenanceBlocking && newYearState.shouldShowAtmosphericOverlay,
                            isPowerSaveMode = rootUserGate.isPowerSaveMode,
                            showGarland = true
                        )

                        // First-launch / policy-update Privacy Policy consent modal
                        AnimatedVisibility(
                            visible = !showSplash && !isMaintenanceBlocking && isPrivacyConsentRequired,
                            enter = fadeIn(animationSpec = tween(220, easing = FastOutSlowInEasing)),
                            exit = fadeOut(animationSpec = tween(180, easing = FastOutSlowInEasing)),
                            label = "privacy_consent_overlay_host"
                        ) {
                            PrivacyConsentOverlay(
                                onAccepted = {
                                    PrivacyPolicyManager.acceptCurrentPolicy(applicationContext)
                                    isPrivacyConsentRequired = false
                                }
                            )
                        }

                        // Splash overlaid cleanly on top of pre-composed main UI so Schedule is already ready after fadeOut
                        AnimatedVisibility(
                            visible = showSplash,
                            enter = EnterTransition.None,
                            exit = fadeOut(animationSpec = tween(220, easing = FastOutSlowInEasing)),
                            label = "splash_overlay_fadeout"
                        ) {
                            SplashScreen(
                                isNewYearActive = newYearState.isActiveForCurrentUser,
                                onDismiss = {
                                    shouldAnimateScheduleEntrance = false
                                    showSplash = false
                                    com.example.util.RadioManager.onSplashFinished()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableMaxDisplayRefreshRate(this)
            applyFullscreenSystemBars(
                window = window,
                view = window.decorView,
                isLightTheme = HbkRepository.effectiveAppThemeMode.value == com.example.ui.theme.AppThemeMode.WHITE_SILVER
            )
        }
    }
}

@Composable
private fun BlockedAccountGateHost(viewModel: HbkViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    BlockedAccountScreen(
        userProfile = userProfile,
        onSignOut = { viewModel.signOut(context) }
    )
}

@Composable
private fun MainBottomNavHost(
    viewModel: HbkViewModel,
    currentScreen: HbkNavScreen,
    isAdminMode: Boolean,
    onNavigate: (HbkNavScreen) -> Unit
) {
    val unreadNotifications by viewModel.unreadNotificationsCount.collectAsStateWithLifecycle()
    val unreadNewsCount by viewModel.unreadNewsCount.collectAsStateWithLifecycle()
    HbkBottomNavigation(
        currentScreen = currentScreen,
        unreadNotifications = unreadNotifications,
        isAdminMode = isAdminMode,
        unreadNews = unreadNewsCount,
        onNavigate = onNavigate
    )
}

@Composable
private fun MainSideRailHost(
    viewModel: HbkViewModel,
    currentScreen: HbkNavScreen,
    onNavigate: (HbkNavScreen) -> Unit
) {
    val unreadNotifications by viewModel.unreadNotificationsCount.collectAsStateWithLifecycle()
    val unreadNewsCount by viewModel.unreadNewsCount.collectAsStateWithLifecycle()
    HbkNavigationRail(
        currentScreen = currentScreen,
        unreadNotifications = unreadNotifications,
        unreadNews = unreadNewsCount,
        onNavigate = onNavigate
    )
}

@Composable
private fun SectionLockGate(
    sectionKey: String,
    sectionTitle: String,
    isTesterOrAdmin: Boolean,
    viewModel: HbkViewModel,
    onNavigateBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val lockedSections by viewModel.lockedSections.collectAsStateWithLifecycle()
    if (lockedSections[sectionKey] == true && !isTesterOrAdmin) {
        LockedSectionStubScreen(
            sectionTitle = sectionTitle,
            onNavigateBack = onNavigateBack
        )
    } else {
        content()
    }
}

@Composable
private fun InAppBannerOverlayHost(
    viewModel: HbkViewModel,
    onNavigateTarget: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBanner by viewModel.activeInAppBanner.collectAsStateWithLifecycle()
    InAppGeneralNotificationBanner(
        banner = activeBanner,
        onDismiss = { viewModel.dismissInAppBanner() },
        onOpenTarget = { target, _ -> onNavigateTarget(target) },
        modifier = modifier
    )
}

@Composable
private fun EndOfLessonsOverlayHost(viewModel: HbkViewModel) {
    val isLastLessonEndingSoon by viewModel.isLastLessonEndingSoon.collectAsStateWithLifecycle()
    val currentOngoingLesson by viewModel.currentOngoingLesson.collectAsStateWithLifecycle()
    val lastLessonEndTime by viewModel.lastLessonEndTime.collectAsStateWithLifecycle()

    var dismissedEndLessonKey by rememberSaveable { mutableStateOf<String?>(null) }
    val activeEndLessonKey = if (isLastLessonEndingSoon) {
        "${java.time.LocalDate.now()}_${currentOngoingLesson?.number ?: 0}_$lastLessonEndTime"
    } else {
        null
    }
    if (isLastLessonEndingSoon && activeEndLessonKey != null && dismissedEndLessonKey != activeEndLessonKey) {
        EndOfLessonsCountdownOverlay(
            viewModel = viewModel,
            currentOngoingLesson = currentOngoingLesson,
            lastLessonEndTime = lastLessonEndTime,
            onDismiss = { dismissedEndLessonKey = activeEndLessonKey }
        )
    }
}

@Composable
private fun EndOfLessonsCountdownOverlay(
    viewModel: HbkViewModel,
    currentOngoingLesson: com.example.data.model.Lesson?,
    lastLessonEndTime: String,
    onDismiss: () -> Unit
) {
    val bellRemainingSeconds by viewModel.bellRemainingSeconds.collectAsStateWithLifecycle()
    EndOfLessonsCountdownScreen(
        remainingSeconds = bellRemainingSeconds,
        currentLesson = currentOngoingLesson,
        lastEndTime = lastLessonEndTime,
        onDismiss = onDismiss
    )
}

@Composable
private fun RoleGrantedPopupHost(viewModel: HbkViewModel) {
    val notice by viewModel.pendingRoleGrantNotice.collectAsStateWithLifecycle()
    notice?.let { activeNotice ->
        RoleGrantedPopupDialog(
            notice = activeNotice,
            onDismiss = { viewModel.dismissRoleGrantNotice() }
        )
    }
}
