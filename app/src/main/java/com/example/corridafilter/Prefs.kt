package com.example.corridafilter

import android.content.Context

/** Configurações simples (SharedPreferences fica em cache na memória, leitura é barata). */
class Prefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("config", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Valor mínimo em R$/km. Corridas abaixo disso são recusadas. */
    var minPerKm: Float
        get() = sp.getFloat("min_per_km", 1.50f)
        set(v) = sp.edit().putFloat("min_per_km", v).apply()

    var diagnosticEnabled: Boolean
        get() = sp.getBoolean("diagnostic_enabled", false)
        set(v) = sp.edit().putBoolean("diagnostic_enabled", v).apply()

    var diagnosticLog: String
        get() = sp.getString("diagnostic_log_decisions", "") ?: ""
        set(v) = sp.edit().putString("diagnostic_log_decisions", v.takeLast(12000)).apply()
}
