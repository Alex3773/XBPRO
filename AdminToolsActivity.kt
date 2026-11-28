package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.UserRole
import com.example.data.repository.HbkRepository
import com.example.ui.components.GlowingAdminNickname
import com.example.ui.components.HbkMotionSpecs
import com.example.ui.components.RoleVerifiedCheckmark
import com.example.ui.components.SwipeBackGestureContainer
import com.example.ui.components.topCutoutPadding
import com.example.ui.screens.*
import com.example.ui.theme.HbkTheme
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.viewmodel.HbkViewModel

class AdminToolsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        com.example.ui.components.enableMaxDisplayRefreshRate(this)
        com.example.ui.components.applyFullscreenSystemBars(window = window, view = window.decorView)
        com.example.data.repository.HbkRepository.init(applicationContext)
        com.example.data.repository.AppNewsRepository.init(applicationContext)
        setContent {
            val viewModel: HbkViewModel = viewModel()
            val effectiveThemeMode by viewModel.effectiveAppThemeMode.collectAsStateWithLifecycle()
            val newYearState by viewModel.newYearState.collectAsStateWithLifecycle()
            val uiCustomization by viewModel.uiCustomization.collectAsStateWithLifecycle()
            MyApplicationTheme(
                themeMode = effectiveThemeMode,
                uiCustomization = uiCustomization
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = HbkTheme.colors.background
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AdminToolsMainApp(viewModel = viewModel)
                        com.example.ui.components.NewYearAtmosphereOverlay(
                            isEnabled = newYearState.shouldShowAtmosphericOverlay,
                            isPowerSaveMode = false,
                            showGarland = true
                        )
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            com.example.ui.components.enableMaxDisplayRefreshRate(this)
            com.example.ui.components.applyFullscreenSystemBars(
                window = window,
                view = window.decorView,
                isLightTheme = com.example.data.repository.HbkRepository.effectiveAppThemeMode.value == com.example.ui.theme.AppThemeMode.WHITE_SILVER
            )
        }
    }
}

enum class AdminToolsScreen(val title: String, val icon: ImageVector) {
    DASHBOARD("Главная", Icons.Default.Dashboard),
    BROADCAST("Рассылка", Icons.Default.Campaign),
    GROUPS("Группы", Icons.Default.Groups),
    SUBSTITUTIONS("Замены", Icons.Default.SyncAlt),
    SCHEDULE("Расписание", Icons.Default.CalendarMonth),
    USERS("Пользователи", Icons.Default.People),
    NEWS("Новости", Icons.Default.Newspaper),
    UPDATES("Обновления", Icons.Default.Download)
}

@Composable
fun AdminToolsMainApp(viewModel: HbkViewModel = viewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val theme = HbkTheme.colors
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val maintenanceMode by viewModel.maintenanceMode.collectAsStateWithLifecycle()
    val newYearState by viewModel.newYearState.collectAsStateWithLifecycle()
    val role = userProfile.userRole
    val isOwnerDeveloper = role == UserRole.OWNER ||
            userProfile.isDeveloper ||
            userProfile.email.equals(HbkRepository.DEVELOPER_EMAIL, ignoreCase = true)
    val isJuniorMod = role == UserRole.JUNIOR_MODERATOR && !userProfile.isDeveloper && !userProfile.isAdmin
    val isAuthorizedStaff = role.canAccessAdminPanel ||
                            userProfile.isDeveloper ||
                            userProfile.isAdmin ||
                            userProfile.email.equals(HbkRepository.DEVELOPER_EMAIL, ignoreCase = true) ||
                            userProfile.email.equals(HbkRepository.ADMIN_EMAIL_2, ignoreCase = true)

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, userProfile.isAuthenticated, userProfile.id) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    HbkRepository.setAppInForeground(true)
                    viewModel.refreshNewYearCalendarTick()
                    if (userProfile.isAuthenticated) {
                        viewModel.touchUserActivity(forceSync = true)
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    HbkRepository.setAppInForeground(false)
                    val hostActivity = context as? android.app.Activity
                    if (userProfile.isAuthenticated && hostActivity?.isChangingConfigurations != true) {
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
            kotlinx.coroutines.delay(1000L)
        }
    }

    if (isMaintenanceBlocking) {
        MaintenanceScreen(
            message = maintenanceMode.message,
            time = maintenanceMode.time,
            reason = maintenanceMode.reason,
            startedAtEpochMs = maintenanceMode.startedAtEpochMs,
            endsAtEpochMs = maintenanceMode.endsAtEpochMs,
            autoDisable = maintenanceMode.autoDisable
        )
        return
    }

    val mainTabs = remember(role) {
        buildList {
            add(AdminToolsScreen.DASHBOARD)
            if (role.canManageSubstitutions) add(AdminToolsScreen.SUBSTITUTIONS)
            if (role.canManageUsers) add(AdminToolsScreen.USERS)
            if (role.canSendBroadcast) add(AdminToolsScreen.BROADCAST)
            if (role.isAdmin) add(AdminToolsScreen.UPDATES)
        }
    }

    var currentScreen by remember { mutableStateOf(if (isJuniorMod) AdminToolsScreen.SUBSTITUTIONS else AdminToolsScreen.DASHBOARD) }
    val pagerState = rememberPagerState(
        initialPage = mainTabs.indexOf(currentScreen).coerceAtLeast(0),
        pageCount = { mainTabs.size }
    )
    var wasOnMainTab by remember { mutableStateOf(currentScreen in mainTabs) }

    // If role is Junior Moderator, strictly enforce Substitutions screen only
    LaunchedEffect(isJuniorMod) {
        if (isJuniorMod) {
            currentScreen = AdminToolsScreen.SUBSTITUTIONS
        }
    }

    LaunchedEffect(currentScreen, isJuniorMod, mainTabs) {
        if (!isJuniorMod) {
            val targetIdx = mainTabs.indexOf(currentScreen)
            if (targetIdx >= 0) {
                if (pagerState.currentPage != targetIdx) {
                    if (wasOnMainTab) {
                        pagerState.animateScrollToPage(
                            page = targetIdx,
                            animationSpec = HbkMotionSpecs.PagerSnapSpring
                        )
                    } else {
                        pagerState.scrollToPage(targetIdx)
                    }
                }
                wasOnMainTab = true
            } else {
                wasOnMainTab = false
            }
        }
    }

    LaunchedEffect(pagerState, isJuniorMod, mainTabs) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (!isJuniorMod && currentScreen in mainTabs) {
                val settled = mainTabs.getOrNull(page)
                if (settled != null && settled != currentScreen) {
                    currentScreen = settled
                }
            }
        }
    }

    when {
        userProfile.isBlocked -> {
            BlockedAccountScreen(
                userProfile = userProfile,
                onSignOut = { viewModel.signOut(context) }
            )
            return
        }
        userProfile.isDeleted -> {
            AccountDeletedScreen(
                onResetAndCreateNew = { viewModel.resetAndCreateNewAccount() }
            )
            return
        }
        !userProfile.isAuthenticated -> {
            GoogleSignInGateScreen(viewModel = viewModel)
            return
        }
        (!userProfile.isProfileCompleted || userProfile.name.isBlank() || userProfile.name == "Пользователь Google") -> {
            StudentRegistrationDialog(viewModel = viewModel)
            return
        }
        !isAuthorizedStaff -> {
            AdminToolsAccessDeniedScreen(userProfile.name, viewModel)
            return
        }
    }

    BackHandler(enabled = !isJuniorMod && currentScreen != AdminToolsScreen.DASHBOARD) {
        currentScreen = AdminToolsScreen.DASHBOARD
    }

    Scaffold(
        containerColor = theme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AdminToolsTopAppBar(
                userProfileName = userProfile.name,
                isGlowingNickname = userProfile.hasGlowingAdminNickname,
                userRole = role,
                isDeveloper = userProfile.isDeveloper,
                email = userProfile.email,
                userRoleName = when {
                    role == UserRole.OWNER || userProfile.isDeveloper -> "Владелец • Разработчик"
                    role == UserRole.SUPER_ADMIN -> "Главный администратор"
                    role == UserRole.ADMIN -> "Администратор"
                    role == UserRole.MODERATOR -> "Модератор"
                    role == UserRole.JUNIOR_MODERATOR -> "Младший Модератор"
                    else -> "Сотрудник Колледжа"
                },
                currentScreen = currentScreen,
                isJuniorMod = isJuniorMod,
                onNavigateBack = { currentScreen = AdminToolsScreen.DASHBOARD }
            )
        },
        bottomBar = {
            if (!isJuniorMod && mainTabs.size > 1) {
                AdminToolsBottomNavigation(
                    tabs = mainTabs,
                    currentScreen = currentScreen,
                    onSelectScreen = { currentScreen = it }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .then(if (isJuniorMod) Modifier.navigationBarsPadding() else Modifier)
                .imePadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .background(theme.background)
        ) {
            if (!isJuniorMod && currentScreen in mainTabs) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = HbkMotionSpecs.PagerSnapSpring
                    ),
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (mainTabs[page]) {
                        AdminToolsScreen.DASHBOARD -> AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = { currentScreen = it })
                        AdminToolsScreen.SUBSTITUTIONS -> AdminToolsSubstitutionsScreen(viewModel = viewModel)
                        AdminToolsScreen.USERS -> AdminToolsUsersScreen(viewModel = viewModel)
                        AdminToolsScreen.BROADCAST -> AdminToolsBroadcastScreen(viewModel = viewModel)
                        AdminToolsScreen.UPDATES -> AdminToolsUpdateScreen(viewModel = viewModel)
                        else -> Unit
                    }
                }
            } else {
                SwipeBackGestureContainer(
                    enabled = !isJuniorMod,
                    onBack = { currentScreen = AdminToolsScreen.DASHBOARD }
                ) {
                    when (currentScreen) {
                        AdminToolsScreen.GROUPS -> if (role.canManageGroups) AdminToolsGroupsScreen(viewModel = viewModel) else AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = { currentScreen = it })
                        AdminToolsScreen.SUBSTITUTIONS -> AdminToolsSubstitutionsScreen(viewModel = viewModel)
                        AdminToolsScreen.SCHEDULE -> if (role.canManageSchedule) AdminToolsScheduleScreen(viewModel = viewModel) else AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = { currentScreen = it })
                        AdminToolsScreen.NEWS -> if (role.canPublishNews) AdminToolsNewsScreen(viewModel = viewModel) else AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = { currentScreen = it })
                        else -> AdminToolsDashboardScreen(viewModel = viewModel, onNavigate = { currentScreen = it })
                    }
                }
            }
        }
        com.example.ui.components.NewYearAtmosphereOverlay(
            isEnabled = newYearState.shouldShowAtmosphericOverlay,
            isPowerSaveMode = userProfile.isPowerSaveMode,
            showGarland = true
        )
    }
}

@Composable
fun AdminToolsTopAppBar(
    userProfileName: String,
    isGlowingNickname: Boolean = false,
    userRole: UserRole = UserRole.USER,
    isDeveloper: Boolean = false,
    email: String = "",
    userRoleName: String,
    currentScreen: AdminToolsScreen,
    isJuniorMod: Boolean,
    onNavigateBack: () -> Unit
) {
    val theme = HbkTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .topCutoutPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (currentScreen != AdminToolsScreen.DASHBOARD && !isJuniorMod) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("admin_tools_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Назад",
                        tint = theme.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }

            Icon(
                imageVector = Icons.Default.AdminPanelSettings,
                contentDescription = null,
                tint = theme.accentPrimary,
                modifier = Modifier.size(24.dp)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Центр управления",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = theme.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF00FF66))
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlowingAdminNickname(
                        text = userProfileName.ifBlank { "Персонал" },
                        isGlowing = isGlowingNickname,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        defaultColor = theme.textSecondary,
                        maxLines = 1,
                        userRole = userRole,
                        isDeveloper = isDeveloper,
                        email = email,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isGlowingNickname) {
                        Spacer(modifier = Modifier.width(4.dp))
                        RoleVerifiedCheckmark(
                            userRole = userRole,
                            isDeveloper = isDeveloper,
                            email = email,
                            size = 13.dp
                        )
                    }
                    Text(
                        text = " • $userRoleName",
                        fontSize = 11.sp,
                        color = theme.accentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "ХБ LIVE",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = theme.accentPrimary,
            maxLines = 1
        )
    }
}

@Composable
fun AdminToolsBottomNavigation(
    tabs: List<AdminToolsScreen>,
    currentScreen: AdminToolsScreen,
    onSelectScreen: (AdminToolsScreen) -> Unit
) {
    val theme = HbkTheme.colors
    Surface(
        color = theme.bottomNavBackground,
        border = androidx.compose.foundation.BorderStroke(1.dp, theme.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(vertical = 6.dp, horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = currentScreen == tab
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) theme.buttonPrimary else Color.Transparent)
                        .clickable { onSelectScreen(tab) }
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .testTag("admin_tab_${tab.name.lowercase()}")
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.title,
                        tint = if (selected) theme.buttonOnPrimary else theme.bottomNavInactive,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.title,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) theme.buttonOnPrimary else theme.bottomNavInactive,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun AdminToolsAccessDeniedScreen(userName: String, viewModel: HbkViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val theme = HbkTheme.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.background)
            .topCutoutPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(theme.cardBackgroundElevated)
                .border(2.dp, theme.accentPrimary, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = theme.accentPrimary,
                modifier = Modifier.size(36.dp)
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Доступ ограничен",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = theme.textPrimary
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Уважаемый(ая) $userName!\nЦентр управления ХБ Калинковичи предназначен исключительно для администраторов, модераторов и сотрудников колледжа.",
            fontSize = 13.sp,
            color = theme.textSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 18.sp
        )

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = { viewModel.signOut(context) },
            colors = ButtonDefaults.buttonColors(
                containerColor = theme.buttonPrimary,
                contentColor = theme.buttonOnPrimary
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("admin_denied_sign_out_button")
        ) {
            Text("Сменить аккаунт", fontWeight = FontWeight.Bold)
        }
    }
}
