package factory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

/**
 * 传送带：包裹按优先级存在优先队列里，容量有限。
 * 同一时刻最多连着 1 台机器 + 1 个分发器；只有相连的机器能放包裹，只有相连的分发器能取包裹。
 * 所有对队列与连接状态的访问都在 synchronized 实例方法里，因此外部（界面绘制）读快照是线程安全的。
 */
public class ConveyorBelt {

    public static final int DEFAULT_MAX_CAPACITY = 10;

    private static final int PAD_X = 12;
    private static final int PAD_Y = 8;
    private static final int COUNT_WIDTH = 54;
    private static final int SLOT_GAP = 4;

    private final int maxCapacity;
    private Machine connectedMachine;
    private Dispatcher connectedDispatcher;
    private final PriorityQueue<Parcel<?>> queue = new PriorityQueue<>();

    /** 默认容量 10。 */
    public ConveyorBelt() {
        this(DEFAULT_MAX_CAPACITY);
    }

    public ConveyorBelt(int maxCapacity) {
        this.maxCapacity = Math.max(1, maxCapacity);
    }

    public synchronized boolean connectMachine(Machine machine) {
        if (machine == null || connectedMachine != null || queue.size() >= maxCapacity) {
            return false;
        }
        connectedMachine = machine;
        return true;
    }

    public synchronized boolean connectDispatcher(Dispatcher dispatcher) {
        if (dispatcher == null || connectedDispatcher != null || queue.isEmpty()) {
            return false;
        }
        connectedDispatcher = dispatcher;
        return true;
    }

    public synchronized boolean disconnectMachine(Machine machine) {
        if (machine != null && connectedMachine == machine) {
            connectedMachine = null;
            return true;
        }
        return false;
    }

    public synchronized boolean disconnectDispatcher(Dispatcher dispatcher) {
        if (dispatcher != null && connectedDispatcher == dispatcher) {
            connectedDispatcher = null;
            return true;
        }
        return false;
    }

    public synchronized int size() {
        return queue.size();
    }

    public synchronized boolean isEmpty() {
        return queue.isEmpty();
    }

    public synchronized boolean isFull() {
        return queue.size() >= maxCapacity;
    }

    public synchronized int getMaxCapacity() {
        return maxCapacity;
    }

    public synchronized Machine getConnectedMachine() {
        return connectedMachine;
    }

    public synchronized Dispatcher getConnectedDispatcher() {
        return connectedDispatcher;
    }

    /** 只有与传送带相连的机器才能放入包裹；满了或不是已连接的机器都会被拒绝。 */
    public synchronized boolean postParcel(Parcel<?> parcel, Machine machine) {
        if (parcel == null || machine == null || connectedMachine != machine) {
            return false;
        }
        if (queue.size() >= maxCapacity) {
            return false;
        }
        queue.offer(parcel);
        return true;
    }

    /** 查看队头（下一个出队的包裹）；要求调用者是当前相连的分发器。 */
    public synchronized Parcel<?> getFirstParcel(Dispatcher dispatcher) {
        if (dispatcher == null || connectedDispatcher != dispatcher || queue.isEmpty()) {
            return null;
        }
        return queue.peek();
    }

    /** 取走队头包裹；要求调用者是当前相连的分发器。 */
    public synchronized Parcel<?> retrieveParcel(Dispatcher dispatcher) {
        if (dispatcher == null || connectedDispatcher != dispatcher || queue.isEmpty()) {
            return null;
        }
        return queue.poll();
    }

    /**
     * 队列快照（按出队顺序：优先级小在前，同优先级按生产时间先到先出）。
     * 给界面渲染用，避免绘制时直接遍历非线程安全的 PriorityQueue。
     */
    public synchronized List<Parcel<?>> snapshot() {
        List<Parcel<?>> list = new ArrayList<>(queue);
        list.sort((a, b) -> a.compareTo(b));
        return list;
    }

    /** 画整条传送带：带容量格、包裹箱、右侧 "占用/容量" 数字。 */
    public void drawBelt(Graphics g, int x, int y, int width, int height) {
        List<Parcel<?>> parcels = snapshot();
        boolean full = parcels.size() >= maxCapacity;

        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        g2.setColor(Theme.BELT_BG);
        g2.fillRoundRect(x, y, width, height, 18, 18);
        g2.setStroke(new BasicStroke(2f));
        g2.setColor(full ? Theme.RED : Theme.AMBER);
        g2.drawRoundRect(x + 1, y + 1, Math.max(0, width - 2), Math.max(0, height - 2), 18, 18);

        int slotW = slotWidth(width, maxCapacity);
        int slotH = Math.max(8, height - PAD_Y * 2);
        for (int i = 0; i < maxCapacity; i++) {
            int sx = x + PAD_X + i * (slotW + SLOT_GAP);
            g2.setColor(Theme.BELT_SLOT);
            g2.fillRoundRect(sx, y + PAD_Y, slotW, slotH, 10, 10);
            g2.setColor(Theme.BELT_SLOT_LINE);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(sx, y + PAD_Y, slotW, slotH, 10, 10);
        }

        int drawn = Math.min(parcels.size(), maxCapacity);
        for (int i = 0; i < drawn; i++) {
            Rectangle r = parcelBounds(i, x, y, width, height);
            parcels.get(i).drawBox(g2, r.x, r.y, r.width, r.height);
        }

        int slotsAreaW = width - PAD_X * 2 - COUNT_WIDTH;
        if (parcels.isEmpty()) {
            g2.setFont(Theme.font(Font.PLAIN, 12));
            g2.setColor(Theme.MUTED);
            FontMetrics fm = g2.getFontMetrics();
            String empty = "空";
            g2.drawString(empty,
                    x + PAD_X + (slotsAreaW - fm.stringWidth(empty)) / 2,
                    y + (height + fm.getAscent() - fm.getDescent()) / 2);
        }

        Font mono = Theme.mono(Font.BOLD, 12);
        g2.setFont(mono);
        g2.setColor(full ? Theme.RED : Theme.MUTED);
        FontMetrics fm = g2.getFontMetrics(mono);
        String count = full ? ("满 " + parcels.size() + "/" + maxCapacity)
                : (parcels.size() + "/" + maxCapacity);
        int cx = x + width - PAD_X - fm.stringWidth(count);
        int cy = y + (height + fm.getAscent() - fm.getDescent()) / 2;
        g2.drawString(count, cx, cy);

        g2.dispose();
    }

    /**
     * 第 index 个待出队包裹（0 = 队头）在给定传送带矩形中的绘制区域。
     * 界面用它来放置悬停热区与"下一个出队"高亮框，保证和 drawBelt 对齐。
     */
    public Rectangle parcelBounds(int index, int x, int y, int width, int height) {
        int slotW = slotWidth(width, maxCapacity);
        int slotH = Math.max(8, height - PAD_Y * 2);
        int slotX = x + PAD_X + index * (slotW + SLOT_GAP);
        int boxW = Math.max(8, slotW - 6);
        int boxH = Math.max(8, slotH - 8);
        int bx = slotX + (slotW - boxW) / 2;
        int by = y + PAD_Y + (slotH - boxH) / 2;
        return new Rectangle(bx, by, boxW, boxH);
    }

    private static int slotWidth(int width, int capacity) {
        int usable = width - PAD_X * 2 - COUNT_WIDTH;
        int cap = Math.max(1, capacity);
        int w = (usable - SLOT_GAP * (cap - 1)) / cap;
        return Math.max(8, w);
    }
}
