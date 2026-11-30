package vn.antcontainer;

import android.Manifest;
import android.content.Context;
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
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.RtpTransceiver;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.VideoFrame;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.YuvHelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import vn.antcontainer.virtualdisplay.VirtualDisplayManager;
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
    private static boolean initialized;

    private final Context context;
    private final WebControlSignaling signaling;
    private final WebControlDisplay display;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean stopped = new AtomicBoolean();
    private final AtomicInteger pendingInput = new AtomicInteger();
    private final CountDownLatch iceReady = new CountDownLatch(1);
    private final long deadline = SystemClock.elapsedRealtime() + SESSION_TTL_MS;
    final int regionId;

    private volatile PeerConnection.PeerConnectionState peerState = PeerConnection.PeerConnectionState.NEW;
    private volatile DataChannel.State channelState = DataChannel.State.CONNECTING;
    private volatile boolean inputEnabled;
    // Written by the active transport's receiver. A session uses only one transport.
    private long inputWindow;
    private int inputCount;
    private volatile String stopReason = "Đã dừng chia sẻ.";
    volatile String status = "Đang tạo phiên điều khiển…";
    volatile String link;
    volatile boolean finished;

    // Only the main looper reads and writes gesture state.
    private VirtualDisplayTouchBridge.Client pointerTarget;
    private float lastX, lastY;
    private int lastXepGachCommand;
    private final Runnable gestureTimeout = this::cancelGesture;

    WebControlSession(Context context, VirtualDisplayManager.Session session, WebControlSignaling signaling) {
        this.context = context.getApplicationContext();
        this.regionId = session.regionId;
        this.display = new WebControlDisplay(session);
        this.signaling = signaling;
    }

    private static synchronized void initialize(Context context) {
        if (!initialized) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context)
                    .setEnableInternalTracer(false).createInitializationOptions());
            initialized = true;
        }
    }

    void run(String publisherKey) {
        WebControlSignaling.Room room = null;
        EglBase egl = null;
        PeerConnectionFactory factory = null;
        PeerConnection peer = null;
        VideoSource source = null;
        VideoTrack track = null;
        DataChannel channel = null;
        Thread xepGachWorker = null;
        try {
            requireDisplay();
            if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
                throw new IOException("Ant Container chưa có quyền đọc trạng thái mạng để kết nối WebRTC.");
            }
            room = signaling.create(publisherKey);
            publisherKey = null;
            requireDisplay();
            if (room.xepGach) {
                WebControlSignaling.Room activeRoom = room;
                xepGachWorker = new Thread(() -> syncXepGach(activeRoom), "AntWebXepGach");
                xepGachWorker.start();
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
            channel = peer.createDataChannel("control", new DataChannel.Init());
            if (channel == null) throw new IOException("Không mở được kênh thao tác.");
            observeInput(channel);

            PeerConnection rtc = peer;
            SessionDescription offer = sdp(observer -> rtc.createOffer(observer, new MediaConstraints()), true);
            sdp(observer -> rtc.setLocalDescription(observer, offer), false);
            if (!iceReady.await(15, TimeUnit.SECONDS)) {
                throw new IOException("Không tìm được đường truyền video. Kiểm tra cấu hình ICE/TURN.");
            }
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
            captureUntilClosed(source, width, height);
        } catch (IOException error) {
            if (!stopped.get()) stop(error.getMessage());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            stop("Phiên điều khiển đã bị gián đoạn.");
        } catch (Exception | LinkageError error) {
            LaunchDiagnostics.record("Web control failed: " + error.getClass().getSimpleName());
            if (!stopped.get()) stop("Không mở được phiên điều khiển. Kiểm tra kết nối và máy chủ.");
        } finally {
            stop(stopReason);
            if (xepGachWorker != null) xepGachWorker.interrupt();
            try {
                display.release();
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
                finished = true;
            }
        }
    }

    private static int evenDimension(int dimension, double scale) {
        return Math.max(2, (int) Math.round(dimension * scale) & ~1);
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

    private void captureOverHttps(WebControlSignaling.Room room) throws IOException, JSONException, InterruptedException {
        status = "Đang chờ trình duyệt mở liên kết…";
        while (true) {
            requireDisplay();
            if (signaling.httpsViewerReady(room)) break;
            Thread.sleep(500);
        }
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

    private void receiveInput(ByteBuffer input) {
        while (input.remaining() >= INPUT_BYTES) enqueueInput(input);
    }

    private void requireDisplay() throws IOException {
        if (stopped.get()) throw new IOException(stopReason);
        if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("Phiên điều khiển đã hết hạn.");
        if (DataBackupManager.areRegionsSuspended() || !display.isCurrent()) {
            throw new IOException("Màn ảo của vùng đã đóng hoặc thay đổi.");
        }
    }

    private void captureUntilClosed(VideoSource source, int width, int height) throws InterruptedException, IOException {
        ByteBuffer rgba = ByteBuffer.allocateDirect(Math.multiplyExact(Math.multiplyExact(width, height), 4));
        long waitSince = SystemClock.elapsedRealtime();
        long lastFrame = 0;
        boolean hasConnected = false;
        boolean capturing = false;
        source.getCapturerObserver().onCapturerStarted(true);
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
                    display.setCaptureActive(true);
                }
                if (display.capture(rgba)) {
                    sendFrame(source, rgba, width, height);
                    lastFrame = now;
                    setInputEnabled(true);
                    status = "Đang chia sẻ và cho phép điều khiển.";
                } else if (now - lastFrame >= 12_000) {
                    throw new IOException("Không nhận được hình. Hãy giữ cửa sổ vùng đang hiển thị hoặc bật chế độ màn ảo ADB.");
                }
                Thread.sleep(Math.max(5, (1_000 / FRAME_RATE) - (SystemClock.elapsedRealtime() - now)));
            }
        } finally {
            setInputEnabled(false);
            source.getCapturerObserver().onCapturerStopped();
        }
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
            if (!enabled) main.post(this::cancelGesture);
        }
    }

    void stop(String reason) {
        if (stopped.compareAndSet(false, true)) {
            stopReason = reason;
            status = reason;
            setInputEnabled(false);
            iceReady.countDown();
        }
    }

    private void observeInput(DataChannel channel) {
        channel.registerObserver(new DataChannel.Observer() {
            @Override public void onBufferedAmountChange(long previousAmount) {}
            @Override public void onStateChange() {
                channelState = channel.state();
                if (channelState != DataChannel.State.OPEN) setInputEnabled(false);
            }
            @Override public void onMessage(DataChannel.Buffer buffer) {
                if (buffer.binary && buffer.data.remaining() == INPUT_BYTES) {
                    enqueueInput(buffer.data.duplicate().order(ByteOrder.BIG_ENDIAN));
                }
            }
        });
    }

    private void enqueueInput(ByteBuffer data) {
        int action = data.get() & 0xff;
        float x = data.getFloat(), y = data.getFloat();
        if (!inputEnabled || stopped.get() || action > 4 || !(0 <= x && x <= 1 && 0 <= y && y <= 1)) return;
        long now = SystemClock.elapsedRealtime();
        if (now - inputWindow >= 1_000) {
            inputWindow = now;
            inputCount = 0;
        }
        if (++inputCount > MAX_INPUT_PER_SECOND) {
            stop("Đã ngắt vì trình duyệt gửi quá nhiều thao tác.");
            return;
        }
        if (pendingInput.incrementAndGet() > MAX_PENDING_INPUT) {
            pendingInput.decrementAndGet();
            stop("Đã ngắt vì trình duyệt gửi quá nhiều thao tác.");
            return;
        }
        if (!main.post(() -> {
            try { applyInput(action, x, y); } finally { pendingInput.decrementAndGet(); }
        })) pendingInput.decrementAndGet();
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
            if (state != PeerConnection.PeerConnectionState.CONNECTED) setInputEnabled(false);
        }
        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState state) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) iceReady.countDown();
        }
        @Override public void onSignalingChange(PeerConnection.SignalingState state) {}
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState state) {}
        @Override public void onIceConnectionReceivingChange(boolean receiving) {}
        @Override public void onIceCandidate(IceCandidate candidate) {}
        @Override public void onIceCandidatesRemoved(IceCandidate[] candidates) {}
        @Override public void onAddStream(MediaStream stream) {}
        @Override public void onRemoveStream(MediaStream stream) {}
        @Override public void onDataChannel(DataChannel unexpected) { main.post(unexpected::dispose); }
        @Override public void onRenegotiationNeeded() {}
    }
}
