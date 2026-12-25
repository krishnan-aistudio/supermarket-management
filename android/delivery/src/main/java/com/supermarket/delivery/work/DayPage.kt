package com.supermarket.delivery.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.supermarket.core.R
import com.supermarket.core.design.BackBar
import com.supermarket.core.design.Notice
import com.supermarket.core.design.ShopIcon
import com.supermarket.core.design.Skeleton
import com.supermarket.core.design.shopColors
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.LocalClient
import com.supermarket.core.ui.dayName
import com.supermarket.core.ui.load
import com.supermarket.core.ui.rupees
import com.supermarket.core.ui.timeOfDay
import com.supermarket.delivery.api.AssignmentStatus
import com.supermarket.delivery.api.PartnerApi
import com.supermarket.delivery.api.PastDelivery
import com.supermarket.delivery.api.WorkDay
import java.time.LocalDate

/** What was delivered on one day, what it earned, and how much cash belongs to the store. */
@Composable
internal fun DayPage(onBack: () -> Unit) {
    val client = LocalClient.current
    val api = remember(client) { client.service(PartnerApi::class.java) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var tries by remember { mutableIntStateOf(0) }
    var state by remember(date) { mutableStateOf<Load<WorkDay>>(Load.Busy) }
    LaunchedEffect(date, tries) {
        state = Load.Busy
        state = load { api.day(date) }
    }

    fun move(days: Long) { date = LocalDate.parse(date).plusDays(days).toString() }

    Column(Modifier.fillMaxSize()) {
        BackBar("Finished deliveries", onBack)
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            IconButton({ move(-1) }) { ShopIcon(R.drawable.ic_chevron_left, "Day before") }
            Text(dayName(date), style = MaterialTheme.typography.titleMedium)
            IconButton({ move(1) }, enabled = date < LocalDate.now().toString()) { ShopIcon(R.drawable.ic_chevron_right, "Day after") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(16.dp)) {
            when (val day = state) {
                Load.Busy -> Skeleton(Modifier.fillMaxWidth().height(120.dp))
                is Load.Failed -> Notice("This day did not load", day.error.message, action = "Try again", onAction = { tries++ })
                is Load.Ready -> Day(day.value)
            }
        }
    }
}

@Composable
private fun Day(day: WorkDay) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Figure("${day.completed}", "delivered")
        if (day.failed > 0) Figure("${day.failed}", "not delivered")
        day.earnings?.let { Figure(rupees(it), "earned") }
    }
    if (day.cashCollected > 0) Text("Bring ${rupees(day.cashCollected)} in cash to the store.", style = MaterialTheme.typography.titleMedium)
    if (day.deliveries.isEmpty()) Text("No deliveries on this day.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column {
        day.deliveries.forEach {
            Past(it)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun RowScope.Figure(number: String, what: String) {
    Column(
        Modifier.weight(1f).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(14.dp).semantics(mergeDescendants = true) {},
    ) {
        Text(number, style = MaterialTheme.typography.headlineSmall)
        Text(what, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Past(delivery: PastDelivery) {
    val delivered = delivery.status == AssignmentStatus.COMPLETED
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text("${delivery.orderNumber}, ${delivery.area}", style = MaterialTheme.typography.titleSmall)
            Text(
                if (delivered) "Delivered at ${timeOfDay(delivery.endedAt)}" else listOfNotNull("Not delivered", delivery.reason).joinToString(": "),
                color = if (delivered) MaterialTheme.shopColors.inStock else MaterialTheme.colorScheme.error,
            )
            if (delivery.cashCollected > 0) Text("${rupees(delivery.cashCollected)} in cash", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        delivery.earning?.let { Text(rupees(it), style = MaterialTheme.typography.titleSmall) }
    }
}
