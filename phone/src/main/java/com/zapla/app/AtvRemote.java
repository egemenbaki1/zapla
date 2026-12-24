package com.zapla.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * The remote that Android TV and Google TV already have built in (the "Android TV Remote" service, v2 protocol,
 * the one the Google TV phone app uses). No USB debugging: the phone pairs once with a 6-character code the TV
 * shows, then sends keys over TLS on port 6466. Pairing runs on 6467.
 *
 * <p>Pure Java (no Android classes) so the protocol can be tested from a computer against a TV or an emulator.
 */
final class AtvRemote implements AutoCloseable {
    static final int PAIR_PORT = 6467, REMOTE_PORT = 6466;

    /** The TV refused the code (wrong or expired). */
    static final class BadCode extends Exception { BadCode() { super("code"); } }

    // ================================================================== a few protobuf bytes, by hand
    /** Writes protobuf fields. Only what this protocol needs: varints, length-delimited bytes and messages. */
    static final class Pb {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Pb varint(int field, long v) { tag(field, 0); raw(v); return this; }
        Pb bytes(int field, byte[] v) { tag(field, 2); raw(v.length); b.write(v, 0, v.length); return this; }
        Pb str(int field, String v) { return bytes(field, v.getBytes(StandardCharsets.UTF_8)); }
        Pb msg(int field, Pb m) { return bytes(field, m.toBytes()); }
        byte[] toBytes() { return b.toByteArray(); }

        private void tag(int field, int wire) { raw(((long) field << 3) | wire); }
        private void raw(long v) {
            while ((v & ~0x7FL) != 0) { b.write((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
            b.write((int) v);
        }
    }

    /** One decoded field: its number, and either a varint value or the bytes of a length-delimited field. */
    static final class Field {
        final int no; final long value; final byte[] data;
        Field(int no, long value, byte[] data) { this.no = no; this.value = value; this.data = data; }
    }

    /** The top-level fields of a protobuf message (fixed 32/64-bit fields are skipped). */
    static List<Field> parse(byte[] m) {
        List<Field> out = new ArrayList<>();
        int[] p = {0};
        while (p[0] < m.length) {
            long tag = readVarint(m, p);
            int no = (int) (tag >>> 3), wire = (int) (tag & 7);
            if (wire == 0) out.add(new Field(no, readVarint(m, p), null));
            else if (wire == 2) {
                int n = (int) readVarint(m, p);
                byte[] d = new byte[n];
                System.arraycopy(m, p[0], d, 0, n);
                p[0] += n;
                out.add(new Field(no, 0, d));
            } else if (wire == 5) p[0] += 4;
            else if (wire == 1) p[0] += 8;
            else throw new IllegalArgumentException("wire " + wire);
        }
        return out;
    }

    static Field field(List<Field> fs, int no) {
        for (Field f : fs) if (f.no == no) return f;
        return null;
    }

    private static long readVarint(byte[] m, int[] p) {
        long v = 0;
        for (int shift = 0; ; shift += 7) {
            int x = m[p[0]++] & 0xFF;
            v |= (long) (x & 0x7F) << shift;
            if ((x & 0x80) == 0) return v;
        }
    }

    /** Each message on the wire is a varint length followed by the message. */
    static void write(OutputStream o, byte[] m) throws IOException {
        Pb len = new Pb();
        len.raw(m.length);
        o.write(len.toBytes());
        o.write(m);
        o.flush();
    }

    static byte[] read(InputStream in) throws IOException {
        long n = 0;
        for (int shift = 0; ; shift += 7) {
            int x = in.read();
            if (x < 0) throw new IOException("closed");
            n |= (long) (x & 0x7F) << shift;
            if ((x & 0x80) == 0) break;
        }
        if (n > 1 << 20) throw new IOException("too long");
        byte[] m = new byte[(int) n];
        for (int off = 0; off < n; ) {
            int r = in.read(m, off, (int) n - off);
            if (r < 0) throw new IOException("closed");
            off += r;
        }
        return m;
    }

    // ================================================================== this phone's certificate
    /** The key and the self-signed certificate the TV remembers this phone by; made once, kept in {@code dir}. */
    static final class Identity {
        final PrivateKey key; final X509Certificate cert;
        Identity(PrivateKey key, X509Certificate cert) { this.key = key; this.cert = cert; }
    }

    static Identity identity(File dir, String name) throws Exception {
        File k = new File(dir, "atvremote.key"), c = new File(dir, "atvremote.crt");
        if (k.exists() && c.exists()) {
            PrivateKey pk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(readAll(k)));
            X509Certificate x = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new FileInputStream(c));
            return new Identity(pk, x);
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        byte[] der = selfSigned(kp, name);
        try (FileOutputStream o = new FileOutputStream(k)) { o.write(kp.getPrivate().getEncoded()); }
        try (FileOutputStream o = new FileOutputStream(c)) { o.write(der); }
        return new Identity(kp.getPrivate(), (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new java.io.ByteArrayInputStream(der)));
    }

    /** A minimal X.509 v3 certificate, SHA256withRSA, valid 2020–2049 (DER, built by hand: no extra library). */
    static byte[] selfSigned(KeyPair kp, String name) throws Exception {
        byte[] alg = seq(oid(new int[]{1, 2, 840, 113549, 1, 1, 11}), new byte[]{0x05, 0x00});
        byte[] cn = seq(set(seq(oid(new int[]{2, 5, 4, 3}), tlv(0x0C, name.getBytes(StandardCharsets.UTF_8)))));
        byte[] validity = seq(tlv(0x17, "200101000000Z".getBytes(StandardCharsets.US_ASCII)),
                tlv(0x17, "491231235959Z".getBytes(StandardCharsets.US_ASCII)));
        byte[] serial = tlv(0x02, new BigInteger(63, new java.security.SecureRandom()).add(BigInteger.ONE).toByteArray());
        byte[] tbs = seq(tlv(0xA0, tlv(0x02, new byte[]{2})), serial, alg, cn, validity, cn, kp.getPublic().getEncoded());
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(kp.getPrivate());
        s.update(tbs);
        byte[] sig = s.sign();
        byte[] bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        return seq(tbs, alg, tlv(0x03, bits));
    }

    private static byte[] seq(byte[]... parts) { return tlv(0x30, cat(parts)); }
    private static byte[] set(byte[]... parts) { return tlv(0x31, cat(parts)); }

    private static byte[] oid(int[] arcs) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int v = arcs[i];
            byte[] t = new byte[5];
            int n = 0;
            do { t[n++] = (byte) (v & 0x7F); v >>>= 7; } while (v != 0);
            for (int j = n - 1; j >= 0; j--) b.write(t[j] | (j > 0 ? 0x80 : 0));
        }
        return tlv(0x06, b.toByteArray());
    }

    private static byte[] tlv(int tag, byte[] v) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(tag);
        int n = v.length;
        if (n < 128) b.write(n);
        else if (n < 256) { b.write(0x81); b.write(n); }
        else if (n < 65536) { b.write(0x82); b.write(n >> 8); b.write(n); }
        else { b.write(0x83); b.write(n >> 16); b.write(n >> 8); b.write(n); }
        b.write(v, 0, n);
        return b.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) b.write(p, 0, p.length);
        return b.toByteArray();
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream i = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    // ================================================================== TLS
    /** TLS with this phone's certificate; the TV's own certificate is self-signed, so any is accepted (pairing binds it). */
    static SSLSocket tls(Identity id, String host, int port, int timeoutMs) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("me", id.key, new char[0], new Certificate[]{id.cert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);
        TrustManager any = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] c, String a) { }
            @Override public void checkServerTrusted(X509Certificate[] c, String a) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), new TrustManager[]{any}, null);
        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), timeoutMs);
        raw.setSoTimeout(timeoutMs);
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(raw, host, port, true);
        s.startHandshake();
        return s;
    }

    // ================================================================== pairing (port 6467)
    private static final int OK = 200, PROTOCOL = 2, HEX = 3, ROLE_INPUT = 1;

    /** An open pairing: {@link #start} makes the TV show its code, {@link #finish} sends the code back. */
    static final class Pairing implements AutoCloseable {
        private final SSLSocket s;
        private final Identity id;

        private Pairing(SSLSocket s, Identity id) { this.s = s; this.id = id; }

        /** Opens pairing; when this returns the TV shows a 6-character code. */
        static Pairing start(Identity id, String host, String clientName) throws Exception {
            return start(id, host, clientName, PAIR_PORT);
        }

        static Pairing start(Identity id, String host, String clientName, int port) throws Exception {
            Pairing p = new Pairing(tls(id, host, port, 10_000), id);
            p.send(new Pb().msg(10, new Pb().str(1, "atvremote").str(2, clientName)));
            p.expect(11);
            Pb enc = new Pb().varint(1, HEX).varint(2, 6);
            p.send(new Pb().msg(20, new Pb().msg(1, enc).varint(3, ROLE_INPUT)));
            p.expect(20);
            p.send(new Pb().msg(30, new Pb().msg(1, new Pb().varint(1, HEX).varint(2, 6)).varint(2, ROLE_INPUT)));
            p.expect(31);
            p.s.setSoTimeout(120_000);   // the viewer reads and types the code
            return p;
        }

        /** Sends the code the TV shows. Throws {@link BadCode} if it is not the TV's code. */
        void finish(String code) throws Exception {
            X509Certificate server = (X509Certificate) s.getSession().getPeerCertificates()[0];
            byte[] secret = secret((RSAPublicKey) id.cert.getPublicKey(), (RSAPublicKey) server.getPublicKey(), code);
            if (secret == null) throw new BadCode();
            send(new Pb().msg(40, new Pb().bytes(1, secret)));
            try { expect(41); } catch (IOException e) { throw new BadCode(); }
        }

        private void send(Pb inner) throws IOException {
            byte[] m = new Pb().varint(1, PROTOCOL).varint(2, OK).toBytes();
            byte[] body = inner.toBytes();
            byte[] all = new byte[m.length + body.length];
            System.arraycopy(m, 0, all, 0, m.length);
            System.arraycopy(body, 0, all, m.length, body.length);
            write(s.getOutputStream(), all);
        }

        private void expect(int no) throws IOException {
            List<Field> fs = parse(read(s.getInputStream()));
            Field st = field(fs, 2);
            if (st != null && st.value != OK) throw new IOException("status " + st.value);
            if (field(fs, no) == null) throw new IOException("expected " + no);
        }

        @Override public void close() { try { s.close(); } catch (IOException ignored) { } }
    }

    /**
     * The pairing secret: SHA-256 over both public keys (modulus and exponent, no leading zero bytes) and the last
     * 4 hex digits of the code. The first 2 digits of the code are the first byte of that hash: a typo is caught
     * here, before the TV sees it ({@code null}).
     */
    static byte[] secret(RSAPublicKey client, RSAPublicKey server, String code) throws Exception {
        String c = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!c.matches("[0-9A-F]{6}")) return null;
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(unsigned(client.getModulus()));
        d.update(unsigned(client.getPublicExponent()));
        d.update(unsigned(server.getModulus()));
        d.update(unsigned(server.getPublicExponent()));
        d.update(hex(c.substring(2)));
        byte[] h = d.digest();
        return (h[0] & 0xFF) == Integer.parseInt(c.substring(0, 2), 16) ? h : null;
    }

    static byte[] unsigned(BigInteger v) {
        byte[] b = v.abs().toByteArray();
        int i = 0;
        while (i < b.length - 1 && b[i] == 0) i++;
        byte[] out = new byte[b.length - i];
        System.arraycopy(b, i, out, 0, out.length);
        return out;
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    // ================================================================== the remote (port 6466)
    static final int SHORT = 3, START_LONG = 1, END_LONG = 2;
    private static final int CODE1 = 622;

    private final SSLSocket s;
    private final Object writeLock = new Object();
    private volatile boolean closed;

    private AtvRemote(SSLSocket s) { this.s = s; }

    /** Connects to a paired TV. An unpaired phone is refused by the TV during or right after the handshake. */
    static AtvRemote connect(Identity id, String host, String model, String appVersion) throws Exception {
        return connect(id, host, model, appVersion, REMOTE_PORT);
    }

    static AtvRemote connect(Identity id, String host, String model, String appVersion, int port) throws Exception {
        SSLSocket s = tls(id, host, port, 8_000);
        AtvRemote r = new AtvRemote(s);
        // the TV starts: it says what it is, then turns the remote on; answer both, then keep answering its pings
        for (int i = 0; i < 6; i++) {
            List<Field> fs = parse(read(s.getInputStream()));
            if (field(fs, 1) != null) {
                Pb info = new Pb().str(1, model).str(2, "Zapla").varint(3, 1).str(4, "1").str(5, "com.zapla.app").str(6, appVersion);
                r.send(new Pb().msg(1, new Pb().varint(1, CODE1).msg(2, info)));
            } else if (field(fs, 2) != null) {
                r.send(new Pb().msg(2, new Pb().varint(1, CODE1)));
                break;
            } else r.answer(fs);
        }
        s.setSoTimeout(0);
        Thread t = new Thread(r::pump, "atvremote");
        t.setDaemon(true);
        t.start();
        return r;
    }

    /** Reads what the TV sends and answers its pings (it drops the connection if they go unanswered). */
    private void pump() {
        try {
            while (!closed) answer(parse(read(s.getInputStream())));
        } catch (Exception e) {
            close();
        }
    }

    private void answer(List<Field> fs) throws IOException {
        Field edit = field(fs, 21), show = field(fs, 22);
        if (edit != null) {   // the TV's text field changed: its counters are the ones the next edit must carry
            List<Field> e = parse(edit.data);
            Field ime = field(e, 1), fld = field(e, 2);
            if (ime != null) imeCounter = (int) ime.value;
            if (fld != null) fieldCounter = (int) fld.value;
        }
        if (show != null) {   // a text field came up on the TV
            Field st = field(parse(show.data), 2);
            Field fld = st == null ? null : field(parse(st.data), 1);
            if (fld != null) fieldCounter = (int) fld.value;
        }
        Field ping = field(fs, 8);
        if (ping != null) {
            Field v = field(parse(ping.data), 1);
            send(new Pb().msg(9, new Pb().varint(1, v == null ? 0 : v.value)));
        }
    }

    /** Presses an Android key ({@code android.view.KeyEvent} code). */
    void key(int keyCode, int direction) throws IOException {
        send(new Pb().msg(10, new Pb().varint(1, keyCode).varint(2, direction)));
    }

    void key(int keyCode) throws IOException { key(keyCode, SHORT); }

    /** Opens a link or an app on the TV (for example {@code market://launch?id=…} or an https deep link). */
    void open(String link) throws IOException {
        send(new Pb().msg(90, new Pb().str(1, link)));
    }

    private volatile int imeCounter, fieldCounter;

    /**
     * Types into the text field the TV shows (search boxes, sign-in forms), any letters, Turkish included: one batch
     * edit carrying the TV's own counters, as the Google TV app does. Nothing happens when no field is up.
     */
    void text(String t) throws IOException {
        int end = Math.max(0, t.length() - 1);
        Pb obj = new Pb().varint(1, end).varint(2, end).str(3, t);
        Pb info = new Pb().varint(1, 1).msg(2, obj);
        send(new Pb().msg(21, new Pb().varint(1, imeCounter).varint(2, fieldCounter).msg(3, info)));
    }

    boolean alive() { return !closed && !s.isClosed(); }

    private void send(Pb m) throws IOException {
        synchronized (writeLock) { write(s.getOutputStream(), m.toBytes()); }
    }

    @Override public void close() {
        closed = true;
        try { s.close(); } catch (IOException ignored) { }
    }
}
