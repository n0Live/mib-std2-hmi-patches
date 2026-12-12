package hmi.awd;

import hmi.patches.log.PatchLogger;

/** Boot hook. All I/O and native work belong to the delayed daemon, never main. */
public final class AwdOffroad {
    private static boolean launched;

    private AwdOffroad() { }

    public static synchronized void bootstrap() {
        try {
            if (launched || "false".equals(System.getProperty("hmi.awd.enabled"))) return;
            Thread thread = new Thread(new ReceiverService(), "AWD-receiver");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            thread.start();
            launched = true;
        } catch (Throwable error) {
            PatchLogger.AWD.warn("Receiver bootstrap failed: " + error);
        }
    }
}
