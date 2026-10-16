package com.example.corridafilter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RideHistoryItem(val key: String, val timestamp: Long, val perKm: Float, val refused: Boolean)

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

    /** Consentimento explícito para leitura da tela e gestos via Acessibilidade. */
    var accessibilityDisclosureAccepted: Boolean
        get() = sp.getBoolean("accessibility_disclosure_accepted_v1", false)
        set(v) = sp.edit().putBoolean("accessibility_disclosure_accepted_v1", v).apply()

    var diagnosticLog: String
        get() = sp.getString("diagnostic_log_decisions", "") ?: ""
        set(v) = sp.edit().putString("diagnostic_log_decisions", v.takeLast(12000)).apply()

    /** Histórico pequeno, apenas metadados da oferta; nenhuma captura é persistida. */
    @Synchronized
    fun recordRide(key: String, perKm: Float, refused: Boolean) {
        val items = rideHistory.toMutableList()
        val now = System.currentTimeMillis()
        // Atualiza a mesma oferta durante as tentativas de toque, mas permite
        // registrar outra corrida futura mesmo que tenha o mesmo preço por km.
        val existing = items.indexOfFirst { it.key == key && now - it.timestamp < 30_000L }
        val item = RideHistoryItem(key, now, perKm, refused)
        if (existing >= 0) items.removeAt(existing)
        items.add(0, item)
        val json = JSONArray()
        items.take(20).forEach { entry ->
            json.put(JSONObject().put("key", entry.key).put("time", entry.timestamp)
                .put("perKm", entry.perKm.toDouble()).put("refused", entry.refused))
        }
        sp.edit().putString("ride_history", json.toString()).apply()
    }

    @Synchronized
    fun clearRideHistory() = sp.edit().remove("ride_history").apply()

    val rideHistory: List<RideHistoryItem>
        get() = try {
            val json = JSONArray(sp.getString("ride_history", "[]") ?: "[]")
            (0 until json.length()).mapNotNull { index ->
                val item = json.optJSONObject(index) ?: return@mapNotNull null
                RideHistoryItem(
                    item.optString("key"), item.optLong("time"),
                    item.optDouble("perKm", Double.NaN).toFloat(), item.optBoolean("refused")
                ).takeIf { it.perKm.isFinite() }
            }
        } catch (_: Exception) {
            emptyList()
        }
}
