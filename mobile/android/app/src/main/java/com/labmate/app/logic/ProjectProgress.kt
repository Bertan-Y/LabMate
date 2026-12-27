package com.labmate.app.logic

import kotlin.math.roundToInt

/**
 * Proje kartı ilerleme / çan hesabı — saf fonksiyon (UI'dan bağımsız).
 *
 * Masaüstü paritesi:
 * - `ui/js/core.js:318-326` → bekleyen görev = tamamlanmamış görev sayısı, >0 ise çan.
 * - `ui/js/yapilacaklar.js:44-57` → `tamam + "/" + toplam + " tamamlandı · %" + yuzde`
 *   ve toplam 0 ise kutu gizlenir (`if (!toplam) hidden`).
 * - `Math.round(done * 100 / toplam)` yuvarlaması birebir korunur.
 */
data class ProjectProgress(
    val total: Int,
    val done: Int
) {
    /** Tamamlanmamış görev sayısı — masaüstü `pending_tasks`. */
    val pending: Int get() = total - done

    /** Görev var mı? false ise yüzde yazısı ve ilerleme çubuğu gizlenir. */
    val hasTasks: Boolean get() = total > 0

    /** 0..1 ilerleme; toplam 0 iken 0f. */
    val fraction: Float get() = if (total <= 0) 0f else done.toFloat() / total

    /** 0..100 tam sayı yüzde (masaüstü `Math.round` paritesi). */
    val percent: Int get() = if (total <= 0) 0 else (done * 100f / total).roundToInt()

    companion object {
        /** Negatif/giriş dışı sayılar 0'a çekilir, `done` asla `total`'ı aşmaz. */
        fun of(total: Int, done: Int): ProjectProgress {
            val safeTotal = total.coerceAtLeast(0)
            return ProjectProgress(safeTotal, done.coerceIn(0, safeTotal))
        }
    }
}
