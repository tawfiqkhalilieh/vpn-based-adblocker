package com.taw.rootadblocker

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException

class NetworkManager(private val context: Context) {
    private val client = OkHttpClient()
    private val gistUrl = "https://gist.githubusercontent.com/tawfiqkhalilieh/a98ad4438935bbc276e68ea4471e8653/raw/blocked.json"

    fun fetchBlockedDomains(): List<String> {
        return try {
            val request = Request.Builder().url(gistUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Unexpected code $response")
                val jsonString = response.body?.string() ?: "[]"
                parseJson(jsonString)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            loadFallbackDomains()
        }
    }

    private fun parseJson(jsonString: String): List<String> {
        val jsonArray = JSONArray(jsonString)
        val list = mutableListOf<String>()
        for (i in 0 until jsonArray.length()) {
            list.add(jsonArray.getString(i))
        }
        return list
    }

    private fun loadFallbackDomains(): List<String> {
        return try {
            val jsonString = context.assets.open("blocked.json").bufferedReader().use { it.readText() }
            parseJson(jsonString)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
}
