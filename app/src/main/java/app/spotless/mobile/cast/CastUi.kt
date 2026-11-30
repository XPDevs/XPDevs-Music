package app.spotless.mobile.cast

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.ui.Accent
import app.spotless.mobile.ui.Danger
import app.spotless.mobile.ui.SheetShape
import app.spotless.mobile.ui.Surface2
import app.spotless.mobile.ui.Surface3
import app.spotless.mobile.ui.TextPrimary
import app.spotless.mobile.ui.TextSecondary
import app.spotless.mobile.ui.TextTertiary
import app.spotless.mobile.ui.Type

/**
 * The Cast sheet: the Google Cast devices this phone can see on this WiFi.
 *
 * The Google Cast SDK ships its own picker dialog, but it is an AppCompat dialog that renders in
 * its own light theme and hides the reason it found nothing. Two things make casting work here
 * instead: discovery is driven explicitly through the MediaRouter (so a plain Compose screen can
 * list routes), and the nearby-WiFi permission that Android 13+ requires for Cast discovery is
 * asked for in place, with an explanation.
 *
 * Every device row starts the same session Google's own chooser would, and playback goes to
 * Google's default media receiver on the TV. There is no second, custom screen transport.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(
    onDismiss: () -> Unit,
    onHandOff: () -> Unit,
) {
    val context = LocalContext.current
    var nearbyAsked by remember { mutableStateOf(false) }
    var nearbyGranted by remember { mutableStateOf(!Cast.needsNearbyPermission(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        nearbyGranted = granted
        Cast.startScan(context)
    }

    LaunchedEffect(Unit) {
        Cast.init(context)
        if (Cast.needsNearbyPermission(context) && !nearbyAsked && Build.VERSION.SDK_INT >= 33) {
            nearbyAsked = true
            permission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        Cast.startScan(context)
    }
    DisposableEffect(Unit) {
        onDispose { Cast.stopScan() }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = SheetShape,
        containerColor = Surface2,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Text("Cast", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Play on a TV on this WiFi. The TV fetches the same archive.org streams, so this " +
                    "phone can stay in your pocket.",
                color = TextTertiary,
                style = Type.meta,
            )

            if (!nearbyGranted) {
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Surface3, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        "Android 13 and later hide nearby devices until an app asks.",
                        color = TextSecondary,
                        style = Type.meta,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= 33) {
                                permission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Allow device discovery", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            SectionHeader(
                title = "Nearby devices",
                detail = when {
                    Cast.deviceName != null -> Cast.deviceName.orEmpty()
                    Cast.devices.isNotEmpty() -> "${Cast.devices.size} found"
                    else -> "Searching this network"
                },
                connected = Cast.deviceName != null,
                busy = Cast.scanning && Cast.devices.isEmpty(),
            )

            if (Cast.deviceName != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Connected to ${Cast.deviceName}",
                        color = TextSecondary,
                        style = Type.meta,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { Cast.disconnect() }) {
                        Text("Stop", color = Danger, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Cast.devices.forEach { device ->
                DeviceRow(
                    name = device.name,
                    detail = device.detail,
                    icon = if (Cast.deviceName == device.name) Icons.Rounded.CastConnected else Icons.Rounded.Cast,
                ) {
                    onHandOff()
                    if (!Cast.connectTo(context, device.id)) Cast.cancelHandoff()
                }
            }

            if (Cast.devices.isEmpty() && Cast.deviceName == null) {
                Text(
                    "No Cast device yet. Both devices have to be on the same WiFi and the TV has " +
                        "to be awake on its home screen.",
                    color = TextTertiary,
                    style = Type.meta,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            Cast.initError?.let { reason ->
                Text(
                    "The Cast SDK didn't start: $reason",
                    color = Danger,
                    style = Type.meta,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Cast.error?.let { reason ->
                Text(
                    reason,
                    color = Danger,
                    style = Type.meta,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, detail: String, connected: Boolean, busy: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (connected) Icons.Rounded.CastConnected else Icons.Rounded.Tv,
            contentDescription = null,
            tint = if (connected) Accent else TextSecondary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (busy) {
            CircularProgressIndicator(
                color = Accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp),
            )
        } else {
            Text(detail, color = TextTertiary, style = Type.meta)
        }
    }
}

@Composable
private fun DeviceRow(name: String, detail: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .background(Surface3, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(detail, color = TextTertiary, style = Type.meta)
        }
    }
}
