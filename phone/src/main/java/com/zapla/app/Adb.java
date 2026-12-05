package com.zapla.app;

import android.content.Context;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * A small network ADB client: installs Zapla TV on a TV from the phone, the way
 * {@code adb install} does from a computer. The TV must have USB / network debugging turned on (port 5555).
 * The first time, the TV asks "Allow USB debugging?" for this phone; the user accepts once.
 */
final class Adb {
    static final int PORT = 5555;

    interface Progress { void on(long done, long total); }

    /** The TV hasn't accepted this phone's key (the prompt was dismissed or timed out). */
    static final class NeedsApproval extends Exception { NeedsApproval() { super("approval"); } }

    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int VERSION = 0x01000000, MAXDATA = 256 * 1024;

    private final Socket sock;
    private final DataInputStream in;
    private final OutputStream out;
    private int maxData = 4096, nextId = 1;

    private Adb(Socket s) throws Exception {
        sock = s;
        in = new DataInputStream(new java.io.BufferedInputStream(s.getInputStream(), 64 * 1024));
        out = s.getOutputStream();
    }

    /**
     * Connects and authenticates. If the TV doesn't know this phone yet, it sends the public key and
     * {@code onPrompt} runs while the TV shows its prompt (up to {@code approvalMs}).
     */
    static Adb connect(KeyPair kp, String name, String host, int approvalMs, Runnable onPrompt) throws Exception {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 4000);
            s.setSoTimeout(10000);
            Adb a = new Adb(s);
            a.send(CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.US_ASCII));
            boolean sentSig = false, sentKey = false;
            while (true) {
                Msg m;
                try { m = a.read(); }
                catch (java.net.SocketTimeoutException e) { if (sentKey) throw new NeedsApproval(); throw e; }
                if (m.cmd == CNXN) {
                    a.maxData = Math.max(4096, Math.min(MAXDATA, m.arg1));
                    s.setSoTimeout(120000);
                    return a;
                }
                if (m.cmd != AUTH) continue;
                if (!sentSig) {
                    a.send(AUTH, 2, 0, sign(kp.getPrivate(), m.data));   // known key: the TV connects at once
                    sentSig = true;
                } else if (!sentKey) {
                    a.send(AUTH, 3, 0, publicKey((RSAPublicKey) kp.getPublic(), name));   // TV shows its prompt
                    sentKey = true;
                    s.setSoTimeout(approvalMs);
                    if (onPrompt != null) onPrompt.run();
                } else throw new NeedsApproval();
            }
        } catch (Exception e) {
            try { s.close(); } catch (Exception ignored) { }
            throw e;
        }
    }

    void close() { try { sock.close(); } catch (Exception ignored) { } }

    /** Runs a shell command and returns its output. */
    String shell(String command) throws Exception {
        return exec("shell:" + command, null, 0, null);
    }

    /** Streams an APK to the package manager; returns its answer ("Success" or "Failure [...]"). */
    String install(File apk, Progress p) throws Exception {
        long size = apk.length();
        try (InputStream data = new FileInputStream(apk)) {
            return exec("exec:cmd package install -r -S " + size, data, size, p).trim();
        }
    }

    private String exec(String service, InputStream data, long size, Progress p) throws Exception {
        int local = nextId++;
        send(OPEN, local, 0, (service + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int remote = 0;
        // wait for the stream to open
        while (remote == 0) {
            Msg m = read();
            if (m.cmd == OKAY && m.arg1 == local) remote = m.arg0;
            else if (m.cmd == CLSE && m.arg1 == local) throw new java.io.IOException("refused: " + service);
        }
        if (data != null) {
            byte[] buf = new byte[maxData];
            long sent = 0;
            while (sent < size) {
                int n = data.read(buf, 0, (int) Math.min(buf.length, size - sent));
                if (n < 0) break;
                send(WRTE, local, remote, n == buf.length ? buf : java.util.Arrays.copyOf(buf, n));
                sent += n;
                if (p != null) p.on(sent, size);
                // one packet in flight: wait for the TV's OKAY (answer output may arrive meanwhile)
                while (true) {
                    Msg m = read();
                    if (m.arg1 != local) continue;
                    if (m.cmd == OKAY) break;
                    if (m.cmd == WRTE) { result.write(m.data); send(OKAY, local, remote, new byte[0]); }
                    else if (m.cmd == CLSE) return result.toString("UTF-8");
                }
            }
        }
        while (true) {
            Msg m;
            try { m = read(); } catch (java.io.EOFException e) { break; }
            if (m.arg1 != local) continue;
            if (m.cmd == WRTE) { result.write(m.data); send(OKAY, local, remote, new byte[0]); }
            else if (m.cmd == CLSE) { send(CLSE, local, remote, new byte[0]); break; }
        }
        return result.toString("UTF-8");
    }

    // ------------------------------------------------------------------ protocol
    private static final class Msg { int cmd, arg0, arg1; byte[] data; }

    private void send(int cmd, int a0, int a1, byte[] data) throws Exception {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        out.write(h.array());
        out.write(data);
        out.flush();
    }

    private Msg read() throws Exception {
        byte[] hb = new byte[24];
        in.readFully(hb);
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt(); m.arg0 = h.getInt(); m.arg1 = h.getInt();
        int len = h.getInt();
        if (len < 0 || len > 1 << 20) throw new java.io.IOException("bad packet");
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    // ------------------------------------------------------------------ key
    /** This phone's ADB key, created once and kept in the app's private files. */
    static KeyPair keys(Context c) throws Exception {
        File priv = new File(c.getFilesDir(), "adbkey"), pub = new File(c.getFilesDir(), "adbkey.pub");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv)));
            RSAPublicKey pubk = (RSAPublicKey) kf.generatePublic(new X509EncodedKeySpec(readAll(pub)));
            return new KeyPair(pubk, pk);
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        try (FileOutputStream o = new FileOutputStream(priv)) { o.write(kp.getPrivate().getEncoded()); }
        try (FileOutputStream o = new FileOutputStream(pub)) { o.write(kp.getPublic().getEncoded()); }
        return kp;
    }

    private static byte[] readAll(File f) throws Exception {
        try (InputStream i = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    /** ADB signature: PKCS#1 v1.5 block with the SHA-1 DigestInfo prefix around the 20-byte token (not re-hashed). */
    static byte[] sign(PrivateKey key, byte[] token) throws Exception {
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        int k = 256;
        byte[] block = new byte[k];
        block[1] = 0x01;
        int fillEnd = k - prefix.length - token.length - 1;
        for (int i = 2; i < fillEnd; i++) block[i] = (byte) 0xff;
        System.arraycopy(prefix, 0, block, fillEnd + 1, prefix.length);
        System.arraycopy(token, 0, block, fillEnd + 1 + prefix.length, token.length);
        Cipher ci = Cipher.getInstance("RSA/ECB/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, key);
        return ci.doFinal(block);
    }

    /** Android's ADB public key format (mincrypt RSAPublicKey, base64) followed by a name. */
    private static byte[] publicKey(RSAPublicKey k, String name) {
        int words = 64;
        BigInteger n = k.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + words * 4 + words * 4 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(words);
        b.putInt(n0inv.intValue());
        putWords(b, n, words);
        putWords(b, rr, words);
        b.putInt(k.getPublicExponent().intValue());
        String s = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " " + name.replaceAll("[^A-Za-z0-9@._-]", "") + "\0";
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    private static void putWords(ByteBuffer b, BigInteger v, int words) {
        BigInteger mask = BigInteger.ONE.shiftLeft(32).subtract(BigInteger.ONE);
        for (int i = 0; i < words; i++) {
            b.putInt(v.and(mask).intValue());
            v = v.shiftRight(32);
        }
    }
}
