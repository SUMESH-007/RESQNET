package com.resqnet.ui.permissions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Returns a function that requests the given permissions and reports whether all were granted.
 * The screens always explain why before calling it.
 */
@Composable
fun rememberPermissionRequest(onResult: (Boolean) -> Unit = {}): (List<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        onResult(grants.isNotEmpty() && grants.values.all { it })
    }
    return remember(launcher) {
        { permissions ->
            if (permissions.isNotEmpty()) {
                launcher.launch(permissions.toTypedArray())
            }
        }
    }
}

/**
 * Location request that accepts either precise or approximate permission. Android returns one
 * result per requested permission, so a user who chooses "Approximate" grants coarse and denies
 * fine. Treating that as a denial left the map and SOS screens saying permission was missing.
 */
@Composable
fun rememberLocationPermissionRequest(onResult: (Boolean) -> Unit = {}): (List<String>) -> Unit {
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        onResult(grants.values.any { it })
    }
    return remember(launcher) {
        { permissions ->
            if (permissions.isNotEmpty()) {
                launcher.launch(permissions.toTypedArray())
            }
        }
    }
}
