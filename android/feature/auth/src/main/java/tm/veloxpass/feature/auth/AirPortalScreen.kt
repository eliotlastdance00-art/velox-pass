package tm.veloxpass.feature.auth

import android.content.Context
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R

@Composable
internal fun AirPortalContent(
    activeMode: AirPortalMode,
    isLoading: Boolean,
    pageProgress: Int,
    onBack: () -> Unit,
    onReload: () -> Unit,
    onSwitchMode: (AirPortalMode) -> Unit,
    onDone: () -> Unit,
    onCreateWebView: (Context) -> WebView,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CyberPalette.Obsidian)
            .systemBarsPadding(),
    ) {
        AirPortalTopBar(onBack = onBack, onReload = onReload, onDone = onDone)
        PortalModeSwitcher(activeMode = activeMode, onSwitchMode = onSwitchMode)
        if (isLoading) {
            LinearProgressIndicator(
                progress = { pageProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = CyberPalette.Cyan,
                trackColor = CyberPalette.CardSurface,
            )
        }
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = onCreateWebView,
        )
    }
}

@Composable
private fun AirPortalTopBar(
    onBack: () -> Unit,
    onReload: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CyberPalette.CardSurface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                tint = CyberPalette.TextPrimary,
            )
        }
        Text(
            text = stringResource(R.string.auth_air_portal_title),
            color = CyberPalette.TextPrimary,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onReload, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                tint = CyberPalette.TextSecondary,
            )
        }
        Button(
            onClick = onDone,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = CyberPalette.Cyan,
                contentColor = CyberPalette.Obsidian,
            ),
        ) {
            Text(
                text = stringResource(R.string.auth_air_portal_done),
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun PortalModeSwitcher(
    activeMode: AirPortalMode,
    onSwitchMode: (AirPortalMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CyberPalette.CardSurface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PortalTabChip(
            label = stringResource(R.string.auth_air_tab_register),
            selected = activeMode == AirPortalMode.REGISTER,
            onClick = { onSwitchMode(AirPortalMode.REGISTER) },
            modifier = Modifier.weight(1f),
        )
        PortalTabChip(
            label = stringResource(R.string.auth_air_tab_login),
            selected = activeMode == AirPortalMode.LOGIN_OR_RESET,
            onClick = { onSwitchMode(AirPortalMode.LOGIN_OR_RESET) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PortalTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) CyberPalette.Cyan else CyberPalette.Hairline,
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) CyberPalette.Cyan.copy(alpha = 0.12f) else CyberPalette.Obsidian,
            contentColor = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
        ),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
