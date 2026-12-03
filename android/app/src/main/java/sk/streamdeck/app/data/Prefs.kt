package sk.streamdeck.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import sk.streamdeck.app.BuildConfig
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Nastavenia + šifrované uloženie tokenu (Android Keystore, AES-GCM). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("streamdeck", Context.MODE_PRIVATE)

    var apiBaseUrl: String
        get() = sp.getString("api_base_url", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.API_BASE_URL
        set(v) = sp.edit().putString("api_base_url", v.trim()).apply()

    val deviceUid: String
        get() = sp.getString("device_uid", null) ?: ("and-" + UUID.randomUUID().toString().replace("-", "").take(20)).also {
            sp.edit().putString("device_uid", it).apply()
        }

    var theme: String // system|light|dark
        get() = sp.getString("theme", "system")!!
        set(v) = sp.edit().putString("theme", v).apply()

    var dynamicColor: Boolean
        get() = sp.getBoolean("dynamic_color", true)
        set(v) = sp.edit().putBoolean("dynamic_color", v).apply()

    var haptics: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit().putBoolean("haptics", v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("keep_screen_on", true)
        set(v) = sp.edit().putBoolean("keep_screen_on", v).apply()

    /** Režim zobrazenia: celá obrazovka, len tlačidlá. Pamätá sa aj po reštarte. */
    var displayMode: Boolean
        get() = sp.getBoolean("display_mode", false)
        set(v) = sp.edit().putBoolean("display_mode", v).apply()

    /** Pripnúť obrazovku (screen pinning) v režime zobrazenia – aplikácia sa nedá jednoducho zavrieť. */
    var pinScreen: Boolean
        get() = sp.getBoolean("pin_screen", false)
        set(v) = sp.edit().putBoolean("pin_screen", v).apply()

    /** Tlačidlá v režime zobrazenia vyplnia celú plochu (nemusia byť štvorcové). */
    var displayFill: Boolean
        get() = sp.getBoolean("display_fill", true)
        set(v) = sp.edit().putBoolean("display_fill", v).apply()

    var activeProfileUid: String?
        get() = sp.getString("active_profile", null)
        set(v) = sp.edit().putString("active_profile", v).apply()

    var activeHostUid: String?
        get() = sp.getString("active_host", null)
        set(v) = sp.edit().putString("active_host", v).apply()

    var userJson: String?
        get() = sp.getString("user", null)
        set(v) = sp.edit().putString("user", v).apply()

    var token: String?
        get() = sp.getString("token", null)?.let { decrypt(it) }
        set(v) = sp.edit().putString("token", v?.let { encrypt(it) }).apply()

    /** Biometrický token je šifrovaný kľúčom, ktorý vyžaduje odtlačok prsta (pozri BiometricAuth). */
    var bioTokenEnc: String?
        get() = sp.getString("bio_token", null)
        set(v) = sp.edit().putString("bio_token", v).apply()

    var bioUserId: Int
        get() = sp.getInt("bio_user_id", 0)
        set(v) = sp.edit().putInt("bio_user_id", v).apply()

    var bioUsername: String?
        get() = sp.getString("bio_username", null)
        set(v) = sp.edit().putString("bio_username", v).apply()

    var hostsJson: String?
        get() = sp.getString("hosts", null)?.let { decrypt(it) }
        set(v) = sp.edit().putString("hosts", v?.let { encrypt(it) }).apply()

    var skippedVersionCode: Int
        get() = sp.getInt("skipped_version", 0)
        set(v) = sp.edit().putInt("skipped_version", v).apply()

    fun clearSession() {
        sp.edit().remove("token").remove("user").remove("hosts").apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val out = c.iv + c.doFinal(plain.toByteArray())
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String? = try {
        val all = Base64.decode(enc, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
        String(c.doFinal(all, 12, all.size - 12))
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val ALIAS = "streamdeck_prefs_key"
    }
}
