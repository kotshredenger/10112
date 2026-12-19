package com.pococam.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs
import kotlin.math.max

/** Просмотр фото/видео: свайп влево-вправо, поделиться, удалить. */
class ViewerActivity : AppCompatActivity() {

    private var items = mutableListOf<MediaItem>()
    private var index = 0
    private var loadToken = 0

    private lateinit var image: ImageView
    private lateinit var video: VideoView
    private lateinit var playBtn: ImageView
    private lateinit var counter: TextView
    private lateinit var bar: View

    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
            if (r.resultCode == RESULT_OK) onDeleted()
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun icon(res: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        setColorFilter(Color.WHITE)
        setPadding(dp(14), dp(14), dp(14), dp(14))
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        index = intent.getIntExtra("index", 0)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, FrameLayout.LayoutParams(-1, -1))
        video = VideoView(this).apply { visibility = View.GONE }
        root.addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        playBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.WHITE)
            setBackgroundColor(Color.parseColor("#80000000"))
            setPadding(dp(18), dp(18), dp(18), dp(18))
            visibility = View.GONE
        }
        root.addView(playBtn, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))

        val barLayout = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#66000000"))
        }
        barLayout.addView(icon(R.drawable.ic_back) { finish() }, LinearLayout.LayoutParams(dp(52), dp(52)))
        counter = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
        }
        barLayout.addView(counter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        barLayout.addView(icon(R.drawable.ic_share) { shareCurrent() }, LinearLayout.LayoutParams(dp(52), dp(52)))
        barLayout.addView(icon(R.drawable.ic_delete) { deleteCurrent() }, LinearLayout.LayoutParams(dp(52), dp(52)))
        bar = barLayout
        root.addView(barLayout, FrameLayout.LayoutParams(-1, dp(52), Gravity.TOP))
        setContentView(root)

        playBtn.setOnClickListener {
            if (video.visibility == View.VISIBLE) {
                video.start()
                playBtn.visibility = View.GONE
            } else {
                startVideo()
            }
        }
        video.setOnClickListener {
            if (video.isPlaying) {
                video.pause()
                playBtn.visibility = View.VISIBLE
            }
        }

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                bar.visibility = if (bar.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > dp(80) && abs(dx) > abs(dy) * 1.5f) {
                    go(if (dx < 0) 1 else -1)
                    return true
                }
                return false
            }
        })
        root.setOnTouchListener { _, e -> detector.onTouchEvent(e); true }
        video.setOnTouchListener { _, e -> detector.onTouchEvent(e); false }

        Thread {
            val list = MediaRepo.query(this)
            runOnUiThread {
                items = list.toMutableList()
                if (items.isEmpty()) finish() else {
                    index = index.coerceIn(0, items.size - 1)
                    show()
                }
            }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        if (video.visibility == View.VISIBLE && video.isPlaying) {
            video.pause()
            playBtn.visibility = View.VISIBLE
        }
    }

    private fun go(dir: Int) {
        val n = index + dir
        if (n in items.indices) {
            index = n
            show()
        }
    }

    private fun show() {
        if (items.isEmpty()) return
        val item = items[index]
        video.stopPlayback()
        video.visibility = View.GONE
        image.visibility = View.VISIBLE
        playBtn.visibility = if (item.isVideo) View.VISIBLE else View.GONE
        counter.text = "${index + 1} / ${items.size}"

        val token = ++loadToken
        Thread {
            val bmp: Bitmap? = try {
                if (item.isVideo) contentResolver.loadThumbnail(item.uri, Size(1080, 1080), null)
                else decode(item)
            } catch (_: Exception) {
                null
            }
            runOnUiThread { if (token == loadToken) image.setImageBitmap(bmp) }
        }.start()
    }

    private fun decode(item: MediaItem): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, item.uri)) { dec, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = max(w, h).toFloat() / 2400f
            if (scale > 1f) dec.setTargetSize((w / scale).toInt(), (h / scale).toInt())
        }

    private fun startVideo() {
        val item = items.getOrNull(index) ?: return
        if (!item.isVideo) return
        video.setOnCompletionListener { show() }
        video.setOnPreparedListener { it.start() }
        video.setVideoURI(item.uri)
        image.visibility = View.GONE
        video.visibility = View.VISIBLE
        playBtn.visibility = View.GONE
    }

    private fun shareCurrent() {
        val item = items.getOrNull(index) ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (item.isVideo) "video/*" else "image/*"
            putExtra(Intent.EXTRA_STREAM, item.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Поделиться"))
    }

    private fun deleteCurrent() {
        val item = items.getOrNull(index) ?: return
        MediaRepo.requestDelete(this, listOf(item.uri), deleteLauncher) { onDeleted() }
    }

    private fun onDeleted() {
        if (index in items.indices) items.removeAt(index)
        if (items.isEmpty()) {
            finish()
        } else {
            index = index.coerceAtMost(items.size - 1)
            show()
        }
    }
}
