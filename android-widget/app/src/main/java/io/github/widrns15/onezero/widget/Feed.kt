package io.github.widrns15.onezero.widget

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.json.JSONObject

data class FeedEvent(val title: String, val date: LocalDate, val end: LocalDate?, val recurring: Boolean)

data class Feed(val dday: Int?, val events: List<FeedEvent>, val fetchedAt: Long)

/**
 * The 1+0 `widget-feed` Edge Function (the one the iPhone Scriptable widget reads):
 * `{ today, dday, events: [{ title, date, end?, recurring? }] }`. The last good response is kept,
 * so the widget still shows something offline, like the iPhone widget does.
 */
object FeedStore {
    private const val PREFS = "onezero"
    private const val KEY_FEED_URL = "feed_url"
    private const val KEY_APP_URL = "app_url"
    private const val KEY_CACHE = "cache_json"
    private const val KEY_CACHE_AT = "cache_at"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun feedUrl(c: Context): String? = prefs(c).getString(KEY_FEED_URL, null)
    fun appUrl(c: Context): String? = prefs(c).getString(KEY_APP_URL, null)

    fun saveUrls(c: Context, feedUrl: String, appUrl: String) {
        prefs(c).edit().putString(KEY_FEED_URL, feedUrl).putString(KEY_APP_URL, appUrl.ifBlank { null }).apply()
    }

    fun cached(c: Context): Feed? {
        val raw = prefs(c).getString(KEY_CACHE, null) ?: return null
        return runCatching { parse(raw, prefs(c).getLong(KEY_CACHE_AT, 0)) }.getOrNull()
    }

    /** Downloads and caches the feed; throws with a message the setup screen can show. */
    fun refresh(c: Context): Feed {
        val url = feedUrl(c) ?: error("피드 주소를 먼저 넣어 주세요")
        require(url.startsWith("https://")) { "https:// 로 시작하는 주소가 아니에요" }
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        val body = try {
            if (conn.responseCode == 401) error("토큰이 맞지 않아요 (401)")
            if (conn.responseCode !in 200..299) error("응답 오류 ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
        val now = System.currentTimeMillis()
        val feed = parse(body, now)
        prefs(c).edit().putString(KEY_CACHE, body).putLong(KEY_CACHE_AT, now).apply()
        return feed
    }

    private fun parse(raw: String, at: Long): Feed {
        val json = JSONObject(raw)
        val arr = json.optJSONArray("events")
        val events = (0 until (arr?.length() ?: 0)).mapNotNull { i ->
            val o = arr!!.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                FeedEvent(
                    title = o.getString("title"),
                    date = LocalDate.parse(o.getString("date")),
                    end = o.optString("end").ifBlank { null }?.let(LocalDate::parse),
                    recurring = o.optBoolean("recurring"),
                )
            }.getOrNull()
        }
        return Feed(if (json.isNull("dday")) null else json.optInt("dday"), events, at)
    }
}

/**
 * Same wording as the iPhone widget: "D-Day" while it's on (multi-day events included), else "D-n".
 * Counted from the phone's own today, so a cached feed doesn't freeze the countdown.
 */
fun FeedEvent.label(today: LocalDate): String {
    if (!date.isAfter(today) && !(end ?: date).isBefore(today)) return "D-Day"
    return "D-${ChronoUnit.DAYS.between(today, date)}"
}

/** The cached feed's D-day, moved on by the days since it was fetched. */
fun Feed.ddayToday(now: Long = System.currentTimeMillis()): Int? {
    val d = dday ?: return null
    val fetchedDay = java.time.Instant.ofEpochMilli(fetchedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    return d + ChronoUnit.DAYS.between(fetchedDay, LocalDate.now()).toInt()
}

/** Events still ahead (or ongoing), as of the phone's today. */
fun Feed.upcoming(today: LocalDate = LocalDate.now()) = events.filter { !(it.end ?: it.date).isBefore(today) }
