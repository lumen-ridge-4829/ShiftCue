package io.github.lumenridge.shiftcue.ui

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueDialogShape
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing

private data class Destination(@param:StringRes val label: Int, @param:StringRes val title: Int, val icon: ImageVector)

private val destinations = listOf(
    Destination(R.string.navigation_home, R.string.app_name, Icons.Outlined.Home),
    Destination(R.string.navigation_place, R.string.navigation_place_title, Icons.Outlined.LocationOn),
    Destination(R.string.navigation_schedule, R.string.navigation_schedule_title, Icons.Outlined.DateRange),
    Destination(R.string.navigation_rules, R.string.navigation_rules_title, ClockIcon),
    Destination(R.string.navigation_tools, R.string.navigation_tools_title, PulseIcon),
)

private val mediumWindowWidth = 600.dp
private val contentMaxWidth = 840.dp
private val railWidth = 80.dp
private val minTouchTarget = 48.dp
private val privacyIconSize = 18.dp
private val privacyHorizontalPadding = 12.dp
private val noInsets = WindowInsets(0, 0, 0, 0)

@Composable
fun MainScaffold(
    selected: Int,
    onSelect: (Int) -> Unit,
    snackbar: SnackbarHostState,
    content: @Composable (Int) -> Unit,
) {
    var showPrivacy by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useRail = maxWidth >= mediumWindowWidth
        Scaffold(
            modifier = Modifier.imePadding(),
            topBar = {
                ShiftCueTopBar(stringResource(destinations[selected].title)) { showPrivacy = true }
            },
            bottomBar = {
                if (!useRail) BottomNavigation(selected, onSelect)
            },
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
            ),
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (useRail) SideNavigation(selected, onSelect)
                val horizontalPadding = if (useRail) {
                    ShiftCueSpacing.expandedScreenHorizontalPadding
                } else {
                    ShiftCueSpacing.screenHorizontalPadding
                }
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Crossfade(
                        targetState = selected,
                        modifier = Modifier
                            .widthIn(max = contentMaxWidth)
                            .fillMaxSize()
                            .padding(horizontal = horizontalPadding),
                        animationSpec = tween(
                            durationMillis = 200,
                            easing = CubicBezierEasing(0.2f, 0f, 0f, 1f),
                        ),
                        label = "ShiftCue navigation",
                    ) { tab ->
                        pageState.SaveableStateProvider(tab) {
                            Box(Modifier.fillMaxSize()) { content(tab) }
                        }
                    }
                }
            }
        }
    }

    if (showPrivacy) PrivacyDialog { showPrivacy = false }
}

@Composable
private fun BottomNavigation(selected: Int, onSelect: (Int) -> Unit) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val requesters = remember { List(destinations.size) { BringIntoViewRequester() } }
    val labels = destinations.map { stringResource(it.label) }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        ) {
            val minItemWidth = labels.maxOf { label ->
                with(density) { measurer.measure(label, labelStyle).size.width.toDp() }
            } + ShiftCueSpacing.xs
            val itemGap = 8.dp
            val requiredWidth = maxOf(minTouchTarget, minItemWidth) * destinations.size +
                itemGap * (destinations.size - 1)
            val scrolls = requiredWidth > maxWidth
            val scroll = rememberScrollState()
            val modifier = if (scrolls) Modifier.horizontalScroll(scroll) else Modifier

            NavigationBar(
                modifier = modifier.width(maxOf(requiredWidth, maxWidth)),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                tonalElevation = 0.dp,
                windowInsets = noInsets,
            ) {
                destinations.forEachIndexed { index, destination ->
                    NavigationBarItem(
                        modifier = Modifier.bringIntoViewRequester(requesters[index]),
                        selected = index == selected,
                        onClick = { onSelect(index) },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = {
                            Text(
                                text = labels[index],
                                modifier = Modifier.fillMaxWidth(),
                                style = labelStyle,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        alwaysShowLabel = true,
                    )
                }
            }
            LaunchedEffect(selected, scrolls) {
                if (scrolls) requesters[selected].bringIntoView()
            }
        }
    }
}

@Composable
private fun SideNavigation(selected: Int, onSelect: (Int) -> Unit) {
    val requesters = remember { List(destinations.size) { BringIntoViewRequester() } }

    Surface(color = MaterialTheme.colorScheme.surface) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Start))
                .width(railWidth)
                .verticalScroll(rememberScrollState()),
        ) {
            NavigationRail(windowInsets = noInsets) {
                destinations.forEachIndexed { index, destination ->
                    NavigationRailItem(
                        modifier = Modifier.bringIntoViewRequester(requesters[index]),
                        selected = index == selected,
                        onClick = { onSelect(index) },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = {
                            Text(
                                stringResource(destination.label),
                                modifier = Modifier.fillMaxWidth().padding(horizontal = ShiftCueSpacing.xs),
                                style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        alwaysShowLabel = true,
                    )
                }
            }
        }
    }

    LaunchedEffect(selected) { requesters[selected].bringIntoView() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShiftCueTopBar(title: String, onPrivacyClick: () -> Unit) {
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val colors = MaterialTheme.colorScheme
    val privacyLabel = stringResource(R.string.navigation_privacy_label)

    Surface(color = colors.surface) {
        BoxWithConstraints(
            modifier = Modifier.windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
        ) {
            val pillWidth = with(density) {
                measurer.measure(privacyLabel, typography.labelSmall).size.width.toDp()
            } + privacyIconSize + ShiftCueSpacing.xxs + privacyHorizontalPadding * 2
            val barPadding = ShiftCueSpacing.xxl
            val showLabel = with(density) {
                val available = (maxWidth - maxOf(pillWidth, minTouchTarget) - barPadding)
                    .roundToPx().coerceAtLeast(1)
                measurer.measure(title, typography.titleLarge, constraints = Constraints(maxWidth = available))
                    .lineCount <= 2
            }
            val actionWidth = if (showLabel) maxOf(pillWidth, minTouchTarget) else minTouchTarget
            val titleHeight = with(density) {
                val availableWidth = (maxWidth - actionWidth - barPadding).roundToPx().coerceAtLeast(1)
                measurer.measure(
                    text = title,
                    style = typography.titleLarge,
                    constraints = Constraints(maxWidth = availableWidth),
                    maxLines = 2,
                ).size.height.toDp()
            }

            TopAppBar(
                title = {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = { PrivacyBadge(privacyLabel, showLabel, onPrivacyClick) },
                expandedHeight = maxOf(64.dp, titleHeight + ShiftCueSpacing.md),
                windowInsets = noInsets,
            )
        }
    }
}

@Composable
private fun PrivacyBadge(label: String, showLabel: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.padding(end = ShiftCueSpacing.xs),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = CircleShape,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = privacyHorizontalPadding,
                vertical = ShiftCueSpacing.xs,
            ),
            horizontalArrangement = Arrangement.spacedBy(ShiftCueSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = if (showLabel) null else label,
                modifier = Modifier.size(privacyIconSize),
            )
            if (showLabel) {
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PrivacyDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = ShiftCueDialogShape,
        icon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        title = { Text(stringResource(R.string.navigation_privacy_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ShiftCueSpacing.xs),
            ) {
                Text(stringResource(R.string.navigation_privacy_local))
                Text(stringResource(R.string.navigation_privacy_network))
                Text(stringResource(R.string.navigation_privacy_backup))
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(stringResource(R.string.navigation_privacy_confirm)) }
        },
    )
}
