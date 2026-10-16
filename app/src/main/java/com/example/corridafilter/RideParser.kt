package com.example.corridafilter

import android.view.accessibility.AccessibilityNodeInfo

/** Resultado de uma única varredura da árvore de acessibilidade. */
class ScanResult(
    val perKm: Float?,
    val declineNode: AccessibilityNodeInfo?,
    val readableText: String,
    val nodeCount: Int
)

object RideParser {

    // Aceita "R$ 1,85/km", "R$1.85 / km", "R$ 1,85 por km"
    private val PER_KM = Regex(
        """R\$[\s\p{Zs}]*(\d{1,3}(?:[.,]\d{1,2})?)[\s\p{Zs}]*(?:/|por)[\s\p{Zs}]*km""",
        RegexOption.IGNORE_CASE
    )

    // Textos/descrições possíveis do botão de recusar. AJUSTE conforme o app
    // (descubra o texto real com o "Accessibility Scanner" ou o Layout Inspector).
    private val DECLINE_LABELS = setOf(
        "recusar", "rejeitar", "dispensar", "recusar corrida", "ignorar"
    )

    private const val MAX_NODES = 400       // limite de segurança p/ aparelhos fracos
    private const val MAX_DEPTH = 25

    /**
     * Uma única passada pela árvore: junta os textos (para achar o valor/km mesmo
     * que o app quebre "R$ 1,85" e "/km" em views diferentes) e guarda o botão recusar.
     */
    fun scan(root: AccessibilityNodeInfo): ScanResult {
        val text = StringBuilder(512)
        var decline: AccessibilityNodeInfo? = null
        var count = 0

        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (count++ > MAX_NODES || depth > MAX_DEPTH) return
            val t = node.text?.toString()
            val d = node.contentDescription?.toString()
            if (!t.isNullOrEmpty()) text.append(t).append(' ')
            else if (!d.isNullOrEmpty()) text.append(d).append(' ')

            if (decline == null) {
                val label = (t ?: d)?.trim()?.lowercase()
                if (label != null && label in DECLINE_LABELS) decline = node
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
            }
        }
        walk(root, 0)

        // Uber e outros apps podem expor espaços não separáveis (U+00A0) na árvore.
        val normalizedText = normalize(text.toString())
        val perKm = parsePerKm(normalizedText)
        return ScanResult(perKm, decline, normalizedText.trim(), count)
    }

    fun parsePerKm(text: String): Float? {
        val match = PER_KM.find(normalize(text))
        return match?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()
    }

    private fun normalize(text: String): String =
        text.replace(Regex("[\\s\\p{Zs}]+"), " ").trim()
}
