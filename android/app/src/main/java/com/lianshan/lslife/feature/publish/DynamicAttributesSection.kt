package com.qingyuan.lslife.feature.publish

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DisplaySettings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingyuan.lslife.core.model.AttributeSchema
import com.qingyuan.lslife.core.model.FieldType

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DynamicAttributesSection(
    schemas: List<AttributeSchema>,
    attributesMap: Map<String, Any>,
    onAttributeChange: (key: String, value: Any) -> Unit,
    modifier: Modifier = Modifier
) {
    if (schemas.isEmpty()) return

    val scheme = MaterialTheme.colorScheme

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surface,
        tonalElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.DisplaySettings,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "分类专属属性",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                }
                Text(
                    text = "带 * 为必填项",
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }

            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.5f))

            schemas.forEach { schema ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = schema.label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface
                        )
                        if (schema.isRequired) {
                            Spacer(Modifier.width(4.dp))
                            Text("*", color = scheme.error, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        if (schema.type == FieldType.MULTI_CHOICE) {
                            Spacer(Modifier.width(6.dp))
                            Text("可多选", color = scheme.onSurfaceVariant, fontSize = 11.sp)
                        }
                    }

                    when (schema.type) {
                        FieldType.SINGLE_CHOICE -> {
                            val selectedVal = attributesMap[schema.key]?.toString() ?: ""
                            AttributeChipGroup(
                                options = schema.options,
                                selectedOptions = if (selectedVal.isEmpty()) emptySet() else setOf(selectedVal),
                                onOptionSelected = { option ->
                                    val newValue = if (selectedVal == option) "" else option
                                    onAttributeChange(schema.key, newValue)
                                }
                            )
                        }

                        FieldType.MULTI_CHOICE -> {
                            val rawVal = attributesMap[schema.key]
                            val selectedSet = when (rawVal) {
                                is Set<*> -> rawVal.mapNotNull { it?.toString() }.toSet()
                                is List<*> -> rawVal.mapNotNull { it?.toString() }.toSet()
                                is String -> if (rawVal.isBlank()) emptySet() else rawVal.split(",").toSet()
                                else -> emptySet()
                            }
                            AttributeChipGroup(
                                options = schema.options,
                                selectedOptions = selectedSet,
                                onOptionSelected = { option ->
                                    val newSet = if (selectedSet.contains(option)) {
                                        selectedSet - option
                                    } else {
                                        selectedSet + option
                                    }
                                    onAttributeChange(schema.key, newSet.toList())
                                }
                            )
                        }

                        FieldType.NUMBER_INPUT -> {
                            val currentNum = attributesMap[schema.key]?.toString() ?: ""
                            AttributeNumberField(
                                value = currentNum,
                                unit = schema.unit,
                                placeholder = schema.placeholder.ifBlank { "请输入数值" },
                                onValueChange = { newVal ->
                                    onAttributeChange(schema.key, newVal.filter { it.isDigit() || it == '.' })
                                }
                            )
                        }

                        FieldType.TEXT_INPUT -> {
                            val currentText = attributesMap[schema.key]?.toString() ?: ""
                            AttributeTextField(
                                value = currentText,
                                placeholder = schema.placeholder.ifBlank { "请输入${schema.label}" },
                                onValueChange = { newVal ->
                                    onAttributeChange(schema.key, newVal)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttributeChipGroup(
    options: List<String>,
    selectedOptions: Set<String>,
    onOptionSelected: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        options.forEach { option ->
            val isSelected = selectedOptions.contains(option)
            val bgColor = if (isSelected) scheme.primaryContainer else scheme.surfaceVariant.copy(alpha = 0.55f)
            val textColor = if (isSelected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            val borderColor = if (isSelected) scheme.primary.copy(alpha = 0.55f) else scheme.outlineVariant.copy(alpha = 0.4f)

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(bgColor)
                    .border(width = 1.dp, color = borderColor, shape = CircleShape)
                    .clickable { onOptionSelected(option) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun AttributeNumberField(
    value: String,
    unit: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(fontSize = 14.sp, color = scheme.onSurface, fontWeight = FontWeight.SemiBold),
            cursorBrush = SolidColor(scheme.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
                innerTextField()
            }
        )
        if (unit.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(text = unit, fontSize = 14.sp, color = scheme.primary, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AttributeTextField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(fontSize = 14.sp, color = scheme.onSurface),
            cursorBrush = SolidColor(scheme.primary),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 14.sp, color = scheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
                innerTextField()
            }
        )
    }
}
