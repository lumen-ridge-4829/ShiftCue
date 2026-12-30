package io.github.lumenridge.shiftcue.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle

import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing

@Composable
fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                .padding(ShiftCueSpacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(ShiftCueSpacing.sm),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

enum class Tone { SUCCESS, WARNING, INFO, EXPIRED, ERROR }

private data class BannerAppearance(
    val container: Color,
    val content: Color,
    val icon: ImageVector,
)

@Composable
fun Banner(
    text: String,
    tone: Tone = Tone.INFO,
    action: (@Composable () -> Unit)? = null,
) {
    val extended = LocalExtendedColors.current
    val colors = MaterialTheme.colorScheme
    val appearance = when (tone) {
        Tone.SUCCESS -> BannerAppearance(
            extended.successContainer, extended.onSuccessContainer, Icons.Outlined.CheckCircle,
        )
        Tone.WARNING -> BannerAppearance(
            extended.warningContainer, extended.onWarningContainer, Icons.Outlined.Warning,
        )
        Tone.INFO -> BannerAppearance(
            extended.infoContainer, extended.onInfoContainer, Icons.Outlined.Info,
        )
        Tone.EXPIRED -> BannerAppearance(
            extended.neutralExpiredContainer, extended.onNeutralExpiredContainer, ClockIcon,
        )
        Tone.ERROR -> BannerAppearance(
            colors.errorContainer, colors.onErrorContainer, Icons.Outlined.Warning,
        )
    }
    val containerColor by animateColorAsState(
        appearance.container, tween(250), label = "Banner container",
    )
    val contentColor by animateColorAsState(
        appearance.content, tween(250), label = "Banner content",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                .padding(ShiftCueSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(ShiftCueSpacing.xs),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ShiftCueSpacing.xs),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(appearance.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
            if (action != null) {
                Box(Modifier.align(Alignment.End)) { action() }
            }
        }
    }
}
