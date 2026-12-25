package com.supermarket.delivery.work

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.R
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.CheckRow
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.ShopField
import com.supermarket.core.ui.dial
import com.supermarket.core.ui.rupees
import com.supermarket.core.ui.shrink
import com.supermarket.delivery.api.Assignment
import com.supermarket.delivery.api.Step
import com.supermarket.delivery.api.StepRequest
import java.io.File
import java.io.IOException
import kotlinx.coroutines.launch

private const val CODE = 4

/** At the door: cash if there is any, the customer's code, and a photo when it helps. */
@Composable
internal fun HandOverPage(assignment: Assignment, model: WorkViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val form by model.step.state.collectAsStateWithLifecycle()
    var code by rememberSaveable { mutableStateOf("") }
    var paid by rememberSaveable { mutableStateOf(false) }
    var hasPhoto by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val cash = assignment.cashToCollect
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) hasPhoto = true }

    fun finish() {
        problem = null
        scope.launch {
            val photo = try {
                if (hasPhoto) shrink(context, photoOf(context, assignment.id)) else null
            } catch (_: IOException) {
                hasPhoto = false
                problem = "The photo could not be read. Take it again, or finish without it."
                return@launch
            }
            model.report(assignment.id, StepRequest(Step.DELIVERED, code = code, cashCollected = cash > 0 && paid), photo)
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar("Hand over", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(18.dp)) {
            if (cash > 0) {
                Text("Collect ${rupees(cash)}", style = MaterialTheme.typography.headlineMedium)
                CheckRow("I have received ${rupees(cash)} in cash", paid, { paid = it })
            }
            if (assignment.codeLocked) {
                ErrorNote("There were too many wrong codes. Call the store: they finish this delivery with you.")
                assignment.store.phone?.let { ActionButton("Call the store", { context.dial(it) }, Large, icon = R.drawable.ic_phone) }
            } else {
                Text("Ask the customer for the delivery code. It is in their app, on the page of this order.")
                ShopField(
                    "4-digit code", code, { code = it.filter(Char::isDigit) },
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    maxLength = CODE,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 10.sp),
                )
                ActionButton(if (hasPhoto) "Photo taken. Take another" else "Add a photo (optional)", {
                    problem = null
                    try {
                        camera.launch(photoOf(context, assignment.id))
                    } catch (_: ActivityNotFoundException) {
                        problem = "This phone has no camera app."
                    }
                }, Large, enabled = !form.busy, quiet = true, icon = R.drawable.ic_camera)
            }
        }
        Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(8.dp)) {
            ErrorNote(problem ?: form.error?.message)
            if (!assignment.codeLocked) {
                ActionButton("Finish delivery", ::finish, Large, form.busy, code.length == CODE && (cash <= 0 || paid))
            }
        }
    }
}

/** In the cache, where Android clears it away by itself. */
private fun photoOf(context: Context, assignmentId: String): Uri {
    val folder = File(context.cacheDir, "photos").apply { mkdirs() }
    return FileProvider.getUriForFile(context, "${context.packageName}.files", File(folder, "$assignmentId.jpg"))
}
