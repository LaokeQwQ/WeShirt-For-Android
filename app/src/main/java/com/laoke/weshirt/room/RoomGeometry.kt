package com.laoke.weshirt.room

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

internal data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = Vec3(x * scale, y * scale, z * scale)
    fun dot(other: Vec3) = x * other.x + y * other.y + z * other.z
    fun cross(other: Vec3) = Vec3(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
    fun normalized(): Vec3 {
        val length = sqrt(dot(this))
        return if (length > 1e-9) this * (1.0 / length) else Vec3(0.0, 0.0, -1.0)
    }
}

internal data class Ray(val origin: Vec3, val direction: Vec3)
internal data class RoomBounds(val minimum: Vec3, val maximum: Vec3) {
    fun intersection(ray: Ray): Double? {
        var near = 0.0
        var far = Double.POSITIVE_INFINITY
        val origins = doubleArrayOf(ray.origin.x, ray.origin.y, ray.origin.z)
        val directions = doubleArrayOf(ray.direction.x, ray.direction.y, ray.direction.z)
        val mins = doubleArrayOf(minimum.x, minimum.y, minimum.z)
        val maxs = doubleArrayOf(maximum.x, maximum.y, maximum.z)
        for (axis in 0..2) {
            if (abs(directions[axis]) < 1e-9) {
                if (origins[axis] < mins[axis] || origins[axis] > maxs[axis]) return null
            } else {
                val a = (mins[axis] - origins[axis]) / directions[axis]
                val b = (maxs[axis] - origins[axis]) / directions[axis]
                near = max(near, min(a, b))
                far = min(far, max(a, b))
                if (near > far) return null
            }
        }
        return near.takeIf { far >= 0 }
    }
}

internal data class RoomSlot(
    val slot: String, val x: Float, val z: Float = -1.0f,
    val label: String = slot, val dryer: Boolean = label.startsWith("D"), val yaw: Float = 0f,
) {
    fun point(localX: Float, localY: Float, localZ: Float): Vec3 = Vec3(
        (x + localX * cos(yaw) + localZ * sin(yaw)).toDouble(), localY.toDouble(),
        (z - localX * sin(yaw) + localZ * cos(yaw)).toDouble(),
    )
    val doorCenter get() = point(0f, .53f, .39f)
    fun intersection(ray: Ray): Double? {
        // Intersect in the machine's local coordinates, so facing doors and their
        // hit boxes stay aligned on both sides of the same central aisle.
        val relative = ray.origin - Vec3(x.toDouble(), 0.0, z.toDouble())
        fun local(v: Vec3) = Vec3(v.x * cos(yaw) - v.z * sin(yaw), v.y, v.x * sin(yaw) + v.z * cos(yaw))
        return RoomBounds(Vec3(-.35, 0.0, -.33), Vec3(.35, 1.11, .43))
            .intersection(Ray(local(relative), local(ray.direction)))
    }
}

internal object RoomLayout {
    // Same surveyed layout and numbering as the Web Room3D.vue SLOTS. Looking
    // inward from the door: right D1,1–4; left boiler,D2,7,6,5.
    val slots = listOf(
        RoomSlot("D1", 1.42f, 2.7f, yaw = (-Math.PI / 2).toFloat()),
        RoomSlot("1", 1.42f, 1.65f, yaw = (-Math.PI / 2).toFloat()),
        RoomSlot("2", 1.42f, .6f, yaw = (-Math.PI / 2).toFloat()),
        RoomSlot("3", 1.42f, -.45f, yaw = (-Math.PI / 2).toFloat()),
        RoomSlot("4", 1.42f, -1.5f, yaw = (-Math.PI / 2).toFloat()),
        RoomSlot("D2", -1.42f, 2.40f, yaw = (Math.PI / 2).toFloat()),
        RoomSlot("7", -1.42f, 1.35f, yaw = (Math.PI / 2).toFloat()),
        RoomSlot("6", -1.42f, .30f, yaw = (Math.PI / 2).toFloat()),
        RoomSlot("5", -1.42f, -.75f, yaw = (Math.PI / 2).toFloat()),
    )

    // Measurements are estimated from the entrance photo. The dryer at the
    // rear right is perpendicular to the row, with its front toward the door.
    val liuyuanSlots = listOf(
        RoomSlot("unbound:D1", -1.08f, 2.57f, "D1", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:1", -1.08f, 1.68f, "1", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:2", -1.08f, .89f, "2", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:3", -1.08f, .10f, "3", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:4", -1.08f, -.69f, "4", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:5", -1.08f, -1.48f, "5", yaw = (Math.PI / 2).toFloat()),
        RoomSlot("unbound:D2", .90f, -1.71f, "D2"),
    )

    fun isSurveyedLayout(positions: List<RoomSlot>): Boolean = positions.all { position ->
        slots.any { it.label == position.label && it.x == position.x && it.z == position.z && it.yaw == position.yaw }
    }

    fun normalizeSlot(value: String): String = value.trim().uppercase().removePrefix("#")
        .replace("号机", "").replace("号", "").removePrefix("W")

    /** Business ids, not upstream display slots, uniquely identify a machine across floors. */
    fun forMachines(machines: List<RoomMachine>): List<RoomSlot> {
        val unique = machines.distinctBy { it.id }
        val namedSlots = unique.map { normalizeSlot(it.slot) }
        val known = namedSlots.distinct().size == unique.size && namedSlots.all { name -> slots.any { it.slot == name } }
        if (known) return unique.map { machine ->
            val position = slots.first { it.slot == normalizeSlot(machine.slot) }
            position.copy(slot = machine.id, label = position.slot, dryer = machine.kind == "dryer" || position.dryer)
        }.sortedBy { position -> slots.indexOfFirst { it.slot == position.label } }
        val sorted = unique.sortedWith(compareBy<RoomMachine> { normalizeSlot(it.slot).toIntOrNull() ?: Int.MAX_VALUE }
            .thenBy { normalizeSlot(it.slot) }.thenBy { it.id })
        val columns = min(7, max(1, kotlin.math.ceil(sqrt(sorted.size * 1.8)).toInt()))
        return sorted.mapIndexed { index, machine ->
            RoomSlot(machine.id, (index % columns - (columns - 1) / 2f) * 1.28f,
                -1f + (index / columns) * 1.85f, normalizeSlot(machine.slot).ifBlank { (index + 1).toString() }, machine.kind == "dryer")
        }
    }

    fun pick(ray: Ray, availableSlots: Set<String> = slots.map { it.slot }.toSet()): String? =
        pick(ray, slots.filter { it.slot in availableSlots })

    fun pick(ray: Ray, positions: List<RoomSlot>): String? =
        positions.asSequence()
            .mapNotNull { slot -> slot.intersection(ray)?.let { slot.slot to it } }
            .minByOrNull { it.second }?.first

    fun screenRay(x: Float, y: Float, width: Int, height: Int, eye: Vec3, target: Vec3, fovDegrees: Double): Ray {
        val forward = (target - eye).normalized()
        val right = forward.cross(Vec3(0.0, 1.0, 0.0)).normalized()
        val up = right.cross(forward).normalized()
        val halfHeight = tan(Math.toRadians(fovDegrees) / 2)
        val aspect = width.toDouble() / max(height, 1)
        val nx = (2 * x / max(width, 1) - 1) * halfHeight * aspect
        val ny = (1 - 2 * y / max(height, 1)) * halfHeight
        return Ray(eye, (forward + right * nx + up * ny).normalized())
    }
}

internal enum class RoomMaterial { PAINT, ENAMEL, METAL, STEEL, DRUM, CLOTH, GLASS, GLOW }
internal data class MeshData(val positions: FloatArray, val normals: FloatArray, val colors: FloatArray, val indices: IntArray,
                             val uv: FloatArray? = null) {
    val vertexCount get() = positions.size / 3
}

internal object RoomUtilityLayout {
    const val noticeCenterY = 2.02f
    const val noticeHeight = .56f
    const val dosingCenterY = 1.52f
    const val dosingHeight = .17f
    const val faucetWallX = -2.015f
    const val faucetZ = 3.15f
    val faucetLever = Vec3(faucetWallX.toDouble() + .074, 1.112, faucetZ.toDouble())
    val faucetSpout = Vec3(faucetWallX.toDouble() + .125, 1.035, faucetZ.toDouble())
    const val liuyuanWindowCenter = .58f
    const val liuyuanRearWall = -2.33f
    const val liuyuanWindowWidth = 1.24f
    const val liuyuanWindowSill = 1.03f
    const val liuyuanWindowTop = 2.22f
}

/** Shared geometry is merged by material. No network models or per-frame mesh allocations. */
internal object RoomGeometry {
    fun environment(extraDepth: Float = 0f): Map<RoomMaterial, MeshData> {
        val paint = MeshBuilder()
        val metal = MeshBuilder()
        val glow = MeshBuilder()
        val wall = rgb(0xBCAC88)
        val tile = rgb(0xAC966E)
        val frame = rgb(0x101418)
        val pipe = rgb(0x8A98A5)
        val end = 4.42f + extraDepth
        val depth = 6.52f + extraDepth
        val center = 1.16f + extraDepth / 2
        paint.box(0f, -.055f, center, 4.1f, .11f, depth, tile)
        for (i in -4..4) paint.box(i * .5f, .004f, center, .008f, .005f, depth, rgb(0x786949))
        for (i in 0..(depth / .5f).toInt()) paint.box(0f, .005f, -2.1f + i * .5f, 4.1f, .005f, .008f, rgb(0x786949))
        // Tile walls with a cutaway toward the entrance. The aisle remains visible
        // from all allowed camera angles; no transparent full-room overdraw.
        for (side in listOf(-1f, 1f)) {
            val x = side * 2.05
            val points = listOf(Vec3(x, 0.0, -2.1), Vec3(x, 0.0, end.toDouble()),
                Vec3(x, 2.6, end.toDouble()), Vec3(x, 2.6, -2.1))
            val ordered = if (side < 0) points.reversed() else points
            paint.face(ordered[0], ordered[1], ordered[2], ordered[3], wall)
            for (i in 0..(depth / .3f).toInt()) paint.box(side * 2.011f, 1.3f, -2.1f + i * .3f, .008f, 2.6f, .006f, rgb(0x8C8068))
            for (row in 1..8) paint.box(side * 2.009f, row * .3f, center, .008f, .006f, depth, rgb(0x8C8068))
            metal.box(side * 1.97f, .16f, center, .025f, .06f, depth, pipe)
            metal.box(side * 1.97f, 1.2f, .55f, .025f, .035f, 5.15f, pipe)
        }
        // Ceiling and the two warm-white grid lamps use exactly the Web positions.
        paint.face(Vec3(-2.05, 2.7, -2.1), Vec3(2.05, 2.7, -2.1),
            Vec3(2.05, 2.7, end.toDouble()), Vec3(-2.05, 2.7, end.toDouble()), rgb(0x4A4E56))
        for (x in listOf(-.85f, .85f)) {
            metal.box(x, 2.63f, .6f, .36f, .06f, 1.3f, rgb(0x3A4048))
            glow.box(x, 2.595f, .6f, .29f, .02f, 1.2f, rgb(0xFFF4E2))
        }
        // Rear wall assembled around two 1.35 × 1.3m windows, not a row of
        // arbitrary display windows. The recess and handles remain real geometry.
        paint.box(0f, .425f, -2.1f, 4.1f, .85f, .07f, wall)
        paint.box(0f, 2.375f, -2.1f, 4.1f, .45f, .07f, wall)
        paint.box(0f, 1.5f, -2.1f, .34f, 1.3f, .07f, wall)
        for (side in listOf(-1f, 1f)) {
            val x = side * .845f
            paint.box(side * 1.785f, 1.5f, -2.1f, .53f, 1.3f, .07f, wall)
            glow.box(x, 1.5f, -2.115f, 1.29f, 1.22f, .025f, rgb(0xA7C7DA))
            for (dy in listOf(-.65f, .65f)) metal.box(x, 1.5f + dy, -2.032f, 1.35f, .06f, .06f, frame)
            for (dx in listOf(-.645f, .645f)) metal.box(x + dx, 1.5f, -2.03f, .045f, 1.3f, .06f, frame)
        }
        paint.box(0f, .79f, -1.99f, 3.28f, .06f, .14f, rgb(0x726452))
        // Open door, entrance piers, breaker and the opposite hall doorway.
        for (side in listOf(-1f, 1f)) {
            paint.box(side * 1.6f, 1.3f, end - .07f, .9f, 2.6f, .10f, wall)
            metal.box(side * .84f, 1.2f, end - .07f, .06f, 2.4f, .08f, rgb(0xB4A697))
        }
        metal.box(0f, 2.36f, end - .07f, 1.74f, .08f, .1f, rgb(0xB4A697))
        paint.box(-1.38f, 1.15f, end + .40f, 1.12f, 2.26f, .06f, rgb(0x806044))
        // One-sided hall backdrop stays visible looking outward, never from
        // behind the doorway camera on a narrow portrait display.
        paint.face(Vec3(1.05, 0.0, end + .95), Vec3(-1.05, 0.0, end + .95),
            Vec3(-1.05, 2.6, end + .95), Vec3(1.05, 2.6, end + .95), rgb(0xD9D6CF))
        paint.face(Vec3(.45, 0.0, end + .91), Vec3(-.45, 0.0, end + .91),
            Vec3(-.45, 2.2, end + .91), Vec3(.45, 2.2, end + .91), rgb(0x775A3D))
        glow.box(0f, .011f, end - .12f, 2.6f, .012f, .08f, rgb(0x22C55E))
        paint.box(1.62f, 1.5f, 3.95f, .56f, .24f, .1f, rgb(0xB4BAC2))
        for (i in 0..4) metal.box(1.42f + i * .1f, 1.5f, 3.88f, .055f, .10f, .035f, rgb(0x252C32))
        // Water boiler by the left entrance, display/card reader, dispensing recess.
        paint.box(-1.55f, .76f, 4.02f, .42f, 1.52f, .38f, rgb(0x252B32))
        glow.box(-1.33f, 1.42f, 4.02f, .02f, .13f, .23f, rgb(0x84C1D7))
        paint.box(-1.325f, 1.2f, 4.02f, .025f, .16f, .15f, rgb(0x536270))
        paint.box(-1.325f, .69f, 4.02f, .025f, .42f, .29f, rgb(0x11171D))
        metal.box(-1.295f, .89f, 4.02f, .12f, .027f, .035f, rgb(0xB7BEC5))
        metal.box(-1.29f, .43f, 4.02f, .14f, .035f, .32f, rgb(0x9DA6B0))
        val spareTap = MeshBuilder().apply { spareFaucet(1.08f) }.build()
        metal.append(spareTap, RoomSlot("spare-tap", RoomUtilityLayout.faucetWallX, RoomUtilityLayout.faucetZ, yaw = (Math.PI / 2).toFloat()))
        // Waste bin by the entrance.
        metal.cylinder(-1.02f, .17f, 3.66f, .13f, .34f, rgb(0x37414A), axisZ = false, segments = 16)
        // Long notice text belongs to the native detail sheet, not a 3D texture.
        for (z in listOf(.32f, .84f)) {
            metal.box(-1.99f, RoomUtilityLayout.noticeCenterY, z, .035f, RoomUtilityLayout.noticeHeight, .46f, rgb(0x3A2F22))
            paint.box(-1.964f, RoomUtilityLayout.noticeCenterY, z, .012f, .50f, .42f, rgb(0xF2EDE0))
            paint.box(-1.952f, 2.20f, z, .008f, .032f, .28f, rgb(0x8A4B1F))
            for (line in 0..4) metal.box(-1.952f, 2.10f - line * .067f, z, .008f, .009f, .30f - line * .018f, rgb(0x66717A))
        }
        for (x in listOf(1.36f, 1.88f)) for (z in listOf(3.56f, 3.88f)) metal.box(x, .39f, z, .025f, .78f, .025f, pipe)
        for (y in listOf(.13f, .39f, .65f)) for (i in 0..4) metal.box(1.62f, y, 3.56f + i * .08f, .55f, .016f, .018f, pipe)
        for (i in 0..3) paint.ellipsoid(1.44f + (i % 2) * .24f, .19f + (i / 2) * .26f, 3.70f, .085f, .045f, .14f, rgb(if (i % 2 == 0) 0xC9C5B8 else 0x4C5966))
        return mapOf(RoomMaterial.PAINT to paint.build(), RoomMaterial.METAL to metal.build(), RoomMaterial.GLOW to glow.build())
    }

    fun machineBodies(positions: List<RoomSlot> = RoomLayout.slots): Map<RoomMaterial, MeshData> {
        val paint = MeshBuilder()
        val metal = MeshBuilder()
        val steel = MeshBuilder()
        val drums = MeshBuilder(textured = true)
        for (slot in positions) {
            val body = MeshBuilder()
            val detail = MeshBuilder()
            val paddles = MeshBuilder()
            val height = if (slot.dryer) 1.02f else .95f
            val radius = if (slot.dryer) .23f else .205f
            val enamel = rgb(if (slot.dryer) 0x3B4757 else 0x27313F)
            // The cabinet stays open behind the porthole, all the way to the drum.
            body.beveledBox(0f, height / 2 + .025f, 0f, .68f, height - .05f, .65f, .018f, enamel, front = false)
            body.beveledBox(0f, height + .006f, -.005f, .69f, .045f, .67f, .012f, rgb(if (slot.dryer) 0x475464 else 0x35404F))
            body.panelWithHole(-.336f, .336f, .052f, height - .006f, 0f, .53f, radius + .019f, .325f, enamel)
            body.beveledBox(0f, .105f, .326f, .63f, .13f, .035f, .008f, enamel)
            body.beveledBox(0f, height - .102f, .327f, .635f, .154f, .045f, .009f, rgb(0x141B25))

            // Recognisable controls: detergent drawer, rotary program dial,
            // recessed display and a separate start button. No invented countdown.
            body.beveledBox(-.218f, height - .102f, .356f, .155f, .066f, .019f, .005f, rgb(0x42505C))
            body.box(-.218f, height - .105f, .369f, .123f, .004f, .006f, rgb(0x74838B))
            detail.cylinder(-.045f, height - .102f, .364f, .044f, .031f, rgb(0xAEBAC1), segments = 24)
            body.cylinder(-.045f, height - .102f, .383f, .034f, .007f, rgb(0xE4E8E7), segments = 24)
            body.box(-.045f, height - .077f, .389f, .004f, .014f, .006f, rgb(0x44515C))
            body.beveledBox(.123f, height - .101f, .356f, .191f, .072f, .017f, .005f,
                rgb(0x182A34))
            body.cylinder(.267f, height - .101f, .361f, .021f, .018f, rgb(0x697C85), segments = 16)

            val drum = MeshBuilder(textured = true).apply { drumInterior(radius) }.build()
            drums.append(drum, slot)
            body.tube(0f, .53f, .313f, radius - .007f, .035f, rgb(0x28343B), segments = 48)
            body.annulus(0f, .53f, .329f, radius - .010f, radius + .024f, rgb(0x28343B), segments = 48)
            paddles.annulus(0f, .53f, .334f, radius + .004f, radius + .019f, rgb(0x9AA7AD), segments = 48)
            val wall = radius - .006f
            for (blade in 0..2) {
                val a = (blade + .25) * Math.PI * 2 / 3
                paddles.drumPaddle(Vec3(cos(a) * wall, .53f + sin(a) * wall, .21), a, rgb(0xA1B0B7))
            }
            // Feet, inset plinth and washer filter cap / dryer lint ventilation.
            body.box(0f, .037f, .015f, .59f, .035f, .57f, rgb(0x26363E))
            for (dx in listOf(-.26f, .26f)) for (dz in listOf(-.22f, .22f))
                detail.cylinder(dx, .026f, dz, .025f, .046f, rgb(0x36434C), axisZ = false, segments = 8)
            if (slot.dryer) {
                for (row in 0..3) for (column in 0..7)
                    body.box(-.245f + column * .07f, .075f + row * .022f, .349f, .047f, .005f, .006f, rgb(0x687C85))
            } else {
                body.cylinder(.231f, .105f, .349f, .037f, .008f, rgb(0xAFBEC3), segments = 24)
                body.cylinder(.231f, .105f, .356f, .028f, .006f, enamel, segments = 24)
                body.box(-.078f, .105f, .35f, .28f, .005f, .005f, rgb(0xBCC7C9))
            }
            // Readable physical slot numbers sit on the drawer front, clear of
            // the door and pipes. Merge them into this static material batch.
            body.append(RoomNumberPlate.mesh(slot), RoomSlot("decal", 0f, 0f))
            // The Web room places dosing equipment and utility lines behind each
            // washer. Keep static details batched across all machines.
            body.coveredSocket(.29f, 1.57f, -.57f)
            detail.wallCable(.29f, 1.509f, -.525f)
            if (!slot.dryer) {
                // Same black dosing box and blue/green detergent containers as
                // the Web. Opaque tinted plastic avoids transparent overdraw.
                body.beveledBox(0f, RoomUtilityLayout.dosingCenterY, -.53f, .38f, RoomUtilityLayout.dosingHeight, .14f, .008f, rgb(0x14181F))
                val bottleTop = RoomUtilityLayout.dosingCenterY - RoomUtilityLayout.dosingHeight / 2
                for ((x, color) in listOf(-.078f to 0x3F8FD2, .078f to 0x3FAE86)) {
                    body.beveledBox(x, bottleTop - .15f, -.53f, .145f, .30f, .15f, .012f, rgb(color))
                    body.box(x, bottleTop - .022f, -.53f, .085f, .045f, .085f, rgb(0xE8EEF5))
                    body.box(x, bottleTop - .15f, -.449f, .092f, .075f, .006f, rgb(0xE5EEF0))
                }
                body.box(.12f, 1.55f, -.454f, .018f, .018f, .008f, rgb(0x4ADE80))
                detail.box(0f, bottleTop - .312f, -.53f, .33f, .018f, .20f, rgb(0x8B98A6))
                detail.washerValve(-.29f, 1.43f, -.575f)
                detail.hoseToCabinet(-.29f, 1.354f, -.475f, rgb(0x386B85))
                detail.hoseToCabinet(.115f, bottleTop - .30f, -.51f, rgb(0x7CA0A4))
            } else {
                for (i in 0..4) detail.box(-.14f + i * .07f, height + .048f, -.13f, .025f, .012f, .20f, rgb(0x6D7A83))
                detail.box(0f, .55f, -.42f, .07f, .7f, .07f, rgb(0x8694A1))
            }
            paint.append(body.build(), slot)
            metal.append(detail.build(), slot)
            steel.append(paddles.build(), slot)
        }
        return mapOf(RoomMaterial.ENAMEL to paint.build(), RoomMaterial.METAL to metal.build(),
            RoomMaterial.STEEL to steel.build(), RoomMaterial.DRUM to drums.build())
    }

    /** Narrow, single-row laundry room with the two-panel window on the rear wall. */
    fun liuyuanEnvironment(): Map<RoomMaterial, MeshData> {
        val paint = MeshBuilder()
        val metal = MeshBuilder()
        val glow = MeshBuilder()
        val wall = rgb(0xBCAC88)
        val floor = rgb(0xAC966E)
        val grout = rgb(0x786949)
        val wallGrout = rgb(0x8C8068)
        val frame = rgb(0x101418)
        val width = 3.44f
        val depth = 5.94f
        val back = RoomUtilityLayout.liuyuanRearWall
        val entrance = back + depth
        val center = back + depth / 2
        paint.box(0f, -.053f, center, width, .10f, depth, floor)
        for (column in -3..3) paint.box(column * .45f, -.001f, center, .007f, .005f, depth, grout)
        for (row in 1..13) paint.box(0f, .001f, back + row * .45f, width, .004f, .007f, grout)
        for (side in listOf(-1, 1)) {
            val x = side * width / 2
            val corners = listOf(Vec3(x.toDouble(), 0.0, back.toDouble()), Vec3(x.toDouble(), 0.0, entrance.toDouble()),
                Vec3(x.toDouble(), 2.56, entrance.toDouble()), Vec3(x.toDouble(), 2.56, back.toDouble()))
            val faces = if (side < 0) corners.reversed() else corners
            paint.face(faces[0], faces[1], faces[2], faces[3], wall)
            for (row in 1..5) paint.box(x - side * .008f, .43f * row, center, .005f, .006f, depth, wallGrout)
            for (column in 1..10) paint.box(x - side * .009f, 1.28f, back + .55f * column, .005f, 2.56f, .006f, wallGrout)
            paint.box(x - side * .016f, .076f, center, .027f, .15f, depth, rgb(0xBAAF9D))
        }
        paint.face(Vec3(-1.72, 2.59, back.toDouble()), Vec3(1.72, 2.59, back.toDouble()),
            Vec3(1.72, 2.59, entrance.toDouble()), Vec3(-1.72, 2.59, entrance.toDouble()), rgb(0x4A4E56))
        for (z in listOf(.14f, 2.13f)) {
            paint.box(.14f, 2.545f, z, .56f, .05f, .39f, rgb(0x3A4048))
            glow.box(.14f, 2.515f, z, .47f, .015f, .30f, rgb(0xFFF4E2))
        }

        val windowCenter = RoomUtilityLayout.liuyuanWindowCenter
        val windowWidth = RoomUtilityLayout.liuyuanWindowWidth
        val sill = RoomUtilityLayout.liuyuanWindowSill
        val top = RoomUtilityLayout.liuyuanWindowTop
        val mid = (sill + top) / 2
        val windowLeft = windowCenter - windowWidth / 2
        val windowRight = windowCenter + windowWidth / 2
        paint.box(0f, sill / 2, back, width, sill, .09f, wall)
        paint.box(0f, (top + 2.56f) / 2, back, width, 2.56f - top, .09f, wall)
        paint.box((windowLeft - width / 2) / 2, mid, back, windowLeft + width / 2, top - sill, .09f, wall)
        paint.box((windowRight + width / 2) / 2, mid, back, width / 2 - windowRight, top - sill, .09f, wall)
        paint.box(windowCenter, sill - .014f, back + .06f, 1.37f, .06f, .19f, rgb(0xD5CDBD))
        glow.box(windowCenter, mid, back - .018f, windowWidth - .03f, top - sill - .04f, .018f, rgb(0xB7D3D4))
        for (offset in listOf(-.38f, .12f, .42f)) {
            glow.box(windowCenter + offset, mid - .21f, back - .002f, .18f, .39f, .009f, rgb(0x9CBEB2))
        }
        for (x in listOf(windowLeft, windowRight)) metal.box(x, mid, back + .04f, .061f, top - sill, .055f, frame)
        for (y in listOf(sill, top)) metal.box(windowCenter, y, back + .04f, windowWidth + .05f, .046f, .055f, frame)

        // Two practical notices sit above, not behind, the dispenser row.
        for ((z, heading) in listOf(.24f to 0x71647C, -.28f to 0x9B744B)) {
            paint.box(-1.692f, 2.025f, z, .025f, .49f, .43f, rgb(0x8D8274))
            paint.box(-1.676f, 2.025f, z, .009f, .445f, .382f, rgb(0xECE5D8))
            paint.box(-1.668f, 2.17f, z, .005f, .043f, .275f, rgb(heading))
            for (line in 0..4) paint.box(-1.668f, 2.09f - line * .054f, z, .005f, .009f, .27f - line * .016f, rgb(0xA29A8D))
        }
        return mapOf(RoomMaterial.PAINT to paint.build(), RoomMaterial.METAL to metal.build(), RoomMaterial.GLOW to glow.build())
    }

    fun status(slot: RoomSlot, state: RoomMachineState): MeshData {
        val color = when (state) {
            RoomMachineState.IDLE -> 0x22C55E
            RoomMachineState.RUNNING -> 0xF59E0B
            RoomMachineState.FINISHING -> 0xE2BD68
            RoomMachineState.REVIEW, RoomMachineState.AWAITING_PICKUP -> 0xF97316
            RoomMachineState.FAULT -> 0xEF4444
            RoomMachineState.UNKNOWN -> 0x6B7280
        }
        val radius = if (slot.dryer) .23f else .205f
        val local = MeshBuilder().apply {
            annulus(0f, .53f, .338f, radius + .014f, radius + .023f, rgb(color), segments = 48)
            if (state == RoomMachineState.FAULT) for (angle in listOf(-.7854f, .7854f)) {
                polygon(listOf(-.14f to -.015f, .14f to -.015f, .14f to .015f, -.14f to .015f)
                    .map { (x, y) -> (x * cos(angle) - y * sin(angle)) to (.53f + x * sin(angle) + y * cos(angle)) }, .402f, rgb(color))
            }
        }.build()
        return MeshBuilder().apply { append(local, slot) }.build()
    }

    /** Three overlapping pieces with shaped sleeves, fabric folds and stitched hems. */
    private val garmentPile by lazy(::buildGarments)

    @Suppress("UNUSED_PARAMETER")
    fun garments(slotIndex: Int): MeshData = garmentPile

    private fun buildGarments(): MeshData {
        val shirt = listOf(-.24f to .53f, -.45f to .48f, -.58f to .39f, -.75f to .16f, -.77f to .09f,
            -.58f to -.035f, -.53f to -.025f, -.38f to .12f, -.36f to -.19f, -.41f to -.46f, -.38f to -.51f,
            -.13f to -.535f, .14f to -.50f, .38f to -.52f, .42f to -.47f, .38f to -.19f, .39f to .16f,
            .54f to .004f, .61f to .011f, .76f to .15f, .72f to .21f, .56f to .42f, .40f to .48f, .24f to .53f,
            .19f to .43f, .11f to .38f, 0f to .36f, -.11f to .38f, -.19f to .43f)
        val trousers = listOf(-.37f to .51f, -.41f to .26f, -.43f to -.19f, -.40f to -.49f,
            -.35f to -.53f, -.13f to -.55f, -.09f to -.49f, -.05f to -.21f, .0f to .048f, .055f to -.20f,
            .13f to -.51f, .19f to -.54f, .40f to -.50f, .43f to -.46f, .40f to -.14f, .39f to .23f, .38f to .51f)
        val pile = MeshBuilder()
        fun easedOutline(points: List<Pair<Float, Float>>) = points.flatMapIndexed { index, corner ->
            val before = points[(index + points.lastIndex) % points.size]
            val after = points[(index + 1) % points.size]
            val entry = mix(corner, before, .19f)
            val exit = mix(corner, after, .19f)
            listOf(entry, mix(mix(entry, corner, .5f), mix(corner, exit, .5f), .5f), exit)
        }
        val shirtCut = easedOutline(shirt)
        val trouserCut = easedOutline(trousers)
        fun piece(outline: List<Pair<Float, Float>>, color: Int, x: Float, y: Float, z: Float,
                  sx: Float, sy: Float, sz: Float, angle: Float) {
            val flat = MeshBuilder().apply { polygon(outline, 0f, rgb(color)) }.build()
            val tint = rgb(color)
            fun point(at: Pair<Float, Float>, lift: Float = 0f): Vec3 {
                val (ox, oy) = at
                val px = ox * sx; val py = oy * sy
                val fold = .044f * sin(ox * 5 + oy * 1.6f) + .030f * sin(oy * 6 - ox * 4) +
                    .010f * cos(ox * 12 + oy * 5) + .018f * (1 - ox * ox - oy * oy)
                return Vec3((x + px * cos(angle) - py * sin(angle)).toDouble(),
                    (y + px * sin(angle) + py * cos(angle)).toDouble(),
                    (z + fold * sz + lift).toDouble())
            }
            fun outlinePoint(index: Int) = flat.positions[index * 3] to flat.positions[index * 3 + 1]
            fun midpoint(a: Pair<Float, Float>, b: Pair<Float, Float>) = (a.first + b.first) / 2 to (a.second + b.second) / 2
            fun fold(a: Pair<Float, Float>, b: Pair<Float, Float>, c: Pair<Float, Float>) {
                fun surface(at: Pair<Float, Float>): SurfaceVertex {
                    val (ox, oy) = at
                    val along = point((ox + .001f) to oy) - point((ox - .001f) to oy)
                    val across = point(ox to (oy + .001f)) - point(ox to (oy - .001f))
                    val shade = .92f + .063f * cos(ox * 7 + oy * 1.4f) + .023f * cos(oy * 8 - ox * 3)
                    return SurfaceVertex(point(at), along.cross(across).normalized(),
                        floatArrayOf(tint[0] * shade, tint[1] * shade, tint[2] * shade, 1f))
                }
                pile.smoothTriangle(surface(a), surface(b), surface(c))
            }
            for (i in flat.indices.indices step 3) {
                val a = outlinePoint(flat.indices[i]); val b = outlinePoint(flat.indices[i + 1]); val c = outlinePoint(flat.indices[i + 2])
                val ab = midpoint(a, b); val bc = midpoint(b, c); val ca = midpoint(c, a)
                fold(a, ab, ca); fold(ab, b, bc); fold(ca, bc, c); fold(ab, bc, ca)
            }
            val stitch = floatArrayOf(tint[0] * .76f, tint[1] * .76f, tint[2] * .76f, 1f)
            val seams = if (outline === shirtCut) listOf(
                listOf(-.215f to .468f, -.16f to .389f, -.08f to .355f, .0f to .344f, .08f to .355f, .16f to .389f, .215f to .468f),
                listOf(-.36f to -.47f, -.12f to -.491f, .15f to -.46f, .37f to -.477f),
                listOf(-.72f to .119f, -.60f to .037f, -.56f to .029f),
                listOf(.55f to .062f, .60f to .069f, .70f to .155f),
            ) else listOf(listOf(-.35f to .461f, -.05f to .453f, .35f to .461f),
                listOf(-.025f to .435f, -.037f to .313f, -.021f to .242f))
            for (seam in seams) for ((a, b) in seam.zipWithNext()) {
                val ap = a.first to (a.second + .013f); val bp = b.first to (b.second + .013f)
                pile.face(point(a, .011f), point(b, .011f), point(bp, .011f), point(ap, .011f), stitch)
            }
        }
        piece(trouserCut, 0x537BA6, -.31f, -.31f, -.035f, .7f, .85f, .65f, -.35f)
        piece(shirtCut, 0xC68A7E, .4f, -.1f, -.018f, .6f, .7f, .7f, .45f)
        piece(shirtCut, 0xF0EEE4, 0f, .12f, .045f, 1.05f, 1.05f, .75f, -.12f)
        return pile.build()
    }

    private fun mix(a: Pair<Float, Float>, b: Pair<Float, Float>, t: Float) =
        (a.first * (1f - t) + b.first * t) to (a.second * (1f - t) + b.second * t)

    /** Vertices relative to the hinge; opening changes only a native transform. */
    fun door(slot: RoomSlot): MeshData = MeshBuilder().apply {
        val radius = if (slot.dryer) .23f else .205f
        val x = radius * .95f
        torus(x, 0f, 0f, radius + .012f, .027f, rgb(0xC0CBD1))
        annulus(x, 0f, .028f, radius - .028f, radius + .006f, rgb(0x233740), segments = 40)
        torusArc(x, 0f, .031f, radius - .025f, .009f, 0f, (Math.PI * 2).toFloat(), rgb(0x596E79), segments = 40)
        beveledBox(x + radius + .012f, 0f, .024f, .043f, .112f, .052f, .008f, rgb(0x354C59))
        box(-.017f, -.052f, -.006f, .028f, .055f, .049f, rgb(0x8C9EA6))
        box(-.017f, .052f, -.006f, .028f, .055f, .049f, rgb(0x8C9EA6))
    }.build()

    fun doorGlass(slot: RoomSlot): MeshData = MeshBuilder().apply {
        val radius = if (slot.dryer) .23f else .205f
        glassDome(radius * .95f, radius - .026f)
    }.build()

    fun queueBuckets(slot: RoomSlot, count: Int): MeshData = MeshBuilder().apply {
        for (i in 0 until count.coerceIn(0, 3)) {
            val x = -.28f + i * .24f
            cylinder(x, .055f, .62f, .085f, .11f, rgb(listOf(0x3F8FD2, 0xD26A8A, 0x4FAE86)[i]), axisZ = false, segments = 14)
            cylinder(x, .11f, .62f, .087f, .008f, rgb(0xE8EDF3), axisZ = false, segments = 20)
            ellipsoid(x, .12f, .62f, .067f, .028f, .08f, rgb(if (i % 2 == 0) 0xE6E2D9 else 0x859CAE))
        }
    }.build().let { local -> MeshBuilder().apply { append(local, slot) }.build() }

    fun water(slot: RoomSlot): MeshData = MeshBuilder().apply {
        val radius = .205f * .82f
        val outline = (0..20).map { i ->
            val angle = Math.PI + i * Math.PI / 20
            (cos(angle) * radius).toFloat() to (.53f + sin(angle).toFloat() * radius)
        }
        polygon(outline, .204f, rgb(0x4E8EA4))
    }.build().let { local -> MeshBuilder().apply { append(local, slot) }.build() }

    fun windowSash(index: Int): MeshData = windowSash(RoomInteractions.windows(RoomScene.GUIYUAN)[index])

    fun windowSash(window: RoomWindow): MeshData = MeshBuilder().apply {
        val direction = window.direction
        val width = window.width
        val halfHeight = window.height / 2
        val x = direction * width / 2
        for (y in listOf(-halfHeight, halfHeight)) box(x, y, 0f, width, .035f, .035f, rgb(0x272F36))
        for (dx in listOf(0f, direction * width)) box(dx, 0f, 0f, .028f, window.height, .035f, rgb(0x272F36))
        box(window.handleX, 0f, .035f, .025f, .15f, .03f, rgb(0xD5DEE8))
        box(x, .15f, -.012f, width - .05f, .012f, .012f, rgb(0xA7C7DA))
    }.build()

    fun windowPane(window: RoomWindow): MeshData = MeshBuilder().apply {
        val near = window.direction * .014
        val far = window.direction * (window.width - .014)
        val bottom = -window.height / 2.0 + .017
        val top = -bottom
        val color = rgb(0xB3CDD1)
        val left = min(near, far)
        val right = max(near, far)
        face(Vec3(left, bottom, 0.0), Vec3(right, bottom, 0.0), Vec3(right, top, 0.0), Vec3(left, top, 0.0), color)
    }.build()

    fun faucetWater(): MeshData = MeshBuilder().apply {
        cylinder(0f, -.508f, 0f, .009f, 1.018f, rgb(0x9EC9D4), axisZ = false, segments = 8)
    }.build()

    fun faucetSplash(): MeshData = MeshBuilder().apply {
        cylinder(0f, .019f, 0f, .063f, .004f, rgb(0x83AFBF), axisZ = false, segments = 14)
    }.build()

    fun faucetHandle(): MeshData = MeshBuilder().apply {
        cylinder(0f, .015f, 0f, .016f, .022f, rgb(0x68777F), axisZ = false, segments = 12)
        beveledBox(.013f, .025f, 0f, .058f, .012f, .019f, .005f, rgb(0x427A96))
    }.build()

    internal fun rgb(color: Int) = floatArrayOf(
        ((color shr 16) and 255) / 255f, ((color shr 8) and 255) / 255f, (color and 255) / 255f, 1f,
    )
}

internal data class SurfaceVertex(val point: Vec3, val normal: Vec3, val color: FloatArray)

internal class MeshBuilder(textured: Boolean = false) {
    private val positions = ArrayList<Float>()
    private val normals = ArrayList<Float>()
    private val colors = ArrayList<Float>()
    private val indices = ArrayList<Int>()
    private val uvs = if (textured) ArrayList<Float>() else null

    private fun vertex(point: Vec3, normal: Vec3, color: FloatArray, u: Float = 0f, v: Float = 0f): Int {
        val index = positions.size / 3
        positions.add(point.x.toFloat()); positions.add(point.y.toFloat()); positions.add(point.z.toFloat())
        normals.add(normal.x.toFloat()); normals.add(normal.y.toFloat()); normals.add(normal.z.toFloat())
        color.forEach(colors::add)
        uvs?.let { it.add(u); it.add(v) }
        return index
    }

    private fun quad(a: Vec3, b: Vec3, c: Vec3, d: Vec3, color: FloatArray) {
        val normal = (b - a).cross(c - a).normalized()
        val base = vertex(a, normal, color)
        vertex(b, normal, color); vertex(c, normal, color); vertex(d, normal, color)
        indices.addAll(listOf(base, base + 1, base + 2, base, base + 2, base + 3))
    }

    fun face(a: Vec3, b: Vec3, c: Vec3, d: Vec3, color: FloatArray) = quad(a, b, c, d, color)

    fun smoothTriangle(a: SurfaceVertex, b: SurfaceVertex, c: SurfaceVertex) {
        for (corner in listOf(a, b, c)) indices.add(vertex(corner.point, corner.normal, corner.color))
    }

    fun spareFaucet(y: Float) {
        val chrome = RoomGeometry.rgb(0xB9C5CA)
        val darkMetal = RoomGeometry.rgb(0x68777F)
        cylinder(0f, y, .009f, .034f, .016f, chrome, segments = 16)
        cylinder(0f, y, .041f, .018f, .053f, chrome, segments = 12)
        cylinder(0f, y, .086f, .023f, .045f, chrome, segments = 12)
        ellipsoid(0f, y - .008f, .119f, .019f, .019f, .025f, chrome, turns = 8, bands = 4)
        cylinder(0f, y - .029f, .125f, .014f, .033f, chrome, axisZ = false, segments = 12)
        cylinder(0f, y - .045f, .125f, .009f, .002f, darkMetal, axisZ = false, segments = 10)
        cylinder(0f, y + .028f, .074f, .012f, .035f, chrome, axisZ = false, segments = 8)
    }

    fun washerValve(x: Float, y: Float, wallZ: Float) {
        val chrome = RoomGeometry.rgb(0xB8C3C7)
        val nut = RoomGeometry.rgb(0x8F9A9C)
        val outlet = wallZ + .10f
        cylinder(x, y, wallZ + .01f, .036f, .019f, chrome, segments = 16)
        cylinder(x, y, wallZ + .045f, .018f, .054f, nut, segments = 6)
        cylinder(x, y, wallZ + .083f, .024f, .049f, chrome, segments = 12)
        cylinder(x, y - .026f, outlet, .015f, .04f, chrome, axisZ = false, segments = 10)
        cylinder(x, y - .055f, outlet, .021f, .024f, nut, axisZ = false, segments = 6)
        cylinder(x, y - .070f, outlet, .017f, .012f, chrome, axisZ = false, segments = 10)
        cylinder(x, y + .007f, wallZ + .114f, .011f, .017f, nut, segments = 8)
        beveledBox(x + .026f, y + .007f, wallZ + .125f, .076f, .018f, .017f, .006f, RoomGeometry.rgb(0x337CA2))
    }

    fun hoseToCabinet(x: Float, top: Float, wallZ: Float, color: FloatArray) {
        val bottom = .94f
        cylinder(x, (top + bottom) / 2, wallZ, .011f, top - bottom, color, axisZ = false, segments = 8)
        ellipsoid(x, bottom, wallZ, .011f, .011f, .011f, color, turns = 6, bands = 4)
        cylinder(x, bottom, (wallZ - .30f) / 2, .011f, -.30f - wallZ, color, segments = 8)
    }

    fun coveredSocket(x: Float, y: Float, wallZ: Float) {
        val white = RoomGeometry.rgb(0xE4E9E8)
        val rim = RoomGeometry.rgb(0xC4CCCD)
        val cover = RoomGeometry.rgb(0xA2B2B9)
        beveledBox(x, y, wallZ + .013f, .124f, .126f, .030f, .010f, white)
        box(x, y + .057f, wallZ + .038f, .105f, .014f, .042f, rim)
        for (side in listOf(-1f, 1f)) {
            box(x + side * .052f, y, wallZ + .039f, .012f, .108f, .044f, rim)
            box(x + side * .035f, y - .054f, wallZ + .038f, .035f, .017f, .042f, rim)
            beveledBox(x + side * .029f, y + .065f, wallZ + .046f, .026f, .012f, .026f, .005f, white)
        }
        beveledBox(x, y + .007f, wallZ + .064f, .105f, .107f, .013f, .009f, cover)
        beveledBox(x, y - .044f, wallZ + .071f, .031f, .014f, .014f, .004f, white)
        box(x, y - .057f, wallZ + .045f, .020f, .012f, .022f, RoomGeometry.rgb(0x41484C))
    }

    fun wallCable(x: Float, top: Float, wallZ: Float) {
        val black = RoomGeometry.rgb(0x343B40)
        cylinder(x, (top + .96f) / 2, wallZ, .006f, top - .96f, black, axisZ = false, segments = 6)
        cylinder(x, .96f, (wallZ - .31f) / 2, .006f, -.31f - wallZ, black, segments = 6)
    }

    fun box(x: Float, y: Float, z: Float, width: Float, height: Float, depth: Float, color: FloatArray) {
        val a = Vec3((x-width/2).toDouble(), (y-height/2).toDouble(), (z-depth/2).toDouble())
        val b = Vec3((x+width/2).toDouble(), (y+height/2).toDouble(), (z+depth/2).toDouble())
        quad(Vec3(a.x,a.y,b.z),Vec3(b.x,a.y,b.z),Vec3(b.x,b.y,b.z),Vec3(a.x,b.y,b.z),color)
        quad(Vec3(b.x,a.y,a.z),Vec3(a.x,a.y,a.z),Vec3(a.x,b.y,a.z),Vec3(b.x,b.y,a.z),color)
        quad(Vec3(a.x,b.y,b.z),Vec3(b.x,b.y,b.z),Vec3(b.x,b.y,a.z),Vec3(a.x,b.y,a.z),color)
        quad(Vec3(a.x,a.y,a.z),Vec3(b.x,a.y,a.z),Vec3(b.x,a.y,b.z),Vec3(a.x,a.y,b.z),color)
        quad(Vec3(b.x,a.y,b.z),Vec3(b.x,a.y,a.z),Vec3(b.x,b.y,a.z),Vec3(b.x,b.y,b.z),color)
        quad(Vec3(a.x,a.y,a.z),Vec3(a.x,a.y,b.z),Vec3(a.x,b.y,b.z),Vec3(a.x,b.y,a.z),color)
    }

    /** Shallow rounded-corner chamfers give the cabinet a manufactured edge. */
    fun beveledBox(x: Float, y: Float, z: Float, width: Float, height: Float, depth: Float,
                   bevel: Float, color: FloatArray, front: Boolean = true) {
        val edge = min(bevel, min(width, height) / 4).coerceAtLeast(.001f)
        fun outline(inset: Float): List<Pair<Double, Double>> {
            val halfWidth = width / 2.0 - inset
            val halfHeight = height / 2.0 - inset
            val radius = (edge - inset).coerceAtLeast(.001f).toDouble()
            return (0..3).flatMap { corner ->
                val angle = corner * Math.PI / 2
                val cx = if (corner == 0 || corner == 3) halfWidth - radius else -halfWidth + radius
                val cy = if (corner < 2) halfHeight - radius else -halfHeight + radius
                (0..2).map { segment ->
                    val a = angle + segment * Math.PI / 4
                    (x + cx + cos(a) * radius) to (y + cy + sin(a) * radius)
                }
            }
        }
        val outer = outline(0f)
        val inner = outline(edge * .42f)
        val back = z - depth / 2.0
        val shoulder = z + depth / 2.0 - min(edge * .42f, depth * .3f)
        val nose = z + depth / 2.0
        fun point(p: Pair<Double, Double>, at: Double) = Vec3(p.first, p.second, at)
        for (index in outer.indices) {
            val next = (index + 1) % outer.size
            quad(point(outer[index], back), point(outer[index], shoulder), point(outer[next], shoulder), point(outer[next], back), color)
            quad(point(outer[index], shoulder), point(inner[index], nose), point(inner[next], nose), point(outer[next], shoulder), color)
            triangle(Vec3(x.toDouble(), y.toDouble(), back), point(outer[next], back), point(outer[index], back), color)
            if (front) triangle(Vec3(x.toDouble(), y.toDouble(), nose), point(inner[index], nose), point(inner[next], nose), color)
        }
    }

    /** Front sheet metal follows the circular opening rather than covering it. */
    fun panelWithHole(left: Float, right: Float, bottom: Float, top: Float, x: Float, y: Float,
                      radius: Float, z: Float, color: FloatArray, segments: Int = 48) {
        fun point(angle: Double, outer: Boolean): Vec3 {
            val dx = cos(angle); val dy = sin(angle)
            val distance = if (!outer) radius.toDouble() else min(
                if (abs(dx) < 1e-9) Double.POSITIVE_INFINITY else ((if (dx > 0) right else left) - x) / dx,
                if (abs(dy) < 1e-9) Double.POSITIVE_INFINITY else ((if (dy > 0) top else bottom) - y) / dy,
            )
            return Vec3(x + dx * distance, y + dy * distance, z.toDouble())
        }
        // Include rectangle-corner rays as well as evenly spaced circle samples.
        // Without these four vertices the outer rectangle would have diagonal gaps.
        val angles = ((0 until segments).map { it * Math.PI * 2 / segments } + listOf(
            kotlin.math.atan2((top-y).toDouble(), (right-x).toDouble()),
            kotlin.math.atan2((top-y).toDouble(), (left-x).toDouble()),
            kotlin.math.atan2((bottom-y).toDouble(), (left-x).toDouble()),
            kotlin.math.atan2((bottom-y).toDouble(), (right-x).toDouble()),
        ).map { if (it < 0) it + Math.PI * 2 else it }).distinct().sorted()
        for (i in angles.indices) {
            val a = angles[i]; val b = angles[(i + 1) % angles.size]
            quad(point(a, false), point(a, true), point(b, true), point(b, false), color)
        }
    }

    fun drumInterior(radius: Float) {
        val segments = 64
        val back = .111
        val rearRadius = radius - .009
        val wallRadius = radius - .006
        // The back plate and rounded corner share the same depth and circle.
        // Normals then turn progressively from the rear face onto the curved wall.
        val points = listOf(rearRadius.toDouble() to back, wallRadius - .0016 to .113, wallRadius.toDouble() to .116,
            wallRadius.toDouble() to .301, wallRadius - .0008 to .309, wallRadius - .003 to .314)
        val slopes = listOf(0.0, .65, Math.PI / 2, Math.PI / 2, Math.PI / 2 + .30, Math.PI / 2 + .60)
        val color = listOf(0xA5AFB6, 0xA8B2B8, 0xAAB5BB, 0xB2BDC3, 0xB6C1C7, 0xBAC4CA).map(RoomGeometry::rgb)
        val firstRing = positions.size / 3
        for ((ring, profile) in points.withIndex()) {
            val (r, depth) = profile
            val slope = slopes[ring]
            for (i in 0..segments) {
                val angle = i % segments * Math.PI * 2 / segments
                val ca = cos(angle); val sa = sin(angle)
                vertex(Vec3(ca * r, .53 + sa * r, depth), Vec3(-ca * sin(slope), -sa * sin(slope), cos(slope)), color[ring],
                    96f * i / segments, ((depth - back) * 79).toFloat())
                if (ring > 0 && i < segments) {
                    val current = firstRing + ring * (segments + 1) + i
                    val previous = current - segments - 1
                    indices.addAll(listOf(previous, current, current + 1, previous, current + 1, previous + 1))
                }
            }
        }
        val rear = positions.size / 3
        val forward = Vec3(0.0, 0.0, 1.0)
        val backColor = color.first()
        vertex(Vec3(0.0, .53, back), forward, backColor, 0f, 0f)
        for (i in 0 until segments) {
            val angle = i * Math.PI * 2 / segments
            val x = cos(angle) * (wallRadius + .001); val y = sin(angle) * (wallRadius + .001)
            vertex(Vec3(x, .53 + y, back), forward, backColor, (82 * x).toFloat(), (82 * y).toFloat())
            indices.addAll(listOf(rear, rear + i + 1, rear + (i + 1) % segments + 1))
        }
    }

    fun glassDome(x: Float, radius: Float) {
        val color = RoomGeometry.rgb(0xA9C4D0)
        val segments = 32
        val bands = 5
        val sag = .046
        val front = .030
        val center = vertex(Vec3(x.toDouble(), 0.0, front - sag), Vec3(0.0, 0.0, 1.0), color)
        for (ring in 1..bands) {
            val t = ring.toDouble() / bands
            val r = radius * t
            for (i in 0 until segments) {
                val angle = i * Math.PI * 2 / segments
                val dx = cos(angle); val dy = sin(angle)
                val tilt = -2 * sag * t / radius
                val next = center + 1 + (ring - 1) * segments + (i + 1) % segments
                val current = vertex(Vec3(x + dx * r, dy * r, front - sag * (1 - t * t)),
                    Vec3(dx * tilt, dy * tilt, 1.0).normalized(), color)
                if (ring == 1) indices.addAll(listOf(center, current, next))
                else indices.addAll(listOf(current - segments, current, next, current - segments, next, next - segments))
            }
        }
    }

    /** Stamped steel paddle: broad base, flat narrow top and a soft edge bevel. */
    fun drumPaddle(center: Vec3, angle: Double, color: FloatArray) {
        val outline = listOf(
            -.012 to .003, .012 to .003, .017 to 0.0, .013 to -.009,
            .010 to -.016, .007 to -.019, -.007 to -.019, -.010 to -.016,
            -.013 to -.009, -.017 to 0.0,
        )
        val sections = listOf(-.086 to .74, -.077 to 1.0, .077 to 1.0, .086 to .74)
        val outward = Vec3(cos(angle), sin(angle), 0.0)
        val across = Vec3(sin(angle), -cos(angle), 0.0)
        val base = positions.size / 3
        for ((ring, section) in sections.withIndex()) {
            val (z, scale) = section
            for ((side, point) in outline.withIndex()) {
                val (width, height) = point
                val (previousWidth, previousHeight) = outline[(side + outline.size - 1) % outline.size]
                val (nextWidth, nextHeight) = outline[(side + 1) % outline.size]
                val capNormal = if (ring == 0) -.7 else if (ring == sections.lastIndex) .7 else 0.0
                val normal = (across * (previousHeight - nextHeight) + outward * (nextWidth - previousWidth)).normalized()
                val position = center + across * (width * scale) + outward * ((height + .007) * scale - .007)
                vertex(position + Vec3(0.0, 0.0, z), (normal + Vec3(0.0, 0.0, capNormal)).normalized(), color)
                if (ring > 0) {
                    val previousRing = base + (ring - 1) * outline.size
                    val p = previousRing + side
                    val n = previousRing + (side + 1) % outline.size
                    indices.addAll(listOf(p, n + outline.size, n, p, p + outline.size, n + outline.size))
                }
            }
        }
        val last = base + (sections.size - 1) * outline.size
        for (side in 1 until outline.lastIndex) {
            indices.addAll(listOf(base, base + side, base + side + 1, last, last + side + 1, last + side))
        }
    }

    fun annulus(x: Float, y: Float, z: Float, inner: Float, outer: Float, color: FloatArray, segments: Int = 40) {
        fun point(angle: Double, radius: Float) = Vec3(x + cos(angle) * radius, y + sin(angle) * radius, z.toDouble())
        for (i in 0 until segments) {
            val a = i * Math.PI * 2 / segments; val b = (i + 1) * Math.PI * 2 / segments
            quad(point(a, inner), point(a, outer), point(b, outer), point(b, inner), color)
        }
    }

    fun tube(x: Float, y: Float, z: Float, radius: Float, depth: Float, color: FloatArray, segments: Int) {
        fun point(angle: Double, offset: Double) = Vec3(x + cos(angle) * radius, y + sin(angle) * radius, z + offset)
        val half = depth / 2.0
        for (i in 0 until segments) {
            val a = i * Math.PI * 2 / segments
            val b = (i + 1) * Math.PI * 2 / segments
            quad(point(b, -half), point(a, -half), point(a, half), point(b, half), color)
        }
    }

    fun cylinder(x: Float, y: Float, z: Float, radius: Float, depth: Float, color: FloatArray, axisZ: Boolean = true, segments: Int = 28) {
        fun point(angle: Double, h: Double): Vec3 = if (axisZ) Vec3(x + cos(angle)*radius,y + sin(angle)*radius,z+h)
            else Vec3(x + cos(angle)*radius,y+h,z - sin(angle)*radius)
        val axis = if (axisZ) Vec3(0.0, 0.0, 1.0) else Vec3(0.0, 1.0, 0.0)
        val half = depth / 2.0
        val center = Vec3(x.toDouble(), y.toDouble(), z.toDouble())
        val frontCenter = vertex(center + axis * half, axis, color)
        val backCenter = vertex(center - axis * half, axis * -1.0, color)
        val caps = positions.size / 3
        for (i in 0 until segments) {
            val a = i * Math.PI * 2 / segments
            val b = (i+1) * Math.PI * 2 / segments
            vertex(point(a, half), axis, color)
            vertex(point(a, -half), axis * -1.0, color)
            val current = caps + i * 2
            val next = caps + (i + 1) % segments * 2
            indices.addAll(listOf(frontCenter, current, next, backCenter, next + 1, current + 1))
        }
        for (i in 0 until segments) {
            val a = i * Math.PI * 2 / segments
            val b = (i + 1) * Math.PI * 2 / segments
            quad(point(a, -half), point(b, -half), point(b, half), point(a, half), color)
        }
    }

    fun torus(x: Float, y: Float, z: Float, radius: Float, tube: Float, color: FloatArray) =
        torusArc(x,y,z,radius,tube,0f,(Math.PI*2).toFloat(),color,48)

    fun torusArc(x: Float, y: Float, z: Float, radius: Float, tube: Float, start: Float, end: Float, color: FloatArray, segments: Int = 14) {
        val sides = 8
        val base = positions.size / 3
        for (i in 0..segments) {
            val a = start + (end - start) * i.toDouble() / segments
            val spine = Vec3(x + radius * cos(a), y + radius * sin(a), z.toDouble())
            for (j in 0 until sides) {
                val b = j * Math.PI * 2 / sides
                val normal = Vec3(cos(a) * cos(b), sin(a) * cos(b), sin(b))
                vertex(spine + normal * tube.toDouble(), normal, color)
                if (i == segments) continue
                val row = base + i * sides
                val current = row + j
                val next = row + (j + 1) % sides
                indices.addAll(listOf(current, current + sides, next + sides, current, next + sides, next))
            }
        }
    }

    fun ellipsoid(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, color: FloatArray, turns: Int = 10, bands: Int = 7) {
        fun point(a: Double,b: Double) = Vec3(x+rx*cos(a)*sin(b),y+ry*cos(b),z+rz*sin(a)*sin(b))
        for (i in 0 until turns) for (j in 0 until bands) {
            val a=i*Math.PI*2/turns; val an=(i+1)*Math.PI*2/turns
            val b=j*Math.PI/bands; val bn=(j+1)*Math.PI/bands
            quad(point(a,b),point(an,b),point(an,bn),point(a,bn),color)
        }
    }

    fun triangle(a: Vec3, b: Vec3, c: Vec3, color: FloatArray) {
        val normal = (b-a).cross(c-a).normalized()
        indices.add(vertex(a,normal,color)); indices.add(vertex(b,normal,color)); indices.add(vertex(c,normal,color))
    }

    fun polygon(points: List<Pair<Float,Float>>, z: Float, color: FloatArray, rotation: Float = 0f) {
        val vertices = points.map { (x,y) -> Vec3((x*cos(rotation)-y*sin(rotation)).toDouble(),(x*sin(rotation)+y*cos(rotation)).toDouble(),z.toDouble()) }
        val remaining = vertices.indices.toMutableList()
        val area = vertices.indices.sumOf { i -> val a=vertices[i]; val b=vertices[(i+1)%vertices.size]; a.x*b.y-b.x*a.y }
        if (area < 0) remaining.reverse()
        var guard = vertices.size * vertices.size
        while (remaining.size > 2 && guard-- > 0) {
            var clipped = false
            for (i in remaining.indices) {
                val a=remaining[(i+remaining.size-1)%remaining.size]; val b=remaining[i]; val c=remaining[(i+1)%remaining.size]
                if ((vertices[b]-vertices[a]).cross(vertices[c]-vertices[b]).z <= 1e-9) continue
                if (remaining.any { it!=a && it!=b && it!=c && insideTriangle(vertices[it],vertices[a],vertices[b],vertices[c]) }) continue
                triangle(vertices[a],vertices[b],vertices[c],color)
                remaining.removeAt(i); clipped=true; break
            }
            if (!clipped) break
        }
    }

    private fun insideTriangle(p: Vec3,a: Vec3,b: Vec3,c: Vec3): Boolean =
        (b-a).cross(p-a).z >= -1e-9 && (c-b).cross(p-b).z >= -1e-9 && (a-c).cross(p-c).z >= -1e-9

    fun append(mesh: MeshData, slot: RoomSlot) {
        val base = positions.size / 3
        for (index in 0 until mesh.vertexCount) {
            val offset = index * 3
            val point = slot.point(mesh.positions[offset], mesh.positions[offset + 1], mesh.positions[offset + 2])
            val nx = mesh.normals[offset]; val ny = mesh.normals[offset + 1]; val nz = mesh.normals[offset + 2]
            vertex(point, Vec3((nx * cos(slot.yaw) + nz * sin(slot.yaw)).toDouble(), ny.toDouble(),
                (-nx * sin(slot.yaw) + nz * cos(slot.yaw)).toDouble()), mesh.colors.copyOfRange(index * 4, index * 4 + 4),
                mesh.uv?.get(index * 2) ?: 0f, mesh.uv?.get(index * 2 + 1) ?: 0f)
        }
        mesh.indices.forEach { indices.add(base + it) }
    }

    fun build() = MeshData(positions.toFloatArray(), normals.toFloatArray(), colors.toFloatArray(), indices.toIntArray(), uvs?.toFloatArray())
}
