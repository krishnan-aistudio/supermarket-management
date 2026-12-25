package com.supermarket.delivery.work

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.ApiError
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.ui.Load
import com.supermarket.core.ui.Submission
import com.supermarket.core.ui.load
import com.supermarket.delivery.api.Assignment
import com.supermarket.delivery.api.AssignmentStatus
import com.supermarket.delivery.api.DeclineRequest
import com.supermarket.delivery.api.DutyRequest
import com.supermarket.delivery.api.Partner
import com.supermarket.delivery.api.PartnerApi
import com.supermarket.delivery.api.StepRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** @param problem why it could not be read again. What is here is from before that. */
data class Work(val partner: Partner, val assignments: List<Assignment>, val problem: ApiError? = null) {
    val offers get() = assignments.filter { it.status == AssignmentStatus.OFFERED }
    val accepted get() = assignments.filter { it.status == AssignmentStatus.ACCEPTED }
    /** From accepting an order until it is delivered, and never off duty. */
    val sharesLocation get() = partner.onDuty && accepted.isNotEmpty()
}

class WorkViewModel(private val client: ApiClient) : ViewModel() {
    private val api = client.service(PartnerApi::class.java)
    private val current = MutableStateFlow<Load<Work>>(Load.Busy)
    val state: StateFlow<Load<Work>> = current.asStateFlow()

    /** Going online and offline, and signing out. */
    val duty = Submission(viewModelScope)
    /** Accepting and declining. */
    val answer = Submission(viewModelScope)
    val step = Submission(viewModelScope)

    /** Goes up with every change made here, so that an older answer from the server does not undo it on the screen. */
    private var changes = 0

    /** Reads again and again while the app is open. New deliveries show up this way even without push messages. */
    suspend fun follow() {
        while (true) {
            refresh()
            delay(if (current.value.ready?.partner?.onDuty == true) 5_000 else 30_000)
        }
    }

    suspend fun refresh() {
        val before = changes
        val next = load { Work(api.me(), api.assignments()) }
        if (before != changes) return
        val old = current.value.ready
        current.value = if (next is Load.Failed && old != null && next.error.status != 403) Load.Ready(old.copy(problem = next.error)) else next
    }

    fun setDuty(onDuty: Boolean, position: GeoPoint? = null) = duty.send {
        val partner = api.setDuty(DutyRequest(onDuty, position))
        change { it.copy(partner = partner, assignments = if (onDuty) it.assignments else emptyList()) }
    }

    fun signOut() = duty.send {
        // Off duty first. The server refuses that while there is an order on board.
        if (current.value.ready?.partner?.onDuty == true) api.setDuty(DutyRequest(false))
        load { client.shop.logout() }
        client.session.clear()
    }

    fun accept(id: String, done: () -> Unit) = answer.send { put(orRefresh { api.accept(id) }); done() }

    fun decline(id: String) = answer.send { put(orRefresh { api.decline(id, DeclineRequest()) }) }

    /** The [photo] goes first, because a finished delivery takes none. */
    fun report(id: String, request: StepRequest, photo: ByteArray? = null) = step.send {
        orRefresh {
            if (photo != null) put(api.addPhoto(id, MultipartBody.Part.createFormData("file", "photo.jpg", photo.toRequestBody("image/jpeg".toMediaType()))))
            put(api.report(id, request))
        }
    }

    /** When the server says no, the screen may be behind. */
    private suspend fun <T> orRefresh(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiError) {
        if (e.status == 409 || e.status == 404 || e.code == "WRONG_CODE") refresh()
        throw e
    }

    private fun put(assignment: Assignment) = change { work ->
        val live = assignment.status == AssignmentStatus.OFFERED || assignment.status == AssignmentStatus.ACCEPTED
        work.copy(assignments = work.assignments.mapNotNull { if (it.id != assignment.id) it else assignment.takeIf { live } })
    }

    private fun change(update: (Work) -> Work) {
        changes++
        current.update { load -> load.ready?.let { Load.Ready(update(it).copy(problem = null)) } ?: load }
    }
}
