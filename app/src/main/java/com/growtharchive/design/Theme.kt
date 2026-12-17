package com.growtharchive.design
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp

val ArchivePageMargin = 18.dp
data class ThemeSpec(val id:String,val name:String,val desc:String,val bg:Color,val paper:Color,val ink:Color,val muted:Color,val accent:Color,val emphasis:Color,val soft:Color,val line:Color,val sub:Color,val chart:List<Color>)
val themes = listOf(
    ThemeSpec("cream","奶油米杏","暖白纸面 · 杏茶色",Color(0xFFF7F2E9),Color(0xFFFFFDF9),Color(0xFF342C25),Color(0xFF797067),Color(0xFF93623E),Color(0xFF6E462B),Color(0xFFEEE0CC),Color(0xFFE7DDD0),Color(0xFF75685C),listOf(Color(0xFF946039),Color(0xFFC08E64),Color(0xFF5B788E),Color(0xFFA76C82),Color(0xFF877751),Color(0xFF747C80))),
    ThemeSpec("blue","雾霾蓝灰","冷白底色 · 灰蓝强调",Color(0xFFF0F4F7),Color(0xFFFCFDFF),Color(0xFF25313E),Color(0xFF667684),Color(0xFF4E6E91),Color(0xFF344F70),Color(0xFFDCE7F1),Color(0xFFDBE3EA),Color(0xFF586B7D),listOf(Color(0xFF466B91),Color(0xFFA8835D),Color(0xFF7C719E),Color(0xFFB06B78),Color(0xFF618B88),Color(0xFF78858F))),
    ThemeSpec("rose","豆沙玫瑰","柔白 · 灰粉与豆沙",Color(0xFFFAF3F2),Color(0xFFFFFDFD),Color(0xFF372B30),Color(0xFF827078),Color(0xFFA15B70),Color(0xFF804457),Color(0xFFF2DFE5),Color(0xFFECDEE1),Color(0xFF79636C),listOf(Color(0xFFA15B70),Color(0xFFB58B62),Color(0xFF6E82A5),Color(0xFF8B6FA2),Color(0xFF778B75),Color(0xFF8C7D84))),
    ThemeSpec("lavender","淡紫雾调","雾紫白 · 灰紫强调",Color(0xFFF5F2F8),Color(0xFFFEFCFF),Color(0xFF302C3C),Color(0xFF756B83),Color(0xFF78649A),Color(0xFF5B4B7B),Color(0xFFE9E1F2),Color(0xFFE5DFED),Color(0xFF6E627D),listOf(Color(0xFF7661A0),Color(0xFFAF8265),Color(0xFF5E83A4),Color(0xFFB27397),Color(0xFF7E886A),Color(0xFF86808D))),
    ThemeSpec("mono","极简黑白","纯白 · 墨黑 · 灰阶",Color(0xFFF4F4F4),Color(0xFFFFFFFF),Color(0xFF1B1B1B),Color(0xFF6B6B6B),Color(0xFF292929),Color(0xFF141414),Color(0xFFE8E8E8),Color(0xFFDEDEDE),Color(0xFF555555),listOf(Color(0xFF4E79A7),Color(0xFFF28E2B),Color(0xFFE15759),Color(0xFF76B7B2),Color(0xFF59A14F),Color(0xFF9C755F))),
    ThemeSpec("sage","原版青绿","原始自然主题",Color(0xFFF7F8F4),Color(0xFFFFFFFF),Color(0xFF202C26),Color(0xFF879087),Color(0xFF427C59),Color(0xFF24583E),Color(0xFFE6EFE4),Color(0xFFE8EBE4),Color(0xFF68786C),listOf(Color(0xFF478768),Color(0xFFAD8558),Color(0xFF718EB8),Color(0xFFB17E9B),Color(0xFF859A57),Color(0xFF87999D))),
    ThemeSpec("dark","深夜炭灰","炭灰夜色",Color(0xFF17191C),Color(0xFF23262B),Color(0xFFF1F2F4),Color(0xFFA4A8B0),Color(0xFFB8C2D4),Color(0xFFF1F3F7),Color(0xFF343942),Color(0xFF383C44),Color(0xFFB9BEC7),listOf(Color(0xFF478768),Color(0xFFAD8558),Color(0xFF718EB8),Color(0xFFB17E9B),Color(0xFF859A57),Color(0xFF87999D))),
 )
private val SystemDensity = compositionLocalOf<Density?> { null }

val LocalTheme = staticCompositionLocalOf { themes.first() }
@Composable fun ArchiveTheme(id:String,fontPercent:Int=100,content:@Composable ()->Unit) {
    val t=themes.firstOrNull { it.id==id } ?: themes.first()
    val scheme=if(id=="dark") darkColorScheme(primary=t.accent,onPrimary=t.bg,background=t.bg,onBackground=t.ink,surface=t.paper,onSurface=t.ink,surfaceVariant=t.soft,onSurfaceVariant=t.sub,outline=t.line,secondaryContainer=t.soft,onSecondaryContainer=t.ink) else lightColorScheme(primary=t.accent,onPrimary=Color.White,background=t.bg,onBackground=t.ink,surface=t.paper,onSurface=t.ink,surfaceVariant=t.soft,onSurfaceVariant=t.sub,outline=t.line,secondaryContainer=t.soft,onSecondaryContainer=t.emphasis)
    CompositionLocalProvider(LocalTheme provides t) {
        ArchiveFontScale(fontPercent) {
            MaterialTheme(colorScheme=scheme, typography=Typography(bodyLarge=TextStyle(fontSize=15.sp,lineHeight=23.sp),bodyMedium=TextStyle(fontSize=14.sp,lineHeight=21.sp),titleLarge=TextStyle(fontSize=26.sp,fontWeight=FontWeight.Bold),titleMedium=TextStyle(fontSize=16.sp,fontWeight=FontWeight.SemiBold),labelMedium=TextStyle(fontSize=12.sp)),content=content)
        }
    }
}

@Composable
fun ArchiveFontScale(fontPercent: Int, content: @Composable () -> Unit) {
    val system = SystemDensity.current ?: LocalDensity.current
    val factor = fontPercent / 100f
    val scaled = remember(system, factor) {
        object : Density by system {
            override val fontScale = system.fontScale * factor
            override fun TextUnit.toDp(): Dp = with(system) { this@toDp.toDp() } * factor
            override fun Dp.toSp(): TextUnit = with(system) { (this@toSp / factor).toSp() }
            override fun TextUnit.toPx(): Float = toDp().toPx()
            override fun TextUnit.roundToPx(): Int = toDp().roundToPx()
        }
    }
    CompositionLocalProvider(SystemDensity provides system, LocalDensity provides scaled, content = content)
}
