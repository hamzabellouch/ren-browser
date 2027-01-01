package com.tkno.ren.ui.menu

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tkno.ren.R
import com.tkno.ren.ui.component.MarkdownBlock
import com.tkno.ren.ui.component.parseInlineStyles
import com.tkno.ren.ui.component.parseMarkdown
import com.tkno.ren.ui.settings.DismissButton
import com.tkno.ren.util.FileUtil
import com.tkno.ren.util.PreferenceUtil
import com.tkno.ren.util.UpdateUtil
import java.io.File

private fun extractDateHeader(releaseNote: String): String {
    val cleanNote = releaseNote.replace(Regex("<[^>]*>"), "").trim()
    val firstLine = cleanNote.lines().firstOrNull { it.isNotBlank() } ?: ""
    val header = firstLine.replace(Regex("[>#*|\\-\\s]+"), " ").trim()
    return if (header.contains("<") || header.contains(">") || header.startsWith("/")) ""
    else header
}

@Composable
fun UpdateDialog(onDismissRequest: () -> Unit, release: UpdateUtil.Release) {
    val context = LocalContext.current
    val activeUpdateState by UpdateUtil.activeUpdateState.collectAsState()
    val releaseKey = remember(release) { UpdateUtil.getReleaseKey(release) }

    LaunchedEffect(release) { UpdateUtil.refreshUpdateState(release) }

    val currentDownloadStatus =
        if (activeUpdateState.releaseKey == releaseKey) activeUpdateState.status
        else UpdateUtil.DownloadStatus.NotYet

    val defaultDownloadDir = remember(context) {
        UpdateUtil.getEffectiveUpdateDirectory(context).absolutePath
    }

    var customDir by remember(context) {
        mutableStateOf(
            PreferenceUtil.getAppUpdateDirectory(context).ifBlank { defaultDownloadDir }
        )
    }
    val saveFile = remember(release, customDir) { UpdateUtil.getApkSaveFile(release, context) }

    val launcher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let {
                val path = FileUtil.getRealPath(context, uri)
                PreferenceUtil.setAppUpdateDirectory(context, path)
                PreferenceUtil.setAppUpdateDirectoryUri(context, uri.toString())
                customDir = path.ifBlank { defaultDownloadDir }
            }
        }

    UpdateDialogImpl(
        onDismissRequest = onDismissRequest,
        title = release.name ?: release.tagName ?: "Update",
        releaseUrl =
            release.htmlUrl
                ?: "https://github.com/hamzabellouch/ren-browser/releases/tag/${release.tagName ?: release.name}",
        onConfirmUpdate = {
            UpdateUtil.startUpdateDownload(
                context = context,
                release = release,
                saveFile = UpdateUtil.getApkSaveFile(release, context),
            )
        },
        releaseNote = release.body ?: "",
        downloadStatus = currentDownloadStatus,
        customDir = saveFile.parent ?: customDir,
        onSelectDirectory = { launcher.launch(null) },
    )
}

@Composable
fun UpdateDialogImpl(
    onDismissRequest: () -> Unit,
    title: String,
    onConfirmUpdate: () -> Unit,
    releaseNote: String,
    downloadStatus: UpdateUtil.DownloadStatus,
    releaseUrl: String = "",
    customDir: String = "",
    onSelectDirectory: () -> Unit = {},
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = {
            if (downloadStatus !is UpdateUtil.DownloadStatus.Progress) {
                onDismissRequest()
            }
        },
        title = { Text(title) },
        icon = { Icon(Icons.Outlined.NewReleases, null) },
        confirmButton = {
            when (downloadStatus) {
                is UpdateUtil.DownloadStatus.Progress -> {
                    // Do not show confirm button during progress
                }
                is UpdateUtil.DownloadStatus.Finished -> {
                    Button(
                        onClick = {
                            val apkFile = downloadStatus.file
                            UpdateUtil.installApkFile(context, apkFile)
                                .onSuccess { onDismissRequest() }
                                .onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        err.localizedMessage ?: context.getString(R.string.app_update_failed),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                        }
                    ) {
                        Text(text = stringResource(R.string.install))
                    }
                }
                else -> {
                    Button(onClick = onConfirmUpdate) {
                        Text(text = stringResource(R.string.update))
                    }
                }
            }
        },
        dismissButton = {
            DismissButton(
                text =
                    when (downloadStatus) {
                        is UpdateUtil.DownloadStatus.Progress ->
                            stringResource(R.string.run_in_background)
                        else -> stringResource(id = R.string.dismiss)
                    },
                onClick = onDismissRequest,
            )
        },
        text = {
            Column {
                val dateHeader = remember(releaseNote) { extractDateHeader(releaseNote) }
                if (dateHeader.isNotEmpty() && downloadStatus is UpdateUtil.DownloadStatus.NotYet) {
                    Text(
                        text = dateHeader,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }

                when (downloadStatus) {
                    is UpdateUtil.DownloadStatus.Progress -> {
                        Column {
                            if (downloadStatus.percent >= 0) {
                                LinearProgressIndicator(
                                    progress = { (downloadStatus.percent / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    strokeCap = StrokeCap.Round,
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                    strokeCap = StrokeCap.Round,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.downloading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = if (downloadStatus.percent >= 0) "${downloadStatus.percent} %" else "...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    is UpdateUtil.DownloadStatus.Finished -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.downloaded_successfully),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                            Text(
                                text = "The update file is ready for manual installation.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                            Text(
                                text = "Saved in: ${downloadStatus.file.parent ?: customDir}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier =
                                    Modifier.clip(CircleShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClick = {
                                                val targetDir =
                                                    downloadStatus.file.parentFile
                                                        ?: customDir
                                                            .takeIf { it.isNotBlank() }
                                                            ?.let(::File)
                                                        ?: UpdateUtil.getEffectiveUpdateDirectory(context)
                                                if (!FileUtil.openDirectory(context, targetDir)) {
                                                    Toast.makeText(
                                                        context,
                                                        context.getString(R.string.file_unavailable),
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            },
                                        ),
                            ) {
                                Row(
                                    modifier = Modifier.height(36.dp).padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Open Folder",
                                        style =
                                            MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        val contentText =
                            remember(releaseNote, dateHeader) {
                                if (dateHeader.isNotEmpty()) {
                                    val lines = releaseNote.lines()
                                    val firstNonBlankIndex = lines.indexOfFirst { it.isNotBlank() }
                                    if (firstNonBlankIndex != -1) {
                                        lines.drop(firstNonBlankIndex + 1).joinToString("\n")
                                    } else {
                                        releaseNote
                                    }
                                } else {
                                    releaseNote
                                }
                            }

                        val parsedBlocks = remember(contentText) { parseMarkdown(contentText) }
                        val bulletBlocks = remember(parsedBlocks) {
                            parsedBlocks.filterIsInstance<MarkdownBlock.BulletPoint>()
                        }
                        val hasMoreThanTwo = remember(parsedBlocks, bulletBlocks) {
                            bulletBlocks.size > 2 || (bulletBlocks.isEmpty() && parsedBlocks.size > 2)
                        }
                        var isExpanded by remember { mutableStateOf(false) }

                        val displayBlocks = remember(parsedBlocks, bulletBlocks, isExpanded, hasMoreThanTwo) {
                            if (isExpanded || !hasMoreThanTwo) {
                                if (bulletBlocks.isNotEmpty()) bulletBlocks else parsedBlocks
                            } else {
                                if (bulletBlocks.isNotEmpty()) bulletBlocks.take(2) else parsedBlocks.take(2)
                            }
                        }

                        Column(
                            modifier =
                                Modifier.weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState())
                                    .animateContentSize()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                displayBlocks.forEach { block ->
                                    when (block) {
                                        is MarkdownBlock.BulletPoint -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                                                verticalAlignment = Alignment.Top,
                                            ) {
                                                Text(
                                                    text = "•",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(end = 8.dp),
                                                )
                                                Text(
                                                    text = parseInlineStyles(block.text),
                                                    style =
                                                        MaterialTheme.typography.bodyMedium.copy(
                                                            lineHeight = 20.sp
                                                        ),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                        else -> {
                                            Text(
                                                text =
                                                    parseInlineStyles(
                                                        (block as? MarkdownBlock.Paragraph)?.text ?: ""
                                                    ),
                                                style =
                                                    MaterialTheme.typography.bodyMedium.copy(
                                                        lineHeight = 20.sp
                                                    ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasMoreThanTwo) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier.clip(CircleShape),
                                    ) {
                                        Row(
                                            modifier =
                                                Modifier.height(36.dp)
                                                    .clickable(
                                                        role = Role.Button,
                                                        onClick = { isExpanded = !isExpanded },
                                                    )
                                                    .padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = if (isExpanded) "Less" else "More",
                                                style =
                                                    MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )

                                            Icon(
                                                imageVector =
                                                    if (isExpanded) Icons.Rounded.KeyboardArrowUp
                                                    else Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = if (isExpanded) "Show Less" else "Show More",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.clip(CircleShape),
                                ) {
                                    Row(
                                        modifier =
                                            Modifier.height(36.dp)
                                                .clickable(
                                                    role = Role.Button,
                                                    onClick = {
                                                        val targetUrl =
                                                            releaseUrl.ifBlank {
                                                                "https://github.com/hamzabellouch/ren-browser/releases"
                                                            }
                                                        runCatching { uriHandler.openUri(targetUrl) }
                                                    },
                                                )
                                                .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.release_notes),
                                            style =
                                                MaterialTheme.typography.labelLarge.copy(
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )

                                        Icon(
                                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = "Open in GitHub",
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}
