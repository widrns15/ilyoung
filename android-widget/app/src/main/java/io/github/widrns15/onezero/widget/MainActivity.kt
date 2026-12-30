package io.github.widrns15.onezero.widget

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Setup screen: the feed URL (with its token) and the app address, then a first fetch. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val feedUrl = findViewById<EditText>(R.id.feedUrl)
        val appUrl = findViewById<EditText>(R.id.appUrl)
        val status = findViewById<TextView>(R.id.status)
        val save = findViewById<Button>(R.id.save)

        // Only the token differs between couples: prefill everything else.
        feedUrl.setText(FeedStore.feedUrl(this) ?: FEED_BASE)
        appUrl.setText(FeedStore.appUrl(this) ?: APP_URL)
        status.text = describe()

        save.setOnClickListener {
            val feed = feedUrl.text.toString().trim()
            val app = appUrl.text.toString().trim()
            if (!feed.contains("widget-feed") || feed.substringAfter("token=", "").isBlank()) {
                status.text = "주소 맨 끝 token= 뒤에 토큰을 붙여 넣어 주세요"
                return@setOnClickListener
            }
            FeedStore.saveUrls(this, feed, app)
            save.isEnabled = false
            status.text = "불러오는 중…"
            thread {
                val result = runCatching { FeedStore.refresh(this) }
                runOnUiThread {
                    save.isEnabled = true
                    status.text = result.fold({ describe() }, { "실패: ${it.message}" })
                    OneZeroWidget.renderAll(this)
                    OneZeroWidget.schedule(this)
                }
            }
        }
    }

    private companion object {
        const val FEED_BASE = "https://vgagjffjwrjhkjkqopxw.functions.supabase.co/widget-feed?token="
        const val APP_URL = "https://ilyoung.vercel.app"
    }

    private fun describe(): String {
        val feed = FeedStore.cached(this) ?: return "아직 불러온 적이 없어요"
        val at = SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(feed.fetchedAt))
        val dday = feed.ddayToday()?.let { "D+$it · " }.orEmpty()
        return "연결됨 · ${dday}다가오는 일정 ${feed.upcoming().size}개 (마지막 갱신 $at)"
    }
}
