package factory;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 模拟运行的全局统计与事件播报（模型 → 界面的只读观察口）。
 * 模型线程写入，界面只读；日志保留最近若干条，避免内存无限增长。
 */
public final class SimulationMonitor {

    public static final int MAX_LOGS = 160;

    public interface Listener {
        void onLog(LogEntry entry);
    }

    public static final class LogEntry {
        public final long time;
        public final String clock;
        public final String category;
        public final String message;

        LogEntry(long time, String clock, String category, String message) {
            this.time = time;
            this.clock = clock;
            this.category = category;
            this.message = message;
        }
    }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final AtomicInteger PRODUCED = new AtomicInteger();
    private static final AtomicInteger CONSUMED = new AtomicInteger();
    private static final Deque<LogEntry> LOGS = new ArrayDeque<>();
    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private SimulationMonitor() {
    }

    public static void reset() {
        PRODUCED.set(0);
        CONSUMED.set(0);
        synchronized (LOGS) {
            LOGS.clear();
        }
    }

    public static int producedCount() {
        return PRODUCED.get();
    }

    public static int consumedCount() {
        return CONSUMED.get();
    }

    public static void addListener(Listener listener) {
        if (listener != null) {
            LISTENERS.addIfAbsent(listener);
        }
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    /** 写一条播报；category 供界面选颜色：info / produce / consume / link / full / stop。 */
    public static void log(String category, String message) {
        LogEntry entry = new LogEntry(System.currentTimeMillis(),
                LocalTime.now().format(CLOCK), category, message);
        synchronized (LOGS) {
            LOGS.addLast(entry);
            while (LOGS.size() > MAX_LOGS) {
                LOGS.removeFirst();
            }
        }
        for (Listener listener : LISTENERS) {
            listener.onLog(entry);
        }
    }

    /** 最近 limit 条日志，按时间从旧到新。 */
    public static List<LogEntry> recentLogs(int limit) {
        synchronized (LOGS) {
            List<LogEntry> all = new ArrayList<>(LOGS);
            int from = Math.max(0, all.size() - Math.max(0, limit));
            return new ArrayList<>(all.subList(from, all.size()));
        }
    }

    /** 机器成功把包裹放到传送带上。 */
    public static void parcelProduced(Machine machine, int beltIndex, Parcel<?> parcel) {
        PRODUCED.incrementAndGet();
        log("produce", machine.getName() + " 产出 " + parcel + " → " + (beltIndex + 1) + " 号带");
    }

    /** 分发器取走包裹、开始消费。 */
    public static void parcelTaken(Dispatcher dispatcher, int beltIndex, Parcel<?> parcel) {
        log("consume", dispatcher.getName() + " 取走 " + parcel
                + "，消费 " + parcel.getConsumeTime() + " ms");
    }

    /** 分发器完成一次消费。 */
    public static void parcelConsumed() {
        CONSUMED.incrementAndGet();
    }
}
