package edu.hitsz.application;

import static org.junit.Assert.*;
import android.os.Looper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class NetworkLifecycleTest {
    @Test public void oversizedChunkedResponseReportsError() throws Exception {
        NetworkClient client = new NetworkClient();
        AtomicReference<String> failure = new AtomicReference<>();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread serving = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(3000);
                    BufferedReader request = new BufferedReader(new InputStreamReader(
                            socket.getInputStream(), StandardCharsets.US_ASCII));
                    for (String line = request.readLine(); line != null && !line.isEmpty();
                            line = request.readLine()) { }
                    String body = "{\"data\":\"" + "x".repeat(256 * 1024) + "\"}";
                    String response = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                            + Integer.toHexString(body.length()) + "\r\n" + body + "\r\n0\r\n\r\n";
                    socket.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                } catch (IOException ignored) { }
            });
            serving.setDaemon(true);
            serving.start();
            try {
                client.request("http://127.0.0.1:" + server.getLocalPort(), "/api/scores", null,
                        (data, error) -> failure.set(error));
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (failure.get() == null && System.nanoTime() < deadline) {
                    Thread.sleep(10);
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                }
                assertEquals("服务器响应过大", failure.get());
            } finally {
                client.release();
            }
        }
    }

    @Test public void destroyedActivityReceivesNoCancelledHttpCallback() throws Exception {
        CountDownLatch accepted = new CountDownLatch(1), releaseServer = new CountDownLatch(1);
        AtomicInteger callbacks = new AtomicInteger();
        NetworkClient client = new NetworkClient();
        try (ServerSocket server = new ServerSocket(0)) {
            Thread serving = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    accepted.countDown(); releaseServer.await(3, TimeUnit.SECONDS);
                } catch (Exception ignored) { }
            });
            serving.start();
            try {
                client.request("http://127.0.0.1:" + server.getLocalPort(), "/", null,
                        (data, error) -> callbacks.incrementAndGet());
                assertTrue(accepted.await(3, TimeUnit.SECONDS));
                client.release();
                releaseServer.countDown(); serving.join(3000);
                for (int i = 0; i < 30; i++) {
                    Thread.sleep(10); Shadows.shadowOf(Looper.getMainLooper()).idle();
                }
                assertEquals("Callback must not access a destroyed Activity", 0, callbacks.get());
            } finally { releaseServer.countDown(); client.release(); serving.join(3000); }
        }
    }
    @Test public void invalidServerAddressReportsErrorInsteadOfCrashing() {
        NetworkClient client = new NetworkClient();
        AtomicInteger errors = new AtomicInteger();
        try {
            client.request("bad-server-address", "/api/scores", null, (data, error) -> {
                assertNull(data); assertNotNull(error); errors.incrementAndGet();
            });
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, errors.get());
        } finally { client.release(); }
    }

    @Test public void invalidRoomAddressReportsErrorInsteadOfCrashing() {
        NetworkClient client = new NetworkClient();
        AtomicInteger errors = new AtomicInteger();
        try {
            client.connect("bad-server-address", NetworkClient.json("type", "create"),
                    new NetworkClient.Events() {
                        @Override public void event(org.json.JSONObject message) {
                            fail("Invalid URL cannot receive room events");
                        }
                        @Override public void disconnected(String reason) {
                            assertNotNull(reason);
                            errors.incrementAndGet();
                        }
                    });
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, errors.get());
        } finally { client.release(); }
    }
}
