package com.hos.app.ui

import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.money.Money

fun AppSettings.money(minor: Long, signed: Boolean = false): String =
    Money.format(minor, currencySymbol, symbolAfter, privacyMode, signed)

fun percent(v: Double): String = "${(v * 100).toInt()}%"
