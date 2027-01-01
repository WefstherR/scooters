package cl.recibos.app.data.sync

import cl.recibos.app.domain.model.Branding
import cl.recibos.app.domain.model.ClientInfo
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.PaymentStatus
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptAccent
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.domain.model.SellerProfile
import cl.recibos.app.domain.model.SellerSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime

/** Copia completa de comprobantes y datos del vendedor, para llevarlos a otro teléfono. */
object ReceiptJson {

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
                accent = accent(seller),
                branding = branding(seller),
            ),
            createdAt = json.getLong("createdAt"),
            updatedAt = json.getLong("updatedAt"),
            issuedAt = json.optLong("issuedAt").takeIf { it > 0 },
            statusChangedAt = json.optLong("statusChangedAt").takeIf { it > 0 },
        )
    }

    /** Datos del vendedor, sin el logo. */
    fun seller(profile: SellerProfile): JSONObject = with(profile) {
        JSONObject().put("v", 1).put("name", name).put("phone", phone).put("email", email).put("thanks", thanksMessage)
            .put("showLogo", showLogo).put("accent", accent.name).put("showBranding", showBranding)
            .put("brandName", branding.name).put("brandTagline", branding.tagline)
            .put("brandWebsite", branding.website).put("brandCta", branding.callToAction)
    }

    fun restoreSeller(json: JSONObject): SellerProfile = SellerProfile(
        name = json.getString("name"),
        phone = json.getString("phone"),
        email = json.getString("email"),
        thanksMessage = json.getString("thanks"),
        showLogo = json.getBoolean("showLogo"),
        accent = accent(json),
        showBranding = json.getBoolean("showBranding"),
        branding = branding(json),
    )

    private fun accent(json: JSONObject) =
        runCatching { ReceiptAccent.valueOf(json.getString("accent")) }.getOrDefault(ReceiptAccent.GRAPHITE)

    private fun branding(json: JSONObject) = Branding(
        json.getString("brandName"), json.getString("brandTagline"), json.getString("brandWebsite"), json.getString("brandCta"),
    )

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)
}
