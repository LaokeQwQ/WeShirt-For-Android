package com.laoke.weshirt.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

class RoomOverviewTest {
    @Test fun liuyuanKeepsItsIndependentRowAndRearDryerInView() {
        val slots = RoomLayout.liuyuanSlots
        val mainRow = slots.dropLast(1)
        val rearDryer = slots.last()
        assertEquals(listOf("D1", "1", "2", "3", "4", "5"), mainRow.map { it.label })
        assertEquals("D2", rearDryer.label)
        assertTrue(mainRow.all { it.x < 0f && it.doorCenter.x > it.x && it.slot == "unbound:${it.label}" })
        assertTrue(mainRow.zipWithNext().all { (near, far) -> near.z > far.z })
        assertTrue(rearDryer.dryer && rearDryer.x > 0f && rearDryer.z < mainRow.last().z && rearDryer.doorCenter.z > rearDryer.z)
        assertEquals(RoomScene.LIUYUAN, RoomScene.forBuilding("liuyuan"))
        assertEquals(RoomScene.GUIYUAN, RoomScene.forBuilding("guiyuan"))
        assertNull(RoomScene.forBuilding("unknown"))

        val yaw = RoomOverview.LIUYUAN_YAW
        val pitch = RoomOverview.PITCH
        val back = Vec3(sin(yaw) * cos(pitch), sin(pitch), cos(yaw) * cos(pitch))
        val right = Vec3(cos(yaw), 0.0, -sin(yaw))
        val up = back.cross(right)
        for (aspect in listOf(.35, .5, .84, 1.0, 2.2)) {
            val fov = if (aspect < .85) 72.0 else 58.0
            val overview = RoomOverview.fit(slots, aspect, fov, RoomScene.LIUYUAN)
            val eye = overview.target + back * overview.distance
            val halfHeight = tan(Math.toRadians(fov) / 2)
            for (slot in slots) {
                val relative = slot.doorCenter - eye
                val depth = -relative.dot(back)
                assertTrue(abs(relative.dot(right) / (depth * halfHeight * aspect)) < .90)
                assertTrue(abs(relative.dot(up) / (depth * halfHeight)) < .90)
                assertEquals("${slot.label} must not be occluded by the row ($aspect)", slot.slot,
                    RoomLayout.pick(Ray(eye, relative.normalized()), slots))
            }
        }
    }

    @Test fun narrowPortraitAndLandscapeKeepEveryActualDoorVertexInsideTheOverview() {
        for (aspect in listOf(.35, .45, .6, .84, 1.0, 2.2)) {
            val fov = if (aspect < .85) 72.0 else 58.0
            val overview = RoomOverview.fit(RoomLayout.slots, aspect, fov)
            val back = Vec3(0.0, sin(RoomOverview.PITCH), cos(RoomOverview.PITCH))
            val eye = overview.target + back * overview.distance
            val up = Vec3(0.0, cos(RoomOverview.PITCH), -sin(RoomOverview.PITCH))
            val halfHeight = tan(Math.toRadians(fov) / 2)
            RoomLayout.slots.forEach { slot ->
                val radius = if (slot.dryer) .23f else .205f
                val hinge = slot.point(-radius * .95f, .53f, if (slot.dryer) .36f else .38f)
                val mesh = RoomGeometry.door(slot)
                // Exercise actual native geometry throughout the opening motion,
                // including the rim/handle that the old center-only fit clipped.
                for (step in 0..8) {
                    val angle = slot.yaw - 1.72 * step / 8
                    for (index in mesh.positions.indices step 3) {
                        val x = mesh.positions[index].toDouble()
                        val y = mesh.positions[index + 1].toDouble()
                        val z = mesh.positions[index + 2].toDouble()
                        val point = hinge + Vec3(x * cos(angle) + z * sin(angle), y, -x * sin(angle) + z * cos(angle))
                        val relative = point - eye
                        val depth = -relative.dot(back)
                        assertTrue("Door ${slot.label} must remain in front of the camera ($aspect)", depth > .1)
                        val screenX = relative.x / (depth * halfHeight * aspect)
                        val screenY = relative.dot(up) / (depth * halfHeight)
                        assertTrue("Door ${slot.label} rim/handle was cropped horizontally ($aspect): $screenX", abs(screenX) < .9)
                        assertTrue("Door ${slot.label} rim/handle was cropped vertically ($aspect): $screenY", abs(screenY) < .9)
                    }
                }
            }
        }
    }

    @Test fun allOverviewDoorCentersPickTheirOwnBusinessIdWithoutOcclusion() {
        val slots = RoomLayout.slots.map { it.copy(slot = "business-${it.label}") }
        for (aspect in listOf(.35, .45, .6, 1.0, 2.2)) {
            val fov = if (aspect < .85) 72.0 else 58.0
            val overview = RoomOverview.fit(slots, aspect, fov)
            val eye = overview.target + Vec3(0.0, sin(RoomOverview.PITCH), cos(RoomOverview.PITCH)) * overview.distance
            for (slot in slots) {
                val ray = Ray(eye, (slot.doorCenter - eye).normalized())
                assertEquals("A foreground machine must not intercept ${slot.label} ($aspect)", slot.slot, RoomLayout.pick(ray, slots))
            }
        }
    }

    @Test fun everyPhysicalNumberPlateStaysInsideTheOverviewAndPicksItsOwnMachine() {
        val slots = RoomLayout.slots.map { it.copy(slot = "business-${it.label}") }
        for (aspect in listOf(.35, .45, .6, .84, 1.0, 2.2)) {
            val fov = if (aspect < .85) 72.0 else 58.0
            val overview = RoomOverview.fit(slots, aspect, fov)
            val back = Vec3(0.0, sin(RoomOverview.PITCH), cos(RoomOverview.PITCH))
            val eye = overview.target + back * overview.distance
            val up = Vec3(0.0, cos(RoomOverview.PITCH), -sin(RoomOverview.PITCH))
            val halfHeight = tan(Math.toRadians(fov) / 2)
            for (slot in slots) {
                // Exercise the real background and glyph vertices, not only a
                // convenient anchor which could hide a cropped edge of D1/D2.
                val mesh = RoomNumberPlate.mesh(slot)
                assertTrue(mesh.vertexCount > 0)
                for (index in mesh.positions.indices step 3) {
                    val point = slot.point(mesh.positions[index], mesh.positions[index + 1], mesh.positions[index + 2])
                    val relative = point - eye
                    val depth = -relative.dot(back)
                    assertTrue("Number ${slot.label} must stay in front of the camera ($aspect)", depth > .1)
                    val x = relative.x / (depth * halfHeight * aspect)
                    val y = relative.dot(up) / (depth * halfHeight)
                    assertTrue("Number ${slot.label} must clear both horizontal viewport edges ($aspect): $x", abs(x) < .9)
                    assertTrue("Number ${slot.label} must clear both vertical viewport edges ($aspect): $y", abs(y) < .9)
                }
                val cabinetHeight = if (slot.dryer) 1.02f else .95f
                val center = slot.point(-.215f, cabinetHeight - .102f, .383f)
                assertEquals("A physical number must refer to its own machine ($aspect)",
                    slot.slot, RoomLayout.pick(Ray(eye, (center - eye).normalized()), slots))
            }
        }
    }
}
