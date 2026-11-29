package org.softether.android.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.softether.android.R
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.LocalAppColors

enum class MainTab(val label: String, @DrawableRes val icon: Int) {
    Connection("Connection", R.drawable.ic_ui_connection),
    Monitoring("Monitoring", R.drawable.ic_ui_monitoring),
    Routing("Routing", R.drawable.ic_ui_routing),
    Profiles("Profiles", R.drawable.ic_ui_profiles),
}

// Four destinations, one row, no "more": everything else is reached from the
// screen that owns it. The selected item is marked by both colour and a tonal
// plate, so the state does not rely on hue alone.
@Composable
fun BottomNav(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalAppColors.current
    Column(modifier = modifier.fillMaxWidth().background(c.surface)) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(64.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MainTab.entries.forEach { tab ->
                val active = tab == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp)
                        .clickable(role = Role.Tab) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .background(if (active) c.accentSubtle else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(tab.icon),
                            contentDescription = null,
                            tint = if (active) c.accent else c.inkMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) c.accent else c.inkMuted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// A compact row of pushed-back actions used above sticky save bars.
@Composable
fun ActionBar(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val c = LocalAppColors.current
    Column(modifier = modifier.fillMaxWidth().background(c.surface)) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.screenH, vertical = AppSpace.s)
                .navigationBarsPadding(),
            horizontalArrangement = Arrangement.spacedBy(AppSpace.s),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}
