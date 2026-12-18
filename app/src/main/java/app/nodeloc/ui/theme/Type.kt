@file:OptIn(ExperimentalTextApi::class)

package app.nodeloc.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.nodeloc.R

private val Montserrat = FontFamily(
    Font(R.font.montserrat, FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.montserrat, FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.montserrat, FontWeight.SemiBold,
        variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.montserrat, FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

val NodelocTypography = Typography().withFontFamily(Montserrat)

/** 保持标题、摘要和辅助信息的层次，给中文正文留足行距。 */
private fun Typography.withFontFamily(f: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = f),
    displayMedium = displayMedium.copy(fontFamily = f),
    displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f),
    headlineMedium = headlineMedium.copy(fontFamily = f),
    headlineSmall = headlineSmall.copy(fontFamily = f, fontSize = 23.sp, lineHeight = 29.sp),
    titleLarge = titleLarge.copy(fontFamily = f, fontSize = 19.sp, lineHeight = 25.sp),
    titleMedium = titleMedium.copy(fontFamily = f, fontSize = 16.sp, lineHeight = 24.sp),
    titleSmall = titleSmall.copy(fontFamily = f, fontSize = 14.sp, lineHeight = 21.sp),
    bodyLarge = bodyLarge.copy(fontFamily = f, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = bodyMedium.copy(fontFamily = f, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = bodySmall.copy(fontFamily = f, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = labelLarge.copy(fontFamily = f, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = labelMedium.copy(fontFamily = f, fontSize = 12.sp, lineHeight = 17.sp),
    labelSmall = labelSmall.copy(fontFamily = f, fontSize = 11.sp, lineHeight = 16.sp),
)
