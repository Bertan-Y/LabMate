package com.labmate.app.logic

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.labmate.app.data.SampleMaster
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.*
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object DataTransferService {

    fun exportToExcel(context: Context, samples: List<SampleMaster>, projectName: String): Boolean {
        val workbook = XSSFWorkbook()
        val sheet = workbook.createSheet("Numuneler")

        // Derive all dynamic keys
        val dynamicKeys = samples.flatMap { it.measurements.keys }.distinct().sorted()

        // Create Header Row
        val headerRow = sheet.createRow(0)
        val headers = mutableListOf("Kod", "Örnek Adı", "Açıklama", "Tip", "Tarih", "Miktar", "Birim", "Saklama Koşulu", "Lokasyon", "Toplayan")
        headers.addAll(dynamicKeys)

        headers.forEachIndexed { index, title ->
            headerRow.createCell(index).setCellValue(title)
        }

        // Fill Data Rows
        samples.forEachIndexed { index, sample ->
            val row = sheet.createRow(index + 1)
            row.createCell(0).setCellValue(sample.sampleCode)
            row.createCell(1).setCellValue(sample.description)
            row.createCell(2).setCellValue(sample.processNote ?: "-")
            row.createCell(3).setCellValue(sample.type ?: "-")
            row.createCell(4).setCellValue(sample.date)
            row.createCell(5).setCellValue(sample.amount)
            row.createCell(6).setCellValue(sample.unit)
            row.createCell(7).setCellValue(sample.storageEnvironment ?: "-")
            row.createCell(8).setCellValue(sample.location)
            row.createCell(9).setCellValue(sample.collector)

            dynamicKeys.forEachIndexed { dIndex, key ->
                row.createCell(headers.indexOf(key)).setCellValue(sample.measurements[key] ?: "-")
            }
        }

        // Save to Downloads
        val fileName = "LabMate_Export_${projectName.replace(" ", "_")}_${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmm"))}.xlsx"
        
        return try {
            val contentResolver = context.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                uri?.let {
                    contentResolver.openOutputStream(it)?.use { outputStream ->
                        workbook.write(outputStream)
                    }
                    workbook.close()
                    true
                } ?: false
            } else {
                // MediaStore.Downloads yalnizca API 29+ var (minSdk 26): API <= 28'de
                // alan erisimi NoSuchFieldError firlatir (Error = catch(Exception)'a yakalanmaz).
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                FileOutputStream(File(dir, fileName)).use { outputStream ->
                    workbook.write(outputStream)
                }
                workbook.close()
                true
            }
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
            false
        }
    }

    fun parseFileForPreview(context: Context, uri: Uri): List<List<String>> {
        val result = mutableListOf<List<String>>()
        val extension = context.contentResolver.getType(uri) ?: ""
        
        try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                if (uri.toString().endsWith(".csv") || extension.contains("csv")) {
                    BufferedReader(InputStreamReader(inputStream)).use { reader ->
                        var count = 0
                        while (count < 50) {
                            val line = reader.readLine() ?: break
                            // Simple CSV split (not handling escaped commas for now, but good enough for lab data)
                            result.add(line.split(",").map { it.trim().removeSurrounding("\"") })
                            count++
                        }
                    }
                } else {
                    // Excel
                    val workbook = XSSFWorkbook(inputStream)
                    val sheet = workbook.getSheetAt(0)
                    for (i in 0 until minOf(sheet.physicalNumberOfRows, 50)) {
                        val row = sheet.getRow(i) ?: continue
                        val rowData = mutableListOf<String>()
                        for (j in 0 until row.lastCellNum) {
                            val cell = row.getCell(j)
                            rowData.add(cell?.toString() ?: "")
                        }
                        result.add(rowData)
                    }
                    workbook.close()
                }
            }
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("Error", e.message ?: "Unknown Error", e)
        }
        return result
    }

    fun mapToSamples(
        rawData: List<List<String>>,
        headerRowIndex: Int,
        idColumnIndex: Int
    ): List<SampleMaster> {
        if (rawData.isEmpty() || headerRowIndex >= rawData.size) return emptyList()

        val headers = rawData[headerRowIndex]
        val samples = mutableListOf<SampleMaster>()

        for (i in (headerRowIndex + 1) until rawData.size) {
            val row = rawData[i]
            if (row.size <= idColumnIndex) continue

            val description = row.getOrNull(idColumnIndex) ?: "Yeni Numune"
            val measurements = java.util.concurrent.ConcurrentHashMap<String, String>()

            headers.forEachIndexed { index, header ->
                if (index != idColumnIndex && index < row.size) {
                    measurements[header] = row[index]
                }
            }

            samples.add(
                SampleMaster(
                    description = description,
                    measurements = measurements,
                    sampleCode = "IMP-" + java.util.UUID.randomUUID().toString().take(4).uppercase()
                )
            )
        }
        return samples
    }
}
