package com.growtharchive.design

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PetOption(val id: String, val label: String, val assetPath: String, val themeId: String)

val petOptions = listOf(
    PetOption("cat", "奶油小猫", "assets/pets/cat_00.png", "cream"),
    PetOption("penguin", "黑白企鹅", "assets/pets/penguin_00.png", "mono"),
    PetOption("fish", "蓝色小鱼", "assets/pets/fish_00.png", "blue"),
    PetOption("chick", "紫色小鸡", "assets/pets/chick_00.png", "lavender"),
    PetOption("rabbit", "粉色兔子", "assets/pets/rabbit_00.png", "rose")
)

@Composable
fun PetAvatar(
    avatarPath: String?,
    fallbackName: String = "A",
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val t = LocalTheme.current
    val ctx = LocalContext.current
    val assetRelPath = remember(avatarPath) {
        when {
            avatarPath.isNullOrBlank() -> null
            avatarPath.startsWith("assets/") -> avatarPath.removePrefix("assets/")
            avatarPath.startsWith("pets/") -> avatarPath
            else -> null
        }
    }
    val bitmap = remember(assetRelPath) {
        assetRelPath?.let { rel ->
            runCatching {
                ctx.assets.open(rel).use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
    }

    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(t.soft)
            .border(1.dp, t.line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap,
                contentDescription = fallbackName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            avatarPath?.startsWith("emoji:") == true -> Text(
                avatarPath.removePrefix("emoji:"),
                fontSize = (size.value * 0.5f).sp
            )
            else -> Icon(
                Icons.Outlined.AutoAwesome,
                contentDescription = fallbackName,
                tint = t.emphasis,
                modifier = Modifier.size(size * 0.52f)
            )
        }
    }
}
