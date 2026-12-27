package com.labmate.app.widget

import android.content.Intent
import com.labmate.app.data.Project

/**
 * Widget tiklamalarindan MainActivity'ye tasinan derin baglanti:
 * `widget_gorev_id`, `widget_proje_id`, `widget_scan`, `widget_calc` extra'lari.
 */
data class WidgetDeepLink(
    val projeId: String? = null,
    val gorevId: String? = null,
    val deneyId: String? = null,
    val scan: Boolean = false,
    val calc: Boolean = false,
    val timerCreate: Boolean = false
) {

    companion object {
        const val EXTRA_PROJE_ID = "widget_proje_id"
        const val EXTRA_GOREV_ID = "widget_gorev_id"
        const val EXTRA_DENEY_ID = "widget_deney_id"
        const val EXTRA_SCAN = "widget_scan"
        const val EXTRA_CALC = "widget_calc"
        const val EXTRA_TIMER_CREATE = "widget_timer_create"
        const val ACTION_WIDGET_CALC = "com.labmate.app.ACTION_WIDGET_CALC"
        const val ACTION_WIDGET_TIMER_CREATE = "com.labmate.app.ACTION_WIDGET_TIMER_CREATE"
        const val MAX_ID_LENGTH = 128

        private val ID_REGEX = Regex("[A-Za-z0-9_.-]+")

        fun fromExtras(
            projeId: String?,
            gorevId: String?,
            scan: Boolean,
            calc: Boolean = false,
            timerCreate: Boolean = false,
            deneyId: String? = null
        ): WidgetDeepLink? {
            val pid = projeId?.takeIf { gecerliKimlik(it) }
            val gid = gorevId?.takeIf { gecerliKimlik(it) }
            val did = deneyId?.takeIf { gecerliKimlik(it) }
            if (pid == null && gid == null && did == null && !scan && !calc && !timerCreate) return null
            return WidgetDeepLink(pid, gid, did, scan, calc, timerCreate)
        }

        fun fromIntent(intent: Intent?): WidgetDeepLink? {
            if (intent == null) return null
            val calcAction = intent.action == ACTION_WIDGET_CALC
            val timerCreateAction = intent.action == ACTION_WIDGET_TIMER_CREATE
            return fromExtras(
                intent.getStringExtra(EXTRA_PROJE_ID),
                intent.getStringExtra(EXTRA_GOREV_ID),
                intent.getBooleanExtra(EXTRA_SCAN, false),
                intent.getBooleanExtra(EXTRA_CALC, false) || calcAction,
                intent.getBooleanExtra(EXTRA_TIMER_CREATE, false) || timerCreateAction,
                intent.getStringExtra(EXTRA_DENEY_ID)
            )
        }

        fun gecerliKimlik(id: String): Boolean =
            id.isNotEmpty() &&
                id.length <= MAX_ID_LENGTH &&
                id != "." &&
                !id.contains("..") &&
                ID_REGEX.matches(id)
    }
}

/** Saf rota cozumleyici — ViewModel bekleme/kontrol katmanindan ayrildigi icin birim testi ile dogrulanir. */
object WidgetRoute {

    fun resolve(link: WidgetDeepLink, projeler: List<Project>): String? {
        // Projesiz (bagimsiz) Hizli Hesap veya Hizli Zamanlayici: herhangi bir projeye yonlendirme yapma
        if (link.projeId == null && (link.calc || link.timerCreate)) {
            return null
        }
        val pid = link.projeId
        if (pid != null) {
            val proje = projeler.find { it.id == pid || it.id.trim() == pid.trim() }
            if (proje != null) {
                val gid = link.gorevId
                return if (gid != null && proje.todoList.any { it.id == gid }) {
                    "todo/${proje.id}/$gid"
                } else {
                    "project/${proje.id}"
                }
            } else {
                // Eger proje bulunamadiysa ana sayfaya gitmek yerine okunabilir ilk projeye veya genel rotaya dus
                return null
            }
        }
        if (link.scan) {
            val hedef = projeler.firstOrNull { it.isReadable } ?: return null
            return "project/${hedef.id}"
        }
        return null
    }
}
