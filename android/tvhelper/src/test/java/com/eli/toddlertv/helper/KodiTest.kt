package com.eli.toddlertv.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class KodiTest {
    @Test
    fun answersAreReadWholeAndOneAtATime() {
        // Kodi sends news and answers back to back, with no line breaks between them.
        val news = """{"jsonrpc":"2.0","method":"Player.OnPlay","params":{"data":{"item":{"title":"A } { \"b\""}}}}"""
        val answer = """{"id":3,"jsonrpc":"2.0","result":{"speed":1}}"""
        val input = ByteArrayInputStream(("  $news$answer").toByteArray())
        assertEquals(news, Kodi.readObject(input))
        assertEquals(answer, Kodi.readObject(input))
    }

    @Test
    fun plexPicturesAreAskedForSmall() {
        val image = "image://https%3a%2f%2fhost.plex.direct%3a20435%2fphoto%2f%3a%2ftranscode%3fwidth%3d1920%26height%3d1920" +
            "%26minSize%3d1%26url%3d%2flibrary%2fmetadata%2f1%2fthumb%2f17%26X-Plex-Token%3dabc/"
        assertEquals(
            "https://host.plex.direct:20435/photo/:/transcode?width=480&height=720&minSize=1&url=/library/metadata/1/thumb/17&X-Plex-Token=abc",
            Kodi.imageAddress(image)
        )
        assertNull(Kodi.imageAddress("image://DefaultMovies.png/"))
        assertNull(Kodi.imageAddress("https://example.com/a.jpg"))
    }
}
