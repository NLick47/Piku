package com.piku.client.core.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import coil3.ImageLoader

val LocalHdImageLoader = staticCompositionLocalOf<ImageLoader> { error("LocalHdImageLoader not provided") }
