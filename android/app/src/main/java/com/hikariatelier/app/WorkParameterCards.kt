package com.hikariatelier.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt


@Composable
internal fun RowScope.ParameterLabelHeader(
    parameter: WorkParameter,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    text: (String) -> String
) {
    Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(
            onClick = { onToggleLock(parameter.name) },
            shape = UNIT_COMPACT_CONTROL_SHAPE,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                painter = painterResource(if (isLocked) R.drawable.ic_pin_filled else R.drawable.ic_pin),
                contentDescription = text(if (isLocked) "パラメータの固定を解除" else "パラメータを固定"),
                modifier = Modifier.size(16.dp),
                tint = if (isLocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onJumpToParameter != null) {
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onJumpToParameter(parameter.name) }
                    } else Modifier
                )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = parameter.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (onJumpToParameter != null) {
                    Text(
                        text = "↗",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Text(
                text = "rinParams.${parameter.name}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun ParameterItemCard(
    parameter: WorkParameter,
    value: String,
    defValue: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = UNIT_CARD_SHAPE,
        color = colors.surface,
        border = BorderStroke(
            UNIT_BORDER_WIDTH,
            if (isLocked) colors.primary.copy(alpha = 0.65f) else colors.outlineVariant
        ),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isModified) {
                        Modifier
                            .clip(UNIT_CARD_SHAPE)
                            .drawBehind {
                                drawRect(
                                    color = colors.primary,
                                    topLeft = Offset.Zero,
                                    size = Size(3.dp.toPx(), size.height)
                                )
                            }
                    } else Modifier
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (parameter) {
                is WorkParameter.Number -> NumberParameterCard(
                    parameter = parameter,
                    value = value,
                    defValue = defValue,
                    isModified = isModified,
                    isLocked = isLocked,
                    onToggleLock = onToggleLock,
                    onJumpToParameter = onJumpToParameter,
                    onEmitManualChange = onEmitManualChange,
                    onCommit = onCommit,
                    onResetParameter = onResetParameter,
                    text = text
                )
                is WorkParameter.Boolean -> BooleanParameterCard(
                    parameter = parameter,
                    value = value,
                    isModified = isModified,
                    isLocked = isLocked,
                    onToggleLock = onToggleLock,
                    onJumpToParameter = onJumpToParameter,
                    onEmitManualChange = onEmitManualChange,
                    onCommit = onCommit,
                    onResetParameter = onResetParameter,
                    text = text
                )
                is WorkParameter.Color -> ColorParameterCard(
                    parameter = parameter,
                    value = value,
                    isModified = isModified,
                    isLocked = isLocked,
                    onToggleLock = onToggleLock,
                    onJumpToParameter = onJumpToParameter,
                    onEmitManualChange = onEmitManualChange,
                    onCommit = onCommit,
                    onResetParameter = onResetParameter,
                    text = text
                )
                is WorkParameter.Choice -> ChoiceParameterCard(
                    parameter = parameter,
                    value = value,
                    isModified = isModified,
                    isLocked = isLocked,
                    onToggleLock = onToggleLock,
                    onJumpToParameter = onJumpToParameter,
                    onEmitManualChange = onEmitManualChange,
                    onCommit = onCommit,
                    onResetParameter = onResetParameter,
                    text = text
                )
                is WorkParameter.Point2D -> Point2DParameterCard(
                    parameter = parameter,
                    value = value,
                    defValue = defValue,
                    isModified = isModified,
                    isLocked = isLocked,
                    onToggleLock = onToggleLock,
                    onJumpToParameter = onJumpToParameter,
                    onEmitManualChange = onEmitManualChange,
                    onCommit = onCommit,
                    onResetParameter = onResetParameter,
                    text = text
                )
            }
        }
    }
}

@Composable
internal fun NumberParameterCard(
    parameter: WorkParameter.Number,
    value: String,
    defValue: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    val numeric = value.toFloatOrNull() ?: parameter.defaultValue.toFloatOrNull() ?: 0f
    val formattedVal = formatNumberValue(numeric, parameter.step)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParameterLabelHeader(
            parameter = parameter,
            isLocked = isLocked,
            onToggleLock = onToggleLock,
            onJumpToParameter = onJumpToParameter,
            text = text
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = UNIT_COMPACT_CONTROL_SHAPE,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = formattedVal,
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            if (isModified && onResetParameter != null) {
                IconButton(
                    onClick = { onResetParameter(parameter) },
                    shape = UNIT_COMPACT_CONTROL_SHAPE,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore),
                        contentDescription = text("初期値に戻す"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OutlinedButton(
            onClick = {
                val nextVal = (numeric - parameter.step).coerceIn(parameter.min, parameter.max)
                val nextStr = formatNumberValue(nextVal, parameter.step)
                onEmitManualChange(parameter, nextStr)
                onCommit()
            },
            shape = UNIT_COMPACT_CONTROL_SHAPE,
            border = BorderStroke(UNIT_BORDER_WIDTH, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            modifier = Modifier.defaultMinSize(minWidth = 36.dp, minHeight = 32.dp),
            enabled = numeric > parameter.min
        ) {
            Text("−", fontWeight = FontWeight.Bold)
        }

        StudioSlider(
            value = numeric,
            onValueChange = { raw ->
                val steps = ((raw - parameter.min) / parameter.step).roundToInt()
                val snapped = (parameter.min + steps * parameter.step)
                    .coerceIn(parameter.min, parameter.max)
                onEmitManualChange(parameter, formatNumberValue(snapped, parameter.step))
            },
            onValueChangeFinished = onCommit,
            valueRange = parameter.min..parameter.max,
            defaultValue = defValue.toFloatOrNull(),
            modifier = Modifier.weight(1f)
        )

        OutlinedButton(
            onClick = {
                val nextVal = (numeric + parameter.step).coerceIn(parameter.min, parameter.max)
                val nextStr = formatNumberValue(nextVal, parameter.step)
                onEmitManualChange(parameter, nextStr)
                onCommit()
            },
            shape = UNIT_COMPACT_CONTROL_SHAPE,
            border = BorderStroke(UNIT_BORDER_WIDTH, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            modifier = Modifier.defaultMinSize(minWidth = 36.dp, minHeight = 32.dp),
            enabled = numeric < parameter.max
        ) {
            Text("+", fontWeight = FontWeight.Bold)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "${formatNumberValue(parameter.min, parameter.step)} .. ${formatNumberValue(parameter.max, parameter.step)} (step: ${formatNumberValue(parameter.step, parameter.step)})",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (isModified) {
            Text(
                text = "${text("初期値")}: $defValue",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun BooleanParameterCard(
    parameter: WorkParameter.Boolean,
    value: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    val boolVal = value.toBoolean()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParameterLabelHeader(
            parameter = parameter,
            isLocked = isLocked,
            onToggleLock = onToggleLock,
            onJumpToParameter = onJumpToParameter,
            text = text
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = UNIT_COMPACT_CONTROL_SHAPE,
                color = if (boolVal) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = if (boolVal) "ON" else "OFF",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (boolVal) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }

            Switch(
                checked = boolVal,
                onCheckedChange = { checked ->
                    onEmitManualChange(parameter, checked.toString())
                    onCommit()
                },
                colors = unitSwitchColors()
            )

            if (isModified && onResetParameter != null) {
                IconButton(
                    onClick = { onResetParameter(parameter) },
                    shape = UNIT_COMPACT_CONTROL_SHAPE,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore),
                        contentDescription = text("初期値に戻す"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun ColorParameterCard(
    parameter: WorkParameter.Color,
    value: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParameterLabelHeader(
            parameter = parameter,
            isLocked = isLocked,
            onToggleLock = onToggleLock,
            onJumpToParameter = onJumpToParameter,
            text = text
        )

        if (isModified && onResetParameter != null) {
            IconButton(
                onClick = { onResetParameter(parameter) },
                shape = UNIT_COMPACT_CONTROL_SHAPE,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_restore),
                    contentDescription = text("初期値に戻す"),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }

    CustomColorSetting(
        label = "",
        value = (value.removePrefix("#").toIntOrNull(16) ?: 0xFFFFFF) or 0xFF000000.toInt(),
        onChange = { color ->
            onEmitManualChange(parameter, "#%06X".format(color and 0xFFFFFF))
        },
        onChangeFinished = onCommit,
        text = text
    )
}

@Composable
internal fun ChoiceParameterCard(
    parameter: WorkParameter.Choice,
    value: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParameterLabelHeader(
            parameter = parameter,
            isLocked = isLocked,
            onToggleLock = onToggleLock,
            onJumpToParameter = onJumpToParameter,
            text = text
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = UNIT_COMPACT_CONTROL_SHAPE,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            if (isModified && onResetParameter != null) {
                IconButton(
                    onClick = { onResetParameter(parameter) },
                    shape = UNIT_COMPACT_CONTROL_SHAPE,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore),
                        contentDescription = text("初期値に戻す"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    val selectedIdx = parameter.options.indexOf(value).let { if (it >= 0) it else 0 }
    ScrollableChoiceGroup(
        labels = parameter.options,
        selectedIndex = selectedIdx,
        onSelect = { idx ->
            if (idx in parameter.options.indices) {
                onEmitManualChange(parameter, parameter.options[idx])
                onCommit()
            }
        },
        modifier = Modifier.fillMaxWidth()
    )

    if (isModified) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                text = "${text("初期値")}: ${parameter.defaultValue}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun Point2DParameterCard(
    parameter: WorkParameter.Point2D,
    value: String,
    defValue: String,
    isModified: Boolean,
    isLocked: Boolean,
    onToggleLock: (String) -> Unit,
    onJumpToParameter: ((String) -> Unit)?,
    onEmitManualChange: (WorkParameter, String) -> Unit,
    onCommit: () -> Unit,
    onResetParameter: ((WorkParameter) -> Unit)?,
    text: (String) -> String
) {
    val (curX, curY) = parsePoint2DValue(value)
        ?: parsePoint2DValue(parameter.defaultValue)
        ?: (parameter.minX to parameter.minY)
    val fx = formatNumberValue(curX, parameter.stepX)
    val fy = formatNumberValue(curY, parameter.stepY)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParameterLabelHeader(
            parameter = parameter,
            isLocked = isLocked,
            onToggleLock = onToggleLock,
            onJumpToParameter = onJumpToParameter,
            text = text
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = UNIT_COMPACT_CONTROL_SHAPE,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = "X:$fx  Y:$fy",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (isModified && onResetParameter != null) {
                IconButton(
                    onClick = { onResetParameter(parameter) },
                    shape = UNIT_COMPACT_CONTROL_SHAPE,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_restore),
                        contentDescription = text("初期値に戻す"),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    val defaultPair = parsePoint2DValue(defValue)
    ParameterXYPad(
        parameter = parameter,
        valueX = curX,
        valueY = curY,
        defaultX = defaultPair?.first,
        defaultY = defaultPair?.second,
        onValueChange = { nextX, nextY ->
            onEmitManualChange(
                parameter,
                formatPoint2DValue(nextX, nextY, parameter.stepX, parameter.stepY)
            )
        },
        onCommit = onCommit
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "X:${formatNumberValue(parameter.minX, parameter.stepX)}..${formatNumberValue(parameter.maxX, parameter.stepX)}  Y:${formatNumberValue(parameter.minY, parameter.stepY)}..${formatNumberValue(parameter.maxY, parameter.stepY)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (isModified) {
            Text(
                text = "${text("初期値")}: $defValue",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun PresetSelectorChip(
    prefix: String,
    selected: WorkParameterPreset,
    presets: List<WorkParameterPreset>,
    onSelect: (WorkParameterPreset) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            shape = UNIT_CONTROL_SHAPE,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(UNIT_CONTROL_SHAPE)
                    .clickable { expanded = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$prefix:",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = selected.name,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 90.dp)
                )
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        UnitDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            presets.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(preset.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        onSelect(preset)
                    }
                )
            }
        }
    }
}

@Composable
internal fun ParameterPresetNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    text: (String) -> String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val trimmed = name.trim()
    EditSettingsDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= MAX_PARAMETER_PRESET_NAME) name = it },
                label = { Text(text("プリセット名")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = trimmed.isNotEmpty(),
                onClick = { onConfirm(trimmed) }
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(text("キャンセル")) }
        }
    )
}

@Composable
internal fun ParameterXYPad(
    parameter: WorkParameter.Point2D,
    valueX: Float,
    valueY: Float,
    defaultX: Float? = null,
    defaultY: Float? = null,
    onValueChange: (Float, Float) -> Unit,
    onCommit: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val latestParam by rememberUpdatedState(parameter)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestOnCommit by rememberUpdatedState(onCommit)

    val normX = if (parameter.maxX > parameter.minX) ((valueX - parameter.minX) / (parameter.maxX - parameter.minX)).coerceIn(0f, 1f) else 0.5f
    val normY = if (parameter.maxY > parameter.minY) ((valueY - parameter.minY) / (parameter.maxY - parameter.minY)).coerceIn(0f, 1f) else 0.5f
    val defaultNormX = if (defaultX != null && parameter.maxX > parameter.minX) {
        ((defaultX - parameter.minX) / (parameter.maxX - parameter.minX)).coerceIn(0f, 1f)
    } else null
    val defaultNormY = if (defaultY != null && parameter.maxY > parameter.minY) {
        ((defaultY - parameter.minY) / (parameter.maxY - parameter.minY)).coerceIn(0f, 1f)
    } else null

    var isDragging by remember { mutableStateOf(false) }
    val haloRadius by animateDpAsState(
        targetValue = if (isDragging) 22.dp else 15.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "xyHalo"
    )

    val padShape = UNIT_CONTROL_SHAPE
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(168.dp)
            .clip(padShape)
            .background(colors.surfaceContainerLowest)
            .border(UNIT_BORDER_WIDTH, colors.outlineVariant, padShape)
            .pointerInput(parameter.name) {
                var lastEmittedX = Float.NaN
                var lastEmittedY = Float.NaN
                fun emitForPosition(pos: Offset) {
                    val p = latestParam
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    val nx = (pos.x / w).coerceIn(0f, 1f)
                    val ny = (pos.y / h).coerceIn(0f, 1f)
                    val rawX = p.minX + nx * (p.maxX - p.minX)
                    val rawY = p.minY + ny * (p.maxY - p.minY)
                    val snappedX = if (p.stepX > 0f && p.stepX.isFinite()) {
                        (p.minX + ((rawX - p.minX) / p.stepX).roundToInt() * p.stepX).coerceIn(p.minX, p.maxX)
                    } else rawX
                    val snappedY = if (p.stepY > 0f && p.stepY.isFinite()) {
                        (p.minY + ((rawY - p.minY) / p.stepY).roundToInt() * p.stepY).coerceIn(p.minY, p.maxY)
                    } else rawY
                    if (snappedX == lastEmittedX && snappedY == lastEmittedY) return
                    lastEmittedX = snappedX
                    lastEmittedY = snappedY
                    latestOnValueChange(snappedX, snappedY)
                }

                awaitEachGesture {
                    lastEmittedX = Float.NaN
                    lastEmittedY = Float.NaN
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isDragging = true
                    try {
                        emitForPosition(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            if (change.position != change.previousPosition) {
                                change.consume()
                                emitForPosition(change.position)
                            }
                        }
                    } finally {
                        isDragging = false
                    }
                    latestOnCommit()
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val dotColor = colors.outlineVariant.copy(alpha = 0.5f)
            val centerColor = colors.outlineVariant.copy(alpha = 0.55f)
            val accentColor = colors.primary
            val surfaceColor = colors.surface

            val dotRadius = 1.25.dp.toPx()
            for (ix in 1..5) {
                for (iy in 1..5) {
                    drawCircle(
                        color = dotColor,
                        radius = dotRadius,
                        center = Offset(size.width * (ix / 6f), size.height * (iy / 6f))
                    )
                }
            }

            val centerStroke = 0.75.dp.toPx()
            drawLine(
                color = centerColor,
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = centerStroke
            )
            drawLine(
                color = centerColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = centerStroke
            )

            val cx = (normX * size.width).coerceIn(0f, size.width)
            val cy = (normY * size.height).coerceIn(0f, size.height)

            if (defaultNormX != null && defaultNormY != null &&
                (kotlin.math.abs(defaultNormX - normX) > 0.01f || kotlin.math.abs(defaultNormY - normY) > 0.01f)
            ) {
                drawCircle(
                    color = colors.outline.copy(alpha = 0.7f),
                    radius = 4.5.dp.toPx(),
                    center = Offset(defaultNormX * size.width, defaultNormY * size.height),
                    style = Stroke(width = 1.25.dp.toPx())
                )
            }

            val crosshairAlpha = if (isDragging) 0.55f else 0.3f
            drawLine(
                color = accentColor.copy(alpha = crosshairAlpha),
                start = Offset(cx, 0f),
                end = Offset(cx, size.height),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = accentColor.copy(alpha = crosshairAlpha),
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = 1.dp.toPx()
            )
            drawCircle(
                color = accentColor.copy(alpha = 0.16f),
                radius = haloRadius.toPx(),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = accentColor,
                radius = 7.5.dp.toPx(),
                center = Offset(cx, cy)
            )
            drawCircle(
                color = surfaceColor,
                radius = 7.5.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Text(
            text = "${formatNumberValue(parameter.minX, parameter.stepX)}, ${formatNumberValue(parameter.minY, parameter.stepY)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
        Text(
            text = "${formatNumberValue(parameter.maxX, parameter.stepX)}, ${formatNumberValue(parameter.maxY, parameter.stepY)}",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
