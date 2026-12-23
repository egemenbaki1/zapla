package com.zapla.tv;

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

import javax.crypto.Cipher;

/**
 * Cihazın kendi ağ ADB'sine (127.0.0.1:5555) bağlanıp tek bir kabuk komutu çalıştıran küçük istemci.
 * Android 12'de uygulamalar başka uygulamaları kapatamıyor; "am kill-all" yalnızca kabuktan çalışıyor.
 * İlk kullanımda TV ekranında "Hata ayıklamaya izin verilsin mi?" sorusu çıkar; kullanıcı bir kez onaylar.
 */
final class AdbLocal {
    static final class NeedsApproval extends Exception {
        NeedsApproval() { super(L.t("TV ekranındaki hata ayıklama iznini onaylayın", "Accept the debugging prompt on the TV")); }
    }

    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int VERSION = 0x01000000, MAXDATA = 4096;

    /** Komutu çalıştırır ve çıktısını döndürür. */
    /** False in the Play build: no connection to the TV's debugging port is ever made. */
    static final boolean ON = BuildConfig.SELF_ADB;

    static String shell(Context c, String command, int port) throws Exception {
        if (!ON) throw new UnsupportedOperationException("noadb");
        KeyPair kp = keys(c);
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            s.setSoTimeout(15000);
            DataInputStream in = new DataInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            send(out, CNXN, VERSION, MAXDATA, "host::\0".getBytes(StandardCharsets.US_ASCII));
            boolean sentKey = false, sentSig = false;
            while (true) {
                Msg m = read(in);
                if (m.cmd == CNXN) break;
                if (m.cmd != AUTH) continue;
                if (!sentSig) {
                    send(out, AUTH, 2, 0, sign(kp.getPrivate(), m.data));   // imzalı jeton: önceden onaylandıysa bağlanır
                    sentSig = true;
                } else if (!sentKey) {
                    send(out, AUTH, 3, 0, publicKey((RSAPublicKey) kp.getPublic()));   // TV'de onay sorusu çıkar
                    sentKey = true;
                    s.setSoTimeout(60000);   // kullanıcının onaylaması için zaman
                } else throw new NeedsApproval();
            }
            send(out, OPEN, 1, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            int remote = 0;
            while (true) {
                Msg m;
                try { m = read(in); } catch (Exception e) { break; }
                if (m.cmd == OKAY) { remote = m.arg0; continue; }
                if (m.cmd == WRTE) { result.write(m.data); send(out, OKAY, 1, m.arg0, new byte[0]); continue; }
                if (m.cmd == CLSE) { if (remote != 0) send(out, CLSE, 1, remote, new byte[0]); break; }
            }
            return result.toString("UTF-8");
        } catch (java.net.SocketTimeoutException e) {
            throw new NeedsApproval();
        }
    }

    // ------------------------------------------------------------------ protokol
    private static final class Msg { int cmd, arg0, arg1; byte[] data; }

    private static void send(OutputStream out, int cmd, int a0, int a1, byte[] data) throws Exception {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(sum).putInt(~cmd);
        out.write(h.array());
        out.write(data);
        out.flush();
    }

    private static Msg read(DataInputStream in) throws Exception {
        byte[] hb = new byte[24];
        in.readFully(hb);
        ByteBuffer h = ByteBuffer.wrap(hb).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = h.getInt(); m.arg0 = h.getInt(); m.arg1 = h.getInt();
        int len = h.getInt();
        m.data = new byte[len];
        in.readFully(m.data);
        return m;
    }

    // ------------------------------------------------------------------ anahtar
    private static KeyPair keys(Context c) throws Exception {
        File priv = new File(c.getFilesDir(), "adbkey"), pub = new File(c.getFilesDir(), "adbkey.pub");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (priv.exists() && pub.exists()) {
            PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(readAll(priv)));
            RSAPublicKey pubk = (RSAPublicKey) kf.generatePublic(new java.security.spec.X509EncodedKeySpec(readAll(pub)));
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
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    /** ADB imzası: PKCS#1 v1.5, SHA-1 DigestInfo öneki + 20 baytlık jeton (jeton yeniden özetlenmez). */
    private static byte[] sign(PrivateKey key, byte[] token) throws Exception {
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        byte[] block = new byte[256];
        block[0] = 0x00;
        block[1] = 0x01;
        int fillEnd = 256 - prefix.length - token.length - 1;
        for (int i = 2; i < fillEnd; i++) block[i] = (byte) 0xff;
        block[fillEnd] = 0x00;
        System.arraycopy(prefix, 0, block, fillEnd + 1, prefix.length);
        System.arraycopy(token, 0, block, fillEnd + 1 + prefix.length, token.length);
        Cipher ci = Cipher.getInstance("RSA/ECB/NoPadding");
        ci.init(Cipher.ENCRYPT_MODE, key);
        return ci.doFinal(block);
    }

    /** Android'in ADB açık anahtar biçimi (RSAPublicKey yapısı, base64) + ad. */
    private static byte[] publicKey(RSAPublicKey k) {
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
        String s = Base64.encodeToString(b.array(), Base64.NO_WRAP) + " zapla@tv\0";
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
