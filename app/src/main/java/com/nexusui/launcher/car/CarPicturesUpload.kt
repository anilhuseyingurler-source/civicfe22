package com.nexusui.launcher.car

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nexusui.launcher.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The Car pictures wizard's GitHub token: a fine-grained token for the public NexusUI repository only (Contents: Read
 * and write), pasted once on the owner's head unit. Kept encrypted with a key in the Android Keystore that never leaves
 * the device; never built into the app.
 */
class UploadToken(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("car_pictures_upload", Context.MODE_PRIVATE)

    val isSet: Boolean get() = prefs.contains(DATA)

    fun get(): String? = runCatching {
        val data = Base64.decode(prefs.getString(DATA, null) ?: return null, Base64.NO_WRAP)
        val iv = Base64.decode(prefs.getString(IV, null) ?: return null, Base64.NO_WRAP)
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        String(c.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    fun set(token: String) {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(token.trim().toByteArray(Charsets.UTF_8))
        prefs.edit().putString(DATA, Base64.encodeToString(data, Base64.NO_WRAP))
            .putString(IV, Base64.encodeToString(c.iv, Base64.NO_WRAP)).apply()
    }

    fun remove() {
        prefs.edit().clear().apply()
        runCatching { KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(ALIAS) }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(STORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val ALIAS = "car_pictures_upload"
        const val CIPHER = "AES/GCM/NoPadding"
        const val DATA = "token"
        const val IV = "iv"
    }
}

/**
 * Publishes rendered pictures to the "cars" release of the public NexusUI repository (where [CarCatalog] reads from),
 * through GitHub's REST API. A file with the same name is replaced. cars.json goes last, so a head unit reading it
 * never finds a picture listed that isn't there yet.
 */
class CarPicturesUpload(private val token: String) {
    private val repo = "iamfercatapang/NexusUI"
    private val tag = "cars"

    private data class Release(val id: Long, val assets: Map<String, Long>)

    /** Checks the token can reach the release (for the wizard's token step). Throws with a readable message if not. */
    fun check() { release() }

    /** The release's cars.json as it is now (a public file: read without the token). */
    fun catalog(): String {
        val c = (URL(CarCatalog.CATALOG_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true; useCaches = false
            setRequestProperty("User-Agent", "NexusUI/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (c.responseCode !in 200..299) error("Couldn't read cars.json (HTTP ${c.responseCode})")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    /** Uploads [files] (each replacing any file of its name), then [catalogJson] as cars.json. [progress]: files done. */
    fun publish(files: List<File>, catalogJson: String, progress: (Int) -> Unit) {
        var r = release()
        files.forEachIndexed { i, f ->
            put(r, f.name, f.readBytes(), "image/webp")
            progress(i + 1)
        }
        r = release()
        put(r, "cars.json", catalogJson.toByteArray(Charsets.UTF_8), "application/json")
    }

    private fun put(r: Release, name: String, bytes: ByteArray, type: String) {
        r.assets[name]?.let { old ->
            val d = open("https://api.github.com/repos/$repo/releases/assets/$old", "DELETE")
            try { ok(d) } finally { d.disconnect() }
        }
        val u = open("https://uploads.github.com/repos/$repo/releases/${r.id}/assets?name=" + URLEncoder.encode(name, "UTF-8"), "POST")
        try {
            u.doOutput = true
            u.setRequestProperty("Content-Type", type)
            u.setFixedLengthStreamingMode(bytes.size)
            u.outputStream.use { it.write(bytes) }
            ok(u)
        } finally { u.disconnect() }
    }

    private fun release(): Release {
        val c = open("https://api.github.com/repos/$repo/releases/tags/$tag", "GET")
        val o = try { ok(c); JSONObject(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
        val assets = HashMap<String, Long>()
        // A release lists up to 30 assets inline; page through all of them.
        var page = 1
        while (true) {
            val a = open("https://api.github.com/repos/$repo/releases/${o.getLong("id")}/assets?per_page=100&page=$page", "GET")
            val arr = try { ok(a); JSONArray(a.inputStream.bufferedReader().readText()) } finally { a.disconnect() }
            for (i in 0 until arr.length()) arr.getJSONObject(i).let { assets[it.getString("name")] = it.getLong("id") }
            if (arr.length() < 100) break
            page++
        }
        return Release(o.getLong("id"), assets)
    }

    private fun ok(c: HttpURLConnection) {
        val code = c.responseCode
        if (code in 200..299) return
        val why = when (code) {
            401 -> "The token isn't valid (or has expired)"
            403, 404 -> "The token can't write to $repo (it needs Contents: Read and write on that repository)"
            else -> "GitHub answered $code"
        }
        error(why)
    }

    private fun open(url: String, method: String, accept: String = "application/vnd.github+json"): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000; readTimeout = 60_000; instanceFollowRedirects = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "NexusUI/${BuildConfig.VERSION_NAME}")
        }
}
