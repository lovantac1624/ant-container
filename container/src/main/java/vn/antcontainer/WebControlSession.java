package vn.antcontainer;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.JavaI420Buffer;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.MediaStreamTrack;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RTCStats;
import org.webrtc.RTCStatsReport;
import org.webrtc.RtpCapabilities;
import org.webrtc.RtpParameters;
import org.webrtc.RtpSender;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.VideoFrame;
import org.webrtc.VideoSink;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.YuvHelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import vn.antcontainer.automate.AutoMateMultiRunner;
import vn.antcontainer.virtualdisplay.VirtualDisplayManager;
import vn.antcontainer.virtualdisplay.VirtualDisplayOverlayWindow;
import vn.antcontainer.virtualdisplay.VirtualDisplayTouchBridge;
import vn.antcontainer.virtualdisplay.WebControlDisplay;

/** Owns the outbound video and the one input channel for a specific live display. */
final class WebControlSession {
    private static final long SESSION_TTL_MS = 15 * 60_000;
    private static final int FRAME_RATE = 12;
    private static final int MAX_PENDING_INPUT = 64;
    private static final int MAX_INPUT_PER_SECOND = 180;
    private static final int INPUT_BYTES = 9;
    private static final int HTTPS_FRAME_INTERVAL_MS = 150;
    private static final int STREAM_FRAME_INTERVAL_MS = 83;
    private static final int MAX_HTTPS_JPEG_BYTES = 256 * 1024;
    private static final int MAX_BITRATE_BPS = 2_500_000;
    private static final long ICE_QUIET_MS = 1_200;
    private static final long ICE_MIN_WAIT_MS = 1_500;
    private static final long ICE_TIMEOUT_MS = 15_000;
    private static final long ICE_TURN_WAIT_MS = 6_000;
    private static final long STATS_INTERVAL_MS = 4_000;
    // Standing mode: the relay room is renewed well before its 15-minute TTL lapses,
    // and a failed attempt is retried after a short pause instead of ending the share.
    private static final long RENEW_INTERVAL_MS = 4 * 60_000;
    private static final long RETRY_DELAY_MS = 5_000;
    // Capture scale steps applied on top of the base 960px cap when the network reports
    // bandwidth-limited encoding; the source steps back up after sustained headroom.
    private static final double[] ADAPTIVE_SCALES = {1.0, 0.75, 0.55};
    // Frame-rate steps with their bitrate caps at full scale; the applied cap
    // scales down with the adaptive resolution step. Index 0 is the long-time
    // behaviour (12 fps, 2.5 Mbps) and stays the floor every attempt starts
    // from: the stats loop only climbs while the encoder reports sustained
    // headroom, and drops a step on the first bandwidth/CPU limitation.
    private static final int[] FPS_STEPS = {FRAME_RATE, 16, 20, 24, 30};
    private static final int[] FPS_BITRATE_BPS = {MAX_BITRATE_BPS, 3_400_000, 4_400_000, 5_500_000, 6_600_000};
    private static boolean initialized;

    private final Context context;
    // Not final: a standing session re-targets itself when the saved
    // server config changes (see refreshEndpoint).
    private volatile WebControlSignaling signaling;
    private volatile String publisherKey;
    private final WebControlDisplay display;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final AtomicInteger pendingInput = new AtomicInteger();
    // Recreated per attempt: a standing session negotiates ICE once per room.
    private volatile CountDownLatch iceReady = new CountDownLatch(1);
    private volatile long deadline;
    // Standing room code; null means the classic one-shot link session.
    volatile String roomCode;
    private volatile WebControlSignaling.Room activeRoom;
    final int regionId;

    private volatile PeerConnection.PeerConnectionState peerState = PeerConnection.PeerConnectionState.NEW;
    private volatile DataChannel.State channelState = DataChannel.State.CONNECTING;
    // The current attempt's control channel. State callbacks from an earlier
    // attempt's channel (its close lands asynchronously during teardown)
    // must never update channelState for the attempt now running.
    private volatile DataChannel inputChannel;
    private volatile boolean inputEnabled;
    private volatile long lastIceCandidateAt;
    private volatile boolean usefulIceCandidate;
    // Set by the renew loop when the relay reports the controlling customer
    // key has expired or been revoked; the capture loops then end the session.
    private volatile boolean keyLapsed;
    private volatile boolean relayCandidateSeen;
    private volatile boolean turnConfigured;
    private volatile int adaptiveScaleIndex;
    private volatile int appliedScaleIndex;
    // Viewer-requested capture scale ceiling (input action 5): a grid tile
    // that is not being controlled asks for the smallest step so several
    // machines can stream at once without saturating the phone.
    private volatile float viewerScaleCap = 1f;
    private volatile int statsHeadroomChecks;
    private volatile int fpsIndex;
    private volatile int appliedFpsIndex;
    private volatile int fpsHeadroomChecks;
    private volatile RtpSender videoSender;
    private volatile boolean gpuFramesReceived;
    private final AtomicLong framesDelivered = new AtomicLong();
    // View-only preview snapshots: published at most every 5 s, and only
    // while the relay reports watchers for this region.
    private long lastPreviewAt;
    private volatile boolean previewBusy;
    private volatile long sessionStartedAt;
    private volatile long iceReadyMs = -1;
    private volatile String capturePath = "none";
    // Guarded by inputGateLock: input arrives on several threads.
    private final Object inputGateLock = new Object();
    private long inputWindow;
    private int inputCount;
    private long lastTextClipLogMs;
    private volatile String stopReason = "Đã dừng chia sẻ.";
    volatile String status = "Đang tạo phiên điều khiển…";
    volatile String link;
    volatile boolean finished;

    // Only the main looper reads and writes gesture state.
    private VirtualDisplayTouchBridge.Client pointerTarget;
    private float lastX, lastY;
    private int lastXepGachCommand;
    private int lastAutoMateCommand;
    // Kenh antauto qua relay (2026-12-09): 1 instance/session, song qua
    // nhieu attempt trong standing mode (ack/lastResult khong mat khi
    // attempt doi room). Khoi tao o constructor (sau regionId) vi field
    // initializer chay truoc constructor body, luc do regionId van la 0.
    private final GuestAutoRelay antAutoRelay;
    private final Runnable gestureTimeout = this::cancelGesture;

    WebControlSession(Context context, VirtualDisplayManager.Session session, WebControlSignaling signaling) {
        this.context = context.getApplicationContext();
        this.regionId = session.regionId;
        this.display = new WebControlDisplay(session);
        this.signaling = signaling;
        this.antAutoRelay = new GuestAutoRelay(regionId);
    }

    /** Binds this share to a standing room code; must be called before run(). */
    void setRoomCode(String code) {
        roomCode = code;
    }

    /**
     * True only while a viewer is actually connected and frames are streaming
     * to them. A standing (auto-share) session exists for its whole lifetime
     * with {@code finished == false} even when nobody is watching, so
     * "session exists" is NOT a viewer signal — {@code inputEnabled} is: it
     * is set only once a viewer is ready and cleared by stop()/teardown.
     * View-only watchers never enable input, so they never count here.
     */
    boolean isViewerActive() {
        return inputEnabled && !finished;
    }

    private static synchronized void initialize(Context context) throws IOException {
        if (initialized) return;
        ClassLoader loader = WebControlSession.class.getClassLoader();
        // Preflight: libjingle's JNI_OnLoad resolves org.webrtc.WebRtcClassLoader
        // BY NAME to fetch the app class loader (native_api/jni/class_loader.cc).
        // That class has no Java callers, so a minified build that drops or
        // renames it makes the native FindClass return null and the following
        // GetStaticMethodID aborts the whole process with SIGABRT — uncatchable.
        // Detect that here and fail the session closed with a clear log instead.
        try {
            Class.forName("org.webrtc.WebRtcClassLoader", false, loader);
        } catch (ClassNotFoundException | LinkageError error) {
            LaunchDiagnostics.record("WebControl: WebRTC init FAILED preflight:"
                    + " org.webrtc.WebRtcClassLoader not resolvable classLoader=" + loader
                    + " error=" + error);
            throw new IOException("Thư viện WebRTC thiếu lớp cầu nối native (WebRtcClassLoader).", error);
        }
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
                    .setEnableInternalTracer(false).createInitializationOptions());
        } catch (RuntimeException | LinkageError error) {
            LaunchDiagnostics.record("WebControl: WebRTC init FAILED: " + error);
            throw new IOException("Không khởi tạo được WebRTC: " + error.getMessage(), error);
        }
        initialized = true;
        LaunchDiagnostics.record("WebControl: WebRTC initialized ok classLoader=" + loader
                + " contextPackage=" + context.getPackageName());
    }

    void run(String publisherKey) {
        this.publisherKey = publisherKey;
        if (roomCode == null) {
            attempt(publisherKey);
            return;
        }
        LaunchDiagnostics.record("WebControl: standing mode on region=" + regionId);
        int failures = 0;
        while (!stopped.get()) {
            refreshEndpoint();
            long attemptStart = SystemClock.elapsedRealtime();
            attempt(this.publisherKey);
            if (stopped.get()) break;
            // An attempt that streamed for a while before dropping is a
            // disconnect, not a reachability failure: restart the backoff.
            failures = SystemClock.elapsedRealtime() - attemptStart >= 60_000 ? 0 : failures + 1;
            status = "Đang chờ kết nối lại…";
            long waitUntil = SystemClock.elapsedRealtime() + retryDelayMs(failures);
            while (!stopped.get() && SystemClock.elapsedRealtime() < waitUntil) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    stop("Phiên điều khiển đã bị gián đoạn.");
                }
            }
        }
        // The dialog polls finished to unlock its controls. An attempt sets it
        // only when the stop lands mid-attempt; a stop pressed during the retry
        // wait must also release the dialog, so the loop sets it on exit.
        finished = true;
    }

    /**
     * Standing retry spacing: 5 s doubling to a 60 s cap, plus a fixed
     * per-region jitter so 31 regions recovering from the same outage do
     * not hit the relay in lockstep.
     */
    private long retryDelayMs(int failures) {
        long base = RETRY_DELAY_MS;
        for (int i = 1; i < failures && base < 60_000; i++) {
            base = Math.min(60_000, base * 2);
        }
        return base + (regionId * 137L) % 3_000;
    }

    /**
     * Re-targets this session when the saved server address, publisher
     * key or host ID changed since the session started — a restarted
     * tunnel means a new address, and standing sessions must follow it
     * on their own instead of retrying the dead one forever. A host ID
     * change re-homes the session under the new device identity: its
     * next room is created (and its code re-fetched) as that host.
     * Runs between attempts, so an in-flight attempt is never disturbed.
     */
    private void refreshEndpoint() {
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    WebControlDialog.PREFS, Context.MODE_PRIVATE);
            String address = prefs.getString(WebControlDialog.LAST_SERVER, "");
            String key = prefs.getString(WebControlDialog.PUBLISHER_KEY, "");
            if (address == null || key == null) return;
            address = address.trim();
            key = key.trim();
            if (address.isEmpty() || key.isEmpty()) return;
            WebControlSignaling candidate = new WebControlSignaling(address, WebControlDialog.hostId(prefs));
            boolean hostChanged = !candidate.hostId().equals(signaling.hostId());
            if (!candidate.origin().equals(signaling.origin()) || !key.equals(publisherKey) || hostChanged) {
                signaling = candidate;
                publisherKey = key;
                if (hostChanged && roomCode != null) {
                    // Room codes are per (host, region): the stored code
                    // names the OLD host's machine. Re-resolve so this
                    // session re-homes under the new host's own code
                    // (the fetch also overwrites the stored code).
                    String regionName = RegionSessionCoordinator.getRegionName(context, regionId, null);
                    roomCode = WebControlSessions.resolveRoomCode(candidate, prefs, key, regionId, regionName);
                }
                LaunchDiagnostics.record("WebControl: server config changed, region=" + regionId
                        + " now targets " + candidate.origin() + " as host " + candidate.hostId());
            }
        } catch (Exception ignored) {
            // Keep the current endpoint; the next attempt re-checks.
        }
    }

    /** Keeps a standing room alive on the relay; ends with its attempt. */
    private void renewLoop(WebControlSignaling.Room room) {
        while (!stopped.get() && activeRoom == room) {
            try {
                Thread.sleep(RENEW_INTERVAL_MS);
            } catch (InterruptedException error) {
                return;
            }
            if (stopped.get() || activeRoom != room) return;
            int renewResult = signaling.renew(room);
            if (renewResult == WebControlSignaling.RENEW_KEY_LAPSED) {
                keyLapsed = true;
                LaunchDiagnostics.record("WebControl: customer key lapsed, ending session region=" + regionId);
                return;
            }
            if (renewResult == WebControlSignaling.RENEW_OK) {
                deadline = SystemClock.elapsedRealtime() + SESSION_TTL_MS;
                LaunchDiagnostics.recordThrottled("webcontrol-renew-ok",
                        "WebControl: room renewed region=" + regionId, 60_000);
            } else {
                LaunchDiagnostics.recordThrottled("webcontrol-renew-fail",
                        "WebControl: room renew rejected region=" + regionId, 60_000);
            }
        }
    }

    /** True when an attempt failed for a reason a fresh room can fix. */
    private boolean transientFailure() {
        return roomCode != null && display.isCurrent() && !DataBackupManager.areRegionsSuspended();
    }

    private void attempt(String publisherKey) {
        sessionStartedAt = SystemClock.elapsedRealtime();
        deadline = sessionStartedAt + SESSION_TTL_MS;
        iceReady = new CountDownLatch(1);
        iceReadyMs = -1;
        relayCandidateSeen = false;
        turnConfigured = false;
        usefulIceCandidate = false;
        keyLapsed = false;
        peerState = PeerConnection.PeerConnectionState.NEW;
        channelState = DataChannel.State.CONNECTING;
        inputChannel = null;
        fpsIndex = 0;
        appliedFpsIndex = 0;
        fpsHeadroomChecks = 0;
        videoSender = null;
        WebControlSignaling.Room room = null;
        EglBase egl = null;
        PeerConnectionFactory factory = null;
        PeerConnection peer = null;
        VideoSource source = null;
        VideoTrack track = null;
        DataChannel channel = null;
        DataChannel moveChannel = null;
        Thread xepGachWorker = null;
        Thread autoMateWorker = null;
        Thread antAutoWorker = null;
        Thread renewWorker = null;
        try {
            requireDisplay();
            if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
                throw new IOException("Ant Container chưa có quyền đọc trạng thái mạng để kết nối WebRTC.");
            }
            room = signaling.create(publisherKey, roomCode);
            publisherKey = null;
            activeRoom = room;
            LaunchDiagnostics.record("WebControl: session start region=" + regionId
                    + " transport=" + (room.httpsRelay ? (room.webSocket ? "https-ws" : "https-http") : "webrtc")
                    + " standing=" + (roomCode != null)
                    + " iceServers=" + room.iceServers.size()
                    + " iceSchemes=" + iceSchemes(room)
                    + " xepGach=" + room.xepGach
                    + " autoMate=" + room.autoMate
                    + " antAuto=" + room.antAuto);
            if (roomCode != null) {
                WebControlSignaling.Room renewRoom = room;
                renewWorker = new Thread(() -> renewLoop(renewRoom), "AntWebRenew");
                renewWorker.start();
            }
            requireDisplay();
            if (room.xepGach) {
                WebControlSignaling.Room activeRoom = room;
                xepGachWorker = new Thread(() -> syncXepGach(activeRoom), "AntWebXepGach");
                xepGachWorker.start();
            }
            if (room.autoMate) {
                WebControlSignaling.Room activeRoom = room;
                autoMateWorker = new Thread(() -> syncAutoMate(activeRoom), "AntWebAutoMate");
                autoMateWorker.start();
            }
            if (room.antAuto) {
                WebControlSignaling.Room activeRoom = room;
                antAutoWorker = new Thread(() -> syncAntAuto(activeRoom), "AntWebAntAuto");
                antAutoWorker.start();
            }
            link = room.viewerLink;
            status = "Đang chuẩn bị video…";
            if (room.httpsRelay) {
                captureOverHttps(room);
                return;
            }

            initialize(context);
            egl = EglBase.create();
            factory = PeerConnectionFactory.builder()
                    .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), false, false))
                    .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext()))
                    .createPeerConnectionFactory();
            LaunchDiagnostics.record("WebControl: WebRTC factory created region=" + regionId);
            turnConfigured = hasTurnServer(room);
            PeerConnection.RTCConfiguration configuration = new PeerConnection.RTCConfiguration(room.iceServers);
            configuration.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
            peer = factory.createPeerConnection(configuration, new PeerObserver());
            if (peer == null) throw new IOException("Không tạo được kết nối WebRTC.");

            source = factory.createVideoSource(true);
            int width = display.captureWidth(), height = display.captureHeight();
            double scale = Math.min(1, 960.0 / Math.max(width, height));
            source.adaptOutputFormat(evenDimension(width, scale), evenDimension(height, scale), FRAME_RATE);
            track = factory.createVideoTrack("region-video", source);
            RtpTransceiver transceiver = peer.addTransceiver(track, new RtpTransceiver.RtpTransceiverInit(
                    RtpTransceiver.RtpTransceiverDirection.SEND_ONLY));
            if (transceiver == null) throw new IOException("Không mở được luồng video.");
            preferHardwareCodecs(factory, transceiver);
            configureSender(transceiver);
            videoSender = transceiver.getSender();
            channel = peer.createDataChannel("control", new DataChannel.Init());
            if (channel == null) throw new IOException("Không mở được kênh thao tác.");
            inputChannel = channel;
            observeInput(channel, true);
            // Pointer moves are expendable: an unreliable, unordered side channel keeps a
            // lost move from being retransmitted ahead of the pointer's current position.
            // Down/up/cancel/back stay on the reliable "control" channel.
            DataChannel.Init moveInit = new DataChannel.Init();
            moveInit.ordered = false;
            moveInit.maxRetransmits = 0;
            moveChannel = peer.createDataChannel("moves", moveInit);
            if (moveChannel != null) {
                LaunchDiagnostics.record("WebControl: moves channel created (unordered, no retransmit)");
                observeInput(moveChannel, false);
            }

            PeerConnection rtc = peer;
            SessionDescription offer = sdp(observer -> rtc.createOffer(observer, new MediaConstraints()), true);
            sdp(observer -> rtc.setLocalDescription(observer, offer), false);
            awaitIceReady();
            requireDisplay();
            signaling.publishOffer(room, peer.getLocalDescription());
            status = "Đang chờ trình duyệt mở liên kết…";
            SessionDescription answer;
            do {
                requireDisplay();
                answer = signaling.waitForAnswer(room);
            } while (answer == null);
            SessionDescription remote = answer;
            sdp(observer -> rtc.setRemoteDescription(observer, remote), false);
            captureUntilClosed(peer, source, width, height, egl.getEglBaseContext(), room);
        } catch (IOException error) {
            if (!stopped.get()) {
                if (transientFailure()) {
                    // Standing mode: the outer loop recreates the room instead of ending.
                    stopReason = "Mất kết nối: " + error.getMessage();
                    LaunchDiagnostics.recordThrottled("webcontrol-standing-retry-" + regionId,
                            "WebControl: standing attempt failed region=" + regionId + ": " + error.getMessage(), 60_000);
                } else {
                    stop(error.getMessage());
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            stop("Phiên điều khiển đã bị gián đoạn.");
        } catch (Exception | LinkageError error) {
            LaunchDiagnostics.record("Web control failed: " + error.getClass().getSimpleName());
            if (!stopped.get()) {
                if (transientFailure()) {
                    stopReason = "Mất kết nối, đang thử lại…";
                    LaunchDiagnostics.recordThrottled("webcontrol-standing-retry-" + regionId,
                            "WebControl: standing attempt failed region=" + regionId + ": " + error.getClass().getSimpleName(), 60_000);
                } else {
                    stop("Không mở được phiên điều khiển. Kiểm tra kết nối và máy chủ.");
                }
            }
        } finally {
            if (roomCode == null || stopped.get()) {
                stop(stopReason);
            } else {
                // Standing attempt teardown: release input without ending the share.
                setInputEnabled(false);
                iceReady.countDown();
            }
            activeRoom = null;
            if (xepGachWorker != null) xepGachWorker.interrupt();
            if (autoMateWorker != null) autoMateWorker.interrupt();
            if (antAutoWorker != null) antAutoWorker.interrupt();
            if (renewWorker != null) renewWorker.interrupt();
            try {
                display.release();
                if (moveChannel != null) {
                    moveChannel.unregisterObserver();
                    moveChannel.close();
                    moveChannel.dispose();
                }
                if (channel != null) {
                    channel.unregisterObserver();
                    channel.close();
                    channel.dispose();
                }
                if (peer != null) peer.dispose();
                if (track != null) track.dispose();
                if (source != null) source.dispose();
                if (factory != null) factory.dispose();
                if (egl != null) egl.release();
            } finally {
                link = null;
                status = stopReason;
                if (room != null) signaling.close(room);
                String summary = "WebControl: session end region=" + regionId
                        + " reason=" + stopReason
                        + " durationMs=" + (SystemClock.elapsedRealtime() - sessionStartedAt)
                        + " path=" + capturePath
                        + " frames=" + framesDelivered.get()
                        + " scale=" + ADAPTIVE_SCALES[adaptiveScaleIndex]
                        + " fps=" + FPS_STEPS[fpsIndex]
                        + " iceMs=" + iceReadyMs;
                if (roomCode != null && !stopped.get()) {
                    // A retrying standing attempt is not a session end; logging
                    // every 5s retry would flood the diagnostics file.
                    LaunchDiagnostics.recordThrottled("webcontrol-attempt-end", summary, 60_000);
                } else {
                    LaunchDiagnostics.record(summary);
                }
                finished = roomCode == null || stopped.get();
            }
        }
    }

    private static boolean hasTurnServer(WebControlSignaling.Room room) {
        for (PeerConnection.IceServer server : room.iceServers) {
            for (String url : server.urls) {
                if (url.startsWith("turn:") || url.startsWith("turns:")) return true;
            }
        }
        return false;
    }

    /** Distinct ICE URL schemes (stun/turn/turns) the server configured, for diagnostics. */
    private static String iceSchemes(WebControlSignaling.Room room) {
        StringBuilder schemes = new StringBuilder();
        for (PeerConnection.IceServer server : room.iceServers) {
            for (String url : server.urls) {
                String scheme = url.split(":", 2)[0];
                if (schemes.indexOf(scheme) < 0) {
                    if (schemes.length() > 0) schemes.append(',');
                    schemes.append(scheme);
                }
            }
        }
        return schemes.toString();
    }

    private static int evenDimension(int dimension, double scale) {
        return Math.max(2, (int) Math.round(dimension * scale) & ~1);
    }

    /**
     * Prefers H.264: unlike VP8 it has a hardware encoder on almost every Android SoC,
     * so the CPU-heavy software fallback is avoided. All other codecs keep their
     * relative order as fallbacks. Best effort only — defaults still negotiate.
     */
    private static void preferHardwareCodecs(PeerConnectionFactory factory, RtpTransceiver transceiver) {
        try {
            RtpCapabilities capabilities = factory.getRtpSenderCapabilities(
                    MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO);
            if (capabilities == null || capabilities.codecs == null || capabilities.codecs.isEmpty()) return;
            List<RtpCapabilities.CodecCapability> ordered = new ArrayList<>(capabilities.codecs.size());
            StringBuilder names = new StringBuilder();
            for (RtpCapabilities.CodecCapability codec : capabilities.codecs) {
                if (names.length() > 0) names.append(',');
                names.append(codec.name);
                if ("H264".equalsIgnoreCase(codec.name)) ordered.add(codec);
            }
            LaunchDiagnostics.record("WebControl: codecs=[" + names + "] h264Preferred=" + !ordered.isEmpty());
            if (ordered.isEmpty()) return;
            for (RtpCapabilities.CodecCapability codec : capabilities.codecs) {
                if (!"H264".equalsIgnoreCase(codec.name)) ordered.add(codec);
            }
            transceiver.setCodecPreferences(ordered);
        } catch (RuntimeException ignored) {
            // Codec preference is an optimization; negotiation still works without it.
        }
    }

    /** Caps encoder bitrate/framerate and keeps resolution (legibility) when congested. */
    private static void configureSender(RtpTransceiver transceiver) {
        try {
            RtpSender sender = transceiver.getSender();
            if (sender == null) return;
            RtpParameters parameters = sender.getParameters();
            if (parameters == null || parameters.encodings.isEmpty()) return;
            parameters.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION;
            for (RtpParameters.Encoding encoding : parameters.encodings) {
                encoding.active = true;
                encoding.maxBitrateBps = MAX_BITRATE_BPS;
                encoding.maxFramerate = FRAME_RATE;
            }
            if (sender.setParameters(parameters)) {
                LaunchDiagnostics.record("WebControl: sender capped bitrate=" + MAX_BITRATE_BPS
                        + " fps=" + FRAME_RATE + " degradation=MAINTAIN_RESOLUTION");
            }
        } catch (RuntimeException ignored) {
            // Sender parameters are an optimization; defaults still stream.
        }
    }

    /**
     * The signaling channel carries one SDP blob, so candidates cannot trickle. Even so,
     * once a publicly usable (srflx/relay) candidate exists and gathering has gone quiet,
     * the remaining candidates only delay the first frame — publish with what we have.
     * Gathering completion and the hard timeout keep the previous behavior as bounds.
     */
    private void awaitIceReady() throws InterruptedException, IOException {
        long started = SystemClock.elapsedRealtime();
        lastIceCandidateAt = started;
        while (!stopped.get()) {
            if (iceReady.await(150, TimeUnit.MILLISECONDS)) {
                iceReadyMs = SystemClock.elapsedRealtime() - started;
                // The stack can report gathering complete before a TURN-over-TLS
                // allocation lands (~100ms later). Publishing the offer in that
                // gap would leave the relay candidate out of the SDP and strand
                // the browser, so wait for a useful candidate when TURN is
                // configured and one is still missing.
                if (!usefulIceCandidate && turnConfigured && iceReadyMs < ICE_TURN_WAIT_MS) {
                    Thread.sleep(50);
                    continue;
                }
                LaunchDiagnostics.record("WebControl: ICE ready (gathering complete) in " + iceReadyMs + "ms");
                if (!usefulIceCandidate) {
                    LaunchDiagnostics.record("WebControl: no srflx/relay candidate gathered;"
                            + " connection is direct-only (check TURN configuration)");
                }
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (usefulIceCandidate && now - started >= ICE_MIN_WAIT_MS
                    && now - lastIceCandidateAt >= ICE_QUIET_MS) {
                iceReadyMs = now - started;
                LaunchDiagnostics.record("WebControl: ICE ready (fast start, usable candidate) in " + iceReadyMs + "ms");
                return;
            }
            if (now - started >= ICE_TIMEOUT_MS) {
                throw new IOException("Không tìm được đường truyền video. Kiểm tra cấu hình ICE/TURN.");
            }
        }
        throw new IOException(stopReason);
    }

    /** Steps the capture resolution down while the encoder reports bandwidth limits. */
    private void applyStatsAdaptation(RTCStatsReport report, VideoSource source, int width, int height) {
        boolean limited = false;
        boolean cpuLimited = false;
        for (RTCStats stats : report.getStatsMap().values()) {
            if (!"outbound-rtp".equals(stats.getType())) continue;
            Map<String, Object> members = stats.getMembers();
            Object kind = members.get("kind");
            if (kind == null) kind = members.get("mediaType");
            if (kind != null && !"video".equals(kind)) continue;
            if ("bandwidth".equals(members.get("qualityLimitationReason"))) limited = true;
            if ("cpu".equals(members.get("qualityLimitationReason"))) cpuLimited = true;
        }
        int target = adaptiveScaleIndex;
        if (limited) {
            statsHeadroomChecks = 0;
            if (target < ADAPTIVE_SCALES.length - 1) target++;
        } else if (target > 0 && ++statsHeadroomChecks >= 3) {
            statsHeadroomChecks = 0;
            target--;
        }
        adaptiveScaleIndex = target;
        // Frame rate rides the same signals: any limitation (network or
        // encoder CPU) drops a step at once; three clean checks in a row
        // (~12 s) are needed to climb one.
        if (limited || cpuLimited) {
            fpsHeadroomChecks = 0;
            if (fpsIndex > 0) fpsIndex--;
        } else if (fpsIndex < FPS_STEPS.length - 1 && ++fpsHeadroomChecks >= 3) {
            fpsHeadroomChecks = 0;
            fpsIndex++;
        }
        // The viewer's own cap (a grid tile that is not being controlled
        // asks for a smaller picture) can only push the scale further down
        // than the stats-driven step, never above it.
        int capIndex = 0;
        while (capIndex < ADAPTIVE_SCALES.length - 1 && ADAPTIVE_SCALES[capIndex] > viewerScaleCap) {
            capIndex++;
        }
        int effective = Math.max(target, capIndex);
        LaunchDiagnostics.recordThrottled("webcontrol-stats",
                "WebControl: stats scale=" + ADAPTIVE_SCALES[adaptiveScaleIndex]
                        + " fps=" + FPS_STEPS[fpsIndex]
                        + " bandwidthLimited=" + limited + " cpuLimited=" + cpuLimited
                        + " frames=" + framesDelivered.get(), 30_000);
        boolean scaleChanged = effective != appliedScaleIndex;
        boolean fpsChanged = fpsIndex != appliedFpsIndex;
        if (!scaleChanged && !fpsChanged) return;
        if (scaleChanged) {
            LaunchDiagnostics.record("WebControl: adaptive scale " + ADAPTIVE_SCALES[appliedScaleIndex]
                    + " -> " + ADAPTIVE_SCALES[effective] + (limited ? " (bandwidth limited)" : " (headroom/viewer cap)"));
            appliedScaleIndex = effective;
        }
        if (fpsChanged) {
            LaunchDiagnostics.record("WebControl: adaptive fps " + FPS_STEPS[appliedFpsIndex]
                    + " -> " + FPS_STEPS[fpsIndex]
                    + (limited || cpuLimited ? " (limited)" : " (headroom)"));
            appliedFpsIndex = fpsIndex;
        }
        double scale = Math.min(1, 960.0 / Math.max(width, height)) * ADAPTIVE_SCALES[effective];
        source.adaptOutputFormat(evenDimension(width, scale), evenDimension(height, scale), FPS_STEPS[fpsIndex]);
        applySenderRates(effective);
    }

    /** Re-caps the live sender for the current fps step and scale step. */
    private void applySenderRates(int scaleIndex) {
        RtpSender sender = videoSender;
        if (sender == null) return;
        int bitrate = Math.max(600_000,
                (int) (FPS_BITRATE_BPS[fpsIndex] * ADAPTIVE_SCALES[scaleIndex]));
        try {
            RtpParameters parameters = sender.getParameters();
            if (parameters == null || parameters.encodings.isEmpty()) return;
            for (RtpParameters.Encoding encoding : parameters.encodings) {
                encoding.maxBitrateBps = bitrate;
                encoding.maxFramerate = FPS_STEPS[fpsIndex];
            }
            sender.setParameters(parameters);
        } catch (RuntimeException ignored) {
            // Sender parameters are an optimization; the stream keeps its caps.
        }
    }

    private void syncXepGach(WebControlSignaling.Room room) {
        JSONObject command = null;
        long sentAt = 0;
        while (!stopped.get()) {
            int commandId = command == null ? 0 : command.optInt("id");
            Boolean enabled = command != null && command.opt("enabled") instanceof Boolean
                    ? command.optBoolean("enabled") : null;
            long validUntil = command == null ? 0 : sentAt + Math.min(5_000, command.optLong("validForMs"));
            FutureTask<JSONObject> sample = new FutureTask<>(() -> {
                String state = "unavailable";
                if (!stopped.get() && inputEnabled && SystemClock.elapsedRealtime() < deadline
                        && !DataBackupManager.areRegionsSuspended()) {
                    Boolean desired = commandId > lastXepGachCommand && SystemClock.elapsedRealtime() < validUntil
                            ? enabled : null;
                    lastXepGachCommand = Math.max(lastXepGachCommand, commandId);
                    state = display.xepGachState(desired);
                }
                return new JSONObject().put("state", state).put("ack", lastXepGachCommand);
            });
            if (!main.post(sample)) return;
            try {
                JSONObject report = sample.get(1, TimeUnit.SECONDS);
                if (stopped.get()) return;
                sentAt = SystemClock.elapsedRealtime();
                command = signaling.reportXepGach(room, report);
                if (command != null && command.optInt("id") > report.getInt("ack")
                        && command.opt("enabled") instanceof Boolean
                        && !"unavailable".equals(report.getString("state"))) continue;
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | JSONException | ExecutionException | TimeoutException error) {
                command = null;
            } finally {
                sample.cancel(false);
            }
            try {
                Thread.sleep(850);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Flattens a command's variables JSON object into a string map. */
    private static java.util.Map<String, String> jsonVariables(JSONObject variables) {
        java.util.Map<String, String> result = new java.util.HashMap<>();
        if (variables == null) return result;
        java.util.Iterator<String> names = variables.keys();
        while (names.hasNext()) {
            String name = names.next();
            Object value = variables.opt(name);
            if (value instanceof String) result.put(name, (String) value);
        }
        return result;
    }

    /**
     * Buyer AutoMate channel, mirroring syncXepGach: reports this region's
     * AutoMate state to the relay and applies the buyer's toggle commands.
     * A fresh command starts the region's ASSIGNED macro through the
     * runner's web entry point (web-owned, so this very viewer does not
     * trip the interlock) or stops that region only. Sampling runs on the
     * main thread like the Xep Gach sample.
     */
    private void syncAutoMate(WebControlSignaling.Room room) {
        JSONObject command = null;
        long sentAt = 0;
        while (!stopped.get()) {
            int commandId = command == null ? 0 : command.optInt("id");
            Boolean enabled = command != null && command.opt("enabled") instanceof Boolean
                    ? command.optBoolean("enabled") : null;
            JSONObject commandVariables = command == null ? null : command.optJSONObject("variables");
            long validUntil = command == null ? 0 : sentAt + Math.min(5_000, command.optLong("validForMs"));
            // Schema load can hit the macro database: it runs here on the
            // worker thread (cached in the runner), never in the sample.
            vn.antcontainer.automate.WebMacroSchema schema =
                    AutoMateMultiRunner.INSTANCE.webMacroSchema(regionId);
            FutureTask<JSONObject> sample = new FutureTask<>(() -> {
                String state = "unavailable";
                JSONObject report = new JSONObject().put("ack", lastAutoMateCommand);
                if (!stopped.get() && inputEnabled && SystemClock.elapsedRealtime() < deadline
                        && !DataBackupManager.areRegionsSuspended()) {
                    boolean fresh = commandId > lastAutoMateCommand
                            && SystemClock.elapsedRealtime() < validUntil && enabled != null;
                    lastAutoMateCommand = Math.max(lastAutoMateCommand, commandId);
                    if (fresh) {
                        if (enabled) {
                            AutoMateMultiRunner.INSTANCE.startFromWeb(regionId,
                                    jsonVariables(commandVariables));
                        } else {
                            AutoMateMultiRunner.INSTANCE.stopFromWeb(regionId);
                        }
                    }
                    state = AutoMateMultiRunner.INSTANCE.webControlState(regionId);
                    report.put("ack", lastAutoMateCommand);
                    if (schema != null) {
                        report.put("macroName", schema.getName());
                        org.json.JSONArray definitions = new org.json.JSONArray();
                        for (vn.antcontainer.automate.WebVariableDef variable : schema.getVariables()) {
                            JSONObject definition = new JSONObject()
                                    .put("name", variable.getName())
                                    .put("type", variable.getType())
                                    .put("initialValue", variable.getInitialValue())
                                    .put("options", new org.json.JSONArray(variable.getOptions()));
                            if (variable.getGroup() != null) {
                                definition.put("group", variable.getGroup());
                            }
                            definitions.put(definition);
                        }
                        report.put("variables", definitions);
                    }
                }
                return report.put("state", state);
            });
            if (!main.post(sample)) return;
            try {
                JSONObject report = sample.get(1, TimeUnit.SECONDS);
                if (stopped.get()) return;
                sentAt = SystemClock.elapsedRealtime();
                command = signaling.reportAutoMate(room, report);
                if (command != null && command.optInt("id") > report.getInt("ack")
                        && command.opt("enabled") instanceof Boolean
                        && !"unavailable".equals(report.getString("state"))) continue;
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            } catch (IOException | JSONException | ExecutionException | TimeoutException error) {
                command = null;
            } finally {
                sample.cancel(false);
            }
            try {
                Thread.sleep(850);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /**
     * Kênh antauto qua relay per-session 850ms (2026-12-09), song song
     * syncAutoMate: báo cáo {state, ack, lastResult} và nhận lệnh daily1021
     * (chỉ-đọc) để chạy qua GuestAutoRouter của đúng vùng này.
     * Khác automate ở 3 điểm bắt buộc:
     * - KHÔNG dùng FutureTask + main thread: report chỉ đọc atomic
     *   (state/ack/lastResult) nên đọc trực tiếp trên worker thread; thực
     *   thi lệnh tốn tới ~30s — sample 1s của automate sẽ timeout ngay.
     * - KHÔNG gate viewer (inputEnabled): standing session tồn tại cả khi
     *   không ai xem; auto chạy nền là mục đích của kênh này. Chỉ chặn ở
     *   tầng report khi stopped / quá deadline / regions suspended
     *   (state="unavailable", không accept lệnh mới — relay giữ lệnh lại).
     * - Vòng poll chỉ dispatch: onCommand() accept xong thì executor riêng
     *   ("AntWebAntAutoExec-<region>") chạy lệnh; vòng poll không block chờ
     *   kết quả (relay thấy ack + state=running ngay vòng sau).
     * Lệnh đang chạy không bị hủy khi attempt kết thúc: executor sống theo
     * session (không shutdown ở finally của attempt), result vẫn ghi vào
     * lastResult và báo cáo ở attempt sau. Chỉ vòng poll bị interrupt.
     */
    private void syncAntAuto(WebControlSignaling.Room room) {
        LaunchDiagnostics.record("AntAuto relay start vùng=" + regionId + " room=" + room.endpoint);
        try {
            JSONObject command = null;
            while (!stopped.get()) {
                String state;
                if (stopped.get() || SystemClock.elapsedRealtime() >= deadline
                        || DataBackupManager.areRegionsSuspended()) {
                    state = "unavailable";
                } else if (antAutoRelay.isRunning()) {
                    state = "running";
                } else {
                    state = "idle";
                }
                boolean freshAccepted = false;
                try {
                    JSONObject report = antAutoRelay.buildReport(state);
                    if (stopped.get()) return;
                    command = signaling.reportAntAuto(room, report);
                    // Unavailable: không accept lệnh mới (không ack — relay giữ
                    // lệnh lại; session sắp hết/suspended thì lệnh đó không còn
                    // ý nghĩa). Khác gate hook: 3 điều kiện này chặn ở tầng
                    // report, không tạo result lỗi.
                    if (command != null && !"unavailable".equals(state)) {
                        freshAccepted = antAutoRelay.onCommand(command);
                    }
                    // Fast-path như automate: lệnh mới vừa accept thì báo cáo
                    // lại ngay (ack + state=running) thay vì sleep 850ms.
                    if (freshAccepted) continue;
                } catch (IOException | JSONException error) {
                    command = null;
                    LaunchDiagnostics.recordThrottled("antauto-post-fail-" + regionId,
                            "AntAuto relay vùng=" + regionId + " POST lỗi: " + error.getClass().getSimpleName(), 60_000);
                }
                try {
                    Thread.sleep(850);
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        } finally {
            LaunchDiagnostics.record("AntAuto relay stop vùng=" + regionId);
        }
    }

    private void captureOverHttps(WebControlSignaling.Room room) throws IOException, JSONException, InterruptedException {
        status = "Đang chờ trình duyệt mở liên kết…";
        while (true) {
            requireDisplay();
            if (signaling.httpsViewerReady(room)) break;
            Thread.sleep(500);
        }
        LaunchDiagnostics.record("WebControl: HTTPS viewer ready region=" + regionId);
        try (WebControlFrameSocket socket = room.webSocket ? signaling.openFrameSocket(room, this::receiveInput) : null) {
            publishHttpsFrames(room, socket);
        }
    }

    private void publishHttpsFrames(WebControlSignaling.Room room, WebControlFrameSocket socket)
            throws IOException, InterruptedException {
        int width = display.captureWidth(), height = display.captureHeight();
        boolean stream = socket != null;
        int frameInterval = stream ? STREAM_FRAME_INTERVAL_MS : HTTPS_FRAME_INTERVAL_MS;
        double scale = Math.min(1, (stream ? 800.0 : 960.0) / Math.max(width, height));
        boolean scaled = scale < 1;
        ByteBuffer rgba = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4));
        Bitmap original = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Bitmap jpegFrame = scaled ? Bitmap.createBitmap(evenDimension(width, scale), evenDimension(height, scale),
                Bitmap.Config.ARGB_8888) : original;
        Canvas canvas = scaled ? new Canvas(jpegFrame) : null;
        Rect bounds = new Rect(0, 0, jpegFrame.getWidth(), jpegFrame.getHeight());
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream(64 * 1024);

        long lastFrame = SystemClock.elapsedRealtime();
        display.setCaptureActive(true);
        capturePath = stream ? "https-ws" : "https-http";
        LaunchDiagnostics.record("WebControl: capture path=" + capturePath + " size=" + width + "x" + height);
        status = "Đang lấy hình qua HTTPS…";
        try {
            while (!stopped.get()) {
                requireDisplay();
                long now = SystemClock.elapsedRealtime();
                if (stream && !socket.canSendFrame()) {
                    if (now - lastFrame > 8_000) throw new IOException("Đường truyền HTTPS đang nghẽn.");
                    Thread.sleep(20);
                    continue;
                }
                if (stream ? display.captureForStream(rgba) : display.capture(rgba)) {
                    original.copyPixelsFromBuffer(rgba);
                    if (canvas != null) canvas.drawBitmap(original, null, bounds, paint);
                    jpeg.reset();
                    if (!jpegFrame.compress(Bitmap.CompressFormat.JPEG, stream ? 56 : 62, jpeg)) {
                        throw new IOException("Không nén được hình màn ảo.");
                    }
                    if (jpeg.size() > MAX_HTTPS_JPEG_BYTES) {
                        jpeg.reset();
                        if (!jpegFrame.compress(Bitmap.CompressFormat.JPEG, 35, jpeg) || jpeg.size() > MAX_HTTPS_JPEG_BYTES) {
                            throw new IOException("Khung hình vượt giới hạn truyền qua HTTPS.");
                        }
                    }
                    byte[] packet = jpeg.toByteArray();
                    byte[] actions = null;
                    if (stream) {
                        setInputEnabled(true);
                        socket.sendFrame(packet);
                    } else {
                        actions = signaling.sendHttpsFrame(room, packet);
                    }
                    // The HTTPS path already produces JPEGs: reuse one as
                    // the watcher preview every few seconds while watched.
                    // The shared previewBusy flag keeps a slow upload
                    // (up to ~11 s of timeouts) from stacking threads.
                    if (!previewBusy && now - lastPreviewAt >= 5_000 && WebControlHostLink.isWatchWanted(regionId)) {
                        lastPreviewAt = now;
                        previewBusy = true;
                        byte[] snapshot = packet;
                        Thread previewThread = new Thread(() -> {
                            try {
                                signaling.uploadPreview(room, snapshot);
                            } catch (Exception ignored) {
                                // Best-effort, like the WebRTC preview tap.
                            } finally {
                                previewBusy = false;
                            }
                        }, "AntWebPreview");
                        previewThread.setDaemon(true);
                        previewThread.start();
                    }
                    framesDelivered.incrementAndGet();
                    lastFrame = now;
                    setInputEnabled(true);
                    status = stream ? "Đang chia sẻ qua HTTPS · Luồng trực tiếp."
                            : "Đang chia sẻ và cho phép điều khiển qua HTTPS.";
                    if (actions != null) {
                        receiveInput(ByteBuffer.wrap(actions).order(ByteOrder.BIG_ENDIAN));
                    }
                } else if (now - lastFrame >= 12_000) {
                    throw new IOException("Không nhận được hình. Hãy giữ cửa sổ vùng đang hiển thị hoặc bật chế độ màn ảo ADB.");
                }
                Thread.sleep(Math.max(5, frameInterval - (SystemClock.elapsedRealtime() - now)));
            }
        } finally {
            setInputEnabled(false);
            if (scaled) jpegFrame.recycle();
            original.recycle();
        }
    }

    // The viewer input stream mixes fixed 9-byte packets (touch,
    // back, quality hint, special keys) with variable-length text
    // packets: action 6 carries a 9-byte header (flags, a delete
    // count and a text length) followed by the UTF-8 text itself.
    // The page composes text locally — IME output included — so
    // what arrives here is finished text for the focused field.
    private void receiveInput(ByteBuffer input) {
        while (input.remaining() > 0) {
            int pos = input.position();
            int action = input.get(pos) & 0xff;
            if (action == 6) {
                if (input.remaining() < INPUT_BYTES) return;
                int flags = input.get(pos + 1) & 0xff;
                int deleteBefore = input.getShort(pos + 2) & 0xffff;
                int length = input.getShort(pos + 4) & 0xffff;
                if (input.remaining() < INPUT_BYTES + length) return;
                byte[] bytes = new byte[length];
                input.position(pos + INPUT_BYTES);
                input.get(bytes);
                enqueueTextInput(flags, deleteBefore, new String(bytes, StandardCharsets.UTF_8));
            } else if (action == 7) {
                if (input.remaining() < INPUT_BYTES) return;
                int keyCode = input.getInt(pos + 1);
                input.position(pos + INPUT_BYTES);
                enqueueKeyInput(keyCode);
            } else {
                if (input.remaining() < INPUT_BYTES) return;
                enqueueInput(input);
            }
        }
    }

    private void requireDisplay() throws IOException {
        if (stopped.get()) throw new IOException(stopReason);
        if (keyLapsed) throw new IOException("Key của khách đã hết hạn hoặc bị thu hồi.");
        if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Phiên điều khiển đã hết hạn.");
        if (DataBackupManager.areRegionsSuspended() || !display.isCurrent()) {
            throw new IOException("Màn ảo của vùng đã đóng hoặc thay đổi.");
        }
    }

    private void captureUntilClosed(PeerConnection peer, VideoSource source, int width, int height,
                                    EglBase.Context eglContext, WebControlSignaling.Room room)
            throws InterruptedException, IOException {
        ByteBuffer rgba = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4));
        long waitSince = SystemClock.elapsedRealtime();
        long lastFrame = 0;
        long lastStatsCheck = 0;
        boolean hasConnected = false;
        boolean capturing = false;
        gpuFramesReceived = false;
        source.getCapturerObserver().onCapturerStarted(true);
        // Zero-copy GPU path (regular virtual displays only): frames arrive as textures
        // on the helper's thread. Any failure falls back to the CPU capture below.
        VideoSink gpuSink = frame -> {
            if (!gpuFramesReceived) {
                LaunchDiagnostics.record("WebControl: first GPU frame received");
            }
            gpuFramesReceived = true;
            framesDelivered.incrementAndGet();
            source.getCapturerObserver().onFrameCaptured(frame);
        };
        boolean gpu = display.startGpuCapture(eglContext, gpuSink);
        capturePath = gpu ? "gpu-zero-copy" : display.isShellBacked() ? "shell-cpu" : "cpu";
        LaunchDiagnostics.record("WebControl: capture path=" + capturePath + " size=" + width + "x" + height);
        try {
            while (!stopped.get()) {
                requireDisplay();
                long now = SystemClock.elapsedRealtime();
                if (peerState == PeerConnection.PeerConnectionState.FAILED
                        || peerState == PeerConnection.PeerConnectionState.CLOSED
                        || channelState == DataChannel.State.CLOSED) {
                    throw new IOException("Trình duyệt đã ngắt kết nối.");
                }

                if (peerState != PeerConnection.PeerConnectionState.CONNECTED || channelState != DataChannel.State.OPEN) {
                    setInputEnabled(false);
                    if (capturing) {
                        capturing = false;
                        display.setCaptureActive(false);
                        waitSince = now;
                    }
                    status = hasConnected ? "Đang nối lại…" : "Đang kết nối với trình duyệt…";
                    if (now - waitSince > (hasConnected ? 8_000 : 25_000)) {
                        throw new IOException("Không thiết lập được kết nối. Kiểm tra ICE/TURN.");
                    }
                    Thread.sleep(100);
                    continue;
                }

                if (!capturing) {
                    capturing = true;
                    hasConnected = true;
                    lastFrame = now;
                    lastStatsCheck = now;
                    display.setCaptureActive(true);
                }
                if (now - lastStatsCheck >= STATS_INTERVAL_MS) {
                    lastStatsCheck = now;
                    peer.getStats(report -> applyStatsAdaptation(report, source, width, height));
                }
                if (gpu) {
                    if (!display.isGpuCaptureActive()) {
                        // The app reclaimed the display surface for its own preview:
                        // continue with CPU capture instead of freezing the stream.
                        gpu = false;
                        capturePath = "cpu-after-gpu";
                        LaunchDiagnostics.record("WebControl: GPU surface reclaimed by app, CPU capture fallback");
                        display.stopGpuCapture();
                        lastFrame = now;
                    } else {
                        setInputEnabled(true);
                        status = "Đang chia sẻ và cho phép điều khiển.";
                        if (!gpuFramesReceived && now - lastFrame >= 12_000) {
                            throw new IOException("Không nhận được hình từ màn ảo.");
                        }
                        Thread.sleep(100);
                        continue;
                    }
                }
                if (display.capture(rgba)) {
                    sendFrame(source, rgba, width, height);
                    maybePublishPreview(room, rgba, width, height);
                    framesDelivered.incrementAndGet();
                    lastFrame = now;
                    setInputEnabled(true);
                    status = "Đang chia sẻ và cho phép điều khiển.";
                } else if (now - lastFrame >= 12_000) {
                    throw new IOException("Không nhận được hình. Hãy giữ cửa sổ vùng đang hiển thị hoặc bật chế độ màn ảo ADB.");
                }
                Thread.sleep(Math.max(5, (1_000 / FPS_STEPS[fpsIndex]) - (SystemClock.elapsedRealtime() - now)));
            }
        } finally {
            setInputEnabled(false);
            display.stopGpuCapture();
            source.getCapturerObserver().onCapturerStopped();
        }
    }

    /**
     * Taps the CPU capture stream for a watcher preview: throttled, off
     * the capture thread, and only while someone is actually watching.
     * The GPU zero-copy path has no CPU frames to tap, so watchers of a
     * GPU-captured session simply see no snapshots.
     */
    private void maybePublishPreview(WebControlSignaling.Room room, ByteBuffer rgba, int width, int height) {
        long now = SystemClock.elapsedRealtime();
        if (previewBusy || now - lastPreviewAt < 5_000) return;
        if (!WebControlHostLink.isWatchWanted(regionId)) return;
        lastPreviewAt = now;
        previewBusy = true;
        byte[] copy = new byte[rgba.capacity()];
        ByteBuffer dup = rgba.duplicate();
        dup.rewind();
        dup.get(copy);
        Thread thread = new Thread(() -> {
            try {
                Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(copy));
                double scale = Math.min(1, 640.0 / Math.max(width, height));
                Bitmap scaled = scale < 1 ? Bitmap.createScaledBitmap(bitmap,
                        evenDimension(width, scale), evenDimension(height, scale), true) : bitmap;
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream(64 * 1024);
                if (scaled.compress(Bitmap.CompressFormat.JPEG, 55, jpeg)) {
                    signaling.uploadPreview(room, jpeg.toByteArray());
                }
                if (scaled != bitmap) scaled.recycle();
                bitmap.recycle();
            } catch (Exception ignored) {
                // Preview is best-effort; the control stream never depends on it.
            } finally {
                previewBusy = false;
            }
        }, "AntWebPreview");
        thread.setDaemon(true);
        thread.start();
    }

    private static void sendFrame(VideoSource source, ByteBuffer rgba, int width, int height) {
        JavaI420Buffer output = JavaI420Buffer.allocate(width, height);
        VideoFrame frame = new VideoFrame(output, 0, System.nanoTime());
        try {
            YuvHelper.ABGRToI420(rgba, width * 4, output.getDataY(), output.getStrideY(),
                    output.getDataU(), output.getStrideU(), output.getDataV(), output.getStrideV(), width, height);
            source.getCapturerObserver().onFrameCaptured(frame);
        } finally {
            frame.release();
        }
    }

    private void setInputEnabled(boolean enabled) {
        if (inputEnabled != enabled) {
            inputEnabled = enabled;
            // While the web drives this region its text arrives
            // injected, so the VD window's inline keyboard must
            // never pop over the game (see WebControlInputGate);
            // one already open is closed as control takes over.
            WebControlInputGate.setWebDriven(regionId, enabled);
            if (enabled) VirtualDisplayOverlayWindow.hideInput(regionId);
            if (!enabled) main.post(this::cancelGesture);
        }
    }

    void stop(String reason) {
        if (stopped.compareAndSet(false, true)) {
            stopReason = reason;
            status = reason;
            setInputEnabled(false);
            AutoMateMultiRunner.INSTANCE.stopWebOwned(regionId);
            iceReady.countDown();
        }
    }

    private void observeInput(DataChannel channel, boolean primary) {
        channel.registerObserver(new DataChannel.Observer() {
            @Override public void onBufferedAmountChange(long previousAmount) {}
            @Override public void onStateChange() {
                if (!primary) {
                    LaunchDiagnostics.recordThrottled("webcontrol-moves-state",
                            "WebControl: moves channel " + channel.state(), 2_000);
                    return;
                }
                if (channel != inputChannel) return;
                channelState = channel.state();
                LaunchDiagnostics.record("WebControl: control channel " + channelState + " region=" + regionId);
                if (channelState != DataChannel.State.OPEN) setInputEnabled(false);
            }
            @Override public void onMessage(DataChannel.Buffer buffer) {
                if (!buffer.binary || buffer.data.remaining() == 0) return;
                ByteBuffer data = buffer.data.duplicate().order(ByteOrder.BIG_ENDIAN);
                // The unreliable side channel carries pointer moves only (action 1).
                if (!primary && (data.get(0) & 0xff) != 1) return;
                receiveInput(data);
            }
        });
    }

    private void enqueueInput(ByteBuffer data) {
        int action = data.get() & 0xff;
        float x = data.getFloat(), y = data.getFloat();
        if (!inputEnabled || stopped.get() || action > 5 || !(0 <= x && x <= 1 && 0 <= y && y <= 1)) return;
        if (action == 5) {
            // Quality hint: x is the viewer's requested scale ceiling.
            float cap = Math.max(0.3f, Math.min(1f, x));
            if (cap != viewerScaleCap) {
                viewerScaleCap = cap;
                LaunchDiagnostics.record("WebControl: viewer scale cap=" + cap + " region=" + regionId);
            }
            return;
        }
        enqueueControl(() -> applyInput(action, x, y));
    }

    // Shared gate for every viewer input kind: the per-second and
    // pending caps that stop a runaway page, then onto the main
    // thread, where the apply step re-checks the session state.
    private void enqueueControl(Runnable apply) {
        if (!inputEnabled || stopped.get()) return;
        // The counters are touched by every input thread (the
        // HTTPS reader, both WebRTC channels); unsynchronized they
        // raced and could stop a healthy session or weaken the
        // flood cap. The verdict is computed under the lock, the
        // stop itself runs outside it.
        boolean overLimit;
        synchronized (inputGateLock) {
            long now = SystemClock.elapsedRealtime();
            if (now - inputWindow >= 1_000) {
                inputWindow = now;
                inputCount = 0;
            }
            overLimit = ++inputCount > MAX_INPUT_PER_SECOND;
        }
        if (overLimit) {
            stop("Đã ngắt vì trình duyệt gửi quá nhiều thao tác.");
            return;
        }
        if (pendingInput.incrementAndGet() > MAX_PENDING_INPUT) {
            pendingInput.decrementAndGet();
            stop("Đã ngắt vì trình duyệt gửi quá nhiều thao tác.");
            return;
        }
        if (!main.post(() -> {
            try { apply.run(); } finally { pendingInput.decrementAndGet(); }
        })) pendingInput.decrementAndGet();
    }

    private void enqueueTextInput(int flags, int deleteBefore, String text) {
        // Over-long input is clipped, not dropped whole: losing a
        // pasted paragraph silently is worse than delivering its
        // first part, and the clip is on the record.
        if (deleteBefore > 4096) deleteBefore = 4096;
        if (text.length() > 1024) {
            text = text.substring(0, 1024);
            if (Character.isHighSurrogate(text.charAt(text.length() - 1))) {
                text = text.substring(0, text.length() - 1);
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastTextClipLogMs >= 60_000) {
                lastTextClipLogMs = now;
                LaunchDiagnostics.record("WebControl: text input clipped to 1024 chars region=" + regionId);
            }
        }
        boolean enter = (flags & 1) != 0;
        if (deleteBefore == 0 && text.isEmpty() && !enter) return;
        int del = deleteBefore;
        String insert = text;
        enqueueControl(() -> applyTextInput(enter, del, insert));
    }

    private void enqueueKeyInput(int keyCode) {
        if (keyCode < 0 || keyCode > 300) return;
        enqueueControl(() -> applyKeyInput(keyCode));
    }

    // Text lands through the touch bridge's own text machinery —
    // the same path the phone overlay's paste uses — so it works
    // on real EditTexts, web inputs and the game's native fields.
    private void applyTextInput(boolean enter, int deleteBefore, String text) {
        if (stopped.get() || !inputEnabled || SystemClock.elapsedRealtime() >= deadline
                || DataBackupManager.areRegionsSuspended()) return;
        VirtualDisplayTouchBridge.Client target = display.input();
        if (target == null || target.isClosed()) return;
        cancelGesture();
        if (deleteBefore > 0) target.sendTextDelta(deleteBefore, text);
        else if (!text.isEmpty()) target.sendText(text, false);
        if (enter) target.sendText("", true);
    }

    private void applyKeyInput(int keyCode) {
        if (stopped.get() || !inputEnabled || SystemClock.elapsedRealtime() >= deadline
                || DataBackupManager.areRegionsSuspended()) return;
        VirtualDisplayTouchBridge.Client target = display.input();
        if (target == null || target.isClosed()) return;
        cancelGesture();
        target.sendKeyEvent(keyCode);
    }

    private void applyInput(int action, float x, float y) {
        if (stopped.get() || !inputEnabled || SystemClock.elapsedRealtime() >= deadline
                || DataBackupManager.areRegionsSuspended()) return;
        VirtualDisplayTouchBridge.Client target = display.input();
        if (target == null || target.isClosed()) return;
        if (action == 4) {
            cancelGesture();
            target.sendKeyEvent(KeyEvent.KEYCODE_BACK);
            return;
        }
        if (action == 0) {
            if (pointerTarget != null) cancelGesture();
            pointerTarget = target;
            target.sendTouchDown(x, y);
        } else if (pointerTarget == target) {
            if (action == 1) {
                target.sendTouchMove(x, y);
            } else {
                if (action == 2) target.sendTouchUp(x, y);
                else target.sendTouchCancel(x, y);
                pointerTarget = null;
            }
        } else {
            cancelGesture();
            return;
        }
        lastX = x;
        lastY = y;
        main.removeCallbacks(gestureTimeout);
        if (pointerTarget != null) main.postDelayed(gestureTimeout, 10_000);
    }

    private void cancelGesture() {
        main.removeCallbacks(gestureTimeout);
        VirtualDisplayTouchBridge.Client target = pointerTarget;
        pointerTarget = null;
        if (target != null && display.input() == target && !target.isClosed()) {
            target.sendTouchCancel(lastX, lastY);
        }
    }

    private static SessionDescription sdp(Consumer<SdpObserver> request, boolean create)
            throws InterruptedException, IOException {
        CountDownLatch completed = new CountDownLatch(1);
        SessionDescription[] result = new SessionDescription[1];
        AtomicBoolean success = new AtomicBoolean();
        request.accept(new SdpObserver() {
            @Override public void onCreateSuccess(SessionDescription description) {
                result[0] = description;
                success.set(true);
                completed.countDown();
            }
            @Override public void onSetSuccess() { success.set(true); completed.countDown(); }
            @Override public void onCreateFailure(String error) { completed.countDown(); }
            @Override public void onSetFailure(String error) { completed.countDown(); }
        });
        if (!completed.await(10, TimeUnit.SECONDS) || !success.get() || (create && result[0] == null)) {
            throw new IOException("Không thương lượng được phiên WebRTC.");
        }
        return result[0];
    }

    private final class PeerObserver implements PeerConnection.Observer {
        @Override public void onConnectionChange(PeerConnection.PeerConnectionState state) {
            peerState = state;
            LaunchDiagnostics.record("WebControl: peer state=" + state + " region=" + regionId);
            if (state != PeerConnection.PeerConnectionState.CONNECTED) setInputEnabled(false);
        }
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) iceReady.countDown();
        }
        @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
            LaunchDiagnostics.record("WebControl: ICE connection state=" + state + " region=" + regionId);
        }
        @Override public void onIceConnectionReceivingChange(boolean receiving) {}
        @Override public void onIceCandidate(IceCandidate candidate) {
            lastIceCandidateAt = SystemClock.elapsedRealtime();
            String sdp = candidate.sdp;
            if (sdp != null && (sdp.contains("typ relay") || sdp.contains("typ srflx"))) {
                usefulIceCandidate = true;
            }
            if (sdp != null && sdp.contains("typ relay") && !relayCandidateSeen) {
                relayCandidateSeen = true;
                LaunchDiagnostics.record("WebControl: TURN relay candidate allocated region=" + regionId);
            }
        }
        @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
        @Override public void onAddStream(MediaStream stream) {}
        @Override public void onRemoveStream(MediaStream stream) {}
        @Override public void onDataChannel(DataChannel unexpected) { main.post(unexpected::dispose); }
        @Override public void onRenegotiationNeeded() {}
    }
}
