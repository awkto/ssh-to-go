package io.sshtogo.android.net

import io.sshtogo.android.data.ServerProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Builds Retrofit clients keyed on a server profile. Each profile gets its own client
 * with a fixed baseUrl + Authorization: Bearer interceptor.
 */
object SshToGoClient {

    /**
     * What to show for a failed call. The server explains failures in the
     * body ("session x is already running on y"); Retrofit's own message
     * is only "HTTP 409".
     */
    fun errorMessage(t: Throwable): String {
        val http = t as? retrofit2.HttpException ?: return when (t) {
            is java.net.ConnectException, is java.net.UnknownHostException, is java.net.NoRouteToHostException,
            is java.net.SocketException, is java.io.EOFException -> "can't reach the server"
            is java.net.SocketTimeoutException -> "the server didn't answer in time"
            // OkHttp reports a connection dropped mid-answer as a bare IOException.
            else -> if (t.message.orEmpty().startsWith("unexpected end of stream")) "can't reach the server"
            else t.message ?: t.javaClass.simpleName
        }
        val body = runCatching { http.response()?.errorBody()?.string() }.getOrNull()?.trim().orEmpty()
        val text = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
        }.getOrNull() ?: body
        return if (text.isEmpty() || text.startsWith("<")) "Server error ${http.code()}" else text.take(300)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        // Body logging would expose bearer tokens; keep at BASIC.
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private val clients = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, SshToGoApi>()

    /** One client per server and token: the lists poll, and each OkHttpClient owns a connection pool. */
    fun forProfile(profile: ServerProfile): SshToGoApi =
        clients.getOrPut(profile.baseUrl to profile.token) { build(profile) }

    private fun build(profile: ServerProfile): SshToGoApi {
        val ok = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(BearerInterceptor(profile.token))
            .addInterceptor(loggingInterceptor)
            .build()

        return Retrofit.Builder()
            .baseUrl(profile.baseUrl.trimEnd('/') + "/")
            .client(ok)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SshToGoApi::class.java)
    }

    /**
     * Builds an *unauthenticated* client for the given base URL. Used during initial
     * login to call /api/auth/login before we have a token.
     */
    fun unauthenticated(baseUrl: String): SshToGoApi {
        val ok = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .build()

        return Retrofit.Builder()
            .baseUrl(baseUrl.trimEnd('/') + "/")
            .client(ok)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SshToGoApi::class.java)
    }
}

private class BearerInterceptor(private val token: String) : okhttp3.Interceptor {
    override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
        val req: Request = chain.request().newBuilder()
            .addHeader("Authorization", "Bearer $token")
            .build()
        return chain.proceed(req)
    }
}
