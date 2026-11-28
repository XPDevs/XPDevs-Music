package app.spotless.mobile.cast

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.spotless.mobile.ui.Accent
import app.spotless.mobile.ui.Danger
import app.spotless.mobile.ui.OutlineSoft
import app.spotless.mobile.ui.SheetShape
import app.spotless.mobile.ui.Surface2
import app.spotless.mobile.ui.Surface3
import app.spotless.mobile.ui.TextPrimary
import app.spotless.mobile.ui.TextSecondary
import app.spotless.mobile.ui.TextTertiary
import app.spotless.mobile.ui.Type

/**
 * The Cast sheet: Chromecast devices and CastOS screens in one place.
 *
 * The Google Cast SDK ships its own picker dialog, but it is an AppCompat dialog that renders in
 * its own light theme and hides the reason it found nothing. Two things make casting work here
 * instead: discovery is driven explicitly through the MediaRouter (so a plain Compose screen can
 * list routes), and the nearby-WiFi permission that Android 13+ requires for Cast discovery is
 * asked for in place, with an explanation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(
    onDismiss: () -> Unit,
    onHandOff: () -> Unit,
    onSendQueue: () -> Unit,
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
        CastOs.init()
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
                "Play on a TV on this WiFi. Playback leaves this phone: the TV fetches the same " +
                    "archive.org streams.",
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

            // ---------------------------------------------------------------- Chromecast
            Spacer(Modifier.height(20.dp))
            SectionHeader(
                title = "Chromecast",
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
                    Cast.connectTo(context, device.id)
                }
            }

            if (Cast.devices.isEmpty() && Cast.deviceName == null) {
                Text(
                    "No Chromecast yet. Both devices have to be on the same WiFi and the TV " +
                        "has to be awake.",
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

            // ---------------------------------------------------------------- CastOS
            Spacer(Modifier.height(22.dp))
            SectionHeader(
                title = "CastOS screen",
                detail = when {
                    CastOs.casting -> "Playing on the CastOS screen"
                    CastOs.paired -> "Paired"
                    CastOs.pairing -> "Pairing"
                    else -> "Type the code on the TV"
                },
                connected = CastOs.paired,
                busy = CastOs.pairing && !CastOs.awaitingCode,
            )
            Text(
                "A CastOS screen is not a Chromecast: it shows an 11 digit code. Pair once and " +
                    "XPDevs Music sends it a music only player with your artwork and queue.",
                color = TextTertiary,
                style = Type.meta,
                modifier = Modifier.padding(top = 6.dp),
            )

            if (!CastOs.paired) {
                var codeText by remember { mutableStateOf(CastOs.code) }
                var passwordText by remember { mutableStateOf("") }
                Spacer(Modifier.height(10.dp))
                CodeField(
                    value = codeText,
                    onValueChange = { value ->
                        codeText = value.filter(Char::isDigit).take(11)
                    },
                    label = "Screen code",
                    hint = "123 4567 8901",
                )
                if (CastOs.awaitingCode) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "The screen is showing a 4 digit password. Type it here.",
                        color = Accent,
                        style = Type.meta,
                    )
                    Spacer(Modifier.height(8.dp))
                    CodeField(
                        value = passwordText,
                        onValueChange = { value -> passwordText = value.filter(Char::isDigit).take(4) },
                        label = "Password",
                        hint = "0000",
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            if (CastOs.awaitingCode) CastOs.verify(passwordText) else CastOs.pair(codeText)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(if (CastOs.awaitingCode) "Connect" else "Pair", fontWeight = FontWeight.SemiBold)
                    }
                    if (CastOs.pairing) {
                        Spacer(Modifier.width(14.dp))
                        TextButton(onClick = { CastOs.cancelPairing() }) {
                            Text("Cancel", color = TextSecondary)
                        }
                    }
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onSendQueue,
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            if (CastOs.casting) "Send this queue" else "Cast to the screen",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    TextButton(onClick = { CastOs.stopCasting() }) {
                        Text("Stop", color = TextSecondary)
                    }
                    TextButton(onClick = { CastOs.unpair() }) {
                        Text("Forget", color = Danger)
                    }
                }
            }
            CastOs.error?.let { reason ->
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
private fun DeviceRow(name: String, detail: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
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

@Composable
private fun CodeField(value: String, onValueChange: (String) -> Unit, label: String, hint: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label, color = TextTertiary) },
        placeholder = { Text(hint, color = TextTertiary) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Surface3,
            unfocusedContainerColor = Surface3,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary,
            cursorColor = Accent,
            focusedBorderColor = Accent,
            unfocusedBorderColor = OutlineSoft,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
