package com.eva.assistant.core.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eva.assistant.core.ui.theme.EvaColors

@Composable
fun EvaGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    backgroundColor: Color = EvaColors.GlassSurface,
    borderColor: Color = EvaColors.GlassBorder,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val clickableModifier = if (onClick != null) {
        modifier.clip(shape).clickable(onClick = onClick)
    } else {
        modifier
    }
    Surface(
        modifier = clickableModifier,
        shape = shape,
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Box(content = content)
    }
}

@Composable
fun EvaCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    Surface(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = EvaColors.GlassSurface,
        border = BorderStroke(1.dp, EvaColors.GlassBorder)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = EvaColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun EvaMiniRobotAvatar(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(EvaColors.PurplePrimary, EvaColors.CyanGlow)
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.SmartToy,
            contentDescription = "EVA",
            tint = Color.White,
            modifier = Modifier.size(size * 0.56f)
        )
    }
}

@Composable
fun EvaTopBar(
    versionLabel: String,
    isOnline: Boolean,
    showBackButton: Boolean,
    onLeadingClick: () -> Unit,
    onVersionClick: () -> Unit,
    onNotificationsClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        EvaCircleIconButton(
            icon = if (showBackButton) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Menu,
            contentDescription = if (showBackButton) "Back" else "Menu",
            onClick = onLeadingClick
        )

        Surface(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onVersionClick),
            shape = RoundedCornerShape(50),
            color = EvaColors.GlassSurfaceElevated,
            border = BorderStroke(1.dp, EvaColors.GlassBorderBright)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isOnline) EvaColors.OnlineGreen else EvaColors.OfflineAmber)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = versionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = EvaColors.TextPrimary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Select Model",
                    tint = EvaColors.TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        EvaCircleIconButton(
            icon = Icons.Outlined.Notifications,
            contentDescription = "Notifications and Reminders",
            onClick = onNotificationsClick
        )
    }
}

enum class EvaBottomTab {
    HOME,
    SEARCH,
    CHAT,
    PROFILE
}

@Composable
fun EvaBottomNavBar(
    selectedTab: EvaBottomTab,
    onTabSelected: (EvaBottomTab) -> Unit,
    modifier: Modifier = Modifier,
    onCenterOrbClick: (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color(0xD9070B3A),
            border = BorderStroke(0.8.dp, EvaColors.GlassBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BottomNavIcon(
                    icon = Icons.Outlined.Home,
                    label = "Home",
                    selected = selectedTab == EvaBottomTab.HOME,
                    onClick = { onTabSelected(EvaBottomTab.HOME) }
                )
                BottomNavIcon(
                    icon = Icons.Outlined.History,
                    label = "History",
                    selected = selectedTab == EvaBottomTab.SEARCH,
                    onClick = { onTabSelected(EvaBottomTab.SEARCH) }
                )
                Spacer(modifier = Modifier.width(56.dp))
                BottomNavIcon(
                    icon = Icons.Outlined.DirectionsCar,
                    label = "Car",
                    selected = selectedTab == EvaBottomTab.CHAT,
                    onClick = { onTabSelected(EvaBottomTab.CHAT) }
                )
                BottomNavIcon(
                    icon = Icons.Outlined.Person,
                    label = "Profile",
                    selected = selectedTab == EvaBottomTab.PROFILE,
                    onClick = { onTabSelected(EvaBottomTab.PROFILE) }
                )
            }
        }

        // Floating glowing center orb button
        Box(
            modifier = Modifier
                .offset(y = (-14).dp)
                .size(58.dp)
                .shadow(14.dp, CircleShape, ambientColor = EvaColors.PurplePrimary, spotColor = EvaColors.CyanGlow)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(EvaColors.CyanGlow, EvaColors.PurplePrimary, EvaColors.PinkGlow)
                    )
                )
                .clickable {
                    onCenterOrbClick?.invoke() ?: onTabSelected(EvaBottomTab.CHAT)
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = "EVA Voice",
                tint = Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

@Composable
private fun BottomNavIcon(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) EvaColors.CyanGlow else EvaColors.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (selected) EvaColors.CyanGlow else EvaColors.TextMuted
        )
    }
}
