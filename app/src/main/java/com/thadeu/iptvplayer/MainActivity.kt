package com.thadeu.iptvplayer

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

@UnstableApi
class MainActivity : AppCompatActivity() {

    companion object {
        const val DEFAULT_URL = "https://iptv-org.github.io/iptv/index.m3u"
        const val ALL = "All"
    }

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var playerFrame: FrameLayout
    private lateinit var statusText: TextView
    private lateinit var bufferingBar: ProgressBar
    private lateinit var loadingBar: ProgressBar
    private lateinit var listPanel: View
    private lateinit var searchBox: EditText
    private lateinit var groupSpinner: Spinner
    private lateinit var favOnly: CheckBox
    private lateinit var countText: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var adapter: ChannelAdapter
    private lateinit var favs: FavoritesStore
    private lateinit var backCallback: OnBackPressedCallback

    private val handler = Handler(Looper.getMainLooper())
    private var all: List<Channel> = emptyList()
    private var selectedGroup = ALL
    private var loadJob: Job? = null
    private var fullscreen = false
    private var currentName = ""

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadLocal(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        favs = FavoritesStore(this)
        playerView = findViewById(R.id.playerView)
        playerFrame = findViewById(R.id.playerFrame)
        statusText = findViewById(R.id.statusText)
        bufferingBar = findViewById(R.id.bufferingBar)
        loadingBar = findViewById(R.id.loadingBar)
        listPanel = findViewById(R.id.listPanel)
        searchBox = findViewById(R.id.searchBox)
        groupSpinner = findViewById(R.id.groupSpinner)
        favOnly = findViewById(R.id.favOnly)
        countText = findViewById(R.id.countText)
        recycler = findViewById(R.id.recycler)

        backCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() = toggleFullscreen()
        }
        onBackPressedDispatcher.addCallback(this, backCallback)

        setupPlayer()
        setupList()

        findViewById<ImageButton>(R.id.menuButton).setOnClickListener { showMenu(it) }

        applyFullscreenUi(resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)

        val saved = getSharedPreferences("iptv", MODE_PRIVATE).getString("playlist_url", DEFAULT_URL) ?: DEFAULT_URL
        loadUrl(saved)
    }

    // ---------- Player ----------

    private fun setupPlayer() {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android 13) IPTVPlayer/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(15000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> {
                        bufferingBar.visibility = View.VISIBLE
                        showStatus("$currentName — Buffering…")
                    }
                    Player.STATE_READY -> {
                        bufferingBar.visibility = View.GONE
                        statusText.visibility = View.GONE
                    }
                    Player.STATE_ENDED -> {
                        bufferingBar.visibility = View.GONE
                        showStatus("$currentName — Ended")
                    }
                    else -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                bufferingBar.visibility = View.GONE
                showStatus("$currentName — Stream error (${error.errorCodeName})")
            }
        })

        playerView.player = player
        playerView.setFullscreenButtonClickListener { toggleFullscreen() }
    }

    private fun showStatus(text: String) {
        statusText.text = text
        statusText.visibility = View.VISIBLE
    }

    private fun play(ch: Channel) {
        currentName = ch.name
        adapter.playingUrl = ch.url
        adapter.notifyDataSetChanged()
        showStatus("${ch.name} — Connecting…")
        bufferingBar.visibility = View.VISIBLE
        player.setMediaItem(MediaItem.fromUri(ch.url))
        player.prepare()
        player.playWhenReady = true
    }

    // ---------- Fullscreen ----------

    private fun toggleFullscreen() {
        if (fullscreen) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            applyFullscreenUi(false)
            handler.postDelayed({
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }, 1500)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            applyFullscreenUi(true)
        }
    }

    private fun applyFullscreenUi(on: Boolean) {
        fullscreen = on
        backCallback.isEnabled = on
        listPanel.visibility = if (on) View.GONE else View.VISIBLE
        val lp = playerFrame.layoutParams
        lp.height = if (on) ViewGroup.LayoutParams.MATCH_PARENT
        else (220 * resources.displayMetrics.density).toInt()
        playerFrame.layoutParams = lp

        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyFullscreenUi(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    // ---------- List / filters ----------

    private fun setupList() {
        adapter = ChannelAdapter(
            isFav = { favs.contains(it) },
            onPlay = { play(it) },
            onStar = { ch, pos ->
                favs.toggle(ch.url)
                if (favOnly.isChecked) applyFilter() else adapter.notifyItemChanged(pos)
            }
        )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = applyFilter()
        })
        favOnly.setOnCheckedChangeListener { _, _ -> applyFilter() }
    }

    private fun rebuildGroups() {
        val groups = listOf(ALL) + all.flatMap { it.groups }.distinct().sortedBy { it.lowercase() }
        selectedGroup = ALL
        val spinnerAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, groups)
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        groupSpinner.adapter = spinnerAdapter
        groupSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                selectedGroup = groups[pos]
                applyFilter()
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun applyFilter() {
        val q = searchBox.text.toString().trim()
        val list = all.filter { ch ->
            (selectedGroup == ALL || selectedGroup in ch.groups) &&
                (!favOnly.isChecked || favs.contains(ch.url)) &&
                (q.isEmpty() || ch.name.contains(q, ignoreCase = true))
        }
        adapter.submit(list)
        countText.text = "${list.size} of ${all.size} channels"
    }

    // ---------- Playlist loading ----------

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Load playlist URL…")
        m.menu.add(0, 2, 1, "Open local file…")
        m.menu.add(0, 3, 2, "Reload default iptv-org list")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> askUrl()
                2 -> openFile.launch(arrayOf("*/*"))
                3 -> loadUrl(DEFAULT_URL)
            }
            true
        }
        m.show()
    }

    private fun askUrl() {
        val saved = getSharedPreferences("iptv", MODE_PRIVATE).getString("playlist_url", DEFAULT_URL)
        val input = EditText(this).apply {
            setText(saved)
            setSingleLine()
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this)
            .setTitle("Playlist URL (.m3u / .m3u8)")
            .setView(input)
            .setPositiveButton("Load") { _, _ ->
                val u = input.text.toString().trim()
                if (u.startsWith("http://") || u.startsWith("https://")) loadUrl(u)
                else Toast.makeText(this, "Enter a valid http(s) URL", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun loadUrl(url: String) {
        getSharedPreferences("iptv", MODE_PRIVATE).edit().putString("playlist_url", url).apply()
        load { download(url) }
    }

    private fun loadLocal(uri: Uri) {
        load {
            withContext(Dispatchers.IO) {
                val stream = contentResolver.openInputStream(uri) ?: throw IllegalStateException("Cannot open file")
                stream.bufferedReader().use { M3uParser.parse(it) }
            }
        }
    }

    private fun load(source: suspend () -> List<Channel>) {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            loadingBar.visibility = View.VISIBLE
            countText.text = "Loading playlist…"
            try {
                val list = source()
                if (list.isEmpty()) throw IllegalStateException("No channels found")
                all = list
                rebuildGroups()
                applyFilter()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                countText.text = "Failed to load: ${e.message}"
                Toast.makeText(this@MainActivity, "Load failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                loadingBar.visibility = View.GONE
            }
        }
    }

    private suspend fun download(url: String): List<Channel> = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) IPTVPlayer/1.0")
        try {
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            conn.inputStream.bufferedReader().use { M3uParser.parse(it) }
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Lifecycle ----------

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
        super.onDestroy()
    }
}
