package com.laoke.weshirt.room

import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.core.app.ActivityScenario
import androidx.test.core.graphics.writeToTestStorage
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.laoke.weshirt.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Runs the real Filament engine and packaged materials on a GLES 3 emulator/device. */
@RunWith(AndroidJUnit4::class)
class NativeLaundryRoomTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Before fun isolateFromAnyConfiguredBackend() {
        instrumentation.targetContext.getSharedPreferences("preferences", 0).edit().clear().putString("endpoint", "").commit()
    }

    @Test fun realSurfaceDrawsMaterialsAndStopsSubmittingInBackground() = withRoom { scenario, room, errors ->
        await("Filament did not submit its first scene frame") { snapshot(room).renderedFrames > 0 }
        var initial = snapshot(room)
        assertNull("Native renderer reported an error", initial.failureEvent)
        assertTrue("The real Filament engine must exist", initial.engineReady)
        assertTrue("A real Surface swap chain must exist", initial.surfaceReady)
        assertEquals("Opaque, glow, perforated steel and glass materials must compile", 4, initial.materialCount)
        assertEquals(9, initial.machineCount)
        assertTrue("Room meshes must be uploaded", initial.meshCount >= 10)
        assertTrue(errors.get().isEmpty())
        assertSurfaceContainsRenderedGeometry(room)

        // Explicit lifecycle pause is the same API used by the Compose lifecycle observer.
        onMain { room.lifecyclePause() }
        val paused = snapshot(room).renderedFrames
        onMain { room.setMachines(originalMachines(RoomMachineState.FINISHING)) }
        SystemClock.sleep(350)
        assertEquals("Invalidating a paused room must render zero frames", paused, snapshot(room).renderedFrames)
        assertEquals(0, onMain { room.qualityState.targetFps })

        scenario.moveToState(Lifecycle.State.CREATED)
        val background = snapshot(room).renderedFrames
        SystemClock.sleep(350)
        assertEquals("Stopped Activity must submit zero frames", background, snapshot(room).renderedFrames)

        scenario.moveToState(Lifecycle.State.RESUMED)
        await("Resuming did not restart actual frame submissions") { snapshot(room).renderedFrames > background }
        initial = snapshot(room)
        assertNull(initial.failureEvent)
        assertTrue(errors.get().isEmpty())

        onMain { room.dispose(); room.dispose() }
        val disposed = snapshot(room)
        assertTrue(disposed.disposed)
        assertFalse(disposed.engineReady)
        assertEquals(0, disposed.meshCount)
        onMain { room.lifecycleResume(); room.setMachines(originalMachines()) }
        SystemClock.sleep(150)
        assertEquals("A disposed room cannot restart rendering", disposed.renderedFrames, snapshot(room).renderedFrames)
    }

    @Test fun tappingEveryOriginalDoorReturnsItsBusinessMachineId() = withRoom { _, room, errors ->
        await("Scene did not become ready for picking") { snapshot(room).renderedFrames > 0 }
        val selected = AtomicReference<String?>(null)
        onMain { room.onMachineSelected = selected::set }
        // Verify the actual initial overview before any selection changes the camera.
        originalMachines().forEach { machine ->
            assertNotNull("Initial framing must show the door for ${machine.slot}", onMain { room.machineScreenPosition(machine.id) })
            val number = onMain { room.machineNumberScreenPosition(machine.id) }
            assertNotNull("Physical slot ${machine.slot} must project on its own machine front", number)
            assertTrue("Physical slot ${machine.slot} must stay inside its cabinet's projected bounds", onMain {
                room.machineScreenBounds(machine.id)?.contains(requireNotNull(number).x, number.y) == true
            })
        }
        originalMachines().forEach { machine ->
            // Selection deliberately flies to a close-up. Return to the overview
            // and wait for its submitted frame before finding the next real door.
            val beforeReset = onMain { room.resetCamera(); room.renderStatistics.renderedFrames }
            await("Overview did not render after selecting the previous door") { snapshot(room).renderedFrames > beforeReset }
            selected.set(null)
            val center = onMain { room.machineScreenPosition(machine.id) }
            assertNotNull("Initial framing must show the door for ${machine.slot}", center)
            onMain {
                tap(room, requireNotNull(center).x, center.y)
                assertEquals("Door ${machine.slot} must respond as soon as the finger is released", machine.id, selected.get())
            }
        }
        assertTrue(errors.get().isEmpty())
    }

    @Test fun repeatedUpstreamSlotsRemainDistinctNativeMachines() = withRoom { _, room, errors ->
        val machines = (0 until 14).map { index ->
            RoomMachine("floor-machine-$index", if(index % 2 == 0) "1" else "unmapped", "Machine $index", RoomMachineState.IDLE)
        }
        val before = snapshot(room).renderedFrames
        onMain { room.setMachines(machines) }
        await("Generic room did not submit geometry") {
            snapshot(room).let { it.machineCount == 14 && it.renderedFrames > before }
        }
        assertNull(snapshot(room).failureEvent)
        machines.forEach { machine ->
            assertNotNull("Generic layout dropped ${machine.id}", onMain { room.machineScreenPosition(machine.id) })
        }
        assertTrue(errors.get().isEmpty())
    }

    @Test fun unfinishedGestureCannotOpenADifferentMachineAfterPauseOrLayoutChange() = withRoom { _, room, _ ->
        await("Scene did not become ready") { snapshot(room).renderedFrames > 0 }
        val selected = AtomicReference<String?>(null)
        onMain {
            room.onMachineSelected = selected::set
            val center = requireNotNull(room.machineScreenPosition("native-machine-4"))
            val time = SystemClock.uptimeMillis()
            sendTouch(room, time, MotionEvent.ACTION_DOWN, center.x, center.y)
            room.lifecyclePause()
            sendTouch(room, time, MotionEvent.ACTION_UP, center.x, center.y)
        }
        assertNull("Pausing a scene must cancel an unfinished gesture", selected.get())
        val paused = snapshot(room).renderedFrames
        onMain { room.lifecycleResume() }
        await("Scene did not resume") { snapshot(room).renderedFrames > paused }
        onMain {
            val center = requireNotNull(room.machineScreenPosition("native-machine-4"))
            val time = SystemClock.uptimeMillis()
            sendTouch(room, time, MotionEvent.ACTION_DOWN, center.x, center.y)
            room.setMachines(originalMachines().map { it.copy(id = "replacement-${it.id}") })
            sendTouch(room, time, MotionEvent.ACTION_UP, center.x, center.y)
        }
        assertNull("A tap on the previous layout must not select its replacement", selected.get())
    }

    @Test fun draggingAcrossADoorDoesNotOpenIt() = withRoom { _, room, _ ->
        await("Scene did not become ready") { snapshot(room).renderedFrames > 0 }
        val selected = AtomicReference<String?>(null)
        onMain {
            room.onMachineSelected = selected::set
            val center = requireNotNull(room.machineScreenPosition("native-machine-4"))
            val time = SystemClock.uptimeMillis()
            sendTouch(room, time, MotionEvent.ACTION_DOWN, center.x, center.y)
            sendTouch(room, time, MotionEvent.ACTION_MOVE, center.x + 85, center.y)
            sendTouch(room, time, MotionEvent.ACTION_UP, center.x + 85, center.y)
        }
        assertNull(selected.get())
    }

    @Test fun aRecreatedNativeSurfaceKeepsTheEngineAndRendersAgain() = withRoom { _, room, errors ->
        await("Scene did not become ready") { snapshot(room).renderedFrames > 0 }
        val surface = onMain { room.getChildAt(0) as SurfaceView }
        onMain { surface.visibility = android.view.View.GONE }
        await("Hidden surface did not release its swap chain") { !snapshot(room).surfaceReady }
        val hidden = snapshot(room).renderedFrames
        SystemClock.sleep(150)
        assertEquals(hidden, snapshot(room).renderedFrames)
        assertTrue("Surface destruction must preserve the reusable engine", snapshot(room).engineReady)
        onMain { surface.visibility = android.view.View.VISIBLE }
        await("Recreated Surface did not submit a frame") { snapshot(room).let { it.surfaceReady && it.renderedFrames > hidden } }
        assertNull(snapshot(room).failureEvent)
        assertTrue(errors.get().isEmpty())
        assertSurfaceContainsRenderedGeometry(room)
    }

    @Test fun realSurfaceShowsWasherAndDryerCloseupsWithOpenAndClosedDoors() = withRoom { _, room, errors ->
        await("Scene did not become ready") { snapshot(room).renderedFrames > 0 }
        for ((slot, state, filename) in listOf(
            Triple("1", RoomMachineState.RUNNING, "native-washer-closed"),
            Triple("1", RoomMachineState.IDLE, "native-washer-open"),
            Triple("D1", RoomMachineState.RUNNING, "native-dryer-closed"),
        )) {
            val id = "native-machine-$slot"
            val before = snapshot(room).renderedFrames
            onMain {
                room.setMachines(originalMachines().map { if (it.id == id) it.copy(state = state) else it })
                room.focusMachine(id)
            }
            await("Close-up did not submit a fresh frame") { snapshot(room).renderedFrames > before }
            // A stable projected centre also occurs in a still overview or while
            // the render thread is busy. Verify actual close-up size and flight
            // completion, including the door, before reading the GPU surface.
            await("Close-up camera did not settle") {
                onMain {
                    val bounds = room.machineScreenBounds(id)
                    val stats = room.renderStatistics
                    bounds != null && !stats.cameraMoving && !stats.doorsAnimating &&
                        bounds.height() / room.height >= .40f && bounds.width() / room.width >= .28f
                }
            }
            val bounds = requireNotNull(onMain { room.machineScreenBounds(id) })
            val number = onMain { room.machineNumberScreenPosition(id) }
            assertNotNull("Close-up must retain the fixed front number for $slot", number)
            assertTrue("Close-up number must remain on the selected cabinet", bounds.contains(requireNotNull(number).x, number.y))
            assertTrue("Focused machine must stay in the viewport: $bounds", onMain {
                bounds.centerX() in 0f..room.width.toFloat() && bounds.centerY() in 0f..room.height.toFloat()
            })
            assertSurfaceContainsRenderedGeometry(room, filename)
            assertNull(snapshot(room).failureEvent)
        }
        assertEquals(9, snapshot(room).machineCount)
        assertTrue(errors.get().isEmpty())
    }

    @Test fun liuyuanShowsAllUnboundPlacementsWithoutActingOnSyntheticData() = withRoom(RoomScene.LIUYUAN) { _, room, errors ->
        val selected = AtomicReference<String?>(null)
        onMain {
            room.onMachineSelected = selected::set
            room.setMachines(listOf(RoomMachine("synthetic-fixture-dryer", "D2", "Synthetic test data", RoomMachineState.RUNNING, kind = "dryer")))
        }
        await("柳园预览未提交帧") {
            val stats = snapshot(room)
            stats.renderedFrames > 0 && stats.pendingMaterialCompilations == 0
        }
        assertEquals("The preview must not expose bound machine IDs", 0, snapshot(room).machineCount)
        val position = onMain { room.machineScreenPosition("unbound:D2") }
        assertNotNull("The independent rear-right dryer must appear in the overview", position)
        onMain { tap(room, requireNotNull(position).x, position.y) }
        assertNull("An unbound placement must stay noninteractive", selected.get())
        assertTrue(errors.get().isEmpty())
        assertSurfaceContainsRenderedGeometry(room, "native-liuyuan-preview-synthetic")
    }

    private fun withRoom(scene: RoomScene = RoomScene.GUIYUAN,
                         test: (ActivityScenario<MainActivity>, LaundryRoomView, AtomicReference<List<String>>) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val errors = AtomicReference<List<String>>(emptyList())
            lateinit var room: LaundryRoomView
            lateinit var observer: LifecycleEventObserver
            scenario.onActivity { activity ->
                room = LaundryRoomView(activity, roomScene = scene).apply {
                    onRendererError = { errors.set(errors.get() + it) }
                    setPerformanceMode(PerformanceMode.AUTO)
                    setMachines(originalMachines())
                }
                activity.setContentView(FrameLayout(activity).apply {
                    addView(room, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                })
                observer = LifecycleEventObserver { _, event ->
                    when(event) {
                        Lifecycle.Event.ON_RESUME -> room.lifecycleResume()
                        Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> room.lifecyclePause()
                        Lifecycle.Event.ON_DESTROY -> room.dispose()
                        else -> Unit
                    }
                }
                activity.lifecycle.addObserver(observer)
                room.lifecycleResume()
            }
            try { test(scenario, room, errors) }
            // Cleanup must work even when an assertion leaves the Activity stopped. Resuming
            // merely to clean up would hide zero-frame failures and can mask the first error.
            finally { onMain { room.dispose() } }
        }
    }

    private fun assertSurfaceContainsRenderedGeometry(room: LaundryRoomView, filename: String = "native-room-3d") {
        val surface = onMain { room.getChildAt(0) as SurfaceView }
        val dimensions = onMain { surface.width to surface.height }
        assertTrue(dimensions.first > 0 && dimensions.second > 0)
        val pixels = Bitmap.createBitmap(dimensions.first, dimensions.second, Bitmap.Config.ARGB_8888)
        val copyThread = HandlerThread("native-surface-capture").apply { start() }
        val copyHandler = Handler(copyThread.looper)
        var copyPending = false
        try {
            onMain { room.synchronizeRenderingForCapture() }
            var copyResult = PixelCopy.ERROR_SOURCE_NO_DATA
            var colorCount = 0
            val deadline = SystemClock.uptimeMillis() + 20_000
            while(SystemClock.uptimeMillis() < deadline) {
                val copied = CountDownLatch(1)
                val result = AtomicReference<Int>()
                copyPending = true
                onMain {
                    PixelCopy.request(surface, pixels, { status -> result.set(status); copied.countDown() }, copyHandler)
                }
                // Software GPU presentation can stall the UI queue. Deliver the
                // callback independently and keep one request within the same
                // overall capture deadline; do not take UI diagnostics first.
                val remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0L)
                if (!copied.await(remaining, TimeUnit.MILLISECONDS)) {
                    throw AssertionError("Timed out copying the rendered native surface: ${snapshot(room)}")
                }
                copyPending = false
                copyResult = result.get()
                if(copyResult == PixelCopy.SUCCESS) {
                    val colors = mutableSetOf<Int>()
                    for(x in 1..15) for(y in 1..15) colors += pixels.getPixel(x * pixels.width / 16, y * pixels.height / 16)
                    colorCount = colors.size
                    if(colorCount > 8) break
                }
                assertNull("Renderer failed while awaiting actual presentation", snapshot(room).failureEvent)
                SystemClock.sleep(200)
            }
            if(copyResult == PixelCopy.SUCCESS) pixels.writeToTestStorage(filename)
            android.util.Log.i("WeShirtRoomTest", "Baseline native surface: copy=$copyResult, colors=$colorCount, ${snapshot(room)}")
            assertEquals("PixelCopy must read an actually presented GPU surface: ${snapshot(room)}", PixelCopy.SUCCESS, copyResult)
            assertTrue("A clear-only or blank surface cannot count as a rendered room: colors=$colorCount, ${snapshot(room)}", colorCount > 8)
        } finally {
            // A timed-out native request may still hold the bitmap. Leave its
            // lifetime to PixelCopy/GC instead of recycling a live destination.
            if (!copyPending) pixels.recycle()
            copyThread.quitSafely()
            copyThread.join(1_000)
        }
    }

    private fun tap(room: LaundryRoomView, x: Float, y: Float) {
        val time = SystemClock.uptimeMillis()
        sendTouch(room, time, MotionEvent.ACTION_DOWN, x, y)
        sendTouch(room, time, MotionEvent.ACTION_UP, x, y)
    }

    private fun sendTouch(room: LaundryRoomView, time: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
        try { room.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    private fun snapshot(room: LaundryRoomView) = onMain { room.renderStatistics }

    private fun await(message: String, timeoutMillis: Long = 20_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMillis
        while(SystemClock.uptimeMillis() < deadline) {
            if(condition()) return
            SystemClock.sleep(40)
        }
        assertTrue(message, condition())
    }

    private fun <T> onMain(action: () -> T): T {
        val value = AtomicReference<T>()
        instrumentation.runOnMainSync { value.set(action()) }
        return value.get()
    }

    private fun originalMachines(state: RoomMachineState = RoomMachineState.RUNNING) =
        listOf("D1", "1", "2", "3", "4", "5", "6", "7", "D2").map { slot ->
            RoomMachine("native-machine-$slot", slot, "Machine $slot", state,
                finishAt = System.currentTimeMillis() + 600_000, kind = if(slot.startsWith("D")) "dryer" else "washer")
        }
}
