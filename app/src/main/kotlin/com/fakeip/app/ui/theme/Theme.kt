package com.fakeip.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF05090F)
    val Bg2 = Color(0xFF0A1424)
    val Card = Color(0xFF0C1524)
    val CardHi = Color(0xFF122036)
    val Line = Color(0xFF1D2C44)
    val Text = Color(0xFFEAF2FB)
    val Muted = Color(0xFF8498B2)
    val Dim = Color(0xFF566A84)
    val Green = Color(0xFF3DF5A6)
    val GreenDeep = Color(0xFF0A3527)
    val Blue = Color(0xFF58A6FF)
    val Amber = Color(0xFFFFC857)
    val Red = Color(0xFFFF6B7A)
    val Violet = Color(0xFFA78BFA)
}

private val FakeIpColors = darkColorScheme(
    primary = Palette.Green,
    onPrimary = Color(0xFF03150D),
    primaryContainer = Palette.GreenDeep,
    onPrimaryContainer = Palette.Green,
    secondary = Palette.Blue,
    onSecondary = Color(0xFF04101F),
    tertiary = Palette.Violet,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Card,
    onSurface = Palette.Text,
    surfaceVariant = Palette.CardHi,
    onSurfaceVariant = Palette.Muted,
    outline = Palette.Line,
    outlineVariant = Palette.Line,
    error = Palette.Red,
    onError = Color(0xFF230409),
)

@Composable
fun FakeIpTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FakeIpColors,
        content = content,
    )
}
