package com.example.loggy

import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.loggy.ui.main.MainScreen
import com.example.loggy.ui.main.MainScreenViewModel

@Composable
fun MainNavigation(viewModel: MainScreenViewModel = viewModel()) {
  val backStack = rememberNavBackStack(Main)
  val settings by viewModel.settingsFlow.collectAsState()
  val context = LocalContext.current
  val activity = remember(context) {
    var ctx = context
    while (ctx is ContextWrapper) {
      if (ctx is Activity) return@remember ctx
      ctx = ctx.baseContext
    }
    null
  }

  DisposableEffect(activity, settings.displayBrightnessMode) {
    val window = activity?.window
    if (window != null) {
      val lp = window.attributes
      lp.screenBrightness = if (settings.displayBrightnessMode == "Increased") {
        0.90f
      } else {
        WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
      }
      window.attributes = lp
    }
    onDispose {
      if (window != null) {
        val lp = window.attributes
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = lp
      }
    }
  }

  NavDisplay(
    backStack = backStack,
    onBack = { backStack.removeLastOrNull() },
    entryProvider =
      entryProvider {
        entry<Main> {
          MainScreen(onItemClick = { navKey -> backStack.add(navKey) }, viewModel = viewModel, modifier = Modifier.fillMaxSize())
        }
        entry<Settings> {
          com.example.loggy.ui.main.SettingsScreen(onClose = { backStack.removeLastOrNull() }, viewModel = viewModel)
        }
        entry<Media> {
          com.example.loggy.ui.main.MediaScreen(onClose = { backStack.removeLastOrNull() })
        }
      },
  )
}
