package factory;

import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 分发器（消费者线程）。
 * 循环遍历传送带数组寻找「非空且未被占用」的传送带：连上后取走队头（优先级最小）的包裹，
 * 立即断开，再调用包裹的 consume() 睡眠对应消费时间，然后继续寻找下一条。
 * 注意：consume() 睡眠发生在断开之后，不会占着传送带的锁。
 */
public class Dispatcher extends Thread {

    public enum State {
        SEARCHING("找带中"), CONNECTED("已连接"), CONSUMING("消费中"), STOPPED("已停止");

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

    public Dispatcher(ConveyorBelt[] belts) {
        this(null, belts);
    }

    public Dispatcher(String name, ConveyorBelt[] belts) {
        this.belts = (belts == null) ? new ConveyorBelt[0] : belts.clone();
        setName((name == null || name.trim().isEmpty()) ? "D" + NAME_SEQ.getAndIncrement() : name);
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

                boolean tookOne = false;
                for (int step = 0; step < beltCount && running
                        && !Thread.currentThread().isInterrupted(); step++) {
                    int idx = (cursor + step) % beltCount;
                    ConveyorBelt belt = belts[idx];
                    if (!belt.connectDispatcher(this)) {
                        continue;
                    }
                    setState(State.CONNECTED);
                    Parcel<?> parcel;
                    try {
                        parcel = belt.getFirstParcel(this);
                        if (parcel != null) {
                            parcel = belt.retrieveParcel(this);
                        }
                    } finally {
                        // 取到包裹立即断开，后续 consume 睡眠不占传送带
                        belt.disconnectDispatcher(this);
                    }
                    if (parcel == null) {
                        cursor = (idx + 1) % beltCount;
                        continue;
                    }

                    SimulationMonitor.parcelTaken(this, idx, parcel);
                    setState(State.CONSUMING);
                    parcel.consume();
                    SimulationMonitor.parcelConsumed();
                    cursor = (idx + 1) % beltCount;
                    tookOne = true;
                    break;
                }

                if (!tookOne && running && !Thread.currentThread().isInterrupted()) {
                    setState(State.SEARCHING);
                    cursor = (cursor + 1) % beltCount;
                    SimulationControl.sleep(70 + random.nextInt(60));
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            for (ConveyorBelt belt : belts) {
                if (belt != null) {
                    belt.disconnectDispatcher(this);
                }
            }
            setState(State.STOPPED);
        }
    }

    /** 请求停止：置标志位 + interrupt，让消费睡眠中的线程立刻醒来收尾。 */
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
