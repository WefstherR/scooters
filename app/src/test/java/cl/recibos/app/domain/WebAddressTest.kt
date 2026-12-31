package cl.recibos.app.domain

import cl.recibos.app.domain.util.WebAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebAddressTest {
    @Test fun `completa la direccion escrita a mano`() {
        assertEquals("https://www.veltri.cl", WebAddress.toUrl(" www.veltri.cl "))
        assertEquals("https://veltri.cl/categoria/scooters/?a=1", WebAddress.toUrl("VELTRI.cl/categoria/scooters/?a=1"))
        assertEquals("http://mitienda.cl", WebAddress.toUrl("http://mitienda.cl"))
        assertEquals("https://xn--ands-iqa.cl", WebAddress.toUrl("andñs.cl"))
    }

    @Test fun `rechaza lo que no es una web`() {
        listOf("", "veltri", "hola mundo.cl", "ventas@veltri.cl", "javascript:alert(1)", "ftp://veltri.cl", ".cl")
            .forEach { assertNull(it, WebAddress.toUrl(it)) }
    }

    @Test fun `version corta para mostrar`() {
        assertEquals("www.veltri.cl", WebAddress.display("https://www.veltri.cl/"))
    }
}
