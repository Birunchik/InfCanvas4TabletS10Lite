package com.infinitecanvas.board

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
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
import com.infinitecanvas.board.domain.model.ViewportState
import com.infinitecanvas.board.domain.model.StrokePoint
import com.infinitecanvas.board.domain.spatial.LassoSelector
import com.infinitecanvas.board.domain.spatial.Quadtree
import com.infinitecanvas.board.domain.port.BoardImportResult
import com.infinitecanvas.board.domain.repository.BoardRepository
import com.infinitecanvas.board.presentation.screen.board.BoardRoute
import com.infinitecanvas.board.presentation.theme.ui.InfCanvasTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Opt-in. Use only on a device with permission to read the specified Download exports. */
class BoardProfileTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val pid = Process.myPid()
    private lateinit var view: View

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
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            runBlocking { profile(container, id, board!!, scenario) }
        }
    }

    private suspend fun profile(app: AppContainer, id: Long, number: String, scenario: ActivityScenario<ComponentActivity>) {
        val doc = requireNotNull(app.repository.loadBoard(id))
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
        scenario.onActivity { activity ->
            activity.setContent {
                view = LocalView.current
                DisposableEffect(view) {
                    val previous = view.keepScreenOn
                    view.keepScreenOn = true
                    onDispose { view.keepScreenOn = previous }
                }
                InfCanvasTheme {
                    val repository = androidx.compose.runtime.remember {
                        object : BoardRepository by app.repository {
                            override suspend fun loadBoard(boardId: Long): BoardDocument {
                                return doc.copy(viewport = camera)
                            }
                        }
                    }
                    BoardRoute(id, repository, app.thumbnailGenerator, app.imageStore,
                        app.idGenerator, app.applicationScope, app.settingsStore) {}
                }
            }
        }
        delay(1500)
        Log.i(TAG, "surface=${view.width}x${view.height}")
        val w = view.width.toFloat()
        Log.i(TAG, "board=$number stage=idle " + stats("meminfo $pid"))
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
        Log.i(TAG, "board=$number stage=drag " + stats("gfxinfo $pid") + " " + stats("meminfo $pid"))
        delay(3000)
        val moved = requireNotNull(app.repository.loadBoard(id)).let { saved ->
            strokes.indices.count { saved.strokes[it].bounds != strokes[it].bounds }
        }
        Log.i(TAG, "board=$number moved=$moved settled " + stats("meminfo $pid"))
        check(moved > 0 && (!partial || moved < strokes.size)) { "Unexpected selection size" }
        // Clear selection and return to the pen before a two-pointer transform.
        gesture(1) { point(.03f, .76f) }
        click("Ручка")
        stats("gfxinfo $pid reset")
        gesture(180, pinch = true) { i ->
            val t = 1f - kotlin.math.abs(i - 90) / 90f
            point(.48f - .1f * t, .57f, w * (.045f + .32f * t))
        }
        Log.i(TAG, "board=$number stage=zoom " + stats("gfxinfo $pid") + " " + stats("meminfo $pid"))
        delay(1000)
        Log.i(TAG, "board=$number stage=end " + stats("meminfo $pid"))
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
            for (i in 1..steps) {
                awaitFrame()
                send(MotionEvent.ACTION_MOVE, if (pinch) 2 else 1, position(i))
            }
            awaitFrame()
            if (pinch) send(MotionEvent.ACTION_POINTER_UP or second, 2, position(steps))
            send(MotionEvent.ACTION_UP, 1, position(steps))
        }

    private companion object {
        const val TAG = "BoardSample"
    }
}
