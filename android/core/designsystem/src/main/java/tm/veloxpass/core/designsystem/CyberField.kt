package tm.veloxpass.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Senior tactical input well:
 * - Clean 10sp uppercase micro-overline above (4dp spacing), zero M3 border-notch clutter
 * - Exact 48dp touch height, 10dp corner radius, 0.85dp hairline -> 1.25dp focus border + subtle halo
 * - Built-in prefix, trailing inline badge/unit, and tabular monospace option
 */
@Composable
fun CyberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    overlineRight: String? = null,
    overlineRightColor: Color = CyberPalette.TextMuted,
    prefix: String? = null,
    trailingBadge: String? = null,
    trailingBadgeColor: Color = CyberPalette.TextSecondary,
    isError: Boolean = false,
    monospace: Boolean = false,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
    fieldHeight: Dp = 48.dp,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val borderColor = when {
        isError -> CyberPalette.Coral
        focused -> CyberPalette.Cyan
        else -> CyberPalette.Hairline
    }
    val borderWidth = if (focused || isError) 1.25.dp else 0.85.dp
    val textStyle: TextStyle = if (monospace) {
        CyberPalette.MonoInput.copy(color = CyberPalette.TextPrimary)
    } else {
        MaterialTheme.typography.bodyLarge.copy(
            color = CyberPalette.TextPrimary,
            fontWeight = FontWeight.Medium,
        )
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (label.isNotBlank() || !overlineRight.isNullOrBlank()) {
            CyberFieldOverlineRow(
                label = label,
                isError = isError,
                focused = focused,
                overlineRight = overlineRight,
                overlineRightColor = overlineRightColor,
            )
        }
        CyberFieldInputWell(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            prefix = prefix,
            trailingBadge = trailingBadge,
            trailingBadgeColor = trailingBadgeColor,
            isError = isError,
            focused = focused,
            borderColor = borderColor,
            borderWidth = borderWidth,
            textStyle = textStyle,
            enabled = enabled,
            readOnly = readOnly,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            visualTransformation = visualTransformation,
            interactionSource = interactionSource,
            trailingIcon = trailingIcon,
            fieldHeight = fieldHeight,
        )
    }
}

@Composable
private fun CyberFieldOverlineRow(
    label: String,
    isError: Boolean,
    focused: Boolean,
    overlineRight: String?,
    overlineRightColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label.uppercase(),
            color = when {
                isError -> CyberPalette.Coral
                focused -> CyberPalette.Cyan
                else -> CyberPalette.TextSecondary
            },
            fontSize = 10.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.7.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!overlineRight.isNullOrBlank()) {
            Text(
                text = overlineRight,
                color = overlineRightColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun CyberFieldInputWell(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    prefix: String?,
    trailingBadge: String?,
    trailingBadgeColor: Color,
    isError: Boolean,
    focused: Boolean,
    borderColor: Color,
    borderWidth: Dp,
    textStyle: TextStyle,
    enabled: Boolean,
    readOnly: Boolean,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    visualTransformation: VisualTransformation,
    interactionSource: MutableInteractionSource,
    trailingIcon: (@Composable () -> Unit)?,
    fieldHeight: Dp,
) {
    val shape = RoundedCornerShape(10.dp)
    val haloMod = if (focused && !isError) {
        Modifier.border(3.dp, CyberPalette.Cyan.copy(alpha = 0.14f), RoundedCornerShape(11.dp))
    } else {
        Modifier
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(fieldHeight)
            .then(haloMod)
            .clip(shape)
            .background(if (focused) CyberPalette.Obsidian else CyberPalette.TerminalWell)
            .border(borderWidth, borderColor, shape)
            .padding(horizontal = 13.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!prefix.isNullOrBlank()) {
                Text(
                    text = prefix,
                    color = CyberPalette.Cyan,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(
                        text = placeholder,
                        color = CyberPalette.TextMuted,
                        style = textStyle.copy(color = CyberPalette.TextMuted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = enabled,
                    readOnly = readOnly,
                    singleLine = true,
                    textStyle = textStyle,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    visualTransformation = visualTransformation,
                    interactionSource = interactionSource,
                    cursorBrush = SolidColor(CyberPalette.Cyan),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!trailingBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = trailingBadgeColor.copy(alpha = 0.12f),
                    border = BorderStroke(0.75.dp, trailingBadgeColor.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = trailingBadge,
                        color = trailingBadgeColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
            trailingIcon?.invoke()
        }
    }
}

@Composable
fun CyberSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .background(CyberPalette.TerminalWell)
            .border(0.85.dp, CyberPalette.Hairline, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = CyberPalette.TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = CyberPalette.TextMuted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = CyberPalette.TextPrimary),
                cursorBrush = SolidColor(CyberPalette.Cyan),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            IconButton(
                onClick = { onValueChange("") },
                modifier = Modifier.size(24.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = null,
                    tint = CyberPalette.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
fun CyberClickableField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingTag: String? = null,
    trailingColor: Color = CyberPalette.Cyan,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (label.isNotBlank()) {
            Text(
                text = label.uppercase(),
                color = CyberPalette.TextSecondary,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.7.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val shape = RoundedCornerShape(10.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(shape)
                .background(CyberPalette.TerminalWell)
                .border(0.85.dp, CyberPalette.Hairline, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = value,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!trailingTag.isNullOrBlank()) {
                Text(
                    text = trailingTag,
                    color = trailingColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}
