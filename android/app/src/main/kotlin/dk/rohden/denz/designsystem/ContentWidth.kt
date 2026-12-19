package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

fun Modifier.cappedContentWidth(): Modifier = widthIn(max = 600.dp).fillMaxWidth()
