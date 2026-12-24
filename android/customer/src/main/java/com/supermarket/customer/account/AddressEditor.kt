package com.supermarket.customer.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.Address
import com.supermarket.core.api.AddressRequest
import com.supermarket.core.api.ApiClient
import com.supermarket.core.design.ActionButton
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.CheckRow
import com.supermarket.core.design.ChoiceField
import com.supermarket.core.design.ErrorNote
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopField
import com.supermarket.core.design.Skeleton
import com.supermarket.customer.common.Load
import com.supermarket.customer.common.Submission
import com.supermarket.customer.common.jsonSaver
import com.supermarket.customer.common.load
import com.supermarket.customer.common.shopViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the form starts with. */
data class AddressStart(val request: AddressRequest, val isDefault: Boolean, val storeAt: Point?)

class AddressEditorViewModel(private val client: ApiClient, private val id: String?) : ViewModel() {
    private val current = MutableStateFlow<Load<AddressStart>>(Load.Busy)
    val state: StateFlow<Load<AddressStart>> = current.asStateFlow()
    val form = Submission(viewModelScope)

    init { reload() }

    fun reload() {
        current.value = Load.Busy
        viewModelScope.launch {
            // The map opens at the store, which is a good guess for a customer nearby.
            val store = load { client.shop.store() }.ready?.let { Point(it.latitude, it.longitude) }
            current.value = if (id == null) Load.Ready(AddressStart(blank(), false, store)) else load {
                val address = client.shop.addresses().first { it.id == id }
                AddressStart(address.toRequest(), address.isDefault, store)
            }
        }
    }

    fun save(request: AddressRequest) = form.send {
        val clean = request.copy(
            line2 = request.line2.orNull(),
            landmark = request.landmark.orNull(),
            deliveryInstructions = request.deliveryInstructions.orNull(),
        )
        if (id == null) client.shop.addAddress(clean) else client.shop.changeAddress(id, clean)
    }

    private fun blank(): AddressRequest {
        val user = client.session.state.value?.user
        return AddressRequest(
            label = "", recipientName = user?.fullName.orEmpty(), recipientPhone = user?.phone.orEmpty(),
            line1 = "", city = "", state = "", pincode = "",
        )
    }

    private fun String?.orNull() = this?.trim()?.ifEmpty { null }
}

private fun Address.toRequest() = AddressRequest(
    label, recipientName, recipientPhone, line1, line2, landmark, city, state, pincode, latitude, longitude, deliveryInstructions,
)

@Composable
fun AddressEditorScreen(id: String?, onBack: () -> Unit) {
    val model = shopViewModel { AddressEditorViewModel(it, id) }
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        BackBar(if (id == null) "Add address" else "Edit address", onBack)
        when (val s = state) {
            Load.Busy -> Skeleton(Modifier.fillMaxWidth().padding(16.dp).height(400.dp))
            is Load.Failed -> Notice("The address did not load", s.error.message, action = "Try again", onAction = model::reload)
            is Load.Ready -> AddressForm(s.value, model, onBack)
        }
    }
}

@Composable
private fun AddressForm(start: AddressStart, model: AddressEditorViewModel, onSaved: () -> Unit) {
    val form by model.form.state.collectAsStateWithLifecycle()
    var address by rememberSaveable(stateSaver = jsonSaver()) { mutableStateOf(start.request) }
    LaunchedEffect(form.saved) { if (form.saved) onSaved() }

    val words = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next)
    val complete = with(address) { listOf(label, recipientName, recipientPhone, line1, city, state, pincode).all(String::isNotBlank) }
    Column(
        Modifier.imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        ShopField("Name this address, such as Home", address.label, { address = address.copy(label = it) }, error = form.field("label"), keyboard = words, maxLength = 40)
        ShopField("Who receives the order", address.recipientName, { address = address.copy(recipientName = it) }, error = form.field("recipientName"), keyboard = words, maxLength = 120)
        ShopField(
            "Their mobile number", address.recipientPhone, { address = address.copy(recipientPhone = it) }, error = form.field("recipientPhone"),
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next), maxLength = 20,
        )
        ShopField("Flat, house and street", address.line1, { address = address.copy(line1 = it) }, error = form.field("line1"), keyboard = words)
        ShopField("Area (optional)", address.line2.orEmpty(), { address = address.copy(line2 = it) }, error = form.field("line2"), keyboard = words)
        ShopField("Landmark (optional)", address.landmark.orEmpty(), { address = address.copy(landmark = it) }, error = form.field("landmark"), keyboard = words, maxLength = 120)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ShopField(
                "PIN code", address.pincode, { address = address.copy(pincode = it.filter(Char::isDigit)) }, Modifier.weight(1f), form.field("pincode"),
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next), maxLength = 6,
            )
            ShopField("City", address.city, { address = address.copy(city = it) }, Modifier.weight(1.4f), form.field("city"), keyboard = words, maxLength = 80)
        }
        ChoiceField("State", STATES, address.state, { address = address.copy(state = it) }, error = form.field("state"))
        LocationField(
            value = address.latitude?.let { latitude -> address.longitude?.let { Point(latitude, it) } },
            storeAt = start.storeAt,
            onChange = { address = address.copy(latitude = it?.latitude, longitude = it?.longitude) },
        )
        ShopField(
            "Delivery instructions (optional)", address.deliveryInstructions.orEmpty(), { address = address.copy(deliveryInstructions = it) },
            error = form.field("deliveryInstructions"), keyboard = KeyboardOptions(KeyboardCapitalization.Sentences), maxLength = 300,
        )
        if (!start.isDefault) CheckRow("Use this address by default", address.makeDefault, { address = address.copy(makeDefault = it) })
        ErrorNote(form.note(*FIELDS))
        ActionButton("Save address", { model.save(address) }, Modifier.fillMaxWidth().padding(bottom = 16.dp), form.busy, complete)
    }
}

/** The fields that show their own errors. */
private val FIELDS = arrayOf("label", "recipientName", "recipientPhone", "line1", "line2", "landmark", "pincode", "city", "state", "deliveryInstructions")

private val STATES = listOf(
    "Andaman and Nicobar Islands", "Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar", "Chandigarh", "Chhattisgarh",
    "Dadra and Nagar Haveli and Daman and Diu", "Delhi", "Goa", "Gujarat", "Haryana", "Himachal Pradesh", "Jammu and Kashmir",
    "Jharkhand", "Karnataka", "Kerala", "Ladakh", "Lakshadweep", "Madhya Pradesh", "Maharashtra", "Manipur", "Meghalaya",
    "Mizoram", "Nagaland", "Odisha", "Puducherry", "Punjab", "Rajasthan", "Sikkim", "Tamil Nadu", "Telangana", "Tripura",
    "Uttar Pradesh", "Uttarakhand", "West Bengal",
).associateWith { it }
