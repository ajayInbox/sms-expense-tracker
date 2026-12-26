package com.tracker.mvp.presentation.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import java.time.YearMonth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.data.repository.AuthRepository
import com.tracker.mvp.data.repository.ExpenseRepository
import com.tracker.mvp.presentation.screens.analytics.AnalyticsScreen
import com.tracker.mvp.presentation.screens.auth.SignInScreen
import com.tracker.mvp.presentation.screens.auth.SignUpScreen
import com.tracker.mvp.presentation.screens.home.AllTransactionsScreen
import com.tracker.mvp.presentation.screens.home.ExpensesHomeScreen
import com.tracker.mvp.presentation.screens.home.ExpensesHomeViewModel
import com.tracker.mvp.presentation.screens.onboarding.OnboardingPermissionScreen
import com.tracker.mvp.presentation.screens.review.ReviewQueueScreen
import com.tracker.mvp.presentation.screens.settings.CategoriesScreen
import com.tracker.mvp.presentation.screens.settings.MerchantRulesScreen
import com.tracker.mvp.presentation.screens.settings.SettingsScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

object Routes {
    const val SIGN_IN = "sign_in"
    const val SIGN_UP = "sign_up"
    const val ONBOARDING = "onboarding"
    const val MAIN = "main"
    const val CATEGORIES = "categories"
    const val MERCHANT_RULES = "merchant_rules"
    const val ANALYTICS = "analytics"
}

private data class PendingExpensesFilter(
    val month: YearMonth,
    val categoryId: String?,
    val searchQuery: String?
)

@HiltViewModel
class AppShellViewModel @Inject constructor(
    val authRepository: AuthRepository,
    expenseRepository: ExpenseRepository,
    syncPreferences: SyncPreferences
) : ViewModel() {
    val reviewBadgeCount = combine(
        expenseRepository.observeDraftCount(),
        expenseRepository.observePendingUnparsedCount()
    ) { drafts, unparsed -> drafts + unparsed }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _startDestination = MutableStateFlow(
        if (authRepository.sessionFlow.value == null) Routes.SIGN_IN else null
    )
    val startDestination: StateFlow<String?> = _startDestination.asStateFlow()

    init {
        if (_startDestination.value == null) {
            viewModelScope.launch {
                val onboarded = syncPreferences.preferencesFlow.first().onboardingCompleted
                _startDestination.value = if (onboarded) Routes.MAIN else Routes.ONBOARDING
            }
        }
    }
}

@Composable
fun AppNavHost(shellViewModel: AppShellViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val reviewBadge by shellViewModel.reviewBadgeCount.collectAsStateWithLifecycle()
    val resolvedStartDestination by shellViewModel.startDestination.collectAsStateWithLifecycle()
    var selectedMainTab by rememberSaveable { mutableIntStateOf(0) }
    var pendingExpensesFilter by remember { mutableStateOf<PendingExpensesFilter?>(null) }

    val startDest = resolvedStartDestination
    LaunchedEffect(startDest) {
        if (startDest == null) return@LaunchedEffect
        shellViewModel.authRepository.authExpiredEvents.collect {
            selectedMainTab = 0
            navController.navigate(Routes.SIGN_IN) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    if (startDest == null) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        }
        return
    }

    NavHost(
        navController = navController,
        startDestination = startDest
    ) {
        composable(Routes.SIGN_IN) {
            SignInScreen(
                onSignedIn = { needsOnboarding ->
                    val dest = if (needsOnboarding) Routes.ONBOARDING else Routes.MAIN
                    selectedMainTab = 0
                    navController.navigate(dest) { popUpTo(0) { inclusive = true } }
                },
                onNavigateToSignUp = { navController.navigate(Routes.SIGN_UP) }
            )
        }

        composable(Routes.SIGN_UP) {
            SignUpScreen(
                onSignedUp = { needsOnboarding ->
                    val dest = if (needsOnboarding) Routes.ONBOARDING else Routes.MAIN
                    selectedMainTab = 0
                    navController.navigate(dest) { popUpTo(0) { inclusive = true } }
                },
                onNavigateToSignIn = { navController.popBackStack() }
            )
        }

        composable(Routes.ONBOARDING) {
            OnboardingPermissionScreen(
                onGoToReview = {
                    selectedMainTab = 2
                    navController.navigate(Routes.MAIN) { popUpTo(0) { inclusive = true } }
                },
                onSkipToHome = {
                    selectedMainTab = 0
                    navController.navigate(Routes.MAIN) { popUpTo(0) { inclusive = true } }
                }
            )
        }

        composable(Routes.MAIN) {
            val sharedHomeViewModel: ExpensesHomeViewModel = hiltViewModel()
            LaunchedEffect(pendingExpensesFilter) {
                val pending = pendingExpensesFilter ?: return@LaunchedEffect
                sharedHomeViewModel.selectMonth(pending.month)
                sharedHomeViewModel.selectCategory(pending.categoryId)
                sharedHomeViewModel.updateSearchQuery(pending.searchQuery.orEmpty())
                pendingExpensesFilter = null
            }
            val navItemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    Box {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = selectedMainTab == 0,
                                onClick = { selectedMainTab = 0 },
                                colors = navItemColors,
                                icon = { Icon(Icons.Rounded.Home, contentDescription = "Home") },
                                label = {
                                    Text(
                                        "Home",
                                        fontWeight = if (selectedMainTab == 0) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            )
                            NavigationBarItem(
                                selected = selectedMainTab == 1,
                                onClick = { selectedMainTab = 1 },
                                colors = navItemColors,
                                icon = { Icon(Icons.Rounded.ReceiptLong, contentDescription = "Expenses") },
                                label = {
                                    Text(
                                        "Expenses",
                                        fontWeight = if (selectedMainTab == 1) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            )
                            NavigationBarItem(
                                selected = selectedMainTab == 2,
                                onClick = { selectedMainTab = 2 },
                                colors = navItemColors,
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (reviewBadge > 0) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.error,
                                                    contentColor = MaterialTheme.colorScheme.onError
                                                ) {
                                                    Text(if (reviewBadge > 99) "99+" else "$reviewBadge")
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.MarkEmailUnread, contentDescription = "Review")
                                    }
                                },
                                label = {
                                    Text(
                                        "Review",
                                        fontWeight = if (selectedMainTab == 2) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            )
                            NavigationBarItem(
                                selected = selectedMainTab == 3,
                                onClick = { selectedMainTab = 3 },
                                colors = navItemColors,
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = "Settings") },
                                label = {
                                    Text(
                                        "Settings",
                                        fontWeight = if (selectedMainTab == 3) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                }
                            )
                        }
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    }
                }
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    when (selectedMainTab) {
                        0 -> ExpensesHomeScreen(
                            onOpenReviewTab = { selectedMainTab = 2 },
                            onOpenExpensesTab = { selectedMainTab = 1 },
                            onOpenSettingsTab = { selectedMainTab = 3 },
                            onOpenAnalytics = { navController.navigate(Routes.ANALYTICS) },
                            onSelectCategoryForExpenses = { selectedMainTab = 1 },
                            viewModel = sharedHomeViewModel
                        )
                        1 -> AllTransactionsScreen(viewModel = sharedHomeViewModel)
                        2 -> ReviewQueueScreen()
                        else -> SettingsScreen(
                            onOpenCategories = { navController.navigate(Routes.CATEGORIES) },
                            onOpenMerchantRules = { navController.navigate(Routes.MERCHANT_RULES) },
                            onLoggedOut = {
                                selectedMainTab = 0
                                navController.navigate(Routes.SIGN_IN) {
                                    popUpTo(0) { inclusive = true }
                                }
                            }
                        )
                    }
                }
            }
        }

        composable(Routes.CATEGORIES) {
            CategoriesScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.MERCHANT_RULES) {
            MerchantRulesScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.ANALYTICS) {
            AnalyticsScreen(
                onBack = { navController.popBackStack() },
                onOpenExpensesWithFilter = { month, categoryId, searchQuery ->
                    pendingExpensesFilter = PendingExpensesFilter(month, categoryId, searchQuery)
                    selectedMainTab = 1
                    navController.popBackStack()
                }
            )
        }
    }
}
