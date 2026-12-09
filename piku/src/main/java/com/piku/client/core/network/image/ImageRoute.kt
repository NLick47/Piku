package com.piku.client.core.network.image

enum class ImageRoute(val label: String) {
    DIRECT("直连"),
    RELAY("中转"),
    NATIVE("原生带点 SNI"),
}
