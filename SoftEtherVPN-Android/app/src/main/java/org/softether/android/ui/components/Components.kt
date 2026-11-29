package org.softether.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.softether.android.R
import org.softether.android.ui.theme.AppSpace
import org.softether.android.ui.theme.AppType
import org.softether.android.ui.theme.LocalAppColors

// Shared building blocks of the redesign. Every screen composes these; a screen
// may lay them out differently but may not invent a second button, field or
// section header with its own dimensions.

@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = LocalAppColors.current
    Column(modifier = modifier.fillMaxWidth().background(c.surface)) {
        Row(
            modifier = Modifier
                .statusBarsPadding()
                .heightIn(min = AppSpace.topBar)
                .fillMaxWidth()
                .padding(start = if (onBack != null) AppSpace.xs else AppSpace.screenH),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(AppSpace.touch)) {
                    Icon(
                        painterResource(R.drawable.ic_ui_back),
                        contentDescription = "Back",
                        tint = c.inkSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
        HorizontalDivider(thickness = 1.dp, color = c.border)
    }
}

@Composable
fun TopBarAction(
    icon: Painter,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tint: Color = LocalAppColors.current.inkSecondary,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(AppSpace.touch)
            .semantics { contentDescription = description },
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = LocalAppColors.current.border) {
    HorizontalDivider(modifier = modifier, thickness = 1.dp, color = color)
}

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalAppColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text.uppercase(),
            style = AppType.overline,
            color = c.inkMuted,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
fun StatusDot(color: Color, size: Dp = 8.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
fun StatusLine(
    color: Color,
    label: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
) {
    val c = LocalAppColors.current
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color)
        Spacer(Modifier.width(AppSpace.s))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = c.ink,
        )
        if (detail != null) {
            Spacer(Modifier.width(AppSpace.s))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = c.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// Two-column technical fact: label stays muted and small, the value is the thing
// the eye scans. Long values wrap instead of being clipped.
@Composable
fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    mono: Boolean = true,
    valueColor: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalAppColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 36.dp)
            .padding(vertical = AppSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = c.inkSecondary,
            modifier = Modifier.width(124.dp),
        )
        Text(
            text = value,
            style = if (mono) AppType.mono else MaterialTheme.typography.bodyMedium,
            color = valueColor ?: c.ink,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Spacer(Modifier.width(AppSpace.s))
            trailing()
        }
    }
}

@Composable
fun Metric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueColor: Color? = null,
) {
    val c = LocalAppColors.current
    Column(modifier = modifier) {
        Text(label.uppercase(), style = AppType.overline, color = c.inkMuted)
        Spacer(Modifier.height(AppSpace.xs))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = AppType.numeric,
                color = valueColor ?: c.ink,
                maxLines = 1,
            )
            if (unit != null) {
                Spacer(Modifier.width(AppSpace.xs))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
    }
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = AppType.mono,
    color: Color = LocalAppColors.current.ink,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text = text,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = if (maxLines == 1) TextOverflow.Ellipsis else TextOverflow.Clip,
    )
}

enum class ButtonVariant { Primary, Secondary, Quiet, Destructive }

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    variant: ButtonVariant = ButtonVariant.Primary,
    leadingIcon: Painter? = null,
) {
    val c = LocalAppColors.current
    val content: @Composable RowScope.() -> Unit = {
        if (leadingIcon != null) {
            Icon(
                painter = leadingIcon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(AppSpace.s))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    when (variant) {
        ButtonVariant.Primary -> Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(AppSpace.button),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = c.accentFill,
                contentColor = c.onAccent,
                disabledContainerColor = c.accentFill.copy(alpha = 0.30f),
                disabledContentColor = c.onAccent.copy(alpha = 0.70f),
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
            content = content,
        )

        ButtonVariant.Destructive -> Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(AppSpace.button),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = c.danger,
                contentColor = Color.White,
                disabledContainerColor = c.danger.copy(alpha = 0.30f),
                disabledContentColor = Color.White.copy(alpha = 0.70f),
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
            content = content,
        )

        ButtonVariant.Secondary -> OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(AppSpace.button),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, if (enabled) c.borderStrong else c.border),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = c.ink,
                disabledContentColor = c.inkMuted.copy(alpha = 0.6f),
            ),
            content = content,
        )

        ButtonVariant.Quiet -> TextButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = AppSpace.touch),
            colors = ButtonDefaults.textButtonColors(
                contentColor = c.accent,
                disabledContentColor = c.inkMuted,
            ),
            content = content,
        )
    }
}

@Composable
fun fieldColors(): TextFieldColors {
    val c = LocalAppColors.current
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.ink,
        unfocusedTextColor = c.ink,
        disabledTextColor = c.inkMuted,
        cursorColor = c.accent,
        focusedBorderColor = c.focus,
        unfocusedBorderColor = c.border,
        disabledBorderColor = c.border,
        errorBorderColor = c.danger,
        focusedContainerColor = c.surface,
        unfocusedContainerColor = c.surface,
        disabledContainerColor = c.surfaceAlt,
        errorContainerColor = c.surface,
        focusedLabelColor = c.accent,
        unfocusedLabelColor = c.inkMuted,
        disabledLabelColor = c.inkMuted,
        errorLabelColor = c.danger,
        focusedSupportingTextColor = c.inkMuted,
        unfocusedSupportingTextColor = c.inkMuted,
        errorSupportingTextColor = c.danger,
        focusedPlaceholderColor = c.inkMuted,
        unfocusedPlaceholderColor = c.inkMuted,
        errorCursorColor = c.danger,
    )
}

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    error: String? = null,
    hint: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = LocalAppColors.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        isError = error != null,
        supportingText = when {
            error != null -> {
                { Text(error) }
            }

            hint != null -> {
                { Text(hint) }
            }

            else -> null
        },
        singleLine = singleLine,
        minLines = minLines,
        textStyle = if (mono) AppType.mono else MaterialTheme.typography.bodyLarge.copy(color = c.ink),
        shape = MaterialTheme.shapes.medium,
        colors = fieldColors(),
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        trailingIcon = trailing,
    )
}

@Composable
fun ChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    val c = LocalAppColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = AppSpace.s, vertical = AppSpace.m)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .border(
                    width = 1.5.dp,
                    color = if (selected) c.accent else c.borderStrong,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(c.accent))
            }
        }
        Spacer(Modifier.width(AppSpace.m))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) c.ink else c.inkMuted,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
            }
        }
    }
}

@Composable
fun SegmentedFilter(
    options: List<Pair<String, Int>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalAppColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(c.surfaceAlt)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, (label, count) ->
            val selected = i == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (selected) c.surface else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) c.accent else c.inkSecondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(AppSpace.xs))
                    Text(
                        text = count.toString(),
                        style = AppType.monoSmall,
                        color = if (selected) c.accent else c.inkMuted,
                    )
                }
            }
        }
    }
}

@Composable
fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
) {
    val c = LocalAppColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = AppSpace.m)
            .heightIn(min = AppSpace.touch),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = AppSpace.m)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) c.ink else c.inkMuted,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkMuted,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onAccent,
                checkedTrackColor = c.accentFill,
                checkedBorderColor = c.accentFill,
                uncheckedThumbColor = c.inkMuted,
                uncheckedTrackColor = c.surfaceAlt,
                uncheckedBorderColor = c.borderStrong,
            ),
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = LocalAppColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = AppSpace.xxl),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        Spacer(Modifier.height(AppSpace.xs))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = c.inkSecondary)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AppSpace.l))
            AppButton(actionLabel, onAction, variant = ButtonVariant.Secondary)
        }
    }
}

enum class NoticeTone { Info, Success, Warning, Danger }

@Composable
fun NoticeBanner(
    tone: NoticeTone,
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = LocalAppColors.current
    val (fg, bg, icon) = when (tone) {
        NoticeTone.Info -> Triple(c.accent, c.accentSubtle, R.drawable.ic_ui_diagnostics)
        NoticeTone.Success -> Triple(c.success, c.successSubtle, R.drawable.ic_ui_check)
        NoticeTone.Warning -> Triple(c.warning, c.warningSubtle, R.drawable.ic_ui_warning)
        NoticeTone.Danger -> Triple(c.danger, c.dangerSubtle, R.drawable.ic_ui_warning)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(bg)
            .padding(horizontal = AppSpace.m, vertical = AppSpace.m),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp).padding(top = 2.dp),
        )
        Spacer(Modifier.width(AppSpace.s))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
            )
            if (body != null) {
                Spacer(Modifier.height(AppSpace.xxs))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.inkSecondary,
                )
            }
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(AppSpace.s))
            TextButton(
                onClick = onAction,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = fg)
            }
        }
    }
}

@Composable
fun AppDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    destructive: Boolean = false,
    dismissLabel: String = "Cancel",
    content: @Composable () -> Unit,
) {
    val c = LocalAppColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = c.surface,
        titleContentColor = c.ink,
        textContentColor = c.inkSecondary,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = content,
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                Text(
                    confirmLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (!confirmEnabled) c.inkMuted else if (destructive) c.danger else c.accent,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, style = MaterialTheme.typography.labelLarge, color = c.inkSecondary)
            }
        },
    )
}

@Composable
fun AppMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val c = LocalAppColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.medium,
        containerColor = c.surface,
        content = content,
    )
}

@Composable
fun AppMenuItem(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val c = LocalAppColors.current
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = when {
                    !enabled -> c.inkMuted
                    destructive -> c.danger
                    else -> c.ink
                },
            )
        },
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = AppSpace.touch),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = AppSpace.l,
            vertical = 0.dp,
        ),
    )
}

@Composable
fun MetaText(text: String, modifier: Modifier = Modifier, color: Color = LocalAppColors.current.inkMuted) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = color,
    )
}

// A screen-level column with the standard horizontal padding; content that must
// bleed to the edge (dividers, list rows) opts out locally.
@Composable
fun ScreenColumn(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.screenH),
        content = content,
    )
}
