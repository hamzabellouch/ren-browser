package com.tkno.ren.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.tkno.ren.R
import com.tkno.ren.model.WebTab
import com.tkno.ren.ui.theme.RenTheme
import com.tkno.ren.util.FaviconManager
import kotlinx.coroutines.launch
import kotlin.math.abs

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt

enum class TabsTransitionType {
    ENTER_GRID,
    EXIT_GRID
}

@Composable
fun TabsGridView(
    tabs: List<WebTab>,
    activeTabId: String,
    onSelectTab: (WebTab) -> Unit,
    onCloseTab: (WebTab) -> Unit,
    onNewTab: (isIncognito: Boolean) -> Unit,
    onCloseAllIncognito: (() -> Unit)? = null,
    openToken: Long = 0L,
    isVisible: Boolean = true,
    isSandbox: Boolean = false,
    modifier: Modifier = Modifier
) {
    val activeTab = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
    var selectedMode by remember(activeTab?.isIncognito) {
        mutableIntStateOf(if (activeTab?.isIncognito == true) 1 else 0) // 0: Normal, 1: Incognito
    }

    val normalTabs = tabs.filter { !it.isIncognito }
    val incognitoTabs = tabs.filter { it.isIncognito }
    val currentTabs = if (selectedMode == 1) incognitoTabs else normalTabs

    val gridState = rememberLazyGridState()
    val cardBoundsMap = remember { mutableStateMapOf<String, Rect>() }
    var rootCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    // Distinctive Animation State between Full View and Thumbnail Card
    var isTransitioning by remember { mutableStateOf(false) }
    var transitionType by remember { mutableStateOf(TabsTransitionType.ENTER_GRID) }
    val animProgress = remember { Animatable(1f) }
    var animatingTab by remember { mutableStateOf<WebTab?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    LaunchedEffect(openToken) {
        if (openToken > 0L) {
            val target = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
            animatingTab = target
            transitionType = TabsTransitionType.ENTER_GRID
            isTransitioning = true

            // Scroll grid so active tab is in view immediately
            val activeIndex = currentTabs.indexOfFirst { it.id == activeTabId }
            if (activeIndex >= 0) {
                gridState.scrollToItem(activeIndex)
            }

            animProgress.snapTo(0f)
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = 340,
                    easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
                )
            )
            isTransitioning = false
        }
    }

    val handleTabSelect: (WebTab) -> Unit = { tab ->
        if (!isTransitioning) {
            animatingTab = tab
            transitionType = TabsTransitionType.EXIT_GRID
            isTransitioning = true
            coroutineScope.launch {
                animProgress.snapTo(0f)
                animProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = 300,
                        easing = CubicBezierEasing(0.2f, 0.0f, 0.0f, 1.0f)
                    )
                )
                isTransitioning = false
                onSelectTab(tab)
            }
        }
    }

    BackHandler(enabled = isVisible) {
        val tab = tabs.find { it.id == activeTabId } ?: tabs.firstOrNull()
        if (tab != null) {
            handleTabSelect(tab)
        } else {
            onNewTab(false)
        }
    }

    // p: 0f = Full Screen, 1f = Inside Grid
    val p = if (!isTransitioning) {
        1f
    } else if (transitionType == TabsTransitionType.ENTER_GRID) {
        animProgress.value
    } else {
        1f - animProgress.value
    }

    val topRowAlpha = p.coerceIn(0f, 1f)
    val topRowTranslationY = with(density) { ((-24) * (1f - p)).dp.toPx() }
    val gridAlpha = p.coerceIn(0f, 1f)

    RenTheme(isIncognito = selectedMode == 1) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding()
                .onGloballyPositioned { rootCoordinates = it }
        ) {
            val containerWidth = constraints.maxWidth.toFloat()
            val containerHeight = constraints.maxHeight.toFloat()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = gridAlpha
                    }
            ) {
                // Top Segmented Switcher & Action Buttons (48.dp Capsules matching Sandbox & Search)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .graphicsLayer {
                            alpha = topRowAlpha
                            translationY = topRowTranslationY
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Switcher Container (Normal vs Incognito) - 48.dp Capsule
                    Surface(
                        shape = RoundedCornerShape(percent = 50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 2.dp,
                        modifier = Modifier.height(48.dp)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            var containerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
                            var normalTabOffsetPx by remember { mutableFloatStateOf(0f) }
                            var normalTabWidthPx by remember { mutableFloatStateOf(0f) }
                            var incognitoTabOffsetPx by remember { mutableFloatStateOf(0f) }
                            var incognitoTabWidthPx by remember { mutableFloatStateOf(0f) }

                            val targetOffsetPx = if (selectedMode == 0) normalTabOffsetPx else incognitoTabOffsetPx
                            val targetWidthPx = if (selectedMode == 0) normalTabWidthPx else incognitoTabWidthPx

                            val haloOffsetAnim = remember { Animatable(0f) }
                            val haloWidthAnim = remember { Animatable(0f) }
                            var isHaloInitialized by remember { mutableStateOf(false) }

                            LaunchedEffect(selectedMode, targetOffsetPx, targetWidthPx) {
                                if (targetWidthPx > 0f) {
                                    if (!isHaloInitialized) {
                                        haloOffsetAnim.snapTo(targetOffsetPx)
                                        haloWidthAnim.snapTo(targetWidthPx)
                                        isHaloInitialized = true
                                    } else {
                                        launch {
                                            haloOffsetAnim.animateTo(
                                                targetOffsetPx,
                                                spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                                            )
                                        }
                                        launch {
                                            haloWidthAnim.animateTo(
                                                targetWidthPx,
                                                spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                                            )
                                        }
                                    }
                                }
                            }

                            val normalContentColor by animateColorAsState(
                                targetValue = if (selectedMode == 0) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(200),
                                label = "normalContentColor"
                            )
                            val incognitoContentColor by animateColorAsState(
                                targetValue = if (selectedMode == 1) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                animationSpec = tween(200),
                                label = "incognitoContentColor"
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(4.dp)
                                    .onGloballyPositioned { containerCoords = it }
                            ) {
                                // Smooth sliding halo/pill indicator background
                                if (isHaloInitialized && haloWidthAnim.value > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(haloOffsetAnim.value.roundToInt(), 0) }
                                            .width(with(density) { haloWidthAnim.value.toDp() })
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(percent = 50))
                                            .background(MaterialTheme.colorScheme.secondaryContainer)
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxHeight(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    // Normal Tab Button
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .onGloballyPositioned { coords ->
                                                val parent = containerCoords
                                                if (parent != null && parent.isAttached && coords.isAttached) {
                                                    val bounds = parent.localBoundingBoxOf(coords, clipBounds = false)
                                                    normalTabOffsetPx = bounds.left
                                                    normalTabWidthPx = bounds.width
                                                }
                                            }
                                            .clip(RoundedCornerShape(percent = 50))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { selectedMode = 0 },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        ) {
                                            Icon(
                                                imageVector = Md3TabOutlined,
                                                contentDescription = "Normal tabs",
                                                tint = normalContentColor,
                                                modifier = Modifier.size(19.dp)
                                            )
                                            Text(
                                                text = "${normalTabs.size}",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = normalContentColor
                                            )
                                        }
                                    }

                                    // Incognito Tab Button
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .onGloballyPositioned { coords ->
                                                val parent = containerCoords
                                                if (parent != null && parent.isAttached && coords.isAttached) {
                                                    val bounds = parent.localBoundingBoxOf(coords, clipBounds = false)
                                                    incognitoTabOffsetPx = bounds.left
                                                    incognitoTabWidthPx = bounds.width
                                                }
                                            }
                                            .clip(RoundedCornerShape(percent = 50))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { selectedMode = 1 },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(horizontal = 14.dp)
                                        ) {
                                            Icon(
                                                painter = painterResource(id = R.drawable.ic_incognito_glasses),
                                                contentDescription = "Incognito tabs",
                                                tint = incognitoContentColor,
                                                modifier = Modifier.size(19.dp)
                                            )
                                            Text(
                                                text = "${incognitoTabs.size}",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = incognitoContentColor
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Action Buttons (New Tab & Close All Incognito)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (selectedMode == 1 && incognitoTabs.isNotEmpty() && onCloseAllIncognito != null) {
                            Surface(
                                shape = RoundedCornerShape(percent = 50),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(percent = 50))
                                    .clickable { if (!isTransitioning) onCloseAllIncognito() }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .padding(horizontal = 14.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Close all incognito",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Close all",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        // Plus (+) Button to Add New Tab in Current Mode - 48.dp Capsule
                        Surface(
                            shape = RoundedCornerShape(percent = 50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(percent = 50))
                                .clickable { onNewTab(selectedMode == 1) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = "New tab",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (selectedMode == 1) "New incognito" else "New tab",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                if (currentTabs.isEmpty()) {
                    // Empty state
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(bottom = 90.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.padding(horizontal = 32.dp)
                        ) {
                            // Icon Badge
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.size(76.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    if (selectedMode == 1) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_incognito_glasses),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Md3TabOutlined,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (selectedMode == 1) "No incognito tabs" else "No open tabs",
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = if (selectedMode == 1) "Open an incognito tab to browse privately" else "Open a new tab to start browsing",
                                    fontSize = 13.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                } else {
                    // 2-Columns Grid of Tabs
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 6.dp,
                            bottom = 110.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(currentTabs, key = { it.id }) { tab ->
                            val isActive = tab.id == activeTabId
                            TabGridCard(
                                tab = tab,
                                isActive = isActive,
                                isSandbox = isSandbox,
                                onSelect = { handleTabSelect(tab) },
                                onClose = { onCloseTab(tab) },
                                modifier = Modifier
                                    .animateItem()
                                    .onGloballyPositioned { coords ->
                                        val root = rootCoordinates
                                        if (root != null && coords.isAttached && root.isAttached) {
                                            cardBoundsMap[tab.id] = root.localBoundingBoxOf(coords, clipBounds = false)
                                        }
                                    }
                                    .graphicsLayer {
                                        alpha = if (isTransitioning && animatingTab?.id == tab.id) 0f else 1f
                                    }
                            )
                        }
                    }
                }
            }

            // Seamless Precision Transition Overlay (Direct Card-to-Screen Morphing)
            if (isTransitioning && animatingTab != null) {
                val transTab = animatingTab!!

                // Determine target card bounds
                val measured = cardBoundsMap[transTab.id]
                val targetRect = if (measured != null && measured.width > 20f && measured.height > 20f) {
                    measured
                } else {
                    val index = currentTabs.indexOfFirst { it.id == transTab.id }.coerceAtLeast(0)
                    val col = index % 2
                    val row = index / 2
                    val startPad = with(density) { 14.dp.toPx() }
                    val endPad = with(density) { 14.dp.toPx() }
                    val colSpacing = with(density) { 12.dp.toPx() }
                    val rowSpacing = with(density) { 14.dp.toPx() }
                    val cardHeight = with(density) { 235.dp.toPx() }
                    val topBarHeight = with(density) { (48 + 20 + 6).dp.toPx() }
                    val availableWidth = containerWidth - startPad - endPad - colSpacing
                    val cardWidth = (availableWidth / 2f).coerceAtLeast(10f)
                    val cardLeft = if (col == 0) startPad else startPad + cardWidth + colSpacing
                    val cardTop = topBarHeight + row * (cardHeight + rowSpacing)
                    Rect(cardLeft, cardTop, cardLeft + cardWidth, cardTop + cardHeight)
                }

                val currentLeft = targetRect.left * p
                val currentTop = targetRect.top * p
                val currentWidth = containerWidth + (targetRect.width - containerWidth) * p
                val currentHeight = containerHeight + (targetRect.height - containerHeight) * p
                val currentCornerRadius = 20.dp * p
                val currentElevation = 6.dp * p
                val currentBorderAlpha = p.coerceIn(0f, 1f)
                val headerAlpha = ((p - 0.25f) / 0.5f).coerceIn(0f, 1f)
                val headerOffsetY = with(density) { ((-16) * (1f - headerAlpha)).dp.toPx() }

                Box(
                    modifier = Modifier.fillMaxSize()
                ) {
                    Surface(
                        shape = RoundedCornerShape(currentCornerRadius),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shadowElevation = currentElevation,
                        border = BorderStroke(
                            (1.5f * currentBorderAlpha).dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = currentBorderAlpha)
                        ),
                        modifier = Modifier
                            .offset {
                                IntOffset(
                                    currentLeft.roundToInt(),
                                    currentTop.roundToInt()
                                )
                            }
                            .size(
                                with(density) { currentWidth.toDp() },
                                with(density) { currentHeight.toDp() }
                            )
                            .clip(RoundedCornerShape(currentCornerRadius))
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Header bar (fades in as card shrinks into grid)
                            if (headerAlpha > 0.01f) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(38.dp)
                                        .graphicsLayer {
                                            alpha = headerAlpha
                                            translationY = headerOffsetY
                                        }
                                        .background(
                                            MaterialTheme.colorScheme.primaryContainer,
                                            RoundedCornerShape(
                                                topStart = currentCornerRadius,
                                                topEnd = currentCornerRadius
                                            )
                                        )
                                        .padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    val knownIcon = FaviconManager.getKnownIconRes(transTab.url)
                                    if (transTab.isIncognito) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_incognito_glasses),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    } else if (knownIcon != null) {
                                        Image(
                                            painter = painterResource(id = knownIcon),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .clip(CircleShape)
                                        )
                                    } else if (transTab.favicon != null) {
                                        Image(
                                            bitmap = transTab.favicon!!.asImageBitmap(),
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_globe),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(6.dp))

                                    Text(
                                        text = transTab.title.ifBlank {
                                            if (transTab.isIncognito) "Incognito" else "Blank page"
                                        },
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )

                                    Spacer(modifier = Modifier.width(4.dp))

                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            // Body Preview Area
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            ) {
                                if (transTab.snapshot != null) {
                                    Image(
                                        bitmap = transTab.snapshot!!.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        alignment = Alignment.TopCenter,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.9f)
                                                .height(18.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.9f)
                                                .height(18.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.55f)
                                                .height(18.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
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

@Composable
private fun TabGridCard(
    tab: WebTab,
    isActive: Boolean,
    isSandbox: Boolean = false,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val cardAlpha = remember { Animatable(1f) }
    val density = LocalDensity.current
    var isDismissing by remember { mutableStateOf(false) }

    val cardShape = RoundedCornerShape(20.dp)
    val headerShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    val previewShape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)

    val activeHeaderBg = MaterialTheme.colorScheme.primaryContainer
    val inactiveHeaderBg = MaterialTheme.colorScheme.surfaceContainerHighest

    val activeCardBorder = BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    val inactiveCardBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

    val headerTextColor = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val headerIconTint = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val closeButtonTint = if (isActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant

    val dismissThresholdPx = with(density) { 65.dp.toPx() }
    val dismissTargetPx = with(density) { 260.dp.toPx() }

    val context = LocalContext.current
    var tabFavicon by remember(tab.id, tab.url, tab.favicon, isSandbox) {
        mutableStateOf(
            tab.favicon ?: if (!tab.isIncognito && !isSandbox) FaviconManager.getFavicon(context, tab.url) else null
        )
    }
    val knownIconRes = remember(tab.url) {
        FaviconManager.getKnownIconRes(tab.url)
    }

    LaunchedEffect(tab.id, tab.url, isSandbox) {
        if (!tab.isIncognito && !isSandbox && tabFavicon == null && knownIconRes == null && tab.url.isNotBlank() && tab.url != "about:blank") {
            FaviconManager.loadFaviconAsync(context, tab.url) { loadedBitmap ->
                tabFavicon = loadedBitmap
            }
        }
    }

    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (isActive) activeCardBorder else inactiveCardBorder,
        shadowElevation = if (isActive) 6.dp else 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .height(235.dp)
            .graphicsLayer {
                translationX = offsetX.value
                val dragProgress = (abs(offsetX.value) / (dismissThresholdPx * 2.2f)).coerceIn(0f, 0.7f)
                alpha = cardAlpha.value * (1f - dragProgress)
                rotationZ = (offsetX.value / dismissThresholdPx) * 5f
            }
            .clip(cardShape)
            .pointerInput(tab.id) {
                detectHorizontalDragGestures(
                    onDragStart = {},
                    onDragEnd = {
                        if (isDismissing) return@detectHorizontalDragGestures
                        val currentOffset = offsetX.value
                        if (abs(currentOffset) > dismissThresholdPx) {
                            isDismissing = true
                            val targetX = if (currentOffset > 0) dismissTargetPx else -dismissTargetPx
                            coroutineScope.launch {
                                launch {
                                    cardAlpha.animateTo(0f, animationSpec = tween(150))
                                }
                                offsetX.animateTo(
                                    targetValue = targetX,
                                    animationSpec = tween(150)
                                )
                                onClose()
                            }
                        } else {
                            coroutineScope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    )
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        if (isDismissing) return@detectHorizontalDragGestures
                        coroutineScope.launch {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                )
                            )
                        }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if (isDismissing) return@detectHorizontalDragGestures
                        change.consume()
                        coroutineScope.launch {
                            offsetX.snapTo(offsetX.value + dragAmount)
                        }
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (!isDismissing && abs(offsetX.value) < 10f) {
                    onSelect()
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header Row (Site Icon + Title + Close X)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .background(if (isActive) activeHeaderBg else inactiveHeaderBg, headerShape)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Favicon / Site Icon
                if (tab.isIncognito) {
                    Icon(
                        painter = painterResource(R.drawable.ic_incognito_glasses),
                        contentDescription = null,
                        tint = headerIconTint,
                        modifier = Modifier.size(17.dp)
                    )
                } else if (knownIconRes != null) {
                    Image(
                        painter = painterResource(knownIconRes),
                        contentDescription = null,
                        modifier = Modifier
                            .size(17.dp)
                            .clip(CircleShape)
                    )
                } else if (tabFavicon != null) {
                    Image(
                        bitmap = tabFavicon!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .size(17.dp)
                            .clip(CircleShape)
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_globe),
                        contentDescription = null,
                        tint = headerIconTint,
                        modifier = Modifier.size(17.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                // Title
                Text(
                    text = tab.title.ifBlank {
                        if (tab.isIncognito) "Incognito" else "Blank page"
                    },
                    color = headerTextColor,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Spacer(modifier = Modifier.width(4.dp))

                // Close Button (X)
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = closeButtonTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // Body Preview Area
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, previewShape)
                    .clip(previewShape)
            ) {
                if (tab.snapshot != null) {
                    Image(
                        bitmap = tab.snapshot!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Modern Placeholder skeleton bars matching the design in user image
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.9f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                    }
                }
            }
        }
    }
}
