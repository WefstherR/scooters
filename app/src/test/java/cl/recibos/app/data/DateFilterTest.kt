package cl.recibos.app.data

import cl.recibos.app.data.repository.DateFilter
import cl.recibos.app.data.repository.PeriodUnit
import cl.recibos.app.domain.model.PaymentMethod
import cl.recibos.app.domain.model.PaymentPart
import cl.recibos.app.domain.model.Receipt
import cl.recibos.app.domain.model.ReceiptItem
import cl.recibos.app.ui.home.HomeSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class DateFilterTest {
    private val day = LocalDate.of(2026, 12, 31)
    private fun period(unit: PeriodUnit, date: LocalDate = day) = DateFilter.Period(unit, date)

    @Test fun `rangos de dia, semana, mes y anio`() {
        assertEquals(day to LocalDate.of(2027, 1, 1), period(PeriodUnit.DAY).range(day))
        // La semana va de lunes a domingo y puede cruzar el año.
        assertEquals(LocalDate.of(2026, 12, 28) to LocalDate.of(2027, 1, 4), period(PeriodUnit.WEEK).range(day))
        assertEquals(LocalDate.of(2026, 12, 1) to LocalDate.of(2027, 1, 1), period(PeriodUnit.MONTH).range(day))
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2027, 1, 1), period(PeriodUnit.YEAR).range(day))
    }

    @Test fun `textos`() {
        assertEquals("Jue 31 dic 2026", period(PeriodUnit.DAY).label)
        assertEquals("28 dic 2026 – 3 ene 2027", period(PeriodUnit.WEEK).label)
        assertEquals("14 – 20 dic 2026", period(PeriodUnit.WEEK, LocalDate.of(2026, 12, 16)).label)
        assertEquals("30 nov – 6 dic 2026", period(PeriodUnit.WEEK, LocalDate.of(2026, 12, 1)).label)
        assertEquals("Diciembre 2026", period(PeriodUnit.MONTH).label)
        assertEquals("2026", period(PeriodUnit.YEAR).label)
    }

    @Test fun `avanzar y retroceder`() {
        assertEquals("Noviembre 2026", period(PeriodUnit.MONTH).shift(-1).label)
        assertEquals("Febrero 2027", period(PeriodUnit.MONTH).shift(2).label)
        assertEquals("21 – 27 dic 2026", period(PeriodUnit.WEEK).shift(-1).label)
        assertEquals("2027", period(PeriodUnit.YEAR).shift(1).label)
        assertTrue(day in period(PeriodUnit.WEEK))
        assertFalse(day in period(PeriodUnit.MONTH).shift(-1))
    }

    @Test fun `el resumen por medio suma solo su parte de un pago dividido`() {
        val receipt = Receipt(
            number = 1,
            isDraft = false,
            dateTime = LocalDateTime.of(2026, 12, 31, 10, 0),
            items = listOf(ReceiptItem("Scooter", "", 1, 215_000)),
            payments = listOf(PaymentPart(PaymentMethod.TRANSFER, 150_000), PaymentPart(PaymentMethod.CASH, 65_000)),
        )
        assertEquals(215_000L, HomeSummary.of(listOf(receipt)).receivedAmount)
        assertEquals(65_000L, HomeSummary.of(listOf(receipt), PaymentMethod.CASH).receivedAmount)
    }
}
