package com.dawgit.app

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Small modifier helpers used by the drawing screen.
fun Modifier.androidxSize(d: Dp): Modifier = this.size(d)

/** white ring marking the selected palette colour */
fun Modifier.androidxBorder(): Modifier = this.border(3.dp, Color.White, CircleShape)
