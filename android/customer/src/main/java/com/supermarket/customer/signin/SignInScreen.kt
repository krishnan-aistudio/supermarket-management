package com.supermarket.customer.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopField
import com.supermarket.customer.common.FormState
import com.supermarket.customer.common.phoneNumber
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.delay

@Composable
fun SignInScreen(setPassword: Boolean, onBack: () -> Unit, onDone: () -> Unit) {
    val model = shopViewModel { SignInViewModel(it, createSavedStateHandle(), setPassword) }
    val step by model.step.collectAsStateWithLifecycle()
    val form by model.form.state.collectAsStateWithLifecycle()
    LaunchedEffect(step) { if (step == Step.Done) onDone() }

    Column(Modifier.fillMaxSize()) {
        BackBar("", onBack)
        Column(
            Modifier.imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            when (val s = step) {
                Step.Phone -> PhoneStep(form, model)
                is Step.Code -> CodeStep(s, form, model)
                is Step.Password -> PasswordStep(s, form, model)
                Step.Forgot -> ForgotStep(form, model)
                is Step.NewPassword -> NewPasswordStep(s, form, model)
                Step.Name -> NameStep(form, model, onDone)
                Step.Done -> Unit
            }
        }
    }
}

@Composable
private fun Title(title: String, intro: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text(intro, Modifier.padding(top = 4.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PhoneStep(form: FormState, model: SignInViewModel) {
    var phone by rememberSaveable { mutableStateOf("") }
    val send = { if (phone.isNotBlank()) model.sendCode(phone) }
    Title("Sign in or join", "We will text you a 6-digit code. New here? The same code creates your account.")
    PhoneField(phone, { phone = it }, form.field("phone"), send)
    ErrorNote(form.note("phone"))
    ActionButton("Send code", send, Modifier.fillMaxWidth(), form.busy, phone.isNotBlank())
    PlainButton("Use email or password instead", { model.go(Step.Password()) }, Modifier.fillMaxWidth())
}

@Composable
private fun CodeStep(step: Step.Code, form: FormState, model: SignInViewModel) {
    var code by rememberSaveable(step.challenge.challengeId) { mutableStateOf("") }
    val check = { if (code.length == CODE_LENGTH) model.checkCode(code) }
    Title("Enter your code", if (step.phone != null) "Sent to ${step.phone}." else "Sent to your mobile number.")
    // The last digit sends it, so nobody has to reach for the button.
    CodeField(code, { code = it; if (it.length == CODE_LENGTH) model.checkCode(it) }, check)
    ErrorNote(form.note())
    ActionButton("Continue", check, Modifier.fillMaxWidth(), form.busy, code.length == CODE_LENGTH)
    step.phone?.let { phone ->
        val wait = countdown(step.challenge.resendAfterSeconds, step.challenge.challengeId)
        PlainButton(if (wait > 0) "Send a new code in ${wait}s" else "Send a new code", { model.sendCode(phone) }, Modifier.fillMaxWidth(), wait == 0L && !form.busy)
        PlainButton("Change number", { model.go(Step.Phone) }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun PasswordStep(step: Step.Password, form: FormState, model: SignInViewModel) {
    var identifier by rememberSaveable { mutableStateOf("") }
    // Not saved, so that a password never ends up in the app's saved state.
    var password by remember { mutableStateOf("") }
    val ready = identifier.isNotBlank() && password.isNotEmpty()
    val login = { if (ready) model.login(identifier, password) }
    Title(
        "Sign in with a password",
        if (step.justChanged) "Your new password is saved. Sign in with it." else "Use your mobile number, or an email address you have verified.",
    )
    ShopField(
        "Email or mobile number", identifier, { identifier = it }, Modifier.semantics { contentType = ContentType.Username },
        keyboard = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), maxLength = 254,
    )
    PasswordField("Password", password, { password = it }, ContentType.Password, onDone = login)
    ErrorNote(form.note())
    ActionButton("Sign in", login, Modifier.fillMaxWidth(), form.busy, ready)
    PlainButton("Set or reset password", { model.go(Step.Forgot) }, Modifier.fillMaxWidth())
    PlainButton("Get a code instead", { model.go(Step.Phone) }, Modifier.fillMaxWidth())
}

@Composable
private fun ForgotStep(form: FormState, model: SignInViewModel) {
    var phone by rememberSaveable { mutableStateOf("") }
    val send = { if (phone.isNotBlank()) model.forgot(phone) }
    Title("Set a new password", "We will text a code to the mobile number on your account.")
    PhoneField(phone, { phone = it }, form.field("phone"), send)
    ErrorNote(form.note("phone"))
    ActionButton("Send code", send, Modifier.fillMaxWidth(), form.busy, phone.isNotBlank())
}

@Composable
private fun NewPasswordStep(step: Step.NewPassword, form: FormState, model: SignInViewModel) {
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val ready = code.length == CODE_LENGTH && password.length >= MIN_PASSWORD
    val save = { if (ready) model.setPassword(code, password) }
    Title(
        "Choose a password",
        "If ${phoneNumber(step.phone)} has an account, a code is on its way. You will be signed out everywhere and can then sign in again.",
    )
    CodeField(code, { code = it }) {}
    PasswordField("New password", password, { password = it }, ContentType.NewPassword, "At least 8 characters.", form.field("newPassword"), save)
    ErrorNote(form.note("newPassword"))
    // After too many guesses, or too long, only a new code helps.
    if (form.error?.code in setOf("OTP_EXPIRED", "OTP_LOCKED")) ActionButton("Get a new code", { model.go(Step.Forgot) }, Modifier.fillMaxWidth())
    else ActionButton("Save password", save, Modifier.fillMaxWidth(), form.busy, ready)
}

@Composable
private fun NameStep(form: FormState, model: SignInViewModel, onSkip: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Title("Welcome! What is your name?", "We use it on your deliveries.")
    ShopField(
        "Full name", name, { name = it }, Modifier.semantics { contentType = ContentType.PersonFullName }, form.field("fullName"),
        keyboard = KeyboardOptions(KeyboardCapitalization.Words), maxLength = 120,
    )
    ErrorNote(form.note("fullName"))
    ActionButton("Start shopping", { model.saveName(name) }, Modifier.fillMaxWidth(), form.busy, name.isNotBlank())
    PlainButton("Skip for now", onSkip, Modifier.fillMaxWidth())
}

@Composable
private fun PhoneField(value: String, onChange: (String) -> Unit, error: String?, onDone: () -> Unit) {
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

@Composable
fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    type: ContentType,
    hint: String? = null,
    error: String? = null,
    onDone: () -> Unit = {},
) {
    ShopField(
        label, value, onChange, Modifier.semantics { contentType = type }, error, hint,
        KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        KeyboardActions(onDone = { onDone() }),
    )
}

/** Seconds left until a new code may be asked for. Starts again for each [key]. */
@Composable
private fun countdown(seconds: Long, key: String): Long {
    val end = rememberSaveable(key) { System.currentTimeMillis() + seconds * 1000 }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) {
        while (now < end) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }
    return ((end - now + 999) / 1000).coerceAtLeast(0)
}

const val CODE_LENGTH = 6
const val MIN_PASSWORD = 8
