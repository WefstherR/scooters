package cl.recibos.app.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/** Código QR generado en el teléfono, sin internet. Se dibuja como vector: nítido a cualquier tamaño. */
class QrCode private constructor(private val size: Int, private val path: Path) {

    /** Dibuja el QR en un cuadrado de [side] con su margen blanco obligatorio incluido. */
    fun draw(canvas: Canvas, left: Float, top: Float, side: Float, color: Int) {
        val module = side / (size + 2 * QUIET_ZONE)
        canvas.save()
        canvas.translate(left, top)
        canvas.drawRect(0f, 0f, side, side, Paint().apply { this.color = Color.WHITE })
        canvas.scale(module, module)
        canvas.translate(QUIET_ZONE.toFloat(), QUIET_ZONE.toFloat())
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        canvas.restore()
    }

    companion object {
        private const val QUIET_ZONE = 4

        fun of(text: String): QrCode {
            val matrix = Encoder.encode(text, ErrorCorrectionLevel.M).matrix
            val path = Path()
            for (y in 0 until matrix.height) {
                var x = 0
                while (x < matrix.width) {
                    val start = x
                    while (x < matrix.width && matrix.get(x, y).toInt() == 1) x++
                    if (x > start) path.addRect(start.toFloat(), y.toFloat(), x.toFloat(), y + 1f, Path.Direction.CW)
                    x++
                }
            }
            return QrCode(matrix.width, path)
        }
    }
}
