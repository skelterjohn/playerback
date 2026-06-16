package skelterjohn.playerback

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import skelterjohn.playerback.ui.theme.PlayerBackTheme

private val DialMargin = 16.dp
private const val SaveDebounceMillis = 400L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlayerBackTheme {
                val context = LocalContext.current
                var hasCameraPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                var hasAudioPermission by remember {
                    mutableStateOf(
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED,
                    )
                }
                val permissionsLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { results ->
                    hasCameraPermission = results[Manifest.permission.CAMERA] == true
                    hasAudioPermission = results[Manifest.permission.RECORD_AUDIO] == true
                }

                LaunchedEffect(Unit) {
                    val needed = buildList {
                        if (!hasCameraPermission) add(Manifest.permission.CAMERA)
                        if (!hasAudioPermission) add(Manifest.permission.RECORD_AUDIO)
                    }
                    if (needed.isNotEmpty()) {
                        permissionsLauncher.launch(needed.toTypedArray())
                    }
                }

                if (hasCameraPermission) {
                    val secondsState = remember { mutableIntStateOf(DurationStore.DEFAULT_SECONDS) }
                    var durationLoaded by remember { mutableStateOf(false) }
                    val hdEnabledState = remember { mutableStateOf(HdSettingsStore.DEFAULT_HD_ENABLED) }
                    var hdLoaded by remember { mutableStateOf(false) }
                    val mirrorEnabledState = remember { mutableStateOf(false) }
                    val dialProgressState = remember { mutableStateOf(MirrorDialProgress.None) }
                    val dialProgressFractionState = remember { mutableFloatStateOf(0f) }
                    var seconds by secondsState
                    var hdEnabled by hdEnabledState
                    var mirrorEnabled by mirrorEnabledState
                    var dialProgress by dialProgressState
                    var dialProgressFraction by dialProgressFractionState

                    val onMirrorDisable = remember {
                        { mirrorEnabledState.value = false }
                    }
                    val onDialProgress = remember {
                        { progress: MirrorDialProgress, fraction: Float ->
                            dialProgressState.value = progress
                            dialProgressFractionState.value = fraction
                        }
                    }
                    val onMirrorToggle = remember {
                        { mirrorEnabledState.value = !mirrorEnabledState.value }
                    }
                    val onSecondsChange = remember {
                        { value: Int -> secondsState.intValue = value }
                    }
                    val onHdToggle = remember {
                        { hdEnabledState.value = !hdEnabledState.value }
                    }

                    LaunchedEffect(Unit) {
                        seconds = DurationStore.loadClipSeconds(context)
                        durationLoaded = true
                        val loadedHd = HdSettingsStore.loadHdEnabled(context)
                        hdEnabledState.value = loadedHd
                        hdLoaded = true
                    }

                    LaunchedEffect(seconds, durationLoaded) {
                        if (!durationLoaded) return@LaunchedEffect
                        delay(SaveDebounceMillis)
                        DurationStore.saveClipSeconds(context, seconds)
                    }

                    LaunchedEffect(hdEnabled, hdLoaded) {
                        if (!hdLoaded) return@LaunchedEffect
                        delay(SaveDebounceMillis)
                        HdSettingsStore.saveHdEnabled(context, hdEnabled)
                    }

                    LaunchedEffect(mirrorEnabled) {
                        if (!mirrorEnabled) {
                            dialProgress = MirrorDialProgress.None
                            dialProgressFraction = 0f
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        MirrorCameraScreen(
                            seconds = seconds,
                            mirrorEnabled = mirrorEnabled,
                            hdEnabled = hdEnabled,
                            onHdToggle = onHdToggle,
                            recordAudio = hasAudioPermission,
                            onMirrorDisable = onMirrorDisable,
                            onDialProgress = onDialProgress,
                            modifier = Modifier.fillMaxSize(),
                        )
                        SecondsDial(
                            seconds = seconds,
                            onSecondsChange = onSecondsChange,
                            mirrorModeActive = mirrorEnabled,
                            onMirrorToggle = onMirrorToggle,
                            dialProgress = dialProgress,
                            dialProgressFraction = dialProgressFraction,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(DialMargin),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Camera permission is required",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
}
