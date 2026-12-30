package com.asmontec.dvrtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Teste la détection contre un faux DVR local avec authentification Digest. */
public class DvrScannerTest {
    private static final String PASS = "p@ss:word";

    private final Set<String> streams = new HashSet<>();
    private final AtomicInteger refused = new AtomicInteger();
    private ServerSocket server;

    @Before
    public void start() throws IOException {
        server = new ServerSocket(0);
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    new Thread(() -> serve(s)).start();
                } catch (IOException e) {
                    return;
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    @After
    public void stop() throws IOException {
        server.close();
    }

    private void serve(Socket s) {
        try (Socket socket = s) {
            BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            String request;
            while ((request = in.readLine()) != null) {
                String url = request.split(" ")[1];
                String auth = null;
                String line;
                while (!(line = in.readLine()).isEmpty()) {
                    if (line.startsWith("Authorization: ")) {
                        auth = line;
                    }
                }
                String expected = md5(md5("admin:dvr:" + PASS) + ":n1:" + md5("DESCRIBE:" + url));
                String reply;
                if (auth == null || !auth.contains("response=\"" + expected + "\"")) {
                    if (auth != null) {
                        refused.incrementAndGet();
                    }
                    reply = "RTSP/1.0 401 Unauthorized\r\n"
                            + "WWW-Authenticate: Digest realm=\"dvr\", nonce=\"n1\"\r\n\r\n";
                } else if (streams.contains(url.replaceFirst("rtsp://[^/]+", ""))) {
                    String sdp = "v=0\r\nm=video 0 RTP/AVP 96\r\n";
                    reply = "RTSP/1.0 200 OK\r\nContent-Length: " + sdp.length() + "\r\n\r\n" + sdp;
                } else {
                    reply = "RTSP/1.0 404 Not Found\r\n\r\n";
                }
                socket.getOutputStream().write(reply.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // connexion fermée par le client
        }
    }

    private static String md5(String s) throws Exception {
        byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
        return String.format("%032x", new BigInteger(1, d));
    }

    private DvrScanner scanner(String pass) {
        return new DvrScanner("127.0.0.1", server.getLocalPort(), "admin", pass);
    }

    @Test
    public void detectsHikvisionWithMissingSubStream() throws Exception {
        streams.add("/Streaming/Channels/101");
        streams.add("/Streaming/Channels/102");
        streams.add("/Streaming/Channels/301");
        DvrScanner.Found f = scanner(PASS).scan(null, 0);
        assertEquals(DvrModel.HIKVISION, f.model);
        assertEquals(2, f.cameras.size());
        assertTrue(f.cameras.get(0).hasSub);
        assertEquals(3, f.cameras.get(1).channel);
        assertTrue(!f.cameras.get(1).hasSub);
    }

    @Test
    public void detectsDahuaWhenChannelOneIsUnplugged() throws Exception {
        streams.add("/cam/realmonitor?channel=2&subtype=0");
        streams.add("/cam/realmonitor?channel=2&subtype=1");
        DvrScanner.Found f = scanner(PASS).scan(null, 0);
        assertEquals(DvrModel.DAHUA, f.model);
        assertEquals(2, f.cameras.get(0).channel);
    }

    @Test
    public void wrongPasswordStopsQuicklyToAvoidLockout() throws Exception {
        try {
            scanner("faux").scan(null, 0);
            fail();
        } catch (DvrScanner.ScanException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("refusé"));
        }
        assertTrue("échecs : " + refused.get(), refused.get() <= 2);
    }
}
