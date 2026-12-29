package dev.swipetune.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal interface CredentialStore {
    fun read(): JSONObject
    fun write(value: JSONObject)
}

/** Credentials and PKCE verifier never enter SharedPreferences or Android backups. */
internal class ServiceCredentials(context: Context, private val service: String) : CredentialStore {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("$service-credentials.enc"))
    private val key: SecretKey
        get() {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return (store.getKey("swipetune.$service", null) as? SecretKey)
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder("swipetune.$service", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                    generateKey()
                }
        }

    @Synchronized override fun read(): JSONObject {
        if (!file.baseFile.exists()) return JSONObject()
        return try {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
        } catch (_: Exception) {
            error("Couldn’t open saved $service credentials. Disconnect and connect again.")
        }
    }

    @Synchronized override fun write(value: JSONObject) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        val output = file.startWrite()
        try {
            output.write(cipher.iv + cipher.doFinal(value.toString().toByteArray(Charsets.UTF_8)))
            file.finishWrite(output)
        } catch (error: Exception) { file.failWrite(output); throw error }
    }

    @Synchronized fun clear() = file.delete()
}
