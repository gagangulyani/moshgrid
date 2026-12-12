package com.bitchat.android.ui.mosh

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bitchat.android.mosh.ProfilePhotoBook
import com.bitchat.android.mosh.ProfilePhotos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * My avatar with a camera badge. Tapping it picks a photo (Android's photo picker: no storage
 * permission, only the one photo chosen is shared with MoshGrid) or removes the current one.
 */
@Composable
fun MyPhotoAvatar(name: String, size: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos by ProfilePhotos.images.collectAsState()
    val hasPhoto = photos.containsKey(ProfilePhotoBook.ME)
    var menu by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    photos[ProfilePhotoBook.ME]?.let { if (open) ProfilePhotoView(name.ifBlank { "Your photo" }, it) { open = false } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { ProfilePhotos.setMine(context, uri) }
            Toast.makeText(context, if (ok) "Photo set. Friends get it next time they're in reach." else "Couldn't use that photo. Try another.",
                Toast.LENGTH_SHORT).show()
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val cs = MaterialTheme.colorScheme
    Box {
        Box(Modifier.clip(CircleShape)
            .clickable(role = Role.Button) { if (hasPhoto) menu = true else pick() }
            .semantics { contentDescription = if (hasPhoto) "See, change or remove your photo" else "Add a photo" }) {
            MoshAvatar(name.ifBlank { "?" }, ProfilePhotoBook.ME, size)
        }
        Box(Modifier.align(Alignment.BottomEnd).offset(x = 2.dp, y = 2.dp).size(size * 0.36f).clip(CircleShape)
            .background(cs.primary).border(2.dp, cs.surface, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.padding(3.dp))
        }
        MoshMenu(menu, { menu = false }, listOf(
            MenuEntry("See photo", Icons.Outlined.Visibility) { open = true },
            MenuEntry("Choose a new photo", Icons.Outlined.PhotoCamera) { pick() },
            MenuEntry("Remove photo", Icons.Outlined.Delete, danger = true) { ProfilePhotos.removeMine() },
        ))
    }
}

/** A profile photo, big, on black, with the name. Back, the arrow or a tap outside the photo closes it. */
@Composable
internal fun ProfilePhotoView(name: String, photo: androidx.compose.ui.graphics.ImageBitmap, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = null, indication = null, onClickLabel = "Close", onClick = onClose)) {
            Image(photo, contentDescription = "$name's photo".takeIf { name != "Your photo" } ?: name, contentScale = ContentScale.Fit,
                modifier = Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(1f).pointerInput(Unit) { detectTapGestures { } })
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
