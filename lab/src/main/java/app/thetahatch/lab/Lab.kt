package app.thetahatch.lab

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.thetahatch.tvhome.video.FrameProvider
import kotlin.concurrent.thread

/** mpv でコマを取る試験。--es base http://127.0.0.1:8765/ --es n a.wmv,b.flv。main には入れない。 */
class LabActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val grid = GridLayout(this).apply { columnCount = 4; setBackgroundColor(Color.DKGRAY) }
        setContentView(grid)
        val base = intent.getStringExtra("base")!!
        thread {
            for (n in intent.getStringExtra("n")!!.split(",")) {
                val t = System.currentTimeMillis()
                val j = FrameProvider.grab(this, base + n)
                val ms = System.currentTimeMillis() - t
                Log.i("LAB", "$n ${j?.size} bytes ${ms}ms")
                runOnUiThread {
                    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(8, 8, 8, 8) }
                    box.addView(ImageView(this).apply { setBackgroundColor(Color.RED); j?.let { setImageBitmap(BitmapFactory.decodeByteArray(it, 0, it.size)) } }, LinearLayout.LayoutParams(290, 163))
                    box.addView(TextView(this).apply { text = "$n ${ms}ms"; setTextColor(Color.WHITE) })
                    grid.addView(box)
                }
            }
            Log.i("LAB", "DONE")
        }
    }
}
