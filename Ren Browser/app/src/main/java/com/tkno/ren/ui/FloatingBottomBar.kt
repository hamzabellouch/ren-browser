package com.tkno.ren.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.tkno.ren.R

val Md3SearchOutlined: ImageVector by lazy {
    ImageVector.Builder(
        name = "Md3SearchOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    .apply {
        path(
            fill = SolidColor(Color.White),
            fillAlpha = 1f,
            stroke = null,
            strokeAlpha = 1f,
            strokeLineWidth = 1f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Bevel,
            strokeLineMiter = 1f,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(19.6f, 21f)
            lineTo(13.3f, 14.7f)
            quadToRelative(-0.75f, 0.6f, -1.72f, 0.95f)
            reflectiveQuadTo(9.5f, 16f)
            quadTo(6.78f, 16f, 4.89f, 14.11f)
            quadTo(3f, 12.23f, 3f, 9.5f)
            quadTo(3f, 6.77f, 4.89f, 4.89f)
            reflectiveQuadTo(9.5f, 3f)
            reflectiveQuadToRelative(4.61f, 1.89f)
            reflectiveQuadTo(16f, 9.5f)
            quadToRelative(0f, 1.1f, -0.35f, 2.07f)
            reflectiveQuadTo(14.7f, 13.3f)
            lineTo(21f, 19.6f)
            lineTo(19.6f, 21f)
            close()
            moveTo(9.5f, 14f)
            quadToRelative(1.88f, 0f, 3.19f, -1.31f)
            reflectiveQuadTo(14f, 9.5f)
            reflectiveQuadTo(12.69f, 6.31f)
            reflectiveQuadTo(9.5f, 5f)
            reflectiveQuadTo(6.31f, 6.31f)
            reflectiveQuadTo(5f, 9.5f)
            reflectiveQuadToRelative(1.31f, 3.19f)
            reflectiveQuadTo(9.5f, 14f)
            close()
        }
    }
    .build()
}

val Md3SearchFilled: ImageVector = Md3SearchOutlined

val Md3HistoryOutlined: ImageVector by lazy {
    ImageVector.Builder(
        name = "Md3HistoryOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(13f, 3f)
            curveTo(8.03f, 3f, 4f, 7.03f, 4f, 12f)
            horizontalLineTo(1f)
            lineToRelative(4f, 4f)
            lineToRelative(4f, -4f)
            horizontalLineTo(6f)
            curveToRelative(0f, -3.87f, 3.13f, -7f, 7f, -7f)
            curveToRelative(3.87f, 0f, 7f, 3.13f, 7f, 7f)
            reflectiveCurveToRelative(-3.13f, 7f, -7f, 7f)
            curveToRelative(-1.93f, 0f, -3.68f, -0.79f, -4.94f, -2.06f)
            lineToRelative(-1.42f, 1.42f)
            curveTo(8.27f, 19.99f, 10.51f, 21f, 13f, 21f)
            curveToRelative(4.97f, 0f, 9f, -4.03f, 9f, -9f)
            reflectiveCurveToRelative(-4.03f, -9f, -9f, -9f)
            close()
            moveTo(12f, 8f)
            verticalLineToRelative(5f)
            lineToRelative(4.25f, 2.52f)
            lineToRelative(0.77f, -1.28f)
            lineToRelative(-3.52f, -2.09f)
            verticalLineTo(8f)
            horizontalLineToRelative(-1.5f)
            close()
        }
    }.build()
}

val Md3HistoryFilled: ImageVector = Md3HistoryOutlined

val Md3TabOutlined: ImageVector by lazy {
    ImageVector.Builder(
        name = "Md3TabOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.White)) {
            moveTo(21f, 3f)
            horizontalLineTo(3f)
            curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
            verticalLineToRelative(14f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(18f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(21f, 19f)
            horizontalLineTo(3f)
            verticalLineTo(5f)
            horizontalLineToRelative(10f)
            verticalLineToRelative(4f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(10f)
            close()
        }
    }.build()
}

val Md3TabFilled: ImageVector = Md3TabOutlined

val Md3AccountCircleOutlined: ImageVector by lazy {
    ImageVector.Builder(
        name = "Md3AccountCircleOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.White),
            fillAlpha = 1f,
            stroke = null,
            strokeAlpha = 1f,
            strokeLineWidth = 1f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Bevel,
            strokeLineMiter = 1f,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(5.85f, 17.1f)
            quadTo(7.13f, 16.13f, 8.7f, 15.56f)
            reflectiveQuadTo(12f, 15f)
            reflectiveQuadToRelative(3.3f, 0.56f)
            reflectiveQuadToRelative(2.85f, 1.54f)
            quadToRelative(0.88f, -1.03f, 1.36f, -2.33f)
            reflectiveQuadTo(20f, 12f)
            quadTo(20f, 8.67f, 17.66f, 6.34f)
            reflectiveQuadTo(12f, 4f)
            quadTo(8.68f, 4f, 6.34f, 6.34f)
            reflectiveQuadTo(4f, 12f)
            quadToRelative(0f, 1.47f, 0.49f, 2.78f)
            quadToRelative(0.49f, 1.3f, 1.36f, 2.33f)
            close()
            moveTo(9.51f, 11.99f)
            quadTo(8.5f, 10.98f, 8.5f, 9.5f)
            quadTo(8.5f, 8.02f, 9.51f, 7.01f)
            reflectiveQuadTo(12f, 6f)
            reflectiveQuadToRelative(2.49f, 1.01f)
            reflectiveQuadTo(15.5f, 9.5f)
            reflectiveQuadToRelative(-1.01f, 2.49f)
            reflectiveQuadTo(12f, 13f)
            quadTo(10.53f, 13f, 9.51f, 11.99f)
            close()
            moveTo(12f, 22f)
            quadTo(9.93f, 22f, 8.1f, 21.21f)
            quadTo(6.28f, 20.43f, 4.93f, 19.08f)
            quadTo(3.58f, 17.73f, 2.79f, 15.9f)
            reflectiveQuadTo(2f, 12f)
            quadTo(2f, 9.92f, 2.79f, 8.1f)
            quadTo(3.58f, 6.27f, 4.93f, 4.93f)
            quadTo(6.28f, 3.57f, 8.1f, 2.79f)
            quadTo(9.93f, 2f, 12f, 2f)
            reflectiveQuadToRelative(3.9f, 0.79f)
            reflectiveQuadToRelative(3.17f, 2.14f)
            quadToRelative(1.35f, 1.35f, 2.14f, 3.17f)
            quadTo(22f, 9.92f, 22f, 12f)
            reflectiveQuadToRelative(-0.79f, 3.9f)
            reflectiveQuadToRelative(-2.14f, 3.17f)
            quadToRelative(-1.35f, 1.35f, -3.17f, 2.14f)
            reflectiveQuadTo(12f, 22f)
            close()
            moveToRelative(2.5f, -2.39f)
            quadToRelative(1.18f, -0.39f, 2.15f, -1.11f)
            quadTo(15.68f, 17.77f, 14.5f, 17.39f)
            reflectiveQuadTo(12f, 17f)
            reflectiveQuadTo(9.5f, 17.39f)
            quadTo(8.33f, 17.77f, 7.35f, 18.5f)
            quadToRelative(0.98f, 0.73f, 2.15f, 1.11f)
            reflectiveQuadTo(12f, 20f)
            reflectiveQuadToRelative(2.5f, -0.39f)
            close()
            moveTo(13.08f, 10.58f)
            quadTo(13.5f, 10.15f, 13.5f, 9.5f)
            reflectiveQuadTo(13.08f, 8.42f)
            reflectiveQuadTo(12f, 8f)
            reflectiveQuadTo(10.93f, 8.42f)
            reflectiveQuadTo(10.5f, 9.5f)
            reflectiveQuadToRelative(0.43f, 1.07f)
            reflectiveQuadTo(12f, 11f)
            reflectiveQuadToRelative(1.08f, -0.43f)
            close()
            moveTo(12f, 9.5f)
            close()
            moveToRelative(0f, 9f)
            close()
        }
    }.build()
}

val Md3AccountCircleFilled: ImageVector = Md3AccountCircleOutlined

val Md3CategorySearchOutlined: ImageVector by lazy {
    ImageVector.Builder(
        name = "Md3CategorySearchOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = SolidColor(Color.White),
            fillAlpha = 1f,
            stroke = null,
            strokeAlpha = 1f,
            strokeLineWidth = 1f,
            strokeLineCap = StrokeCap.Butt,
            strokeLineJoin = StrokeJoin.Bevel,
            strokeLineMiter = 1f,
            pathFillType = PathFillType.NonZero,
        ) {
            moveTo(2f, 20.5f)
            verticalLineToRelative(-8f)
            horizontalLineToRelative(8f)
            verticalLineToRelative(8f)
            horizontalLineTo(2f)
            close()
            moveToRelative(2f, -2f)
            horizontalLineTo(8f)
            verticalLineToRelative(-4f)
            horizontalLineTo(4f)
            verticalLineToRelative(4f)
            close()
            moveTo(5.5f, 10f)
            lineTo(11f, 1f)
            lineToRelative(5.5f, 9f)
            horizontalLineTo(5.5f)
            close()
            moveTo(9.05f, 8f)
            horizontalLineToRelative(3.9f)
            lineTo(11f, 4.85f)
            lineTo(9.05f, 8f)
            close()
            moveTo(21.58f, 22.95f)
            lineTo(18.93f, 20.3f)
            quadToRelative(-0.52f, 0.35f, -1.14f, 0.52f)
            reflectiveQuadTo(16.5f, 21f)
            quadToRelative(-1.88f, 0f, -3.19f, -1.31f)
            reflectiveQuadTo(12f, 16.5f)
            reflectiveQuadToRelative(1.31f, -3.19f)
            reflectiveQuadTo(16.5f, 12f)
            reflectiveQuadToRelative(3.19f, 1.31f)
            reflectiveQuadTo(21f, 16.5f)
            quadToRelative(0f, 0.65f, -0.17f, 1.26f)
            reflectiveQuadToRelative(-0.5f, 1.14f)
            lineToRelative(2.65f, 2.65f)
            lineToRelative(-1.4f, 1.4f)
            close()
            moveToRelative(-3.3f, -4.68f)
            quadTo(19f, 17.55f, 19f, 16.5f)
            reflectiveQuadTo(18.28f, 14.73f)
            reflectiveQuadTo(16.5f, 14f)
            reflectiveQuadToRelative(-1.77f, 0.72f)
            reflectiveQuadTo(14f, 16.5f)
            reflectiveQuadToRelative(0.73f, 1.77f)
            reflectiveQuadTo(16.5f, 19f)
            reflectiveQuadToRelative(1.78f, -0.73f)
            close()
            moveTo(8f, 14.5f)
            close()
            moveTo(11f, 8f)
            close()
        }
    }.build()
}

val Md3CategorySearchFilled: ImageVector = Md3CategorySearchOutlined

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FloatingBottomBar(
    selectedTab: Int,
    onTabSelect: (Int) -> Unit,
    onTabLongClick: ((Int) -> Unit)? = null,
    isVisible: Boolean = true,
    isIncognito: Boolean = false,
    isBrowsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val prefs = remember { context.getSharedPreferences("links_prefs", Context.MODE_PRIVATE) }
    var hideLabels by remember { mutableStateOf(prefs.getBoolean("hide_navigation_labels", false)) }
    var useClassicTaskbar by remember { mutableStateOf(prefs.getBoolean("use_classic_taskbar", false)) }
    var landscapeSingleRow by remember { mutableStateOf(prefs.getBoolean("landscape_single_row_taskbar", false)) }

    val profilePrefs = remember { context.getSharedPreferences("ren_profile_prefs", Context.MODE_PRIVATE) }
    var avatarPath by remember { mutableStateOf(profilePrefs.getString("profile_avatar_path", "") ?: "") }

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "hide_navigation_labels") {
                hideLabels = p.getBoolean("hide_navigation_labels", false)
            } else if (key == "use_classic_taskbar") {
                useClassicTaskbar = p.getBoolean("use_classic_taskbar", false)
            } else if (key == "landscape_single_row_taskbar") {
                landscapeSingleRow = p.getBoolean("landscape_single_row_taskbar", false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    DisposableEffect(profilePrefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == "profile_avatar_path" || key == null) {
                avatarPath = p.getString("profile_avatar_path", "") ?: ""
            }
        }
        profilePrefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            profilePrefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    var avatarBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(avatarPath) {
        avatarBitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (avatarPath.isNotEmpty()) {
                val file = java.io.File(avatarPath)
                if (file.exists()) {
                    runCatching {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                            sample *= 2
                        }
                        BitmapFactory.decodeFile(
                            file.absolutePath,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }.getOrNull()
                } else null
            } else null
        }
    }

    val animProgress by animateFloatAsState(
        targetValue = if (isVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
        label = "taskBarVisibility"
    )

    if (!isVisible && animProgress <= 0.001f) {
        return
    }

    val isLandscapeSingleRow = landscapeSingleRow &&
        isBrowsing &&
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val compactDockWidth = if (hideLabels) 192.dp else 232.dp
    val dockHeight = if (isLandscapeSingleRow) 50.dp else if (hideLabels) 54.dp else 64.dp

    val offsetY = lerp(90.dp, 0.dp, animProgress)
    val alpha = animProgress.coerceIn(0f, 1f)

    com.tkno.ren.ui.theme.RenTheme {
        Box(
            modifier =
                modifier
                    .navigationBarsPadding()
                    .fillMaxWidth()
                    .offset(y = offsetY)
                    .alpha(alpha)
                    .padding(
                        bottom = if (isLandscapeSingleRow) 10.dp else if (useClassicTaskbar) 0.dp else 16.dp,
                        start = if (isLandscapeSingleRow) 0.dp else if (useClassicTaskbar) 0.dp else 22.dp,
                        end = if (isLandscapeSingleRow) 12.dp else if (useClassicTaskbar) 0.dp else 22.dp
                    ),
            contentAlignment = if (isLandscapeSingleRow) Alignment.BottomEnd else Alignment.Center,
        ) {
            // Pill Navigation Bar Dock / Classic Taskbar
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                shape = if (!isLandscapeSingleRow && useClassicTaskbar) RoundedCornerShape(0.dp) else RoundedCornerShape(percent = 50),
                shadowElevation = if (!isLandscapeSingleRow && useClassicTaskbar) 4.dp else 10.dp,
                modifier = (if (isLandscapeSingleRow) Modifier.width(compactDockWidth) else Modifier.fillMaxWidth()).height(dockHeight),
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val barPadding = 6.dp
                        val itemCount = 4
                        val availableWidth = (maxWidth - (barPadding * 2)).coerceAtLeast(0.dp)
                        val slotWidth = availableWidth / itemCount

                        val clampedIndex = selectedTab.coerceIn(0, itemCount - 1)
                        val targetOffsetX = barPadding + (slotWidth * clampedIndex)

                        val animatedOffsetX by animateDpAsState(
                            targetValue = targetOffsetX,
                            animationSpec = spring(
                                dampingRatio = 0.8f,
                                stiffness = Spring.StiffnessMediumLow
                            ),
                            label = "indicatorOffsetX"
                        )

                        // Smooth sliding halo/pill indicator background
                        Box(
                            modifier = Modifier
                                .offset { androidx.compose.ui.unit.IntOffset(animatedOffsetX.roundToPx(), 0) }
                                .width(slotWidth)
                                .fillMaxHeight()
                                .padding(vertical = barPadding)
                                .clip(if (!isLandscapeSingleRow && useClassicTaskbar) RoundedCornerShape(12.dp) else RoundedCornerShape(percent = 50))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        )

                        // Tab buttons Row
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = barPadding),
                        ) {
                            val items =
                                listOf(
                                    Triple(0, Md3SearchOutlined, Md3SearchFilled),
                                    Triple(1, Md3HistoryOutlined, Md3HistoryFilled),
                                    Triple(2, Md3AccountCircleOutlined, Md3AccountCircleFilled),
                                    Triple(3, Md3CategorySearchOutlined, Md3CategorySearchFilled),
                                )

                            items.forEach { (index, outlineIcon, filledIcon) ->
                                val isSelected = selectedTab == index
                                val icon = if (isSelected) filledIcon else outlineIcon
                                val label =
                                    when (index) {
                                        0 -> if (isIncognito) "Incognito" else "Search"
                                        1 -> "History"
                                        2 -> "Profile"
                                        else -> "Options"
                                    }

                                val iconTint by
                                    animateColorAsState(
                                        targetValue =
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                        animationSpec = tween(250),
                                        label = "iconTint",
                                    )

                                val textColor by
                                    animateColorAsState(
                                        targetValue =
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        animationSpec = tween(250),
                                        label = "textColor",
                                    )

                                Box(
                                    modifier =
                                        Modifier.weight(1f).fillMaxHeight().combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {
                                                onTabSelect(index)
                                            },
                                            onLongClick = {
                                                onTabLongClick?.invoke(index)
                                            }
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    ) {
                                        val currentAvatar = avatarBitmap
                                        if (index == 0 && isIncognito) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_incognito_glasses),
                                                contentDescription = label,
                                                tint = iconTint,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        } else if (index == 2 && currentAvatar != null) {
                                            Image(
                                                bitmap = currentAvatar.asImageBitmap(),
                                                contentDescription = label,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = label,
                                                tint = iconTint,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                        if (!hideLabels) {
                                            Text(
                                                text = label,
                                                maxLines = 1,
                                                softWrap = false,
                                                style =
                                                    MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                        fontSize = if (isLandscapeSingleRow) 9.5.sp else 11.sp,
                                                    ),
                                                color = textColor,
                                                modifier = Modifier.padding(top = if (isLandscapeSingleRow) 1.dp else 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
