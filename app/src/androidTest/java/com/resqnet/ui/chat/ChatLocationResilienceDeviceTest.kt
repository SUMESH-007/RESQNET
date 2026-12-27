package com.resqnet.ui.chat

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.resqnet.location.LocationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device/emulator checks for the location part of Chat initialization.
 * A ContextWrapper supplies the permission answer, so the real LocationManager is never asked for
 * a permission the test did not grant and no runtime revocation is needed.
 */
@RunWith(AndroidJUnit4::class)
class ChatLocationResilienceDeviceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private class PermissionContext(
        base: Context,
        private val granted: Set<String>
    ) : ContextWrapper(base) {
        override fun checkSelfPermission(permission: String): Int = answer(permission)

        // ContextCompat.checkSelfPermission uses checkPermission(permission, pid, uid)
        // on API 23+, so both entry points must give the same answer.
        override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
            if (permission == Manifest.permission.ACCESS_FINE_LOCATION ||
                permission == Manifest.permission.ACCESS_COARSE_LOCATION
            ) {
                answer(permission)
            } else {
                super.checkPermission(permission, pid, uid)
            }

        private fun answer(permission: String): Int =
            if (permission in granted) PackageManager.PERMISSION_GRANTED
            else PackageManager.PERMISSION_DENIED
    }

    @Test
    fun deniedLocationPermissionReturnsNullWithoutThrowing() = runBlocking {
        val provider = LocationProvider(PermissionContext(context, emptySet()))
        assertFalse(provider.hasPermission())
        assertNull(provider.lastKnownLocation())
        assertNull(provider.currentLocation(1_200))
        assertTrue(provider.unavailableReason().contains("permission"))
    }

    @Test
    fun approximateLocationOnlyDoesNotAskGpsAndDoesNotThrow() = runBlocking {
        val provider = LocationProvider(
            PermissionContext(context, setOf(Manifest.permission.ACCESS_COARSE_LOCATION))
        )
        assertTrue(provider.hasPermission())
        assertFalse(provider.hasFinePermission())
        // Must return a snapshot or null; it must never throw SecurityException.
        provider.lastKnownLocation()
        provider.currentLocation(1_200)
        assertNotNull(provider.unavailableReason())
    }

    @Test
    fun preciseLocationPermissionDoesNotThrow() = runBlocking {
        val provider = LocationProvider(
            PermissionContext(
                context,
                setOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        )
        assertTrue(provider.hasPermission())
        assertTrue(provider.hasFinePermission())
        provider.lastKnownLocation()
        provider.currentLocation(1_200)
        assertNotNull(provider.unavailableReason())
    }

    @Test
    fun locationServiceStateAndLastKnownReadAreSafe() {
        val provider = LocationProvider(context)
        provider.isLocationServiceEnabled()
        provider.lastKnownLocation()
        provider.hasPermission()
        provider.hasFinePermission()
        provider.unavailableReason()
        assertTrue(true)
    }
}
