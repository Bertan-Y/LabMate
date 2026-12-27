package com.labmate.app.editor.calc.logic

data class FunctionInfo(
    val name: String,
    val category: String,
    val description: String,
    val syntax: String,
    val args: List<ArgumentInfo>
)

data class ArgumentInfo(
    val name: String,
    val description: String,
    val optional: Boolean = false
)

object FunctionLibrary {
    val categories = listOf(
        "Tümü", "Matematik", "İstatistik", "Metin", "Mantıksal", "Tarih & Saat", "Arama", "Finansal", "Bilgi"
    )

    val functions = listOf(
        FunctionInfo("SUM", "Matematik", "Belirtilen sayıların toplamını döndürür.", "SUM(sayı1; [sayı2]; ...)", listOf(
            ArgumentInfo("sayı1", "Toplanacak ilk sayı veya aralık."),
            ArgumentInfo("sayı2", "Toplanacak ek sayılar veya aralıklar.", true)
        )),
        FunctionInfo("AVERAGE", "İstatistik", "Sayıların aritmetik ortalamasını döndürür.", "AVERAGE(sayı1; [sayı2]; ...)", listOf(
            ArgumentInfo("sayı1", "Ortalaması alınacak ilk sayı."),
            ArgumentInfo("sayı2", "Ek sayılar.", true)
        )),
        FunctionInfo("IF", "Mantıksal", "Mantıksal bir sınama yapar.", "IF(sınama; doğruysa; [yanlışsa])", listOf(
            ArgumentInfo("sınama", "Mantıksal sınama (örn. A1>10)"),
            ArgumentInfo("doğruysa", "Sınama doğruysa döndürülecek değer."),
            ArgumentInfo("yanlışsa", "Sınama yanlışsa döndürülecek değer.", true)
        )),
        FunctionInfo("MIN", "İstatistik", "Değer kümesindeki en küçük sayıyı döndürür.", "MIN(sayı1; [sayı2]; ...)", listOf(
            ArgumentInfo("sayı1", "Değer kümesi."),
            ArgumentInfo("sayı2", "Ek değerler.", true)
        )),
        FunctionInfo("MAX", "İstatistik", "Değer kümesindeki en büyük sayıyı döndürür.", "MAX(sayı1; [sayı2]; ...)", listOf(
            ArgumentInfo("sayı1", "Değer kümesi."),
            ArgumentInfo("sayı2", "Ek değerler.", true)
        )),
        FunctionInfo("ABS", "Matematik", "Bir sayının mutlak değerini döndürür.", "ABS(sayı)", listOf(
            ArgumentInfo("sayı", "Mutlak değeri istenen gerçek sayı.")
        )),
        FunctionInfo("SQRT", "Matematik", "Bir sayının karekökünü döndürür.", "SQRT(sayı)", listOf(
            ArgumentInfo("sayı", "Karekökü istenen pozitif gerçek sayı.")
        )),
        FunctionInfo("ROUND", "Matematik", "Bir sayıyı belirtilen sayıda basamağa yuvarlar.", "ROUND(sayı; basamaklar)", listOf(
            ArgumentInfo("sayı", "Yuvarlanacak sayı."),
            ArgumentInfo("basamaklar", "Kaç basamağa yuvarlanacağı.")
        )),
        FunctionInfo("LEN", "Metin", "Metin dizesindeki karakter sayısını döndürür.", "LEN(metin)", listOf(
            ArgumentInfo("metin", "Karakter sayısı bulunacak metin.")
        )),
        FunctionInfo("UPPER", "Metin", "Metni büyük harfe dönüştürür.", "UPPER(metin)", listOf(
            ArgumentInfo("metin", "Büyük harf yapılacak metin.")
        )),
        FunctionInfo("LOWER", "Metin", "Metni küçük harfe dönüştürür.", "LOWER(metin)", listOf(
            ArgumentInfo("metin", "Küçük harf yapılacak metin.")
        ))
    )
}
