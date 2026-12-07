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

/** main = best translation, roman = same words in English letters, alts = other common words. */
data class TranslationResult(
    val main: String,
    val roman: String?,
    val alts: List<String>
)

object Translator {

    /**
     * Tries Google first. If it has not answered within 2.5 seconds, the backup
     * service starts in parallel and whichever succeeds first is used.
     */
    fun translate(text: String, target: String): TranslationResult? {
        val result = AtomicReference<TranslationResult?>(null)
        val latch = CountDownLatch(1)
        val pending = AtomicInteger(1)

        fun run(job: () -> TranslationResult?) {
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

    private fun viaGoogle(text: String, target: String): TranslationResult? {
        val q = URLEncoder.encode(text, "UTF-8")
        val body = httpGet(
            "https://translate.googleapis.com/translate_a/single" +
                "?client=gtx&sl=en&tl=$target&dt=t&dt=bd&dt=rm&q=$q"
        ) ?: return null
        return try {
            val root = JSONArray(body)

            // Main translation + romanization
            val segs = root.getJSONArray(0)
            val sb = StringBuilder()
            var roman: String? = null
            for (i in 0 until segs.length()) {
                val seg = segs.optJSONArray(i) ?: continue
                if (!seg.isNull(0)) {
                    sb.append(seg.optString(0))
                } else if (seg.length() > 2 && !seg.isNull(2)) {
                    roman = seg.optString(2)
                }
            }
            val main = sb.toString().trim()
            if (main.isEmpty()) return null

            // Other common words (dictionary entries, most common first)
            val scored = ArrayList<Pair<String, Double>>()
            val dict = root.optJSONArray(1)
            if (dict != null) {
                for (i in 0 until dict.length()) {
                    val entry = dict.optJSONArray(i) ?: continue
                    val items = entry.optJSONArray(2) ?: continue
                    for (j in 0 until items.length()) {
                        val item = items.optJSONArray(j) ?: continue
                        val w = item.optString(0)
                        val score = if (item.length() > 3 && !item.isNull(3)) item.optDouble(3, 0.0) else 0.0
                        if (w.isNotBlank() && w != "null") scored.add(w to score)
                    }
                }
            }
            val alts = scored
                .sortedByDescending { it.second }
                .map { it.first }
                .distinct()
                .filter { !it.equals(main, ignoreCase = true) }
                .take(4)

            val r = roman?.trim()?.takeIf { it.isNotEmpty() && !it.equals(main, ignoreCase = true) }
            TranslationResult(main, r, alts)
        } catch (e: Exception) {
            null
        }
    }

    private fun viaMyMemory(text: String, target: String): TranslationResult? {
        val q = URLEncoder.encode(text, "UTF-8")
        val body = httpGet("https://api.mymemory.translated.net/get?q=$q&langpair=en|$target")
            ?: return null
        return try {
            val t = JSONObject(body).getJSONObject("responseData").getString("translatedText")
            if (t.isBlank()) null else TranslationResult(t, null, emptyList())
        } catch (e: Exception) {
            null
        }
    }
}
