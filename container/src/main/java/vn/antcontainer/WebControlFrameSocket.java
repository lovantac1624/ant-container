package vn.antcontainer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/** One HTTPS-upgraded socket for outbound JPEG frames and inbound gestures. */
final class WebControlFrameSocket extends WebSocketListener implements AutoCloseable {
    private static final long MAX_QUEUED_BYTES = 64 * 1024;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .pingInterval(15, TimeUnit.SECONDS)
            .build();

    private final Consumer<ByteBuffer> input;
    private final CountDownLatch handshake = new CountDownLatch(1);
    private volatile boolean connected;
    private WebSocket socket;

    private WebControlFrameSocket(Consumer<ByteBuffer> input) {
        this.input = input;
    }

    static WebControlFrameSocket open(String url, String hostToken, Consumer<ByteBuffer> input)
            throws InterruptedException {
        WebControlFrameSocket publisher = new WebControlFrameSocket(input);
        Request request = new Request.Builder().url(url).header("Authorization", "Bearer " + hostToken).build();
        publisher.socket = CLIENT.newWebSocket(request, publisher);
        boolean ready = false;
        try {
            ready = publisher.handshake.await(5, TimeUnit.SECONDS) && publisher.connected;
            return ready ? publisher : null;
        } finally {
            if (!ready) publisher.close();
        }
    }

    @Override public void onOpen(WebSocket ws, Response response) {
        connected = true;
        handshake.countDown();
    }

    @Override public void onMessage(WebSocket ws, ByteString bytes) {
        if (connected) input.accept(bytes.asByteBuffer().order(ByteOrder.BIG_ENDIAN));
    }

    @Override public void onClosing(WebSocket ws, int code, String reason) {
        connected = false;
        ws.close(code, null);
    }

    @Override public void onClosed(WebSocket ws, int code, String reason) {
        connected = false;
        handshake.countDown();
    }

    @Override public void onFailure(WebSocket ws, Throwable error, Response response) {
        connected = false;
        handshake.countDown();
    }

    boolean canSendFrame() throws IOException {
        if (!connected) throw new IOException("Kênh hình qua HTTPS đã ngắt kết nối.");
        return socket.queueSize() < MAX_QUEUED_BYTES;
    }

    void sendFrame(byte[] jpeg) throws IOException {
        if (!connected || !socket.send(ByteString.of(jpeg))) {
            throw new IOException("Không gửi được hình qua HTTPS.");
        }
    }

    @Override public void close() {
        connected = false;
        socket.cancel();
    }
}
