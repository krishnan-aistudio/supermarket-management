package com.supermarket.core.api

import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.Response

/** A request that failed. Branch on [code]; show [message] to people. An IOException, so that OkHttp passes it on. */
class ApiError(
    val status: Int,
    val code: String,
    override val message: String,
    /** What is wrong with each field of a form, by field name. */
    val fields: Map<String, String> = emptyMap(),
) : IOException(message) {

    companion object {
        const val OFFLINE = "OFFLINE"
        private const val UNKNOWN = "Something went wrong. Please try again."

        fun offline() = ApiError(0, OFFLINE, "We cannot reach the store. Check your connection and try again.")

        /** For anything that is not an [ApiError] already, such as a reply this version cannot read. */
        fun from(cause: Throwable): ApiError = cause as? ApiError ?: ApiError(0, "UNKNOWN", UNKNOWN)

        internal fun from(response: Response): ApiError {
            val problem = try {
                apiJson.decodeFromString<Problem>(response.body.string())
            } catch (_: SerializationException) {
                // A proxy answered with something else. The status is all there is.
                Problem()
            }
            return ApiError(
                response.code,
                problem.code ?: "UNKNOWN",
                problem.detail ?: UNKNOWN,
                problem.errors.associate { it.field to it.message.replaceFirstChar(Char::uppercase) },
            )
        }
    }

    @Serializable private data class Problem(val code: String? = null, val detail: String? = null, val errors: List<FieldProblem> = emptyList())
    @Serializable private data class FieldProblem(val field: String, val message: String)
}
