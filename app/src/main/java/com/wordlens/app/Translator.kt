package com.wordlens.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

object Langs {
    // code to display name
    val list = listOf(
        "te" to "తెలుగు (Telugu)",
        "hi" to "हिन्दी (Hindi)",
        "ta" to "தமிழ் (Tamil)",
        "kn" to "ಕನ್ನಡ (Kannada)",
        "ml" to "മലയാളം (Malayalam)"
    )
}

object Translator {

    /**
     * Tries Google first. If it has not answered within 2.5 seconds, the backup
     * service starts in parallel and whichever succeeds first is used.
     */
    fun translate(text: String, target: String): String? {
        val result = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        val pending = AtomicInteger(1)

        fun run(job: () -> String?) {
            Thread {
                val r = job()
                if (r != null) {
                    result.compareAndSet(null, r)
                    latch.countDown()
                } else if (pending.decrementAndGet() == 0) {
                    latch.countDown()
                }
            }.apply { isDaemon = true }.start()
        }

        run { viaGoogle(text, target) }
        if (!latch.await(2500, TimeUnit.MILLISECONDS)) {
            pending.incrementAndGet()
            run { viaMyMemory(text, target) }
            latch.await(6000, TimeUnit.MILLISECONDS)
        }
        return result.get()
    }

    /** Opens the first internet connection early so the real translation is fast. */
    fun warmUp() {
        Thread {
            httpGet("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=te&dt=t&q=hi")
        }.apply { isDaemon = true }.start()
    }

    private fun httpGet(url: String): String? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 4000
            c.readTimeout = 5000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        }
    }

    private fun viaGoogle(text: String, target: String): String? {
        val q = URLEncoder.encode(text, "UTF-8")
        val body = httpGet(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=$target&dt=t&q=$q"
        ) ?: return null
        return try {
            val arr = JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                sb.append(arr.optJSONArray(i)?.optString(0) ?: "")
            }
            sb.toString().ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }

    private fun viaMyMemory(text: String, target: String): String? {
        val q = URLEncoder.encode(text, "UTF-8")
        val body = httpGet("https://api.mymemory.translated.net/get?q=$q&langpair=en|$target")
            ?: return null
        return try {
            JSONObject(body).getJSONObject("responseData").getString("translatedText").ifBlank { null }
        } catch (e: Exception) {
            null
        }
    }
}
