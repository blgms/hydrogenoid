package org.hydrogenoid.app

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.hydrogenoid.core.app.AppController
import org.hydrogenoid.core.engine.NativeAudioEngine
import org.hydrogenoid.core.engine.NativeLibrary
import org.hydrogenoid.core.io.FileKitRepository
import org.hydrogenoid.core.io.FileStorage
import org.hydrogenoid.ui.App
import java.io.File

/**
 * Le contrôleur vit le temps du processus : rotation et retour à l'appli
 * ne coupent pas la lecture.
 */
object Session {
    var controller: AppController? = null
    var platform: AndroidPlatform? = null

    fun get(context: Context): Pair<AppController, AndroidPlatform> {
        controller?.let { return it to platform!! }
        val app = context.applicationContext
        NativeLibrary.ensureLoaded { System.loadLibrary("h2engine") }
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val rate = audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val engine = NativeAudioEngine(rate)
        val bundled = BundledKits.install(app)
        val kits = FileKitRepository(File(app.filesDir, "drumkits"), bundledDirs = listOf(bundled))
        val storage = FileStorage(app.filesDir, app.cacheDir)
        runCatching { BundledKits.installDemos(app, File(storage.songsDir)) }
        val platform = AndroidPlatform(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val c = AppController(engine, kits, storage, platform, scope, Dispatchers.IO, File(app.filesDir, "autosave.h2song").absolutePath)
        c.start { SystemClock.elapsedRealtime() }
        platform.watchMidiDevices { c.refreshMidiInputs() }
        controller = c
        this.platform = platform
        return c to platform
    }

    fun release() {
        controller?.dispose()
        controller = null
        platform = null
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val (controller, platform) = Session.get(this)
        platform.attach(this)
        setContent { App(controller) }
    }

    override fun onPause() {
        super.onPause()
        // Sauvegarde de sécurité si le système ferme l'appli en arrière-plan.
        Session.controller?.flushAutosave()
    }

    override fun onDestroy() {
        Session.platform?.detach()
        if (isFinishing) Session.release()
        super.onDestroy()
    }
}

/** Copie les kits fournis (assets) vers le stockage interne : le moteur lit des fichiers. */
object BundledKits {
    private const val VERSION = "1"

    fun install(context: Context): File {
        val target = File(context.filesDir, "bundled-kits")
        val stamp = File(target, ".version")
        if (stamp.isFile && stamp.readText() == VERSION + BuildConfigInfo.versionCode(context)) return target
        target.deleteRecursively()
        copyAssets(context.assets, "drumkits", target)
        stamp.writeText(VERSION + BuildConfigInfo.versionCode(context))
        return target
    }

    /** Chansons de démonstration copiées une seule fois dans les chansons de l'appli. */
    fun installDemos(context: Context, songsDir: File) {
        val marker = File(context.filesDir, ".demos-v1")
        if (marker.exists()) return
        songsDir.mkdirs()
        for (name in context.assets.list("demos") ?: emptyArray()) {
            if (!name.endsWith(".h2song")) continue
            val target = File(songsDir, name)
            if (!target.exists()) context.assets.open("demos/$name").use { i -> target.outputStream().use { i.copyTo(it) } }
        }
        marker.writeText("1")
    }

    private fun copyAssets(assets: AssetManager, path: String, target: File) {
        val children = assets.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            assets.open(path).use { input -> target.outputStream().use { input.copyTo(it) } }
            return
        }
        target.mkdirs()
        for (child in children) copyAssets(assets, "$path/$child", File(target, child))
    }
}

object BuildConfigInfo {
    @Suppress("DEPRECATION")
    fun versionCode(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toString()
    }.getOrDefault("0")
}
