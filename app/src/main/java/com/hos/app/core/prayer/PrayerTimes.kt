package com.hos.app.core.prayer

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/** The five daily prayers; the index is stored on habits. */
enum class Prayer(val title: String) { FAJR("Fajr"), DHUHR("Dhuhr"), ASR("Asr"), MAGHRIB("Maghrib"), ISHA("Isha") }

/** Fajr/Isha twilight angles (Isha as minutes after Maghrib when [ishaMinutes] is set). */
enum class PrayerMethod(val title: String, val fajr: Double, val isha: Double, val ishaMinutes: Int? = null) {
    KARACHI("Karachi (Bangladesh, Pakistan, India)", 18.0, 18.0),
    MWL("Muslim World League", 18.0, 17.0),
    ISNA("North America (ISNA)", 15.0, 15.0),
    EGYPT("Egyptian", 19.5, 17.5),
    MAKKAH("Umm al-Qura (Makkah)", 18.5, 0.0, ishaMinutes = 90),
}

data class City(val name: String, val lat: Double, val lon: Double)

/** Places to pick from; any other place can be typed as latitude/longitude. */
val CITIES = listOf(
    City("Dhaka", 23.8103, 90.4125), City("Chattogram", 22.3569, 91.7832), City("Sylhet", 24.8949, 91.8687),
    City("Rajshahi", 24.3745, 88.6042), City("Khulna", 22.8456, 89.5403), City("Barishal", 22.7010, 90.3535),
    City("Rangpur", 25.7439, 89.2752), City("Mymensingh", 24.7471, 90.4203), City("Cumilla", 23.4607, 91.1809),
    City("Cox's Bazar", 21.4272, 92.0058), City("Gazipur", 23.9999, 90.4203), City("Narayanganj", 23.6238, 90.4990),
    City("Kolkata", 22.5726, 88.3639), City("Makkah", 21.3891, 39.8579), City("Madinah", 24.5247, 39.5692),
    City("Dubai", 25.2048, 55.2708), City("Kuala Lumpur", 3.1390, 101.6869), City("London", 51.5074, -0.1278),
    City("New York", 40.7128, -74.0060), City("Toronto", 43.6532, -79.3832), City("Sydney", -33.8688, 151.2093),
)

/**
 * Prayer times for a day, in minutes after local midnight — the standard astronomical method (as in praytimes.org):
 * sun position from the Julian date, then Fajr/Isha by twilight angle, Asr by shadow length (Hanafi = 2×, else 1×),
 * Maghrib at sunset. Accurate to about a minute; mosques may add a few minutes of caution.
 */
object PrayerTimes {
    fun minutes(date: LocalDate, lat: Double, lon: Double, zone: ZoneId, method: PrayerMethod, hanafi: Boolean): IntArray {
        val tz = zone.rules.getOffset(date.atTime(12, 0)).totalSeconds / 3600.0
        val jd = julian(date) - lon / (15 * 24)
        fun sun(t: Double): Pair<Double, Double> { // declination, equation of time
            val d = jd + t - 2451545.0
            val g = fixAngle(357.529 + 0.98560028 * d)
            val q = fixAngle(280.459 + 0.98564736 * d)
            val l = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g))
            val e = 23.439 - 0.00000036 * d
            val ra = fixHour(darctan2(dcos(e) * dsin(l), dcos(l)) / 15)
            return darcsin(dsin(e) * dsin(l)) to (q / 15 - fixHour(ra))
        }
        fun midDay(t: Double) = fixHour(12 - sun(t).second)
        fun angleTime(angle: Double, t: Double, before: Boolean): Double {
            val decl = sun(t).first
            val noon = midDay(t)
            val x = (-dsin(angle) - dsin(decl) * dsin(lat)) / (dcos(decl) * dcos(lat))
            val h = darccos(x.coerceIn(-1.0, 1.0)) / 15
            return noon + if (before) -h else h
        }
        fun asr(t: Double): Double {
            val decl = sun(t).first
            val angle = -darccot((if (hanafi) 2.0 else 1.0) + dtan(abs(lat - decl)))
            return angleTime(angle, t, before = false)
        }
        // Two passes: first guesses at typical hours, then refine with those results.
        var times = doubleArrayOf(5.0, 6.0, 12.0, 13.0, 18.0, 18.0, 18.0)
        repeat(2) {
            val p = times.map { it / 24 }
            times = doubleArrayOf(
                angleTime(method.fajr, p[0], before = true),
                angleTime(0.833, p[1], before = true),
                midDay(p[2]),
                asr(p[3]),
                angleTime(0.833, p[4], before = false),
                angleTime(0.833, p[5], before = false),
                angleTime(method.isha, p[6], before = false),
            )
        }
        val shift = tz - lon / 15
        fun m(h: Double) = Math.round((fixHour(h + shift)) * 60).toInt().mod(24 * 60)
        val maghrib = times[4]
        val isha = method.ishaMinutes?.let { maghrib + it / 60.0 } ?: times[6]
        // Dhuhr a minute after the sun's peak, as is customary.
        return intArrayOf(m(times[0]), m(times[2]) + 1, m(times[3]), m(maghrib), m(isha))
    }

    private fun julian(date: LocalDate): Double {
        var y = date.year; var mo = date.monthValue
        if (mo <= 2) { y -= 1; mo += 12 }
        val a = floor(y / 100.0)
        val b = 2 - a + floor(a / 4)
        return floor(365.25 * (y + 4716)) + floor(30.6001 * (mo + 1)) + date.dayOfMonth + b - 1524.5
    }

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun dsin(d: Double) = sin(rad(d))
    private fun dcos(d: Double) = cos(rad(d))
    private fun dtan(d: Double) = tan(rad(d))
    private fun darcsin(x: Double) = deg(asin(x))
    private fun darccos(x: Double) = deg(acos(x))
    private fun darctan2(y: Double, x: Double) = deg(atan2(y, x))
    private fun darccot(x: Double) = deg(atan(1 / x))
    private fun fixAngle(a: Double) = a - 360 * floor(a / 360)
    private fun fixHour(a: Double) = a - 24 * floor(a / 24)
}
