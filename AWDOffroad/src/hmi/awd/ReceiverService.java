package hmi.awd;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import hmi.patches.log.PatchLogger;

/** Supervises background startup across HMI and J5 restarts. */
final class ReceiverService implements Runnable {
    private static final int HEARTBEAT_WARNING_POLLS = 7;
    private static final int LAUNCH_TIMEOUT_POLLS = 30;
    interface Host {
        Process exec(String[] command) throws IOException;
        void sleep(int milliseconds) throws InterruptedException;
        InputStream resource();
    }

    private final Host host;
    private final DiagnosticFiles files;
    private final File j5Memory;
    private final int delay;
    private String phase = "waiting";
    private String executable = "";
    private int sequence;
    private final int tries;
    private final File proc;
    private final SnapshotSlots slots;
    private AwdTelemetry.Snapshot external;
    private Process cancellingLauncher;

    ReceiverService() {
        this(new Host() {
            public Process exec(String[] command) throws IOException {
                return Runtime.getRuntime().exec(command);
            }
            public void sleep(int milliseconds) throws InterruptedException { Thread.sleep(milliseconds); }
            public InputStream resource() {
                return ReceiverService.class.getResourceAsStream("/hmi/awd/native/awd-receiver");
            }
        }, new File("/tmp"), new File("/net/J5/dev/shmem"), 5000, 0, new File("/net/J5/proc"));
    }

    ReceiverService(Host host, File temporary, File memory, int delay) {
        this(host, temporary, memory, delay, 1, null);
    }

    ReceiverService(Host host, File temporary, File memory, int delay, int tries, File proc) {
        this.host = host;
        files = new DiagnosticFiles(temporary);
        slots = new SnapshotSlots(temporary);
        j5Memory = memory;
        this.delay = delay;
        this.tries = tries;
        this.proc = proc;
    }

    private void status(String value, String detail) {
        if (!phase.equals(value)) files.log(value + ": " + detail);
        phase = value;
        try { files.status(value, detail, ++sequence, executable); }
        catch (IOException unavailable) { /* A diagnostic write must not stop the receiver. */ }
    }

    private boolean occupied() throws IOException {
        if (stopped()) return true;
        File marker = files.file("pid");
        if (marker.exists()) {
            String contents = new String(DiagnosticFiles.read(marker, 80), "UTF-8");
            int end = contents.indexOf('\n');
            String pid = end > 0 ? contents.substring(0, end) : "";
            if (numeric(pid) && contents.equals(pid+"\nawd-receiver-v1\n") && abandoned(pid)) {
                try { host.sleep(1500); }
                catch (InterruptedException e) { throw new IOException("PID recheck interrupted"); }
                if (!marker.exists()) return stopped();
                if (abandoned(pid) && contents.equals(new String(DiagnosticFiles.read(marker,80),"UTF-8"))) {
                    if (!marker.delete()) throw new IOException("Cannot clear abandoned receiver marker");
                    files.log("Recovered stale receiver PID " + pid);
                    return stopped();
                }
            }
            status("external_unverified", "Existing receiver marker; checking again after startup delay");
            return true;
        }
        return false;
    }

    private boolean stopped() {
        if (!files.file("stop").exists()) return false;
        status("stop_requested", "Existing /tmp/awd-stop preserved; startup skipped");
        return true;
    }

    private static boolean numeric(String value) {
        if (value.length()==0 || value.length()>10) return false;
        for (int i=0; i<value.length(); i++) if (value.charAt(i)<'0' || value.charAt(i)>'9') return false;
        return true;
    }

    private boolean abandoned(String pid) throws IOException {
        AwdTelemetry.Snapshot current = slots.read();
        if (current != null && current.running && String.valueOf(current.pid).equals(pid)
                && (external == null || !current.sameInstance(external) || current.sequence > external.sequence)) {
            external = current;
            return false;
        }
        String[] processes = proc == null ? null : proc.list();
        if (processes == null) return false;
        int count = 0;
        for (int i=0; i<processes.length; i++) {
            if (pid.equals(processes[i])) return unrelatedProcess(pid);
            if (numeric(processes[i])) count++;
        }
        return count >= 2;
    }

    private boolean unrelatedProcess(final String pid) throws IOException {
        // pidin is on i.MX6. The remote node need not install the utility.
        Process query = host.exec(new String[] {"/bin/pidin", "-n", "/net/J5", "-p", pid, "-F", "%a|%n"});
        drain(query.getErrorStream(), "pidin");
        query.getOutputStream().close();
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final InputStream in = query.getInputStream();
        Thread reader = new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] data = new byte[256];
                    int n;
                    while ((n = in.read(data)) > 0) {
                        if (output.size()+n <= 1024) output.write(data, 0, n);
                    }
                } catch (IOException unavailable) {
                    output.reset();
                } finally {
                    try { in.close(); } catch (IOException ignored) { }
                }
            }
        }, "AWD process identity");
        reader.setDaemon(true);
        reader.setPriority(Thread.MIN_PRIORITY);
        reader.start();
        try {
            for (int i=0; i<20; i++) {
                Integer code = exit(query);
                if (code != null) {
                    reader.join(100);
                    return code.intValue() == 0 && !reader.isAlive()
                            && differentExecutable(pid, output.toString("UTF-8"));
                }
                host.sleep(100);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (exit(query) == null) query.destroy();
        }
        return false;
    }

    static boolean differentExecutable(String pid, String listing) {
        int start = 0;
        while (start < listing.length()) {
            int next = listing.indexOf('\n', start);
            if (next < 0) next = listing.length();
            String row = listing.substring(start, next);
            int split = row.indexOf('|');
            if (split > 0) {
                String reported = row.substring(0, split).trim();
                int node = reported.indexOf('@');
                if (node >= 0) reported = reported.substring(0, node);
                if (pid.equals(reported)) {
                    String name = row.substring(split+1).trim();
                    return name.startsWith("/") && name.indexOf("/awd-receiver") < 0;
                }
            }
            start = next + 1;
        }
        return false;
    }

    static String[] on(String command, String arg1, String arg2) {
        return new String[] {"/bin/on", "-f", "/net/J5", "-p", "5", command, arg1, arg2};
    }

    private Process start(String[] command) throws IOException {
        Process process = host.exec(command);
        // Runtime.exec pipes must always be drained, including failed remote launches.
        drain(process.getInputStream(), "stdout");
        drain(process.getErrorStream(), "stderr");
        process.getOutputStream().close();
        return process;
    }

    private void drain(final InputStream stream, final String label) {
        Thread thread = new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] block = new byte[512];
                    int n;
                    while ((n = stream.read(block)) >= 0) {
                        if (n > 0 && PatchLogger.isDebug())
                            files.log(label + ": " + new String(block, 0, n, "UTF-8"));
                    }
                } catch (Throwable error) {
                    files.log(label + " pipe ended: " + error);
                } finally {
                    try { stream.close(); } catch (Throwable ignored) { }
                }
            }
        }, "AWD-" + label);
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static Integer exit(Process process) {
        try { return new Integer(process.exitValue()); }
        catch (IllegalThreadStateException running) { return null; }
    }

    private void command(String[] args) throws Exception {
        Process process = start(args);
        for (int i = 0; i < 200; i++) {
            Integer code = exit(process);
            if (code != null) {
                if (code.intValue() != 0) throw new IOException("Command exit " + code + ": " + args[5]);
                return;
            }
            host.sleep(100);
        }
        cancelLauncher(process);
        throw new IOException("Command timeout: " + args[5]);
    }

    private void cancelLauncher(final Process process) {
        // Only the Process returned by Runtime.exec is controlled here. Never signal a PID from a file.
        cancellingLauncher = process;
        Thread cancellation = new Thread(new Runnable() {
            public void run() {
                try {
                    if (exit(process) == null) process.destroy();
                } catch (RuntimeException failure) {
                    PatchLogger.AWD.warn("Cannot cancel local launcher: " + failure);
                }
            }
        }, "AWD launcher cancellation");
        cancellation.setDaemon(true);
        cancellation.setPriority(Thread.MIN_PRIORITY);
        cancellation.start();
    }

    public void run() {
        try {
            host.sleep(delay);
            int backoff = 5000;
            for (int attempt = 0; tries == 0 || attempt < tries; attempt++) {
                try {
                    if (!attempt()) return;
                } catch (IOException failure) {
                    PatchLogger.AWD.warn("Receiver failed during " + phase + ": " + failure);
                    status("failed", failure.toString());
                }
                if (tries != 0 && attempt + 1 == tries) return;
                host.sleep(backoff);
                backoff = Math.min(30000, backoff + 5000);
            }
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        } catch (Throwable error) {
            PatchLogger.AWD.warn("Receiver supervisor stopped: " + error);
        }
    }

    private boolean attempt() throws Exception {
        if (cancellingLauncher != null) {
            if (exit(cancellingLauncher) == null) {
                if (!"launcher_unreaped".equals(phase))
                    status("launcher_unreaped", "Waiting for the cancelled local command to exit");
                return true;
            }
            cancellingLauncher = null;
        }
        status("waiting", "Checking startup conditions");
        if (occupied()) return "external_unverified".equals(phase);
        status("waiting_j5", "Waiting up to 60 seconds for J5 shared memory");
        int attempts = 0;
        while (!j5Memory.isDirectory() && attempts++ < 60) {
            host.sleep(1000);
            if (occupied()) return "external_unverified".equals(phase);
        }
        if (!j5Memory.isDirectory()) throw new IOException("J5 shared memory unavailable");
        String name = "awd-receiver-" + DiagnosticFiles.SHA256.substring(0, 16);
        status("extracting", "Checking embedded binary and J5 read-back");
        executable = "/dev/shmem/" + DiagnosticFiles.extract(host.resource(), new File(j5Memory, name)).getName();
        command(on("/bin/chmod", "700", executable));
        if (occupied()) return "external_unverified".equals(phase);
        boolean debug = PatchLogger.isDebug();
        if (debug) {
            File pass = files.file("jar-check-selftest.txt");
            if (pass.exists() && !pass.delete()) throw new IOException("Cannot clear previous self-test result");
            status("self_test", "ABI clock files JSON CRC; no device mappings");
            command(on(executable, "--self-test", "/net/imx6/dev/shmem/awd-jar-check"));
            String result = new String(DiagnosticFiles.read(pass, 256), "UTF-8");
            if (!result.startsWith("PASS ABI clock files JSON CRC; no device mappings\n"))
                throw new IOException("Self-test PASS marker missing");
        }
        if (occupied()) return "external_unverified".equals(phase);
        status("starting", "Launching J5 receiver at priority 5; native profile checks follow");
        AwdTelemetry.Snapshot last = slots.read();
        Process receiver = start(on(executable, debug ? "--run-debug" : "--run", "/net/imx6/dev/shmem/awd"));
        int unchanged = 0;
        while (true) {
            Integer code = exit(receiver);
            if (code != null) {
                status("exited", "Native launcher exit " + code);
                if (code.intValue() == 0) return false;
                throw new IOException("Native receiver exit " + code);
            }
            AwdTelemetry.Snapshot current = slots.read();
            boolean advanced = current != null && current.running && last != null
                    && current.sameInstance(last) && current.sequence > last.sequence;
            if (current != null && (last == null || !current.sameInstance(last) || current.sequence > last.sequence))
                last = current;
            if (advanced) {
                unchanged = 0;
                if (!"publishing".equals(phase)) status("publishing", "J5 snapshot is advancing");
            } else {
                ++unchanged;
                if (unchanged == HEARTBEAT_WARNING_POLLS) {
                    status("heartbeat_stalled", "Waiting for the receiver's own watchdog");
                    PatchLogger.AWD.warn("Receiver snapshot stopped advancing");
                }
                if (unchanged >= LAUNCH_TIMEOUT_POLLS) {
                    status("launcher_timeout", "Cancelling the local launcher after 30 polls without a heartbeat");
                    // A late remote child still has to claim the native exclusive marker.
                    // The next attempt also checks the marker before it starts any new receiver.
                    cancelLauncher(receiver);
                    throw new IOException("Local /bin/on stopped responding");
                }
            }
            host.sleep(1000);
        }
    }

}
