package app.drift

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Server logins (#56), encrypted with an AES-GCM key that lives in the Android Keystore and never
 * leaves it. Stored in secrets.bin: not a .json file, so Drift's backup zip skips it, and excluded
 * from Google's backup too (res/xml). On a new or restored phone the key is gone, so the file can't
 * be read: Drift then simply asks you to sign in again.
 *
 * Never log, toast or share anything from here.
 */
object Secrets {
    private const val ALIAS = "drift_secrets_v1"
    private const val FILE = "secrets.bin"
    private var cache: MutableMap<String, String>? = null

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    @Synchronized
    private fun all(context: Context): MutableMap<String, String> = cache ?: runCatching {
        val raw = File(context.filesDir, FILE).readText()
        val (iv, ct) = raw.split(":").let { Base64.decode(it[0], Base64.NO_WRAP) to Base64.decode(it[1], Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val o = JSONObject(String(c.doFinal(ct), Charsets.UTF_8))
        o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap()
    }.getOrElse { mutableMapOf() }.also { cache = it }

    @Synchronized
    private fun save(context: Context, m: Map<String, String>) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val ct = c.doFinal(JSONObject(m).toString().toByteArray(Charsets.UTF_8))
        val f = File(context.filesDir, FILE)
        val tmp = File(context.filesDir, "$FILE.tmp")
        tmp.writeText(Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP))
        tmp.renameTo(f)
    }

    fun get(context: Context, name: String): String? = all(context)[name]

    @Synchronized
    fun put(context: Context, name: String, value: String?) {
        val m = all(context)
        if (value == null) m.remove(name) else m[name] = value
        save(context, m)
    }

    /** Removes every secret whose name starts with [prefix] (a removed server). */
    @Synchronized
    fun removeAll(context: Context, prefix: String) {
        val m = all(context)
        if (m.keys.removeAll { it.startsWith(prefix) }) save(context, m)
    }

    const val FILE_NAME = FILE
}
