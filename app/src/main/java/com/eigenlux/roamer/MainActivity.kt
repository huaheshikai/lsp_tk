package com.eigenlux.roamer

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import com.eigenlux.roamer.core.Diagnostics
import com.eigenlux.roamer.ui.PrimaryButton
import com.eigenlux.roamer.ui.SegmentedControl
import com.eigenlux.roamer.ui.glassToolbar
import com.eigenlux.roamer.ui.roamerGround
import com.eigenlux.roamer.ui.theme.RoamerCode
import com.eigenlux.roamer.ui.theme.RoamerTheme
import com.eigenlux.roamer.ui.theme.Spacing
import com.eigenlux.roamer.ui.theme.ThemeMode
import com.eigenlux.roamer.ui.theme.ThemeModeStore
import com.eigenlux.roamer.ui.theme.resolveDark
import com.eigenlux.roamer.ui.theme.successColor
import com.eigenlux.roamer.xposed.ModuleStatus
import com.golda.patchertiktok.TiktokPatchBridge
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Main launcher UI for the TikTok-dedicated libxposed API 102 module.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        ModuleStatus.init(applicationContext)
        enableEdgeToEdge()
        val activity = this
        setContent {
            var themeMode by remember { mutableStateOf(ThemeModeStore.load(activity)) }
            val dark = themeMode.resolveDark()
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(activity.window, view).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            RoamerTheme(darkTheme = dark) {
                TikTokModuleHome(
                    themeMode = themeMode,
                    onThemeModeChange = { themeMode = it; ThemeModeStore.save(activity, it) },
                )
            }
        }
    }
}

private val ToolbarHeight = 56.dp

@Composable
private fun TikTokModuleHome(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
) {
    val ctx = LocalContext.current
    var moduleActive by remember { mutableStateOf(ModuleStatus.isActive()) }
    var frameworkInfo by remember { mutableStateOf(formatFrameworkInfo()) }
    val tiktokInstalled = remember { TiktokPatchBridge.isTikTokInstalled(ctx) }
    val scrollState = rememberScrollState()
    val hazeState = rememberHazeState()

    DisposableEffect(Unit) {
        val listener: () -> Unit = {
            moduleActive = ModuleStatus.isActive()
            frameworkInfo = formatFrameworkInfo()
        }
        ModuleStatus.addListener(listener)
        onDispose { ModuleStatus.removeListener(listener) }
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .roamerGround(if (moduleActive) 0.5f else 0f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(
                        start = Spacing.lg,
                        end = Spacing.lg,
                        top = statusBarTop + ToolbarHeight + Spacing.sm,
                        bottom = navBarBottom + Spacing.xl,
                    ),
                verticalArrangement = Arrangement.spacedBy(Spacing.xxl),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = Spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    val vendor = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
                    Text(
                        "$vendor ${Build.MODEL}  ·  Android ${Build.VERSION.RELEASE}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ModuleStatusBanner(active = moduleActive, frameworkInfo = frameworkInfo)
                }

                Section(stringResource(R.string.section_tiktok_patch)) {
                    GroupCard {
                        Column(
                            modifier = Modifier.padding(Spacing.lg),
                            verticalArrangement = Arrangement.spacedBy(Spacing.md),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) {
                                        if (!TiktokPatchBridge.openSettings(ctx)) {
                                            Toast.makeText(ctx, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        stringResource(R.string.tiktok_patch_open),
                                        style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                                    )
                                    Footnote(stringResource(R.string.tiktok_patch_hint))
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            PrimaryButton(
                                onClick = {
                                    if (!TiktokPatchBridge.openSettings(ctx)) {
                                        Toast.makeText(ctx, R.string.tiktok_not_installed, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(stringResource(R.string.tiktok_patch_open))
                            }
                        }
                    }
                    Footnote(
                        stringResource(
                            if (tiktokInstalled) R.string.tiktok_usage_hint else R.string.tiktok_not_installed,
                        ),
                        modifier = Modifier.padding(horizontal = Spacing.xs),
                    )
                }

                Section(stringResource(R.string.section_appearance)) {
                    val modes = listOf(
                        ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                        ThemeMode.LIGHT to stringResource(R.string.theme_light),
                        ThemeMode.DARK to stringResource(R.string.theme_dark),
                    )
                    SegmentedControl(
                        options = modes.map { it.second },
                        selectedIndex = modes.indexOfFirst { it.first == themeMode },
                        onSelect = { onThemeModeChange(modes[it].first) },
                    )
                }

                Section(stringResource(R.string.section_environment)) {
                    GroupCard {
                        Text(
                            Diagnostics.environment(ctx),
                            style = RoamerCode,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(Spacing.lg),
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .glassToolbar(hazeState, if (scrollState.value > 0) 1f else 0f),
            )
            Box(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .fillMaxWidth()
                    .height(ToolbarHeight),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private fun formatFrameworkInfo(): String? {
    if (!ModuleStatus.isActive()) return null
    val name = ModuleStatus.frameworkName()?.takeIf { it.isNotBlank() } ?: "LSPosed"
    val api = ModuleStatus.xposedVersion()
    return if (api > 0) "$name (API $api)" else name
}

@Composable
private fun ModuleStatusBanner(active: Boolean, frameworkInfo: String?) {
    if (active) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = successColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                frameworkInfo?.let { stringResource(R.string.lsposed_active_with_info, it) }
                    ?: stringResource(R.string.lsposed_active),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.large)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(20.dp),
        )
        Text(
            stringResource(R.string.lsposed_inactive),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.xs),
        )
        content()
    }
}

@Composable
private fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(lineBreak = LineBreak.Paragraph),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column { content() }
    }
}
