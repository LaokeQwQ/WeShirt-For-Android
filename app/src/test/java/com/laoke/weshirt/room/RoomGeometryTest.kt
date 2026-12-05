package com.laoke.weshirt.room

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RoomGeometryTest {
    @Test fun eachMachineRetainsItsBusinessSlotThroughRayPicking() {
        RoomLayout.slots.forEach { slot ->
            val origin = slot.point(0f, .53f, 1.2f)
            val ray = Ray(origin, (slot.doorCenter - origin).normalized())
            assertEquals(slot.slot, RoomLayout.pick(ray))
            assertNull(RoomLayout.pick(ray, emptySet()))
        }
        assertEquals(listOf("D1", "1", "2", "3", "4", "D2", "7", "6", "5"), RoomLayout.slots.map { it.slot })
    }

    @Test fun originalRoomMatchesTheWebsOpposingRowsAndDoorFacing() {
        val right = RoomLayout.slots.filter { it.x > 0 }
        val left = RoomLayout.slots.filter { it.x < 0 }
        assertEquals(listOf("D1", "1", "2", "3", "4"), right.map { it.slot })
        assertEquals(listOf("D2", "7", "6", "5"), left.map { it.slot })
        assertEquals(listOf(2.7f, 1.65f, .6f, -.45f, -1.5f), right.map { it.z })
        assertEquals(listOf(2.40f, 1.35f, .30f, -.75f), left.map { it.z })
        RoomLayout.slots.forEach { position ->
            assertEquals(1.42f, abs(position.x), 0f)
            assertTrue("All machine doors must face the same central aisle", abs(position.doorCenter.x) < abs(position.x))
        }
        assertTrue(RoomLayout.isSurveyedLayout(RoomLayout.slots))
    }

    @Test fun repeatedOrUnknownSlotsAcrossFloorsDoNotDropAnyMachine() {
        val machines = (0 until 23).map { index ->
            RoomMachine("machine-$index", if (index % 3 == 0) "unmapped" else "1", "Machine $index", RoomMachineState.IDLE)
        }
        val positions = RoomLayout.forMachines(machines)
        assertEquals(machines.map { it.id }.toSet(), positions.map { it.slot }.toSet())
        assertEquals(machines.size, positions.map { it.x to it.z }.toSet().size)
        assertEquals(positions, RoomLayout.forMachines(machines.reversed()))
        positions.forEach { position ->
            val ray = Ray(Vec3(position.x.toDouble(), 5.0, position.z + .1), Vec3(0.0, -1.0, 0.0))
            assertEquals(position.slot, RoomLayout.pick(ray, positions))
        }
    }

    @Test fun originalNineSlotsKeepTheirOriginalPositionsWithBusinessIds() {
        val machines = RoomLayout.slots.map { RoomMachine("business-${it.slot}", it.slot, it.slot, RoomMachineState.RUNNING) }
        val positions = RoomLayout.forMachines(machines.shuffled(java.util.Random(1)))
        RoomLayout.slots.forEach { original ->
            val position = positions.first { it.slot == "business-${original.slot}" }
            assertEquals(original.x, position.x)
            assertEquals(original.z, position.z)
            assertEquals(original.slot, position.label)
            assertEquals(original.yaw, position.yaw)
        }
    }

    @Test fun parallelAndBehindCameraRaysDoNotSelectMachines() {
        val box = RoomBounds(Vec3(-1.0, -1.0, -1.0), Vec3(1.0, 1.0, 1.0))
        assertNull(box.intersection(Ray(Vec3(2.0, 0.0, 3.0), Vec3(0.0, 0.0, -1.0))))
        assertNull(box.intersection(Ray(Vec3(0.0, 0.0, 3.0), Vec3(0.0, 0.0, 1.0))))
        assertEquals(0.0, box.intersection(Ray(Vec3(0.0, 0.0, 0.0), Vec3(0.0, 0.0, -1.0)))!!, 1e-9)
    }

    @Test fun screenCenterFollowsTheCameraAndResizingPreservesPicking() {
        val eye = Vec3(4.0, 5.0, 12.0)
        val target = Vec3(0.0, .8, -1.0)
        val expected = (target-eye).normalized()
        for ((width,height) in listOf(400 to 800, 1600 to 800)) {
            val ray = RoomLayout.screenRay(width / 2f, height / 2f, width, height, eye, target, 45.0)
            assertEquals(1.0, ray.direction.dot(expected), 1e-9)
        }
    }

    @Test fun sceneGeometryStaysFiniteIndexedAndWithinAMobileVertexBudget() {
        val meshes = RoomGeometry.environment().values + RoomGeometry.machineBodies().values +
            RoomLayout.slots.map { RoomGeometry.status(it, RoomMachineState.UNKNOWN) } +
            RoomLayout.slots.indices.map(RoomGeometry::garments) +
            RoomLayout.slots.map(RoomGeometry::door) + RoomLayout.slots.map { RoomGeometry.queueBuckets(it, 3) } +
            RoomLayout.slots.map(RoomGeometry::doorGlass) +
            RoomLayout.slots.filterNot { it.dryer }.map(RoomGeometry::water) +
            (0..3).map(RoomGeometry::windowSash) + RoomGeometry.faucetWater()
        val totalVertices = meshes.sumOf { it.vertexCount }
        assertTrue("Complete room needs $totalVertices vertices, budget is 120000", totalVertices < 120_000)
        meshes.forEach { mesh ->
            assertTrue(mesh.vertexCount > 0)
            assertEquals(mesh.vertexCount * 3, mesh.normals.size)
            assertEquals(mesh.vertexCount * 4, mesh.colors.size)
            mesh.uv?.let { assertEquals(mesh.vertexCount * 2, it.size); assertTrue(it.all(Float::isFinite)) }
            assertEquals(0, mesh.indices.size % 3)
            assertTrue(mesh.positions.all(Float::isFinite))
            assertTrue(mesh.normals.all(Float::isFinite))
            assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
        }
    }

    @Test fun dosingBottlesMatchTheWebAndNoticesRemainAboveTheEquipment() {
        fun pointsForColor(meshes: Collection<MeshData>, color: Int): List<List<Float>> = meshes.flatMap { mesh ->
            val expected = RoomGeometry.rgb(color).toList()
            (0 until mesh.vertexCount).filter { mesh.colors.slice(it * 4 until it * 4 + 4) == expected }
                .map { mesh.positions.slice(it * 3 until it * 3 + 3) }
        }
        val washer = RoomGeometry.machineBodies(listOf(RoomSlot("washer", 0f, 0f))).values
        val dryer = RoomGeometry.machineBodies(listOf(RoomSlot("dryer", 0f, 0f, dryer = true))).values
        for (color in listOf(0x3F8FD2, 0x3FAE86, 0x14181F)) {
            val points = pointsForColor(washer, color)
            assertTrue("Washer must retain the dosing box and both distinct bottles", points.isNotEmpty())
            assertTrue("Dosing equipment belongs behind the cabinet", points.all { it[2] < -.43f })
            assertTrue("Dryers do not dispense detergent", pointsForColor(dryer, color).isEmpty())
        }
        val noticeBottom = RoomUtilityLayout.noticeCenterY - RoomUtilityLayout.noticeHeight / 2
        val equipmentTop = RoomUtilityLayout.dosingCenterY + RoomUtilityLayout.dosingHeight / 2
        assertTrue("Notice boards must clear the dosing box, including a viewing gap", noticeBottom - equipmentTop >= .13f)
        assertTrue(RoomUtilityLayout.noticeCenterY + RoomUtilityLayout.noticeHeight / 2 < 2.6f)
    }

    @Test fun liuyuanUsesItsOwnRearWindowAndFiveDosingStations() {
        val room = RoomGeometry.liuyuanEnvironment()
        val wall = room.getValue(RoomMaterial.PAINT)
        val glass = room.getValue(RoomMaterial.GLOW)
        val window = 0 until glass.vertexCount
        assertTrue(window.count { glass.positions[it * 3 + 2] < -2.30f && glass.positions[it * 3 + 1] < 2.4f } > 20)
        assertTrue(wall.positions.any { abs(it - 2.59f) < .0001f })
        val washSlots = RoomLayout.liuyuanSlots.filterNot { it.dryer }
        val enamel = RoomGeometry.machineBodies(RoomLayout.liuyuanSlots).getValue(RoomMaterial.ENAMEL)
        val blue = RoomGeometry.rgb(0x3F8FD2).toList()
        val dispensers = (0 until enamel.vertexCount).filter { enamel.colors.slice(it * 4 until it * 4 + 4) == blue }
        assertEquals(washSlots.size, washSlots.count { slot ->
            dispensers.any { index -> abs(enamel.positions[index * 3 + 2] - slot.z) < .20f }
        })
        for (slot in RoomLayout.liuyuanSlots.filter { it.dryer }) {
            assertTrue(dispensers.none { index -> abs(enamel.positions[index * 3 + 2] - slot.z) < .05f })
        }
    }

    @Test fun queueGeometryIsCappedAndEmptyQueuesAllocateNoVertices() {
        val slot = RoomLayout.slots.first()
        assertEquals(0, RoomGeometry.queueBuckets(slot, 0).vertexCount)
        assertEquals(0, RoomGeometry.queueBuckets(slot, -1).vertexCount)
        assertEquals(RoomGeometry.queueBuckets(slot, 3).vertexCount, RoomGeometry.queueBuckets(slot, Int.MAX_VALUE).vertexCount)
    }

    @Test fun pileHasAllThreeWebGarmentColorsAndNonFlatFolds() {
        val mesh = RoomGeometry.garments(0)
        val colors = mesh.colors.toList().chunked(4).map { it.take(3) }.toSet()
        for (color in listOf(0x537BA6, 0xC68A7E, 0xF0EEE4)) {
            val base = RoomGeometry.rgb(color)
            val shades = colors.filter { shade ->
                val ratio = shade.first() / base.first()
                (1..2).all { abs(shade[it] - base[it] * ratio) < .0001f }
            }
            assertTrue("Each piece needs both fold shading and a distinct stitch shade", shades.size > 6)
            assertTrue(shades.minOf { it[0] } < base[0] * .8f)
        }
        assertTrue(mesh.positions.toList().chunked(3).map { it[2] }.toSet().size > 40)
        assertTrue(mesh.normals.toList().chunked(3).all { normal -> normal.sumOf { (it * it).toDouble() } in .99..1.01 })
    }

    @Test fun rotatingGarmentsClearLiftersWaterAndGlass() {
        val positions = RoomGeometry.garments(0).positions
        for (radius in listOf(.205f, .23f)) {
            val scale = radius * .70f
            for (i in positions.indices step 3) {
                // Rotation preserves radius. Add the downward offset for the worst orientation.
                val sweptRadius = kotlin.math.hypot(positions[i], positions[i + 1]) * scale + radius * .07f
                assertTrue(sweptRadius < radius - .025f)
                val depth = .247f + positions[i + 2] * scale
                assertTrue(depth in .205f.. .31f)
            }
        }
    }
    @Test fun statusChangesOnlyTheColorOfThePortholeRing() {
        for (dryer in listOf(false, true)) {
            val slot = RoomSlot("machine", 0f, 0f, dryer = dryer)
            val radius = if (dryer) .23 else .205
            val idle = RoomGeometry.status(slot, RoomMachineState.IDLE)
            for (state in RoomMachineState.entries) {
                val ring = RoomGeometry.status(slot, state)
                assertTrue(ring.positions.contentEquals(idle.positions))
                assertTrue(ring.indices.contentEquals(idle.indices))
                for ((x, y, z) in ring.positions.toList().chunked(3)) {
                    assertTrue(kotlin.math.hypot(x - radius * .95, y.toDouble()) in (radius + .007)..(radius + .023))
                    assertEquals(.028, z.toDouble(), .0001)
                }
            }
            val ray = Ray(Vec3(radius * .95, radius + .015, 1.0), Vec3(0.0, 0.0, -1.0))
            assertTrue(firstSurface(listOf(idle), ray, cullBackFaces = true) < firstSurface(listOf(RoomGeometry.door(slot)), ray))
        }
    }

    @Test fun anOpenDoorRevealsARecessedDrumInsteadOfTheSolidCabinetFront() {
        for (dryer in listOf(false, true)) {
            val slot = RoomSlot("machine", 0f, 0f, dryer = dryer)
            val meshes = RoomGeometry.machineBodies(listOf(slot)).values
            val cavity = firstSurface(meshes, Ray(Vec3(0.0, .53, 1.2), Vec3(0.0, 0.0, -1.0)))
            val frontPanel = firstSurface(meshes, Ray(Vec3(.29, .53, 1.2), Vec3(0.0, 0.0, -1.0)))
            assertTrue("The drum must be recessed at least 15 cm behind the front panel", cavity - frontPanel > .15)
            assertEquals("The drum back must close the cavity inside the cabinet", 1.089, cavity, .005)
        }
    }

    @Test fun theCabinetFrontContinuesToTheOutsideEdge() {
        for (dryer in listOf(false, true)) {
            val slot = RoomSlot("machine", 0f, 0f, dryer = dryer)
            val enamel = requireNotNull(RoomGeometry.machineBodies(listOf(slot))[RoomMaterial.ENAMEL])
            for (x in listOf(-.33, .33)) for (y in listOf(.12, .53, .76)) {
                val distance = firstSurface(listOf(enamel), Ray(Vec3(x, y, 1.2), Vec3(0.0, 0.0, -1.0)))
                assertEquals("Front edge must be closed at x=$x, y=$y", .875, distance, .004)
            }
        }
    }

    @Test fun bothCabinetSidePanelsAreVisibleWithBackFaceCulling() {
        for (dryer in listOf(false, true)) {
            val slot = RoomSlot("machine", 0f, 0f, dryer = dryer)
            val cabinet = RoomGeometry.machineBodies(listOf(slot)).getValue(RoomMaterial.ENAMEL)
            for (side in listOf(-1.0, 1.0)) for (depth in listOf(-.28, 0.0, .30)) {
                val ray = Ray(Vec3(side, .50, depth), Vec3(-side, 0.0, 0.0))
                assertEquals("Side $side must face outward at depth $depth", .66,
                    firstSurface(listOf(cabinet), ray, cullBackFaces = true), .002)
            }
        }
    }

    @Test fun numberLabelsDoNotCreateGeometryFloatingAboveTheFrontOfAMachine() {
        for (dryer in listOf(false, true)) {
            val height = if (dryer) 1.02f else .95f
            val meshes = RoomGeometry.machineBodies(listOf(RoomSlot("D1", 0f, 0f, dryer = dryer))).values
            val frontPoints = meshes.flatMap { it.positions.toList().chunked(3) }.filter { it[2] > .30f }
            assertTrue(frontPoints.isNotEmpty())
            assertTrue("The front number plate must stay on the cabinet, below the utility pipes",
                frontPoints.all { it[1] <= height + .05f })
        }
    }

    @Test fun physicalNumberPlatesUseBackendSlotsAndStayInFrontOfTheCabinetWithoutNewMaterials() {
        val machines = RoomLayout.slots.reversed().mapIndexed { index, slot ->
            RoomMachine("opaque-$index", slot.label, "Custom display name $index", RoomMachineState.IDLE, kind = if (slot.dryer) "dryer" else "washer")
        }
        val positions = RoomLayout.forMachines(machines)
        val ink = RoomGeometry.rgb(RoomNumberPlate.inkColor).toList()
        positions.forEach { slot ->
            val original = RoomLayout.slots.first { it.label == slot.label }
            assertEquals(machines.first { it.id == slot.slot }.slot, slot.label)
            val plate = RoomNumberPlate.mesh(slot)
            val labelPoints = (0 until plate.vertexCount).filter { plate.colors.slice(it * 4 until it * 4 + 4) == ink }
                .map { plate.positions.slice(it * 3 until it * 3 + 3) }
            assertTrue("Every physical slot needs an opaque readable number", labelPoints.isNotEmpty())
            assertTrue(labelPoints.all { it[0] in -.30f..-.12f && it[2] > .381f })
            val machineMeshes = RoomGeometry.machineBodies(listOf(slot))
            assertEquals(setOf(RoomMaterial.ENAMEL, RoomMaterial.METAL, RoomMaterial.DRUM, RoomMaterial.STEEL), machineMeshes.keys)
            val batch = machineMeshes.getValue(RoomMaterial.ENAMEL)
            val worldInk = (0 until batch.vertexCount).filter { batch.colors.slice(it * 4 until it * 4 + 4) == ink }
            assertEquals(labelPoints.size, worldInk.size)
            labelPoints.zip(worldInk).forEach { (local, index) ->
                val expected = original.point(local[0], local[1], local[2])
                assertEquals(expected.x, batch.positions[index * 3].toDouble(), .00001)
                assertEquals(expected.z, batch.positions[index * 3 + 2].toDouble(), .00001)
            }
        }
        assertEquals(0, RoomNumberPlate.mesh(RoomSlot("unknown", 0f, label = "arbitrary-name")).vertexCount)
        assertTrue("Nine labels must remain within a small static vertex budget", positions.sumOf { RoomNumberPlate.mesh(it).vertexCount } < 1500)
    }

    @Test fun drumBackOverlapsTheTubeWithoutExposingTheWhiteCabinetAtItsEdge() {
        for (dryer in listOf(false, true)) {
            val radius = if (dryer) .23 else .205
            val meshes = RoomGeometry.machineBodies(listOf(RoomSlot("machine", 0f, 0f, dryer = dryer))).values
            val edge = firstSurface(meshes, Ray(Vec3(radius - .007, .53, .28), Vec3(0.0, 0.0, -1.0)))
            assertEquals("The edge must hit the metal drum back rather than the outer cabinet", .169, edge, .005)
        }
    }

    @Test fun perforationsUseSurfaceCoordinatesWithNoAdditionalHoleGeometry() {
        val bodies = RoomGeometry.machineBodies(listOf(RoomSlot("washer", 0f, 0f)))
        val drum = bodies.getValue(RoomMaterial.DRUM)
        val uv = requireNotNull(drum.uv)
        assertTrue(drum.vertexCount < 500)
        assertTrue(uv.asSequence().filterIndexed { index, _ -> index % 2 == 0 }.max() >= 90f)
        val normals = drum.normals.toList().chunked(3)
        assertTrue(normals.any { abs(it[0]) > .4f && it[2] in .2f.. .9f })
        assertTrue(normals.all { normal -> normal.sumOf { (it * it).toDouble() } in .99..1.01 })
        val facing = RoomGeometry.machineBodies(listOf(RoomLayout.slots.first { !it.dryer })).getValue(RoomMaterial.DRUM)
        assertTrue(requireNotNull(facing.uv).contentEquals(uv))
    }

    @Test fun doorGlassOccupiesOneRecessedLayerAndLeavesGarmentClearance() {
        val cameraRay = Ray(Vec3(.205 * .95, 0.0, 1.0), Vec3(0.0, 0.0, -1.0))
        val glass = RoomGeometry.doorGlass(RoomSlot("washer", 0f, 0f))
        assertEquals(1.016, firstSurface(listOf(glass), cameraRay), .001)
        assertTrue(glass.vertexCount < 200)
        assertTrue(glass.positions.asSequence().filterIndexed { index, _ -> index % 3 == 2 }.all { it in -.017f.. .031f })
    }

    private fun firstSurface(meshes: Collection<MeshData>, ray: Ray, cullBackFaces: Boolean = false): Double {
        return meshes.flatMap { mesh ->
            fun vertex(index: Int) = Vec3(mesh.positions[index * 3].toDouble(), mesh.positions[index * 3 + 1].toDouble(), mesh.positions[index * 3 + 2].toDouble())
            mesh.indices.toList().chunked(3).mapNotNull { (ai, bi, ci) ->
                val a = vertex(ai); val b = vertex(bi); val c = vertex(ci)
                val e1 = b - a; val e2 = c - a
                val p = ray.direction.cross(e2)
                val determinant = e1.dot(p)
                if (abs(determinant) < 1e-9 || cullBackFaces && determinant < 0) return@mapNotNull null
                val t = ray.origin - a
                val u = t.dot(p) / determinant
                val q = t.cross(e1)
                val v = ray.direction.dot(q) / determinant
                val distance = e2.dot(q) / determinant
                distance.takeIf { u >= -1e-8 && v >= -1e-8 && u + v <= 1.00000001 && it >= 0 }
            }
        }.minOrNull() ?: error("The ray missed the complete appliance")
    }

    @Test fun reviewUsesTheWebOrangeIndicatorAndFaultUsesRed() {
        val slot = RoomLayout.slots.first()
        val review = RoomGeometry.status(slot, RoomMachineState.REVIEW)
        val orange = RoomGeometry.rgb(0xF97316).toList()
        assertTrue(review.colors.toList().chunked(4).all { it == orange })
        assertEquals(RoomGeometry.status(slot, RoomMachineState.UNKNOWN).vertexCount, review.vertexCount)
        val red = RoomGeometry.rgb(0xEF4444).toList()
        assertTrue(RoomGeometry.status(slot, RoomMachineState.FAULT).colors.toList().chunked(4).all { it == red })
    }

    @Test fun garmentTriangulationPreservesConcaveLegGap() {
        val builder = MeshBuilder()
        // A U-shaped garment footprint: a triangle fan would incorrectly fill the central gap.
        val outline = listOf(0f to 0f, 3f to 0f, 3f to 3f, 2f to 3f, 2f to 1f, 1f to 1f, 1f to 3f, 0f to 3f)
        builder.polygon(outline, 0f, floatArrayOf(1f, 1f, 1f, 1f))
        val mesh = builder.build()
        var area = 0.0
        for (index in mesh.indices.indices step 3) {
            val a=mesh.indices[index]*3; val b=mesh.indices[index+1]*3; val c=mesh.indices[index+2]*3
            area += abs((mesh.positions[b]-mesh.positions[a])*(mesh.positions[c+1]-mesh.positions[a+1]) -
                (mesh.positions[b+1]-mesh.positions[a+1])*(mesh.positions[c]-mesh.positions[a])) / 2.0
        }
        assertEquals(7.0, area, 1e-6)
    }

    @Test fun ellipsoidPolesProduceNonDegenerateOutwardUnitNormals() {
        val builder = MeshBuilder()
        builder.ellipsoid(1f, 2f, 3f, .2f, .3f, .4f, RoomGeometry.rgb(0xB9C5CA), turns = 8, bands = 4)
        val mesh = builder.build()
        val center = Vec3(1.0, 2.0, 3.0)
        assertTrue(mesh.indices.isNotEmpty())
        for (i in mesh.indices.indices step 3) {
            fun v(idx: Int) = Vec3(mesh.positions[idx * 3].toDouble(), mesh.positions[idx * 3 + 1].toDouble(), mesh.positions[idx * 3 + 2].toDouble())
            fun n(idx: Int) = Vec3(mesh.normals[idx * 3].toDouble(), mesh.normals[idx * 3 + 1].toDouble(), mesh.normals[idx * 3 + 2].toDouble())
            val a = v(mesh.indices[i]); val b = v(mesh.indices[i + 1]); val c = v(mesh.indices[i + 2])
            val cross = (b - a).cross(c - a)
            val area2 = kotlin.math.sqrt(cross.dot(cross))
            assertTrue("Ellipsoid must not emit degenerate pole triangles", area2 > 1e-7)
            val normal = n(mesh.indices[i])
            assertEquals(1.0, normal.dot(normal), 1e-4)
            val centroid = (a + b + c) * (1.0 / 3.0)
            assertTrue("Ellipsoid triangles must face outward", normal.dot(centroid - center) > 0.0)
        }
    }
}
