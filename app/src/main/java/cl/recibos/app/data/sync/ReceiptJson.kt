package cl.recibos.app.data.sync

import cl.recibos.app.data.local.toLocalDateTime
import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.PaymentStatus
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptAccent
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Convierte comprobantes para Google Sheets: una fila legible y un respaldo completo. */
object ReceiptJson {
    private val minute: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    /** Fila visible de la hoja «Comprobantes». */
    fun row(receipt: Receipt): JSONObject {
        fun paid(method: PaymentMethod) = receipt.resolvedPayments.filter { it.method == method }.sumOf { it.amount }
        val totals = receipt.totals
        return JSONObject()
            .put("numero", receipt.number)
            .put("fecha", receipt.dateTime.format(minute))
            .put("estado", receipt.status.label)
            .put("cliente", receipt.client.name)
            .put("rut", receipt.client.rut)
            .put("telefono", receipt.client.phone)
            .put("correo", receipt.client.email)
            .put("productos", receipt.items.joinToString("; ") { if (it.quantity == 1) it.name else "${it.quantity} × ${it.name}" })
            .put("sku", receipt.items.map { it.sku }.filter { it.isNotBlank() }.joinToString("; "))
            .put("unidades", receipt.items.sumOf { it.quantity })
            .put("subtotal", totals.subtotal)
            .put("descuento", totals.discount)
            .put("total", totals.total)
            .put("formaPago", receipt.paymentSummary)
            .put("efectivo", paid(PaymentMethod.CASH))
            .put("transferencia", paid(PaymentMethod.TRANSFER))
            .put("link", paid(PaymentMethod.PAYMENT_LINK))
            .put("operacion", receipt.payments.map { it.reference }.filter { it.isNotBlank() }.joinToString("; "))
            .put("actualizado", receipt.updatedAt.toLocalDateTime().format(minute))
    }

    /** Copia completa, salvo el logo (es una imagen guardada en el teléfono). */
    fun backup(receipt: Receipt): JSONObject = JSONObject()
        .put("v", 1)
        .put("number", receipt.number)
        .put("dateTime", receipt.dateTime.toString())
        .put("status", receipt.status.name)
        .put("discount", receipt.discount)
        .put("createdAt", receipt.createdAt)
        .put("updatedAt", receipt.updatedAt)
        .put("issuedAt", receipt.issuedAt)
        .put("statusChangedAt", receipt.statusChangedAt)
        .put(
            "client",
            with(receipt.client) { JSONObject().put("name", name).put("phone", phone).put("email", email).put("rut", rut) },
        )
        .put(
            "items",
            JSONArray(
                receipt.items.map {
                    JSONObject().put("name", it.name).put("description", it.description).put("sku", it.sku)
                        .put("quantity", it.quantity).put("unitPrice", it.unitPrice)
                },
            ),
        )
        .put(
            "payments",
            JSONArray(
                receipt.resolvedPayments.map {
                    JSONObject().put("method", it.method.name).put("amount", it.amount).put("reference", it.reference)
                },
            ),
        )
        .put(
            "seller",
            with(receipt.seller) {
                JSONObject().put("name", name).put("phone", phone).put("email", email).put("thanks", thanksMessage)
                    .put("accent", accent.name).put("brandName", branding.name).put("brandTagline", branding.tagline)
                    .put("brandWebsite", branding.website).put("brandCta", branding.callToAction)
            },
        )

    fun restore(json: JSONObject): Receipt {
        val client = json.getJSONObject("client")
        val seller = json.getJSONObject("seller")
        return Receipt(
            number = json.getInt("number"),
            isDraft = false,
            dateTime = LocalDateTime.parse(json.getString("dateTime")),
            status = PaymentStatus.valueOf(json.getString("status")),
            client = ClientInfo(
                client.getString("name"), client.getString("phone"), client.getString("email"), client.getString("rut"),
            ),
            items = json.getJSONArray("items").objects().map {
                ReceiptItem(
                    it.getString("name"), it.getString("description"), it.getInt("quantity"), it.getLong("unitPrice"), it.getString("sku"),
                )
            },
            discount = json.getLong("discount"),
            payments = json.getJSONArray("payments").objects().map {
                PaymentPart(PaymentMethod.valueOf(it.getString("method")), it.getLong("amount"), it.getString("reference"))
            },
            seller = SellerSnapshot(
                name = seller.getString("name"),
                phone = seller.getString("phone"),
                email = seller.getString("email"),
                thanksMessage = seller.getString("thanks"),
                accent = runCatching { ReceiptAccent.valueOf(seller.getString("accent")) }.getOrDefault(ReceiptAccent.GRAPHITE),
                branding = Branding(
                    seller.getString("brandName"), seller.getString("brandTagline"),
                    seller.getString("brandWebsite"), seller.getString("brandCta"),
                ),
            ),
            createdAt = json.getLong("createdAt"),
            updatedAt = json.getLong("updatedAt"),
            issuedAt = json.optLong("issuedAt").takeIf { it > 0 },
            statusChangedAt = json.optLong("statusChangedAt").takeIf { it > 0 },
        )
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)
}
