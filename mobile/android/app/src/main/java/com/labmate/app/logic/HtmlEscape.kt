package com.labmate.app.logic

/**
 * HTML/JS kaçış yardımcıları — masaüstü `ui/js/core.js::esc` portu.
 *
 * Kural (G6): kullanıcı/proje/dosya verisi HTML'e gömülmeden önce kaçırılır.
 * Compose `Text` yüzeyleri HTML sink'i olmadığı için kaçış istemez.
 */

/** `ui/js/core.js:14 esc(s)` — `& < > " '` → entity. */
fun esc(s: Any?): String {
    val m = s?.toString() ?: ""
    if (m.isEmpty()) return m
    return buildString(m.length + 8) {
        for (c in m) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }
}

/** HTML öznitelik bağlamı (ör. `href='...'`) — aynı entity kümesi, `"` ve `'` zorunlu. */
fun escAttr(s: Any?): String = esc(s)

/**
 * Değeri **JSON string literali** olarak paketler (`evaluateJavascript` girişi için).
 * Elle yazılmış `.replace("'", "\\'")` kaçışları `\` ve satır sonuyla kırılır;
 * bu fonksiyon `\ " \n \r \t`, U+2028/U+2029 ve denetimsiz karakterleri de kapsar.
 */
fun jsLiteral(s: Any?): String {
    val m = s?.toString() ?: ""
    val sb = StringBuilder(m.length + 16)
    sb.append('"')
    for (c in m) {
        when (c) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\u2028' -> sb.append("\\u2028")
            '\u2029' -> sb.append("\\u2029")
            else -> if (c.code < 0x20 || c.code == 0x7f) {
                sb.append("\\u").append(String.format("%04x", c.code))
            } else {
                sb.append(c)
            }
        }
    }
    sb.append('"')
    return sb.toString()
}
