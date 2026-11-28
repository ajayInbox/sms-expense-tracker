package com.tracker.mvp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tracker.mvp.data.local.prefs.SyncPreferences
import com.tracker.mvp.presentation.navigation.AppNavHost
import com.tracker.mvp.presentation.theme.RupeeLedgerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var syncPreferences: SyncPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by syncPreferences.preferencesFlow
                .map { it.appThemeMode }
                .collectAsStateWithLifecycle(initialValue = "SYSTEM")
            val darkTheme = when (themeMode) {
                "DARK" -> true
                "LIGHT" -> false
                else -> isSystemInDarkTheme()
            }
            RupeeLedgerTheme(darkTheme = darkTheme) {
                AppNavHost()
            }
        }
    }
}
