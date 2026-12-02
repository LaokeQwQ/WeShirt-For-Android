package com.laoke.weshirt.room

import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.sin

internal data class RoomCameraPose(val eye: Vec3, val target: Vec3) {
    fun approach(goal: RoomCameraPose, seconds: Double): RoomCameraPose {
        val amount = 1 - exp(-3.2 * seconds.coerceIn(0.0, .08))
        return RoomCameraPose(eye + (goal.eye - eye) * amount, target + (goal.target - target) * amount)
    }
    fun near(goal: RoomCameraPose): Boolean = distanceSquared(eye, goal.eye) < .0001 && distanceSquared(target, goal.target) < .0001
    val distance: Double get() = sqrt(distanceSquared(eye, target))
    private fun distanceSquared(a: Vec3, b: Vec3): Double { val delta = a - b; return delta.dot(delta) }
}

internal enum class RoomFixture { BOILER, WASHER_NOTICE, DRYER_NOTICE, FAUCET, WINDOW_0, WINDOW_1, WINDOW_2, WINDOW_3 }

internal data class RoomWindow(val hinge: Vec3, val direction: Float, val width: Float, val height: Float) {
    val handleX get() = direction * (width - .07f)
    fun angle(travel: Float) = -direction * travel

    fun handle(travel: Float): Vec3 {
        val angle = angle(travel).toDouble()
        return hinge + Vec3(handleX * cos(angle) + .035 * sin(angle), 0.0, -handleX * sin(angle) + .035 * cos(angle))
    }
}

/** Finite eased motion that can reverse from its current position. */
internal class FixtureMotion(private val duration: Double) {
    var position = 0f
        private set
    var open = false
        private set
    private var start = 0f
    private var elapsed = 0.0
    private val target get() = if (open) 1f else 0f
    val moving get() = position != target

    fun toggle(animate: Boolean) {
        open = !open
        start = position
        elapsed = 0.0
        if (!animate) position = target
    }

    fun step(seconds: Double, animate: Boolean): Boolean {
        if (!moving) return false
        val previous = position
        if (!animate) position = target else {
            elapsed += seconds.coerceAtLeast(0.0)
            val progress = (elapsed / duration).coerceIn(0.0, 1.0).toFloat()
            val eased = progress * progress * (3f - 2f * progress)
            position = if (progress == 1f) target else start + (target - start) * eased
        }
        return previous != position
    }
}

/** Fixed surveyed fixtures; generic fallback layouts deliberately have no fixture hit targets. */
internal object RoomInteractions {
    private val bounds = linkedMapOf(
        RoomFixture.BOILER to RoomBounds(Vec3(-1.8, 0.0, 3.76), Vec3(-1.25, 1.72, 4.27)),
        RoomFixture.WASHER_NOTICE to RoomBounds(Vec3(-2.04, 1.73, .08), Vec3(-1.91, 2.31, .56)),
        RoomFixture.DRYER_NOTICE to RoomBounds(Vec3(-2.04, 1.73, .60), Vec3(-1.91, 2.31, 1.08)),
        RoomFixture.FAUCET to RoomBounds(
            Vec3(RoomUtilityLayout.faucetWallX - .025, .88, RoomUtilityLayout.faucetZ - .13),
            Vec3(RoomUtilityLayout.faucetWallX + .285, 1.28, RoomUtilityLayout.faucetZ + .13),
        ),
    )

    private fun windowPair(center: Double, height: Double, z: Double, width: Float, sashHeight: Float) =
        listOf(1f, -1f).map { direction -> RoomWindow(Vec3(center - direction * width, height, z), direction, width, sashHeight) }

    private val originalWindows = windowPair(-.845, 1.5, -2.03, .63f, 1.22f) + windowPair(.845, 1.5, -2.03, .63f, 1.22f)
    private val previewWindows = with(RoomUtilityLayout) {
        windowPair(liuyuanWindowCenter.toDouble(), (liuyuanWindowSill + liuyuanWindowTop) / 2.0,
            liuyuanRearWall.toDouble() + .055, liuyuanWindowWidth / 2 - .017f, liuyuanWindowTop - liuyuanWindowSill - .065f)
    }

    fun windows(scene: RoomScene) = if (scene == RoomScene.LIUYUAN) previewWindows else originalWindows

    fun pick(ray: Ray, windowTravel: FloatArray = FloatArray(4), scene: RoomScene = RoomScene.GUIYUAN): Pair<RoomFixture, Double>? {
        val movable = windows(scene).mapIndexed { index, window ->
            val handle = window.handle(windowTravel.getOrElse(index) { 0f })
            val margin = Vec3(.08, .18, .08)
            RoomFixture.entries[RoomFixture.WINDOW_0.ordinal + index] to RoomBounds(handle - margin, handle + margin)
        }
        val candidates = if (scene == RoomScene.GUIYUAN) bounds.toList() + movable else movable
        return candidates.mapNotNull { (id, box) -> box.intersection(ray)?.let { id to it } }.minByOrNull { it.second }
    }
}
