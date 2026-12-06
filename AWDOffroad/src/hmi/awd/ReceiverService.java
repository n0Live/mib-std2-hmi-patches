package hmi.awd;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import hmi.patches.log.PatchLogger;

/** Supervises background startup across HMI and J5 restarts. */
final class ReceiverService implements Runnable {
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
        if (files.file("stop").exists()) {
            status("stop_requested", "Existing /tmp/awd-stop preserved; startup skipped");
            return true;
        }
        File marker = files.file("pid");
        if (marker.exists()) {
            String contents = new String(DiagnosticFiles.read(marker, 80), "UTF-8");
            int end = contents.indexOf('\n');
            String pid = end > 0 ? contents.substring(0, end) : "";
            if (numeric(pid) && contents.equals(pid+"\nawd-receiver-v1\n") && absent(pid)) {
                try { host.sleep(1500); }
                catch (InterruptedException e) { throw new IOException("PID recheck interrupted"); }
                if (!marker.exists()) return files.file("stop").exists();
                if (absent(pid) && contents.equals(new String(DiagnosticFiles.read(marker,80),"UTF-8"))) {
                    if (!marker.delete()) throw new IOException("Cannot clear abandoned receiver marker");
                    files.log("Recovered stale receiver PID " + pid);
                    return files.file("stop").exists();
                }
            }
            status("external_unverified", "Existing receiver marker; checking again after startup delay");
            return true;
        }
        return false;
    }

    private static boolean numeric(String value) {
        if (value.length()==0 || value.length()>10) return false;
        for (int i=0; i<value.length(); i++) if (value.charAt(i)<'0' || value.charAt(i)>'9') return false;
        return true;
    }

    private boolean absent(String pid) {
        String[] processes = proc == null ? null : proc.list();
        if (processes == null) return false;
        int count = 0;
        for (int i=0; i<processes.length; i++) {
            if (pid.equals(processes[i])) return false;
            if (numeric(processes[i])) count++;
        }
        return count >= 2;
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
        // These are chmod/self-test commands only. Never force-kill a running receiver.
        process.destroy();
        throw new IOException("Command timeout: " + args[5]);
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
        status("waiting", "Checking startup conditions");
        if (occupied()) return "external_unverified".equals(phase);
        status("waiting_j5", "Waiting up to 60 seconds for J5 shared memory");
        int attempts = 0;
        while (!j5Memory.isDirectory() && attempts++ < 60) {
            host.sleep(1000);
            if (occupied()) return "external_unverified".equals(phase);
        }
        if (!j5Memory.isDirectory()) throw new IOException("J5 shared memory unavailable");
        executable = "/dev/shmem/awd-receiver-" + DiagnosticFiles.SHA256.substring(0, 16);
        status("extracting", "Checking embedded binary and J5 read-back");
        DiagnosticFiles.extract(host.resource(), new File(j5Memory, executable.substring(11)));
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
        Process receiver = start(on(executable, debug ? "--run-debug" : "--run", "/net/imx6/dev/shmem/awd"));
        while (true) {
            Integer code = exit(receiver);
            if (code != null) {
                status("exited", "Native launcher exit " + code);
                if (code.intValue() == 0) return false;
                throw new IOException("Native receiver exit " + code);
            }
            status("process_running", "Launcher active; measurement freshness is in awd-state JSON");
            host.sleep(1000);
        }
    }
}
