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

/** Checks AdbShell, RestartRule and QuietHours off the TV: test/run.sh. */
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

    /** What the stand-in does with a restart: "drop", "silence", or answers with this text. */
    static volatile String reboot = "drop";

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
                        if (cmd.contains("reboot")) { if (reboot.equals("drop")) return; if (reboot.equals("silence")) continue; msg(o, 0x59414b4f, 7, h[1], new byte[0]); if (!reboot.isEmpty()) { msg(o, 0x45545257, 7, h[1], reboot.getBytes()); head(i, d); } msg(o, 0x45534c43, 7, h[1], new byte[0]); continue; }
                        msg(o, 0x59414b4f, 7, h[1], new byte[0]);
                        for (String part : new String[] {"one\r\n", "two\r\n"}) { msg(o, 0x45545257, 7, h[1], part.getBytes()); ok(head(i, d)[0] == 0x59414b4f, "acknowledged"); }
                        msg(o, 0x45534c43, 7, h[1], new byte[0]);
                    }
                }
            } catch (Exception e) { }
        }).start();
        return s.getLocalPort();
    }

    static String sh(String command) throws IOException {
        Process p = new ProcessBuilder("sh", "-c", command).start();
        StringBuilder out = new StringBuilder(); BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream())); String l;
        while ((l = r.readLine()) != null) out.append(l).append('\n');
        return out.toString();
    }

    static String ev(int day, int h, int m, boolean on) {
        Calendar c = new GregorianCalendar(2027, 0, day, h, m);
        return String.format(Locale.US, "    time=\"%tF %<tT\" type=SCREEN_%sINTERACTIVE package=android flags=0x0 \n", c, on ? "" : "NON_");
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
        // A TV that is still on: whatever it answered, or didn't, the app hears that it wasn't restarted, and not too soon.
        for (String r : new String[] {"drop", "silence", "", "Not allowed"}) {
            reboot = r;
            try (AdbShell s = new AdbShell(fake(k, true, seen), k, false)) {
                long t = System.nanoTime(); String why = s.restart(600); t = (System.nanoTime() - t) / 1_000_000;
                ok(why.equals(r.equals("Not allowed") ? r : "no answer to the restart command") && t >= 590 && t < 3000, "restart, " + r + ": " + why + ", " + t);
            }
        }

        // Ten years of nights, idle, at each hour: one restart a month, on its first Tuesday, at that hour.
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
        for (int at = 0; at < 24; at++) {
            Calendar c = new GregorianCalendar(2027, 0, 1, at, 0); String last = ""; int restarts = 0, nights = 0, skipped = 0;
            while (c.get(Calendar.YEAR) < 2037) {
                Calendar next = RestartRule.nextRun(c, at);
                nights++;
                int hour = next.get(Calendar.HOUR_OF_DAY); if (hour != at) skipped++;
                ok(next.after(c) && next.get(Calendar.MINUTE) == 0 && (hour == at || at == 2 && hour == 3), "on the hour: " + next.getTime());
                if (RestartRule.notNow(next, last, at) == null) {
                    restarts++; last = RestartRule.month(next);
                    ok(next.get(Calendar.DAY_OF_MONTH) <= 7 && next.get(Calendar.DAY_OF_WEEK) == Calendar.TUESDAY && hour == at, "first Tuesday");
                }
                c = next;
            }
            ok(restarts == 120, "120 months: " + restarts);
            ok(nights == 3653 && skipped == (at == 2 ? 10 : 0), "every night once at " + at + ": " + nights + ", " + skipped);
        }
        ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 5, 3, 15), "", 3) == null, "3:15");
        for (int[] t : new int[][] {{2, 59}, {3, 16}, {4, 0}, {14, 0}}) ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 5, t[0], t[1]), "", 3) != null, "late");
        ok(RestartRule.notNow(new GregorianCalendar(2027, 0, 12, 3, 0), "2026-12", 3) == null, "second Tuesday");
        ok(RestartRule.time(0).equals("12 AM") && RestartRule.time(3).equals("3 AM") && RestartRule.time(12).equals("12 PM") && RestartRule.time(23).equals("11 PM"), "names");

        // Quiet hours: in use 6 to 11 PM, with the screensaver on for the last quarter of 8 PM.
        QuietHours q = QuietHours.load("");
        ok(q.suggest().isEmpty() && q.percent(3) == -1, "nothing known");
        q.learn("", new GregorianCalendar(2027, 0, 1, 3, 0));
        ok(q.suggest().isEmpty(), "no log");
        for (int d = 1; d <= 40; d++) {
            StringBuilder log = new StringBuilder();
            for (int e = d - 1; e <= d; e++) log.append(ev(e, 18, 0, true)).append(ev(e, 20, 45, false)).append(ev(e, 21, 0, true)).append(ev(e, 23, 0, false));
            q = QuietHours.load(q.save());
            q.learn(log.toString(), new GregorianCalendar(2027, 0, d + 1, 3, 5));
            if (d == 1) { int[] was = q.known.clone(); q.learn(log.toString(), new GregorianCalendar(2027, 0, d + 1, 3, 5)); ok(Arrays.equals(was, q.known), "nothing counted twice"); }
        }
        ok(q.suggest().equals(List.of(3, 4)), "3 and 4 AM: " + q.suggest());
        ok(q.percent(3) == 100 && q.percent(19) == 0 && Math.abs(q.percent(20) - 25) <= 1, "shares: " + q.percent(3) + " " + q.percent(19) + " " + q.percent(20));
        ok(q.known[3] <= 28 * 60, "old habits fade");
        // Someone who watches from midnight to 5 AM.
        QuietHours late = QuietHours.load("junk");
        late.learn(ev(4, 0, 0, true) + ev(4, 5, 0, false) + ev(4, 23, 59, false), new GregorianCalendar(2027, 0, 5, 0, 0));
        ok(!late.suggest().isEmpty() && late.suggest().stream().allMatch(h -> h >= 5), "not while watching: " + late.suggest());

        String w = "  mWakefulness=", T = "MEDIA SESSION SERVICE";
        // Android 11's and Android 14's spelling of every state.
        String[] names = {"NONE", "STOPPED", "PAUSED", "PLAYING", "FAST_FORWARDING", "REWINDING", "BUFFERING", "ERROR", "CONNECTING", "SKIPPING_TO_PREVIOUS", "SKIPPING_TO_NEXT", "SKIPPING_TO_QUEUE_ITEM"};
        for (int i = 0; i < names.length; i++) for (String st : new String[] {"" + i, names[i] + "(" + i + ")"}) {
            boolean idle = i <= 2 || i == 7;
            ok(RestartRule.playing(T + "\nPlaybackState {state=" + st) != idle, st);
            ok(RestartRule.playing(T + "\nPlaybackState {state=1\nPlaybackState {state=" + st + "\nPlaybackState {state=PAUSED(2)") != idle, "among others: " + st);
        }
        ok(!RestartRule.playing(T), "no sessions");
        for (String bad : new String[] {"", "PlaybackState {state=1", T + "\nPlaybackState {state=PLAYING", T + "\nPlaybackState {state=", T + "\nPlaybackState {state=-1", T + "\nPlaybackState {state=UNKNOWN(12)", T + "\nsh: grep: not found"})
            ok(RestartRule.playing(bad), "can't tell: " + bad);
        ok(RestartRule.inUse(w + "Dreaming", T, false) == null, "idle");
        ok(RestartRule.inUse(w + "Asleep\nx", T, false) == null, "asleep");
        ok(RestartRule.inUse(w + "Awake", T, false) != null, "awake");
        ok(RestartRule.inUse(w + "Dreaming", T + "\nPlaybackState {state=3", false) != null, "playing");
        ok(RestartRule.inUse(w + "Dreaming", T, true) != null, "radio");
        ok(RestartRule.inUse("", T, false) != null, "unknown");
        ok(RestartRule.inUse(w + "Dreaming", "error", false) != null, "error");
        // On a device: the real adbd must refuse an unknown key politely, without asking on screen.
        if (a.length > 1) try (AdbShell s = new AdbShell(Integer.parseInt(a[1]), made, false)) { ok(false, "real adbd"); } catch (AdbShell.NotApproved e) { ok(true, ""); }
        if (a.length > 1) {
            String sessions = sh(RestartRule.SESSIONS).trim();
            ok(sessions.startsWith("MEDIA SESSION SERVICE"), "this device's sessions: " + sessions);
            System.out.println("This device is playing: " + RestartRule.playing(sessions) + " (" + sessions.replace("\n", "; ") + ")");
            String log = sh(QuietHours.COMMAND);
            TimeZone.setDefault(TimeZone.getTimeZone(a[2]));
            QuietHours here = QuietHours.load(""); here.learn(log, Calendar.getInstance());
            StringBuilder t = new StringBuilder("This device, idle by hour:");
            for (int h = 0; h < 24; h++) t.append(' ').append(h).append('=').append(here.percent(h));
            System.out.println(t + "\nSuggested: " + here.suggest());
        }
        System.out.println(n + " checks passed");
    }
}
