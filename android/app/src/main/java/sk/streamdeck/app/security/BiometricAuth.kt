package sk.streamdeck.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * Prihlásenie odtlačkom prsta.
 * Server vydá dlhodobý "bio_token", ktorý sa uloží zašifrovaný kľúčom v Android Keystore.
 * Kľúč sa dá použiť len po úspešnom overení biometriou (BiometricPrompt + CryptoObject).
 */
object BiometricAuth {
    private const val ALIAS = "streamdeck_bio_key"

    fun isAvailable(activity: FragmentActivity): Boolean =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .build()
        )
        return gen.generateKey()
    }

    fun deleteKey() {
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    private suspend fun prompt(activity: FragmentActivity, title: String, subtitle: String, cipher: Cipher): Result<Cipher> =
        suspendCancellableCoroutine { cont ->
            val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val c = result.cryptoObject?.cipher
                    if (cont.isActive) cont.resume(if (c != null) Result.success(c) else Result.failure(IllegalStateException("Chýba cipher")))
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (cont.isActive) cont.resume(Result.failure(Exception(errString.toString())))
                }
            })
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButtonText("Zrušiť")
                .setAllowedAuthenticators(BIOMETRIC_STRONG)
                .build()
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
            cont.invokeOnCancellation { prompt.cancelAuthentication() }
        }

    /** Zašifruje token po overení odtlačkom. Vracia base64(iv + ciphertext). */
    suspend fun encrypt(activity: FragmentActivity, plain: String): Result<String> {
        deleteKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            cipher.init(Cipher.ENCRYPT_MODE, createKey())
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return prompt(activity, "Zapnúť prihlásenie odtlačkom", "Over sa odtlačkom prsta", cipher).mapCatching { c ->
            Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
        }
    }

    /** Dešifruje token po overení odtlačkom. */
    suspend fun decrypt(activity: FragmentActivity, enc: String, username: String?): Result<String> {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: return Result.failure(IllegalStateException("Kľúč neexistuje"))
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, all, 0, 12))
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteKey()
            return Result.failure(Exception("Odtlačky sa zmenili – prihlás sa heslom a zapni biometriu znova"))
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return prompt(activity, "Prihlásenie", "Prihlás sa ako ${username ?: "používateľ"}", cipher).mapCatching { c ->
            String(c.doFinal(all, 12, all.size - 12))
        }
    }
}
