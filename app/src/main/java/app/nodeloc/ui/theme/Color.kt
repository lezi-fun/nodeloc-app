package app.nodeloc.ui.theme

import androidx.compose.ui.graphics.Color

// 品牌绿与浅暖灰底色
val ALight = NodelocColors(
    primary = Color(0xFF00815A), onPrimary = Color.White,
    background = Color(0xFFF3F4F2), onBackground = Color(0xFF1C2522),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1C2522),
    surfaceVariant = Color(0xFFF8F8F8), onSurfaceVariant = Color(0xFF5D6663),
    outlineVariant = Color(0xFFDFE4E0),
    secondaryContainer = Color(0xFFE2F3EC), onSecondaryContainer = Color(0xFF007A52),
    headerBg = Color(0xFFFFFFFF), hot = Color(0xFFC5221F), adminBadge = Color(0xFFB8860B)
)

// 深色下区分页面底色、内容卡片和输入框
val BDark = NodelocColors(
    primary = Color(0xFF118A53), onPrimary = Color.White,
    background = Color(0xFF111615), onBackground = Color(0xFFE2EAE7),
    surface = Color(0xFF1B2321), onSurface = Color(0xFFE2EAE7),
    surfaceVariant = Color(0xFF283330), onSurfaceVariant = Color(0xFFA9BBB4),
    outlineVariant = Color(0xFF35433D),
    secondaryContainer = Color(0xFF153D30), onSecondaryContainer = Color(0xFF83E6BB),
    headerBg = Color(0xFF161E1C), hot = Color(0xFFE45735), adminBadge = Color(0xFFF5BF03)
)
