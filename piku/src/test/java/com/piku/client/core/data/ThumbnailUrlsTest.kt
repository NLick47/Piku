package com.piku.client.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ThumbnailUrlsTest {

    @Test
    fun seamlessPixivMasterThumbIsDowngradedToSquare360() {
        assertEquals(
            "https://i.pximg.net/c/360x360_70/img-master/img/2026/10/06/03/18/15/7_p0_square1200.jpg",
            ThumbnailUrls.seamlessThumbUrl(
                "https://i.pximg.net/c/540x540_70/img-master/img/2026/10/06/03/18/15/7_p0_master1200.jpg",
            ),
        )
        assertEquals(
            "https://i.pximg.net/c/360x360_70/img-master/img/2026/10/06/03/18/15/7_p0_square1200.jpg",
            ThumbnailUrls.seamlessThumbUrl("https://i.pximg.net/img-master/img/2026/10/06/03/18/15/7_p0_master1200.jpg"),
        )
    }

    @Test
    fun seamlessPoipikuThumbStaysOnFeedTier() {
        assertEquals(
            "https://cdn.poipiku.com/user_img/a/1_360.jpg",
            ThumbnailUrls.seamlessThumbUrl("https://cdn.poipiku.com/user_img/a/1_640.jpg"),
        )
    }

    @Test
    fun seamlessCustomThumbUsesCustomSquareFile() {
        assertEquals(
            "https://i.pximg.net/c/360x360_70/custom-thumb/img/a/2_p0_custom1200.jpg",
            ThumbnailUrls.seamlessThumbUrl(
                "https://i.pximg.net/c/250x250_80_a2/custom-thumb/img/a/2_p0_custom1200.jpg",
            ),
        )
        assertEquals(
            "https://i.pximg.net/c/360x360_70/custom-thumb/img/a/2_p0_custom1200.jpg",
            ThumbnailUrls.seamlessThumbUrl("https://i.pximg.net/custom-thumb/img/a/2_p0_master1200.jpg"),
        )
    }

    @Test
    fun seamlessUnknownPixivShapeIsLeftUntouched() {
        val unknown = "https://i.pximg.net/c/540x540_70/img-master/img/a/3_p0.jpg"
        assertEquals(unknown, ThumbnailUrls.seamlessThumbUrl(unknown))
    }

    @Test
    fun proportionalThumbCapsPixivImageTo540() {
        assertEquals(
            "https://i.pximg.net/c/540x540_70/img-master/img/a/1_p0_master1200.jpg",
            ThumbnailUrls.proportionalThumbUrl("https://i.pximg.net/img-master/img/a/1_p0_master1200.jpg"),
        )
        assertEquals(
            "https://i.pximg.net/c/540x540_70/img-master/img/a/1_p0_master1200.jpg",
            ThumbnailUrls.proportionalThumbUrl(
                "https://i.pximg.net/c/250x250_80_a2/img-master/img/a/1_p0_square1200.jpg",
            ),
        )
        assertEquals(
            "https://i.pximg.net/c/540x540_70/custom-thumb/img/a/2_p0_custom1200.jpg",
            ThumbnailUrls.proportionalThumbUrl("https://i.pximg.net/custom-thumb/img/a/2_p0_master1200.jpg"),
        )
    }

}
