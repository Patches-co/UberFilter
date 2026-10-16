package com.example.corridafilter

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** UI montada em código (sem XML/AppCompat) para manter o APK mínimo. */
class MainActivity : Activity() {

    private lateinit var toggle: Switch
    private lateinit var diagnosticToggle: Switch
    private lateinit var diagnosticText: TextView
    private lateinit var prefs: Prefs
    private val diagnosticPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "diagnostic_log_decisions" && ::diagnosticText.isInitialized) {
            diagnosticText.text = prefs.diagnosticLog.ifEmpty { "Aguardando eventos dos apps monitorados…" }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }

        layout.addView(TextView(this).apply {
            text = "Valor mínimo por km (R$)"
            textSize = 18f
        })

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format("%.2f", prefs.minPerKm).replace('.', ','))
        }
        layout.addView(input)

        layout.addView(Button(this).apply {
            text = "Salvar valor"
            setOnClickListener {
                input.text.toString().replace(',', '.').toFloatOrNull()?.let { prefs.minPerKm = it }
                NotificationHelper.update(this@MainActivity)
            }
        })

        toggle = Switch(this).apply { text = "Recusar automaticamente" }
        layout.addView(toggle)

        diagnosticToggle = Switch(this).apply { text = "Diagnóstico + recusa abaixo do mínimo" }
        layout.addView(diagnosticToggle)

        layout.addView(Button(this).apply {
            text = "Limpar diagnóstico"
            setOnClickListener { prefs.diagnosticLog = "" }
        })

        diagnosticText = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            text = prefs.diagnosticLog.ifEmpty { "Ative o diagnóstico e abra um app monitorado para ver a leitura." }
        }
        val logScroll = ScrollView(this).apply {
            addView(diagnosticText)
        }
        layout.addView(logScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        layout.addView(Button(this).apply {
            text = "Ativar serviço de acessibilidade"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        })

        layout.addView(TextView(this).apply {
            text = "Versão ${packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"}"
            textSize = 12f
            gravity = Gravity.END
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(layout)

        // Android 13+ exige permissão em tempo de execução para mostrar notificações
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        // O estado pode ter mudado pelo botão da notificação: sincroniza a chave
        val prefs = Prefs(this)
        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = prefs.enabled
        toggle.setOnCheckedChangeListener { _, checked ->
            prefs.enabled = checked
            NotificationHelper.update(this)
        }
        diagnosticToggle.setOnCheckedChangeListener(null)
        diagnosticToggle.isChecked = prefs.diagnosticEnabled
        diagnosticToggle.setOnCheckedChangeListener { _, checked -> prefs.diagnosticEnabled = checked }
        diagnosticText.text = prefs.diagnosticLog.ifEmpty { "Aguardando eventos dos apps monitorados…" }
        prefsSharedPreferences().registerOnSharedPreferenceChangeListener(diagnosticPrefsListener)
    }

    override fun onPause() {
        prefsSharedPreferences().unregisterOnSharedPreferenceChangeListener(diagnosticPrefsListener)
        super.onPause()
    }

    private fun prefsSharedPreferences() = getSharedPreferences("config", MODE_PRIVATE)

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        NotificationHelper.update(this)
    }
}
