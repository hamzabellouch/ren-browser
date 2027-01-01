package com.tkno.ren.ui.menu

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.tkno.ren.R
import com.tkno.ren.ui.icon.FolderCheck2Icon
import com.tkno.ren.ui.icon.FolderDeleteIcon
import com.tkno.ren.ui.settings.BackButton
import com.tkno.ren.ui.settings.PreferenceSubtitle
import com.tkno.ren.ui.settings.PreferenceSwitchWithContainer
import com.tkno.ren.util.FileUtil
import com.tkno.ren.util.PRE_RELEASE
import com.tkno.ren.util.PreferenceUtil
import com.tkno.ren.util.UpdateUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatePage(onNavigateBack: () -> Unit, triggerUpdate: Boolean = false) {
    val scrollBehavior =
        TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
            rememberTopAppBarState(),
            canScroll = { true },
        )
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var autoUpdate by remember { mutableStateOf(PreferenceUtil.isAutoUpdateEnabled(context)) }
    var updateChannel by remember { mutableIntStateOf(PreferenceUtil.getUpdateChannel(context)) }

    val defaultDownloadDir = remember {
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
    }
    var customDir by remember {
        mutableStateOf(PreferenceUtil.getAppUpdateDirectory(context))
    }

    val folderPickerLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let {
                val takeFlags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching {
                    context.contentResolver.takePersistableUriPermission(uri, takeFlags)
                }
                val path = FileUtil.getRealPath(context, uri)
                if (path.isNotBlank()) {
                    PreferenceUtil.setAppUpdateDirectory(context, path)
                    PreferenceUtil.setAppUpdateDirectoryUri(context, uri.toString())
                    customDir = path
                    Toast.makeText(
                        context,
                        "Update directory set to: $customDir",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.RequestPermission()) { _ -> }

    var release by remember { mutableStateOf(UpdateUtil.Release()) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(triggerUpdate) {
        if (triggerUpdate && !isLoading) {
            scope.launch {
                runCatching {
                    isLoading = true
                    val foundRelease = withContext(Dispatchers.IO) {
                        val res = UpdateUtil.checkForUpdate(context)
                        PreferenceUtil.recordAppUpdateCheckTime(context)
                        res
                    }
                    if (foundRelease != null) {
                        release = foundRelease
                        showUpdateDialog = true
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.app_up_to_date),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    isLoading = false
                }.onFailure {
                    it.printStackTrace()
                    Toast.makeText(
                        context,
                        context.getString(R.string.check_update_failed),
                        Toast.LENGTH_SHORT,
                    ).show()
                    isLoading = false
                }
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            var menuExpanded by remember { mutableStateOf(false) }
            val typography = MaterialTheme.typography
            val overrideTypography = remember(typography) {
                typography.copy(headlineMedium = typography.displaySmall)
            }
            MaterialTheme(typography = overrideTypography) {
                LargeTopAppBar(
                    title = {
                        Text(modifier = Modifier, text = stringResource(id = R.string.auto_update))
                    },
                    navigationIcon = { BackButton { onNavigateBack() } },
                    windowInsets = WindowInsets(0.dp),
                    expandedHeight = TopAppBarDefaults.LargeAppBarExpandedHeight + 24.dp,
                    actions = {
                        var bellEnabled by remember {
                            mutableStateOf(PreferenceUtil.isUpdateBellEnabled(context))
                        }
                        IconButton(
                            onClick = {
                                bellEnabled = !bellEnabled
                                PreferenceUtil.setUpdateBellEnabled(context, bellEnabled)
                                if (bellEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    if (
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        notificationPermissionLauncher.launch(
                                            Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    }
                                }
                            },
                            enabled = !autoUpdate,
                            modifier = Modifier.alpha(if (autoUpdate) 0.38f else 1f),
                        ) {
                            Icon(
                                imageVector =
                                    if (bellEnabled) Icons.Outlined.NotificationsActive
                                    else Icons.Outlined.NotificationsOff,
                                contentDescription = "Toggle Update Notifications",
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = "More actions",
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector =
                                                if (customDir.isNotBlank()) FolderCheck2Icon
                                                else Icons.Outlined.Folder,
                                            contentDescription = null,
                                        )
                                    },
                                    text = { Text("Set Directory") },
                                    onClick = {
                                        menuExpanded = false
                                        folderPickerLauncher.launch(null)
                                    },
                                )
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            imageVector = FolderDeleteIcon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = "Reset Directory",
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        PreferenceUtil.setAppUpdateDirectory(context, "")
                                        PreferenceUtil.setAppUpdateDirectoryUri(context, "")
                                        customDir = ""
                                        Toast.makeText(
                                            context,
                                            "Update directory reset to default",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    },
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        content = { paddings ->
            LazyColumn(
                contentPadding = PaddingValues(
                    top = paddings.calculateTopPadding(),
                    bottom = paddings.calculateBottomPadding() + 84.dp,
                )
            ) {
                item {
                    PreferenceSwitchWithContainer(
                        title = stringResource(id = R.string.enable_auto_update),
                        icon = null,
                        isChecked = autoUpdate,
                    ) {
                        autoUpdate = !autoUpdate
                        PreferenceUtil.setAutoUpdateEnabled(context, autoUpdate)
                    }
                }
                item {
                    PreferenceSubtitle(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        text = stringResource(id = R.string.update_channel),
                    )
                }
                item {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        // Stable (Official release) - Faded and disabled
                        Row(
                            modifier = Modifier.weight(1f).alpha(0.38f).padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = false, onClick = null, enabled = false)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(id = R.string.stable),
                                    style =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(id = R.string.official_release),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        // Beta (Early access) - Selectable and active
                        Row(
                            modifier =
                                Modifier.weight(1f)
                                    .clickable {
                                        updateChannel = PRE_RELEASE
                                        PreferenceUtil.setUpdateChannel(context, PRE_RELEASE)
                                    }
                                    .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = updateChannel == PRE_RELEASE,
                                onClick = {
                                    updateChannel = PRE_RELEASE
                                    PreferenceUtil.setUpdateChannel(context, PRE_RELEASE)
                                },
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = stringResource(id = R.string.beta),
                                    style =
                                        MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold
                                        ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(id = R.string.early_access),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ProgressIndicatorButton(
                            modifier =
                                Modifier.padding(horizontal = 24.dp)
                                    .padding(top = 6.dp)
                                    .padding(bottom = 12.dp),
                            text = stringResource(id = R.string.check_for_updates),
                            icon = Icons.Outlined.Update,
                            isLoading = isLoading,
                        ) {
                            if (!isLoading) {
                                scope.launch {
                                    runCatching {
                                        isLoading = true
                                        val foundRelease = withContext(Dispatchers.IO) {
                                            val res = UpdateUtil.checkForUpdate(context)
                                            PreferenceUtil.recordAppUpdateCheckTime(context)
                                            res
                                        }
                                        if (foundRelease != null) {
                                            release = foundRelease
                                            showUpdateDialog = true
                                        } else {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.app_up_to_date),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                        isLoading = false
                                    }.onFailure {
                                        it.printStackTrace()
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.check_update_failed),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                        isLoading = false
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider()
                }
                item {
                    PreferenceInfo(
                        modifier = Modifier.padding(horizontal = 4.dp),
                        text = stringResource(id = R.string.update_channel_desc),
                    )
                }
            }
        },
    )

    if (showUpdateDialog) {
        UpdateDialog(onDismissRequest = { showUpdateDialog = false }, release = release)
    }
}

@Composable
fun ProgressIndicatorButton(
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        modifier = modifier,
        onClick = onClick,
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        if (isLoading) {
            Box(modifier = Modifier.size(18.dp)) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp).align(Alignment.Center),
                    strokeWidth = 2.dp,
                    strokeCap = StrokeCap.Round,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                )
            }
        } else {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(text = text, modifier = Modifier.padding(start = 8.dp))
    }
}
