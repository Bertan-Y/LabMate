package com.labmate.app.ui.screens

import com.labmate.app.logic.DriveSyncResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class DriveSyncStatusTest {

    private fun sonuc(
        cekilen: Int = 0,
        yuklenen: Int = 0,
        atlanan: Int = 0,
        hatalar: List<String> = emptyList(),
        uyarilar: List<String> = emptyList(),
    ): DriveSyncResult = DriveSyncResult(cekilen, yuklenen, atlanan, hatalar, uyarilar)

    private fun ts(yil: Int, ay: Int, gun: Int, saat: Int, dakika: Int): Long =
        GregorianCalendar(TimeZone.getDefault()).apply {
            set(yil, ay, gun, saat, dakika, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis


    @Test
    fun `ozet hic islem yapilmamissa drive guncel doner`() {
        assertEquals("Drive güncel", driveOzetMetni(sonuc()))
        assertEquals(
            "Drive güncel",
            driveOzetMetni(sonuc(cekilen = 0, yuklenen = 0, atlanan = 0, hatalar = emptyList())),
        )
    }

    @Test
    fun `ozet yalnizca tek yonu gosterir`() {
        assertEquals("Drive: 3 çekildi", driveOzetMetni(sonuc(cekilen = 3)))
        assertEquals("Drive: 2 yüklendi", driveOzetMetni(sonuc(yuklenen = 2)))
    }

    @Test
    fun `ozet iki yonu nokta ile birlestirilmis doner`() {
        assertEquals(
            "Drive: 1 çekildi · 4 yüklendi",
            driveOzetMetni(sonuc(cekilen = 1, yuklenen = 4)),
        )
        assertEquals(
            "Drive: 7 çekildi · 7 yüklendi",
            driveOzetMetni(sonuc(cekilen = 7, yuklenen = 7, atlanan = 9)),
        )
    }


    @Test
    fun `uyari hatalar listesinden ilkini one alir ve arti n ekler`() {
        assertEquals(
            "ilk hata (+1)",
            driveUyariMetni(sonuc(atlanan = 2, hatalar = listOf("ilk hata", "ikinci hata"))),
        )
        assertEquals("sadece hata", driveUyariMetni(sonuc(hatalar = listOf("sadece hata"))))
        assertNull(driveUyariMetni(sonuc(cekilen = 1, yuklenen = 1, hatalar = emptyList())))
    }

    @Test
    fun `uyari arti n eki kalan hata sayisini verir`() {
        assertEquals(
            "ilk hata (+2)",
            driveUyariMetni(sonuc(hatalar = listOf("ilk hata", "ikinci hata", "ucuncu hata"))),
        )
        assertEquals(
            "hata (HTTP 403) (+3)",
            driveUyariMetni(
                sonuc(
                    hatalar = listOf(
                        "hata (HTTP 403)",
                        "hata (HTTP 401)",
                        "hata (ağ/oturum)",
                        "hata (ağ/oturum)",
                    ),
                ),
            ),
        )
    }

    @Test
    fun `uyari hata yokken atlanan dosya sayisini yazar`() {
        assertEquals("1 dosya atlandı", driveUyariMetni(sonuc(atlanan = 1)))
        assertEquals("5 dosya atlandı", driveUyariMetni(sonuc(atlanan = 5, hatalar = emptyList())))
    }

    @Test
    fun `uyari temiz sonucta null doner`() {
        assertNull(driveUyariMetni(sonuc()))
        assertNull(driveUyariMetni(sonuc(cekilen = 1, yuklenen = 1)))
        assertNull(driveUyariMetni(sonuc(cekilen = 0, yuklenen = 0, atlanan = 0)))
    }


    @Test
    fun `ozet satiri hata sayisini nokta ile ekler`() {
        assertEquals(
            "Drive güncel · 2 hata",
            driveOzetSatiriMetni(sonuc(hatalar = listOf("a", "b"))),
        )
        assertEquals(
            "Drive: 3 çekildi · 1 hata",
            driveOzetSatiriMetni(sonuc(cekilen = 3, hatalar = listOf("a"))),
        )
        assertEquals("Drive: 3 çekildi", driveOzetSatiriMetni(sonuc(cekilen = 3)))
        assertEquals("Drive güncel", driveOzetSatiriMetni(sonuc()))
    }

    @Test
    fun `ozet satiri uyari sayisini nokta ile ekler`() {
        assertEquals(
            "Drive güncel · 1 uyarı",
            driveOzetSatiriMetni(sonuc(uyarilar = listOf("a"))),
        )
        assertEquals(
            "Drive: 2 çekildi · 2 hata · 3 uyarı",
            driveOzetSatiriMetni(
                sonuc(cekilen = 2, hatalar = listOf("a", "b"), uyarilar = listOf("x", "y", "z")),
            ),
        )
        assertEquals("Drive güncel", driveOzetSatiriMetni(sonuc()))
    }

    @Test
    fun `hata yok metni uyari varken uyarili hale gelir`() {
        assertEquals("Hata yok", driveHataYokMetni(sonuc()))
        assertEquals(
            "Hata yok · Uyarılar var",
            driveHataYokMetni(sonuc(uyarilar = listOf("bir uyari"))),
        )
        assertEquals(
            "Hata yok",
            driveHataYokMetni(sonuc(hatalar = listOf("hata"), uyarilar = emptyList())),
        )
    }

    @Test
    fun `bilgi metni uyari listesini nokta ile birlestirir`() {
        assertEquals("uyari bir · uyari iki", driveUyariBilgiMetni(sonuc(uyarilar = listOf("uyari bir", "uyari iki"))))
        assertEquals("tek uyari", driveUyariBilgiMetni(sonuc(uyarilar = listOf("tek uyari"))))
        assertNull(driveUyariBilgiMetni(sonuc(hatalar = listOf("hata"), uyarilar = emptyList())))
        assertNull(driveUyariBilgiMetni(sonuc()))
    }

    @Test
    fun `satir bandi hatalari one alir ve ayri uyari bilgisini gostermez`() {
        assertEquals(
            "ilk hata (+1)",
            driveSatirBandiMetni(
                sonuc(hatalar = listOf("ilk hata", "ikinci hata"), uyarilar = listOf("ayri uyari")),
            ),
        )
        assertEquals("1 dosya atlandı", driveSatirBandiMetni(sonuc(atlanan = 1)))
    }

    @Test
    fun `satir bandi hata yokken uyari bilgisini gosterir`() {
        assertEquals(
            "uyari bir · uyari iki",
            driveSatirBandiMetni(sonuc(uyarilar = listOf("uyari bir", "uyari iki"))),
        )
        assertNull(driveSatirBandiMetni(sonuc()))
        assertNull(driveSatirBandiMetni(sonuc(cekilen = 2, yuklenen = 1)))
    }


    @Test
    fun `saat iki basamakli 24 saat biciminde doner`() {
        assertEquals("15:30", driveSaatMetni(ts(2026, Calendar.MARCH, 5, 15, 30)))
        assertEquals("00:00", driveSaatMetni(ts(2026, Calendar.MARCH, 5, 0, 0)))
        assertEquals("09:05", driveSaatMetni(ts(2026, Calendar.MARCH, 5, 9, 5)))
        assertEquals("23:59", driveSaatMetni(ts(2026, Calendar.MARCH, 5, 23, 59)))
    }

    @Test
    fun `saat metni hh mm duzeninde ve gunluk am pm eki tasimaz`() {
        val metin = driveSaatMetni(ts(2026, Calendar.JULY, 1, 14, 7))

        assertTrue("beklenen HH:mm idi: $metin", Regex("""^\d{2}:\d{2}$""").matches(metin))
        assertFalse(metin.contains("AM"))
        assertFalse(metin.contains("PM"))
        assertFalse(metin.contains("ÖÖ"))
        assertFalse(metin.contains("ÖS"))
        assertEquals("14:07", metin)
    }

    @Test
    fun `saat metni varsayilan zaman dilimine gore uretilir`() {
        val zaman = ts(2026, Calendar.APRIL, 10, 8, 30)
        val beklenen = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
            .let { fmt ->
                fmt.timeZone = TimeZone.getDefault()
                fmt.format(java.util.Date(zaman))
            }

        assertEquals(beklenen, driveSaatMetni(zaman))
        assertEquals("08:30", driveSaatMetni(zaman))
    }
}
