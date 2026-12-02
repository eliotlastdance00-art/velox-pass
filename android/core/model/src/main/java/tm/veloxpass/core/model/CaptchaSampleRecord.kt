package tm.veloxpass.core.model

data class CaptchaSampleRecord(
    val id: String,
    val createdAtMs: Long,
    val source: String,
    val kind: CaptchaKindUi,
    val key: String,
    val rawShape: String,
    val imgPrefix: String,
    val fileName: String,
    val fileMagic: String,
    val byteSize: Int,
    val width: Int,
    val height: Int,
    val autoPred: String? = null,
    val autoConfidence: Float? = null,
    val componentCount: Int = 0,
    val rejectReason: String = "",
    val manualLabel: String = "",
    val serverVerdict: String = "unknown",
)
