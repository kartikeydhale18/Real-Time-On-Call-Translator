package com.example.myapplication

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.myapplication.ui.AuthScreen
import com.example.myapplication.ui.CallScreen
import com.example.myapplication.ui.DashboardScreen
import com.example.myapplication.ui.HistoryScreen
import com.example.myapplication.ui.IncomingCallScreen
import com.example.myapplication.ui.theme.MyApplicationTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

enum class AppState { AUTH, DASHBOARD, INCOMING_CALL, CALL, TRANSCRIPT_HISTORY }

class MainActivity : ComponentActivity() {
    private var appState by mutableStateOf(AppState.AUTH)
    private var callTargetUid by mutableStateOf("")
    private var isCaller by mutableStateOf(false)
    private var incomingCallId by mutableStateOf<String?>(null)
    private var isVideoCall by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) {
            appState = AppState.DASHBOARD
            listenForIncomingCalls(auth.currentUser!!.uid)
        }

        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    when (appState) {
                        AppState.AUTH -> {
                            AuthScreen(onAuthSuccess = {
                                appState = AppState.DASHBOARD
                                listenForIncomingCalls(auth.currentUser!!.uid)
                            })
                        }
                        AppState.DASHBOARD -> {
                            DashboardScreen(
                                onLogout = { appState = AppState.AUTH },
                                onHistoryClick = { appState = AppState.TRANSCRIPT_HISTORY },
                                onCallUser = { selectedUid, isVideo ->
                                    isCaller = true
                                    callTargetUid = selectedUid
                                    incomingCallId = null
                                    isVideoCall = isVideo
                                    appState = AppState.CALL
                                }
                            )
                        }
                        AppState.INCOMING_CALL -> {
                            IncomingCallScreen(
                                callerUid = callTargetUid,
                                isVideoCall = isVideoCall,
                                onAccept = {
                                    appState = AppState.CALL
                                },
                                onDecline = {
                                    incomingCallId?.let { id ->
                                        FirebaseFirestore.getInstance().collection("calls").document(id).delete()
                                    }
                                    incomingCallId = null
                                    appState = AppState.DASHBOARD
                                }
                            )
                        }
                        AppState.CALL -> {
                            CallScreen(
                                targetUid = callTargetUid,
                                isCaller = isCaller,
                                isVideoCall = isVideoCall,
                                incomingCallId = incomingCallId,
                                onEndCall = {
                                    appState = AppState.DASHBOARD
                                    incomingCallId = null
                                }
                            )
                        }
                        AppState.TRANSCRIPT_HISTORY -> {
                            HistoryScreen(
                                onBackClick = { appState = AppState.DASHBOARD }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun listenForIncomingCalls(myUid: String) {
        FirebaseFirestore.getInstance().collection("calls")
            .whereEqualTo("targetUid", myUid)
            .whereEqualTo("type", "OFFER")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                for (doc in snapshot.documentChanges) {
                    if (doc.type == com.google.firebase.firestore.DocumentChange.Type.ADDED) {
                        // We have an incoming call!
                        val caller = doc.document.getString("callerUid") ?: ""
                        val isVideo = doc.document.getBoolean("isVideoCall") ?: false
                        incomingCallId = doc.document.id
                        isCaller = false
                        callTargetUid = caller
                        isVideoCall = isVideo
                        appState = AppState.INCOMING_CALL
                        break
                    } else if (doc.type == com.google.firebase.firestore.DocumentChange.Type.REMOVED) {
                        if (appState == AppState.INCOMING_CALL && incomingCallId == doc.document.id) {
                            incomingCallId = null
                            appState = AppState.DASHBOARD
                        }
                    }
                }
            }
    }
}