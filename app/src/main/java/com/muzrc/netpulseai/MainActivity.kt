package com.muzrc.netpulseai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.muzrc.netpulseai.ui.NetPulseViewModel
import com.muzrc.netpulseai.ui.screens.DashboardScreen
import com.muzrc.netpulseai.ui.screens.DataTrafficScreen
import com.muzrc.netpulseai.ui.screens.SettingsScreen
import com.muzrc.netpulseai.ui.theme.NetPulseAiTheme
import com.muzrc.netpulseai.util.AppLanguage
import com.muzrc.netpulseai.util.LocaleManager
import kotlinx.coroutines.flow.MutableStateFlow

private data class NavTab(
    val label: String,
    val icon: ImageVector
)

class MainActivity : ComponentActivity() {

    private var appliedLanguage: AppLanguage = AppLanguage.ENGLISH
    private val pendingTabFlow = MutableStateFlow<Int?>(null)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleManager.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocaleManager.init(this)
        appliedLanguage = LocaleManager.getSavedLanguage(this)
        requestNotificationPermissionIfNeeded()
        handleNavigationIntent(intent)

        setContent {
            val vm: NetPulseViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val activeLanguage by LocaleManager.languageFlow.collectAsStateWithLifecycle()
            val requestedTab by pendingTabFlow.collectAsStateWithLifecycle()

            LaunchedEffect(activeLanguage) {
                if (activeLanguage != appliedLanguage) {
                    recreate()
                }
            }

            NetPulseAiTheme(themeMode = settings.themeMode) {
                NetPulseMainScaffold(
                    viewModel = vm,
                    requestedTab = requestedTab,
                    onConsumeRequestedTab = { pendingTabFlow.value = null },
                    onRequestBatteryOptimization = { intent ->
                        runCatching { startActivity(intent) }
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        val tabIndex = intent?.getIntExtra(EXTRA_OPEN_TAB, -1) ?: -1
        if (tabIndex in 0..2) {
            pendingTabFlow.value = tabIndex
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_SETTINGS = 2
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NetPulseMainScaffold(
    viewModel: NetPulseViewModel,
    requestedTab: Int?,
    onConsumeRequestedTab: () -> Unit,
    onRequestBatteryOptimization: (Intent) -> Unit
) {
    val homeLabel = stringResource(R.string.nav_home)
    val dataLabel = stringResource(R.string.nav_data)
    val settingsLabel = stringResource(R.string.nav_settings)

    val tabs = remember(homeLabel, dataLabel, settingsLabel) {
        listOf(
            NavTab(homeLabel, Icons.Rounded.Home),
            NavTab(dataLabel, Icons.Rounded.DataUsage),
            NavTab(settingsLabel, Icons.Rounded.Settings)
        )
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showTrafficArchiveDialog by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(requestedTab) {
        if (requestedTab != null && requestedTab in tabs.indices) {
            selectedTab = requestedTab
            onConsumeRequestedTab()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.uiMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = if (selectedTab == 0) {
                                stringResource(R.string.app_name)
                            } else {
                                tabs[selectedTab].label
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        if (selectedTab == 1) {
                            IconButton(onClick = { showTrafficArchiveDialog = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = stringResource(R.string.cd_open_archive),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Column {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.outline
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    tabs.forEachIndexed { index, tab ->
                        NavigationBarItem(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = {
                                Text(
                                    text = tab.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> DashboardScreen(
                    viewModel = viewModel,
                    onRequestBatteryOptimization = onRequestBatteryOptimization
                )
                1 -> DataTrafficScreen(
                    viewModel = viewModel,
                    showArchiveDialog = showTrafficArchiveDialog,
                    onOpenArchiveDialog = { showTrafficArchiveDialog = true },
                    onDismissArchiveDialog = { showTrafficArchiveDialog = false }
                )
                2 -> SettingsScreen(viewModel = viewModel)
            }
        }
    }
}
