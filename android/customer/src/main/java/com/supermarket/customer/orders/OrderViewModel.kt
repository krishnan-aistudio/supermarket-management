package com.supermarket.customer.orders

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.CancelRequest
import com.supermarket.core.api.Order
import com.supermarket.core.api.PaymentProof
import com.supermarket.core.api.PaymentSession
import com.supermarket.core.api.ProblemReport
import com.supermarket.core.api.ReportRequest
import com.supermarket.core.api.SimulatedPayment
import com.supermarket.core.api.Tracking
import com.supermarket.core.api.track
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.Submission
import com.supermarket.core.ui.load
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** @param payNow opens the payment page at once, the first time */
class OrderViewModel(private val id: String, private val payNow: Boolean, private val client: ApiClient, private val saved: SavedStateHandle) : ViewModel() {
    private val shop = client.shop
    private val current = MutableStateFlow<Load<Order>>(Load.Busy)
    val state: StateFlow<Load<Order>> = current.asStateFlow()

    private val tracked = MutableStateFlow<Tracking?>(null)
    val tracking: StateFlow<Tracking?> = tracked.asStateFlow()

    val payment = Submission(viewModelScope)
    val simulated = Submission(viewModelScope)
    val cancelling = Submission(viewModelScope)
    val reporting = Submission(viewModelScope)
    /** Ordering again, and the invoice. */
    val other = Submission(viewModelScope)

    private val paying = MutableStateFlow<PaymentSession?>(null)
    /** The payment page to show, for as long as it should be open. */
    val paymentPage: StateFlow<PaymentSession?> = paying.asStateFlow()
    private var proof = CompletableDeferred<PaymentProof?>()

    /** Reads the order again and again while the screen is shown, until nothing more can happen to it. */
    suspend fun follow() {
        while (true) {
            reload()
            val order = current.value.ready
            if (order?.payBefore != null && payNow && saved.get<Boolean>(OPENED) != true) {
                saved[OPENED] = true
                pay()
            }
            if (order?.status?.isFinal == true) return
            delay(if (order?.payBefore != null) 5_000 else 30_000)
        }
    }

    /** Follows the delivery partner while the screen is shown and the order is on its way. */
    suspend fun followCourier() = current.map { it.ready?.status?.isOnItsWay == true }.distinctUntilChanged().collectLatest { onItsWay ->
        if (!onItsWay) {
            tracked.value = null
            return@collectLatest
        }
        // Ends only when the server will not tell. The order itself still says how far it is.
        load {
            client.track(id).collect {
                tracked.value = it
                if (it.status != current.value.ready?.status) reload()
            }
        }
    }

    suspend fun reload() {
        val next = load { shop.order(id) }
        if (next is Load.Ready || current.value !is Load.Ready) current.value = next
    }

    fun retry() {
        current.value = Load.Busy
        viewModelScope.launch { reload() }
    }

    fun pay() = payment.send {
        proof = CompletableDeferred()
        simulated.reset()
        paying.value = shop.openPayment(id)
        val given = proof.await()
        paying.value = null
        // Without a proof the customer closed the page. If they paid after all, the server finds out by itself.
        if (given != null) current.value = Load.Ready(shop.confirmPayment(id, given))
    }

    /** The payment page has closed. */
    fun finishPayment(given: PaymentProof?) {
        proof.complete(given)
    }

    fun simulate(succeed: Boolean) {
        val session = paying.value ?: return
        simulated.send { finishPayment(shop.simulatePayment(session.providerOrderId, SimulatedPayment(succeed))) }
    }

    fun cancel(reason: String) = cancelling.send { current.value = Load.Ready(shop.cancelOrder(id, CancelRequest(reason))) }

    fun report(problem: ProblemReport, photo: ByteArray?) = reporting.send {
        val file = photo?.let { MultipartBody.Part.createFormData("file", "photo.jpg", it.toRequestBody("image/jpeg".toMediaType())) }
        current.value = Load.Ready(shop.reportProblem(id, ReportRequest(listOf(problem)), file))
    }

    /** @param done gets the names of what could not be put in the cart */
    fun reorder(done: (List<String>) -> Unit) = other.send { done(shop.reorder(id).unavailable) }

    fun invoice(number: String, folder: File, open: (File) -> Unit) = other.send {
        val body = shop.invoice(id)
        val file = File(folder, "invoice-$number.pdf")
        withContext(Dispatchers.IO) {
            folder.mkdirs()
            body.use { from -> file.outputStream().use { from.byteStream().copyTo(it) } }
        }
        open(file)
    }

    private companion object {
        const val OPENED = "opened"
    }
}
