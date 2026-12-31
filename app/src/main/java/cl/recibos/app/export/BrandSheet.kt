package cl.recibos.app.export

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import androidx.core.content.res.ResourcesCompat
import cl.recibos.app.R
import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.util.WebAddress

/**
 * Hoja de marca con la web y su QR, inspirada en veltri.cl: fondo claro, titulares en dos tonos,
 * tarjeta blanca redondeada y botón lima. Va como última hoja del PDF y como franja al final del PNG.
 */
class BrandSheet(
    private val headline: Typeface = Typeface.create("sans-serif", Typeface.BOLD),
    private val body: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL),
) {
    /** Hoja A5 completa. */
    fun drawPage(canvas: Canvas, branding: Branding) {
        canvas.drawColor(PAPER)
        val margin = ReceiptRenderer.MARGIN
        val width = ReceiptRenderer.CONTENT_WIDTH
        var y = margin

        wordmark(branding.name, 20f, width)?.let { it.drawAt(canvas, margin, y); y += it.height + 26f }
        title(branding, width, maxSize = 30f, maxHeight = 150f)?.let { it.drawAt(canvas, margin, y); y += it.height + 26f }

        // Tarjeta con el QR: ocupa el resto de la hoja.
        val card = RectF(margin, y, margin + width, ReceiptRenderer.PAGE_HEIGHT - margin)
        canvas.drawRoundRect(card, 22f, 22f, fill(Color.WHITE))
        val hint = text(HINT, body, 9.5f, QUIET, width - 48f, center = true)
        val pillHeight = 34f
        val padding = 20f
        val qrSide = minOf(card.height() - padding * 2 - pillHeight - 12f - hint.height - 12f, 230f)
        val contentHeight = qrSide + 12f + pillHeight + 12f + hint.height
        var top = card.top + (card.height() - contentHeight) / 2f
        qr(branding)?.draw(canvas, card.centerX() - qrSide / 2f, top, qrSide, INK)
        top += qrSide + 12f
        pill(canvas, branding.website, card.centerX(), top, pillHeight, maxWidth = width - 40f, maxText = 14f)
        top += pillHeight + 12f
        hint.drawAt(canvas, card.left + 24f, top)
    }

    /** Franja compacta de ancho completo para el final del PNG. */
    fun band(branding: Branding): ReceiptRenderer.Block {
        val margin = ReceiptRenderer.MARGIN
        val card = 116f
        val textWidth = ReceiptRenderer.CONTENT_WIDTH - card - 20f
        val mark = wordmark(branding.name, 13f, textWidth)
        val title = title(branding, textWidth, maxSize = 17f, maxHeight = 84f)
        val pillHeight = 24f
        val textHeight = (mark?.let { it.height + 8f } ?: 0f) + (title?.let { it.height + 10f } ?: 0f) + pillHeight
        val inner = maxOf(card, textHeight)
        return ReceiptRenderer.Block(inner + 2 * BAND_PADDING) {
            drawRect(0f, 0f, ReceiptRenderer.PAGE_WIDTH, inner + 2 * BAND_PADDING + 1f, fill(PAPER))
            var y = BAND_PADDING + (inner - textHeight) / 2f
            mark?.let { it.drawAt(this, margin, y); y += it.height + 8f }
            title?.let { it.drawAt(this, margin, y); y += it.height + 10f }
            pill(this, branding.website, null, y, pillHeight, maxWidth = textWidth, maxText = 10.5f)
            val left = ReceiptRenderer.PAGE_WIDTH - margin - card
            val top = BAND_PADDING + (inner - card) / 2f
            drawRoundRect(RectF(left, top, left + card, top + card), 14f, 14f, fill(Color.WHITE))
            qr(branding)?.draw(this, left + 4f, top + 4f, card - 8f, INK)
        }
    }

    // ---------------------------------------------------------------- Piezas

    private fun qr(branding: Branding): QrCode? = branding.url?.let(QrCode::of)

    /** Nombre de la marca con el punto final en verde, como en la web. */
    private fun wordmark(name: String, size: Float, width: Float): StaticLayout? {
        val clean = name.trim().trimEnd('.')
        if (clean.isEmpty()) return null
        val styled = SpannableStringBuilder(clean).append(".")
        styled.setSpan(ForegroundColorSpan(OLIVE), clean.length, clean.length + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text(styled, headline, size, INK, width)
    }

    /** Titular en dos tonos: llamado en negro y frase en gris. Se achica hasta caber en [maxHeight]. */
    private fun title(branding: Branding, width: Float, maxSize: Float, maxHeight: Float): StaticLayout? {
        val cta = branding.callToAction.trim()
        val tagline = branding.tagline.trim()
        if (cta.isEmpty() && tagline.isEmpty()) return null
        val styled = SpannableStringBuilder(cta)
        if (cta.isNotEmpty() && tagline.isNotEmpty()) styled.append(" ")
        val start = styled.length
        styled.append(tagline)
        styled.setSpan(ForegroundColorSpan(QUIET), start, styled.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        var size = maxSize
        var layout = text(styled, headline, size, INK, width)
        while (layout.height > maxHeight && size > maxSize * 0.4f) {
            size *= 0.94f
            layout = text(styled, headline, size, INK, width)
        }
        return layout
    }

    /** Botón lima con la web. [centerX] null = alineado al margen izquierdo. */
    private fun pill(canvas: Canvas, website: String, centerX: Float?, top: Float, height: Float, maxWidth: Float, maxText: Float) {
        val paint = paint(body, maxText, INK)
        val label = WebAddress.display(website)
        val padding = height * 0.55f
        val room = maxWidth - padding * 2
        while (paint.measureText(label) > room && paint.textSize > maxText * 0.65f) paint.textSize *= 0.95f
        // Una dirección muy larga se recorta solo a la vista: el QR lleva la dirección completa.
        var shown = label
        while (paint.measureText(shown) > room && shown.length > 2) shown = shown.dropLast(2) + "…"
        val pillWidth = paint.measureText(shown) + padding * 2
        val left = centerX?.let { it - pillWidth / 2f } ?: ReceiptRenderer.MARGIN
        canvas.drawRoundRect(RectF(left, top, left + pillWidth, top + height), height / 2f, height / 2f, fill(LIME))
        val fm = paint.fontMetrics
        canvas.drawText(shown, left + padding, top + height / 2f - (fm.ascent + fm.descent) / 2f, paint)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun paint(face: Typeface, size: Float, color: Int) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = face
            textSize = size
            this.color = color
            if (face === headline) letterSpacing = -0.045f
        }

    private fun text(value: CharSequence, face: Typeface, size: Float, color: Int, width: Float, center: Boolean = false): StaticLayout =
        StaticLayout.Builder.obtain(value, 0, value.length, paint(face, size, color), width.toInt())
            .setAlignment(if (center) android.text.Layout.Alignment.ALIGN_CENTER else android.text.Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setLineSpacing(0f, if (face === headline) 0.95f else 1.15f)
            .build()

    private fun StaticLayout.drawAt(canvas: Canvas, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        draw(canvas)
        canvas.restore()
    }

    companion object {
        private const val HINT = "Escanea el código con la cámara de tu teléfono"
        private const val BAND_PADDING = 26f
        private const val INK = 0xFF10140F.toInt()
        private const val PAPER = 0xFFEEF0EB.toInt()
        private const val QUIET = 0xFF525A4D.toInt()
        private const val OLIVE = 0xFF4F7500.toInt()
        private const val LIME = 0xFFA3FF00.toInt()

        /** Con las tipografías de la marca (Manrope e Inter, incluidas en la app). */
        fun create(context: Context): BrandSheet {
            val headline = runCatching { ResourcesCompat.getFont(context, R.font.manrope_extrabold) }.getOrNull()
            val body = runCatching { ResourcesCompat.getFont(context, R.font.inter_semibold) }.getOrNull()
            return if (headline != null && body != null) BrandSheet(headline, body) else BrandSheet()
        }
    }
}
