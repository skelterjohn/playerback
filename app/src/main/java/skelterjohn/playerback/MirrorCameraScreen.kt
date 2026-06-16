package skelterjohn.playerback

import android.content.ContentValues
import android.content.Context
import android.app.ActivityManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

private const val TAG = "MirrorCameraScreen"
private const val DialProgressUpdateIntervalMs = 50L
private val MirrorPreviewSdResolution = Size(640, 480)
private val MirrorPreviewHdResolution = Size(1280, 720)

private enum class MirrorPhase {
    Live,
    Recording,
    Playing,
}

@Composable
fun MirrorCameraScreen(
    seconds: Int,
    mirrorEnabled: Boolean,
    hdEnabled: Boolean,
    onHdToggle: () -> Unit,
    recordAudio: Boolean,
    onMirrorDisable: () -> Unit,
    onDialProgress: (MirrorDialProgress, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentSeconds by rememberUpdatedState(seconds)
    val currentMirrorEnabled by rememberUpdatedState(mirrorEnabled)
    val currentRecordAudio by rememberUpdatedState(recordAudio)

    var phase by remember { mutableStateOf(MirrorPhase.Live) }
    var playbackFile by remember { mutableStateOf<File?>(null) }
    var playbackComplete by remember { mutableStateOf<CompletableDeferred<Unit>?>(null) }
    var saveClipEnabled by remember { mutableStateOf(false) }
    val currentSaveClipEnabled by rememberUpdatedState(saveClipEnabled)
    val currentOnDialProgress by rememberUpdatedState(onDialProgress)

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }
    val videoCaptureHolder = remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    val activeRecording = remember { mutableStateOf<Recording?>(null) }
    val cameraBound = remember { mutableStateOf(false) }
    val recordingQualitySelector = remember(context, hdEnabled) {
        mirrorRecordingQualitySelector(context, hdEnabled)
    }
    val playbackHolder = remember(context) { MirrorPlaybackHolder(context) }

    DisposableEffect(playbackHolder) {
        onDispose { playbackHolder.release() }
    }

    DisposableEffect(lifecycleOwner, hdEnabled) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        val listener = Runnable {
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder()
                .setResolutionSelector(mirrorPreviewResolutionSelector(hdEnabled))
                .build()
                .also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
            val recorder = Recorder.Builder()
                .setQualitySelector(recordingQualitySelector)
                .build()
            val videoCapture = VideoCapture.withOutput(recorder)
            videoCaptureHolder.value = videoCapture
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    videoCapture,
                )
                cameraBound.value = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind camera", e)
                cameraBound.value = false
            }
        }
        cameraProviderFuture.addListener(listener, executor)
        onDispose {
            activeRecording.value?.stop()
            activeRecording.value = null
            cameraProviderFuture.addListener(
                {
                    cameraProviderFuture.get().unbindAll()
                    cameraBound.value = false
                },
                executor,
            )
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                activeRecording.value?.stop()
                activeRecording.value = null
                playbackHolder.stop()
                playbackComplete?.complete(Unit)
                onMirrorDisable()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(playbackFile) {
        val file = playbackFile
        if (file == null) {
            playbackHolder.stop()
            return@LaunchedEffect
        }
        playbackHolder.play(
            file = file,
            onComplete = { playbackComplete?.complete(Unit) },
            onProgress = { currentOnDialProgress(MirrorDialProgress.Playing, it) },
        )
    }

    LaunchedEffect(mirrorEnabled) {
        if (!mirrorEnabled) {
            activeRecording.value?.stop()
            activeRecording.value = null
            playbackHolder.stop()
            playbackComplete?.complete(Unit)
            phase = MirrorPhase.Live
            playbackFile = null
            onDialProgress(MirrorDialProgress.None, 0f)
            return@LaunchedEffect
        }

        while (isActive && currentMirrorEnabled) {
            snapshotFlow { cameraBound.value to videoCaptureHolder.value }
                .filter { (bound, capture) -> bound && capture != null }
                .first()

            if (!isActive || !currentMirrorEnabled) break

            val clipSeconds = currentSeconds.coerceIn(SecondsDialMin, SecondsDialMax)
            phase = MirrorPhase.Recording
            onDialProgress(MirrorDialProgress.Recording, 0f)

            val file = try {
                recordClip(
                    context = context,
                    scope = this,
                    videoCapture = videoCaptureHolder.value!!,
                    durationSeconds = clipSeconds,
                    recordAudio = currentRecordAudio,
                    onRecordingStarted = { activeRecording.value = it },
                    onProgress = { onDialProgress(MirrorDialProgress.Recording, it) },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Recording failed", e)
                if (!currentMirrorEnabled) break
                delay(500)
                continue
            } finally {
                activeRecording.value = null
            }

            if (!isActive || !currentMirrorEnabled) {
                file.delete()
                break
            }

            if (!file.exists() || file.length() == 0L) {
                Log.e(TAG, "Recorded clip missing or empty: ${file.absolutePath}")
                file.delete()
                delay(500)
                continue
            }
            Log.d(TAG, "Recorded clip ${file.length()} bytes: ${file.absolutePath}")

            saveClipEnabled = false
            phase = MirrorPhase.Playing
            onDialProgress(MirrorDialProgress.Playing, 0f)
            val deferred = CompletableDeferred<Unit>()
            playbackComplete = deferred
            playbackFile = file
            var playbackCancelled = false
            try {
                deferred.await()
            } catch (e: CancellationException) {
                playbackCancelled = true
                file.delete()
                throw e
            } finally {
                playbackFile = null
                playbackComplete = null
                phase = MirrorPhase.Live
                onDialProgress(MirrorDialProgress.None, 0f)
            }

            if (!playbackCancelled) {
                if (currentSaveClipEnabled) {
                    if (persistMirrorClip(context, file)) {
                        file.delete()
                    } else {
                        Log.w(TAG, "Save failed; keeping cache file ${file.absolutePath}")
                    }
                } else {
                    file.delete()
                }
            }

            if (!isActive || !currentMirrorEnabled) {
                break
            }
        }

        phase = MirrorPhase.Live
        playbackFile = null
        onDialProgress(MirrorDialProgress.None, 0f)
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (phase == MirrorPhase.Playing) 0f else 1f),
        )
        AndroidView(
            factory = { playbackHolder.textureView },
            modifier = Modifier
                .fillMaxSize()
                .alpha(if (phase == MirrorPhase.Playing) 1f else 0f),
        )
        if (phase == MirrorPhase.Recording) {
            MirrorRecordStopButton(
                onStop = { activeRecording.value?.stop() },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
            )
        }
        if (phase == MirrorPhase.Playing) {
            MirrorSaveToggleButton(
                saveEnabled = saveClipEnabled,
                onToggle = { saveClipEnabled = !saveClipEnabled },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
            )
        }
        if (!mirrorEnabled) {
            HdToggleButton(
                hdEnabled = hdEnabled,
                onToggle = onHdToggle,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp),
            )
        }
    }
}

@Composable
private fun HdToggleButton(
    hdEnabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onToggle,
        modifier = modifier
            .size(56.dp)
            .background(
                if (hdEnabled) Color.White.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.45f),
                CircleShape,
            ),
    ) {
        Text(
            text = "HD",
            color = if (hdEnabled) Color.Black else Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun MirrorRecordStopButton(
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onStop,
        modifier = modifier
            .size(56.dp)
            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
    ) {
        Box(
            Modifier
                .size(22.dp)
                .background(Color.White, RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun MirrorSaveToggleButton(
    saveEnabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onToggle,
        modifier = modifier
            .size(56.dp)
            .background(
                if (saveEnabled) Color.White.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.45f),
                CircleShape,
            ),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_save),
            contentDescription = "Save clip",
            tint = if (saveEnabled) Color.Black else Color.White,
            modifier = Modifier.size(24.dp),
        )
    }
}

private class MirrorPlaybackHolder(context: Context) {
    val textureView = TextureView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    private val player = ExoPlayer.Builder(context).build().apply {
        volume = 1f
        setVideoTextureView(textureView)
    }

    private var progressRunnable: Runnable? = null
    private var playbackListener: Player.Listener? = null

    init {
        textureView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateFillTransform(player.videoSize)
        }
    }

    fun play(
        file: File,
        onComplete: () -> Unit,
        onProgress: (Float) -> Unit,
    ) {
        stop()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                Log.d(TAG, "Playback state=$playbackState for ${file.name}")
                when (playbackState) {
                    Player.STATE_READY -> startProgressUpdates(onProgress)
                    Player.STATE_ENDED -> {
                        stopProgressUpdates()
                        onProgress(1f)
                        onComplete()
                    }
                    Player.STATE_IDLE -> stopProgressUpdates()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Playback error for ${file.absolutePath}", error)
                stopProgressUpdates()
                onComplete()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                textureView.post { updateFillTransform(videoSize) }
            }
        }
        playbackListener = listener
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(file.toUri()))
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        stopProgressUpdates()
        playbackListener?.let {
            player.removeListener(it)
            playbackListener = null
        }
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        stop()
        player.clearVideoTextureView(textureView)
        player.release()
    }

    private fun startProgressUpdates(onProgress: (Float) -> Unit) {
        stopProgressUpdates()
        val runnable = object : Runnable {
            override fun run() {
                val duration = player.duration
                if (duration > 0) {
                    onProgress(
                        (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f),
                    )
                }
                if (player.isPlaying) {
                    textureView.postDelayed(this, DialProgressUpdateIntervalMs)
                }
            }
        }
        progressRunnable = runnable
        textureView.postDelayed(runnable, DialProgressUpdateIntervalMs)
    }

    private fun stopProgressUpdates() {
        progressRunnable?.let { textureView.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun updateFillTransform(videoSize: VideoSize) {
        applyMirroredFillCenterTransform(textureView, videoSize.width, videoSize.height)
    }
}

private fun applyMirroredFillCenterTransform(textureView: TextureView, videoWidth: Int, videoHeight: Int) {
    if (videoWidth <= 0 || videoHeight <= 0) return
    val viewWidth = textureView.width.toFloat()
    val viewHeight = textureView.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return

    val videoAspect = videoWidth / videoHeight.toFloat()
    val viewAspect = viewWidth / viewHeight
    val scaleX: Float
    val scaleY: Float
    if (videoAspect > viewAspect) {
        scaleX = videoAspect / viewAspect
        scaleY = 1f
    } else {
        scaleX = 1f
        scaleY = viewAspect / videoAspect
    }
    val matrix = Matrix()
    matrix.setScale(-scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    textureView.setTransform(matrix)
}

private fun mirrorPreviewResolutionSelector(hdEnabled: Boolean): ResolutionSelector {
    val target = if (hdEnabled) MirrorPreviewHdResolution else MirrorPreviewSdResolution
    return ResolutionSelector.Builder()
        .setResolutionStrategy(
            ResolutionStrategy(
                target,
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
            ),
        )
        .build()
}

private fun mirrorRecordingQualitySelector(context: Context, hdEnabled: Boolean): QualitySelector {
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    if (activityManager.isLowRamDevice && !hdEnabled) {
        return QualitySelector.from(Quality.SD)
    }
    return if (hdEnabled) {
        QualitySelector.fromOrderedList(
            listOf(Quality.HD, Quality.SD),
            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
        )
    } else {
        QualitySelector.from(Quality.SD)
    }
}

private suspend fun recordClip(
    context: Context,
    scope: CoroutineScope,
    videoCapture: VideoCapture<Recorder>,
    durationSeconds: Int,
    recordAudio: Boolean,
    onRecordingStarted: (Recording) -> Unit,
    onProgress: (Float) -> Unit,
): File = suspendCancellableCoroutine { cont ->
    val file = File(context.cacheDir, "mirror_${System.currentTimeMillis()}.mp4")
    val outputOptions = FileOutputOptions.Builder(file).build()
    val executor = ContextCompat.getMainExecutor(context)
    var recording: Recording? = null
    var stopTimer: kotlinx.coroutines.Job? = null
    var recordingStartMs = 0L

    cont.invokeOnCancellation {
        stopTimer?.cancel()
        recording?.stop()
        file.delete()
    }

    val pendingRecording = videoCapture.output.prepareRecording(context, outputOptions)
    recording = if (recordAudio) {
        pendingRecording.withAudioEnabled()
    } else {
        pendingRecording
    }.start(executor) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    onRecordingStarted(recording!!)
                    recordingStartMs = System.currentTimeMillis()
                    val durationMs = durationSeconds * 1000L
                    stopTimer = scope.launch {
                        val startTime = recordingStartMs
                        while (isActive) {
                            val elapsed = System.currentTimeMillis() - startTime
                            val progress = (elapsed / durationMs.toFloat()).coerceIn(0f, 1f)
                            onProgress(progress)
                            if (progress >= 1f) break
                            delay(DialProgressUpdateIntervalMs)
                        }
                        recording?.stop()
                    }
                }
                is VideoRecordEvent.Finalize -> {
                    stopTimer?.cancel()
                    if (!cont.isCancelled && recordingStartMs > 0L) {
                        val durationMs = durationSeconds * 1000L
                        val elapsed = System.currentTimeMillis() - recordingStartMs
                        onProgress((elapsed / durationMs.toFloat()).coerceIn(0f, 1f))
                    }
                    if (cont.isCancelled) {
                        file.delete()
                        return@start
                    }
                    if (event.hasError()) {
                        file.delete()
                        cont.resumeWithException(
                            RuntimeException("Recording failed: ${event.error}"),
                        )
                    } else {
                        cont.resume(file)
                    }
                }
            }
        }
}

private fun persistMirrorClip(context: Context, source: File): Boolean {
    val displayName = "PlayerBack_${System.currentTimeMillis()}.mp4"
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/PlayerBack")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: return false
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Log.d(TAG, "Saved clip to gallery: $displayName")
            true
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)?.resolve("saved")
                ?: return false
            moviesDir.mkdirs()
            val dest = File(moviesDir, displayName)
            source.copyTo(dest, overwrite = true)
            Log.d(TAG, "Saved clip to ${dest.absolutePath}")
            true
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to persist mirror clip", e)
        false
    }
}
