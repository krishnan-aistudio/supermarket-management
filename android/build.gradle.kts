import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

/**
 * What push messages need, by the names under which Firebase looks for it. Comes from android/google-services.json, which the
 * Firebase console makes with both apps in it. Empty without that file, and then the apps show no push messages.
 */
extra["firebaseValues"] = fun(app: String): Map<String, String> {
    val file = file("google-services.json").takeIf { it.exists() && it.length() > 0 } ?: return emptyMap()
    val json = JsonSlurper().parse(file) as Map<*, *>
    val project = json["project_info"] as Map<*, *>
    val client = (json["client"] as List<*>).map { it as Map<*, *> }.find {
        val info = it["client_info"] as Map<*, *>
        (info["android_client_info"] as Map<*, *>)["package_name"] == app
    } ?: error("google-services.json does not have the app $app")
    return mapOf(
        "google_app_id" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"].toString(),
        "google_api_key" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"].toString(),
        "gcm_defaultSenderId" to project["project_number"].toString(),
        "project_id" to project["project_id"].toString(),
    )
}
