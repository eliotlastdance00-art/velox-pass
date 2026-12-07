package tm.veloxpass.feature.auth

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.CaptchaSampleRecord
import java.io.File

@Composable
fun CaptchaLabDialog(
    onDismiss: () -> Unit,
    viewModel: CaptchaLabViewModel = hiltViewModel(),
) {
    val samples by viewModel.samples.collectAsStateWithLifecycle()
    val autoEnabled by viewModel.autoEnabled.collectAsStateWithLifecycle()
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val copiedMsg = stringResource(R.string.captcha_lab_copied)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.captcha_lab_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            CaptchaLabBody(
                samples = samples,
                autoEnabled = autoEnabled,
                ui = ui,
                onToggleAuto = viewModel::toggleAutoSolver,
                onFetchOne = { viewModel.fetchBatch(1) },
                onFetchFive = { viewModel.fetchBatch(5) },
                onShareZip = {
                    viewModel.exportZip().onSuccess { shareZipFile(context, it) }
                },
                onCopyJson = {
                    copyJsonToClipboard(context, viewModel.exportJson(), copiedMsg)
                },
                onClear = viewModel::clearAll,
                readBytes = viewModel::readImageBytes,
                onSaveLabel = viewModel::saveLabel,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.captcha_lab_close), color = CyberPalette.Cyan)
            }
        },
    )
}

@Composable
private fun CaptchaLabBody(
    samples: List<CaptchaSampleRecord>,
    autoEnabled: Boolean,
    ui: CaptchaLabUiState,
    onToggleAuto: (Boolean) -> Unit,
    onFetchOne: () -> Unit,
    onFetchFive: () -> Unit,
    onShareZip: () -> Unit,
    onCopyJson: () -> Unit,
    onClear: () -> Unit,
    readBytes: (String) -> ByteArray?,
    onSaveLabel: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.captcha_lab_subtitle, samples.size),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.captcha_lab_auto_toggle),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
            )
            Switch(checked = autoEnabled, onCheckedChange = onToggleAuto)
        }
        ui.error?.let { ErrorBanner(it) }
        CaptchaLabActionRows(
            busy = ui.busy,
            progressLabel = ui.progressLabel,
            hasSamples = samples.isNotEmpty(),
            onFetchOne = onFetchOne,
            onFetchFive = onFetchFive,
            onShareZip = onShareZip,
            onCopyJson = onCopyJson,
            onClear = onClear,
        )
        if (samples.isEmpty()) {
            Text(
                text = stringResource(R.string.captcha_lab_empty),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 310.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(samples, key = { it.id }) { rec ->
                    CaptchaSampleCard(
                        rec = rec,
                        readBytes = readBytes,
                        onSaveLabel = { label -> onSaveLabel(rec.id, label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptchaLabActionRows(
    busy: Boolean,
    progressLabel: String?,
    hasSamples: Boolean,
    onFetchOne: () -> Unit,
    onFetchFive: () -> Unit,
    onShareZip: () -> Unit,
    onCopyJson: () -> Unit,
    onClear: () -> Unit,
) {
    val fiveText = if (busy && progressLabel != null) {
        progressLabel
    } else {
        stringResource(R.string.captcha_lab_fetch_five)
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TacticalPrimaryButton(
            text = stringResource(R.string.captcha_lab_fetch_one),
            onClick = onFetchOne,
            enabled = !busy,
            modifier = Modifier.weight(1f),
        )
        TacticalSecondaryButton(
            text = fiveText,
            onClick = onFetchFive,
            enabled = !busy,
            modifier = Modifier.weight(1f),
        )
    }
    if (hasSamples) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TacticalSecondaryButton(
                text = stringResource(R.string.captcha_lab_share_zip),
                onClick = onShareZip,
                modifier = Modifier.weight(1f),
            )
            TacticalSecondaryButton(
                text = stringResource(R.string.captcha_lab_copy_json),
                onClick = onCopyJson,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear) {
                Text(stringResource(R.string.captcha_lab_clear), color = CyberPalette.Amber)
            }
        }
    }
}

@Composable
private fun CaptchaSampleCard(
    rec: CaptchaSampleRecord,
    readBytes: (String) -> ByteArray?,
    onSaveLabel: (String) -> Unit,
) {
    var labelInput by remember(rec.id, rec.manualLabel) { mutableStateOf(rec.manualLabel) }
    val bmp = remember(rec.fileName) {
        runCatching {
            val raw = readBytes(rec.fileName) ?: return@runCatching null
            BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap()
        }.getOrNull()
    }
    val confStr = rec.autoConfidence?.let { "${(it * 100).toInt()}%" } ?: "-"
    val dims = "${rec.fileMagic} ${rec.width}x${rec.height} (${rec.byteSize}B)"
    val modelLine = "pred=${rec.autoPred ?: "null"} ($confStr) comps=${rec.componentCount} · ${rec.rejectReason}"
    val keyLine = "${rec.source}/${rec.kind.name} · ${rec.serverVerdict} · ${rec.imgPrefix}"

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.Obsidian,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.White,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                    )
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Decode failed (${rec.fileMagic})", color = Color.DarkGray)
                    }
                }
            }
            Text(
                text = dims,
                color = CyberPalette.Cyan,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            )
            Text(
                text = modelLine,
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            )
            Text(
                text = keyLine,
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CyberField(
                    value = labelInput,
                    onValueChange = { labelInput = it.take(12) },
                    label = stringResource(R.string.captcha_lab_label_hint),
                    monospace = true,
                    modifier = Modifier.weight(1f),
                )
                val isSaved = labelInput.isNotBlank() && labelInput == rec.manualLabel
                TextButton(
                    onClick = { onSaveLabel(labelInput) },
                    enabled = labelInput.isNotBlank() && !isSaved,
                ) {
                    Text(
                        text = stringResource(
                            if (isSaved) R.string.captcha_lab_saved else R.string.captcha_lab_save,
                        ),
                        color = if (isSaved) CyberPalette.Cyan else CyberPalette.Emerald,
                    )
                }
            }
        }
    }
}

private fun shareZipFile(context: Context, zipFile: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zipFile)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "application/zip"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, zipFile.name))
}

private fun copyJsonToClipboard(context: Context, text: String, toast: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("velox_captcha_json", text))
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}
