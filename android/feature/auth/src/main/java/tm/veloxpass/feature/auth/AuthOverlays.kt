package tm.veloxpass.feature.auth

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.CaptchaKindUi
import tm.veloxpass.core.model.CaptchaPromptRequest
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.core.model.LicenseUiState

@Composable
fun CaptchaPromptDialog(
    prompt: CaptchaPromptRequest,
    title: String,
    hint: String,
    submitLabel: String,
    cancelLabel: String,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var code by remember(prompt.requestId) { mutableStateOf("") }
    val bitmap = remember(prompt.requestId) {
        runCatching {
            BitmapFactory.decodeByteArray(prompt.imagePngBytes, 0, prompt.imagePngBytes.size)
                ?.asImageBitmap()
        }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = CyberPalette.CardSurface,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                CyberStatusChip(
                    label = if (prompt.kind == CaptchaKindUi.BOOKING) "BOOKING" else "SEARCH",
                    color = CyberPalette.SkyAccent,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    border = BorderStroke(1.dp, CyberPalette.Cyan),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "CAPTCHA",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(6.dp),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Text("CAPTCHA PNG", color = CyberPalette.Obsidian)
                        }
                    }
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.trim() },
                    label = { Text(hint) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(code) },
                enabled = code.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            ) {
                Text(submitLabel, color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text(cancelLabel, color = CyberPalette.TextSecondary)
            }
        },
    )
}

@Composable
fun LicenseGateScreen(
    license: LicenseUiState,
    checking: Boolean,
    errorMessage: String?,
    currentLanguage: AppLanguage,
    title: String,
    copyIdLabel: String,
    refreshLabel: String,
    onLanguageChange: (AppLanguage) -> Unit,
    onRefresh: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    // Auto-poll every 8 seconds while device approval is pending
    LaunchedEffect(license.status) {
        if (license.status == LicenseStatusKind.PENDING || license.status == LicenseStatusKind.UNREGISTERED) {
            while (true) {
                delay(8_000L)
                onRefresh()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CyberPalette.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_vpass_mask),
                    contentDescription = null,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Text(
                    text = "V-PASS",
                    color = CyberPalette.Cyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AppLanguage.entries.forEach { lang ->
                    val selected = lang == currentLanguage
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) CyberPalette.Cyan.copy(alpha = 0.16f) else CyberPalette.CardSurface,
                        border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
                        modifier = Modifier.clickable { onLanguageChange(lang) },
                    ) {
                        Text(
                            text = lang.tag.uppercase(),
                            color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        CyberCard(
            borderColor = when (license.status) {
                LicenseStatusKind.BLOCKED -> CyberPalette.Coral.copy(alpha = 0.7f)
                else -> CyberPalette.Amber.copy(alpha = 0.6f)
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                CyberStatusChip(
                    label = license.status.name,
                    color = when (license.status) {
                        LicenseStatusKind.BLOCKED -> CyberPalette.Coral
                        else -> CyberPalette.Amber
                    },
                )
            }
            if (license.detail.isNotBlank()) {
                Text(
                    text = license.detail,
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = tm.veloxpass.core.designsystem.formatErrorBannerText(
                        androidx.compose.ui.platform.LocalContext.current,
                        errorMessage,
                    ),
                    color = CyberPalette.Coral,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = license.deviceId.ifBlank { "---" },
                    color = CyberPalette.Cyan,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(10.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(license.deviceId)) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(copyIdLabel, color = CyberPalette.Cyan)
                }
                Button(
                    onClick = onRefresh,
                    enabled = !checking,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                    modifier = Modifier.weight(1f),
                ) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = CyberPalette.Obsidian,
                        )
                    } else {
                        Text(refreshLabel, color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun StartupFailureScreen(
    errorDetail: String,
    retryLabel: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CyberPalette.Obsidian)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        CyberCard(borderColor = CyberPalette.Coral.copy(alpha = 0.7f)) {
            Text(
                text = stringResource(R.string.auth_engine_init_failed),
                color = CyberPalette.Coral,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = tm.veloxpass.core.designsystem.formatErrorBannerText(
                    androidx.compose.ui.platform.LocalContext.current,
                    errorDetail,
                ),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(retryLabel, color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun PermissionsOnboardingDialog(
    onOpenPermissions: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.perm_onboarding_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.perm_onboarding_desc),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            Button(
                onClick = onOpenPermissions,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            ) {
                Text(stringResource(R.string.perm_onboarding_open), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.perm_onboarding_later), color = CyberPalette.TextSecondary)
            }
        },
    )
}
