package app.voicejournal.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.voicejournal.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val build: Int, val url: String) : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    /** Handed to Android's installer, which asks the user to confirm. */
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Checks the repo's public "latest" release for a newer build and installs it
 * over this one. Builds share one signing key, so Android treats each as an
 * update and keeps all entries. This is the only thing in the app that uses
 * the internet, and only when the user taps the button.
 */
object Updater {
    const val REPO = "basedorange/voice-journal"
    private const val API = "https://api.github.com/repos/$REPO/releases/tags/latest"

    val currentBuild: Int get() = BuildConfig.VERSION_CODE

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    suspend fun check() {
        _state.value = UpdateState.Checking
        _state.value = try {
            val (build, url) = latest()
            if (build > currentBuild) UpdateState.Available(build, url) else UpdateState.UpToDate
        } catch (t: Throwable) {
            UpdateState.Failed("Couldn't check for updates. ${t.message ?: ""}".trim())
        }
    }

    /** The newest released build number and its APK link. Throws if GitHub can't be read. */
    suspend fun latest(): Pair<Int, String> =
            withContext(Dispatchers.IO) {
                val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("Accept", "application/vnd.github+json")
                    connectTimeout = 15_000; readTimeout = 15_000
                }
                try {
                    if (conn.responseCode != 200) error("GitHub answered ${conn.responseCode}")
                    val json = JSONObject(conn.inputStream.bufferedReader().readText())
                    // Release title is "Voice Journal build N"; N is the APK's versionCode.
                    val build = Regex("build (\\d+)").find(json.optString("name"))?.groupValues?.get(1)?.toInt()
                        ?: error("Couldn't read the build number")
                    val assets = json.getJSONArray("assets")
                    val url = (0 until assets.length()).map { assets.getJSONObject(it) }
                        .firstOrNull { it.getString("name").endsWith(".apk") }
                        ?.getString("browser_download_url") ?: error("The release has no APK")
                    build to url
                } finally {
                    conn.disconnect()
                }
            }

    /** A background check found [build]: show it in Settings without another request. */
    fun offer(build: Int, url: String) {
        val s = _state.value
        if (s is UpdateState.Idle || s is UpdateState.UpToDate || s is UpdateState.Failed) {
            _state.value = UpdateState.Available(build, url)
        }
    }

    /** Downloads the APK and opens Android's install prompt. */
    suspend fun install(context: Context, url: String) {
        try {
            val apk = withContext(Dispatchers.IO) { download(url, File(context.cacheDir, "update.apk")) }
            withContext(Dispatchers.IO) { startInstall(context, apk) }
            _state.value = UpdateState.Installing
        } catch (t: Throwable) {
            _state.value = UpdateState.Failed("Update failed. ${t.message ?: ""}".trim())
        }
    }

    private fun download(url: String, to: File): File {
        _state.value = UpdateState.Downloading(0)
        var conn = URL(url).openConnection() as HttpURLConnection
        // GitHub redirects to its file server; follow by hand in case it switches host.
        for (hop in 0..5) {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000; conn.readTimeout = 30_000
            if (conn.responseCode !in 300..399) break
            if (hop == 5) error("Too many redirects")
            val next = conn.getHeaderField("Location") ?: error("Bad redirect")
            val base = conn.url
            conn.disconnect()
            conn = URL(base, next).openConnection() as HttpURLConnection
        }
        try {
            if (conn.responseCode != 200) error("Download answered ${conn.responseCode}")
            val total = conn.contentLengthLong
            var read = 0L
            to.outputStream().use { out ->
                conn.inputStream.use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) _state.value = UpdateState.Downloading((100 * read / total).toInt())
                    }
                }
            }
            if (total > 0 && read != total) error("Download was cut short")
            return to
        } finally {
            conn.disconnect()
        }
    }

    private fun startInstall(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("VoiceJournal.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val status = PendingIntent.getBroadcast(
                context, 50, Intent(context, UpdateStatusReceiver::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            session.commit(status.intentSender)
        }
    }

    internal fun report(state: UpdateState) { _state.value = state }
}

/** Android's installer reports here: show its confirm screen, or the outcome. */
class UpdateStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            // On success Android restarts the app as the new build; nothing to do here.
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.report(UpdateState.Idle)
            else -> Updater.report(
                UpdateState.Failed("Update failed. " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""))
            )
        }
    }
}
