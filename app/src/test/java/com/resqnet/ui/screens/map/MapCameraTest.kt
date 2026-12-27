package com.resqnet.ui.screens.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The camera may move once per fix, so panning is not undone by every recomposition. */
class MapCameraTest {

    @Test
    fun `first fix is focused`() {
        val camera = MapCamera()
        val focus = camera.focusFor(51.5, -0.12, 1_000L)
        assertNotNull(focus)
        assertEquals(51.5, focus!!.first, 0.0)
        assertEquals(-0.12, focus.second, 0.0)
    }

    @Test
    fun `the same fix is not focused twice`() {
        val camera = MapCamera()
        camera.focusFor(51.5, -0.12, 1_000L)
        assertNull(camera.focusFor(51.5, -0.12, 1_000L))
    }

    @Test
    fun `a newer fix moves the camera again`() {
        val camera = MapCamera()
        camera.focusFor(51.5, -0.12, 1_000L)
        val focus = camera.focusFor(51.6, -0.10, 2_000L)
        assertNotNull(focus)
        assertEquals(51.6, focus!!.first, 0.0)
    }

    @Test
    fun `reset re-focuses the current fix`() {
        val camera = MapCamera()
        camera.focusFor(51.5, -0.12, 1_000L)
        camera.reset()
        assertNotNull(camera.focusFor(51.5, -0.12, 1_000L))
    }
}
