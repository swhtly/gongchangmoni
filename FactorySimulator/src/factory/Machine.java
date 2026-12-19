package factory;

import java.awt.Color;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 机器（生产者线程）。
 * 循环遍历传送带数组寻找「未满且未被占用」的传送带：连上后不断生产包裹，
 * 直到传送带满，断开并寻找下一条。生产前睡眠随机生产时间。
 */
public class Machine extends Thread {

    /** 四个公有静态常量：可由界面滑块动态调整 MAX_* 两个值。 */
    public static volatile int MIN_CONSUMPTION_TIME = 500;
    public static volatile int MAX_CONSUMPTION_TIME = 1400;
    public static volatile int MIN_PRODUCTION_TIME = 250;
    public static volatile int MAX_PRODUCTION_TIME = 900;

    public enum State {
        SEARCHING("找带中"), CONNECTED("已连接"), PRODUCING("生产中"), STOPPED("已停止");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private static final AtomicInteger NAME_SEQ = new AtomicInteger(1);

    private final ConveyorBelt[] belts;
    private final Random random = new Random();
    private volatile boolean running = true;
    private volatile State state = State.SEARCHING;

    public Machine(ConveyorBelt[] belts) {
        this(null, belts);
    }

    public Machine(String name, ConveyorBelt[] belts) {
        this.belts = (belts == null) ? new ConveyorBelt[0] : belts.clone();
        setName((name == null || name.trim().isEmpty()) ? "M" + NAME_SEQ.getAndIncrement() : name);
        setDaemon(true);
    }

    @Override
    public void run() {
        int beltCount = belts.length;
        int cursor = 0;
        try {
            while (running && !Thread.currentThread().isInterrupted()) {
                if (beltCount == 0) {
                    setState(State.SEARCHING);
                    SimulationControl.sleep(80);
                    continue;
                }

                int connectedIndex = -1;
                for (int step = 0; step < beltCount && running; step++) {
                    int idx = (cursor + step) % beltCount;
                    if (belts[idx].connectMachine(this)) {
                        connectedIndex = idx;
                        break;
                    }
                }
                if (connectedIndex < 0) {
                    // 没有可用传送带：转一圈找下一条，稍后再试
                    setState(State.SEARCHING);
                    cursor = (cursor + 1) % beltCount;
                    SimulationControl.sleep(60);
                    continue;
                }

                ConveyorBelt belt = belts[connectedIndex];
                setState(State.CONNECTED);
                SimulationMonitor.log("link", getName() + " 连上 " + (connectedIndex + 1) + " 号带");

                boolean fullReached = false;
                try {
                    while (running && !Thread.currentThread().isInterrupted()
                            && belt.getConnectedMachine() == this) {
                        setState(State.PRODUCING);
                        SimulationControl.sleep(randomBetween(MIN_PRODUCTION_TIME, MAX_PRODUCTION_TIME));
                        if (!running || Thread.currentThread().isInterrupted()) {
                            break;
                        }
                        Parcel<Character> parcel = createParcel();
                        if (!belt.postParcel(parcel, this)) {
                            fullReached = true;
                            break;
                        }
                        SimulationMonitor.parcelProduced(this, connectedIndex, parcel);
                        if (belt.isFull()) {
                            fullReached = true;
                            break;
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    belt.disconnectMachine(this);
                }

                if (fullReached) {
                    SimulationMonitor.log("full",
                            getName() + " 断开 " + (connectedIndex + 1) + " 号带（已满）");
                }
                cursor = (connectedIndex + 1) % beltCount;
                if (running && !Thread.currentThread().isInterrupted()) {
                    setState(State.SEARCHING);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            for (ConveyorBelt belt : belts) {
                if (belt != null) {
                    belt.disconnectMachine(this);
                }
            }
            setState(State.STOPPED);
        }
    }

    private Parcel<Character> createParcel() {
        char element = (char) ('A' + random.nextInt(26));
        Color colour = Theme.CRATE_COLOURS[random.nextInt(Theme.CRATE_COLOURS.length)];
        int consumeTime = randomBetween(MIN_CONSUMPTION_TIME, MAX_CONSUMPTION_TIME);
        int priority = 1 + random.nextInt(3);
        return new Parcel<>(element, colour, consumeTime, priority);
    }

    private int randomBetween(int min, int max) {
        int lo = Math.max(0, Math.min(min, max));
        int hi = Math.max(lo, Math.max(min, max));
        if (hi == lo) {
            return lo;
        }
        return lo + random.nextInt(hi - lo + 1);
    }

    /** 请求停止：置标志位 + interrupt，让睡眠中的线程立刻醒来收尾。 */
    public void stopRunning() {
        running = false;
        interrupt();
    }

    public boolean isRunning() {
        return running;
    }

    /** 运行状态（Thread 已有 getState()，这里换名避免覆盖冲突）。 */
    public State getRunState() {
        return state;
    }

    private void setState(State state) {
        this.state = state;
    }

    public ConveyorBelt[] getBelts() {
        return belts.clone();
    }
}
