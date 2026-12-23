package dev.shirox.android

import android.app.Application
import android.content.Context
import android.util.Log
import dev.shirox.core.ModuleManifest
import dev.shirox.core.ModuleRunner
import dev.shirox.core.moduleDownload
import dev.shirox.core.moduleParseManifest
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

/** An installed module: where its manifest came from, the manifest, and its script. */
data class InstalledModule(val id: String, val jsonUrl: String, val manifest: ModuleManifest, val script: String) {
    val isManga get() = manifest.mediaType == "manga" || manifest.mediaType == "mangas"
}

/**
 * Installed modules, one JSON file each in the app's files. Scripts are stored when installed,
 * so a module keeps working when its host goes away.
 */
object Modules {
    private lateinit var dir: File
    private lateinit var web: HiddenWebFetcher
    private val runners = HashMap<String, ModuleRunner>()

    fun init(context: Context) {
        dir = File(context.filesDir, "modules").apply { mkdirs() }
        web = HiddenWebFetcher(context.applicationContext as Application)
    }

    fun list(): List<InstalledModule> =
        dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { file ->
            runCatching {
                val o = JSONObject(file.readText())
                InstalledModule(file.nameWithoutExtension, o.getString("jsonUrl"), moduleParseManifest(o.getString("manifest")), o.getString("script"))
            }.onFailure { Log.w("Modules", "Skipping unreadable ${file.name}", it) }.getOrNull()
        }.sortedBy { it.manifest.sourceName.lowercase() }

    /** Downloads a manifest and its script. Blocking: call off the main thread. */
    fun install(jsonUrl: String): InstalledModule {
        val manifestJson = moduleDownload(jsonUrl)
        val manifest = moduleParseManifest(manifestJson)
        val script = moduleDownload(manifest.scriptUrl)
        val id = MessageDigest.getInstance("SHA-1").digest(jsonUrl.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        val record = JSONObject().put("jsonUrl", jsonUrl).put("manifest", manifestJson).put("script", script)
        File(dir, "$id.json").writeText(record.toString())
        synchronized(runners) { runners.remove(id)?.close() }
        return InstalledModule(id, jsonUrl, manifest, script)
    }

    data class UpdateResult(val updated: Int, val failed: Int)

    /**
     * Installs again each module whose manifest has a new version. A module whose link doesn't
     * answer is left as it is and counted as failed. Blocking: call off the main thread.
     */
    fun update(): UpdateResult {
        var updated = 0
        var failed = 0
        // Modules without a web link (copied in by hand) have nothing to check.
        for (m in list().filter { it.jsonUrl.startsWith("http") }) {
            try {
                if (moduleParseManifest(moduleDownload(m.jsonUrl)).version != m.manifest.version) {
                    install(m.jsonUrl)
                    updated++
                }
            } catch (e: Exception) {
                Log.w("Modules", "Couldn't check ${m.manifest.sourceName} for updates", e)
                failed++
            }
        }
        return UpdateResult(updated, failed)
    }

    fun remove(id: String) {
        File(dir, "$id.json").delete()
        synchronized(runners) { runners.remove(id)?.close() }
    }

    /** One runner per module, kept so its cookies last from search to stream. */
    fun runner(module: InstalledModule): ModuleRunner = synchronized(runners) {
        runners.getOrPut(module.id) { ModuleRunner(module.script, web) }
    }

    /**
     * Calls a module. When it comes back with nothing because its site wants a check, that's what
     * is thrown, so the user can pass it. Blocking: call off the main thread.
     */
    fun <T> ask(module: InstalledModule, call: (ModuleRunner) -> List<T>): List<T> {
        val runner = runner(module)
        runner.takeWall()
        val answer = runCatching { call(runner) }
        flushLogs(module)
        val wall = runner.takeWall()
        if (wall != null && answer.getOrNull().isNullOrEmpty()) throw SiteCheck(wall)
        return answer.getOrThrow()
    }

    /** Sends a runner's script console to logcat, for debugging a module. */
    fun flushLogs(module: InstalledModule) {
        synchronized(runners) { runners[module.id] }?.takeLogs()?.forEach { Log.d("Module:${module.manifest.sourceName}", it) }
    }
}
