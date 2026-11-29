package com.hos.app

import com.hos.app.core.prayer.PrayerMethod
import com.hos.app.core.prayer.PrayerTimes
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertTrue
import org.junit.Test

class PrayerTest {
    private fun hm(m: Int) = "%02d:%02d".format(m / 60, m % 60)

    /** Dhaka, Karachi method, Hanafi Asr; reference timetable values (Islamic Foundation style) within ±3 minutes. */
    @Test fun dhakaMatchesPublishedTimes() {
        val t = PrayerTimes.minutes(LocalDate.of(2026, 6, 21), 23.8103, 90.4125, ZoneId.of("Asia/Dhaka"), PrayerMethod.KARACHI, hanafi = true)
        println("Dhaka 21 Jun: " + t.joinToString { hm(it) })
        val expected = intArrayOf(3 * 60 + 43, 12 * 60 + 1, 16 * 60 + 39, 18 * 60 + 51, 20 * 60 + 18)
        t.indices.forEach { i -> assertTrue("prayer $i: ${hm(t[i])} vs ${hm(expected[i])}", kotlin.math.abs(t[i] - expected[i]) <= 3) }
        val w = PrayerTimes.minutes(LocalDate.of(2026, 12, 21), 23.8103, 90.4125, ZoneId.of("Asia/Dhaka"), PrayerMethod.KARACHI, hanafi = true)
        println("Dhaka 21 Dec: " + w.joinToString { hm(it) })
        val ew = intArrayOf(5 * 60 + 13, 11 * 60 + 58, 15 * 60 + 40, 17 * 60 + 17, 18 * 60 + 37)
        w.indices.forEach { i -> assertTrue("winter prayer $i: ${hm(w[i])} vs ${hm(ew[i])}", kotlin.math.abs(w[i] - ew[i]) <= 3) }
    }

    @Test fun londonDstAndOrder() {
        val t = PrayerTimes.minutes(LocalDate.of(2026, 3, 1), 51.5074, -0.1278, ZoneId.of("Europe/London"), PrayerMethod.MWL, hanafi = false)
        println("London 1 Mar: " + t.joinToString { hm(it) })
        assertTrue(t.toList() == t.sorted())
    }
}
