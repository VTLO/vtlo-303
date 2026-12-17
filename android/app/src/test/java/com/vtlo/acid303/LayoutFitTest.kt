package com.vtlo.acid303

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import com.vtlo.core.ui.PagerLayout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Every page of the studio lays out in landscape on the usual shapes (a 20:9 phone, 16:9, a small phone) and keeps enough
 * room for its content. The pages are also drawn to build/layout/ for a look.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutFitTest {
    private fun pager(v: View): PagerLayout? = if (v is PagerLayout) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { pager(g.getChildAt(it)) } }

    private fun check(w: Int, h: Int, tag: String) {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val a = ctl.get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val pager = pager(root)!!
        val dir = File("build/layout").apply { mkdirs() }
        val bad = ArrayList<String>()
        for (p in 0 until pager.childCount) {
            pager.setPage(p, animate = false)
            root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            // The pages scale their content to fit, so what matters is that the chrome leaves them room to read.
            if (pager.height < h * 0.4) bad.add("page $p: only ${pager.height} of $h px left")
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(dir, "$tag-page$p.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        ctl.destroy()
        assertTrue("pages too short at $tag: $bad", bad.isEmpty())
    }

    @Test(timeout = 240000) @Config(sdk = [36], qualifiers = "w891dp-h411dp-land") fun twentyByNine() = check(891, 411, "20x9")
    @Test(timeout = 240000) @Config(sdk = [36], qualifiers = "w731dp-h411dp-land") fun sixteenByNine() = check(731, 411, "16x9")
    @Test(timeout = 240000) @Config(sdk = [36], qualifiers = "w640dp-h360dp-land") fun smallPhone() = check(640, 360, "small")
}
