package com.supermarket.customer.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.Diet
import com.supermarket.core.api.Preferences
import com.supermarket.core.api.ShopApi
import com.supermarket.core.api.Substitution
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

class PreferencesViewModel(private val shop: ShopApi) : ViewModel() {
    private val current = MutableStateFlow<Load<Preferences>>(Load.Busy)
    val state: StateFlow<Load<Preferences>> = current.asStateFlow()
    val form = Submission(viewModelScope)

    init { reload() }

    fun reload() {
        current.value = Load.Busy
        viewModelScope.launch { current.value = load { shop.preferences() } }
    }

    fun save(preferences: Preferences) = form.send { shop.savePreferences(preferences) }
}

private val DIETS = mapOf(
    Diet.NONE to "We eat everything",
    Diet.VEGETARIAN to "Vegetarian",
    Diet.EGGETARIAN to "Vegetarian, and eggs",
    Diet.VEGAN to "Vegan",
    Diet.JAIN to "Jain",
)
private val SUBSTITUTIONS = mapOf(
    Substitution.ASK to "Ask me first",
    Substitution.ALLOW to "Send something similar",
    Substitution.NEVER to "Leave it out",
)

@Composable
fun PreferencesScreen(onBack: () -> Unit) {
    val model = shopViewModel { PreferencesViewModel(it.shop) }
    val state by model.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        BackBar("Food preferences", onBack)
        when (val s = state) {
            Load.Busy -> Skeleton(Modifier.fillMaxWidth().padding(16.dp).height(320.dp))
            is Load.Failed -> Notice("Your preferences did not load", s.error.message, action = "Try again", onAction = model::reload)
            is Load.Ready -> PreferencesForm(s.value, model)
        }
    }
}

@Composable
private fun PreferencesForm(start: Preferences, model: PreferencesViewModel) {
    val form by model.form.state.collectAsStateWithLifecycle()
    var values by rememberSaveable(stateSaver = jsonSaver()) { mutableStateOf(start) }
    var allergies by rememberSaveable { mutableStateOf(start.allergies.joinToString()) }
    fun change(next: Preferences) {
        values = next
        model.form.reset()
    }
    Column(
        Modifier.imePadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        ChoiceField(
            "What does your family eat?", DIETS, values.dietaryPreference, { change(values.copy(dietaryPreference = it)) },
            hint = "We recommend products that fit. You can still search for anything.",
        )
        ShopField(
            "People in your home", values.householdSize?.toString().orEmpty(), { change(values.copy(householdSize = it.filter(Char::isDigit).toIntOrNull())) },
            error = form.field("householdSize"), keyboard = KeyboardOptions(keyboardType = KeyboardType.Number), maxLength = 2,
        )
        ShopField(
            "Allergies", allergies, { allergies = it; model.form.reset() },
            error = form.field("allergies"), hint = "Separate them with commas. Our packing staff will see this, but always check the label.", maxLength = 500,
        )
        ChoiceField("If something runs out after you order", SUBSTITUTIONS, values.substitutionPolicy, { change(values.copy(substitutionPolicy = it)) })
        CheckRow("Tell me about offers", values.marketingOptIn, { change(values.copy(marketingOptIn = it)) })
        ErrorNote(form.note("householdSize", "allergies"))
        SaveRow("Save preferences", {
            model.save(values.copy(allergies = allergies.split(',').map(String::trim).filter(String::isNotEmpty)))
        }, form.busy, form.saved)
    }
}
