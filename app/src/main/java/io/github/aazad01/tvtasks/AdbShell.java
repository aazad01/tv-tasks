package io.github.aazad01.tvtasks;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import javax.crypto.Cipher;

/**
 * A minimal ADB client for the device it runs on: signs in with one RSA key and runs shell commands. Plain Java, so it
 * can be tested off the TV. It only connects to 127.0.0.1.
 */
final class AdbShell implements Closeable {
    /** The TV has not approved this app's key. */
    static final class NotApproved extends IOException {
        NotApproved() { super("The TV hasn't allowed this app yet"); }
    }

    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
        WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final int TOKEN = 1, SIGNATURE = 2, PUBLIC_KEY = 3;
    private static final int VERSION = 0x01000000, MAX_DATA = 4096, MAX_REPLY = 1 << 20;
    /** ASN.1 prefix of a SHA-1 DigestInfo: ADB signs its 20-byte token as if it were a SHA-1 hash. */
    private static final byte[] SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private static final class Message {
        int command, arg0, arg1;
        byte[] data;
    }

    private final Socket socket = new Socket();
    private final DataInputStream in;
    private final OutputStream out;
    private int lastId;

    /**
     * @param ask true shows the TV's "Allow USB debugging?" question if needed and waits a minute for the answer;
     *            false fails with {@link NotApproved}, so nothing pops up at night.
     */
    AdbShell(int port, KeyPair key, boolean ask) throws IOException, GeneralSecurityException {
        try {
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), port), 3000);
            socket.setSoTimeout(8000);
            in = new DataInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            send(CNXN, VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));
            boolean signed = false, asked = false;
            while (true) {
                Message m = read();
                if (m.command == CNXN) break;
                if (m.command != AUTH || m.arg0 != TOKEN) throw new IOException("Unexpected reply while signing in");
                if (!signed) {
                    signed = true;
                    send(AUTH, SIGNATURE, 0, sign(key, m.data));
                } else if (ask && !asked) {
                    asked = true;
                    socket.setSoTimeout(60000);
                    send(AUTH, PUBLIC_KEY, 0, (publicKey((RSAPublicKey) key.getPublic()) + " tv-tasks\0").getBytes(StandardCharsets.UTF_8));
                } else {
                    throw new NotApproved();
                }
            }
            socket.setSoTimeout(8000);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            close();
            throw e;
        }
    }

    /** Runs a command and returns what it printed, trimmed. */
    String run(String command) throws IOException {
        int id = ++lastId;
        send(OPEN, id, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        while (true) {
            Message m = read();
            if (m.arg1 != id) continue;   // the tail of an earlier command
            if (m.command == WRTE) {
                if (reply.size() + m.data.length > MAX_REPLY) throw new IOException("Reply too long");
                reply.write(m.data, 0, m.data.length);
                send(OKAY, id, m.arg0, new byte[0]);
            } else if (m.command == CLSE) {
                if (m.arg0 != 0) send(CLSE, id, m.arg0, new byte[0]);
                return new String(reply.toByteArray(), StandardCharsets.UTF_8).replace("\r", "").trim();
            }
        }
    }

    /**
     * Restarts the device. It only returns if the device is still on after this long, with the reason: normally this app
     * ends with everything else.
     */
    String restart(int waitMillis) throws InterruptedException {
        long end = System.nanoTime() + waitMillis * 1_000_000L;
        String said = "";
        try {
            socket.setSoTimeout(waitMillis);
            said = run("svc power reboot");
        } catch (IOException e) {
            // The connection drops as the device goes down. If there was no answer at all, it is still on below.
        }
        long left = (end - System.nanoTime()) / 1_000_000;
        if (left > 0) Thread.sleep(left);
        return said.isEmpty() ? "no answer to the restart command" : said;
    }

    @Override
    public void close() {
        try { socket.close(); } catch (IOException ignored) { }
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        out.write(ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~command).put(data).array());
        out.flush();
    }

    private Message read() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        Message m = new Message();
        m.command = b.getInt();
        m.arg0 = b.getInt();
        m.arg1 = b.getInt();
        int length = b.getInt();
        b.getInt();
        if (b.getInt() != ~m.command || length < 0 || length > MAX_REPLY) throw new IOException("Not an ADB reply");
        m.data = new byte[length];
        in.readFully(m.data);
        return m;
    }

    /** A new private key, to save. */
    static byte[] newKey() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4));
        return g.generateKeyPair().getPrivate().getEncoded();
    }

    /**
     * A key saved by {@link #newKey}. Android gives back a plain RSAPrivateKey, without the public exponent (a desktop
     * JDK gives an RSAPrivateCrtKey), so the exponent is the one newKey used.
     */
    static KeyPair loadKey(byte[] saved) throws GeneralSecurityException {
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        RSAPrivateKey p = (RSAPrivateKey) rsa.generatePrivate(new PKCS8EncodedKeySpec(saved));
        return new KeyPair(rsa.generatePublic(new RSAPublicKeySpec(p.getModulus(), RSAKeyGenParameterSpec.F4)), p);
    }

    static byte[] sign(KeyPair key, byte[] token) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key.getPrivate());
        c.update(SHA1);
        return c.doFinal(token);
    }

    /** A 2048-bit public key in ADB's own format (libcrypto_utils' RSAPublicKey struct), in Base64. */
    static String publicKey(RSAPublicKey key) {
        BigInteger n = key.getModulus(), word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(word.subtract(n.modInverse(word)).intValue());
        b.put(littleEndian(n));
        b.put(littleEndian(BigInteger.ONE.shiftLeft(4096).mod(n)));
        b.putInt(key.getPublicExponent().intValue());
        return Base64.getEncoder().encodeToString(b.array());
    }

    private static byte[] littleEndian(BigInteger v) {
        byte[] big = v.toByteArray(), out = new byte[256];
        for (int i = 0; i < out.length && i < big.length; i++) out[i] = big[big.length - 1 - i];
        return out;
    }
}
