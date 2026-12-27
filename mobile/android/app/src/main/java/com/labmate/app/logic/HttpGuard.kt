package com.labmate.app.logic

import okhttp3.Response
import java.io.IOException

/**
 * HTTP yanıtlarını bayt sınırıyla okur.
 *
 * Sınırsız `body.string()` çağrıları kötü niyetli/bozuk uç noktalardan
 * gelen devasa gövdelerle bellek taşmasına (DoS) yol açar; `source.request`
 * ile en fazla `maxBytes + 1` bayt tamponlanır ve aşım `IOException` ile bildirilir.
 */
object HttpGuard {

    fun readBounded(response: Response, maxBytes: Long): String {
        val body = response.body ?: throw IOException("Boş yanıt gövdesi")
        val source = body.source()
        source.request(maxBytes + 1)
        if (source.buffer.size > maxBytes) {
            throw IOException("Yanıt boyutu sınırı aşıldı ($maxBytes bayt)")
        }
        return source.readUtf8()
    }

    /** Uygulama içi tüm uç noktalar https zorunluluğunu buradan doğrular. */
    fun requireHttps(url: String) {
        if (!url.startsWith("https://", ignoreCase = true)) {
            throw IOException("Güvenli olmayan bağlantı reddedildi: yalnızca https desteklenir")
        }
    }
}
