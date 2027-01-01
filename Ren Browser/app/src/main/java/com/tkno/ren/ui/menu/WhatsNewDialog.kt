package com.tkno.ren.ui.menu

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tkno.ren.BuildConfig
import com.tkno.ren.R

private val MenuBook: ImageVector
    get() {
        if (_menuBook != null) {
            return _menuBook!!
        }
        _menuBook =
            ImageVector.Builder(
                name = "menu_book",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            ).apply {
                path(
                    fill = SolidColor(Color.Black),
                    fillAlpha = 1f,
                    stroke = null,
                    strokeAlpha = 1f,
                    strokeLineWidth = 1f,
                    strokeLineCap = StrokeCap.Butt,
                    strokeLineJoin = StrokeJoin.Bevel,
                    strokeLineMiter = 1f,
                    pathFillType = PathFillType.NonZero,
                ) {
                    moveTo(14f, 9.9f)
                    verticalLineTo(8.2f)
                    quadTo(14.83f, 7.85f, 15.69f, 7.68f)
                    reflectiveQuadTo(17.5f, 7.5f)
                    quadToRelative(0.65f, 0f, 1.28f, 0.1f)
                    reflectiveQuadTo(20f, 7.85f)
                    verticalLineToRelative(1.6f)
                    quadTo(19.4f, 9.23f, 18.79f, 9.11f)
                    reflectiveQuadTo(17.5f, 9f)
                    quadTo(16.55f, 9f, 15.68f, 9.24f)
                    quadTo(14.8f, 9.48f, 14f, 9.9f)
                    close()
                    moveToRelative(0f, 5.5f)
                    verticalLineTo(13.7f)
                    quadToRelative(0.83f, -0.35f, 1.69f, -0.53f)
                    reflectiveQuadTo(17.5f, 13f)
                    quadToRelative(0.65f, 0f, 1.28f, 0.1f)
                    reflectiveQuadTo(20f, 13.35f)
                    verticalLineToRelative(1.6f)
                    quadTo(19.4f, 14.73f, 18.79f, 14.61f)
                    reflectiveQuadTo(17.5f, 14.5f)
                    quadToRelative(-0.95f, 0f, -1.82f, 0.22f)
                    reflectiveQuadTo(14f, 15.4f)
                    close()
                    moveToRelative(0f, -2.75f)
                    verticalLineToRelative(-1.7f)
                    quadToRelative(0.83f, -0.35f, 1.69f, -0.53f)
                    reflectiveQuadTo(17.5f, 10.25f)
                    quadToRelative(0.65f, 0f, 1.28f, 0.1f)
                    reflectiveQuadTo(20f, 10.6f)
                    verticalLineToRelative(1.6f)
                    quadTo(19.4f, 11.98f, 18.79f, 11.86f)
                    reflectiveQuadTo(17.5f, 11.75f)
                    quadToRelative(-0.95f, 0f, -1.82f, 0.24f)
                    quadTo(14.8f, 12.23f, 14f, 12.65f)
                    close()
                    moveTo(6.5f, 16f)
                    quadToRelative(1.18f, 0f, 2.29f, 0.26f)
                    reflectiveQuadTo(11f, 17.05f)
                    verticalLineTo(7.2f)
                    quadTo(9.98f, 6.6f, 8.83f, 6.3f)
                    reflectiveQuadTo(6.5f, 6f)
                    quadTo(5.6f, 6f, 4.71f, 6.18f)
                    reflectiveQuadTo(3f, 6.7f)
                    verticalLineToRelative(9.9f)
                    quadTo(3.88f, 16.3f, 4.74f, 16.15f)
                    reflectiveQuadTo(6.5f, 16f)
                    close()
                    moveTo(13f, 17.05f)
                    quadToRelative(1.1f, -0.53f, 2.21f, -0.79f)
                    reflectiveQuadTo(17.5f, 16f)
                    quadToRelative(0.9f, 0f, 1.76f, 0.15f)
                    reflectiveQuadTo(21f, 16.6f)
                    verticalLineTo(6.7f)
                    quadTo(20.18f, 6.35f, 19.29f, 6.18f)
                    reflectiveQuadTo(17.5f, 6f)
                    quadTo(16.33f, 6f, 15.18f, 6.3f)
                    reflectiveQuadTo(13f, 7.2f)
                    verticalLineToRelative(9.85f)
                    close()
                    moveTo(12f, 20f)
                    quadTo(10.8f, 19.05f, 9.4f, 18.52f)
                    reflectiveQuadTo(6.5f, 18f)
                    quadTo(5.45f, 18f, 4.44f, 18.27f)
                    reflectiveQuadTo(2.5f, 19.05f)
                    quadTo(1.98f, 19.33f, 1.49f, 19.02f)
                    quadTo(1f, 18.73f, 1f, 18.15f)
                    verticalLineTo(6.1f)
                    quadTo(1f, 5.82f, 1.14f, 5.57f)
                    quadTo(1.28f, 5.32f, 1.55f, 5.2f)
                    quadTo(2.7f, 4.6f, 3.95f, 4.3f)
                    reflectiveQuadTo(6.5f, 4f)
                    quadTo(7.95f, 4f, 9.34f, 4.38f)
                    reflectiveQuadTo(12f, 5.5f)
                    quadTo(13.28f, 4.75f, 14.66f, 4.38f)
                    reflectiveQuadTo(17.5f, 4f)
                    quadToRelative(1.3f, 0f, 2.55f, 0.3f)
                    reflectiveQuadToRelative(2.4f, 0.9f)
                    quadToRelative(0.27f, 0.13f, 0.41f, 0.38f)
                    reflectiveQuadTo(23f, 6.1f)
                    verticalLineTo(18.15f)
                    quadToRelative(0f, 0.58f, -0.49f, 0.88f)
                    quadToRelative(-0.49f, 0.3f, -1.01f, 0.03f)
                    quadToRelative(-0.92f, -0.5f, -1.94f, -0.78f)
                    reflectiveQuadTo(17.5f, 18f)
                    quadTo(16f, 18f, 14.6f, 18.52f)
                    reflectiveQuadTo(12f, 20f)
                    close()
                    moveTo(7f, 11.65f)
                    close()
                }
            }.build()
        return _menuBook!!
    }

private var _menuBook: ImageVector? = null

private data class WhatsNewItem(
    @StringRes val textRes: Int,
    @DrawableRes val beforeImage: Int? = null,
    @DrawableRes val afterImage: Int? = null,
    @DrawableRes val singleImage: Int? = null,
)

@Composable
fun WhatsNewDialog(
    onDismissRequest: () -> Unit,
    versionName: String? = null,
    releaseDate: String? = null,
    releasesUrl: String = "https://github.com/hamzabellouch/ren-browser/releases",
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    val resolvedVersion = remember(context, versionName) {
        versionName ?: try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }
    val formattedVersion =
        if (resolvedVersion.startsWith("v", ignoreCase = true)) resolvedVersion else "v$resolvedVersion"
    val dateText = releaseDate ?: stringResource(R.string.whats_new_release_date)
    val titleText = stringResource(R.string.whats_new)
    val highlightsTitleText = stringResource(R.string.whats_new_recent_updates)

    val updateItems = listOf(WhatsNewItem(textRes = R.string.whats_new_item_performance))

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 640.dp)
                .padding(vertical = 24.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "$dateText | $formattedVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    IconButton(
                        onClick = onDismissRequest,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.cancel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.whats_new_banner),
                        contentDescription = titleText,
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1024f / 537f)
                            .clip(RoundedCornerShape(16.dp)),
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = highlightsTitleText,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    updateItems.forEach { item ->
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 7.dp)
                                        .size(6.dp)
                                        .background(
                                            MaterialTheme.colorScheme.primary,
                                            CircleShape,
                                        )
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = stringResource(item.textRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    lineHeight = 20.sp,
                                )
                            }

                            if (item.beforeImage != null && item.afterImage != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = 16.dp,
                                            top = 8.dp,
                                            bottom = 4.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Image(
                                        painter = painterResource(id = item.beforeImage),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(10.dp)),
                                    )

                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )

                                    Image(
                                        painter = painterResource(id = item.afterImage),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(10.dp)),
                                    )
                                }
                            } else if (item.singleImage != null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = painterResource(id = item.singleImage),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth(0.48f)
                                            .aspectRatio(16f / 9f)
                                            .clip(RoundedCornerShape(10.dp)),
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.clip(CircleShape),
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = {
                                            try {
                                                uriHandler.openUri(releasesUrl)
                                            } catch (_: Exception) {}
                                        },
                                    )
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = MenuBook,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.release_notes),
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}
