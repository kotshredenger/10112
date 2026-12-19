package com.pococam.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors

/** Галерея: сетка фото/видео, тап — просмотр, долгий тап — выбор, корзина — удаление. */
class GalleryActivity : AppCompatActivity() {

    private var items: List<MediaItem> = emptyList()
    private val selected = LinkedHashSet<Long>()

    private lateinit var grid: GridView
    private lateinit var title: TextView
    private lateinit var deleteBtn: ImageView
    private lateinit var emptyText: TextView

    private val cache = LruCache<Long, Bitmap>(150)
    private val pool = Executors.newFixedThreadPool(3)
    private var cellSize = 0

    private val deleteLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
            if (r.resultCode == RESULT_OK) {
                selected.clear()
                load()
            }
        }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { load() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val gridAdapter = object : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = (convertView as? FrameLayout) ?: makeCell()
            val item = items[position]
            val iv = cell.getChildAt(0) as ImageView
            val dur = cell.getChildAt(1) as TextView
            val shade = cell.getChildAt(2)
            val check = cell.getChildAt(3) as TextView

            iv.tag = item.id
            val cached = cache.get(item.id)
            if (cached != null) {
                iv.setImageBitmap(cached)
            } else {
                iv.setImageDrawable(null)
                pool.execute {
                    try {
                        val bmp = contentResolver.loadThumbnail(item.uri, Size(320, 320), null)
                        cache.put(item.id, bmp)
                        runOnUiThread { if (iv.tag == item.id) iv.setImageBitmap(bmp) }
                    } catch (_: Exception) {
                    }
                }
            }

            if (item.isVideo) {
                val s = item.durationMs / 1000
                dur.text = String.format(Locale.US, "▶ %d:%02d", s / 60, s % 60)
                dur.visibility = View.VISIBLE
            } else {
                dur.visibility = View.GONE
            }
            val sel = item.id in selected
            shade.visibility = if (sel) View.VISIBLE else View.GONE
            check.visibility = if (sel) View.VISIBLE else View.GONE
            return cell
        }
    }

    private fun makeCell(): FrameLayout {
        val f = FrameLayout(this)
        f.layoutParams = android.widget.AbsListView.LayoutParams(cellSize, cellSize)
        f.addView(ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#222222"))
        }, FrameLayout.LayoutParams(-1, -1))
        f.addView(TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setShadowLayer(4f, 0f, 0f, Color.BLACK)
            setPadding(dp(6), dp(6), dp(6), dp(4))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
        f.addView(View(this).apply { setBackgroundColor(Color.parseColor("#66FFC83D")) }, FrameLayout.LayoutParams(-1, -1))
        f.addView(TextView(this).apply {
            text = "✓"
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.parseColor("#FFC83D"))
            gravity = Gravity.CENTER
            textSize = 14f
        }, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
            setMargins(0, dp(6), dp(6), 0)
        })
        return f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cellSize = resources.displayMetrics.widthPixels / 3

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        }, LinearLayout.LayoutParams(dp(52), dp(52)))
        title = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
        }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        deleteBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_delete)
            setColorFilter(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            visibility = View.GONE
            setOnClickListener { confirmDelete() }
        }
        bar.addView(deleteBtn, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(52)))

        val content = FrameLayout(this)
        grid = GridView(this).apply {
            numColumns = 3
            horizontalSpacing = 0
            verticalSpacing = 0
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            this.adapter = gridAdapter
            setOnItemClickListener { _, _, pos, _ ->
                if (selected.isNotEmpty()) toggle(items[pos].id)
                else startActivity(Intent(this@GalleryActivity, ViewerActivity::class.java).putExtra("index", pos))
            }
            setOnItemLongClickListener { _, _, pos, _ ->
                toggle(items[pos].id)
                true
            }
        }
        content.addView(grid, FrameLayout.LayoutParams(-1, -1))
        emptyText = TextView(this).apply {
            text = "Пока нет фото и видео"
            setTextColor(Color.parseColor("#888888"))
            textSize = 16f
            visibility = View.GONE
        }
        content.addView(emptyText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (selected.isNotEmpty()) {
                    selected.clear()
                    gridAdapter.notifyDataSetChanged()
                    refreshUi()
                } else {
                    finish()
                }
            }
        })

        // Разрешение на чтение чужих снимков (свои видны и без него)
        val perms = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        val prefs = getSharedPreferences("cam", MODE_PRIVATE)
        if (missing.isNotEmpty() && !prefs.getBoolean("askedMedia", false)) {
            prefs.edit().putBoolean("askedMedia", true).apply()
            permLauncher.launch(missing.toTypedArray())
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroy() {
        super.onDestroy()
        pool.shutdown()
    }

    private fun load() {
        Thread {
            val list = MediaRepo.query(this)
            runOnUiThread {
                items = list
                selected.retainAll(list.map { it.id }.toSet())
                gridAdapter.notifyDataSetChanged()
                refreshUi()
            }
        }.start()
    }

    private fun toggle(id: Long) {
        if (!selected.add(id)) selected.remove(id)
        gridAdapter.notifyDataSetChanged()
        refreshUi()
    }

    private fun refreshUi() {
        title.text = if (selected.isEmpty()) "Галерея · ${items.size}" else "Выбрано: ${selected.size}"
        deleteBtn.visibility = if (selected.isEmpty()) View.GONE else View.VISIBLE
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmDelete() {
        val uris = items.filter { it.id in selected }.map { it.uri }
        if (uris.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            MediaRepo.requestDelete(this, uris, deleteLauncher) {}
        } else {
            AlertDialog.Builder(this)
                .setTitle("Удалить ${uris.size} шт.?")
                .setPositiveButton("Удалить") { _, _ ->
                    MediaRepo.requestDelete(this, uris, deleteLauncher) {
                        selected.clear()
                        load()
                    }
                }
                .setNegativeButton("Отмена", null)
                .show()
        }
    }
}
