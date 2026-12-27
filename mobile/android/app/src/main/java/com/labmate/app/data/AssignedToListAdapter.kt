package com.labmate.app.data

import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * `todo_list[].assigned_to` tip köprüsü (§4.1 "KÖPRÜ (tip)").
 *
 * Masaüstünde alan `List<String>`; eski masaüstü kayıtlarında unvanlı
 * virgül-string olabiliyor (`panels_proje.py` — "eski: unvanlı virgül-string").
 * Typed alan olarak okunduğunda ham string `JsonSyntaxException` → proje
 * okunamaz hâle gelirdi; bu adaptör iki biçimi de yutar, yalnız yazar.
 */
class AssignedToListAdapter : TypeAdapter<CopyOnWriteArrayList<String>>() {

    override fun write(out: JsonWriter, value: CopyOnWriteArrayList<String>?) {
        if (value == null) {
            out.nullValue()
            return
        }
        out.beginArray()
        for (ad in value) out.value(ad)
        out.endArray()
    }

    override fun read(inp: JsonReader): CopyOnWriteArrayList<String> {
        val sonuc = CopyOnWriteArrayList<String>()
        when (inp.peek()) {
            JsonToken.NULL -> {
                inp.nextNull()
                return sonuc
            }
            JsonToken.BEGIN_ARRAY -> {
                inp.beginArray()
                while (inp.hasNext()) {
                    when (inp.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> sonuc.add(inp.nextString())
                        else -> inp.skipValue()
                    }
                }
                inp.endArray()
            }
            JsonToken.STRING -> {
                inp.nextString().split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { sonuc.add(it) }
            }
            else -> inp.skipValue()
        }
        return sonuc
    }
}
