package com.tkno.ren.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private const val PROFILE_PREFS = "ren_profile_prefs"
private const val KEY_DISPLAY_NAME = "profile_display_name"
private const val KEY_USERNAME = "profile_username"
private const val KEY_AVATAR_PATH = "profile_avatar_path"
private const val KEY_VERIFIED = "profile_verified"

private const val DEFAULT_DISPLAY_NAME = "Your Name"
private const val DEFAULT_USERNAME = "username"

private fun getProfilePrefs(context: Context) =
    context.getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileView(
    onBack: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val prefs = remember { getProfilePrefs(context) }

    var displayName by remember {
        mutableStateOf(prefs.getString(KEY_DISPLAY_NAME, DEFAULT_DISPLAY_NAME) ?: DEFAULT_DISPLAY_NAME)
    }
    var username by remember {
        mutableStateOf(prefs.getString(KEY_USERNAME, DEFAULT_USERNAME) ?: DEFAULT_USERNAME)
    }
    var avatarPath by remember {
        mutableStateOf(prefs.getString(KEY_AVATAR_PATH, "") ?: "")
    }
    var isVerified by remember {
        mutableStateOf(prefs.getBoolean(KEY_VERIFIED, false))
    }

    var showEditNameDialog by remember { mutableStateOf(false) }
    var showEditUsernameDialog by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showVerificationDialog by remember { mutableStateOf(false) }
    var showHowItWorksDialog by remember { mutableStateOf(false) }

    var isAvatarLoading by remember { mutableStateOf(false) }
    var cropImageUri by remember { mutableStateOf<Uri?>(null) }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let { cropImageUri = it }
        }

    cropImageUri?.let { uri ->
        ProfileImageCropDialog(
            imageUri = uri,
            onDismiss = { cropImageUri = null },
            onCropped = { croppedBitmap ->
                isAvatarLoading = true
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        if (avatarPath.isNotEmpty()) {
                            val oldFile = File(avatarPath)
                            if (oldFile.exists()) {
                                oldFile.delete()
                            }
                        }
                        val avatarFile = File(
                            context.filesDir,
                            "profile_avatar_${System.currentTimeMillis()}.jpg"
                        )
                        avatarFile.outputStream().use { output ->
                            croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
                        }
                        prefs.edit().putString(KEY_AVATAR_PATH, avatarFile.absolutePath).apply()
                        withContext(Dispatchers.Main) {
                            avatarPath = avatarFile.absolutePath
                            isAvatarLoading = false
                        }
                    }.onFailure {
                        it.printStackTrace()
                        withContext(Dispatchers.Main) { isAvatarLoading = false }
                    }
                }
                cropImageUri = null
            }
        )
    }

    if (showEditNameDialog) {
        var tempName by remember {
            mutableStateOf(if (displayName == DEFAULT_DISPLAY_NAME) "" else displayName)
        }
        var isError by remember { mutableStateOf(false) }
        val invalidNameChars = remember(tempName) {
            tempName.filter {
                !(it in 'a'..'z' || it in 'A'..'Z' || Character.isLetter(it) || it == ' ')
            }.toList()
        }

        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = {
                Text(
                    text = if (displayName.isBlank() || displayName == DEFAULT_DISPLAY_NAME)
                        "Add Display Name"
                    else
                        "Edit Display Name"
                )
            },
            text = {
                OutlinedTextField(
                    value = tempName,
                    onValueChange = { newValue ->
                        val truncated = newValue.take(20)
                        val isValid = truncated.all {
                            it in 'a'..'z' || it in 'A'..'Z' || Character.isLetter(it) || it == ' '
                        }
                        val forbiddenCount = truncated.count {
                            !(it in 'a'..'z' || it in 'A'..'Z' || Character.isLetter(it) || it == ' ')
                        }
                        val accept = forbiddenCount == 0 || (
                            forbiddenCount == 1 && !(
                                truncated.last() in 'a'..'z' ||
                                    truncated.last() in 'A'..'Z' ||
                                    Character.isLetter(truncated.last()) ||
                                    truncated.last() == ' '
                                )
                            )
                        if (accept) {
                            tempName = truncated
                            isError = !isValid
                        }
                    },
                    shape = RoundedCornerShape(percent = 50),
                    isError = isError,
                    singleLine = true,
                    label = { Text("Display Name") },
                    placeholder = { Text(DEFAULT_DISPLAY_NAME) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isError) {
                                ProfileValidationTooltipIcon(
                                    invalidChars = invalidNameChars,
                                    defaultError = "Only uppercase and lowercase letters and spaces are allowed."
                                )
                            }
                            if (tempName.isNotEmpty()) {
                                IconButton(onClick = {
                                    tempName = ""
                                    isError = false
                                }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear"
                                    )
                                }
                            }
                        }
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanName = tempName.trim()
                        if (cleanName.isNotBlank() && !isError) {
                            displayName = cleanName
                            prefs.edit().putString(KEY_DISPLAY_NAME, cleanName).apply()
                            showEditNameDialog = false
                        } else {
                            isError = true
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showEditUsernameDialog) {
        var tempUsername by remember {
            mutableStateOf(if (username == DEFAULT_USERNAME) "" else username)
        }
        var isError by remember { mutableStateOf(false) }
        val invalidUsernameChars = remember(tempUsername) {
            tempUsername.filter {
                !(it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_')
            }.toList()
        }

        AlertDialog(
            onDismissRequest = { showEditUsernameDialog = false },
            title = {
                Text(
                    text = if (username.isBlank() || username == DEFAULT_USERNAME)
                        "Add Username"
                    else
                        "Edit Username"
                )
            },
            text = {
                OutlinedTextField(
                    value = tempUsername,
                    onValueChange = { newValue ->
                        val truncated = newValue.take(20)
                        val isValid = truncated.all {
                            it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_'
                        }
                        val forbiddenCount = truncated.count {
                            !(it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_')
                        }
                        val accept = forbiddenCount == 0 || (
                            forbiddenCount == 1 && !(
                                truncated.last() in 'a'..'z' ||
                                    truncated.last() in '0'..'9' ||
                                    truncated.last() == '-' ||
                                    truncated.last() == '_'
                                )
                            )
                        if (accept) {
                            tempUsername = truncated
                            isError = !isValid
                        }
                    },
                    shape = RoundedCornerShape(percent = 50),
                    isError = isError,
                    singleLine = true,
                    label = { Text("Username") },
                    prefix = { Text("@") },
                    placeholder = { Text(DEFAULT_USERNAME) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isError) {
                                ProfileValidationTooltipIcon(
                                    invalidChars = invalidUsernameChars,
                                    defaultError = "Uppercase letters and special characters are not allowed. Only lowercase letters, numbers, hyphens, and underscores are permitted."
                                )
                            }
                            if (tempUsername.isNotEmpty()) {
                                IconButton(onClick = {
                                    tempUsername = ""
                                    isError = false
                                }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Clear,
                                        contentDescription = "Clear"
                                    )
                                }
                            }
                        }
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanUsername = tempUsername.trim().removePrefix("@")
                        if (cleanUsername.isNotBlank() && !isError) {
                            username = cleanUsername
                            prefs.edit().putString(KEY_USERNAME, cleanUsername).apply()
                            showEditUsernameDialog = false
                        } else {
                            isError = true
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUsernameDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showVerificationDialog) {
        AlertDialog(
            onDismissRequest = { showVerificationDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.Verified,
                    contentDescription = null,
                    tint = Color(0xFF1DA1F2)
                )
            },
            title = { Text(text = "Congratulations") },
            text = {
                Text(
                    text = "Thank you for using and supporting Ren Browser! We wish you a great and successful experience.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                if (isVerified) {
                    Button(
                        onClick = {
                            isVerified = false
                            prefs.edit().putBoolean(KEY_VERIFIED, false).apply()
                            showVerificationDialog = false
                            Toast.makeText(context, "Verification cancelled successfully.", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Cancel Verification")
                    }
                } else {
                    Button(
                        onClick = {
                            isVerified = true
                            prefs.edit().putBoolean(KEY_VERIFIED, true).apply()
                            showVerificationDialog = false
                            Toast.makeText(context, "Congratulations! \uD83C\uDF89 Your account has been verified successfully.", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Get Verified")
                    }
                }
            }
        )
    }

    if (showHowItWorksDialog) {
        ProfileHowItWorksDialog(onDismissRequest = { showHowItWorksDialog = false })
    }

    if (showProfileSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showProfileSheet = false },
            sheetState = sheetState
        ) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                Text(
                    text = "Profile Options",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(vertical = 16.dp, horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.onSurface
                )

                val hasCustomDisplayName = remember(displayName) {
                    displayName.isNotBlank() && displayName != DEFAULT_DISPLAY_NAME
                }
                val hasCustomUsername = remember(username) {
                    username.isNotBlank() && username != DEFAULT_USERNAME
                }
                val hasCustomAvatar = remember(avatarPath) {
                    avatarPath.isNotEmpty() && File(avatarPath).exists()
                }

                // Edit / Add Display Name Option
                ProfileActionSheetItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    text = {
                        Text(
                            text = if (hasCustomDisplayName) "Edit Display Name" else "Add Display Name",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = if (hasCustomDisplayName) "Update your display name" else "Add your display name",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            showProfileSheet = false
                            showEditNameDialog = true
                        }
                    }
                )

                // Edit / Add Username Option
                ProfileActionSheetItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    text = {
                        Text(
                            text = if (hasCustomUsername) "Edit Username" else "Add Username",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = if (hasCustomUsername) "Update your unique username" else "Add your unique username",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            showProfileSheet = false
                            showEditUsernameDialog = true
                        }
                    }
                )

                // Change / Add Photo Option
                ProfileActionSheetItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    text = {
                        Text(
                            text = if (hasCustomAvatar) "Change Photo" else "Add Photo",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Choose and crop a new profile picture",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    onClick = {
                        scope.launch { sheetState.hide() }.invokeOnCompletion {
                            showProfileSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    }
                )

                // Remove Photo Option (Only if custom avatar exists)
                if (hasCustomAvatar) {
                    ProfileActionSheetItem(
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        text = {
                            Text(
                                text = "Remove Photo",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Revert to default system icon",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            scope.launch { sheetState.hide() }.invokeOnCompletion {
                                showProfileSheet = false
                                scope.launch(Dispatchers.IO) {
                                    runCatching {
                                        val file = File(avatarPath)
                                        if (file.exists()) {
                                            file.delete()
                                        }
                                        prefs.edit().putString(KEY_AVATAR_PATH, "").apply()
                                        withContext(Dispatchers.Main) { avatarPath = "" }
                                    }.onFailure { it.printStackTrace() }
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(bottom = 80.dp)
    ) {
        // Top App Bar / Header (64.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End
        ) {
            // How it works Button
            IconButton(onClick = { showHowItWorksDialog = true }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                    contentDescription = "How it works",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Settings Button
            IconButton(onClick = onSettingsClick) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Three-Dots Menu Button
            IconButton(onClick = { showProfileSheet = true }) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = "More Profile Options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Vertically Centered Main Content
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            var avatarBitmap by remember { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(avatarPath) {
                avatarBitmap = withContext(Dispatchers.IO) {
                    if (avatarPath.isNotEmpty()) {
                        val file = File(avatarPath)
                        if (file.exists()) {
                            runCatching {
                                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(file.absolutePath, bounds)
                                var sample = 1
                                while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) {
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

            val ringThickness = 5.dp
            val ringGap = 5.dp
            val avatarOuterSize = 128.dp

            Box(modifier = Modifier.size(avatarOuterSize), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .size(avatarOuterSize)
                        .border(
                            width = ringThickness,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = CircleShape
                        )
                        .padding(ringThickness + ringGap)
                        .clip(CircleShape)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val currentAvatar = avatarBitmap
                    if (currentAvatar != null) {
                        Image(
                            bitmap = currentAvatar.asImageBitmap(),
                            contentDescription = "Profile Avatar",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.AccountCircle,
                            contentDescription = "Default Avatar",
                            modifier = Modifier.fillMaxSize(),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (isAvatarLoading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.4f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(36.dp),
                                color = Color.White,
                                strokeWidth = 3.dp,
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }

                // Small circular edit icon badge
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(32.dp)
                            .offset(x = (-4).dp, y = (-4).dp)
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = "Edit Profile Picture",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Display Name (With secret 5s press gesture & blue verification badge)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            val downTime = System.currentTimeMillis()
                            var completed5s = false

                            val job = scope.launch {
                                delay(5000L)
                                completed5s = true
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                showVerificationDialog = true
                            }

                            val up = waitForUpOrCancellation()
                            job.cancel()

                            if (up != null && !completed5s) {
                                if (System.currentTimeMillis() - downTime < 500L) {
                                    showEditNameDialog = true
                                }
                            }
                        }
                    }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (isVerified) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Verified,
                        contentDescription = "Verified Badge",
                        tint = Color(0xFF1DA1F2),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // Username (No pencil edit icon - clickable directly)
            Text(
                text = "@$username",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showEditUsernameDialog = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun ProfileActionSheetItem(
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null,
    text: @Composable (ColumnScope.() -> Unit),
    trailingIcon: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 16.dp, horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        leadingIcon?.invoke()
        if (leadingIcon != null) Spacer(Modifier.width(20.dp))
        ProvideTextStyle(LocalTextStyle.current.merge(MaterialTheme.typography.titleSmall)) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                text.invoke(this)
            }
        }
        trailingIcon?.invoke()
    }
}

@Composable
private fun ProfileHowItWorksDialog(onDismissRequest: () -> Unit) {
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = onDismissRequest,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "How it works",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Learn how to use the app and explore its features.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(20.dp))

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                onDismissRequest()
                                uriHandler.openUri("https://github.com/hamzabellouch/ren-browser")
                            }
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Learn more",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            OutlinedButton(onClick = onDismissRequest) {
                Icon(
                    imageVector = Icons.Outlined.Cancel,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Cancel")
            }
        }
    )
}

private fun loadOrientedBitmap(context: Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    } ?: return null
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    val maxDim = 1024
    while (bounds.outWidth / sampleSize > maxDim * 2 || bounds.outHeight / sampleSize > maxDim * 2) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val original = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, decodeOpts)
    } ?: return null

    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = android.media.ExifInterface(stream)
            exif.getAttributeInt(
                android.media.ExifInterface.TAG_ORIENTATION,
                android.media.ExifInterface.ORIENTATION_NORMAL
            )
        }
    }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL

    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        else -> return original
    }

    val rotated = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
    if (rotated != original) {
        original.recycle()
    }
    return rotated
}

@Composable
private fun ProfileImageCropDialog(
    imageUri: Uri,
    onDismiss: () -> Unit,
    onCropped: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(imageUri) {
        withContext(Dispatchers.IO) {
            runCatching { loadOrientedBitmap(context, imageUri) }
                .onSuccess { bmp ->
                    sourceBitmap = bmp
                    isLoading = false
                }
                .onFailure {
                    it.printStackTrace()
                    isLoading = false
                }
        }
    }

    if (isLoading) {
        Dialog(onDismissRequest = onDismiss) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Box(modifier = Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    } else {
        val bitmap = sourceBitmap
        if (bitmap != null) {
            ProfileActualCropDialog(sourceBitmap = bitmap, onDismiss = onDismiss, onCropped = onCropped)
        } else {
            LaunchedEffect(Unit) {
                Toast.makeText(context, "Failed to load image", Toast.LENGTH_SHORT).show()
                onDismiss()
            }
        }
    }
}

@Composable
private fun ProfileActualCropDialog(
    sourceBitmap: Bitmap,
    onDismiss: () -> Unit,
    onCropped: (Bitmap) -> Unit
) {
    val density = LocalDensity.current
    val imageAspectRatio = sourceBitmap.width.toFloat() / sourceBitmap.height

    var zoom by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Dialog(onDismissRequest = onDismiss) {
        BoxWithConstraints {
            val boxSize = minOf(280.dp, maxHeight * 0.45f)
            val boxSizePx = with(density) { boxSize.toPx() }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Crop Profile Picture",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(bottom = 16.dp)
                    )

                    Box(
                        modifier = Modifier
                            .size(boxSize)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black)
                            .clipToBounds()
                            .pointerInput(imageAspectRatio, boxSizePx) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    zoom = (zoom * gestureZoom).coerceIn(1f, 4f)

                                    val newDispWidthPx =
                                        if (imageAspectRatio > 1f) boxSizePx * imageAspectRatio * zoom
                                        else boxSizePx * zoom
                                    val newDispHeightPx =
                                        if (imageAspectRatio > 1f) boxSizePx * zoom
                                        else (boxSizePx / imageAspectRatio) * zoom
                                    val newMaxOffsetX = maxOf(0f, (newDispWidthPx - boxSizePx) / 2f)
                                    val newMaxOffsetY = maxOf(0f, (newDispHeightPx - boxSizePx) / 2f)

                                    offsetX = (offsetX + pan.x).coerceIn(-newMaxOffsetX, newMaxOffsetX)
                                    offsetY = (offsetY + pan.y).coerceIn(-newMaxOffsetY, newMaxOffsetY)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = sourceBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offsetX
                                    translationY = offsetY
                                }
                        )

                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val radius = size.minDimension / 2f
                            val path = Path().apply {
                                addRect(Rect(0f, 0f, size.width, size.height))
                                addOval(Rect(center = center, radius = radius))
                                fillType = PathFillType.EvenOdd
                            }
                            drawPath(path, color = Color.Black.copy(alpha = 0.6f))
                            drawCircle(
                                color = Color.White,
                                radius = radius,
                                center = center,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ZoomOut,
                            contentDescription = "Zoom Out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = zoom,
                            onValueChange = { newZoom ->
                                zoom = newZoom
                                val newDispWidthPx =
                                    if (imageAspectRatio > 1f) boxSizePx * imageAspectRatio * zoom
                                    else boxSizePx * zoom
                                val newDispHeightPx =
                                    if (imageAspectRatio > 1f) boxSizePx * zoom
                                    else (boxSizePx / imageAspectRatio) * zoom
                                val newMaxOffsetX = maxOf(0f, (newDispWidthPx - boxSizePx) / 2f)
                                val newMaxOffsetY = maxOf(0f, (newDispHeightPx - boxSizePx) / 2f)
                                offsetX = offsetX.coerceIn(-newMaxOffsetX, newMaxOffsetX)
                                offsetY = offsetY.coerceIn(-newMaxOffsetY, newMaxOffsetY)
                            },
                            valueRange = 1f..4f,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp)
                        )
                        Icon(
                            imageVector = Icons.Outlined.ZoomIn,
                            contentDescription = "Zoom In",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val targetSize = 500
                                val cropped = Bitmap.createBitmap(
                                    targetSize,
                                    targetSize,
                                    Bitmap.Config.ARGB_8888
                                )
                                val canvas = android.graphics.Canvas(cropped)
                                val matrix = android.graphics.Matrix()

                                val scaleFactor = targetSize.toFloat() / boxSizePx
                                val initialScale = maxOf(
                                    boxSizePx / sourceBitmap.width,
                                    boxSizePx / sourceBitmap.height
                                )
                                val totalScale = initialScale * zoom * scaleFactor

                                matrix.postScale(totalScale, totalScale)

                                val scaledW = sourceBitmap.width * totalScale
                                val scaledH = sourceBitmap.height * totalScale
                                val finalLeft = (targetSize - scaledW) / 2f + (offsetX * scaleFactor)
                                val finalTop = (targetSize - scaledH) / 2f + (offsetY * scaleFactor)
                                matrix.postTranslate(finalLeft, finalTop)

                                val paint = android.graphics.Paint().apply {
                                    isAntiAlias = true
                                    isFilterBitmap = true
                                }
                                canvas.drawBitmap(sourceBitmap, matrix, paint)

                                onCropped(cropped)
                            }
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileValidationTooltipIcon(invalidChars: List<Char>, defaultError: String) {
    var showTooltip by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val isArabic = context.resources.configuration.locales.get(0)?.language == "ar"

    val message = remember(invalidChars, defaultError, isArabic) {
        val distinctChars = invalidChars.distinct()
        if (distinctChars.isNotEmpty()) {
            val formatted = distinctChars.joinToString(", ") { "'$it'" }
            if (isArabic) {
                if (distinctChars.size == 1) {
                    "الرمز $formatted لا يمكن استخدامه هنا"
                } else {
                    "الرموز $formatted لا يمكن استخدامها هنا"
                }
            } else {
                if (distinctChars.size == 1) {
                    "Symbol $formatted cannot be used here"
                } else {
                    "Symbols $formatted cannot be used here"
                }
            }
        } else {
            defaultError
        }
    }

    LaunchedEffect(message) { showTooltip = true }

    LaunchedEffect(showTooltip, message) {
        if (showTooltip) {
            delay(3000L)
            showTooltip = false
        }
    }

    Box(modifier = Modifier.wrapContentSize()) {
        IconButton(onClick = { showTooltip = !showTooltip }, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        }

        if (showTooltip) {
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(x = 0, y = -110),
                onDismissRequest = { showTooltip = false }
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .widthIn(max = 240.dp)
                ) {
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
