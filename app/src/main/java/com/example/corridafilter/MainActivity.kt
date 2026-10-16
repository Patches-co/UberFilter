package com.example.corridafilter

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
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
    private lateinit var historyText: TextView
    private lateinit var prefs: Prefs
    private val diagnosticPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "diagnostic_log_decisions" && ::diagnosticText.isInitialized) {
            diagnosticText.text = prefs.diagnosticLog.ifEmpty { "Aguardando eventos dos apps monitorados…" }
        }
        if (key == "ride_history" && ::historyText.isInitialized) historyText.text = formatRideHistory()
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
            setSingleLine(true)
        }

        var currentCents = (prefs.minPerKm * 100).toLong().coerceAtLeast(0L)
        var formattingInput = false
        fun formatCurrency(cents: Long): String =
            String.format(java.util.Locale("pt", "BR"), "R$ %.2f", cents / 100.0)
        fun showCents(cents: Long) {
            currentCents = cents.coerceAtLeast(0L)
            formattingInput = true
            input.setText(formatCurrency(currentCents))
            input.setSelection(input.text.length)
            formattingInput = false
        }
        showCents(currentCents)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(editable: Editable?) {
                if (formattingInput) return
                val digits = editable?.toString()?.filter { it.isDigit() }?.takeLast(9).orEmpty()
                val cents = digits.toLongOrNull() ?: 0L
                showCents(cents)
            }
        })

        val priceSelector = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        priceSelector.addView(Button(this).apply {
            text = "−"
            textSize = 24f
            setOnClickListener { showCents(currentCents - 10L) }
        }, LinearLayout.LayoutParams((56 * resources.displayMetrics.density).toInt(), -2))
        priceSelector.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        priceSelector.addView(Button(this).apply {
            text = "+"
            textSize = 24f
            setOnClickListener { showCents(currentCents + 10L) }
        }, LinearLayout.LayoutParams((56 * resources.displayMetrics.density).toInt(), -2))
        layout.addView(priceSelector, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        layout.addView(Button(this).apply {
            text = "Salvar valor"
            setOnClickListener {
                prefs.minPerKm = currentCents / 100f
                NotificationHelper.update(this@MainActivity)
            }
        })

        toggle = Switch(this).apply { text = "Recusar automaticamente" }
        layout.addView(toggle)

        val logContent: TextView
        if (BuildConfig.SHOW_DIAGNOSTICS) {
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
            logContent = diagnosticText
        } else {
            layout.addView(TextView(this).apply {
                text = "Histórico das últimas corridas"
                textSize = 18f
            })
            layout.addView(Button(this).apply {
                text = "Limpar histórico"
                setOnClickListener { prefs.clearRideHistory() }
            })
            historyText = TextView(this).apply {
                textSize = 14f
                setTextIsSelectable(true)
                text = formatRideHistory()
            }
            logContent = historyText
        }
        val logScroll = ScrollView(this).apply {
            addView(logContent)
        }
        layout.addView(logScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        layout.addView(Button(this).apply {
            text = "Ativar serviço de acessibilidade"
            setOnClickListener {
                if (prefs.accessibilityDisclosureAccepted) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } else {
                    showAccessibilityDisclosure()
                }
            }
        })

        layout.addView(Button(this).apply {
            text = "Ver uso e consentimento de Acessibilidade"
            setOnClickListener { showAccessibilityDisclosure() }
        })

        layout.addView(TextView(this).apply {
            text = "Versão ${packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"}"
            textSize = 12f
            gravity = Gravity.END
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(layout)

        if (!prefs.accessibilityDisclosureAccepted) {
            // Não mantenha configuração antiga ativa sem o novo consentimento explícito.
            prefs.enabled = false
            prefs.diagnosticEnabled = false
            NotificationHelper.update(this)
            showAccessibilityDisclosure()
        } else {
            requestNotificationPermissionIfNeeded()
        }
    }

    override fun onResume() {
        super.onResume()
        // O estado pode ter mudado pelo botão da notificação: sincroniza a chave
        val prefs = Prefs(this)
        toggle.setOnCheckedChangeListener(null)
        toggle.isChecked = prefs.enabled
        toggle.setOnCheckedChangeListener { _, checked ->
            if (checked && !prefs.accessibilityDisclosureAccepted) {
                toggle.isChecked = false
                showAccessibilityDisclosure()
                return@setOnCheckedChangeListener
            }
            prefs.enabled = checked
            NotificationHelper.update(this)
        }
        if (BuildConfig.SHOW_DIAGNOSTICS) {
            diagnosticToggle.setOnCheckedChangeListener(null)
            diagnosticToggle.isChecked = prefs.diagnosticEnabled
            diagnosticToggle.setOnCheckedChangeListener { _, checked ->
                if (checked && !prefs.accessibilityDisclosureAccepted) {
                    diagnosticToggle.isChecked = false
                    showAccessibilityDisclosure()
                    return@setOnCheckedChangeListener
                }
                prefs.diagnosticEnabled = checked
            }
            diagnosticText.text = prefs.diagnosticLog.ifEmpty { "Aguardando eventos dos apps monitorados…" }
        }
        if (BuildConfig.SHOW_DIAGNOSTICS.not()) historyText.text = formatRideHistory()
        prefsSharedPreferences().registerOnSharedPreferenceChangeListener(diagnosticPrefsListener)
    }

    override fun onPause() {
        prefsSharedPreferences().unregisterOnSharedPreferenceChangeListener(diagnosticPrefsListener)
        super.onPause()
    }

    private fun prefsSharedPreferences() = getSharedPreferences("config", MODE_PRIVATE)

    private fun formatRideHistory(): String {
        val items = prefs.rideHistory
        if (items.isEmpty()) return "As corridas identificadas aparecerão aqui. Nenhuma captura de tela é armazenada."
        val timeFormat = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))
        return items.joinToString("\n\n") { item ->
            val value = String.format(java.util.Locale("pt", "BR"), "R$ %.2f", item.perKm)
            "${timeFormat.format(java.util.Date(item.timestamp))}\nValor/KM: $value\nRecusado: ${if (item.refused) "Sim" else "Não"}"
        }
    }

    private fun showAccessibilityDisclosure() {
        val previouslyAccepted = prefs.accessibilityDisclosureAccepted
        val activeFeatures = if (BuildConfig.SHOW_DIAGNOSTICS) {
            "enquanto a recusa automática ou o diagnóstico estiver ativo."
        } else {
            "enquanto a recusa automática estiver ativa."
        }
        val localStorage = if (BuildConfig.SHOW_DIAGNOSTICS) {
            "No debug, o diagnóstico guarda localmente apenas o valor por km e o resultado da recusa."
        } else {
            "No release, o histórico guarda localmente somente horário, valor por km e resultado da recusa das últimas 20 ofertas; use “Limpar histórico” para apagá-lo."
        }
        val disclosure = """
            O Uber Filter usa o serviço de Acessibilidade somente após sua autorização e $activeFeatures

            • Quando o Uber Driver ou 99 está na tela, o app captura temporariamente a tela inteira e processa a imagem no próprio aparelho para ler o valor por km e localizar o X da oferta.
            • Se a recusa automática estiver ligada, o app toca no X quando o valor lido fica abaixo do mínimo configurado.
            • O app não envia capturas, textos ou valores para servidores. $localStorage As capturas são processadas temporariamente na memória e não são armazenadas.

            Você pode desligar as opções a qualquer momento. Para interromper o acesso à tela por completo, desligue também o serviço Uber Filter nas configurações de Acessibilidade do Android.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Uso de Acessibilidade e consentimento")
            .setMessage(disclosure)
            .setCancelable(false)
            .setPositiveButton(if (previouslyAccepted) "Manter consentimento" else "Aceito e continuar") { _, _ ->
                prefs.accessibilityDisclosureAccepted = true
                requestNotificationPermissionIfNeeded()
            }
            .setNegativeButton(if (previouslyAccepted) "Revogar e desligar" else "Não aceito") { _, _ ->
                revokeAccessibilityConsent(openSettings = previouslyAccepted)
            }
            .show()
    }

    private fun revokeAccessibilityConsent(openSettings: Boolean) {
        prefs.accessibilityDisclosureAccepted = false
        prefs.enabled = false
        prefs.diagnosticEnabled = false
        if (::toggle.isInitialized) toggle.isChecked = false
        if (::diagnosticToggle.isInitialized) diagnosticToggle.isChecked = false
        NotificationHelper.update(this)
        if (openSettings) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun requestNotificationPermissionIfNeeded() {
        // Android 13+ exige permissão em tempo de execução para mostrar notificações.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        NotificationHelper.update(this)
    }
}
