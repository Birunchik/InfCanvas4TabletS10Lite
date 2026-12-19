package com.infinitecanvas.board

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.FrameMetrics
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.infinitecanvas.board.domain.model.BoardDocument
import com.infinitecanvas.board.domain.model.BoardImage
import com.infinitecanvas.board.domain.model.Stroke
import com.infinitecanvas.board.domain.model.WorldBounds
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.spatial.LassoSelector
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.repository.BoardRepository
import com.infinitecanvas.board.presentation.screen.board.BoardRoute
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/**
 * Opt-in. Run :app:connectedDebugAndroidTest with -PprofileBoards=true and
 * android.testInstrumentationRunnerArguments.class set to this class.
 * Use exportNumber=1 or 2 only with permission to read the corresponding Download export.
 * cycles=0 exercises lasso and drag. Positive cycles repeat zoom. Both modes
 * support generated JPEGs (photos) and reopening the imported copy (opens).
 * traceZoom=1 pairs the application's Perfetto counters with FrameMetrics.
 * loadOnly=1 measures real repository reads and the first committed board frame.
 * indexProbe=1 isolates repository and Quadtree costs without composing a screen.
 * Set tracePauseMs to add an idle gap after the second pinch.
 * Run memory comparisons separately, without tracing.
 * Set settleMs to sample memory again after closing each activity.
 */
class BoardProfileTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val pid = Process.myPid()
    private var activeView: View? = null
    private val view: View get() = checkNotNull(activeView)

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command)
    )

    private fun stats(command: String) = shell("dumpsys $command").bufferedReader().useLines {
        it.filter { line ->
            "Total frames rendered:" in line || "Janky frames:" in line ||
                "90th percentile:" in line || "99th percentile:" in line ||
                "TOTAL PSS:" in line || "Native Heap:" in line || "Graphics:" in line
        }.joinToString(" ") { line -> line.trim() }
    }

    @Test
    fun replay() {
        val board = InstrumentationRegistry.getArguments().getString("exportNumber")
        assumeTrue(context.packageName == "com.infinitecanvas.board.profiling" && board in listOf("1", "2"))
        val container = AppContainer(context)
        val file = File(context.cacheDir, "replay.infcanvas")
        val id = try {
            shell("cat /sdcard/Download/$board.infcanvas").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            val result = runBlocking { container.boardTransfer.importBoard(Uri.fromFile(file), null) }
            check(result is BoardImportResult.Success) { "Import failed: $result" }
            result.boardId
        } finally {
            file.delete()
        }
        val started = SystemClock.elapsedRealtime()
        if (argument("indexProbe", 0, 1) == 1) {
            runBlocking(Dispatchers.Main) {
                repeat(argument("opens", 1, 20).coerceAtLeast(1)) { index ->
                    val start = System.nanoTime()
                    val doc = requireNotNull(container.repository.loadBoard(id))
                    val read = System.nanoTime()
                    val tree = Quadtree.build(doc.strokes)
                    val built = System.nanoTime()
                    check(doc.strokes.isNotEmpty())
                    val hits = ArrayList<Stroke>()
                    tree.query(doc.strokes.first().bounds, hits)
                    check(hits.isNotEmpty())
                    Log.i(TAG, "board=$board sample=${index + 1} readUs=${(read - start) / 1000} " +
                        "indexUs=${(built - read) / 1000}")
                }
            }
            Log.i(TAG, "stage=closed")
            return
        }
        val settleMs = argument("settleMs", 0, 30_000)
        repeat(argument("opens", 1, 20).coerceAtLeast(1)) { index ->
            ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
                runBlocking {
                    if (argument("loadOnly", 0, 1) == 1) profileOpen(container, id, board!!, index + 1, scenario)
                    else profile(container, id, board!!, scenario)
                }
            }
            activeView = null
            val elapsed = (SystemClock.elapsedRealtime() - started) / 1000
            Log.i(TAG, "open=${index + 1} elapsed=$elapsed stage=closed " + stats("meminfo $pid"))
            if (settleMs > 0) {
                runBlocking { delay(settleMs.toLong()) }
                Log.i(TAG, "open=${index + 1} delayMs=$settleMs stage=settled " + stats("meminfo $pid"))
            }
        }
    }

    private fun argument(name: String, default: Int, limit: Int) =
        InstrumentationRegistry.getArguments().getString(name)?.toIntOrNull()?.coerceIn(0, limit) ?: default

    // Measure navigation in an already running process. Import and Activity
    // startup are outside the interval. No preload or synthetic viewport.
    private suspend fun profileOpen(
        app: AppContainer, id: Long, number: String, index: Int, scenario: ActivityScenario<ComponentActivity>
    ) {
        val committed = CompletableDeferred<Long>()
        val title = "ProfileBoard"
        var start = 0L
        var readStart = 0L
        var loaded = 0L
        var prepared = 0L
        var strokeCount = 0
        var pointCount = 0
        fun hasTitle(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == title } == true ||
                node.children.any { hasTitle(it) }
        val repository = object : BoardRepository by app.repository {
            override suspend fun loadBoard(boardId: Long): BoardDocument {
                check(readStart == 0L) { "Duplicate board load" }
                readStart = System.nanoTime()
                val doc = requireNotNull(app.repository.loadBoard(boardId))
                loaded = System.nanoTime()
                strokeCount = doc.strokes.size
                pointCount = doc.strokes.sumOf { it.points.size }
                // Main resumes the ViewModel inline. This measures the next
                // queue turn, including index construction and state publication.
                view.post { prepared = System.nanoTime() }
                return doc.copy(summary = doc.summary.copy(title = title))
            }
        }
        scenario.onActivity { activity ->
            val decor = activity.window.decorView
            decor.keepScreenOn = true
            decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    // The title is published after strokes, index and viewport.
                    if (loaded != 0L && decor.hasWindowFocus() &&
                        hasTitle((view as RootForTest).semanticsOwner.rootSemanticsNode)
                    ) {
                        decor.viewTreeObserver.removeOnPreDrawListener(this)
                        decor.viewTreeObserver.registerFrameCommitCallback { committed.complete(System.nanoTime()) }
                    }
                    return true
                }
            })
            start = System.nanoTime()
            activity.setContent {
                activeView = LocalView.current
                InfCanvasTheme {
                    BoardRoute(id, repository, app.thumbnailGenerator, app.imageStore,
                        app.idGenerator, app.applicationScope, app.settingsStore, app.formulaStore) {}
                }
            }
        }
        val end = withTimeout(15_000) { committed.await() }
        check(prepared >= loaded && strokeCount > 0)
        Log.i(TAG, "board=$number sample=$index strokes=$strokeCount points=$pointCount " +
            "readUs=${(loaded - readStart) / 1000} dispatchUs=${(prepared - loaded) / 1000} " +
            "readyUs=${(end - readStart) / 1000} openUs=${(end - start) / 1000}")
        delay(300)
    }

    // Generate independent JPEG files in the sandbox. Never read the user's gallery.
    private fun fixtures(app: AppContainer, id: Long, camera: ViewportState, w: Double, h: Double): List<BoardImage> {
        val count = argument("photos", 0, 40)
        if (count == 0) return emptyList()
        val bitmap = Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        try {
            return List(count) { i ->
                val name = "profile_$i.jpg"
                val file = app.imageStore.fileFor(id, name)
                if (!file.exists()) {
                    file.parentFile?.mkdirs()
                    bitmap.eraseColor(0xffe6e9f2.toInt())
                    repeat(320) { j ->
                        paint.color = 0xff000000.toInt() or ((i * 33113 + j * 43973) and 0xffffff)
                        canvas.drawCircle((j * 83 % 1600).toFloat(), (j * 59 % 1000).toFloat(), 51f, paint)
                    }
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                }
                val x = (.055 + .19 * (i % 5)) * w
                val y = (.32 + .32 * (i / 5 % 2)) * h
                val left = (x - camera.offsetX) / camera.scale
                val top = (y - camera.offsetY) / camera.scale
                val width = w * .145 / camera.scale
                BoardImage(9_000_000L + i, name, WorldBounds(left, top, left + width, top + width * .625), i)
            }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun profile(app: AppContainer, id: Long, number: String, scenario: ActivityScenario<ComponentActivity>) {
        val source = requireNotNull(app.repository.loadBoard(id))
        val fixtureCount = argument("photos", 0, 40)
        val fixtureNames = (0 until fixtureCount).mapTo(HashSet()) { "profile_$it.jpg" }
        val doc = if (fixtureCount == 0) source else source.copy(
            images = source.images.filterNot { it.fileName in fixtureNames }
        )
        val strokes = doc.strokes
        Log.i(TAG, "board=$number strokes=${strokes.size} points=${strokes.sumOf { it.points.size }} images=${doc.images.size}")
        val left = strokes.minOf { it.bounds.minX }
        val right = strokes.maxOf { it.bounds.maxX }
        val top = strokes.minOf { it.bounds.minY }
        val bottom = strokes.maxOf { it.bounds.maxY }
        val display = context.resources.displayMetrics
        val width = display.widthPixels.toDouble()
        val height = display.heightPixels.toDouble()
        val scale = minOf(width * .78 / (right - left), height * .48 / (bottom - top), 1.0)
        val camera = ViewportState(
            width * .5 - scale * (left + right) / 2,
            height * .57 - scale * (top + bottom) / 2, scale
        )
        val cycles = argument("cycles", 0, 200)
        val images = fixtures(app, id, camera, width, height)
        scenario.onActivity { activity ->
            activity.setContent {
                val view = LocalView.current
                activeView = view
                DisposableEffect(view) {
                    val previous = view.keepScreenOn
                    view.keepScreenOn = true
                    onDispose { view.keepScreenOn = previous }
                }
                InfCanvasTheme {
                    val repository = androidx.compose.runtime.remember {
                        object : BoardRepository by app.repository {
                            override suspend fun loadBoard(boardId: Long): BoardDocument {
                                return doc.copy(viewport = camera, images = doc.images + images)
                            }
                        }
                    }
                    BoardRoute(id, repository, app.thumbnailGenerator, app.imageStore,
                        app.idGenerator, app.applicationScope, app.settingsStore, app.formulaStore) {}
                }
            }
        }
        // A background activity can compose before its surface has a size.
        withContext(Dispatchers.Main) {
            withTimeout(10_000) {
                while (activeView?.let { it.hasWindowFocus() && it.width > 0 && it.height > 0 } != true) {
                    delay(50)
                }
            }
        }
        delay(1500)
        Log.i(TAG, "surface=${view.width}x${view.height}")
        val w = view.width.toFloat()
        Log.i(TAG, "board=$number stage=idle " + stats("meminfo $pid"))
        if (cycles > 0) {
            if (argument("traceZoom", 0, 1) == 1) {
                lateinit var window: android.view.Window
                scenario.onActivity { window = it.window }
                require(cycles <= 8) { "Use at most 8 cycles per trace" }
                val pauseMs = argument("tracePauseMs", 0, 10_000)
                traceZoom(window, cycles, pauseMs) {
                    repeat(cycles) {
                        android.os.Trace.setCounter("IC_pinch", System.nanoTime())
                        zoom(w)
                        delay(1000)
                        if (it == 1) delay(pauseMs.toLong())
                    }
                }
                return
            }
            val start = SystemClock.elapsedRealtime()
            repeat(cycles) { cycle ->
                stats("gfxinfo $pid reset")
                zoom(w)
                val frames = stats("gfxinfo $pid")
                delay(1000)
                val seconds = (SystemClock.elapsedRealtime() - start) / 1000
                Log.i(TAG, "board=$number photos=${images.size} cycle=${cycle + 1} seconds=$seconds $frames " +
                    stats("meminfo $pid"))
            }
            return
        }
        click("Лассо")
        val partial = InstrumentationRegistry.getArguments().getString("partial").toBoolean()
        val rightEdge = if (partial) .51f else .94f
        fun outline(i: Int): Point {
            val t = (i % 20) / 20f
            return when (i / 20) {
                0 -> point(.06f + t * (rightEdge - .06f), .29f)
                1 -> point(rightEdge, .29f + t * .57f)
                2 -> point(rightEdge - t * (rightEdge - .06f), .86f)
                3 -> point(.06f, .86f - t * .57f)
                else -> point(.06f, .29f)
            }
        }
        val ids = LassoSelector.findSelectedStrokeIds(
            (0..80).map { outline(it).let { p ->
                StrokePoint(camera.screenToWorldX(p.x), camera.screenToWorldY(p.y), .5f)
            } }, Quadtree.build(strokes)
        )
        val selected = strokes.filter { it.id in ids }
        val cx = camera.worldToScreenX((selected.minOf { it.bounds.minX } + selected.maxOf { it.bounds.maxX }) / 2) / w
        val cy = camera.worldToScreenY((selected.minOf { it.bounds.minY } + selected.maxOf { it.bounds.maxY }) / 2) / view.height
        gesture(80, position = ::outline)
        delay(1200)
        Log.i(TAG, "board=$number stage=selected " + stats("meminfo $pid"))
        stats("gfxinfo $pid reset")
        gesture(150) { i ->
            val t = i / 150.0
            point(cx + .12f * sin(t * PI * 4).toFloat() + .04f * t.toFloat(),
                cy + .08f * sin(t * PI * 2).toFloat())
        }
        Log.i(TAG, "board=$number photos=${images.size} stage=drag " + stats("gfxinfo $pid") + " " + stats("meminfo $pid"))
        delay(3000)
        val moved = requireNotNull(app.repository.loadBoard(id)).let { saved ->
            check(images.all { photo ->
                saved.images.any { it.id == photo.id && it.bounds == photo.bounds }
            }) { "Dragging strokes moved or removed a background photo" }
            strokes.indices.count { saved.strokes[it].bounds != strokes[it].bounds }
        }
        Log.i(TAG, "board=$number moved=$moved settled " + stats("meminfo $pid"))
        check(moved > 0 && (!partial || moved < strokes.size)) { "Unexpected selection size" }
        // Clear selection and return to the pen before a two-pointer transform.
        gesture(1) { point(.03f, .76f) }
        click("Ручка")
        stats("gfxinfo $pid reset")
        zoom(w)
        Log.i(TAG, "board=$number stage=zoom " + stats("gfxinfo $pid") + " " + stats("meminfo $pid"))
        delay(1000)
        Log.i(TAG, "board=$number stage=end " + stats("meminfo $pid"))
    }

    // Only numeric frame timings and InfCanvas counters leave the device.
    private suspend fun traceZoom(window: android.view.Window, cycles: Int, pauseMs: Int, block: suspend () -> Unit) =
        kotlinx.coroutines.coroutineScope {
            val config = """
                buffers { size_kb: 4096 }
                duration_ms: ${cycles * 4300 + 1400 + pauseMs}
                data_sources { config {
                    name: "linux.ftrace"
                    ftrace_config {
                        ftrace_events: "ftrace/print"
                        atrace_apps: "${context.packageName}"
                    }
                } }
            """.trimIndent()
            val pipes = instrumentation.uiAutomation.executeShellCommandRw("perfetto --txt -c - -o -")
            val trace = async(Dispatchers.IO) {
                ParcelFileDescriptor.AutoCloseOutputStream(pipes[1]).use { it.write(config.toByteArray()) }
                ParcelFileDescriptor.AutoCloseInputStream(pipes[0]).use { it.readBytes() }
            }
            val frames = ArrayList<FrameMetrics>()
            val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
                frames.add(FrameMetrics(metrics))
            }
            delay(550)
            withContext(Dispatchers.Main) {
                window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
            }
            try {
                block()
            } finally {
                withContext(Dispatchers.Main) { window.removeOnFrameMetricsAvailableListener(listener) }
            }
            val data = trace.await().toString(Charsets.ISO_8859_1)
            val markers = Regex("""C\|$pid\|IC\.(\w+)\|(\d{12,})""").findAll(data)
                .associateTo(java.util.TreeMap<Long, String>()) { it.groupValues[2].toLong() to it.groupValues[1] }
            // New bitmaps are candidates for upload. Actual GPU residency is driver-managed.
            val events = Regex("""C\|$pid\|IC_(pinch|tileReady)\|(\d+)""").findAll(data)
                .sortedBy { it.groupValues[2].toLong() }
            val renders = mutableListOf<Int>()
            for (event in events) {
                if (event.groupValues[1] == "pinch") renders.add(0)
                else if (renders.isNotEmpty()) renders[renders.lastIndex]++
            }
            Log.i(TAG, "tilesPerPinch=${renders.joinToString(",")}")
            val compositions = Regex("""C\|$pid\|IC_ui(\w+)\|""").findAll(data)
                .groupingBy { it.groupValues[1] }.eachCount()
            Log.i(TAG, "screen=${compositions["Screen"] ?: 0} hud=${compositions["Hud"] ?: 0} " +
                "canvas=${compositions["Canvas"] ?: 0} viewport=${compositions["Viewport"] ?: 0} percent=${compositions["Percent"] ?: 0}")
            Log.i(TAG, "markers=${markers.size} frames=${frames.size}")
            check(renders.size == cycles) { "Incomplete pinch trace" }
            check(markers.isNotEmpty()) { "No Perfetto raster markers" }
            val period = (1_000_000_000.0 / view.display.refreshRate).toLong()
            for (frame in frames) {
                val vsync = frame.getMetric(FrameMetrics.VSYNC_TIMESTAMP)
                val entry = markers.ceilingEntry(vsync) ?: continue
                if (entry.key - vsync >= period) continue
                fun us(metric: Int) = frame.getMetric(metric) / 1000
                Log.i(TAG, "path=${entry.value} gpu=${us(FrameMetrics.GPU_DURATION)} " +
                    "draw=${us(FrameMetrics.DRAW_DURATION)} sync=${us(FrameMetrics.SYNC_DURATION)} " +
                    "commands=${us(FrameMetrics.COMMAND_ISSUE_DURATION)} layout=${us(FrameMetrics.LAYOUT_MEASURE_DURATION)} total=${us(FrameMetrics.TOTAL_DURATION)}")
            }
        }

    private suspend fun zoom(w: Float) {
        gesture(180, pinch = true) { i ->
            val t = 1f - kotlin.math.abs(i - 90) / 90f
            point(.48f - .1f * t, .57f, w * (.045f + .32f * t))
        }
    }

    private suspend fun click(label: String) {
        withContext(Dispatchers.Main) {
            fun find(node: SemanticsNode): SemanticsNode? {
                if (node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true) {
                    return node
                }
                return node.children.firstNotNullOfOrNull { find(it) }
            }
            val root = (view as RootForTest).semanticsOwner.rootSemanticsNode
            val node = find(root) ?: error("Missing tool $label")
            check(node.config[SemanticsActions.OnClick].action?.invoke() == true)
        }
        delay(300)
    }

    private data class Point(val x: Float, val y: Float, val span: Float)
    private fun point(x: Float, y: Float, span: Float = 0f) = Point(x * view.width, y * view.height, span)

    private suspend fun gesture(steps: Int, pinch: Boolean = false, position: (Int) -> Point) =
        withContext(Dispatchers.Main) {
            check(view.hasWindowFocus() && view.width > 0 && view.height > 0) { "Canvas is not active" }
            val start = SystemClock.uptimeMillis()
            val properties = Array(2) { i ->
                MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
            }
            val coords = Array(2) { MotionEvent.PointerCoords().apply { pressure = 1f } }
            fun send(action: Int, count: Int, p: Point) {
                coords[0].x = p.x - p.span
                coords[1].x = p.x + p.span
                coords[0].y = p.y
                coords[1].y = p.y
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, count,
                    properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { view.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            send(MotionEvent.ACTION_DOWN, 1, position(0))
            val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            if (pinch) send(MotionEvent.ACTION_POINTER_DOWN or second, 2, position(0))
            withTimeout(15_000) {
                for (i in 1..steps) {
                    awaitFrame()
                    check(view.hasWindowFocus()) { "Canvas lost focus during gesture" }
                    send(MotionEvent.ACTION_MOVE, if (pinch) 2 else 1, position(i))
                }
                awaitFrame()
            }
            if (pinch) send(MotionEvent.ACTION_POINTER_UP or second, 2, position(steps))
            send(MotionEvent.ACTION_UP, 1, position(steps))
        }

    private companion object {
        const val TAG = "BoardSample"
    }
}
