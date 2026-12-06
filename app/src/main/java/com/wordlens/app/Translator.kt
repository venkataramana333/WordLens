package com.wordlens.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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

    fun translate(text: String, target: String): String? =
        viaGoogle(text, target) ?: viaMyMemory(text, target)

    private fun httpGet(url: String): String? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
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
