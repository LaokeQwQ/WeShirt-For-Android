package com.laoke.weshirt.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomInteractionsTest {
    @Test fun focusApproachesTheMachineSmoothlyWithoutOvershooting() {
        val origin = RoomCameraPose(Vec3(0.0, 1.7, 5.6), Vec3(0.0, .74, -1.3))
        val slot = RoomLayout.slots.first()
        val goal = RoomCameraPose(slot.point(0f, .95f, 1.55f), slot.point(0f, .53f, .45f))
        var pose = origin
        repeat(240) {
            val previousDistance = (pose.eye - goal.eye).let { delta -> delta.dot(delta) }
            pose = pose.approach(goal, 1.0 / 60)
            val remaining = (pose.eye - goal.eye).let { delta -> delta.dot(delta) }
            assertTrue(remaining <= previousDistance)
            assertTrue(pose.distance > .25)
        }
        assertTrue(pose.near(goal))
        assertEquals(origin, origin.approach(goal, -1.0))
    }

    @Test fun fixturesRespectRayDirectionAndTheActualWindowHandlePosition() {
        assertEquals(RoomFixture.FAUCET, RoomInteractions.pick(Ray(Vec3(-1.5, 1.03, 3.15), Vec3(-1.0, 0.0, 0.0)))?.first)
        assertNull(RoomInteractions.pick(Ray(Vec3(0.0, 1.5, 0.0), Vec3(0.0, 0.0, 1.0))))
        val closedRay = Ray(Vec3(-.915, 1.5, -1.0), Vec3(0.0, 0.0, -1.0))
        assertEquals(RoomFixture.WINDOW_0, RoomInteractions.pick(closedRay)?.first)
        val opened = floatArrayOf(1f, 0f, 0f, 0f)
        assertNull(RoomInteractions.pick(closedRay, opened))
        val movedHandle = Ray(Vec3(-1.202, 1.5, -1.0), Vec3(0.0, 0.0, -1.0))
        assertEquals(RoomFixture.WINDOW_0, RoomInteractions.pick(movedHandle, opened)?.first)
    }

    @Test fun fixtureMotionReversesInPlaceAndSnapsForReducedMotion() {
        val motion = FixtureMotion(.30)
        motion.toggle(animate = true)
        assertTrue(motion.moving)
        assertEquals(0f, motion.position, 0f)
        motion.step(.075, animate = true)
        assertEquals(.15625f, motion.position, .0001f)
        motion.toggle(animate = true)
        assertEquals(.15625f, motion.position, .0001f)
        motion.step(.15, animate = true)
        assertEquals(.078125f, motion.position, .0001f)
        motion.step(.15, animate = true)
        assertEquals(0f, motion.position, 0f)
        assertTrue(!motion.moving)
        motion.toggle(animate = false)
        assertEquals(1f, motion.position, 0f)
        assertTrue(!motion.moving)
    }

    @Test fun liuyuanWindowHitBoxTracksTheAnimatedHandleAndHasNoGuiyuanFacilities() {
        val progress = .6f
        val window = RoomInteractions.windows(RoomScene.LIUYUAN).first()
        val handle = window.handle(progress)
        val ray = Ray(handle + Vec3(0.0, 0.0, 1.0), Vec3(0.0, 0.0, -1.0))
        assertEquals(RoomFixture.WINDOW_0, RoomInteractions.pick(ray, floatArrayOf(progress, 0f), RoomScene.LIUYUAN)?.first)
        val originalTap = Ray(Vec3(-1.5, 1.03, 3.15), Vec3(-1.0, 0.0, 0.0))
        assertNull(RoomInteractions.pick(originalTap, scene = RoomScene.LIUYUAN))
    }

    @Test fun enlargedNoticeBoardsAreClickableAboveTheDosingEquipment() {
        for ((z, notice) in listOf(.32 to RoomFixture.WASHER_NOTICE, .84 to RoomFixture.DRYER_NOTICE)) {
            assertEquals(notice, RoomInteractions.pick(Ray(Vec3(-1.3, 2.02, z), Vec3(-1.0, 0.0, 0.0)))?.first)
            assertNull("The old dosing-height hit box must no longer capture touches", RoomInteractions.pick(Ray(Vec3(-1.3, 1.50, z), Vec3(-1.0, 0.0, 0.0))))
        }
    }
}
