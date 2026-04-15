# RTOCT: Real-Time On-Call Translator

**RTOCT** is a sophisticated Android application designed to bridge language barriers during phone calls. By leveraging real-time speech processing and peer-to-peer communication technologies, it provides instantaneous translation.

## 🚀 Features

* Real-Time Translation: Seamlessly converts spoken words into the target language during active sessions.
* Voice-to-Voice Experience: 
    * Speech-to-Text (STT): Accurately captures spoken input using the Android Speech Recognition API.
    * Text-to-Speech (TTS): Synthesizes translated text back into natural-sounding speech for the listener.
* Secure Authentication: User identity management and secure login powered by Firebase Auth.
* Real-Time Data Sync: Translation logs, user profiles, and session settings are stored and synced via Firebase Firestore.
* Low-Latency Communication: Integrated with WebRTC to ensure high-quality, real-time audio data exchange.
* Modern UI: A responsive interface built with modern Android design principles.

## 🛠 Tech Stack

* Languages: Kotlin (Primary development), Java (Legacy/Library support)
* Backend Services: 
    * Firebase Authentication
    * Cloud Firestore (NoSQL Database for real-time updates)
* Protocols & Communication: 
    * WebRTC: For peer-to-peer audio streaming and low-latency signaling.
* Core APIs: 
    * Android Speech Recognition API (for STT)
    * Android TextToSpeech API (for TTS)
* IDE: Android Studio

## 🏗 Setup & Installation

### Prerequisites

* Android Studio (Latest Stable Version)
* A configured Firebase Project
* A physical Android device (essential for testing WebRTC, Microphone, and STT/TTS features)
