package com.example.myapplication.webrtc

import android.app.Application
import org.webrtc.*
import java.nio.ByteBuffer

class WebRTCClient(
    private val application: Application,
    private val observer: PeerConnection.Observer,
    private val dataChannelObserver: DataChannel.Observer
) {
    private var peerConnectionFactory: PeerConnectionFactory? = null
    var peerConnection: PeerConnection? = null
    var dataChannel: DataChannel? = null
    
    val eglBaseContext: EglBase.Context by lazy { EglBase.create().eglBaseContext }
    var localVideoTrack: VideoTrack? = null
    var videoCapturer: VideoCapturer? = null
    var surfaceTextureHelper: SurfaceTextureHelper? = null

    init {
        initWebRTC()
    }

    private fun initWebRTC() {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(application)
                .setEnableInternalTracer(true)
                .createInitializationOptions()
        )
        val defaultVideoEncoderFactory = DefaultVideoEncoderFactory(eglBaseContext, true, true)
        val defaultVideoDecoderFactory = DefaultVideoDecoderFactory(eglBaseContext)

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(defaultVideoEncoderFactory)
            .setVideoDecoderFactory(defaultVideoDecoderFactory)
            .createPeerConnectionFactory()
    }

    fun startLocalVideoCapture() {
        val enumerator = Camera2Enumerator(application)
        val deviceNames = enumerator.deviceNames
        var frontCamera: String? = null
        for (deviceName in deviceNames) {
            if (enumerator.isFrontFacing(deviceName)) {
                frontCamera = deviceName
                break
            }
        }
        
        if (frontCamera != null) {
            videoCapturer = enumerator.createCapturer(frontCamera, null)
            surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBaseContext)
            val videoSource = peerConnectionFactory?.createVideoSource(videoCapturer!!.isScreencast)
            videoCapturer?.initialize(surfaceTextureHelper, application, videoSource?.capturerObserver)
            videoCapturer?.startCapture(1280, 720, 30)

            localVideoTrack = peerConnectionFactory?.createVideoTrack("LOCAL_VIDEO", videoSource)
        }
    }
    
    fun toggleVideo(isEnabled: Boolean) {
        localVideoTrack?.setEnabled(isEnabled)
    }

    fun initializePeerConnection(isCaller: Boolean) {
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers)
        rtcConfig.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN

        peerConnection = peerConnectionFactory?.createPeerConnection(rtcConfig, observer)
        
        localVideoTrack?.let { track ->
            peerConnection?.addTrack(track, listOf("ARDAMS"))
        }

        if (isCaller) {
            val dcInit = DataChannel.Init()
            dataChannel = peerConnection?.createDataChannel("trans_channel", dcInit)
            dataChannel?.registerObserver(dataChannelObserver)
        }
    }

    fun call(sdpObserver: SdpObserver, isVideoCall: Boolean) {
        val mediaConstraints = MediaConstraints()
        mediaConstraints.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mediaConstraints.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
        peerConnection?.createOffer(sdpObserver, mediaConstraints)
    }

    fun answer(sdpObserver: SdpObserver, isVideoCall: Boolean) {
        val mediaConstraints = MediaConstraints()
        mediaConstraints.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mediaConstraints.mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
        peerConnection?.createAnswer(sdpObserver, mediaConstraints)
    }

    fun onRemoteSessionReceived(description: SessionDescription) {
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onSetSuccess() {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, description)
    }

    fun addIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun sendMessage(message: String) {
        val buffer = ByteBuffer.wrap(message.toByteArray(Charsets.UTF_8))
        dataChannel?.send(DataChannel.Buffer(buffer, false))
    }

    fun close() {
        videoCapturer?.stopCapture()
        videoCapturer?.dispose()
        surfaceTextureHelper?.dispose()
        dataChannel?.close()
        peerConnection?.close()
        peerConnectionFactory?.dispose()
    }
}
