package com.supermarket.core.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.supermarket.core.design.ShopField
import kotlinx.coroutines.delay

const val CODE_LENGTH = 6

@Composable
fun PhoneField(value: String, onChange: (String) -> Unit, error: String?, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ShopField(
        "Mobile number", value, onChange, Modifier.focusRequester(focus).semantics { contentType = ContentType.PhoneNumber }, error,
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
        actions = KeyboardActions(onDone = { onDone() }),
        maxLength = 20,
    )
}

@Composable
fun CodeField(value: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ShopField(
        "6-digit code", value, { onChange(it.filter(Char::isDigit)) },
        Modifier.focusRequester(focus).semantics { contentType = ContentType.SmsOtpCode },
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        actions = KeyboardActions(onDone = { onDone() }),
        maxLength = CODE_LENGTH,
        textStyle = MaterialTheme.typography.titleLarge.copy(letterSpacing = 8.sp),
    )
}

/** Seconds left until a new code may be asked for. Starts again for each [key]. */
@Composable
fun countdown(seconds: Long, key: String): Long {
    val end = rememberSaveable(key) { System.currentTimeMillis() + seconds * 1000 }
    return secondsUntil(end)
}

/** Seconds left until [end], a time on this phone's clock in milliseconds. */
@Composable
fun secondsUntil(end: Long): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) {
        while (now < end) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    return ((end - now + 999) / 1000).coerceAtLeast(0)
}
