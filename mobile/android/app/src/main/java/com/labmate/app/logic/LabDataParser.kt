package com.labmate.app.logic

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.io.StringReader

/**
 * Lightweight parser for lab instrument data (.xml, .tsv).
 * Avoids heavy external libraries by using native XmlPullParser.
 */
object LabDataParser {

    data class Measurement(
        val label: String,
        val value: Double,
        val unit: String = ""
    )

    /**
     * Parses TSV (Tab-Separated Values) data into a 2D list.
     */
    fun parseTsv(content: String): List<List<String>> {
        return content.lines()
            .filter { it.isNotBlank() }
            .map { it.split("\t") }
    }

    /**
     * Parses a generic XML data stream for measurement values.
     * Expects a structure similar to <record><label>X</label><value>Y</value><unit>Z</unit></record>
     */
    fun parseXml(inputStream: InputStream): List<Measurement> {
        val measurements = mutableListOf<Measurement>()
        val parser: XmlPullParser = try {
            val factory = XmlPullParserFactory.newInstance()
            factory.isNamespaceAware = false
            factory.newPullParser()
        } catch (e: Throwable) {
            // JVM fallback via reflection to avoid compile-time dependency in production code
            (Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser).apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            }
        }
        parser.setInput(inputStream, null)

        var eventType = parser.eventType
        var currentLabel = ""
        var currentValue = 0.0
        var currentUnit = ""
        var tag: String? = null

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text.trim()
                    if (text.isNotEmpty()) {
                        when (tag) {
                            "label" -> currentLabel = text
                            "value" -> currentValue = text.toDoubleOrNull() ?: 0.0
                            "unit" -> currentUnit = text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "record") {
                        measurements.add(Measurement(currentLabel, currentValue, currentUnit))
                        currentLabel = ""
                        currentValue = 0.0
                        currentUnit = ""
                    }
                    tag = null
                }
            }
            eventType = parser.next()
        }
        return measurements
    }
}
