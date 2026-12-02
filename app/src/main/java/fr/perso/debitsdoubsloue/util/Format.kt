package fr.perso.debitsdoubsloue.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/** Conversions et formats d'affichage (Hub'Eau : H en mm, Q en l/s). */
object Format {
    private val symbols = DecimalFormatSymbols(Locale.FRANCE).apply { groupingSeparator = ' ' }

    private fun pattern(decimals: Int): DecimalFormat =
        DecimalFormat(if (decimals == 0) "#,##0" else "#,##0." + "0".repeat(decimals), symbols)

    /** l/s → m³/s */
    fun litersToCubic(ls: Double): Double = ls / 1000.0

    /** mm → m */
    fun mmToMeters(mm: Double): Double = mm / 1000.0

    /** Décimales adaptées : 3 sous 1 m³/s, 2 sous 10, 1 au-delà. */
    fun dischargeDecimals(m3s: Double): Int = when {
        abs(m3s) < 1.0 -> 3
        abs(m3s) < 10.0 -> 2
        else -> 1
    }

    /** Débit (m³/s) sans unité, ex. « 29,7 ». */
    fun discharge(m3s: Double): String = pattern(dischargeDecimals(m3s)).format(m3s)

    /** Hauteur (m) sans unité, 2 décimales, ex. « 1,24 ». */
    fun height(m: Double): String = pattern(2).format(m)

    fun dischargeWithUnit(m3s: Double) = "${discharge(m3s)} m³/s"
    fun heightWithUnit(m: Double) = "${height(m)} m"
}
