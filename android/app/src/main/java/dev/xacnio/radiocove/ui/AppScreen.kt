package dev.xacnio.radiocove.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import dev.xacnio.radiocove.core.Radio
import dev.xacnio.radiocove.core.View
import kotlinx.coroutines.launch

/** Phones: drawer sidebar and a mini player; tablets (840 dp+): sidebar, list and player side by side. */
@Composable
fun AppScreen() {
    val p = LocalPalette.current
    androidx.compose.runtime.LaunchedEffect(Unit) { dev.xacnio.radiocove.core.Updater.onLaunch() }
    BoxWithConstraints(Modifier.fillMaxSize().background(p.primary)) {
        val wide = maxWidth >= 840.dp
        // Height of the phone's bottom bar (mini player + navigation bar), so toasts sit above it.
        var bottomBar by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Sidebar(220.dp) {}
                Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))
                Box(Modifier.weight(1f).statusBarsPadding().navigationBarsPadding()) { Content(onMenu = null) }
                Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))
                PlayerPanel(Modifier.width(320.dp))
            }
        } else {
            val drawer = rememberDrawerState(DrawerValue.Closed)
            val scope = rememberCoroutineScope()
            BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
            BackHandler(!drawer.isOpen && Radio.view != View.Library && !Ui.playerOpen) { Radio.select(View.Library) }
            // On a settings sub-page a left-to-right swipe means "back", not "open the drawer".
            val subPage = Radio.view == View.Settings && Ui.settingsTab >= 0
            ModalNavigationDrawer(
                drawerState = drawer,
                gesturesEnabled = drawer.isOpen || !subPage,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = p.secondary, drawerShape = RectangleShape, modifier = Modifier.width(280.dp)) {
                        Sidebar(280.dp, bottomAligned = true) { scope.launch { drawer.close() } }
                    }
                },
            ) {
                Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().background(p.primary)) {
                    Box(Modifier.weight(1f).statusBarsPadding()) { Content(onMenu = { scope.launch { drawer.open() } }) }
                    if (Radio.current != null) {
                        Box(Modifier.onSizeChanged { bottomBar = it.height }.background(p.primary).navigationBarsPadding()) {
                            MiniPlayer { Ui.playerOpen = true }
                        }
                    } else {
                        Box(Modifier.onSizeChanged { bottomBar = it.height }.navigationBarsPadding())
                    }
                }
                // Inside the drawer's content so the open drawer covers it.
                if (!Ui.playerOpen && bottomBar > 0) {
                    ToastHost(
                        Modifier.align(Alignment.BottomCenter),
                        bottomInset = with(density) { bottomBar.toDp() } + 12.dp,
                        navigationBars = false,
                    )
                }
                }
            }
            BackHandler(Ui.playerOpen) { Ui.playerOpen = false }
            AnimatedVisibility(
                Ui.playerOpen && Radio.current != null,
                enter = slideInVertically(tween(320)) { it },
                exit = slideOutVertically(tween(260)) { it },
            ) {
                PlayerPanel(onClose = { Ui.playerOpen = false })
            }
        }
        Overlays(wide)
        if (wide || Ui.playerOpen || bottomBar == 0) {
            ToastHost(Modifier.align(Alignment.BottomCenter), bottomInset = 16.dp)
        }
    }
}

@Composable
private fun Content(onMenu: (() -> Unit)?) {
    when (Radio.view) {
        View.Library, View.Favorites -> StationListScreen(onMenu)
        View.History -> HistoryScreen(onMenu)
        View.Settings -> SettingsScreen(onMenu)
    }
}

@Composable
private fun Overlays(wide: Boolean) {
    AddChoiceDialog()
    EditorDialog()
    DatabaseConfirmDialog()
    DatabaseDialog()
    EqualizerDialog()
    QuickImageDialog()
    IdentifyCardDialog(wide)
    UpdateDialog()
    WhatsNewDialog()
    LinkDialog()
}
