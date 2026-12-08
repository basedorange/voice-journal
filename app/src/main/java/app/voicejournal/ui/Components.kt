@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.voicejournal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Screen backdrop. Paper is nearly flat with a faint warm glow at the top; Night
 * tide is a deep wash that lightens toward the top, like water under a lamp.
 */
@Composable
fun JournalBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val brush = if (LocalDarkTheme.current) {
        Brush.verticalGradient(0f to c.surfaceBright, 0.45f to c.surfaceContainerLowest, 1f to c.background)
    } else {
        Brush.verticalGradient(0f to c.surfaceBright, 0.5f to c.background, 1f to c.background)
    }
    Box(modifier.fillMaxSize().background(brush), content = content)
}

/** Soft, tinted shadow for cards on paper. Dark mode skips it: shadows vanish on navy anyway. */
@Composable
fun Modifier.softShadow(shape: Shape, elevation: Dp = 10.dp): Modifier {
    if (LocalDarkTheme.current) return this
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    return this.shadow(elevation, shape, clip = false, ambientColor = tint, spotColor = tint)
}

/** Round, quiet icon button used in headers. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    tint: Color = MaterialTheme.colorScheme.primary,
    iconSize: Dp = 22.dp,
) {
    Surface(onClick = onClick, modifier = modifier.size(size), shape = CircleShape, color = container) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, Modifier.size(iconSize), tint = tint)
        }
    }
}

/** Rounded pill, filled when selected. Used for folders, tags and options. */
@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    trailing: ImageVector? = null,
    trailingDescription: String? = null,
) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, modifier = modifier, shape = CircleShape,
        color = if (selected) c.primary else c.surfaceContainer,
        contentColor = if (selected) c.onPrimary else c.onSurfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            leading?.let { Icon(it, null, Modifier.size(16.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            trailing?.let { Icon(it, trailingDescription, Modifier.size(16.dp)) }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = SectionStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

/** Header with a round back button and an optional serif title and actions. */
@Composable
fun BackHeader(onBack: () -> Unit, title: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
        if (title != null) {
            Spacer(Modifier.width(14.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else {
            Spacer(Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

/** A rounded panel: white card on paper, soft wash on night. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Surface(
        modifier = modifier.softShadow(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        content = content,
    )
}

