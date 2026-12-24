package io.github.aazad01.tvtasks;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;
import javax.crypto.Cipher;

/** Checks AdbShell and RestartRule off the TV: test/run.sh. */
public class Check {
    static int n;
    static synchronized void ok(boolean b, String what) { n++; if (!b) throw new AssertionError(what); }

    static void msg(OutputStream o, int c, int a0, int a1, byte[] d) throws IOException {
        o.write(ByteBuffer.allocate(24 + d.length).order(ByteOrder.LITTLE_ENDIAN).putInt(c).putInt(a0).putInt(a1).putInt(d.length).putInt(0).putInt(~c).put(d).array());
    }
    static int[] head(DataInputStream i, byte[][] data) throws IOException {
        byte[] h = new byte[24]; i.readFully(h); IntBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        data[0] = new byte[b.get(3)]; i.readFully(data[0]); return new int[] {b.get(0), b.get(1), b.get(2)};
    }

    /** A stand-in for the TV's adbd. knows: accepts the signature; otherwise accepts only the public key. */
    static int fake(KeyPair k, boolean knows, List<String> seen) throws Exception {
        ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        new Thread(() -> {
            try (Socket c = s.accept()) {
                DataInputStream i = new DataInputStream(c.getInputStream()); OutputStream o = c.getOutputStream(); byte[][] d = new byte[1][];
                head(i, d); byte[] token = new byte[20]; new Random(1).nextBytes(token);
                msg(o, 0x48545541, 1, 0, token);
                while (true) {
                    int[] h = head(i, d);
                    if (h[0] == 0x48545541 && h[1] == 2) {
                        Cipher v = Cipher.getInstance("RSA/ECB/PKCS1Padding"); v.init(Cipher.DECRYPT_MODE, k.getPublic());
                        byte[] p = v.doFinal(d[0]); boolean good = p.length == 35 && Arrays.equals(Arrays.copyOfRange(p, 15, 35), token);
                        seen.add(good ? "signature" : "BAD signature");
                        if (knows && good) msg(o, 0x4e584e43, 0x01000001, 4096, "device::".getBytes()); else msg(o, 0x48545541, 1, 0, token);
                    } else if (h[0] == 0x48545541) { seen.add("public key"); msg(o, 0x4e584e43, 0x01000001, 4096, "device::".getBytes());
                    } else if (h[0] == 0x4e45504f) {
                        String cmd = new String(d[0]).trim(); seen.add(cmd);
                        if (cmd.contains("reboot")) return;
                        msg(o, 0x59414b4f, 7, h[1], new byte[0]);
                        for (String part : new String[] {"one\r\n", "two\r\n"}) { msg(o, 0x45545257, 7, h[1], part.getBytes()); ok(head(i, d)[0] == 0x59414b4f, "acknowledged"); }
                        msg(o, 0x45534c43, 7, h[1], new byte[0]);
                    }
                }
            } catch (Exception e) { }
        }).start();
        return s.getLocalPort();
    }

    public static void main(String[] a) throws Exception {
        String pem = new String(Files.readAllBytes(Paths.get(a[0]))).replaceAll("-----[A-Z ]+-----|\\s", "");
        KeyPair k = AdbShell.loadKey(Base64.getDecoder().decode(pem));
        String adb = new String(Files.readAllBytes(Paths.get(a[0] + ".pub"))).split(" ")[0];
        ok(AdbShell.publicKey((RSAPublicKey) k.getPublic()).equals(adb.trim()), "same public key as adb's");
        Signature v = Signature.getInstance("SHA1withRSA"); v.initVerify(k.getPublic()); v.update("x".getBytes());
        ok(v.verify(AdbShell.sign(k, MessageDigest.getInstance("SHA-1").digest("x".getBytes()))), "signature");

        KeyPair made = AdbShell.loadKey(AdbShell.newKey());
        v.initVerify(made.getPublic()); v.update("x".getBytes());
        ok(v.verify(AdbShell.sign(made, MessageDigest.getInstance("SHA-1").digest("x".getBytes()))), "a key made here");

        List<String> seen = new Vector<>();
        try (AdbShell s = new AdbShell(fake(k, true, seen), k, false)) { ok(s.run("a").equals("one\ntwo"), "reply"); ok(s.run("b").equals("one\ntwo"), "second reply"); }
        ok(seen.equals(List.of("signature", "shell:a", "shell:b")), "known: " + seen);
        seen.clear();
        try (AdbShell s = new AdbShell(fake(k, false, seen), k, false)) { ok(false, "should refuse"); } catch (AdbShell.NotApproved e) { ok(true, ""); }
        ok(seen.equals(List.of("signature")), "at night it never asks: " + seen);
        seen.clear();
        try (AdbShell s = new AdbShell(fake(k, false, seen), k, true)) { ok(s.run("a").equals("one\ntwo"), "asked"); }
        ok(seen.get(1).equals("public key"), "asks on screen");
        try (AdbShell s = new AdbShell(fake(k, true, seen), k, false)) { s.run("svc power reboot"); ok(false, "dropped"); } catch (IOException e) { ok(true, ""); }

        // Ten years of nights, idle: one restart a month, on its first Tuesday at 2 AM.
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        Calendar c = new GregorianCalendar(2027, 0, 1, 0, 0); String last = ""; int restarts = 0, nights = 0, skipped = 0;
        while (c.get(Calendar.YEAR) < 2037) {
            Calendar next = RestartRule.nextRun(c); nights++;
            int hour = next.get(Calendar.HOUR_OF_DAY); if (hour == 3) skipped++;
            ok(next.after(c) && next.get(Calendar.MINUTE) == 0 && (hour == 2 || hour == 3), "2 AM: " + next.getTime());
            if (RestartRule.notNow(next, last) == null) {
                restarts++; last = RestartRule.month(next);
                ok(next.get(Calendar.DAY_OF_MONTH) <= 7 && next.get(Calendar.DAY_OF_WEEK) == Calendar.TUESDAY && next.get(Calendar.HOUR_OF_DAY) == 2, "first Tuesday");
            }
            c = next;
        }
        ok(restarts == 120, "120 months: " + restarts);
        ok(nights == 3654 && skipped == 10, "every night once, 3 AM only when the clocks change: " + nights + ", " + skipped);
        ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 5, 2, 44), "") == null, "2:44");
        for (int[] t : new int[][] {{1, 59}, {2, 45}, {3, 0}, {14, 0}}) ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 5, t[0], t[1]), "") != null, "late");
        // Missed the first Tuesday: the second one does it.
        ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 12, 2, 0), "2026-12") == null, "second Tuesday");

        String w = "  mWakefulness=";
        ok(RestartRule.inUse(w + "Dreaming", "0", false) == null, "idle");
        ok(RestartRule.inUse(w + "Asleep\nx", "0", false) == null, "asleep");
        ok(RestartRule.inUse(w + "Awake", "0", false) != null, "awake");
        ok(RestartRule.inUse(w + "Dreaming", "1", false) != null, "playing");
        ok(RestartRule.inUse(w + "Dreaming", "0", true) != null, "radio");
        ok(RestartRule.inUse("", "0", false) != null, "unknown");
        ok(RestartRule.inUse(w + "Dreaming", "error", false) != null, "error");
        // On a device: the real adbd must refuse an unknown key politely, without asking on screen.
        if (a.length > 1) try (AdbShell s = new AdbShell(Integer.parseInt(a[1]), made, false)) { ok(false, "real adbd"); } catch (AdbShell.NotApproved e) { ok(true, ""); }
        System.out.println(n + " checks passed");
    }
}
