package com.alphatunnel.app.data

import android.util.Base64
import java.security.SecureRandom
import java.security.Security
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.json.JSONObject

/**
 * The .aph locked-share format: a profile sealed with a share password.
 *
 * Envelope (JSON text, saved with the .aph extension):
 *   {"magic":"APH1","salt":b64,"iv":b64,"data":b64,"expiresAt":ms|null,"issuer":""}
 * The key is Argon2id(password, salt) — no static key exists anywhere, so a
 * leaked file reveals nothing without the password, and generic decryptors
 * have nothing to extract from the app. The payload is AES-256-GCM over the
 * full profile JSON. On import the profile is forced locked (connect-only:
 * no view, edit, delete-protection bypass or re-export) and SHARED origin.
 */
object AphFormat {

    private const val MAGIC = "APH1"
    private val json = Json { ignoreUnknownKeys = true }

    fun isAph(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith("{") && trimmed.contains("\"$MAGIC\"")
    }

    private fun ensureBouncyCastle() {
        runCatching {
            val current = Security.getProvider("BC")
            if (current !is BouncyCastleProvider) {
                Security.removeProvider("BC")
                Security.insertProviderAt(BouncyCastleProvider(), 1)
            }
        }
    }

    private fun deriveKey(password: String, salt: ByteArray): ByteArray {
        ensureBouncyCastle()
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(3)
            .withMemoryAsKB(64 * 1024)
            .withParallelism(1)
            .withSalt(salt)
            .build()
        val generator = Argon2BytesGenerator()
        generator.init(params)
        val key = ByteArray(32)
        generator.generateBytes(password.toCharArray(), key)
        return key
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun unb64(value: String): ByteArray = Base64.decode(value, Base64.DEFAULT)

    /** Seal [profile] under [password]. [expiresAt] is epoch ms, or null for no expiry. */
    fun seal(profile: Profile, password: String, expiresAt: Long?): String {
        require(password.length >= 4) { "Share password must be at least 4 characters" }
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val key = deriveKey(password, salt)
        val lockedProfile = profile.copy(
            locked = true,
            origin = ProfileOrigin.SHARED,
            expiresAt = expiresAt
        )
        val plaintext = json.encodeToString(Profile.serializer(), lockedProfile)
            .toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val sealed = cipher.doFinal(plaintext)
        val envelope = JSONObject()
            .put("magic", MAGIC)
            .put("salt", b64(salt))
            .put("iv", b64(iv))
            .put("data", b64(sealed))
            .put("issuer", profile.issuer)
        if (expiresAt != null) envelope.put("expiresAt", expiresAt) else envelope.put("expiresAt", JSONObject.NULL)
        return envelope.toString()
    }

    /**
     * Open a .aph envelope. Throws IllegalArgumentException with a
     * user-readable message on wrong password, corruption or expiry.
     */
    fun open(text: String, password: String): Profile {
        val envelope = try {
            JSONObject(text.trim())
        } catch (e: Exception) {
            throw IllegalArgumentException("Not a valid .aph file")
        }
        if (envelope.optString("magic") != MAGIC) {
            throw IllegalArgumentException("Not a valid .aph file")
        }
        val expiresAt = if (envelope.isNull("expiresAt")) null else envelope.optLong("expiresAt")
        if (expiresAt != null && System.currentTimeMillis() > expiresAt) {
            throw IllegalArgumentException("This share has expired")
        }
        val key = deriveKey(password, unb64(envelope.getString("salt")))
        val iv = unb64(envelope.getString("iv"))
        val sealed = unb64(envelope.getString("data"))
        val plaintext = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.doFinal(sealed)
        } catch (e: Exception) {
            throw IllegalArgumentException("Wrong password or corrupted file")
        }
        val profile = json.decodeFromString(Profile.serializer(), String(plaintext, Charsets.UTF_8))
        return profile.copy(locked = true, origin = ProfileOrigin.SHARED, expiresAt = expiresAt)
    }
}
