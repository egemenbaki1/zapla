package com.zapla.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.List;

import java.io.File;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import org.junit.Test;

public class AtvRemoteTest {
    @Test public void protobufMatchesKnownBytes() {
        // remote_key_inject { key_code: 24 (volume up), direction: SHORT }
        byte[] m = new AtvRemote.Pb().msg(10, new AtvRemote.Pb().varint(1, 24).varint(2, 3)).toBytes();
        assertArrayEquals(new byte[]{0x52, 0x04, 0x08, 0x18, 0x10, 0x03}, m);
        // a varint over one byte: 622 = 0xEE 0x04
        assertArrayEquals(new byte[]{0x08, (byte) 0xEE, 0x04}, new AtvRemote.Pb().varint(1, 622).toBytes());
    }

    @Test public void parseReadsBackNestedFields() {
        byte[] m = new AtvRemote.Pb().varint(1, 2).varint(2, 200).msg(8, new AtvRemote.Pb().varint(1, 7)).str(3, "x").toBytes();
        List<AtvRemote.Field> fs = AtvRemote.parse(m);
        assertEquals(200, AtvRemote.field(fs, 2).value);
        assertEquals(7, AtvRemote.field(AtvRemote.parse(AtvRemote.field(fs, 8).data), 1).value);
        assertEquals("x", new String(AtvRemote.field(fs, 3).data));
        assertNull(AtvRemote.field(fs, 9));
    }

    @Test public void framingRoundTrips() throws Exception {
        byte[] big = new byte[300];
        big[299] = 9;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        AtvRemote.write(o, big);
        assertEquals((byte) 0xAC, o.toByteArray()[0]);   // 300 as a varint: AC 02
        assertArrayEquals(big, AtvRemote.read(new ByteArrayInputStream(o.toByteArray())));
    }

    @Test public void selfSignedCertificateParsesAndVerifies() throws Exception {
        KeyPair kp = rsa();
        byte[] der = AtvRemote.selfSigned(kp, "Zapla Ğüş");
        X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
        c.verify(kp.getPublic());
        assertEquals(3, c.getVersion());
        assertEquals("CN=Zapla Ğüş", c.getSubjectX500Principal().getName());
        assertEquals(kp.getPublic(), c.getPublicKey());
    }

    @Test public void secretChecksTheCodeBeforeSendingIt() throws Exception {
        RSAPublicKey a = (RSAPublicKey) rsa().getPublic(), b = (RSAPublicKey) rsa().getPublic();
        // the code the TV would show for these keys and nonce 1A2B
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(AtvRemote.unsigned(a.getModulus())); d.update(AtvRemote.unsigned(a.getPublicExponent()));
        d.update(AtvRemote.unsigned(b.getModulus())); d.update(AtvRemote.unsigned(b.getPublicExponent()));
        d.update(new byte[]{0x1A, 0x2B});
        byte[] h = d.digest();
        String code = String.format("%02X1A2B", h[0] & 0xFF);
        assertArrayEquals(h, AtvRemote.secret(a, b, code));
        assertArrayEquals(h, AtvRemote.secret(a, b, " " + code.toLowerCase() + " "));   // typed in lower case, with spaces
        String typo = String.format("%02X1A2B", (h[0] + 1) & 0xFF);
        assertNull(AtvRemote.secret(a, b, typo));
        assertNull(AtvRemote.secret(a, b, "12345"));
        assertNull(AtvRemote.secret(a, b, "GHIJKL"));
    }

    @Test public void unsignedDropsTheSignByte() {
        assertArrayEquals(new byte[]{0x01, 0x00, 0x01}, AtvRemote.unsigned(BigInteger.valueOf(65537)));
        assertArrayEquals(new byte[]{(byte) 0xFF}, AtvRemote.unsigned(BigInteger.valueOf(255)));   // toByteArray gives 00 FF
        assertNotNull(AtvRemote.unsigned(BigInteger.ZERO));
    }

    private static KeyPair rsa() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    // ------------------------------------------------------------------ against a pretend TV on this computer
    /** A TLS server that asks for the client's certificate, like the TV does. */
    private static SSLServerSocket tvServer(AtvRemote.Identity tv) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("tv", tv.key, new char[0], new Certificate[]{tv.cert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);
        TrustManager any = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
            @Override public void checkServerTrusted(X509Certificate[] c, String a) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{any}, null);
        SSLServerSocket ss = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(0);
        ss.setNeedClientAuth(true);
        return ss;
    }

    private static List<AtvRemote.Field> readMsg(SSLSocket s) throws Exception { return AtvRemote.parse(AtvRemote.read(s.getInputStream())); }
    private static void sendMsg(SSLSocket s, AtvRemote.Pb m) throws Exception { AtvRemote.write(s.getOutputStream(), m.toBytes()); }

    private static AtvRemote.Pb pairingReply(int field) {
        return new AtvRemote.Pb().varint(1, 2).varint(2, 200).msg(field, new AtvRemote.Pb());
    }

    @Test public void pairsWithAPretendTvAndSendsKeys() throws Exception {
        File dir = Files.createTempDirectory("atv").toFile();
        AtvRemote.Identity phone = AtvRemote.identity(dir, "Zapla");
        AtvRemote.Identity again = AtvRemote.identity(dir, "Zapla");   // made once, read back the second time
        assertEquals(phone.cert, again.cert);
        File tvDir = Files.createTempDirectory("tv").toFile();
        AtvRemote.Identity tv = AtvRemote.identity(tvDir, "TV");

        // pairing: the TV checks the secret against its own code
        SSLServerSocket pairSrv = tvServer(tv);
        AtomicReference<String> code = new AtomicReference<>();
        AtomicReference<Object> tvSaw = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try (SSLSocket s = (SSLSocket) pairSrv.accept()) {
                List<AtvRemote.Field> req = readMsg(s);
                List<AtvRemote.Field> pr = AtvRemote.parse(AtvRemote.field(req, 10).data);
                tvSaw.set(new String(AtvRemote.field(pr, 2).data));
                sendMsg(s, pairingReply(11));
                assertNotNull(AtvRemote.field(readMsg(s), 20)); sendMsg(s, pairingReply(20));
                assertNotNull(AtvRemote.field(readMsg(s), 30)); sendMsg(s, pairingReply(31));
                X509Certificate client = (X509Certificate) s.getSession().getPeerCertificates()[0];
                MessageDigest d = MessageDigest.getInstance("SHA-256");
                RSAPublicKey c = (RSAPublicKey) client.getPublicKey(), me = (RSAPublicKey) tv.cert.getPublicKey();
                d.update(AtvRemote.unsigned(c.getModulus())); d.update(AtvRemote.unsigned(c.getPublicExponent()));
                d.update(AtvRemote.unsigned(me.getModulus())); d.update(AtvRemote.unsigned(me.getPublicExponent()));
                d.update(new byte[]{(byte) 0xC0, (byte) 0xDE});
                byte[] h = d.digest();
                code.set(String.format("%02XC0DE", h[0] & 0xFF));
                synchronized (code) { code.notifyAll(); }
                byte[] got = AtvRemote.field(AtvRemote.parse(AtvRemote.field(readMsg(s), 40).data), 1).data;
                if (java.util.Arrays.equals(got, h)) sendMsg(s, pairingReply(41));
            } catch (Throwable e) { tvSaw.set(e); }
        });
        t.start();
        try (AtvRemote.Pairing p = AtvRemote.Pairing.start(phone, "127.0.0.1", "Zapla", pairSrv.getLocalPort())) {
            synchronized (code) { while (code.get() == null) code.wait(5000); }
            p.finish(code.get().toLowerCase());
        }
        t.join(5000);
        assertEquals("Zapla", tvSaw.get());

        // the remote: configure, set active, a ping, then a key
        SSLServerSocket remSrv = tvServer(tv);
        AtomicReference<Object> keys = new AtomicReference<>();
        Thread r = new Thread(() -> {
            try (SSLSocket s = (SSLSocket) remSrv.accept()) {
                sendMsg(s, new AtvRemote.Pb().msg(1, new AtvRemote.Pb().varint(1, 622)));
                List<AtvRemote.Field> conf = AtvRemote.parse(AtvRemote.field(readMsg(s), 1).data);
                assertEquals(622, AtvRemote.field(conf, 1).value);
                sendMsg(s, new AtvRemote.Pb().msg(2, new AtvRemote.Pb().varint(1, 622)));
                assertNotNull(AtvRemote.field(readMsg(s), 2));
                sendMsg(s, new AtvRemote.Pb().msg(8, new AtvRemote.Pb().varint(1, 41)));
                List<AtvRemote.Field> pong = AtvRemote.parse(AtvRemote.field(readMsg(s), 9).data);
                assertEquals(41, AtvRemote.field(pong, 1).value);
                List<AtvRemote.Field> key = AtvRemote.parse(AtvRemote.field(readMsg(s), 10).data);
                keys.set(AtvRemote.field(key, 1).value + "/" + AtvRemote.field(key, 2).value);
                List<AtvRemote.Field> link = AtvRemote.parse(AtvRemote.field(readMsg(s), 90).data);
                keys.set(keys.get() + " " + new String(AtvRemote.field(link, 1).data));
                // a search box comes up (counters 7 and 3), then the phone types into it
                sendMsg(s, new AtvRemote.Pb().msg(21, new AtvRemote.Pb().varint(1, 7).varint(2, 3)));
                List<AtvRemote.Field> ed = AtvRemote.parse(AtvRemote.field(readMsg(s), 21).data);
                List<AtvRemote.Field> info = AtvRemote.parse(AtvRemote.field(ed, 3).data);
                List<AtvRemote.Field> obj = AtvRemote.parse(AtvRemote.field(info, 2).data);
                keys.set(keys.get() + " " + AtvRemote.field(ed, 1).value + "/" + AtvRemote.field(ed, 2).value
                        + " " + AtvRemote.field(info, 1).value + " " + new String(AtvRemote.field(obj, 3).data, java.nio.charset.StandardCharsets.UTF_8)
                        + " " + AtvRemote.field(obj, 1).value);
            } catch (Throwable e) { keys.set(e); }
        });
        r.start();
        try (AtvRemote remote = AtvRemote.connect(phone, "127.0.0.1", "Test", "1", remSrv.getLocalPort())) {
            Thread.sleep(300);   // let the pump answer the ping
            remote.key(24);
            remote.open("market://launch?id=com.zapla.tv");
            Thread.sleep(300);   // the field shows up
            remote.text("Şahsiyet");
            r.join(5000);
        }
        assertEquals("24/3 market://launch?id=com.zapla.tv 7/3 1 Şahsiyet 7", keys.get());
    }

    @Test(expected = AtvRemote.BadCode.class)
    public void aMistypedCodeNeverReachesTheTv() throws Exception {
        AtvRemote.Identity tv = AtvRemote.identity(Files.createTempDirectory("tv2").toFile(), "TV");
        SSLServerSocket pairSrv = tvServer(tv);
        Thread t = new Thread(() -> {
            try (SSLSocket s = (SSLSocket) pairSrv.accept()) {
                readMsg(s); sendMsg(s, pairingReply(11));
                readMsg(s); sendMsg(s, pairingReply(20));
                readMsg(s); sendMsg(s, pairingReply(31));
                s.setSoTimeout(3000);
                readMsg(s);
            } catch (Throwable ignored) { }
        });
        t.start();
        AtvRemote.Identity phone = AtvRemote.identity(Files.createTempDirectory("ph2").toFile(), "Zapla");
        try (AtvRemote.Pairing p = AtvRemote.Pairing.start(phone, "127.0.0.1", "Zapla", pairSrv.getLocalPort())) {
            p.finish("zz0000");
        }
    }

    @Test public void everyRemoteKeyHasAnAndroidCode() {
        for (String k : new String[]{"up", "down", "left", "right", "ok", "back", "home", "menu", "play", "rew", "ff", "del", "enter", "volup", "voldown", "mute", "settings", "sleep"})
            org.junit.Assert.assertTrue(k, RemoteLink.code(k) > 0);
        assertEquals(24, RemoteLink.code("volup"));
        assertEquals(-1, RemoteLink.code("nope"));
    }
}
