package com.example.myapplication.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myapplication.webrtc.SignalingClient
import com.example.myapplication.webrtc.SignalingListener
import com.example.myapplication.webrtc.WebRTCClient
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import org.webrtc.*
import java.util.Locale

enum class SupportedLanguage(
    val displayName: String,
    val mlKitCode: String,
    val speechCode: String,
    val locale: Locale
) {
    ENGLISH("English", TranslateLanguage.ENGLISH, "en-US", Locale("en", "US")),
    HINDI("Hindi", TranslateLanguage.HINDI, "hi-IN", Locale("hi", "IN")),
    MARATHI("Marathi", TranslateLanguage.MARATHI, "mr-IN", Locale("mr", "IN"))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallScreen(
    targetUid: String,
    isCaller: Boolean,
    isVideoCall: Boolean,
    incomingCallId: String? = null,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application

    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var isSpeakerOn by remember { mutableStateOf(audioManager.isSpeakerphoneOn) }
    var isCameraOn by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        audioManager.isSpeakerphoneOn = true
        isSpeakerOn = true
        onDispose {
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = false
        }
    }

    var callStatus by remember { mutableStateOf("Initializing...") }
    var sentText by remember { mutableStateOf("Say something...") }
    var receivedText by remember { mutableStateOf("Waiting for messages...") }
    var translatedText by remember { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }

    var myLanguage by remember { mutableStateOf(SupportedLanguage.ENGLISH) }
    var partnerLanguage by remember { mutableStateOf(SupportedLanguage.HINDI) }
    
    var myLanguageExpanded by remember { mutableStateOf(false) }
    var partnerLanguageExpanded by remember { mutableStateOf(false) }

    val myUid = FirebaseAuth.getInstance().currentUser?.uid ?: return

    // ----- TRANSLATION & TTS SETUP -----
    val translator = remember(myLanguage, partnerLanguage) {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(partnerLanguage.mlKitCode)
            .setTargetLanguage(myLanguage.mlKitCode)
            .build()
        Translation.getClient(options)
    }

    val currentTranslator by rememberUpdatedState(translator)

    var isModelReady by remember { mutableStateOf(false) }

    LaunchedEffect(translator) {
        isModelReady = false
        translator.downloadModelIfNeeded().addOnCompleteListener {
            if (it.isSuccessful) {
                Log.d("CallScreen", "Translation model ready")
                isModelReady = true
            } else {
                Log.e("CallScreen", "Translation model failed", it.exception)
            }
        }
    }

    DisposableEffect(translator) {
        onDispose {
            translator.close()
        }
    }

    var tts: TextToSpeech? by remember { mutableStateOf(null) }
    DisposableEffect(myLanguage) {
        val textToSpeech = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = myLanguage.locale
            }
        }
        tts = textToSpeech
        onDispose {
            textToSpeech.stop()
            textToSpeech.shutdown()
        }
    }

    // ----- SPEECH RECOGNIZER SETUP -----
    val speechRecognizer = remember { SpeechRecognizer.createSpeechRecognizer(context) }
    var webRTCClient by remember { mutableStateOf<WebRTCClient?>(null) }
    
    val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { isListening = true }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { isListening = false }
        override fun onError(error: Int) { isListening = false }
        override fun onResults(results: Bundle?) {
            isListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            if (!matches.isNullOrEmpty()) {
                val recognizedText = matches[0]
                sentText = recognizedText
                // Send over WebRTC
                webRTCClient?.sendMessage(recognizedText)
            }
        }
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    DisposableEffect(Unit) {
        speechRecognizer.setRecognitionListener(recognitionListener)
        onDispose { speechRecognizer.destroy() }
    }

    val cameraAndMicPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { permissions ->
            val audioGranted = permissions[Manifest.permission.RECORD_AUDIO] ?: false
            val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false
            if (audioGranted && cameraGranted) {
                Log.d("CallScreen", "Mic and Camera permissions granted")
            }
        }
    )

    // ----- WEBRTC & SIGNALING SETUP -----
    var signalingClient by remember { mutableStateOf<SignalingClient?>(null) }
    var callId by remember { mutableStateOf(incomingCallId ?: "") }
    var remoteVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }

    LaunchedEffect(Unit) {
        if (isVideoCall) {
            cameraAndMicPermission.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA))
        } else {
            cameraAndMicPermission.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        }
        
        if (isCaller && callId.isEmpty()) {
            callId = FirebaseFirestore.getInstance().collection("calls").document().id
        }

        callStatus = if (isCaller) "Dialing..." else "Connecting..."
        
        signalingClient = SignalingClient(object : SignalingListener {
            override fun onOfferReceived(incomingId: String, offer: SessionDescription) {
                // Handled in Dashboard technically, but if hit here:
            }
            override fun onAnswerReceived(answer: SessionDescription) {
                Log.d("CallScreen", "Answer received")
                webRTCClient?.onRemoteSessionReceived(answer)
            }
            override fun onIceCandidateReceived(candidate: IceCandidate) {
                webRTCClient?.addIceCandidate(candidate)
            }
            override fun onCallEnded() {
                callStatus = "Call Ended"
                onEndCall()
            }
        })

        val dcObserver = object : DataChannel.Observer {
            override fun onBufferedAmountChange(p0: Long) {}
            override fun onStateChange() {
                callStatus = "Connected"
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                val data = ByteArray(buffer.data.remaining())
                buffer.data.get(data)
                val text = String(data, Charsets.UTF_8)
                receivedText = text

                // Translate & Speak
                if (myLanguage == partnerLanguage) {
                    translatedText = text
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
                } else if (!isModelReady) {
                    translatedText = "[Downloading Model... Please Wait]"
                } else {
                    currentTranslator.translate(text).addOnSuccessListener { res ->
                        translatedText = res
                        tts?.speak(res, TextToSpeech.QUEUE_FLUSH, null, null)
                    }.addOnFailureListener {
                        translatedText = "[Translation Failed]"
                    }
                }
            }
        }

        val peerObserver = object : PeerConnection.Observer {
            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (state == PeerConnection.IceConnectionState.DISCONNECTED) {
                    callStatus = "Disconnected"
                }
            }
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(candidate: IceCandidate) {
                if (callId.isNotEmpty()) {
                    signalingClient?.sendIceCandidate(callId, isCaller, candidate)
                }
            }
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { track ->
                    remoteVideoTrack = track
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let {
                    remoteVideoTrack = null
                }
            }
            override fun onDataChannel(dc: DataChannel) {
                dc.registerObserver(dcObserver)
                webRTCClient?.dataChannel = dc
            }
            override fun onRenegotiationNeeded() {}
        }

        val rtc = WebRTCClient(application, peerObserver, dcObserver)
        if (isVideoCall) {
            rtc.startLocalVideoCapture()
        }
        rtc.initializePeerConnection(isCaller)
        webRTCClient = rtc

        // Connect Sequence
        if (isCaller) {
            rtc.call(object : SdpObserver {
                override fun onCreateSuccess(offer: SessionDescription) {
                    rtc.peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onSetSuccess() {
                            signalingClient?.initiateCall(callId, myUid, targetUid, isVideoCall, offer)
                        }
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, offer)
                }
                override fun onSetSuccess() {}
                override fun onCreateFailure(p0: String?) {}
                override fun onSetFailure(p0: String?) {}
            }, isVideoCall)
        } else {
            // It's the receiver, we should apply the offer and create answer
            FirebaseFirestore.getInstance().collection("calls").document(callId).get()
                .addOnSuccessListener { doc ->
                    val offerSdp = doc.getString("sdp") ?: return@addOnSuccessListener
                    val offer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
                    rtc.onRemoteSessionReceived(offer)
                    
                    rtc.answer(object : SdpObserver {
                        override fun onCreateSuccess(answer: SessionDescription) {
                            rtc.peerConnection?.setLocalDescription(object: SdpObserver {
                                override fun onCreateSuccess(p0: SessionDescription?) {}
                                override fun onSetSuccess() {
                                    signalingClient?.answerCall(callId, answer)
                                }
                                override fun onCreateFailure(p0: String?) {}
                                override fun onSetFailure(p0: String?) {}
                            }, answer)
                        }
                        override fun onSetSuccess() {}
                        override fun onCreateFailure(p0: String?) {}
                        override fun onSetFailure(p0: String?) {}
                    }, isVideoCall)
                }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (callId.isNotEmpty()) signalingClient?.endCall(callId)
            webRTCClient?.close()
        }
    }

    // ----- UI -----
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live Translation Call") },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Remote Video Background
            val remoteTrack = remoteVideoTrack
            if (isVideoCall && remoteTrack != null) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        org.webrtc.SurfaceViewRenderer(ctx).apply {
                            init(webRTCClient?.eglBaseContext, null)
                            setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            setEnableHardwareScaler(true)
                            remoteTrack.addSink(this)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black))
            }

            // Local Video PIP
            val localTrack = webRTCClient?.localVideoTrack
            if (localTrack != null) {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        org.webrtc.SurfaceViewRenderer(ctx).apply {
                            init(webRTCClient?.eglBaseContext, null)
                            setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                            setEnableHardwareScaler(true)
                            setZOrderMediaOverlay(true)
                            setMirror(true)
                            localTrack.addSink(this)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 80.dp, end = 24.dp)
                        .size(100.dp, 140.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
            }

            // Foreground Column
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
            
            // Status bar
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = callStatus,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp).align(Alignment.CenterHorizontally),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Language Selectors
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                // My Language
                Box {
                    OutlinedButton(onClick = { myLanguageExpanded = true }) {
                        Text("Me: ${myLanguage.displayName}")
                    }
                    DropdownMenu(
                        expanded = myLanguageExpanded,
                        onDismissRequest = { myLanguageExpanded = false }
                    ) {
                        SupportedLanguage.values().forEach { lang ->
                            DropdownMenuItem(
                                text = { Text(lang.displayName) },
                                onClick = {
                                    myLanguage = lang
                                    myLanguageExpanded = false
                                }
                            )
                        }
                    }
                }

                // Partner Language
                Box {
                    OutlinedButton(onClick = { partnerLanguageExpanded = true }) {
                        Text("Partner: ${partnerLanguage.displayName}")
                    }
                    DropdownMenu(
                        expanded = partnerLanguageExpanded,
                        onDismissRequest = { partnerLanguageExpanded = false }
                    ) {
                        SupportedLanguage.values().forEach { lang ->
                            DropdownMenuItem(
                                text = { Text(lang.displayName) },
                                onClick = {
                                    partnerLanguage = lang
                                    partnerLanguageExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Transcript Display
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text("You sent (${myLanguage.displayName}):", color = Color.Gray, style = MaterialTheme.typography.labelLarge)
                Text(sentText, style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(24.dp))
                
                Text("Partner sent:", color = Color.Gray, style = MaterialTheme.typography.labelLarge)
                Text(receivedText, style = MaterialTheme.typography.bodyLarge)
                Spacer(modifier = Modifier.height(12.dp))
                
                Text("Translated (${myLanguage.displayName}):", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(translatedText, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                
                Spacer(modifier = Modifier.weight(1f))
                
                // Audio and Save Transcript Controls
                Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { 
                            isSpeakerOn = !isSpeakerOn
                            audioManager.isSpeakerphoneOn = isSpeakerOn
                        }) {
                            Text(if (isSpeakerOn) "Speaker: ON" else "Speaker: OFF")
                        }
                        
                        if (isVideoCall) {
                            OutlinedButton(onClick = {
                                isCameraOn = !isCameraOn
                                webRTCClient?.toggleVideo(isCameraOn)
                            }) {
                                Text(if (isCameraOn) "Camera: ON" else "Camera: OFF")
                            }
                        }
                    }
                    
                    OutlinedButton(onClick = {
                        val transcript = hashMapOf(
                            "sent" to sentText,
                            "received" to receivedText,
                            "translated" to translatedText,
                            "timestamp" to System.currentTimeMillis()
                        )
                        FirebaseFirestore.getInstance().collection("users").document(myUid)
                            .collection("transcripts").add(transcript)
                            .addOnSuccessListener {
                                Toast.makeText(context, "Transcript Saved!", Toast.LENGTH_SHORT).show()
                            }
                    }) {
                        Text("Save Transcript")
                    }
                }
            }

            // Controls
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Mic Button
                FilledIconButton(
                    onClick = {
                        if (isListening) {
                            speechRecognizer.stopListening()
                        } else {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, myLanguage.speechCode)
                            }
                            speechRecognizer.startListening(intent)
                        }
                    },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isListening) Color.Green else MaterialTheme.colorScheme.secondary
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Speak", modifier = Modifier.size(32.dp))
                }

                // Hangup Button
                FilledIconButton(
                    onClick = { onEndCall() },
                    modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.Red)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "End Call", tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
            }
        } // End of Box
    } // End of Scaffold padding block
}
