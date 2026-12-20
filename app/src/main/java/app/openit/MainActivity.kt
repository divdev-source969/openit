package app.openit

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    // Apply the chosen language before any resources are read (also covers Arabic right-to-left).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                OpenitApp()
            }
        }
    }
}

/** Root: grey liquid-glass background, the three tabs, and the viewer when a file is open. */
@Composable
fun OpenitApp(vm: OpenitVM = viewModel()) {
    // Keep the layout left-to-right so the tab order and pill match; text still shows Arabic correctly.
    BackHandler(enabled = vm.current != null) { vm.close() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.fillMaxSize()) {
            GreyBackground()
            val opened = vm.current
            if (opened == null) MainShell(vm) else ViewerHost(vm, opened)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainShell(vm: OpenitVM) {
    val pager = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val tabs = listOf(
        "📂" to stringResource(R.string.tab_files),
        "🕘" to stringResource(R.string.tab_recent),
        "⚙️" to stringResource(R.string.tab_settings),
    )

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
            when (page) {
                0 -> FilesScreen(vm)
                1 -> RecentScreen(vm)
                else -> SettingsScreen(vm)
            }
        }
        GlassTabBar(
            pager = pager,
            tabs = tabs,
            onSelect = { scope.launch { pager.animateScrollToPage(it) } },
            modifier = Modifier.padding(16.dp),
        )
    }
}
