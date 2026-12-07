package tm.veloxpass.core.data

import android.content.Context
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import tm.veloxpass.core.model.CaptchaKindUi
import tm.veloxpass.core.model.CaptchaSampleRecord
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CaptchaDatasetStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lock = Any()
    private val bridgeCaptureEnabled = AtomicBoolean(false)
    private val storeDir: File by lazy {
        File(context.filesDir, DATASET_DIR).apply { mkdirs() }
    }
    private val manifestFile: File by lazy { File(storeDir, MANIFEST_FILE) }

    private val _samples = MutableStateFlow<List<CaptchaSampleRecord>>(loadFromDisk())
    val samples: StateFlow<List<CaptchaSampleRecord>> = _samples.asStateFlow()

    internal fun setBridgeCaptureEnabled(enabled: Boolean) {
        bridgeCaptureEnabled.set(enabled)
    }

    internal fun isBridgeCaptureEnabled(): Boolean = bridgeCaptureEnabled.get()

    internal fun recordChallenge(
        source: String,
        kind: CaptchaKindUi,
        key: String,
        rawShape: String,
        imgPrefix: String,
        imageBytes: ByteArray,
        report: CaptchaSolveReport,
    ): CaptchaSampleRecord {
        val (magic, ext) = detectFormat(imageBytes, imgPrefix)
        val id = UUID.randomUUID().toString().take(12)
        val fileName = "${System.currentTimeMillis()}_$id.$ext"
        val rec = CaptchaSampleRecord(
            id = id,
            createdAtMs = System.currentTimeMillis(),
            source = source,
            kind = kind,
            key = key,
            rawShape = rawShape,
            imgPrefix = imgPrefix,
            fileName = fileName,
            fileMagic = magic,
            byteSize = imageBytes.size,
            width = report.width,
            height = report.height,
            autoPred = report.prediction,
            autoConfidence = report.minConfidence,
            componentCount = report.componentCount,
            rejectReason = report.rejectReason,
        )
        synchronized(lock) {
            runCatching { File(storeDir, fileName).writeBytes(imageBytes) }
            val updated = (listOf(rec) + _samples.value).take(MAX_SAMPLES)
            val keptFiles = updated.mapTo(HashSet()) { it.fileName }
            cleanupOrphans(keptFiles)
            saveToDisk(updated)
            _samples.value = updated
        }
        return rec
    }

    fun updateManualLabel(id: String, label: String) {
        val clean = label.trim()
        synchronized(lock) {
            val updated = _samples.value.map {
                if (it.id == id) it.copy(manualLabel = clean) else it
            }
            saveToDisk(updated)
            _samples.value = updated
        }
    }

    fun updateVerdictByKey(key: String, verdict: String, manualLabel: String? = null) {
        if (key.isBlank()) return
        synchronized(lock) {
            val updated = _samples.value.map { rec ->
                if (rec.key == key) {
                    rec.copy(
                        serverVerdict = verdict,
                        manualLabel = manualLabel?.takeIf { it.isNotBlank() } ?: rec.manualLabel,
                    )
                } else {
                    rec
                }
            }
            saveToDisk(updated)
            _samples.value = updated
        }
    }

    fun readImageBytes(fileName: String): ByteArray? {
        if (fileName.isBlank()) return null
        val file = File(storeDir, fileName)
        return if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
    }

    fun exportZipFile(): File {
        val exportDir = File(context.cacheDir, EXPORT_DIR).apply { mkdirs() }
        val zipFile = File(exportDir, "velox_captcha_dataset_${System.currentTimeMillis()}.zip")
        val snapshot = _samples.value
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            val manifestBytes = buildJsonLines(snapshot, includeBase64 = false).toByteArray(Charsets.UTF_8)
            zos.putNextEntry(ZipEntry("manifest.jsonl"))
            zos.write(manifestBytes)
            zos.closeEntry()

            for (rec in snapshot) {
                val bytes = readImageBytes(rec.fileName) ?: continue
                zos.putNextEntry(ZipEntry("images/${rec.fileName}"))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return zipFile
    }

    fun exportJsonSummary(maxInlineSamples: Int = 8): String =
        buildJsonLines(_samples.value.take(maxInlineSamples), includeBase64 = true)

    fun clearAll() {
        synchronized(lock) {
            storeDir.listFiles()?.forEach { it.delete() }
            _samples.value = emptyList()
        }
    }

    private fun buildJsonLines(records: List<CaptchaSampleRecord>, includeBase64: Boolean): String =
        records.joinToString("\n") { rec ->
            val obj = rec.toJson()
            if (includeBase64) {
                val bytes = readImageBytes(rec.fileName)
                if (bytes != null) {
                    obj.put("imageBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                }
            }
            obj.toString()
        }

    private fun cleanupOrphans(keptFiles: Set<String>) {
        storeDir.listFiles()?.forEach { f ->
            if (f.name != MANIFEST_FILE && f.name !in keptFiles) {
                f.delete()
            }
        }
    }

    private fun loadFromDisk(): List<CaptchaSampleRecord> {
        if (!manifestFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(manifestFile.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    add(arr.getJSONObject(i).toRecord())
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveToDisk(records: List<CaptchaSampleRecord>) {
        val arr = JSONArray()
        records.forEach { arr.put(it.toJson()) }
        runCatching { manifestFile.writeText(arr.toString(), Charsets.UTF_8) }
    }

    private fun detectFormat(bytes: ByteArray, imgPrefix: String): Pair<String, String> {
        if (bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            return "PNG" to "png"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return "JPEG" to "jpg"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte()
        ) {
            return "GIF" to "gif"
        }
        if (bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
            bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray())
        ) {
            return "WEBP" to "webp"
        }
        val prefix = imgPrefix.lowercase()
        val head = bytes.take(16).toByteArray().decodeToString().lowercase()
        if (prefix.contains("svg") || head.contains("<svg") || head.contains("<?xml")) {
            return "SVG" to "svg"
        }
        return "BIN" to "bin"
    }

    private companion object {
        const val DATASET_DIR = "captcha_dataset"
        const val EXPORT_DIR = "captcha_exports"
        const val MANIFEST_FILE = "records.json"
        const val MAX_SAMPLES = 150
    }
}

private fun CaptchaSampleRecord.toJson(): JSONObject = JSONObject().apply {
    put("id", id)
    put("createdAtMs", createdAtMs)
    put("source", source)
    put("kind", kind.name)
    put("key", key)
    put("rawShape", rawShape)
    put("imgPrefix", imgPrefix)
    put("fileName", fileName)
    put("fileMagic", fileMagic)
    put("byteSize", byteSize)
    put("width", width)
    put("height", height)
    put("autoPred", autoPred ?: JSONObject.NULL)
    put("autoConfidence", autoConfidence?.toDouble() ?: JSONObject.NULL)
    put("componentCount", componentCount)
    put("rejectReason", rejectReason)
    put("manualLabel", manualLabel)
    put("serverVerdict", serverVerdict)
}

private fun JSONObject.toRecord(): CaptchaSampleRecord {
    val kindName = optString("kind", CaptchaKindUi.SEARCH.name)
    val kind = CaptchaKindUi.entries.firstOrNull { it.name == kindName } ?: CaptchaKindUi.SEARCH
    val pred = if (isNull("autoPred")) null else optString("autoPred").takeIf { it.isNotBlank() }
    val conf = if (isNull("autoConfidence")) null else optDouble("autoConfidence").toFloat()
    return CaptchaSampleRecord(
        id = optString("id"),
        createdAtMs = optLong("createdAtMs"),
        source = optString("source", "bridge"),
        kind = kind,
        key = optString("key"),
        rawShape = optString("rawShape"),
        imgPrefix = optString("imgPrefix"),
        fileName = optString("fileName"),
        fileMagic = optString("fileMagic", "BIN"),
        byteSize = optInt("byteSize"),
        width = optInt("width"),
        height = optInt("height"),
        autoPred = pred,
        autoConfidence = conf,
        componentCount = optInt("componentCount"),
        rejectReason = optString("rejectReason"),
        manualLabel = optString("manualLabel"),
        serverVerdict = optString("serverVerdict", "unknown"),
    )
}
