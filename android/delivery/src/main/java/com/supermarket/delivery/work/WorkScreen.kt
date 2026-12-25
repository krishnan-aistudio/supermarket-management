package com.supermarket.delivery.work

import android.media.RingtoneManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.supermarket.core.push.PushOwner
import com.supermarket.core.ui.shopViewModel
import com.supermarket.delivery.location.LocationSharing

/** Everything after signing in. One view model stays alive under all of it, so no page waits for what another one knows. */
@Composable
fun WorkScreen(userId: String) {
    val model = shopViewModel(userId) { WorkViewModel(it) }
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(model, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow() } }

    val work = state.ready
    ShareLocation(work?.sharesLocation)
    RingForOffers(work?.offers.orEmpty().map { it.id })

    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var handingOver by rememberSaveable { mutableStateOf(false) }
    var showDay by rememberSaveable { mutableStateOf(false) }
    val assignment = work?.accepted?.find { it.id == open }
    LaunchedEffect(work == null, assignment == null) {
        // Delivered, or taken back by the store.
        if (work != null && assignment == null) {
            open = null
            handingOver = false
        }
    }

    when {
        work != null && showDay -> {
            BackHandler { showDay = false }
            DayPage { showDay = false }
        }
        assignment != null && handingOver -> {
            BackHandler { handingOver = false }
            HandOverPage(assignment, model) { handingOver = false }
        }
        work != null && assignment != null -> {
            BackHandler { open = null }
            DeliveryPage(assignment, work, model, onBack = { open = null }, onHandOver = { model.step.reset(); handingOver = true })
        }
        else -> HomePage(state, model, onOpen = { model.step.reset(); open = it }, onDay = { showDay = true })
    }
}

/** @param wanted null while it is not known yet */
@Composable
private fun ShareLocation(wanted: Boolean?) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(wanted, lifecycle) {
        when (wanted) {
            // Also each time the app comes back, in case Android stopped it meanwhile.
            true -> lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { LocationSharing.start(context) }
            false -> LocationSharing.stop(context)
            null -> Unit
        }
    }
}

/** Push messages bring their own sound. */
@Composable
private fun RingForOffers(offers: List<String>) {
    val context = LocalContext.current
    var heard by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(offers) {
        val new = offers - heard.toSet()
        heard = offers
        if (new.isEmpty() || (context.applicationContext as? PushOwner)?.push?.isPossible == true) return@LaunchedEffect
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let { RingtoneManager.getRingtone(context, it)?.play() }
    }
}
