package sk.streamdeck.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import sk.streamdeck.app.BuildConfig
import java.util.concurrent.TimeUnit

class ApiException(val code: String, message: String) : Exception(message)

/** Klient PHP REST API. */
class Api(private val prefs: Prefs) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun call(method: String, route: String, body: JsonElement? = null, query: Map<String, String> = emptyMap(), auth: Boolean = true): JsonObject =
        withContext(Dispatchers.IO) {
            val url = try {
                prefs.apiBaseUrl.toHttpUrl().newBuilder().apply {
                    addQueryParameter("r", route)
                    query.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
            } catch (e: IllegalArgumentException) {
                throw ApiException("CONFIG", "Neplatná adresa API – nastav ju v nastaveniach servera")
            }
            val reqBody = body?.toString()?.toRequestBody(jsonType)
                ?: if (method == "GET" || method == "DELETE") null else "{}".toRequestBody(jsonType)
            val req = Request.Builder().url(url).method(method, reqBody)
                .header("User-Agent", "StreamDeckAndroid/${BuildConfig.VERSION_NAME}")
                .apply { if (auth) prefs.token?.let { header("Authorization", "Bearer $it") } }
                .build()
            val resp = try {
                http.newCall(req).execute()
            } catch (e: Exception) {
                throw ApiException("NETWORK", "Server nie je dostupný: ${e.message}")
            }
            resp.use {
                val text = it.body?.string().orEmpty()
                val json = try {
                    AppJson.parseToJsonElement(text).jsonObject
                } catch (e: Exception) {
                    throw ApiException("BAD_RESPONSE", "Neplatná odpoveď servera (HTTP ${it.code})")
                }
                if (json["ok"]?.jsonPrimitive?.booleanOrNull != true) {
                    val code = json["error"]?.jsonPrimitive?.content ?: "ERROR"
                    throw ApiException(code, json["message"]?.jsonPrimitive?.content ?: code)
                }
                json
            }
        }

    suspend fun login(login: String, password: String) = call("POST", "auth/login", buildJsonObject {
        put("login", login); put("password", password); put("device_uid", prefs.deviceUid); put("platform", "android")
    }, auth = false)

    suspend fun register(email: String, username: String, password: String) = call("POST", "auth/register", buildJsonObject {
        put("email", email); put("username", username); put("password", password)
        put("device_uid", prefs.deviceUid); put("platform", "android")
    }, auth = false)

    suspend fun bioEnable() = call("POST", "auth/biometric/enable", buildJsonObject { put("device_uid", prefs.deviceUid) })

    suspend fun bioLogin(userId: Int, bioToken: String) = call("POST", "auth/biometric/login", buildJsonObject {
        put("device_uid", prefs.deviceUid); put("user_id", userId); put("bio_token", bioToken)
    }, auth = false)

    suspend fun bioDisable() = call("POST", "auth/biometric/disable", buildJsonObject { put("device_uid", prefs.deviceUid) })

    suspend fun logout() = call("POST", "auth/logout")
    suspend fun me() = call("GET", "auth/me")

    suspend fun registerDevice(name: String, version: String) = call("POST", "devices/register", buildJsonObject {
        put("device_uid", prefs.deviceUid); put("name", name); put("platform", "android"); put("app_version", version)
    })

    suspend fun devices(): List<HostDevice> =
        AppJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(HostDevice.serializer()), call("GET", "devices")["devices"]!!)

    suspend fun deleteDevice(uid: String) = call("DELETE", "devices/$uid")

    suspend fun allProfiles(): List<DeckProfile> =
        AppJson.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(DeckProfile.serializer()), call("GET", "profiles/all")["profiles"]!!)

    suspend fun saveProfile(p: DeckProfile): Int {
        val r = call("PUT", "profiles/${p.uid}", AppJson.encodeToJsonElement(DeckProfile.serializer(), p))
        return r["revision"]?.jsonPrimitive?.content?.toIntOrNull() ?: p.revision
    }

    suspend fun deleteProfile(uid: String) = call("DELETE", "profiles/$uid")

    suspend fun saveSettings(values: Map<String, String>) = call("PUT", "settings", buildJsonObject {
        values.forEach { (k, v) -> put(k, v) }
    })

    suspend fun latestVersion() = call("GET", "version", query = mapOf("platform" to "android"), auth = false)
}
