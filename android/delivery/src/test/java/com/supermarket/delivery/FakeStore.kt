package com.supermarket.delivery

import com.supermarket.core.api.ApiClient
import com.supermarket.core.api.Challenge
import com.supermarket.core.api.DeliveryTime
import com.supermarket.core.api.DeliveryType
import com.supermarket.core.api.GeoPoint
import com.supermarket.core.api.OrderStatus
import com.supermarket.core.api.SecretStore
import com.supermarket.core.api.Tokens
import com.supermarket.core.api.User
import com.supermarket.core.api.VehicleType
import com.supermarket.core.api.apiJson
import com.supermarket.delivery.api.Assignment
import com.supermarket.delivery.api.AssignmentStatus
import com.supermarket.delivery.api.DropOff
import com.supermarket.delivery.api.DutyRequest
import com.supermarket.delivery.api.Partner
import com.supermarket.delivery.api.PickupPlace
import com.supermarket.delivery.api.Step
import com.supermarket.delivery.api.StepRequest
import com.supermarket.delivery.api.TrackingReply
import com.supermarket.delivery.api.Vehicle
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.rules.ExternalResource

val rahul = User("u9", "+919876500001", "Rahul Das")

val offer = Assignment(
    "a1", "SM-1001", AssignmentStatus.OFFERED, OrderStatus.READY_FOR_DISPATCH, Instant.now().plusSeconds(60).toString(), "Kaloor, 682031", 2.4, 5, 3.2,
    cashToCollect = 90.0, earning = 35.0, deliveryTime = DeliveryTime(DeliveryType.EXPRESS),
    store = PickupPlace("Test Store", "+914842000000", "1 Main Road, Kochi", GeoPoint(9.97, 76.27)),
)
private val asha = DropOff("Asha Menon", "+919876543210", "12 Lake View, Kochi 682031", "the temple", "Ring twice", GeoPoint(9.99, 76.29))

/** Stands in for the backend and does what it does with one order. Anything it does not know answers 404. */
class FakeStore : ExternalResource() {
    private val server = MockWebServer()
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    /** Answers that differ from the usual ones, by names such as "GET /api/v1/delivery/me". */
    val answers = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    lateinit var client: ApiClient
        private set

    @Volatile var partner = Partner("p1", "DP-0001", "Rahul Das", false, Vehicle(VehicleType.SCOOTER, "KL07AB1234", 20.0), "2030-01-01", showsEarnings = true)
    @Volatile var assignment: Assignment? = null

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val name = "${request.method} ${request.url.encodedPath}"
                return answers[name]?.invoke(request) ?: usual(name, request)
            }
        }
        server.start()
        client = ApiClient(server.url("/").toString(), object : SecretStore {
            private var secret: String? = null
            override fun read() = secret
            override fun write(secret: String?) { this.secret = secret }
        })
    }

    override fun after() = server.close()

    private fun usual(name: String, request: RecordedRequest): MockResponse = when (name) {
        "POST /api/v1/auth/request-otp" -> ok(Challenge("ch1", 30))
        "POST /api/v1/auth/verify-otp" -> ok(tokens)
        "POST /api/v1/auth/logout" -> MockResponse.Builder().code(204).build()
        "GET /api/v1/delivery/me" -> ok(partner)
        "PUT /api/v1/delivery/duty" -> {
            partner = partner.copy(onDuty = apiJson.decodeFromString<DutyRequest>(request.text).onDuty)
            ok(partner)
        }
        "GET /api/v1/delivery/assignments" -> ok(listOfNotNull(assignment))
        "POST /api/v1/delivery/assignments/a1/accept" -> {
            assignment = offer.copy(status = AssignmentStatus.ACCEPTED, orderStatus = OrderStatus.DELIVERY_ASSIGNED, offerExpiresAt = null, customer = asha)
            ok(assignment!!)
        }
        "POST /api/v1/delivery/assignments/a1/reject" -> {
            assignment = null
            ok(offer.copy(status = AssignmentStatus.REJECTED))
        }
        "POST /api/v1/delivery/assignments/a1/status" -> step(apiJson.decodeFromString<StepRequest>(request.text))
        "POST /api/v1/delivery/location" -> ok(TrackingReply(assignment?.status == AssignmentStatus.ACCEPTED))
        else -> problem(404, "NOT_FOUND", "Not found.")
    }

    private fun step(request: StepRequest): MockResponse {
        val now = assignment ?: return problem(409, "ASSIGNMENT_ENDED", "This delivery is no longer yours.")
        if (request.status == Step.DELIVERED && request.code != "4821") return problem(400, "WRONG_CODE", "That is not the right code.")
        val after = now.copy(
            orderStatus = OrderStatus.valueOf(request.status.name),
            status = when (request.status) {
                Step.DELIVERED -> AssignmentStatus.COMPLETED
                Step.DELIVERY_FAILED -> AssignmentStatus.FAILED
                else -> AssignmentStatus.ACCEPTED
            },
        )
        assignment = after.takeIf { it.status == AssignmentStatus.ACCEPTED }
        return ok(after)
    }

    inline fun <reified T> ok(body: T): MockResponse = MockResponse.Builder().body(apiJson.encodeToString(body)).build()

    fun problem(status: Int, code: String, detail: String): MockResponse =
        MockResponse.Builder().code(status).body("""{"code":"$code","detail":"$detail"}""").build()

    fun bodies(name: String): List<String> = requests.filter { "${it.method} ${it.url.encodedPath}" == name }.map { it.text }

    private val RecordedRequest.text get() = body?.utf8().orEmpty()
}

val tokens = Tokens("access", Instant.now().plusSeconds(900).toString(), "refresh", false, rahul)
