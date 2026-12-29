package com.qal.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.qal.design.theme.QalTheme

enum class QalTab { PROJECTS, CREATE, ME }

/**
 * Floating bottom bar: Projects, a raised Create button, Me.
 *
 * The bar floats above the content rather than docking to the edge, so the
 * editor can slide it away without leaving a seam.
 */
@Composable
fun QalBottomBar(
    selected: QalTab?,
    onTabSelected: (QalTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = QalTheme.colors
    val shapes = QalTheme.shapes
    val spacing = QalTheme.spacing

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.lg)
            .height(QalTheme.sizes.bottomBarHeight),
        color = colors.surface,
        shape = shapes.pill,
        tonalElevation = 3.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TabButton(
                tab = QalTab.PROJECTS,
                icon = Icons.Filled.List,
                label = "Projects",
                selected = selected == QalTab.PROJECTS,
                onClick = { onTabSelected(QalTab.PROJECTS) },
            )

            CreateButton(
                selected = selected == QalTab.CREATE,
                onClick = { onTabSelected(QalTab.CREATE) },
            )

            TabButton(
                tab = QalTab.ME,
                icon = Icons.Filled.Person,
                label = "Me",
                selected = selected == QalTab.ME,
                onClick = { onTabSelected(QalTab.ME) },
            )
        }
    }
}

@Composable
private fun TabButton(
    tab: QalTab,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = QalTheme.colors
    val shapes = QalTheme.shapes
    val spacing = QalTheme.spacing

    Column(
        modifier = Modifier
            .width(88.dp)
            .fillMaxHeight()
            .clip(shapes.chip)
            .background(if (selected) colors.surfaceVariant else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(vertical = spacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) colors.accent else colors.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.height(spacing.xxs))
        Text(
            text = label,
            style = QalTheme.type.labelSmall,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CreateButton(selected: Boolean, onClick: () -> Unit) {
    val colors = QalTheme.colors

    Box(
        modifier = Modifier
            .size(QalTheme.sizes.createButton)
            .offset(y = (-14).dp)
            .clip(CircleShape)
            .background(if (selected) colors.onAccent else colors.accent)
            .clickable(onClickLabel = "Create", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.Add,
            contentDescription = "Create",
            tint = if (selected) colors.accent else colors.onAccent,
            modifier = Modifier.size(28.dp),
        )
    }
}
