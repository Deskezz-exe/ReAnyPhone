package io.github.deskezz_exe.reanyphone.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.deskezz_exe.reanyphone.R
import io.github.deskezz_exe.reanyphone.setup.Agent

/** The thin bar at the top of every screen after the installation; [content] gets the bar's width. */
@Composable
fun TopBar(content: @Composable RowScope.(width: Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)) {
        val width = maxWidth
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { content(width) }
    }
}

/** An icon button in the bar; [attention] puts a red dot on it. */
@Composable
fun BarButton(@DrawableRes icon: Int, label: String, attention: Boolean = false, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box {
            Icon(painterResource(icon), contentDescription = label)
            if (attention) {
                Box(
                    Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                )
            }
        }
    }
}

@Composable
fun BackButton(onClick: () -> Unit) = BarButton(R.drawable.ic_back, stringResource(R.string.back), onClick = onClick)

/** The agent's own app icon. */
@Composable
fun AgentIcon(agent: Agent, size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(agent.icon), contentDescription = null, modifier.size(size))
}

/** Narrower than this, bars leave out words that icons already say. */
val COMPACT_WIDTH = 480.dp

/** From this width the memory chip also says what it does. */
val WIDE_WIDTH = 720.dp

/** From this width the agents stand side by side. */
val TWO_COLUMNS_WIDTH = 600.dp
