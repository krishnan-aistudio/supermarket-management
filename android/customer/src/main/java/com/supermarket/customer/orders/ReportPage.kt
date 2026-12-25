package com.supermarket.customer.orders

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.supermarket.core.api.IssueType
import com.supermarket.core.api.Order
import com.supermarket.core.api.ProblemReport
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.ChoiceField
import com.supermarket.core.design.ChoiceRow
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.PlainButton
import com.supermarket.core.design.ShopField
import com.supermarket.customer.common.quantity
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val issueLabels = mapOf(
    IssueType.MISSING to "Missing",
    IssueType.DAMAGED to "Damaged",
    IssueType.EXPIRED to "Past its date",
    IssueType.WRONG_ITEM to "Wrong product",
)

@Composable
fun ReportPage(order: Order, model: OrderViewModel, onClose: () -> Unit) {
    val form by model.reporting.state.collectAsStateWithLifecycle()
    val received = order.items.filter { it.received > 0 }
    var itemId by rememberSaveable { mutableStateOf(received.first().id) }
    val item = received.first { it.id == itemId }
    var type by rememberSaveable { mutableStateOf(IssueType.MISSING) }
    var amount by rememberSaveable(itemId) { mutableStateOf(quantity(item.received)) }
    var more by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<Uri?>(null) }
    var unreadable by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { if (it != null) photo = it }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val count = amount.toDoubleOrNull()?.takeIf { it > 0 && it <= item.received }
    BackHandler(onBack = onClose)
    LaunchedEffect(form.saved) { if (form.saved) onClose() }

    Column(Modifier.fillMaxSize().imePadding()) {
        BackBar("Report a problem", onClose)
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().padding(bottom = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            ChoiceField("Which product?", received.associate { it.id to "${it.name}, ${it.variantName}" }, itemId, { itemId = it })
            issueLabels.forEach { (kind, label) -> ChoiceRow(label, kind == type, { type = kind }) }
            ShopField(
                "How many?", amount, { amount = it },
                error = if (count == null) "Up to ${quantity(item.received)}" else null,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            ShopField("Tell us more (optional)", more, { more = it }, maxLength = 500)
            PlainButton(if (photo == null) "Add a photo" else "Photo added. Change it", { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) })
            ErrorNote(if (unreadable) "That photo cannot be read. Choose another one." else form.error?.message)
            ActionButton("Send report", modifier = Modifier.fillMaxWidth(), busy = form.busy, enabled = count != null, onClick = {
                val problem = ProblemReport(itemId, type, count!!, more.trim().ifEmpty { null })
                scope.launch {
                    val picture = try {
                        photo?.let { shrink(context, it) }
                    } catch (_: IOException) {
                        photo = null
                        unreadable = true
                        return@launch
                    }
                    unreadable = false
                    model.report(problem, picture)
                }
            })
        }
    }
}

/** Phones take pictures that are far larger than anyone needs to see a torn pack. */
private suspend fun shrink(context: Context, photo: Uri): ByteArray? = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
        return@withContext context.contentResolver.openInputStream(photo)?.use { it.readBytes() }
    }
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, photo)) { decoder, info, _ ->
        val scale = 1600.0 / maxOf(info.size.width, info.size.height)
        if (scale < 1) decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}
