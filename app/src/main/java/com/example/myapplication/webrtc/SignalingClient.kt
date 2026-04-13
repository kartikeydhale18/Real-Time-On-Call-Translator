package com.example.myapplication.webrtc

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription

interface SignalingListener {
    fun onOfferReceived(callId: String, offer: SessionDescription)
    fun onAnswerReceived(answer: SessionDescription)
    fun onIceCandidateReceived(candidate: IceCandidate)
    fun onCallEnded()
}

class SignalingClient(private val listener: SignalingListener) {
    private val db = FirebaseFirestore.getInstance()
    private val TAG = "SignalingClient"

    fun observeIncomingCalls(myUid: String) {
        // Standard WebRTC Firebase layout
        db.collection("calls")
            .whereEqualTo("targetUid", myUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener

                for (change in snapshot.documentChanges) {
                    val data = change.document
                    if (change.type == com.google.firebase.firestore.DocumentChange.Type.ADDED) {
                        val type = data.getString("type")
                        if (type == "OFFER") {
                            val sdp = data.getString("sdp") ?: ""
                            val callerUid = data.getString("callerUid") ?: ""
                            Log.d(TAG, "Incoming Offer from $callerUid")
                            listener.onOfferReceived(
                                data.id,
                                SessionDescription(SessionDescription.Type.OFFER, sdp)
                            )
                        }
                    }
                }
            }
    }

    fun initiateCall(callId: String, callerUid: String, targetUid: String, isVideoCall: Boolean, offer: SessionDescription) {
        val callRef = db.collection("calls").document(callId)
        val callMap = hashMapOf(
            "callerUid" to callerUid,
            "targetUid" to targetUid,
            "type" to "OFFER",
            "sdp" to offer.description,
            "isVideoCall" to isVideoCall
        )
        callRef.set(callMap).addOnSuccessListener {
            listenForAnswer(callId)
            listenForIceCandidates(callId, "receiverCandidates")
            listenForCallEnd(callId)
        }
    }

    fun answerCall(callId: String, answer: SessionDescription) {
        db.collection("calls").document(callId).update(
            "type", "ANSWER",
            "sdp", answer.description
        ).addOnSuccessListener {
            listenForIceCandidates(callId, "callerCandidates")
            listenForCallEnd(callId)
        }
    }

    private fun listenForAnswer(callId: String) {
        db.collection("calls").document(callId).addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
            if (snapshot.getString("type") == "ANSWER") {
                val sdp = snapshot.getString("sdp") ?: ""
                listener.onAnswerReceived(SessionDescription(SessionDescription.Type.ANSWER, sdp))
            }
        }
    }

    private fun listenForCallEnd(callId: String) {
        db.collection("calls").document(callId).addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null || !snapshot.exists()) {
                listener.onCallEnded()
            }
        }
    }

    fun sendIceCandidate(callId: String, isCaller: Boolean, candidate: IceCandidate) {
        if (callId.isEmpty()) return
        val collectionName = if (isCaller) "callerCandidates" else "receiverCandidates"
        val candidateMap = hashMapOf(
            "serverUrl" to candidate.serverUrl,
            "sdpMid" to candidate.sdpMid,
            "sdpMLineIndex" to candidate.sdpMLineIndex,
            "sdp" to candidate.sdp
        )
        db.collection("calls").document(callId).collection(collectionName).add(candidateMap)
    }

    private fun listenForIceCandidates(callId: String, collectionName: String) {
        db.collection("calls").document(callId).collection(collectionName)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                for (change in snapshot.documentChanges) {
                    if (change.type == com.google.firebase.firestore.DocumentChange.Type.ADDED) {
                        val data = change.document
                        val candidate = IceCandidate(
                            data.getString("sdpMid") ?: "",
                            data.getLong("sdpMLineIndex")?.toInt() ?: 0,
                            data.getString("sdp") ?: ""
                        )
                        listener.onIceCandidateReceived(candidate)
                    }
                }
            }
    }

    fun endCall(callId: String) {
        db.collection("calls").document(callId).delete()
    }
}
