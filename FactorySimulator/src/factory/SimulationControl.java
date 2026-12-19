package factory;

/**
 * 全局运行开关（暂停 / 继续）。
 * 所有睡眠都走 {@link #sleep(long)}：暂停时不计入睡眠时间，并且随时可被 interrupt 唤醒。
 */
public final class SimulationControl {

    private static volatile boolean paused = false;

    private SimulationControl() {
    }

    public static boolean isPaused() {
        return paused;
    }

    public static void setPaused(boolean value) {
        paused = value;
    }

    public static void togglePaused() {
        paused = !paused;
    }

    /**
     * 睡眠指定毫秒数（只累计运行中的时间）；暂停期间不计时。
     * 被 interrupt 时抛出 InterruptedException，便于线程收尾。
     */
    public static void sleep(long millis) throws InterruptedException {
        long remaining = millis;
        while (remaining > 0) {
            if (paused) {
                Thread.sleep(20);
                continue;
            }
            long chunk = Math.min(remaining, 30);
            Thread.sleep(chunk);
            remaining -= chunk;
        }
    }
}
