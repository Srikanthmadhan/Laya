package com.example.laya.ui.navigation

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.laya.ui.theme.GlassBackgroundAmoled
import com.example.laya.ui.theme.GlassBackgroundDark
import com.example.laya.ui.theme.GlassBackgroundLight
import com.example.laya.ui.theme.GlassBorderDark
import com.example.laya.ui.theme.GlassBorderLight
import com.example.laya.ui.theme.LocalAccentColor
import com.example.laya.ui.theme.LocalReducedMotion
import com.example.laya.ui.theme.LocalThemeConfig
import com.example.laya.ui.theme.ThemeMode

@Composable
fun LayaBottomNavBar(
    currentRoute: String?,
    onTabSelected: (BottomTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val themeConfig = LocalThemeConfig.current
    val accent = LocalAccentColor.current
    val reducedMotion = LocalReducedMotion.current
    val view = LocalView.current
    val tabs = remember { BottomTab.destinations }

    val isDark = when (themeConfig.themeMode) {
        ThemeMode.SYSTEM -> MaterialTheme.colorScheme.background.red < 0.5f
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.LIGHT -> false
    }

    val bgColor = when (themeConfig.themeMode) {
        ThemeMode.AMOLED -> GlassBackgroundAmoled
        ThemeMode.LIGHT -> GlassBackgroundLight
        else -> GlassBackgroundDark
    }

    val borderColor = if (isDark) GlassBorderDark else GlassBorderLight

    Column(
        modifier = modifier
            .testTag("main-bottom-navigation")
            .fillMaxWidth()
            .background(bgColor)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Hairline top divider (0.5dp)
        HorizontalDivider(thickness = 0.5.dp, color = borderColor)

        Row(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val selected = when (currentRoute) {
                    null, NavRoute.LegacyOnline.route -> tab == BottomTab.Home
                    else -> currentRoute == tab.route
                }
                val iconColor by animateColorAsState(
                    targetValue = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    animationSpec = tween(if (reducedMotion) 0 else 200),
                    label = "tab_color"
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 2.dp, vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onTabSelected(tab)
                            }
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                        contentDescription = null,
                        tint = iconColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.title,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = iconColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(width = 14.dp, height = 3.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                    } else {
                        Spacer(modifier = Modifier.height(3.dp))
                    }
                }
            }
        }
    }
}
