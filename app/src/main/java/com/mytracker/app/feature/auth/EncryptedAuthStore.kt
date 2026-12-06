package com.mytracker.app.feature.auth

import android.content.Context
import android.annotation.SuppressLint
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.jan.supabase.auth.CodeVerifierCache
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Tokens and PKCE verifiers never enter saved UI state, logs, or Android backups. */
@SuppressLint("UseKtx") // Check commit's Boolean result; the KTX helper returns Unit.
class EncryptedAuthStore(context: Context) : SessionManager, CodeVerifierCache {
    private val preferences = context.getSharedPreferences("auth_encrypted", Context.MODE_PRIVATE)
    private val keyAlias = "${context.packageName}.auth.v1"
    private val mutex = Mutex()
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(keyAlias, null) as? SecretKey) ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore",
        ).apply {
            init(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    suspend fun write(name: String, value: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val editor = preferences.edit()
            if (value == null) editor.remove(name) else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key())
                cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
                val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
                editor.putString(name, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP))
            }
            check(editor.commit()) { "Could not persist authentication state" }
        }
    }

    suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val value = preferences.getString(name, null) ?: return@withLock null
            try {
                val bytes = Base64.decode(value, Base64.NO_WRAP)
                require(bytes.size > 28)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                cipher.updateAAD(name.toByteArray(Charsets.UTF_8))
                String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A lost/invalidated keystore key requires signing in again.
                check(preferences.edit().remove(name).commit())
                null
            }
        }
    }

    override suspend fun saveSession(session: UserSession) = write("session", json.encodeToString(session))
    override suspend fun loadSession(): UserSession? {
        val encoded = read("session") ?: return null
        return try { json.decodeFromString<UserSession>(encoded) } catch (_: IllegalArgumentException) {
            deleteSession()
            null
        }
    }
    override suspend fun deleteSession() = write("session", null)
    override suspend fun saveCodeVerifier(codeVerifier: String) = write("verifier", codeVerifier)
    override suspend fun loadCodeVerifier(): String? = read("verifier")
    override suspend fun deleteCodeVerifier() = write("verifier", null)
}
