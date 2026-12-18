package io.github.deskezz_exe.reanyphone.net

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.security.SecureRandom

/** Helpers for the servers the app starts inside Linux and opens in its pages. */
object LocalServer {

    /** A port on 127.0.0.1 nothing listens on at the moment. */
    suspend fun freePort(): Int = withContext(Dispatchers.IO) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    }

    /** Other apps on the device can reach the port too, so every run gets its own password. */
    fun newPassword(): String = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

    /** Waits until [url] answers with a success, retrying while the server starts; [user] and [password] sign in. */
    suspend fun awaitAnswer(url: String, user: String? = null, password: String? = null) = withContext(Dispatchers.IO) {
        while (true) {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 2_000
                    connection.readTimeout = 5_000
                    if (user != null && password != null) {
                        val token = Base64.encodeToString("$user:$password".toByteArray(), Base64.NO_WRAP)
                        connection.setRequestProperty("Authorization", "Basic $token")
                    }
                    if (connection.responseCode in 200..399) return@withContext
                } finally {
                    connection.disconnect()
                }
            } catch (_: IOException) {
                // Not listening yet.
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private const val POLL_INTERVAL_MS = 500L
}
