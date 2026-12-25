package app.thetahatch.tvhome

import android.app.Application
import app.thetahatch.tvhome.nas.NasCache
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** 覚えた絵：作れた・作れなかった・0.16.0 の「作れなかった」の印。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NasCacheTest {
    @Test fun thumbs() {
        val ctx = RuntimeEnvironment.getApplication()
        val dir = File(ctx.cacheDir, "nas-thumbs")
        val c = NasCache(ctx)
        assertEquals(null, c.thumb("a"))
        c.putThumb("a", byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), c.thumb("a"))

        c.putNoThumb("b")
        assertEquals(0, c.thumb("b")?.size) // 作れなかった：しばらく試さない
        val f = dir.listFiles()!!.single { it.length() == 1L }
        f.setLastModified(System.currentTimeMillis() - 4 * 86_400_000L)
        assertEquals(null, c.thumb("b")) // 3 日たったら、また試す

        f.writeBytes(ByteArray(0))
        assertEquals(null, c.thumb("b")) // 0.16.0 の印（0 バイト）は、すぐ試し直す
    }
}
