package cl.recibos.app.data.repository

import cl.recibos.app.domain.model.PaymentMethod
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

// Nombres propios para que el texto sea igual en todos los teléfonos, sin depender de su idioma.
private val MONTHS = listOf(
    "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
    "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre",
)
private val DAYS = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")

private fun dayMonth(date: LocalDate) = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1].take(3).lowercase()}"

enum class PeriodUnit(val label: String) {
    DAY("Día"),
    WEEK("Semana"),
    MONTH("Mes"),
    YEAR("Año");

    internal fun add(date: LocalDate, steps: Long): LocalDate = when (this) {
        DAY -> date.plusDays(steps)
        WEEK -> date.plusWeeks(steps)
        MONTH -> date.plusMonths(steps)
        YEAR -> date.plusYears(steps)
    }
}

/** Rango de fechas predefinido o personalizado para filtrar el historial. */
sealed interface DateFilter {
    val label: String

    /** Devuelve [desde, hasta) como fechas; null = sin límite. */
    fun range(today: LocalDate): Pair<LocalDate?, LocalDate?>

    data object All : DateFilter {
        override val label = "Todas las fechas"
        override fun range(today: LocalDate) = null to null
    }

    /** Día, semana (lunes a domingo), mes o año que contiene a [anchor]. */
    data class Period(val unit: PeriodUnit, val anchor: LocalDate) : DateFilter {
        private val start: LocalDate
            get() = when (unit) {
                PeriodUnit.DAY -> anchor
                PeriodUnit.WEEK -> anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                PeriodUnit.MONTH -> anchor.withDayOfMonth(1)
                PeriodUnit.YEAR -> anchor.withDayOfYear(1)
            }
        private val endExclusive: LocalDate get() = unit.add(start, 1)

        override val label: String
            get() = when (unit) {
                PeriodUnit.DAY -> DAYS[start.dayOfWeek.value - 1] + " " + dayMonth(start) + " " + start.year
                PeriodUnit.WEEK -> {
                    val last = endExclusive.minusDays(1)
                    val from = when {
                        start.year != last.year -> dayMonth(start) + " " + start.year
                        start.month != last.month -> dayMonth(start)
                        else -> start.dayOfMonth.toString()
                    }
                    from + " – " + dayMonth(last) + " " + last.year
                }
                PeriodUnit.MONTH -> MONTHS[start.monthValue - 1] + " " + start.year
                PeriodUnit.YEAR -> start.year.toString()
            }

        override fun range(today: LocalDate) = start to endExclusive

        /** Período siguiente (+1) o anterior (−1). */
        fun shift(steps: Long): Period = copy(anchor = unit.add(start, steps))

        operator fun contains(date: LocalDate): Boolean = date >= start && date < endExclusive
    }

    /** Rango inclusivo [start, end]. */
    data class Custom(val start: LocalDate, val end: LocalDate) : DateFilter {
        override val label: String
            get() = "%02d/%02d – %02d/%02d".format(start.dayOfMonth, start.monthValue, end.dayOfMonth, end.monthValue)

        override fun range(today: LocalDate) = start to end.plusDays(1)
    }
}

data class ReceiptFilter(
    val query: String = "",
    val date: DateFilter = DateFilter.All,
    val method: PaymentMethod? = null,
)
