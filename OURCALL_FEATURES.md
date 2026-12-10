# OurCall — Detailed Implemented Features List (v1.3.0)

## 1. Architecture, Local Storage & Build Pipeline
- **Feature Summary**: Clean MVVM Android application built with Kotlin, Jetpack Compose Material 3, Room SQLite, DataStore Preferences, CameraX, ML Kit / ZXing QR scanning, WebRTC (Dual Video + Audio + DataChannels), and automated GitHub Actions APK release builds.
- **How Added**: Structured cleanly under `com.example` packages (`call`, `chat`, `data`, `diagnostics`, `network`, `ui`, `update`, `webrtc`), with centralized version calculation (`MAJOR.MINOR.PATCH.BUILD_NUMBER` & monotonic `versionCode`) in `app/build.gradle.kts` and `.github/workflows/release-apk.yml`.
- **How It Works**: UI screens observe immutable `StateFlow` states from `PulseCallViewModel`, `CallSessionCoordinator`, `LanNetworkManager`, `ChatMessagingCoordinator`, and `GitHubUpdateManager`, keeping networking, cryptography, WebRTC, and database persistence decoupled from Composables.

## 2. High-FPS Motion, Global Themes, Adaptive Portrait/Landscape UI & Universal Nav-Bar Support
- **Feature Summary**: Smooth 90Hz/120Hz display refresh rate negotiation, global theme modes (System, Dark, Light), curated color presets, animated backgrounds/wallpapers, adjustable surface transparency, full adaptive **Portrait & Landscape** layouts (NavigationRail, 2-pane Room Lobby & Onboarding, landscape-proportioned PiP), and universal 3-button / gesture navigation bar & keyboard inset handling.
- **How Added**: Implemented `HighRefreshRateHelper`, `PulseCallTheme`, `DynamicIslandCallOverlay`, `BoxWithConstraints`-driven landscape layouts across `HomeScreen`, `ChatScreen`, `RoomLobbyScreen`, `OnboardingScreen`, `SettingsScreen`, and `ActiveCallScreen`, plus `WindowInsets.navigationBars.union(WindowInsets.navigationBarsIgnoringVisibility).union(WindowInsets.ime)` on the chat composer.
- **How It Works**: The chat typing bar automatically clears both 3-button navigation bars, gesture navigation pills, and the soft keyboard in portrait and landscape without ever slipping beneath system bars. Rotating to landscape automatically switches bottom tabs to a left `NavigationRail`, compacts top chrome, adapts floating PiP dimensions, and respects horizontal camera cutouts and side navigation bars.

## 3. Offline-First Same-Network LAN + Cross-Network E2EE Internet Relay
- **Feature Summary**: Zero-internet local Wi-Fi / hotspot peer discovery, one-tap friend adding, instant mutual QR pairing, voice/video calls, chat, and file transfers on the same network without internet—**plus** automatic zero-config end-to-end encrypted HTTPS relay fallback whenever peers are on different networks (e.g., Emulator ↔ Real Phone or Wi-Fi ↔ 5G).
- **How Added**: Built `LocalNetworkSignaling` (UDP broadcast beacons + Android NSD + direct LAN TCP) paired with `InternetSignalingRelay` (unguessable SHA-256 device/room topics over HTTPS SSE with ECDSA-SHA256 signatures and ECDH + AES-256-GCM encryption).
- **How It Works**: On the same Wi-Fi/hotspot without internet, direct LAN TCP/UDP delivers signals in under 10ms. When scanning a QR code or messaging/calling across different networks, OurCall automatically delivers `PAIR_HANDSHAKE`, `PAIR_HANDSHAKE_ACK`, `ROOM_JOIN`, chat, and call signals through the E2EE relay in ~250ms so **both devices immediately add each other mutually and appear Online**.

## 4. Instant Rooms, Tap-to-Enlarge QR Codes & Reliable CameraX Scanner
- **Feature Summary**: Instant room creation and joining with shareable room codes, tap-to-enlarge full-screen QR modal for effortless scanning, and fast multi-format QR scanning using CameraX + ZXing/analyzer.
- **How Added**: Implemented `RoomLobbyScreen`, `QrCodeGenerator`, `QrCodeScannerDialog`, and tap-to-expand QR preview dialog shown directly inside room/invite creation flows.
- **How It Works**: Creating a room or invite displays a crisp high-contrast QR code that enlarges on tap for easy scanning from another phone. The scanner continuously analyzes CameraX frames at full resolution with auto-focus and torch support, automatically joining the room or pairing on detection.

## 5. Dual-Stream WebRTC Video Calls & Screen Sharing (Camera + Screen Simultaneously)
- **Feature Summary**: Real-time encrypted voice and video calls with simultaneous **Camera + Screen Share** WebRTC video transceivers so both the shared screen and the presenter's face remain visible at the same time.
- **How Added**: Re-architected `WebRtcCallEngine` with two dedicated video transceivers (Video #0 = Camera face track; Video #1 = Screen Share `MediaProjection` track), per-instance `CopyOnWriteArraySet<VideoSink>` renderers, and smart layout routing in `ActiveCallScreen`.
- **How It Works**:
  - **Normal Video Call**: Full-screen displays the remote peer's camera; draggable floating preview shows your own camera (tap to swap).
  - **When You Share Your Screen**: The floating preview automatically displays the **other user's face** instead of yours.
  - **When the Other User Shares Their Screen**: Full-screen displays their shared screen (`SCALE_ASPECT_FIT`) while the floating preview displays **their live camera face** (stopping your own face preview so you see both their screen and their face).

## 6. Crash-Safe System Picture-in-Picture (PiP) Mode
- **Feature Summary**: Automatic Android System PiP when swiping Home during a call or while screen sharing, always rendering the remote peer's live camera face cleanly without black screens or UI clutter.
- **How Added**: Implemented `onUserLeaveHint()` and `onPictureInPictureModeChanged()` in `MainActivity.kt` paired with per-instance `addRemoteCameraSink`/`removeRemoteCameraSink` registration in `ActiveCallScreen.kt`.
- **How It Works**: Because each `SurfaceViewRenderer` registers and unregisters only its own `VideoSink` instance, disposing the in-app floating preview during PiP transition never detaches the new System PiP renderer—eliminating black screens even while actively sharing your screen.

## 7. Real-Time Screen Share System Audio Streaming
- **Feature Summary**: Streams device/app playback audio alongside screen sharing so the remote participant hears videos, music, and app sound in real time.
- **How Added**: Built `SystemAudioMixer` using Android 10+ `AudioPlaybackCaptureConfiguration` with a stateless 48kHz 4-bit IMA-ADPCM `ScreenAudioCodec`, transmitted over a dedicated low-latency unreliable WebRTC DataChannel (`"ourcall-screen-audio"`) and played via low-latency `AudioTrack`.
- **How It Works**: When screen sharing starts, `MediaProjection` captures system playback audio in 20ms frames, compresses each frame 4:1 via IMA-ADPCM (~192 kbps), and streams it immediately over the dedicated audio DataChannel where the receiver decodes and plays it with minimal latency.

## 8. Independent Camera Video Quality & Forced vs. Auto Screen Share Quality
- **Feature Summary**: Separate, independently configurable quality profiles for **Camera Video Quality** and **Screen Share Quality** (Auto, 480p, 720p, 1080p, 2K/4K, plus 15/24/30/60 FPS) accessible in both Settings and live in-call controls.
- **How Added**: Updated `CameraCapabilityHelper`, `WebRtcCallEngine`, `CallSessionCoordinator`, `SettingsScreen`, and `InCallMoreOptionsSheet`.
- **How It Works**:
  - Scaling targets the **short edge** (e.g., selecting **1080p** on a 20:9 display produces true `1080×2400` rather than downscaling to `864×1920`).
  - Selecting **Auto** enables adaptive network scaling (`DegradationPreference.BALANCED`).
  - Selecting any **specific resolution or FPS target** locks exact output dimensions and frame rate (`DegradationPreference.DISABLED`, `scaleResolutionDownBy = 1.0`) with high bitrate caps patched into every `m=video` SDP section.

## 9. Swipe-Up In-Call Controls, Collapsible Menu & Remote Camera Control
- **Feature Summary**: Clean video call HUD with swipe-up gesture from the bottom (or top-right 3-dot button) to open the options drawer, featuring quick top actions (Switch Peer Camera, Toggle Peer Camera, Switch Local Camera, Toggle Local Camera), collapsed-by-default sections, and an expanded Device Details card at the bottom.
- **How Added**: Built gesture detection in `ActiveCallScreen` and structured `InCallMoreOptionsSheet` in `InCallOverlays.kt` with DataChannel remote-camera signaling commands.
- **How It Works**: Swiping up reveals the control sheet immediately. All tuning sections (Camera Quality, Screen Share Quality, Screen Share, Privacy Shield) start collapsed to reduce clutter, while live device & network telemetry stays expanded at the bottom.

## 10. Lossless In-Call Media & File Sharing with SHA-256 Verification
- **Feature Summary**: Share photos, videos, audio clips, and any files directly during an active call with live progress bar, zero corruption, pinch-to-zoom image viewer, Z-order-safe video playback, and save-to-gallery support.
- **How Added**: Rebuilt the WebRTC DataChannel file pipeline using an unlimited FIFO `Channel<String>`, sequential `Dispatchers.IO` chunk processing, SCTP `bufferedAmount` back-pressure, sequence-numbered (`seq`) chunk reassembly, SHA-256 digest verification, EXIF-aware downsampled bitmap decoding (`decodeSafeDisplayBitmap`), and `TextureView`-based `InCallTextureVideoPlayer`.
- **How It Works**: Chunks are streamed at a paced rate so WebRTC's SCTP buffer never overflows or drops frames, reassembled strictly by sequence number, verified against the sender's SHA-256 hash, and rendered cleanly above WebRTC video surfaces without black screens or corrupted images.

## 11. Custom Self-Destruct Timers, View-Once Media & One-Click Expiring Files
- **Feature Summary**: Send photos, videos, audio, and any document/file (including APKs) in both **Chat** and **In-Call Popups** with View-Once or custom self-destruct timers (`2s`, `5s`, `10s`, `30s`, `1m`, `5m`, `1h`, or custom number + `S / M / H` selector with 2-second minimum).
- **How Added**: Implemented `SelfDestructTimerPicker`, `SelfDestructTimerUtil`, live countdown clocks, and one-click file expiration across `ChatScreen`, `ChatMessagingCoordinator`, `InCallOverlays`, and `CallSessionCoordinator`.
- **How It Works**: Timed photos/videos/audio display a live countdown badge and auto-close + delete on expiry. Any View-Once document or file works as **One-Click**: after download completes, tapping to open immediately triggers expiry and removes the local copy once opened.

## 12. Offline Message, Media & Missed Call Auto-Sync Queue
- **Feature Summary**: Send messages, voice notes, photos, files, or call attempts while a peer is offline—marked clearly as *"Waiting for user to come online..."*—and automatically upload, sync, and deliver them the moment both peers are online.
- **How Added**: Built persistent Room-backed outbox/pending-sync tracking in `ChatMessagingCoordinator`, `PulseCallRepository`, and `LanNetworkManager` with peer-online presence hooks and missed-call sync envelopes.
- **How It Works**: Outgoing items sent to an offline peer stay queued locally with a clear waiting indicator. As soon as the peer's presence beacon or reconnection heartbeat arrives, OurCall automatically transitions each queued item to uploading/syncing and delivers pending messages, files, and missed-call records in order.

## 13. Privacy Shield (Off by Default)
- **Feature Summary**: Optional screenshot and screen-recording protection (`FLAG_SECURE`) that starts **disabled by default** so users can freely view faces, take screenshots, and use recents until either participant explicitly turns Privacy Shield on.
- **How Added**: Defaulted `secureScreenEnabled = false` in DataStore settings and `isPrivacyShieldActive = false` in `ActiveCallUiState`, dynamically toggling `WindowManager.LayoutParams.FLAG_SECURE` in `MainActivity.kt` only when manually activated during a call.
- **How It Works**: Neither screenshots nor Android Recents thumbnails are blacked out unless a user manually enables Privacy Shield in Settings or the in-call menu, which also syncs the shield indicator to the peer.

## 14. Modern Non-Queuing Dark Glassmorphic Floating Toasts
- **Feature Summary**: Sleek dark glassmorphic floating pill notifications rendered above every screen (including active calls) that instantly replace prior messages on repeated clicks and never queue up a backlog after ending a call.
- **How Added**: Created `ModernFloatingToastHost` (`ModernFloatingToast.kt`) and wired single-active coroutine cancellation with automatic call-end clearing in `MainActivity.kt`.
- **How It Works**: Every toast cancels any previous pending timer and updates a single pill at the top of the screen for 2.2 seconds. Ending a call immediately clears any active in-call toast so zero delayed messages ever appear afterward.

## 15. Automatic GitHub Release Detection, Peer Version Alerts & CI/CD Pipeline
- **Feature Summary**: Automatic detection of newer OurCall versions from GitHub Releases (background polling + instant check on app resume + rate-limit-free fallback), in-app Update Screen, peer-to-peer newer-version alert when calling/connecting with someone on a newer release, and automated GitHub Actions APK builds.
- **How Added**: Built `GitHubUpdateManager`, `AppUpdateScreen`, peer version handshake in `LanNetworkManager`/`CallSessionCoordinator`, and `.github/workflows/release-apk.yml` using Node 24-compatible actions (`actions/checkout@v5`, `actions/setup-java@v5`, `android-actions/setup-android@v3`).
- **How It Works**:
  - Every GitHub push builds a versioned APK (`OurCall-vX.Y.Z.N.apk`) with embedded `OURCALL_GITHUB_REPO`, `OURCALL_VERSION_CODE`, and `OURCALL_BUILD_NUMBER`, and publishes a GitHub Release.
  - OurCall checks GitHub Releases automatically on startup, every 5 minutes, and whenever you return to the app (`onResume`), using both the GitHub Releases API (inspecting recent non-draft releases) and a zero-rate-limit `github.com/<owner>/<repo>/releases/latest` 302-redirect fallback.
  - When a newer version is detected (either from GitHub or from a peer running a newer OurCall version), an update prompt opens the verified GitHub Release/APK download URL via the system browser (`Intent.ACTION_VIEW`), staying fully compliant with Android & Google Play security policies.

## 16. Built-In Diagnostics & Crash/Connection Logs
- **Feature Summary**: On-device diagnostics viewer recording WebRTC state transitions, ICE candidates, signaling/LAN events, file transfer checksums, and update checks for rapid troubleshooting.
- **How Added**: Implemented `AppDiagnosticsLogger` and `DiagnosticsLogsScreen` with one-tap copy and clear actions accessible from Settings.
- **How It Works**: Structured timestamped logs are buffered in memory/storage and can be reviewed or copied anytime without requiring ADB or external debuggers.
