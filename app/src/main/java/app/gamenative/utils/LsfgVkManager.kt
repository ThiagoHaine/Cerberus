package app.gamenative.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.WindowManager
import java.util.concurrent.Executors
import app.gamenative.BuildConfig
import app.gamenative.display.GameNativeDrm
import com.winlator.container.Container
import com.winlator.container.ContainerManager
import com.winlator.core.FileUtils
import com.winlator.core.envvars.EnvVars
import com.winlator.renderer.VulkanRenderer
import java.lang.ref.WeakReference
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONObject
import timber.log.Timber
import kotlin.jvm.JvmStatic

/**
 * Manages frame generation for Cerberus.
 *
 * Product path: BloodFrame + MAKO-FG (bundled model, no Lossless.dll / Steam).
 * Runs in the host [VulkanRenderer] native backend. The legacy lsfg-vk Vulkan
 * layer and Steam Lossless Scaling download path are not used in Cerberus.
 */
object LsfgVkManager {
    private const val TAG = "LsfgVkManager"

    // Steam app ID for Lossless Scaling (used to auto-find the DLL)
    const val LOSSLESS_SCALING_APP_ID = 993090
    private const val LOSSLESS_DLL_NAME = "Lossless.dll"

    // Paths inside the container's HOME (relative to rootDir)
    private const val CONFIG_RELATIVE_PATH = ".config/lsfg-vk/conf.toml"
    private const val LIB_RELATIVE_DIR = ".local/lib"
    private const val LAYER_RELATIVE_DIR = ".local/share/vulkan/implicit_layer.d"
    private const val DLL_RELATIVE_DIR = ".local/share/lsfg-vk"
    private const val LIB_FILENAME = "liblsfg-vk-layer.so"
    private const val MANIFEST_FILENAME = "VkLayer_LS_frame_generation.json"
    private const val VERSION_FILENAME = ".lsfg_vk_runtime_version"
    const val LAYER_LIB_FILENAME = LIB_FILENAME
    const val LAYER_MANIFEST_FILENAME = MANIFEST_FILENAME

    // Layer builds installed from support component cards live under files/lsfg_layers/<version>/ and are
    // pinned to a container through the lsfgLayerVersion extra.
    private const val LAYERS_DIR = "lsfg_layers"
    const val EXTRA_LAYER_VERSION = "lsfgLayerVersion"
    private val LAYER_VERSION_RE = Regex("^[A-Za-z0-9][A-Za-z0-9._+-]{0,127}$")

    // Relative path from implicit_layer.d back to lib/
    private const val MANIFEST_LIBRARY_PATH = "../../../lib/$LIB_FILENAME"

    // Process identifier written to conf.toml [[game]] exe field.
    // Under Wine, /proc/self/exe points to the Wine loader, so we use this
    // stable identifier instead. Set via LSFG_PROCESS env var.
    private const val PROCESS_EXE_IDENTIFIER = "gamenative-lsfg"

    // Container extra keys
    const val EXTRA_ARMED = "lsfgEnabled"
    const val EXTRA_MULTIPLIER = "lsfgMultiplier"
    const val EXTRA_FLOW_SCALE = "lsfgFlowScale"
    const val EXTRA_PERFORMANCE_MODE = "lsfgPerformanceMode"
    const val EXTRA_PRESENT_MODE = "lsfgPresentMode"
    const val EXTRA_BACKEND = "lsfgBackend"

    const val BACKEND_LEGACY = "legacy"
    const val BACKEND_NATIVE = "native"
    /** Frame generation inside the KMS presenter, for gamescope sessions. */
    const val BACKEND_GAMENATIVE_DRM = "gamenative_drm"

    // FPS limiter extras (owned by XServerScreen)
    private const val EXTRA_FPS_LIMITER_ENABLED = "fpsLimiterEnabled"
    private const val EXTRA_FPS_LIMITER_TARGET = "fpsLimiterTarget"

    // Written by the layer next to conf.toml; measured presented/base fps
    private const val STATS_RELATIVE_PATH = ".config/lsfg-vk/stats.txt"
    private const val STATS_FRESHNESS_MS = 2000L

    // Environment variables consumed by the lsfg-vk layer
    private const val ENV_DISABLE = "DISABLE_LSFG"
    private const val ENV_CONFIG = "LSFG_CONFIG"
    private const val ENV_PROCESS = "LSFG_PROCESS"

    // Current runtime version (bumped when the bundled .so changes)
    private const val RUNTIME_VERSION = "v1.3.3-android-arm64-v8a-2"

    // Asset path for manifest (still in assets)
    private const val ASSET_DIR = "lsfg_vk/android_arm64_v8a"
    private const val ASSET_MANIFEST = "$ASSET_DIR/$MANIFEST_FILENAME"

    // ---- Public API --------------------------------------------------------

    /** Whether LSFG is supported for this container's variant. */
    @JvmStatic
    fun isSupported(container: Container): Boolean =
        container.containerVariant.equals(Container.BIONIC, ignoreCase = true)

    /** Whether frame generation is armed (enabled + bundled MAKO model available). */
    @JvmStatic
    fun isArmed(container: Container): Boolean =
        isSupported(container) &&
            parseBool(container.getExtra(EXTRA_ARMED, "false")) &&
            (isMakoModelAvailable(appContext) || hasBundledMakoAssets(appContext))

    private fun hasBundledMakoAssets(context: Context?): Boolean {
        val ctx = context ?: return true // optimistic until Context is bound; launch extracts assets
        return try {
            ctx.assets.open("$MAKO_ASSET_PREFIX/$MAKO_MODEL_SUBDIR/weights.bin").use { true }
        } catch (_: Throwable) {
            false
        }
    }

    fun layerDir(context: Context, version: String): File = File(File(context.filesDir, LAYERS_DIR), version)

    fun installedLayerVersions(context: Context): List<String> =
        File(context.filesDir, LAYERS_DIR).listFiles().orEmpty()
            .filter { it.isDirectory && LAYER_VERSION_RE.matches(it.name) && File(it, LIB_FILENAME).isFile }
            .map { it.name }

    /** The layer build pinned to this container by a support card, or null for the bundled layer. */
    private fun pinnedLayer(context: Context, container: Container): Pair<String, File>? {
        val version = container.getExtra(EXTRA_LAYER_VERSION, "").trim()
        if (!LAYER_VERSION_RE.matches(version)) return null
        val dir = layerDir(context, version)
        if (!File(dir, LIB_FILENAME).isFile) {
            Timber.tag(TAG).w("Pinned LSFG layer %s is not installed; using the bundled layer", version)
            return null
        }
        return version to dir
    }

    /** Whether Lossless Scaling is installed (legacy; always false in Cerberus). */
    @JvmStatic
    fun isDllAvailable(): Boolean = false

    /** Whether the user owns Lossless Scaling in their Steam library. */
    @JvmStatic
    fun ownsLosslessScaling(): Boolean = false

    private const val MAKO_ASSET_PREFIX = "mako-fg"
    private const val MAKO_MODEL_SUBDIR = "model"

    /** Extracted MAKO-FG model directory (`…/mako-fg/model`), or null. */
    @JvmStatic
    fun makoModelDir(context: Context?): File? {
        val ctx = context?.applicationContext ?: appContext ?: return null
        val dir = File(File(ctx.filesDir, MAKO_ASSET_PREFIX), MAKO_MODEL_SUBDIR)
        return dir.takeIf { File(it, "weights.bin").isFile }
    }

    @JvmStatic
    fun isMakoModelAvailable(context: Context?): Boolean = makoModelDir(context) != null

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** True when every file listed in bloodframe-model.json matches its SHA-256. */
    private fun verifyMakoPayload(root: File): Boolean {
        val manifest = File(root, "bloodframe-model.json")
        if (!manifest.isFile) {
            Timber.tag(TAG).e("MAKO manifest missing at %s", manifest.absolutePath)
            return false
        }
        return try {
            val files = JSONObject(manifest.readText()).getJSONObject("files")
            val keys = files.keys()
            var ok = true
            while (keys.hasNext()) {
                val rel = keys.next()
                val expected = files.getString(rel)
                val file = File(root, rel)
                if (!file.isFile) {
                    Timber.tag(TAG).e("MAKO file missing: %s", file.absolutePath)
                    ok = false
                    break
                }
                val actual = sha256(file)
                if (!actual.equals(expected, ignoreCase = true)) {
                    Timber.tag(TAG).e("MAKO SHA mismatch %s expected=%s actual=%s", rel, expected, actual)
                    ok = false
                    break
                }
            }
            ok
        } catch (t: Throwable) {
            Timber.tag(TAG).e(t, "MAKO manifest unreadable at %s", manifest.absolutePath)
            false
        }
    }

    /**
     * Copy bundled MAKO-FG assets into filesDir. Refuses the model when
     * bloodframe-model.json hashes do not match.
     * @return absolute path to the model/ directory, or null on failure
     */
    @JvmStatic
    @Synchronized
    fun ensureMakoModelInstalled(context: Context): String? {
        appContext = context.applicationContext
        val root = File(context.filesDir, MAKO_ASSET_PREFIX)
        if (verifyMakoPayload(root)) {
            return File(root, MAKO_MODEL_SUBDIR).absolutePath
        }
        if (root.exists()) root.deleteRecursively()

        return try {
            val assetManager = context.assets
            fun copyAssetDir(assetPath: String, destDir: File) {
                val children = assetManager.list(assetPath) ?: return
                if (children.isEmpty()) {
                    destDir.parentFile?.mkdirs()
                    assetManager.open(assetPath).use { input ->
                        destDir.outputStream().use { output -> input.copyTo(output) }
                    }
                    return
                }
                destDir.mkdirs()
                for (child in children) {
                    copyAssetDir("$assetPath/$child", File(destDir, child))
                }
            }
            copyAssetDir(MAKO_ASSET_PREFIX, root)
            val model = File(root, MAKO_MODEL_SUBDIR)
            if (!verifyMakoPayload(root) || !File(model, "weights.bin").isFile) {
                Timber.tag(TAG).e("MAKO model extract failed SHA check under %s", root)
                root.deleteRecursively()
                null
            } else {
                Timber.tag(TAG).i("MAKO-FG model ready at %s", model.absolutePath)
                model.absolutePath
            }
        } catch (t: Throwable) {
            Timber.tag(TAG).e(t, "Failed to extract MAKO-FG model")
            null
        }
    }

    /** Get the DLL path inside the container, or null if the copy doesn't exist. */
    @JvmStatic
    fun containerDllPath(container: Container): String? {
        val dllFile = File(container.rootDir, "$DLL_RELATIVE_DIR/$LOSSLESS_DLL_NAME")
        return dllFile.absolutePath.takeIf { dllFile.isFile }
    }

    /** Get the multiplier (0=Off, 2-4, default 2). */
    @JvmStatic
    fun multiplier(container: Container): Int {
        val raw = container.getExtra(EXTRA_MULTIPLIER, "2").toIntOrNull() ?: 2
        return if (raw == 0) 0 else raw.coerceIn(2, 4)
    }

    /** Get the flow scale (0.25-1.0, default 0.80). */
    @JvmStatic
    fun flowScale(container: Container): Float =
        container.getExtra(EXTRA_FLOW_SCALE, "0.80").toFloatOrNull()?.coerceIn(0.25f, 1.0f) ?: 0.80f

    /** Get whether performance mode is enabled (default true). */
    fun performanceMode(container: Container): Boolean =
        parseBool(container.getExtra(EXTRA_PERFORMANCE_MODE, "true"))

    /**
     * Swapchain present mode while frame generation runs ("mailbox" or
     * "fifo"). Mailbox is the default: the layer already paces vsync-locked,
     * and mesa's FIFO queue underneath it breaks the display cadence.
     */
    fun presentMode(container: Container): String =
        container.getExtra(EXTRA_PRESENT_MODE, "mailbox")
            .takeIf { it == "fifo" || it == "mailbox" } ?: "mailbox"

    /**
     * Frame-generation backend. Cerberus uses BloodFrame/MAKO on both X11
     * (VulkanRenderer) and Gamescope (ICD guest). The stored extra is ignored.
     */
    fun backend(container: Container): String =
        if (Container.isX11Display(container.containerVariant, container.displayServer)) {
            BACKEND_NATIVE
        } else {
            BACKEND_GAMENATIVE_DRM
        }

    @JvmStatic
    fun isNativeBackend(container: Container): Boolean =
        backend(container) == BACKEND_NATIVE

    /**
     * Base fps cap for the layer's limiter (0 = uncapped). The layer
     * phase-locks its schedule to the vsync grid published by
     * [startVsyncClock]; without that file it falls back to free-running.
     */
    @JvmStatic
    fun fpsLimit(container: Container): Int {
        if (!parseBool(container.getExtra(EXTRA_FPS_LIMITER_ENABLED, "false"))) return 0
        return container.getExtra(EXTRA_FPS_LIMITER_TARGET, "0").toIntOrNull()?.coerceAtLeast(0) ?: 0
    }

    // ---- Vsync clock ------------------------------------------------------

    private var vsyncClockHandler: Handler? = null
    private val vsyncWriteExecutor by lazy {
        Executors.newSingleThreadExecutor { r -> Thread(r, "lsfg-vsync").apply { isDaemon = true } }
    }

    /**
     * Publish the display's vsync timestamp and period to vsync.txt next to
     * conf.toml, once a second, so the layer can phase-lock its frame limiter
     * to the display instead of free-running against it. Choreographer frame
     * timestamps are CLOCK_MONOTONIC, the clock the layer paces with.
     */
    @JvmStatic
    fun startVsyncClock(context: Context, container: Container) {
        stopVsyncClock()
        val file = File(container.rootDir, ".config/lsfg-vk/vsync.txt")
        val handler = Handler(Looper.getMainLooper())
        vsyncClockHandler = handler
        val tick = object : Runnable {
            override fun run() {
                if (vsyncClockHandler !== handler) return
                Choreographer.getInstance().postFrameCallback { frameTimeNanos ->
                    if (vsyncClockHandler !== handler) return@postFrameCallback
                    val refreshRate = runCatching {
                        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                            ?.defaultDisplay?.refreshRate
                    }.getOrNull()?.takeIf { it > 1f } ?: 60f
                    val periodNs = (1_000_000_000.0 / refreshRate).toLong()
                    vsyncWriteExecutor.execute {
                        runCatching {
                            file.parentFile?.mkdirs()
                            file.writeText("vsync_ns=$frameTimeNanos\nperiod_ns=$periodNs\n")
                        }
                    }
                }
                handler.postDelayed(this, 1000)
            }
        }
        handler.post(tick)
    }

    @JvmStatic
    fun stopVsyncClock() {
        vsyncClockHandler?.removeCallbacksAndMessages(null)
        vsyncClockHandler = null
    }

    /**
     * Read the fps the layer actually presented, measured on-device.
     * Returns null when the stats file is missing or stale (layer not running),
     * in which case callers should fall back to their own estimate.
     */
    @JvmStatic
    @Volatile private var cachedMeasuredFps: Float? = null
    @Volatile private var lastStatsReadMs: Long = 0L

    @Volatile private var lastPresentedFrames: Long = -1L
    @Volatile private var lastPresentedAtMs: Long = 0L

    private fun readNativeMeasuredFps(): Float? {
        val renderer = rendererRef?.get() ?: return null
        val now = System.currentTimeMillis()
        val frames = try {
            renderer.presentedFrameCount
        } catch (t: Throwable) {
            return null
        }
        val prevFrames = lastPresentedFrames
        val prevAt = lastPresentedAtMs
        if (prevFrames < 0 || frames < prevFrames) {
            lastPresentedFrames = frames
            lastPresentedAtMs = now
            return null
        }
        val elapsed = now - prevAt
        if (elapsed < 500L) return cachedMeasuredFps
        lastPresentedFrames = frames
        lastPresentedAtMs = now
        cachedMeasuredFps = ((frames - prevFrames) * 1000.0 / elapsed).toFloat()
        return cachedMeasuredFps
    }

    /** Served from a cache refreshed off the main thread; callers poll ~1/s. */
    fun readMeasuredFps(container: Container): Float? {
        if (isNativeBackend(container)) return readNativeMeasuredFps()
        val now = System.currentTimeMillis()
        if (now - lastStatsReadMs >= 500L) {
            lastStatsReadMs = now
            vsyncWriteExecutor.execute {
                cachedMeasuredFps = try {
                    val statsFile = File(container.rootDir, STATS_RELATIVE_PATH)
                    if (statsFile.isFile &&
                        System.currentTimeMillis() - statsFile.lastModified() <= STATS_FRESHNESS_MS
                    ) {
                        statsFile.readLines()
                            .firstOrNull { it.startsWith("fps=") }
                            ?.substringAfter("fps=")
                            ?.toFloatOrNull()
                    } else {
                        null
                    }
                } catch (t: Throwable) {
                    null
                }
            }
        }
        return cachedMeasuredFps
    }

    // ---- Native backend ----------------------------------------------------

    @Volatile private var nativeCachePath: String? = null
    @Volatile private var rendererRef: WeakReference<VulkanRenderer>? = null
    @Volatile private var appContext: Context? = null

    /**
     * Ensure the bundled MAKO-FG model is extracted. Replaces the former
     * Lossless.dll SPIR-V cache preparation.
     */
    @JvmStatic
    @Synchronized
    fun prepareNativeCache(context: Context, container: Container): String? {
        appContext = context.applicationContext
        val model = ensureMakoModelInstalled(context)
        nativeCachePath = model
        return nativeCachePath
    }

    private fun displayRefreshRate(context: Context): Float = runCatching {
        (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            ?.defaultDisplay?.refreshRate
    }.getOrNull()?.takeIf { it > 1f } ?: 60f

    /**
     * Push the container's LSFG settings to the KMS presenter.
     *
     * The X11 backends are applied to an object in this process ([applyNativeRuntime],
     * [applyLaunchEnv]); this one has no object to hold — the engine runs in the
     * guest, inside the ICD — so the settings go through the daemon's JNI bridge
     * ([GameNativeDrm.nativeSetLsfgConfig]) and the shim asks the daemon for them
     * over the scan-out channel.
     */
    fun applyDrmRuntime(
        container: Container,
        settings: LsfgQuickMenuHelper.Settings,
        enabled: Boolean,
        fpsLimit: Int,
    ) {
        // Cerberus: Gamescope ICD reads this as the MAKO-FG model directory
        // (weights.bin). Prefer a copy under the gamescope payload so the guest
        // ICD resolves it next to liblsfg_engine / libbloodframe.
        val ctx = appContext
        val modelOrDll = if (ctx != null) {
            ensureMakoModelForGamescope(ctx)
        } else {
            makoModelDir(null)?.absolutePath ?: nativeCachePath
        } ?: containerDllPath(container) ?: ""
        GameNativeDrm.nativeSetLsfgConfig(
            enabled && modelOrDll.isNotBlank(),
            settings.multiplier,
            (settings.flowScale * 1000f).toInt(),
            settings.performanceMode,
            fpsLimit,
            if (presentMode(container) == "fifo") 1 else 0,
            modelOrDll,
        )
        if (enabled && modelOrDll.isNotBlank()) {
            Timber.tag(TAG).i(
                "Gamescope FG config pushed model=%s multiplier=%d",
                modelOrDll,
                settings.multiplier,
            )
        }
    }

    /**
     * Ensure MAKO-FG model is available under `files/gamescope/mako-fg/model`
     * (guest-visible next to the ICD payload). Falls back to `files/mako-fg/model`.
     */
    @JvmStatic
    @Synchronized
    fun ensureMakoModelForGamescope(context: Context): String? {
        val extracted = ensureMakoModelInstalled(context) ?: return null
        val src = File(extracted)
        val destRoot = File(File(context.filesDir, "gamescope"), "mako-fg")
        val destModel = File(destRoot, MAKO_MODEL_SUBDIR)
        val destWeights = File(destModel, "weights.bin")
        val srcWeights = File(src, "weights.bin")
        if (destWeights.isFile && srcWeights.isFile && sha256(destWeights) == sha256(srcWeights)) {
            return destModel.absolutePath
        }
        return try {
            if (destRoot.exists()) destRoot.deleteRecursively()
            destModel.mkdirs()
            src.listFiles()?.forEach { child ->
                val dest = File(destModel, child.name)
                child.copyTo(dest, overwrite = true)
                if (sha256(dest) != sha256(child)) {
                    throw IllegalStateException("MAKO staging SHA mismatch for ${child.name}")
                }
            }
            if (File(destModel, "weights.bin").isFile) {
                Timber.tag(TAG).i("MAKO model staged for Gamescope at %s", destModel.absolutePath)
                destModel.absolutePath
            } else {
                extracted
            }
        } catch (t: Throwable) {
            Timber.tag(TAG).e(t, "Failed to stage MAKO model under gamescope/")
            extracted
        }
    }

    /**
     * The source cap for a gamescope session, read the way the session screen reads it:
     * the limiter is on at 60 until the user changes it, and those extras are only
     * written once the user does, so an unset limiter is 60 here, not off.
     */
    @JvmStatic
    fun gamescopeFpsLimit(container: Container): Int {
        if (!parseBool(container.getExtra(EXTRA_FPS_LIMITER_ENABLED, "true"))) return 0
        return container.getExtra(EXTRA_FPS_LIMITER_TARGET, "").toIntOrNull()?.takeIf { it > 0 } ?: 60
    }

    /** Push the container's FG settings into the host renderer's BloodFrame/MAKO pipeline. */
    @JvmStatic
    fun applyNativeRuntime(renderer: VulkanRenderer, container: Container, context: Context) {
        rendererRef = WeakReference(renderer)
        appContext = context.applicationContext
        val multiplier = multiplier(container)
        val enabled = isArmed(container) && multiplier >= 2

        renderer.setFrameGenerationMode(
            multiplier.coerceAtLeast(2),
            0,
            (flowScale(container) * 100f).toInt(),
        )
        renderer.setFrameGenerationPerformance(performanceMode(container))
        renderer.setFrameGenerationRefreshRate(displayRefreshRate(context))

        val modelPath = nativeCachePath ?: ensureMakoModelInstalled(context)
        nativeCachePath = modelPath
        if (modelPath == null && enabled) {
            val ctx = context.applicationContext
            vsyncWriteExecutor.execute {
                val built = prepareNativeCache(ctx, container)
                if (built != null) renderer.setFrameGenerationShaders(built)
                renderer.setFrameGenerationEnabled(built != null)
            }
            return
        }

        if (modelPath != null) renderer.setFrameGenerationShaders(modelPath)
        renderer.setFrameGenerationEnabled(enabled && modelPath != null)
        if (enabled && modelPath != null) {
            Timber.tag(TAG).i("MAKO frame generation armed model=%s multiplier=%d", modelPath, multiplier)
        }
    }

    /** Re-push settings to the renderer captured by [applyNativeRuntime], if any. */
    fun refreshNativeRuntime(container: Container) {
        val renderer = rendererRef?.get() ?: return
        val context = appContext ?: return
        applyNativeRuntime(renderer, container, context)
    }

    /**
     * Install the layer runtime + DLL into the container's filesystem.
     * Called during container startup in BionicProgramLauncherComponent.
     *
     * Installs:
     * - liblsfg-vk-layer.so → ~/.local/lib/
     * - VkLayer_LS_frame_generation.json → ~/.local/share/vulkan/implicit_layer.d/
     * - Lossless.dll → ~/.local/share/lsfg-vk/  (copied from Steam install dir)
     *
     * Uses versioned caching to skip redundant copies.
     *
     * @return true if installation succeeded or was already up-to-date
     */
    @JvmStatic
    fun ensureRuntimeInstalled(context: Context, container: Container): Boolean {
        if (!isSupported(container)) return false
        appContext = context.applicationContext
        // Cerberus: no Lossless.dll / Vulkan layer install. Extract MAKO model + keep layer disabled.
        disableLayer(container)
        deleteLosslessScalingContainerIfExists(context)
        val model = ensureMakoModelInstalled(context)
        nativeCachePath = model
        if (model == null) {
            Timber.tag(TAG).e("MAKO-FG model unavailable; frame generation cannot arm")
            return false
        }
        Timber.tag(TAG).i("Frame generation runtime ready (MAKO model=%s)", model)
        return true
    }

    /**
     * Write the lsfg-vk conf.toml for this container.
     * The layer reads this on init to find the DLL and game settings.
     *
     * @return true if the config was written successfully
     */
    @JvmStatic
    fun writeConfig(container: Container): Boolean {
        if (!isSupported(container)) return false

        return try {
            // Legacy conf.toml is unused by the Cerberus native/MAKO path; keep a minimal file.
            val savedMultiplier = multiplier(container)
            val frameGenActive = false
            val configFile = File(container.rootDir, CONFIG_RELATIVE_PATH)
            val configText = buildConfigToml(
                dllPath = null,
                enabled = frameGenActive,
                multiplier = if (frameGenActive) savedMultiplier else 1,
                flowScale = flowScale(container),
                performanceMode = false,
                fpsLimit = fpsLimit(container),
                presentMode = presentMode(container),
            )
            val ok = writeConfigAtomic(configFile, configText)
            ok
        } catch (t: Throwable) {
            Timber.tag(TAG).e(t, "Failed to write LSFG conf.toml")
            false
        }
    }

    /**
     * Apply LSFG-related environment variables to the launch environment.
     * Called during container startup in BionicProgramLauncherComponent.
     *
     * @return true if LSFG is armed and env vars were applied
     */
    @JvmStatic
    fun applyLaunchEnv(container: Container, envVars: EnvVars): Boolean {
        // Clear any stale env vars first
        envVars.remove(ENV_DISABLE)
        envVars.remove(ENV_CONFIG)
        envVars.remove(ENV_PROCESS)

        if (!isSupported(container)) {
            // Remove the manifest so the Vulkan loader can't find the layer
            disableLayer(container)
            return false
        }

        // Cerberus never loads the legacy Vulkan layer; FG runs in the host renderer.
        disableLayer(container)
        val armed = isArmed(container)
        Timber.tag(TAG).i(
            "Frame generation launch env: armed=%s backend=native/mako multiplier=%d flow=%.2f perf=%s",
            armed, multiplier(container), flowScale(container),
            if (performanceMode(container)) "on" else "off",
        )
        return armed
    }

    /**
     * Remove the layer manifest so the Vulkan loader can't discover it.
     * Called when LSFG is disabled — and for a gamescope session, where the layer
     * must not be loadable at all (its failed device init kills gamescope's own
     * vkCreateDevice on this driver's Turnip).
     */
    @JvmStatic
    fun disableLayer(container: Container) {
        val layerDir = File(container.rootDir, LAYER_RELATIVE_DIR)
        val manifest = File(layerDir, MANIFEST_FILENAME)
        if (manifest.exists()) {
            manifest.delete()
            Timber.tag(TAG).d("Removed LSFG manifest to disable layer")
        }
    }

    // ---- DLL discovery -----------------------------------------------------

    /**
     * Find Lossless.dll in the Steam install directory for app 993090.
     * Returns the File if it exists, null otherwise.
     *
     * This function searches all possible Steam install paths directly
     * without creating a container for the Lossless Scaling app.
     */
    private fun findSteamDll(): File? {
        return findSteamDllDirect()
    }

    /**
     * Find Lossless.dll by searching all Steam install paths directly.
     * This avoids creating a container for app 993090 (Lossless Scaling).
     *
     * Search order:
     * 1. Check if app is already installed in any known Steam path
     * 2. Look for common install directory names
     *
     * @return File pointing to Lossless.dll if found, null otherwise
     */
    private fun findSteamDllDirect(): File? {
        val installDirName = "Lossless Scaling"
        val searchPaths = emptyList<String>()

        for (basePath in searchPaths) {
            val appDir = File(basePath, installDirName)
            val dll = File(appDir, LOSSLESS_DLL_NAME)
            if (dll.isFile) {
                Timber.tag(TAG).d("Found Lossless.dll at: %s", dll.absolutePath)
                return dll
            }
        }

        // Fallback: search for any directory containing Lossless.dll in Steam paths
        for (basePath in searchPaths) {
            val baseDir = File(basePath)
            if (!baseDir.exists() || !baseDir.isDirectory) continue

            baseDir.listFiles()?.forEach { subDir ->
                if (subDir.isDirectory) {
                    val dll = File(subDir, LOSSLESS_DLL_NAME)
                    if (dll.isFile) {
                        Timber.tag(TAG).d("Found Lossless.dll in fallback search at: %s", dll.absolutePath)
                        return dll
                    }
                }
            }
        }

        Timber.tag(TAG).w("Lossless.dll not found in any Steam install path")
        return null
    }

    // ---- Helpers -----------------------------------------------------------

    private fun configFile(container: Container): File =
        File(container.rootDir, CONFIG_RELATIVE_PATH)

    // The layer rereads conf.toml on mtime change and must never observe a
    // half-written file.
    private fun writeConfigAtomic(file: File, text: String): Boolean {
        val tmp = File(file.parentFile, file.name + ".tmp")
        return try {
            if (!FileUtils.writeString(tmp, text)) return false
            FileUtils.chmod(tmp, 0b110100100)
            tmp.renameTo(file)
        } catch (t: Throwable) {
            tmp.delete()
            false
        }
    }

    private fun buildConfigToml(
        dllPath: String?,
        enabled: Boolean,
        multiplier: Int,
        flowScale: Float,
        performanceMode: Boolean,
        fpsLimit: Int,
        presentMode: String,
    ): String = buildString {
        appendLine("version = 1")
        appendLine()
        appendLine("[global]")
        if (!dllPath.isNullOrBlank()) {
            appendLine("dll = ${tomlString(dllPath)}")
        }
        appendLine("no_fp16 = false")
        appendLine()

        if (!dllPath.isNullOrBlank()) {
            val effectiveMultiplier = if (enabled) multiplier.coerceIn(2, 4) else 1
            appendLine("[[game]]")
            appendLine("exe = ${tomlString(PROCESS_EXE_IDENTIFIER)}")
            appendLine("multiplier = $effectiveMultiplier")
            appendLine("flow_scale = ${formatFlowScale(flowScale)}")
            appendLine("performance_mode = ${if (enabled && performanceMode) "true" else "false"}")
            appendLine("hdr_mode = false")
            appendLine("fps_limit = ${fpsLimit.coerceAtLeast(0)}")
            appendLine("experimental_present_mode = ${tomlString(if (enabled) presentMode else "fifo")}")
        }
    }

    private fun tomlString(value: String): String = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(ch)
            }
        }
        append('"')
    }

    /** Parse boolean from container extra (handles "true"/"false" and "1"/"0"). */
    private fun parseBool(value: String): Boolean =
        value.equals("true", ignoreCase = true) || value == "1"

    private fun formatFlowScale(value: Float): String =
        String.format(Locale.US, "%.2f", value.coerceIn(0.25f, 1.0f))

    /**
     * Delete the Lossless Scaling container if it exists.
     * This container is no longer needed since we copy the DLL directly from
     * the Steam install directory instead of creating a container for app 993090.
     * This saves storage space.
     */
    private fun deleteLosslessScalingContainerIfExists(context: Context) {
        try {
            val containerManager = ContainerManager(context)
            val losslessContainer = containerManager.getContainerById("STEAM_$LOSSLESS_SCALING_APP_ID")
            if (losslessContainer != null) {
                Timber.tag(TAG).i("Deleting Lossless Scaling container to save storage")
                if (FileUtils.delete(losslessContainer.rootDir)) {
                    containerManager.containers.remove(losslessContainer)
                    Timber.tag(TAG).i("Successfully deleted Lossless Scaling container")
                } else {
                    Timber.tag(TAG).w("Failed to delete Lossless Scaling container directory")
                }
            }
        } catch (t: Throwable) {
            Timber.tag(TAG).w(t, "Error while trying to delete Lossless Scaling container")
        }
    }

    // ---- Runtime hot-reload -----------------------------------------------

    /**
     * Update the lsfg-vk conf.toml while the container is running.
     * The layer detects the file timestamp change on the next present call
     * and returns VK_ERROR_OUT_OF_DATE_KHR, which forces a swapchain recreation
     * with the new settings.
     *
     * @param container The running container
     * @param enabled Whether frame generation is active (sets multiplier to 1 if false)
     * @param multiplier Frame generation multiplier (2-4)
     * @param flowScale Flow scale factor (0.25-1.0)
     * @param performanceMode Whether performance mode is enabled
     * @return true if the config was updated successfully
     */
    @JvmStatic
    fun updateConfigAtRuntime(
        container: Container,
        enabled: Boolean,
        multiplier: Int,
        flowScale: Float,
        performanceMode: Boolean,
        fpsLimitOverride: Int? = null,
    ): Boolean {
        if (!isSupported(container)) return false

        val dllPath = containerDllPath(container)
        val configFile = File(container.rootDir, CONFIG_RELATIVE_PATH)

        if (!configFile.exists()) {
            Timber.tag(TAG).w("conf.toml not found, cannot hot-reload")
            return false
        }

        return try {
            val frameGenActive = enabled && dllPath != null && !isNativeBackend(container)
            val configText = buildConfigToml(
                dllPath = dllPath,
                enabled = frameGenActive,
                multiplier = if (frameGenActive) multiplier.coerceIn(2, 4) else 1,
                flowScale = flowScale.coerceIn(0.25f, 1.0f),
                performanceMode = performanceMode && frameGenActive,
                fpsLimit = fpsLimitOverride ?: fpsLimit(container),
                presentMode = presentMode(container),
            )

            val ok = writeConfigAtomic(configFile, configText)
            if (ok) {
                Timber.tag(TAG).i(
                    "Hot-reloaded conf.toml: enabled=%s, multiplier=%d, flowScale=%.2f, perf=%s, fpsLimit=%d",
                    frameGenActive, multiplier, flowScale, performanceMode, fpsLimit(container)
                )
            }
            ok
        } catch (t: Throwable) {
            Timber.tag(TAG).e(t, "Failed to hot-reload conf.toml")
            false
        }
    }

}
