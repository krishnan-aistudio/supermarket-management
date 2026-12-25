package com.supermarket.core.design

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.supermarket.core.R

/** An icon. Leave [label] out when text beside it already says the same. */
@Composable
fun ShopIcon(@DrawableRes icon: Int, label: String? = null, modifier: Modifier = Modifier.size(24.dp)) {
    Icon(painterResource(icon), label, modifier)
}

/** The main action of a screen. While [busy] it cannot be pressed again. */
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    enabled: Boolean = true,
    quiet: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    val colors = if (quiet) {
        ButtonDefaults.buttonColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
    } else {
        ButtonDefaults.buttonColors(MaterialTheme.shopColors.action, MaterialTheme.shopColors.onAction)
    }
    Button(onClick, modifier.heightIn(min = 48.dp), enabled && !busy, MaterialTheme.shapes.small, colors) {
        when {
            busy -> CircularProgressIndicator(Modifier.padding(end = 10.dp).size(18.dp), strokeWidth = 2.dp)
            icon != null -> ShopIcon(icon, modifier = Modifier.padding(end = 8.dp).size(20.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun PlainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), enabled, MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun ShopField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    hint: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
    maxLength: Int = 200,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(maxLength)) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        supportingText = (error ?: hint)?.let { { Text(it) } },
        isError = error != null,
        singleLine = true,
        keyboardOptions = keyboard,
        keyboardActions = actions,
        visualTransformation = if (keyboard.keyboardType == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = MaterialTheme.shapes.small,
        textStyle = textStyle,
    )
}

/** Picks one of a few [options], each with its text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceField(label: String, options: Map<T, String>, chosen: T?, onChoose: (T) -> Unit, modifier: Modifier = Modifier, hint: String? = null, error: String? = null) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }, modifier) {
        OutlinedTextField(
            value = options[chosen].orEmpty(),
            onValueChange = {},
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            supportingText = (error ?: hint)?.let { { Text(it) } },
            isError = error != null,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            shape = MaterialTheme.shapes.small,
        )
        DropdownMenu(open, { open = false }, Modifier.exposedDropdownSize()) {
            options.forEach { (value, text) ->
                DropdownMenuItem({ Text(text) }, onClick = { open = false; onChoose(value) })
            }
        }
    }
}

@Composable
fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Checkbox(checked, null)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** One of a few things to choose from, with a second line that says more. */
@Composable
fun ChoiceRow(title: String, chosen: Boolean, onChoose: () -> Unit, modifier: Modifier = Modifier, note: String? = null, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).alpha(if (enabled) 1f else 0.5f).clip(MaterialTheme.shapes.medium)
            .background(if (chosen) colors.primaryContainer else colors.background)
            .border(2.dp, if (chosen) colors.primary else colors.outlineVariant, MaterialTheme.shapes.medium)
            .selectable(chosen, enabled, Role.RadioButton, onClick = onChoose).padding(horizontal = 14.dp, vertical = 10.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        RadioButton(chosen, null)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (note != null) Text(note, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Says what went wrong, for anything that is not about one particular field. */
@Composable
fun ErrorNote(message: String?, modifier: Modifier = Modifier) {
    if (message == null) return
    Text(
        message,
        modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small)
            .padding(horizontal = 16.dp, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
        MaterialTheme.colorScheme.onErrorContainer,
    )
}

/** Fills a screen, or a part of one, that has nothing else to show. */
@Composable
fun Notice(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(text, Modifier.padding(top = 6.dp, bottom = 20.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) ActionButton(action, onAction)
    }
}

/** A grey shape that breathes while the real thing loads. Screen readers skip it. */
@Composable
fun Skeleton(modifier: Modifier, shape: Shape = MaterialTheme.shapes.medium) {
    val alpha by rememberInfiniteTransition("skeleton")
        .animateFloat(1f, 0.45f, infiniteRepeatable(tween(800), RepeatMode.Reverse), "alpha")
    Box(modifier.alpha(alpha).background(MaterialTheme.colorScheme.surfaceVariant, shape).clearAndSetSemantics {})
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = { IconButton(onBack) { ShopIcon(R.drawable.ic_arrow_left, "Back") } },
        actions = actions,
    )
}
