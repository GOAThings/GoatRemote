package cc.slokker.goatremote

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import cc.slokker.goatremote.tv.Key
import cc.slokker.goatremote.ui.AddTvScreen
import cc.slokker.goatremote.ui.GoatTheme
import cc.slokker.goatremote.ui.PairingDialog
import cc.slokker.goatremote.ui.RemoteScreen
import cc.slokker.goatremote.ui.Theme

class MainActivity : ComponentActivity() {
    private val vm: RemoteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        followScreen()
        setContent {
            val dark = when (vm.theme) {
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
                ThemeChoice.DARK -> true
                ThemeChoice.LIGHT -> false
            }
            // Os ícones da barra de estado e da de navegação: claros no escuro, escuros no branco. Outra vez depois de
            // cada volta do ecrã: o enableEdgeToEdge volta ao estilo da primeira chamada quando a configuração muda.
            DisposableEffect(dark, LocalConfiguration.current) {
                val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            GoatTheme(dark) {
                val first = vm.tvs.isEmpty()
                // Nothing on the remote itself is typed into: the keyboard of a sheet over it must not squeeze it.
                val edges = if (first) WindowInsets.safeDrawing else WindowInsets.systemBars.union(WindowInsets.displayCutout)
                Box(
                    Modifier.fillMaxSize().background(Theme.background).windowInsetsPadding(edges),
                ) {
                    CompositionLocalProvider(LocalContentColor provides Theme.text) {
                        if (first) AddTvScreen(vm) else RemoteScreen(vm)
                        vm.pairing?.let { PairingDialog(vm, it) }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        followScreen()
    }

    /**
     * A phone stays upright, a tablet turns with the hand; a foldable changes when it opens. The manifest says "locked"
     * (as the screen already is), so that neither turns by itself on the way in.
     */
    private fun followScreen() {
        Strings.tablet = Device.isTablet(this)
        requestedOrientation = if (Device.largeScreen(this)) ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onStart() {
        super.onStart()
        DebugLog.add("App active")
        vm.appStarted()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            DebugLog.add("App background")
            vm.appStopped()
        }
    }

    /** Os botões de volume do telemóvel mexem no volume da TV (com a app aberta e a opção ligada). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> Key.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> Key.VOLUME_DOWN
            else -> null
        }
        if (key != null && vm.volumeButtons && vm.status == RemoteViewModel.Status.Connected) {
            if (event.action == KeyEvent.ACTION_DOWN) vm.press(key)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
