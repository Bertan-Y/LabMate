package com.labmate.app.logic

import com.labmate.app.data.CellData
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import kotlin.system.measureNanoTime
import kotlin.system.measureTimeMillis

class PerformanceBenchmarkSuite {

    @Test
    fun runAllBenchmarks() {
        println("======================================================================")
        println("        LABMATE ANDROID PERFORMANCE & STRESS TEST BENCHMARK SUITE      ")
        println("======================================================================")

        runCryptoBenchmark()
        runFormulaEngineBenchmark()
        runAnomalyDetectorBenchmark()
        runParserBenchmark()

        println("======================================================================")
    }

    private fun runCryptoBenchmark() {
        println("\n--- 1. Cryptography (AES-256-GCM) Benchmark ---")
        val key = ByteArray(32).apply { SecureRandom().nextBytes(this) }

        // Test payload sizes: 1KB, 100KB, 1MB
        val sizes = listOf(
            "1KB" to 1024,
            "100KB" to 100 * 1024,
            "1MB" to 1024 * 1024
        )

        for ((sizeStr, size) in sizes) {
            val data = ByteArray(size).apply { SecureRandom().nextBytes(this) }

            // Warm-up
            val warmUp = EncryptionManager.encrypt(data, key)
            EncryptionManager.decrypt(warmUp, key)

            // Benchmark iterations
            val iterations = when (sizeStr) {
                "1KB" -> 100
                "100KB" -> 10
                else -> 3
            }

            var totalEncryptTime = 0L
            var totalDecryptTime = 0L
            var encryptedLength = 0

            for (i in 0 until iterations) {
                var enc = ""
                val tEnc = measureNanoTime {
                    enc = EncryptionManager.encrypt(data, key)
                }
                encryptedLength = enc.length
                val tDec = measureNanoTime {
                    EncryptionManager.decrypt(enc, key)
                }
                totalEncryptTime += tEnc
                totalDecryptTime += tDec
            }

            val avgEncMs = (totalEncryptTime / iterations) / 1_000_000.0
            val avgDecMs = (totalDecryptTime / iterations) / 1_000_000.0
            val throughput = (size * iterations / (totalEncryptTime / 1_000_000_000.0)) / (1024.0 * 1024.0)

            println("Payload size: $sizeStr | Iterations: $iterations")
            println("  - Average Encryption: %.3f ms".format(avgEncMs))
            println("  - Average Decryption: %.3f ms".format(avgDecMs))
            println("  - Encrypted Base64 Output Length: $encryptedLength characters")
            println("  - Throughput (Encryption): %.2f MB/s".format(throughput))
        }
    }

    private fun runFormulaEngineBenchmark() {
        println("\n--- 2. FormulaEngine Large Scale Calculation Benchmark ---")

        // Construct 1000 rows by 26 columns grid
        val grid = List(1000) { rowIndex ->
            List(26) { colIndex ->
                CellData(
                    value = "${rowIndex + colIndex}"
                )
            }
        }

        // Test normal range SUM
        val sumTime = measureTimeMillis {
            val result = FormulaEngine.evaluate("=SUM(A1:Z1000)", grid)
            assert(!result.contains("ERROR"))
        }

        // Test reversed range AVERAGE
        val avgTime = measureTimeMillis {
            val result = FormulaEngine.evaluate("=AVERAGE(Z1000:A1)", grid)
            assert(!result.contains("ERROR"))
        }

        // Stress test: running 100 evaluations
        val iterations = 100
        val stressTime = measureTimeMillis {
            for (i in 0 until iterations) {
                FormulaEngine.evaluate("=SUM(A1:J50)", grid)
            }
        }

        println("Grid Size: 1000 x 26 Cells")
        println("  - SUM(A1:Z1000) (26,000 cells evaluation): $sumTime ms")
        println("  - AVERAGE(Z1000:A1) (Reversed range evaluation): $avgTime ms")
        println("  - Stress test (100 runs of SUM(A1:J50)): $stressTime ms (Average: %.3f ms/run)".format(stressTime / iterations.toDouble()))
    }

    private fun runAnomalyDetectorBenchmark() {
        println("\n--- 3. AnomalyDetector Z-Score Benchmark ---")

        // Build a large CSV dataset with 10,000 rows, 3 columns
        // Let's inject 5 anomalies
        val csvBuilder = StringBuilder()
        val numRows = 10000
        val anomaliesToInject = setOf(100, 500, 2000, 5000, 8000)

        for (i in 0 until numRows) {
            val v1 = if (i in anomaliesToInject) 999.0 else 10.0 + (i % 5)
            val v2 = 20.0 + (i % 3)
            val v3 = if (i in anomaliesToInject) -999.0 else 5.0 + (i % 2)
            csvBuilder.append("$v1,$v2,$v3\n")
        }
        val csvData = csvBuilder.toString()

        var detectedCount = 0
        val detectTime = measureTimeMillis {
            val anomalies = AnomalyDetector.detectAnomalies(csvData, "csv")
            detectedCount = anomalies.size
        }

        println("Data Size: 10,000 rows, 3 columns (30,000 values)")
        println("  - Time taken to detect anomalies: $detectTime ms")
        println("  - Outliers/Anomalies Detected: $detectedCount")
    }

    private fun runParserBenchmark() {
        println("\n--- 4. LabDataParser & BibParser Benchmarks ---")

        // A. TSV Parser
        val tsvBuilder = StringBuilder()
        for (i in 0 until 5000) {
            tsvBuilder.append("LABEL_$i\t${i * 1.5}\tUnit_$i\n")
        }
        val tsvData = tsvBuilder.toString()

        var tsvRows = 0
        val tsvTime = measureTimeMillis {
            val result = LabDataParser.parseTsv(tsvData)
            tsvRows = result.size
        }

        // B. XML Parser (Using standard XML pull parser)
        val xmlBuilder = StringBuilder()
        xmlBuilder.append("<records>")
        for (i in 0 until 500) {
            xmlBuilder.append("<record><label>M_$i</label><value>${i * 2.3}</value><unit>mg</unit></record>")
        }
        xmlBuilder.append("</records>")
        val xmlData = xmlBuilder.toString()

        var xmlMeasurementsCount = 0
        val xmlTime = measureTimeMillis {
            val stream = ByteArrayInputStream(xmlData.toByteArray(StandardCharsets.UTF_8))
            val result = LabDataParser.parseXml(stream)
            xmlMeasurementsCount = result.size
        }

        // C. BibTeX Parser
        val bibBuilder = StringBuilder()
        for (i in 0 until 500) {
            bibBuilder.append("""
                @article{key_$i,
                  author = {Yazar, Ahmet and Doe, John},
                  title = {Muthis Bir Laboratuvar Makalesi Sayi $i},
                  year = {2026},
                  journal = {Journal of Modern Labmate},
                  volume = {$i}
                }
            """.trimIndent()).append("\n\n")
        }
        val bibData = bibBuilder.toString()

        var bibEntriesCount = 0
        val bibTime = measureTimeMillis {
            val result = BibParser.parse(bibData)
            bibEntriesCount = result.size
        }

        println("Parser Benchmarks:")
        println("  - TSV Parser (5,000 rows): $tsvTime ms (Parsed rows: $tsvRows)")
        println("  - XML Parser (500 records): $xmlTime ms (Parsed measurements: $xmlMeasurementsCount)")
        println("  - BibTeX Parser (500 entries): $bibTime ms (Parsed citations: $bibEntriesCount)")
    }
}
