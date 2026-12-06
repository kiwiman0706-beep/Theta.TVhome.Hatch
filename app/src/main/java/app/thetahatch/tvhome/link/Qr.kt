package app.thetahatch.tvhome.link

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** QR コードの絵。 */
object Qr {
    fun bitmap(text: String, size: Int = 480): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
        val px = IntArray(size * size) { i -> if (m[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.RGB_565)
    }

    /**
     * 画面になじむ QR：点を丸く、角の目印（ファインダー）を角丸に。色はテーマから。
     * light が透明（0）なら地を塗らない（明暗が反転した QR になる。読めないカメラもある）。
     */
    fun styled(text: String, px: Int, dark: Int, light: Int, margin: Int = 1): Bitmap {
        val m = Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix
        val n = m.width
        val cell = px.toFloat() / (n + margin * 2)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (light != 0) { paint.color = light; c.drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), cell * 1.5f, cell * 1.5f, paint) }
        paint.color = dark
        fun finder(x: Int, y: Int) = x < 7 && y < 7 || x >= n - 7 && y < 7 || x < 7 && y >= n - 7
        for (y in 0 until n) for (x in 0 until n) {
            if (m[x, y].toInt() != 1 || finder(x, y)) continue
            c.drawCircle((x + margin + 0.5f) * cell, (y + margin + 0.5f) * cell, cell * 0.43f, paint)
        }
        // 角の目印：外の角丸の枠と、中の角丸の四角
        for ((fx, fy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
            val l = (fx + margin) * cell
            val t = (fy + margin) * cell
            paint.style = Paint.Style.STROKE; paint.strokeWidth = cell
            c.drawRoundRect(RectF(l + cell / 2, t + cell / 2, l + 6.5f * cell, t + 6.5f * cell), cell * 1.8f, cell * 1.8f, paint)
            paint.style = Paint.Style.FILL
            c.drawRoundRect(RectF(l + 2 * cell, t + 2 * cell, l + 5 * cell, t + 5 * cell), cell, cell, paint)
        }
        return bmp
    }
}
