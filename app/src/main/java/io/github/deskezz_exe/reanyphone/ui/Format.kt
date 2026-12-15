package io.github.deskezz_exe.reanyphone.ui

import android.content.Context
import android.text.format.Formatter
import io.github.deskezz_exe.reanyphone.R

fun Context.size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

fun Context.duration(seconds: Long): String = when {
    seconds < 60 -> getString(R.string.duration_seconds, seconds.toInt())
    seconds < 3600 -> getString(R.string.duration_minutes, ((seconds + 30) / 60).toInt())
    else -> getString(R.string.duration_hours, (seconds / 3600).toInt(), ((seconds % 3600) / 60).toInt())
}
