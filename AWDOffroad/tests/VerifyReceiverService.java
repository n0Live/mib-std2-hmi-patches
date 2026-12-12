package hmi.awd;

import java.io.*;
import java.util.Vector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import hmi.patches.log.PatchLogger;

/** Host lifecycle tests use fake remote processes; no vehicle or MMIO required. */
public final class VerifyReceiverService {
    private static int assertions;

    private static void require(boolean test, String message) {
        assertions++;
        if (!test) throw new AssertionError(message);
    }

    static final class FakeProcess extends Process {
        final ByteArrayOutputStream input = new ByteArrayOutputStream();
        final InputStream out;
        final InputStream err;
        final int code;
        volatile int runningPolls;
        volatile boolean destroyed;
        boolean refuseCancellation;
        final CountDownLatch cancelled = new CountDownLatch(1);
        FakeProcess(int code, int polls, byte[] output) {
            this.code = code;
            runningPolls = polls;
            out = new ByteArrayInputStream(output);
            err = new ByteArrayInputStream(output);
        }
        public OutputStream getOutputStream() { return input; }
        public InputStream getInputStream() { return out; }
        public InputStream getErrorStream() { return err; }
        public int waitFor() { return code; }
        public int exitValue() {
            if (runningPolls-- > 0) throw new IllegalThreadStateException();
            return code;
        }
        public void destroy() {
            destroyed = true;
            if (!refuseCancellation) runningPolls = 0;
            cancelled.countDown();
        }
    }

    static final class FakeHost implements ReceiverService.Host {
        final File root;
        final File memory;
        final Vector commands = new Vector();
        FakeProcess last;
        boolean badResource, missingPass, stalePass, markerDuringTest;
        boolean stopDuringTest, noisy, lateJ5;
        int failCommand = -1;
        int hangs = -1;
        int receiverExit = 0;
        int receiverPolls = 3;
        String processListing = "";
        int sleeps;
        FakeProcess timedOutLauncher;
        boolean refuseCancellation, markerAfterTimeout, publishing;
        int snapshots;
        FakeHost(File parent, String name) {
            root = new File(parent, name);
            memory = new File(root, "j5");
            require(memory.mkdirs(), "create fixture directory");
        }
        public InputStream resource() {
            if (badResource) return new ByteArrayInputStream(new byte[] {0, 1});
            return ReceiverService.class.getResourceAsStream("/hmi/awd/native/awd-receiver");
        }
        public Process exec(String[] command) throws IOException {
            if (command[0].equals("/bin/pidin")) {
                require("-F".equals(command[5]) && "%a|%n".equals(command[6]), "bounded identity query");
                return new FakeProcess(0, 0, processListing.getBytes("UTF-8"));
            }
            commands.addElement(command);
            int index = commands.size();
            require(command.length == 8 && command[0].equals("/bin/on") && command[2].equals("/net/J5")
                    && command[4].equals("5"), "remote command and priority");
            if (command[6].equals("--self-test")) {
                File pass = new File(root, "awd-jar-check-selftest.txt");
                if (stalePass) require(!pass.exists(), "stale PASS was cleared");
                if (!missingPass) DiagnosticFiles.write(pass,
                    "PASS ABI clock files JSON CRC; no device mappings\n".getBytes("UTF-8"), false);
                if (markerDuringTest) DiagnosticFiles.write(new File(root, "awd-pid"), new byte[] {1}, false);
                if (stopDuringTest) DiagnosticFiles.write(new File(root, "awd-stop"), new byte[] {1}, false);
            }
            boolean receiver = command[6].equals("--run") || command[6].equals("--run-debug");
            int code = index == failCommand ? 7 : receiver ? receiverExit : 0;
            byte[] output = noisy ? new byte[100000] : "diagnostic output\n".getBytes("UTF-8");
            last = new FakeProcess(code, index == hangs ? 10000 : receiver ? receiverPolls : 0, output);
            if (index == hangs) {
                timedOutLauncher = last;
                last.refuseCancellation = refuseCancellation;
            }
            return last;
        }
        public void sleep(int milliseconds) throws InterruptedException {
            sleeps++;
            if (lateJ5) { memory.mkdir(); lateJ5 = false; }
            if (milliseconds >= 5000 && timedOutLauncher != null) {
                require(timedOutLauncher.cancelled.await(2, TimeUnit.SECONDS), "timed-out launcher cancellation ran");
                if (markerAfterTimeout) {
                    try {
                        DiagnosticFiles.write(new File(root,"awd-pid"),
                                "42\nawd-receiver-v1\n".getBytes("UTF-8"),false);
                    } catch (IOException error) { throw new AssertionError(error); }
                    markerAfterTimeout = false;
                }
            }
            if (publishing && milliseconds == 1000) {
                try {
                    String sample = "{\"schema\":1,\"started_monotonic_ms\":1000,\"pid\":42,\"running\":true,"
                            + "\"sequence\":" + ++snapshots + ",\"published_monotonic_ms\":" + (1000+snapshots*100) + "}";
                    DiagnosticFiles.write(new File(root,"awd-state-0.json"),sample.getBytes("UTF-8"),false);
                } catch (IOException error) { throw new AssertionError(error); }
            }
            Thread.yield();
        }
        void run() { new ReceiverService(this, root, memory, 0).run(); }
        String status() throws IOException {
            return new String(DiagnosticFiles.read(new File(root, "awd-jar-status.txt"), 4096), "UTF-8");
        }
        void phase(String phase) throws IOException { require(status().indexOf("phase=" + phase + "\n") >= 0, status()); }
    }

    public static void main(String[] args) throws Exception {
        boolean debug = PatchLogger.isDebug();
        File parent = new File(args[0], debug ? "lifecycle-debug" : "lifecycle-info");
        require(parent.mkdir(), "fixture parent");
        if (!debug) {
            FakeHost release = new FakeHost(parent, "release");
            release.noisy = true;
            release.failCommand = 1;
            new ReceiverService(release, release.root, release.memory, 0, 0, null).run();
            require(release.commands.size() == 3, "retry chmod and start the release receiver");
            String[] command = (String[]) release.commands.lastElement();
            require("--run".equals(command[6]), "release uses the quiet mode");
            require(release.root.list().length == 1, "release startup writes no diagnostic files");
            return;
        }
        FakeHost good = new FakeHost(parent, "good");
        good.noisy = true;
        good.run();
        good.phase("exited");
        require(good.commands.size() == 3, "chmod, self-test, run exactly once");
        String[] run = (String[])good.commands.elementAt(2);
        String receiverName="awd-receiver-"+DiagnosticFiles.SHA256.substring(0,16);
        require(run[5].equals("/dev/shmem/"+receiverName) && run[6].equals("--run-debug")
                && run[7].equals("/net/imx6/dev/shmem/awd"), "receiver executable and output prefix");
        require(new File(good.memory,receiverName).length()==DiagnosticFiles.BINARY_SIZE,"extraction path");
        Thread.sleep(100);
        for (int i = 0; i < 2; i++) require(new File(good.root, "awd-jar-log-" + i + ".txt").length()
                <= DiagnosticFiles.LOG_LIMIT, "bounded output capture");
        require(!good.last.destroyed, "never force-kill live receiver");
        good.run();
        require(good.commands.size() == 6, "verified executable reused after normal exit");

        FakeHost external = new FakeHost(parent, "external");
        DiagnosticFiles.write(new File(external.root, "awd-pid"), "1234\n".getBytes("UTF-8"), false);
        external.run();
        external.phase("external_unverified");
        require(external.commands.isEmpty() && new File(external.root, "awd-pid").exists(), "external marker preserved");
        FakeHost stop = new FakeHost(parent, "stop");
        DiagnosticFiles.write(new File(stop.root, "awd-stop"), new byte[] {1}, false);
        stop.run(); stop.phase("stop_requested");
        require(stop.commands.isEmpty() && new File(stop.root, "awd-stop").exists(), "stop request preserved");

        FakeHost resource = new FakeHost(parent, "bad-resource");
        resource.badResource = true;
        resource.run(); resource.phase("failed");
        require(resource.commands.isEmpty() && resource.memory.list().length == 0, "corrupt resource never executed");
        FakeHost existing = new FakeHost(parent, "bad-existing");
        File corrupt = new File(existing.memory,receiverName);
        DiagnosticFiles.write(corrupt, new byte[0], false);
        existing.run(); existing.phase("exited");
        require(existing.commands.size() == 3 && corrupt.length() == 0, "interrupted binary preserved and recovered");
        String fallback = ((String[])existing.commands.lastElement())[5];
        require(fallback.startsWith("/dev/shmem/" + receiverName + "-") && fallback.endsWith(".elf"),
                "alternate verified executable used");
        existing.run();
        require(fallback.equals(((String[])existing.commands.lastElement())[5]), "alternate executable reused");
        for (int failed = 1; failed <= 2; failed++) {
            FakeHost host = new FakeHost(parent, "failed-" + failed);
            host.failCommand = failed;
            host.run(); host.phase("failed");
            require(host.commands.size() == failed, "command failure prevents receiver launch");
        }
        FakeHost timeout = new FakeHost(parent, "timeout");
        timeout.hangs = 2;
        timeout.run(); timeout.phase("failed");
        require(timeout.last.cancelled.await(2, TimeUnit.SECONDS), "self-test cancellation ran");
        require(timeout.last.destroyed && timeout.commands.size() == 2, "self-test timeout prevents run");
        FakeHost missing = new FakeHost(parent, "missing-pass");
        DiagnosticFiles.write(new File(missing.root, "awd-jar-check-selftest.txt"),
            "PASS ABI clock files JSON CRC; no device mappings\n".getBytes("UTF-8"), false);
        missing.stalePass = missing.missingPass = true;
        missing.run(); missing.phase("failed");
        require(missing.commands.size() == 2, "stale PASS never authorizes launch");
        FakeHost race = new FakeHost(parent, "marker-race");
        race.markerDuringTest = true;
        race.run(); race.phase("external_unverified");
        require(race.commands.size() == 2, "duplicate appearing during self-test prevents launch");
        FakeHost stopRace = new FakeHost(parent, "stop-race");
        stopRace.stopDuringTest = true;
        stopRace.run(); stopRace.phase("stop_requested");
        require(stopRace.commands.size() == 2, "stop appearing during self-test prevents launch");
        FakeHost absent = new FakeHost(parent, "absent-j5");
        require(absent.memory.delete(), "remove fixture J5");
        absent.run(); absent.phase("failed");
        require(absent.commands.isEmpty() && absent.sleeps == 61, "bounded wait for J5");
        FakeHost late = new FakeHost(parent, "late-j5");
        require(late.memory.delete(), "remove late fixture J5");
        late.lateJ5 = true;
        late.run(); late.phase("exited");
        FakeHost nativeFail = new FakeHost(parent, "native-profile-failure");
        nativeFail.receiverExit = 22;
        nativeFail.run(); nativeFail.phase("failed");
        require(nativeFail.status().indexOf("exit 22") >= 0 && nativeFail.commands.size() == 3, "native failure recorded without retries");
        FakeHost recovered = new FakeHost(parent, "abandoned-local-pid");
        File proc = new File(recovered.root, "proc");
        require(proc.mkdir() && new File(proc,"1").mkdir() && new File(proc,"42").mkdir(),"readable J5 process table");
        File marker = new File(recovered.root,"awd-pid");
        DiagnosticFiles.write(marker, "9999\nawd-receiver-v1\n".getBytes("UTF-8"),false);
        new ReceiverService(recovered,recovered.root,recovered.memory,0,1,proc).run();
        recovered.phase("exited");
        require(!marker.exists() && recovered.commands.size()==3,"verified dead receiver recovered");
        DiagnosticFiles.write(marker, "42\nawd-receiver-v1\n".getBytes("UTF-8"),false);
        new ReceiverService(recovered,recovered.root,recovered.memory,0,1,proc).run();
        require(marker.exists() && recovered.commands.size()==3,"live J5 PID preserved");
        recovered.processListing = "pid|name\n42@J5|/bin/another-service\n";
        new ReceiverService(recovered,recovered.root,recovered.memory,0,1,proc).run();
        require(!marker.exists() && recovered.commands.size()==6,"reused PID did not block startup");
        require(!ReceiverService.differentExecutable("42","42@J5|/dev/shmem/awd-receiver-old\n"),
                "known receiver executable preserved");
        FakeHost stalled = new FakeHost(parent,"stalled");
        stalled.receiverPolls = 10;
        stalled.receiverExit = 142;
        stalled.run();
        stalled.phase("failed");
        Thread.sleep(100);
        File log = new File(stalled.root, "awd-jar-log-0.txt");
        require(new String(DiagnosticFiles.read(log, 32768), "UTF-8").indexOf("heartbeat_stalled") >= 0,
                "launcher alive but stalled heartbeat diagnosed");
        require(!stalled.last.destroyed, "supervisor does not kill based on PID");
        FakeHost stuck = new FakeHost(parent,"stuck-launcher");
        stuck.hangs = 3;
        new ReceiverService(stuck,stuck.root,stuck.memory,0,2,null).run();
        stuck.phase("exited");
        require(stuck.timedOutLauncher.destroyed && stuck.commands.size()==6, "stuck launcher cancelled and retried");

        FakeHost unreaped = new FakeHost(parent,"unreaped-launcher");
        unreaped.hangs = 3;
        unreaped.refuseCancellation = true;
        new ReceiverService(unreaped,unreaped.root,unreaped.memory,0,3,null).run();
        unreaped.phase("launcher_unreaped");
        require(unreaped.timedOutLauncher.destroyed && unreaped.commands.size()==3, "only one unreturned launcher allowed");

        FakeHost lateOwner = new FakeHost(parent,"late-owner");
        lateOwner.hangs = 3;
        lateOwner.markerAfterTimeout = true;
        new ReceiverService(lateOwner,lateOwner.root,lateOwner.memory,0,2,null).run();
        lateOwner.phase("external_unverified");
        require(lateOwner.commands.size()==3 && new File(lateOwner.root,"awd-pid").exists(),
                "late remote child prevents another launch");

        FakeHost healthy = new FakeHost(parent,"healthy-launcher");
        healthy.receiverPolls = 45;
        healthy.publishing = true;
        healthy.run();
        healthy.phase("exited");
        require(!healthy.last.destroyed && healthy.snapshots==45, "advancing receiver survives the launch timeout");
        FakeHost retry = new FakeHost(parent, "transient-startup");
        retry.failCommand=1;
        new ReceiverService(retry,retry.root,retry.memory,0,2,null).run();
        retry.phase("exited");
        require(retry.commands.size()==4,"transient failed launch retried");

        System.setProperty("hmi.awd.enabled", "false");
        AwdOffroad.bootstrap();
        AwdOffroad.bootstrap();
        require(!hasWorker(), "disabled bootstrap does not spawn worker");
        System.out.println("AWDOffroad lifecycle assertions: " + assertions);
    }

    private static boolean hasWorker() {
        Thread[] threads = new Thread[Thread.activeCount() + 10];
        int count = Thread.enumerate(threads);
        for (int i = 0; i < count; i++) if ("AWD-receiver".equals(threads[i].getName())) return true;
        return false;
    }
}
