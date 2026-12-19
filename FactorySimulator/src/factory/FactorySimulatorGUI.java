package factory;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Path2D;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.ToolTipManager;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * 工厂模拟器主界面（Swing，纯 JDK 自绘 + 游戏风皮肤）。
 *
 * 硬性要求对照：
 *  - 顶部 JLabel 显示当前运行的机器数量与分发器数量；
 *  - 底部 JButton 创建/删除机器与分发器，创建时启动线程、删除时停止线程；
 *  - 两个 JSlider 分别设置 MAX_PRODUCTION_TIME / MAX_CONSUMPTION_TIME，
 *    滑块放在用 JPanel + BorderFactory 生成的带文字边框里；
 *  - 界面由 Timer 持续刷新，动态显示生产/消费过程。
 * 额外功能：事件播报、效率面板（吞吐曲线 / 平均队长 / 满带占比）、
 *          AI 智能参谋（离线趋势预测 + 瓶颈归因 + 一键调平）、
 *          可选在线 AI 顾问（在「AI 顾问」旁填入 API Key 即启用，留空只用离线；失败自动降级离线）、
 *          线程状态灯、包裹详情悬停、点击选中单位、暂停/继续。
 */
public class FactorySimulatorGUI extends JFrame {

    private static final int SIDE_WIDTH = 270;
    private static final long SAMPLE_INTERVAL_NS = 500_000_000L;

    private final ConveyorBelt[] belts;
    private final List<Machine> machines = new ArrayList<>();
    private final List<Dispatcher> dispatchers = new ArrayList<>();

    private Machine selectedMachine;
    private Dispatcher selectedDispatcher;

    private final HudPanel hud;
    private final FactoryCanvas canvas;
    private final SidePanel side;
    private final DeckPanel deck;
    private final AiBarPanel aiBar;

    private JLabel lblCounts;
    private PillLabel statusPill;
    private GameButton btnPause;
    private JSlider sliderProduction;
    private JSlider sliderConsumption;
    private JLabel lblProductionVal;
    private JLabel lblConsumptionVal;

    // —— AI 参谋（离线预测 + 可选在线大模型）——
    /** 环境变量/系统属性提供的基准配置（作为界面未填 Key 时的回退）。 */
    private final AiClient.Config envAiConfig;
    /** 当前生效的配置：界面 Key 输入框非空则用它，否则用 envAiConfig（可能为未配置）。 */
    private AiClient.Config aiConfig;
    private boolean uiKeyActive;
    private JLabel lblAiForecast;
    private JLabel lblAiStatus;
    private JTextField txtAsk;
    private JPasswordField txtKey;
    private GameButton btnAsk;
    private GameButton btnAutoBalance;
    private JDialog aiDialog;
    /** 仅 EDT 读写：是否有一次在线 AI 请求正在后台执行，用于阻止连按提交多个并发请求。 */
    private boolean aiBusy;
    /** 仅 EDT 读写：问答序号，用于丢弃在途旧请求的过期回调（例如中途清空 Key 改用离线回答）。 */
    private int aiRequestSeq;

    /** 界面刷新线程（匿名类）：每 33ms 通过 invokeLater 回到 EDT 采样并重绘。 */
    private final Thread refreshThread;
    private volatile boolean refreshing = true;

    // —— 效率采样（全部在 EDT 上读写）——
    private final List<Double> throughputHistory = new ArrayList<>();
    private final List<Double> producedRateHistory = new ArrayList<>();
    private long lastSampleNs = System.nanoTime();
    private int lastConsumedTotal = 0;
    private int lastProducedTotal = 0;
    private int samples = 0;
    private double sumQueue = 0;
    private double utilizationSum = 0;
    private int fullSamples = 0;
    private double avgQueue = 0;
    private double fullRatio = 0;
    private double utilization = 0;
    private double tps = 0;

    public FactorySimulatorGUI() {
        this(4, 10);
    }

    public FactorySimulatorGUI(int beltCount, int capacity) {
        super("工厂大作战 · 工厂模拟器");
        int n = Math.max(1, Math.min(8, beltCount));
        int cap = Math.max(2, Math.min(20, capacity));
        belts = new ConveyorBelt[n];
        for (int i = 0; i < n; i++) {
            belts[i] = new ConveyorBelt(cap);
        }
        SimulationMonitor.reset();

        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        // 初始尺寸不超过当前屏幕可用区域（兼容 1366×768 等小屏笔记本，避免底部控制台被任务栏挡住）
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int initW = Math.min(1270, screen.width);
        int initH = Math.min(860, screen.height);
        setMinimumSize(new Dimension(Math.min(1150, initW), Math.min(680, initH)));
        setSize(initW, initH);
        setLocationRelativeTo(null);

        envAiConfig = AiClient.Config.fromEnvironment();
        aiConfig = envAiConfig;

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Theme.BG);
        root.setBorder(new EmptyBorder(12, 12, 12, 12));

        hud = new HudPanel();
        canvas = new FactoryCanvas();
        side = new SidePanel();
        deck = new DeckPanel();
        aiBar = new AiBarPanel();

        JPanel center = new JPanel(new BorderLayout(10, 0));
        center.setOpaque(false);
        center.add(canvas, BorderLayout.CENTER);
        center.add(side, BorderLayout.EAST);

        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.setOpaque(false);
        south.add(aiBar, BorderLayout.NORTH);
        south.add(deck, BorderLayout.SOUTH);

        root.add(hud, BorderLayout.NORTH);
        root.add(center, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        setContentPane(root);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown();
                dispose();
                System.exit(0);
            }
        });

        refreshThread = new Thread(() -> {
            while (refreshing) {
                try {
                    Thread.sleep(33);
                } catch (InterruptedException e) {
                    break;
                }
                if (refreshing) {
                    SwingUtilities.invokeLater(this::tick);
                }
            }
        }, "ui-refresh");
        refreshThread.setDaemon(true);
        refreshThread.start();

        // 一键演示开局：2 台机器 + 2 个分发器
        addMachineInternal();
        addMachineInternal();
        addDispatcherInternal();
        addDispatcherInternal();
        SimulationMonitor.log("info", "演示开局：2 台机器 + 2 个分发器已启动，可用下方按钮增减");
        updateAll();
    }

    // ======================== 状态与操作 ========================

    private void tick() {
        if (!refreshing) {
            return;
        }
        sampleIfDue();
        hud.updateDynamic();
        canvas.repaint();
        side.repaint();
        updateForecastLabel();
    }

    private void addMachineInternal() {
        Machine machine = new Machine(belts);
        machines.add(machine);
        machine.start();
        SimulationMonitor.log("info", "创建 " + machine.getName() + "，线程已启动");
        updateAll();
    }

    private void addDispatcherInternal() {
        Dispatcher dispatcher = new Dispatcher(belts);
        dispatchers.add(dispatcher);
        dispatcher.start();
        SimulationMonitor.log("info", "创建 " + dispatcher.getName() + "，线程已启动");
        updateAll();
    }

    private void removeMachine() {
        Machine target;
        if (selectedMachine != null && machines.contains(selectedMachine)) {
            target = selectedMachine;
        } else if (!machines.isEmpty()) {
            target = machines.get(machines.size() - 1);
        } else {
            SimulationMonitor.log("info", "没有可删除的机器");
            side.repaint();
            return;
        }
        machines.remove(target);
        if (selectedMachine == target) {
            selectedMachine = null;
        }
        boolean stopped = stopThread(target);
        SimulationMonitor.log("stop", "删除 " + target.getName() + (stopped ? "，线程已停止" : "，已请求停止"));
        updateAll();
    }

    private void removeDispatcher() {
        Dispatcher target;
        if (selectedDispatcher != null && dispatchers.contains(selectedDispatcher)) {
            target = selectedDispatcher;
        } else if (!dispatchers.isEmpty()) {
            target = dispatchers.get(dispatchers.size() - 1);
        } else {
            SimulationMonitor.log("info", "没有可删除的分发器");
            side.repaint();
            return;
        }
        dispatchers.remove(target);
        if (selectedDispatcher == target) {
            selectedDispatcher = null;
        }
        boolean stopped = stopThread(target);
        SimulationMonitor.log("stop", "删除 " + target.getName() + (stopped ? "，线程已停止" : "，已请求停止"));
        updateAll();
    }

    private boolean stopThread(Thread thread) {
        if (thread instanceof Machine) {
            ((Machine) thread).stopRunning();
        } else if (thread instanceof Dispatcher) {
            ((Dispatcher) thread).stopRunning();
        }
        try {
            thread.join(250);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return !thread.isAlive();
    }

    private void togglePause() {
        SimulationControl.setPaused(!SimulationControl.isPaused());
        boolean paused = SimulationControl.isPaused();
        btnPause.setText(paused ? "继续" : "暂停");
        updateStatusPill();
        SimulationMonitor.log("info", paused ? "已暂停，所有线程等待继续" : "继续运行");
        deck.repaint();
        side.repaint();
    }

    private void updateStatusPill() {
        boolean paused = SimulationControl.isPaused();
        if (statusPill != null) {
            statusPill.setText(paused ? "已暂停" : "运行中");
            statusPill.setTone(paused ? Theme.AMBER : Theme.GREEN);
        }
    }

    private void updateAll() {
        updateStatusPill();
        if (hud != null) {
            hud.updateDynamic();
        }
        if (canvas != null) {
            canvas.repaint();
        }
        if (side != null) {
            side.repaint();
        }
    }

    private void shutdown() {
        refreshing = false;
        if (refreshThread != null) {
            refreshThread.interrupt();
        }
        if (txtKey != null) {
            txtKey.setText("");
        }
        if (aiDialog != null) {
            aiDialog.dispose();
            aiDialog = null;
        }
        List<Thread> all = new ArrayList<>();
        all.addAll(machines);
        all.addAll(dispatchers);
        for (Thread t : all) {
            if (t instanceof Machine) {
                ((Machine) t).stopRunning();
            } else if (t instanceof Dispatcher) {
                ((Dispatcher) t).stopRunning();
            }
        }
        for (Thread t : all) {
            try {
                t.join(300);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ======================== 效率采样 ========================

    private void sampleIfDue() {
        long now = System.nanoTime();
        if (now - lastSampleNs < SAMPLE_INTERVAL_NS) {
            return;
        }
        double dt = (now - lastSampleNs) / 1_000_000_000.0;
        lastSampleNs = now;
        if (SimulationControl.isPaused()) {
            lastConsumedTotal = SimulationMonitor.consumedCount();
            lastProducedTotal = SimulationMonitor.producedCount();
            return;
        }
        int totalConsumed = SimulationMonitor.consumedCount();
        double curTps = (totalConsumed >= lastConsumedTotal) ? (totalConsumed - lastConsumedTotal) / dt : 0;
        lastConsumedTotal = totalConsumed;
        int totalProduced = SimulationMonitor.producedCount();
        double curPps = (totalProduced >= lastProducedTotal) ? (totalProduced - lastProducedTotal) / dt : 0;
        lastProducedTotal = totalProduced;

        int queueTotal = 0;
        int fullCount = 0;
        int capTotal = 0;
        for (ConveyorBelt belt : belts) {
            queueTotal += belt.size();
            capTotal += belt.getMaxCapacity();
            if (belt.isFull()) {
                fullCount++;
            }
        }
        samples++;
        sumQueue += queueTotal;
        if (fullCount > 0) {
            fullSamples++;
        }
        utilizationSum += (capTotal == 0) ? 0 : (double) queueTotal / capTotal;
        avgQueue = sumQueue / samples;
        fullRatio = (double) fullSamples / samples;
        utilization = utilizationSum / samples;
        tps = curTps;
        throughputHistory.add(curTps);
        while (throughputHistory.size() > 26) {
            throughputHistory.remove(0);
        }
        producedRateHistory.add(curPps);
        while (producedRateHistory.size() > 26) {
            producedRateHistory.remove(0);
        }
    }

    /** 把当前界面采样与模型状态打包成离线/在线参谋共用的只读快照（只在 EDT 调用）。 */
    private AiAdvisor.Snapshot buildSnapshot() {
        int cap = belts.length > 0 ? belts[0].getMaxCapacity() : 0;
        int produced = SimulationMonitor.producedCount();
        int consumed = SimulationMonitor.consumedCount();
        int liveFull = 0;
        int liveQueue = 0;
        for (ConveyorBelt belt : belts) {
            liveQueue += belt.size();
            if (belt.isFull()) {
                liveFull++;
            }
        }
        return new AiAdvisor.Snapshot(
                machines.size(), dispatchers.size(), belts.length, cap,
                produced, consumed, Math.max(0, produced - consumed), samples,
                avgQueue, utilization, fullRatio, liveFull, liveQueue, tps,
                Machine.MAX_PRODUCTION_TIME, Machine.MAX_CONSUMPTION_TIME,
                new ArrayList<>(throughputHistory), new ArrayList<>(producedRateHistory));
    }

    private String diagnose() {
        return AiAdvisor.diagnose(buildSnapshot());
    }

    // ======================== 通用自绘小工具 ========================

    private static void gg(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    private static Color machineTone(Machine.State state) {
        switch (state) {
            case PRODUCING:
                return Theme.GREEN;
            case CONNECTED:
                return Theme.BLUE;
            case SEARCHING:
                return Theme.AMBER;
            default:
                return Theme.MUTED;
        }
    }

    private static Color dispatcherTone(Dispatcher.State state) {
        switch (state) {
            case CONSUMING:
                return Theme.GREEN;
            case CONNECTED:
                return Theme.BLUE;
            case SEARCHING:
                return Theme.AMBER;
            default:
                return Theme.MUTED;
        }
    }

    private static Color categoryTone(String category) {
        switch (category) {
            case "produce":
                return Theme.GREEN;
            case "consume":
                return Theme.BLUE;
            case "link":
                return Theme.TEAL;
            case "full":
                return Theme.RED;
            case "stop":
                return Theme.MUTED;
            case "ai":
                return Theme.PURPLE;
            default:
                return Theme.AMBER;
        }
    }

    private static String fitText(String text, FontMetrics fm, int maxWidth) {
        if (text == null) {
            return "";
        }
        if (fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int limit = Math.max(0, maxWidth - fm.stringWidth(ellipsis));
        int end = text.length();
        while (end > 0 && fm.stringWidth(text.substring(0, end)) > limit) {
            end--;
        }
        return text.substring(0, end) + ellipsis;
    }

    private static void drawWrapped(Graphics2D g2, String text, int x, int y, int maxWidth, int lineHeight, int maxLines) {
        if (text == null) {
            return;
        }
        FontMetrics fm = g2.getFontMetrics();
        StringBuilder line = new StringBuilder();
        int lineNo = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                g2.drawString(line.toString(), x, y + lineNo * lineHeight);
                line.setLength(0);
                lineNo++;
                if (lineNo >= maxLines) {
                    return;
                }
                continue;
            }
            line.append(c);
            if (fm.stringWidth(line.toString()) > maxWidth) {
                line.setLength(line.length() - 1);
                if (lineNo == maxLines - 1) {
                    g2.drawString(fitText(line.toString() + c, fm, maxWidth), x, y + lineNo * lineHeight);
                    return;
                }
                g2.drawString(line.toString(), x, y + lineNo * lineHeight);
                lineNo++;
                line.setLength(0);
                line.append(c);
            }
        }
        if (line.length() > 0 && lineNo < maxLines) {
            String toDraw = line.toString();
            if (lineNo == maxLines - 1) {
                toDraw = fitText(toDraw, fm, maxWidth);
            }
            g2.drawString(toDraw, x, y + lineNo * lineHeight);
        }
    }

    // ======================== 顶部计分板 ========================

    private class HudPanel extends JPanel {

        HudPanel() {
            setOpaque(false);
            setLayout(new BorderLayout(0, 8));
            setBorder(new EmptyBorder(12, 16, 12, 16));
            setPreferredSize(new Dimension(0, 136));

            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);

            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
            left.setOpaque(false);
            PillLabel tag = new PillLabel("产线 Lv.1", Theme.AMBER);
            JLabel title = new JLabel("工厂大作战");
            title.setFont(Theme.font(Font.BOLD, 22));
            title.setForeground(Theme.TEXT);
            JLabel sub = new JLabel("工厂模拟器 · 生产者-消费者多线程演示");
            sub.setFont(Theme.font(Font.PLAIN, 12));
            sub.setForeground(Theme.MUTED);
            left.add(tag);
            left.add(title);
            left.add(sub);
            top.add(left, BorderLayout.WEST);

            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
            right.setOpaque(false);
            lblCounts = new JLabel("在岗：机器 0 · 分发器 0");
            lblCounts.setFont(Theme.font(Font.BOLD, 13));
            lblCounts.setForeground(Theme.TEXT);
            statusPill = new PillLabel("运行中", Theme.GREEN);
            right.add(lblCounts);
            right.add(statusPill);
            top.add(right, BorderLayout.EAST);
            add(top, BorderLayout.NORTH);

            JPanel cards = new JPanel(new GridLayout(1, 4, 10, 0));
            cards.setOpaque(false);
            cards.add(new StatCard("机器", () -> String.valueOf(machines.size())));
            cards.add(new StatCard("分发器", () -> String.valueOf(dispatchers.size())));
            cards.add(new StatCard("已生产", () -> String.valueOf(SimulationMonitor.producedCount())));
            cards.add(new StatCard("已消费", () -> String.valueOf(SimulationMonitor.consumedCount())));
            add(cards, BorderLayout.CENTER);
        }

        void updateDynamic() {
            if (lblCounts != null) {
                lblCounts.setText("在岗：机器 " + machines.size() + " · 分发器 " + dispatchers.size());
            }
            updateStatusPill();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, getWidth() - 1), Math.max(0, getHeight() - 1), 18, 18);
            g2.dispose();
        }
    }

    private static class StatCard extends JComponent {

        private final String title;
        private final Supplier<String> value;

        StatCard(String title, Supplier<String> value) {
            this.title = title;
            this.value = value;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(Theme.PANEL_2);
            g2.fillRoundRect(0, 0, w, h, 14, 14);
            g2.setColor(Theme.alpha(Theme.BORDER, 200));
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, w - 1), Math.max(0, h - 1), 14, 14);

            g2.setFont(Theme.font(Font.PLAIN, 12));
            g2.setColor(Theme.MUTED);
            g2.drawString(title, 14, 21);

            g2.setFont(Theme.mono(Font.BOLD, 22));
            g2.setColor(Theme.TEXT);
            g2.drawString(value.get(), 14, h - 13);
            g2.dispose();
        }
    }

    private static class PillLabel extends JLabel {

        private Color tone;

        PillLabel(String text, Color tone) {
            super(text);
            setFont(Theme.font(Font.BOLD, 12));
            setBorder(new EmptyBorder(4, 12, 4, 12));
            setOpaque(false);
            setTone(tone);
        }

        void setTone(Color tone) {
            this.tone = tone;
            setForeground(tone);
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + 4, Math.max(26, d.height + 1));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            g2.setColor(Theme.alpha(tone, 34));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.setColor(Theme.alpha(tone, 140));
            g2.setStroke(new BasicStroke(1.2f));
            g2.drawRoundRect(0, 0, Math.max(0, getWidth() - 1), Math.max(0, getHeight() - 1),
                    getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // ======================== 流水线画布 ========================

    private static final class Hotspot {
        final Rectangle bounds;
        final String tip;
        final Object owner;

        Hotspot(Rectangle bounds, String tip, Object owner) {
            this.bounds = bounds;
            this.tip = tip;
            this.owner = owner;
        }
    }

    private class FactoryCanvas extends JPanel {

        private final List<Hotspot> hotspots = new ArrayList<>();
        private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);

        FactoryCanvas() {
            setOpaque(false);
            setToolTipText(" ");
            ToolTipManager.sharedInstance().setInitialDelay(200);
            ToolTipManager.sharedInstance().setDismissDelay(12000);
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    handleClick(e.getPoint());
                }
            });
        }

        @Override
        public String getToolTipText(MouseEvent event) {
            Hotspot hit = hitTest(event.getPoint());
            return (hit == null) ? null : hit.tip;
        }

        private void handleClick(Point point) {
            Hotspot hit = hitTest(point);
            if (hit == null) {
                return;
            }
            if (hit.owner instanceof Machine) {
                selectedMachine = (Machine) hit.owner;
                selectedDispatcher = null;
                repaint();
            } else if (hit.owner instanceof Dispatcher) {
                selectedDispatcher = (Dispatcher) hit.owner;
                selectedMachine = null;
                repaint();
            }
        }

        private Hotspot hitTest(Point point) {
            for (int i = hotspots.size() - 1; i >= 0; i--) {
                Hotspot h = hotspots.get(i);
                if (h.bounds.contains(point)) {
                    return h;
                }
            }
            return null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            hotspots.clear();
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);

            int w = getWidth();
            int h = getHeight();
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(0, 0, w, h, 18, 18);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, w - 1), Math.max(0, h - 1), 18, 18);
            if (w < 160 || h < 120) {
                g2.dispose();
                return;
            }

            int pad = 16;
            g2.setFont(Theme.font(Font.BOLD, 15));
            g2.setColor(Theme.TEXT);
            g2.drawString("流水线", pad, pad + 18);

            g2.setFont(Theme.font(Font.PLAIN, 11));
            g2.setColor(Theme.MUTED);
            String legend = "箱子 = 字母(优先级) · 绿框 = 下一个出队 · 悬停看详情 · 点击单位可选中";
            int legendX = w - pad - g2.getFontMetrics().stringWidth(legend);
            if (legendX > pad + 76) {
                g2.drawString(legend, legendX, pad + 18);
            }

            int n = belts.length;
            int lanesTop = pad + 34;
            int idleZoneH = 40;
            int gap = 10;
            int laneH = 64;
            if (n > 0) {
                int available = h - lanesTop - idleZoneH - pad;
                laneH = (available - gap * (n - 1)) / n;
                laneH = Math.max(46, Math.min(78, laneH));
            }

            int slotW = 62;
            int laneGapX = 10;
            int laneW = w - pad * 2;
            int beltX = pad + slotW + laneGapX;
            int beltW = laneW - slotW * 2 - laneGapX * 2;
            int dispX = pad + laneW - slotW;

            for (int i = 0; i < n; i++) {
                int ly = lanesTop + i * (laneH + gap);
                ConveyorBelt belt = belts[i];
                Machine machine = belt.getConnectedMachine();
                if (machine != null && !machines.contains(machine)) {
                    machine = null;
                }
                Dispatcher dispatcher = belt.getConnectedDispatcher();
                if (dispatcher != null && !dispatchers.contains(dispatcher)) {
                    dispatcher = null;
                }

                Rectangle mRect = new Rectangle(pad, ly, slotW, laneH);
                if (machine != null) {
                    drawUnitCard(g2, mRect, machine.getName(), machine.getRunState().label(),
                            machineTone(machine.getRunState()), machine == selectedMachine);
                    hotspots.add(new Hotspot(mRect,
                            machine.getName() + " · " + machine.getRunState().label()
                                    + " · " + (i + 1) + " 号传送带", machine));
                } else {
                    drawEmptySlot(g2, mRect, "机器");
                    hotspots.add(new Hotspot(mRect, "空位：等待机器连接", null));
                }

                belt.drawBelt(g2, beltX, ly, beltW, laneH);
                List<Parcel<?>> snapshot = belt.snapshot();
                hotspots.add(new Hotspot(new Rectangle(beltX, ly, beltW, laneH),
                        beltTip(belt, snapshot, i + 1), null));

                if (!snapshot.isEmpty()) {
                    Rectangle head = belt.parcelBounds(0, beltX, ly, beltW, laneH);
                    g2.setStroke(new BasicStroke(2f));
                    g2.setColor(Theme.alpha(Theme.GREEN, 235));
                    g2.drawRoundRect(head.x - 2, head.y - 2, head.width + 4, head.height + 4, 12, 12);
                }
                for (int k = 0; k < snapshot.size(); k++) {
                    Rectangle r = belt.parcelBounds(k, beltX, ly, beltW, laneH);
                    hotspots.add(new Hotspot(r,
                            parcelTip(snapshot.get(k), k, snapshot.size(), belt.getMaxCapacity()),
                            snapshot.get(k)));
                }

                Rectangle dRect = new Rectangle(dispX, ly, slotW, laneH);
                if (dispatcher != null) {
                    drawUnitCard(g2, dRect, dispatcher.getName(), dispatcher.getRunState().label(),
                            dispatcherTone(dispatcher.getRunState()), dispatcher == selectedDispatcher);
                    hotspots.add(new Hotspot(dRect,
                            dispatcher.getName() + " · " + dispatcher.getRunState().label()
                                    + " · " + (i + 1) + " 号传送带", dispatcher));
                } else {
                    drawEmptySlot(g2, dRect, "分发器");
                    hotspots.add(new Hotspot(dRect, "空位：等待分发器连接", null));
                }
            }

            // 待命区（没连上传送带的单位，例如传送带全被占满时）
            int idleY = lanesTop + n * (laneH + gap) + 6;
            if (idleY + 22 <= h - 6) {
                Set<Machine> busyMachines = new HashSet<>();
                Set<Dispatcher> busyDispatchers = new HashSet<>();
                for (ConveyorBelt belt : belts) {
                    if (belt.getConnectedMachine() != null) {
                        busyMachines.add(belt.getConnectedMachine());
                    }
                    if (belt.getConnectedDispatcher() != null) {
                        busyDispatchers.add(belt.getConnectedDispatcher());
                    }
                }
                List<Machine> idleMachines = new ArrayList<>();
                for (Machine m : machines) {
                    if (!busyMachines.contains(m)) {
                        idleMachines.add(m);
                    }
                }
                List<Dispatcher> idleDispatchers = new ArrayList<>();
                for (Dispatcher d : dispatchers) {
                    if (!busyDispatchers.contains(d)) {
                        idleDispatchers.add(d);
                    }
                }
                drawIdleZone(g2, pad, idleY, w, idleMachines, idleDispatchers);
            }

            g2.dispose();
        }

        private String beltTip(ConveyorBelt belt, List<Parcel<?>> snapshot, int number) {
            StringBuilder sb = new StringBuilder("<html><b>").append(number).append(" 号传送带</b><br>");
            sb.append("占用 ").append(snapshot.size()).append("/").append(belt.getMaxCapacity());
            if (belt.isFull()) {
                sb.append("（已满：机器会断开换带）");
            }
            sb.append("<br>");
            if (snapshot.isEmpty()) {
                sb.append("空带：分发器连不上");
            } else {
                sb.append("下一个出队：").append(snapshot.get(0));
            }
            sb.append("</html>");
            return sb.toString();
        }

        private String parcelTip(Parcel<?> parcel, int index, int queueSize, int capacity) {
            String head = (index == 0) ? "<b>下一个出队</b> · " : ("队内第 " + (index + 1) + " 位 · ");
            return "<html>" + head + "<b>" + parcel + "</b><br>"
                    + "元素 " + parcel.getElement() + " · 优先级 " + parcel.getPriority()
                    + " · 消费 " + parcel.getConsumeTime() + " ms<br>"
                    + "创建 " + timeFormat.format(new Date(parcel.getTimestamp()))
                    + " · 队列 " + queueSize + "/" + capacity + "</html>";
        }

        private void drawUnitCard(Graphics2D g2, Rectangle r, String name, String stateLabel,
                                  Color tone, boolean selected) {
            g2.setColor(selected ? Theme.CARD_HOVER : Theme.CARD);
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 12, 12);
            g2.setStroke(new BasicStroke(selected ? 2.4f : 1.8f));
            g2.setColor(selected ? Theme.TEXT : Theme.alpha(tone, 215));
            g2.drawRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 12, 12);

            g2.setColor(tone);
            g2.fillOval(r.x + r.width - 15, r.y + 8, 7, 7);

            g2.setFont(Theme.font(Font.BOLD, r.height >= 64 ? 16 : 14));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.TEXT);
            int nameX = r.x + (r.width - fm.stringWidth(name)) / 2;
            int nameY = r.y + r.height / 2 - 1;
            g2.drawString(name, nameX, nameY);

            g2.setFont(Theme.font(Font.PLAIN, 10));
            FontMetrics fm2 = g2.getFontMetrics();
            g2.setColor(Theme.alpha(tone, 240));
            g2.drawString(stateLabel, r.x + (r.width - fm2.stringWidth(stateLabel)) / 2, nameY + 14);
        }

        private void drawEmptySlot(Graphics2D g2, Rectangle r, String label) {
            g2.setColor(Theme.alpha(Theme.BORDER, 150));
            g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                    10f, new float[]{4f, 4f}, 0f));
            g2.drawRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 12, 12);
            g2.setFont(Theme.font(Font.PLAIN, 11));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(Theme.MUTED);
            g2.drawString(label, r.x + (r.width - fm.stringWidth(label)) / 2,
                    r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
        }

        private void drawIdleZone(Graphics2D g2, int pad, int y, int w,
                                  List<Machine> idleMachines, List<Dispatcher> idleDispatchers) {
            g2.setFont(Theme.font(Font.BOLD, 11));
            g2.setColor(Theme.MUTED);
            g2.drawString("未连线", pad, y + 15);

            int x = pad + 48;
            int maxX = w - pad;
            int total = idleMachines.size() + idleDispatchers.size();
            if (total == 0) {
                g2.setFont(Theme.font(Font.PLAIN, 11));
                g2.setColor(Theme.MUTED);
                g2.drawString((machines.isEmpty() && dispatchers.isEmpty()) ? "暂无单位" : "全员在岗",
                        x, y + 15);
                return;
            }

            Font font = Theme.font(Font.BOLD, 11);
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            int drawn = 0;

            for (Machine m : idleMachines) {
                String text = m.getName() + " · " + m.getRunState().label();
                int chipW = fm.stringWidth(text) + 18;
                if (x + chipW > maxX) {
                    break;
                }
                Rectangle r = new Rectangle(x, y, chipW, 22);
                drawMiniChip(g2, r, text, Theme.AMBER, m == selectedMachine);
                hotspots.add(new Hotspot(r,
                        m.getName() + " · " + m.getRunState().label() + " · 等待可用传送带", m));
                x += chipW + 6;
                drawn++;
            }
            for (Dispatcher d : idleDispatchers) {
                String text = d.getName() + " · " + d.getRunState().label();
                int chipW = fm.stringWidth(text) + 18;
                if (x + chipW > maxX) {
                    break;
                }
                Rectangle r = new Rectangle(x, y, chipW, 22);
                drawMiniChip(g2, r, text, Theme.BLUE, d == selectedDispatcher);
                hotspots.add(new Hotspot(r,
                        d.getName() + " · " + d.getRunState().label() + " · 等待有货的传送带", d));
                x += chipW + 6;
                drawn++;
            }
            if (drawn < total) {
                g2.setFont(Theme.font(Font.PLAIN, 11));
                g2.setColor(Theme.MUTED);
                g2.drawString("+" + (total - drawn), x + 2, y + 15);
            }
        }

        private void drawMiniChip(Graphics2D g2, Rectangle r, String text, Color tone, boolean selected) {
            g2.setColor(Theme.CARD);
            g2.fillRoundRect(r.x, r.y, r.width, r.height, 11, 11);
            g2.setStroke(new BasicStroke(selected ? 2f : 1.3f));
            g2.setColor(selected ? Theme.TEXT : Theme.alpha(tone, 190));
            g2.drawRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 11, 11);
            g2.setFont(Theme.font(Font.BOLD, 11));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(tone);
            g2.drawString(text, r.x + (r.width - fm.stringWidth(text)) / 2,
                    r.y + (r.height + fm.getAscent() - fm.getDescent()) / 2);
        }
    }

    // ======================== 右侧效率 + 播报 ========================

    private class SidePanel extends JPanel {

        SidePanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(SIDE_WIDTH, 10));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(0, 0, w, h, 18, 18);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, w - 1), Math.max(0, h - 1), 18, 18);

            int pad = 14;
            int innerW = w - pad * 2;
            g2.setFont(Theme.font(Font.BOLD, 14));
            g2.setColor(Theme.TEXT);
            g2.drawString("产线效率", pad, pad + 16);

            // 高度充足时保持完整布局；窗口较矮（小屏 / 最小尺寸）时压缩图表高度甚至让出图表区，
            // 优先保证「指标 + AI 参谋 + 事件播报」都看得见。
            int chartY = pad + 26;
            int cellH = 36;
            int gridY;
            if (h >= 410) {
                drawChart(g2, pad, chartY, innerW, 94);
                gridY = chartY + 94 + 10;
            } else if (h >= 370) {
                drawChart(g2, pad, chartY, innerW, 64);
                gridY = chartY + 64 + 8;
            } else {
                gridY = chartY;
            }

            int cellW = (innerW - 8) / 2;
            drawMetric(g2, pad, gridY, "平均队长", String.format(Locale.ROOT, "%.1f", avgQueue));
            drawMetric(g2, pad + cellW + 8, gridY, "平均带宽占用", Math.round(utilization * 100) + "%");
            drawMetric(g2, pad, gridY + cellH + 4, "满带时间比", Math.round(fullRatio * 100) + "%");
            drawMetric(g2, pad + cellW + 8, gridY + cellH + 4, "积压包裹",
                    String.valueOf(Math.max(0, SimulationMonitor.producedCount() - SimulationMonitor.consumedCount())));

            int diagY = gridY + cellH * 2 + (h >= 410 ? 16 : 8);
            drawDiagnosis(g2, pad, diagY, innerW, 86);

            int logTitleY = diagY + 86 + (h >= 410 ? 22 : 20);
            g2.setFont(Theme.font(Font.BOLD, 14));
            g2.setColor(Theme.TEXT);
            g2.drawString("事件播报", pad, logTitleY);

            int logsTop = logTitleY + 9;
            int rowH = 21;
            int rows = Math.max(0, (h - logsTop - pad) / rowH);
            drawLogs(g2, pad, logsTop, innerW, rows, rowH);

            g2.dispose();
        }

        private void drawChart(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(Theme.PANEL_2);
            g2.fillRoundRect(x, y, w, h, 12, 12);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(x, y, w, h, 12, 12);

            g2.setFont(Theme.font(Font.PLAIN, 11));
            g2.setColor(Theme.MUTED);
            g2.drawString("吞吐量（个/秒）", x + 10, y + 16);
            g2.setFont(Theme.mono(Font.BOLD, 15));
            g2.setColor(Theme.GREEN);
            String now = String.format(Locale.ROOT, "%.1f", tps);
            g2.drawString(now, x + w - 10 - g2.getFontMetrics().stringWidth(now), y + 18);

            int px = x + 10;
            int py = y + 28;
            int pw = w - 20;
            int ph = h - 40;
            if (pw <= 10 || ph <= 6) {
                return;
            }
            g2.setStroke(new BasicStroke(1f));
            g2.setColor(Theme.alpha(Theme.BORDER, 130));
            for (int i = 0; i <= 2; i++) {
                int gy = py + ph * i / 2;
                g2.drawLine(px, gy, px + pw, gy);
            }
            if (throughputHistory.isEmpty()) {
                g2.setFont(Theme.font(Font.PLAIN, 11));
                g2.setColor(Theme.MUTED);
                g2.drawString("采样中…", px + 4, py + ph / 2 + 4);
                return;
            }
            double maxV = 1.0;
            for (double v : throughputHistory) {
                if (v > maxV) {
                    maxV = v;
                }
            }
            double scale = maxV * 1.15;
            int n = throughputHistory.size();
            int step = Math.max(1, pw / 25);
            Path2D path = new Path2D.Double();
            int lastX = px;
            int lastY = py + ph;
            for (int i = 0; i < n; i++) {
                int pxi = px + pw - (n - 1 - i) * step;
                double v = throughputHistory.get(i);
                int pyi = py + ph - (int) Math.round(v / scale * ph);
                pyi = Math.max(py, Math.min(py + ph, pyi));
                if (i == 0) {
                    path.moveTo(pxi, pyi);
                } else {
                    path.lineTo(pxi, pyi);
                }
                lastX = pxi;
                lastY = pyi;
            }
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(Theme.GREEN);
            g2.draw(path);
            g2.fillOval(lastX - 3, lastY - 3, 6, 6);
        }

        private void drawMetric(Graphics2D g2, int x, int y, String label, String value) {
            g2.setFont(Theme.font(Font.PLAIN, 11));
            g2.setColor(Theme.MUTED);
            g2.drawString(label, x, y + 12);
            g2.setFont(Theme.mono(Font.BOLD, 15));
            g2.setColor(Theme.TEXT);
            g2.drawString(value, x, y + 30);
        }

        private void drawDiagnosis(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(Theme.PANEL_2);
            g2.fillRoundRect(x, y, w, h, 12, 12);
            g2.setColor(Theme.alpha(Theme.PURPLE, 220));
            g2.fillRoundRect(x, y + 4, 4, h - 8, 4, 4);
            g2.setFont(Theme.font(Font.BOLD, 11));
            g2.setColor(Theme.PURPLE);
            g2.drawString("AI 智能参谋", x + 12, y + 17);
            g2.setFont(Theme.font(Font.PLAIN, 12));
            g2.setColor(Theme.TEXT);
            drawWrapped(g2, diagnose(), x + 12, y + 34, w - 22, 15, 4);
        }

        private void drawLogs(Graphics2D g2, int x, int y, int w, int rows, int rowH) {
            if (rows <= 0) {
                return;
            }
            List<SimulationMonitor.LogEntry> all = SimulationMonitor.recentLogs(rows);
            if (all.isEmpty()) {
                g2.setFont(Theme.font(Font.PLAIN, 11));
                g2.setColor(Theme.MUTED);
                g2.drawString("暂无记录", x, y + 14);
                return;
            }
            int i = 0;
            for (int k = all.size() - 1; k >= 0 && i < rows; k--, i++) {
                SimulationMonitor.LogEntry entry = all.get(k);
                int ry = y + i * rowH;
                Color tone = categoryTone(entry.category);
                g2.setColor(tone);
                g2.fillOval(x + 2, ry + 5, 6, 6);

                g2.setFont(Theme.mono(Font.PLAIN, 11));
                g2.setColor(Theme.MUTED);
                g2.drawString(entry.clock, x + 14, ry + 12);

                g2.setFont(Theme.font(Font.PLAIN, 12));
                g2.setColor(Theme.TEXT);
                FontMetrics fm = g2.getFontMetrics();
                String msg = fitText(entry.message, fm, w - 68);
                g2.drawString(msg, x + 68, ry + 12);
            }
        }
    }

    // ======================== AI 参谋（离线预测 + 可选在线大模型）========================

    private void updateForecastLabel() {
        if (lblAiForecast == null) {
            return;
        }
        String text = "AI " + AiAdvisor.shortForecast(buildSnapshot());
        if (!text.equals(lblAiForecast.getText())) {
            lblAiForecast.setText(text);
        }
    }

    private void updateAiStatus() {
        if (lblAiStatus == null) {
            return;
        }
        if (aiConfig != null && aiConfig.isConfigured()) {
            lblAiStatus.setText(uiKeyActive ? "在线 AI 已就绪（界面 Key）" : "在线 AI 已就绪（环境变量）");
            lblAiStatus.setForeground(Theme.GREEN);
            lblAiStatus.setToolTipText("模型：" + aiConfig.model + "；端点：" + aiConfig.endpoint
                    + "；Key 只保存在本次运行的内存中，不写入磁盘、不写日志");
        } else {
            lblAiStatus.setText("离线参谋 · 未填 Key");
            lblAiStatus.setForeground(Theme.MUTED);
            lblAiStatus.setToolTipText("在「AI 顾问」旁填入 API Key 即可启用在线大模型（默认 DeepSeek 兼容接口；"
                    + "可用环境变量 FACTORY_AI_ENDPOINT / FACTORY_AI_MODEL 更换端点与模型）；"
                    + "不填则只用离线预测与「AI 调平」");
        }
    }

    /** Key 输入框变化时切换生效配置：填了 Key 走在线，清空则退回环境变量（或离线）。 */
    private void refreshAiConfig() {
        String typed = txtKey == null ? "" : new String(txtKey.getPassword()).trim();
        if (!typed.isEmpty()) {
            AiClient.Config cfg = AiClient.Config.fromUiKey(typed);
            if (cfg != null) {
                aiConfig = cfg;
                uiKeyActive = true;
            }
        } else {
            aiConfig = envAiConfig;
            uiKeyActive = false;
        }
        updateAiStatus();
    }

    /** 把滑块安全地设到新值（必须在 EDT 上触发 ChangeListener，静态字段才会同步更新）。 */
    private void setSliderValue(JSlider slider, int value) {
        if (slider == null) {
            return;
        }
        int v = Math.max(slider.getMinimum(), Math.min(slider.getMaximum(), value));
        if (SwingUtilities.isEventDispatchThread()) {
            slider.setValue(v);
        } else {
            try {
                SwingUtilities.invokeAndWait(() -> slider.setValue(v));
            } catch (Exception ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** 离线智能控制：按归因自动调滑块或增减单位，每次只动一步，日志可追溯。 */
    private void autoBalance() {
        AiAdvisor.Snapshot s = buildSnapshot();
        AiAdvisor.Forecast f = AiAdvisor.forecast(s);
        if (machines.isEmpty() && dispatchers.isEmpty()) {
            SimulationMonitor.log("ai", "AI 调平：新增机器 + 分发器");
            addMachineInternal();
            addDispatcherInternal();
        } else if (machines.isEmpty()) {
            SimulationMonitor.log("ai", "AI 调平：新增 1 台机器");
            addMachineInternal();
        } else if (dispatchers.isEmpty()) {
            SimulationMonitor.log("ai", "AI 调平：新增 1 个分发器");
            addDispatcherInternal();
        } else if ("采样中".equals(f.grade)) {
            SimulationMonitor.log("ai", "AI 调平：采样中，稍后再试");
        } else if ("消费端瓶颈".equals(f.grade) || "消费端吃紧".equals(f.grade)) {
            int old = Machine.MAX_CONSUMPTION_TIME;
            int next = Math.max(500, (int) Math.round(old * 0.65 / 50.0) * 50);
            if (next >= old) {
                if (dispatchers.size() < 6) {
                    SimulationMonitor.log("ai", "AI 调平：新增 1 个分发器");
                    addDispatcherInternal();
                } else {
                    SimulationMonitor.log("ai", "AI 调平：分发器已多，需人工检查");
                }
            } else {
                setSliderValue(sliderConsumption, next);
                SimulationMonitor.log("ai", "AI 调平：消费 " + old + "→" + next + " ms");
            }
        } else if ("产线偏空".equals(f.grade)) {
            int old = Machine.MAX_PRODUCTION_TIME;
            int next = Math.max(300, (int) Math.round(old * 0.70 / 50.0) * 50);
            if (next >= old) {
                if (machines.size() < Math.max(2, belts.length)) {
                    SimulationMonitor.log("ai", "AI 调平：新增 1 台机器");
                    addMachineInternal();
                } else {
                    SimulationMonitor.log("ai", "AI 调平：机器已多，需人工检查");
                }
            } else {
                setSliderValue(sliderProduction, next);
                SimulationMonitor.log("ai", "AI 调平：生产 " + old + "→" + next + " ms");
            }
        } else {
            SimulationMonitor.log("ai", "AI 调平：已平衡，无需调整");
        }
        updateAll();
    }

    /** 问 AI：配置了在线端点就走在线（后台线程），否则或失败时退回离线参谋；回答在独立对话框展示。 */
    private void askAi() {
        String question = txtAsk.getText() == null ? "" : txtAsk.getText().trim();
        if (question.isEmpty()) {
            question = "请诊断当前产线，并给出下一步具体建议。";
        }
        final String shownQuestion = question;
        AiAdvisor.Snapshot snap = buildSnapshot();
        final String offline = AiAdvisor.offlineAnswer(snap, shownQuestion);

        final AiClient.Config cfg = aiConfig;
        boolean online = cfg != null && cfg.isConfigured();
        if (online && aiBusy) {
            // 上一次在线请求还在进行中：忽略重复点击/连按回车，避免发出多个并发请求
            return;
        }
        final int seq = ++aiRequestSeq;
        if (!online) {
            if (btnAsk != null) {
                btnAsk.setEnabled(true);
            }
            updateAiStatus();
            showAiDialog(shownQuestion, offline,
                    "未填 Key（离线参谋）· 填入 Key 后可用在线 AI",
                    Theme.AMBER);
            return;
        }

        final List<String> logLines = new ArrayList<>();
        for (SimulationMonitor.LogEntry entry : SimulationMonitor.recentLogs(8)) {
            logLines.add(entry.clock + " " + entry.message);
        }
        final String systemPrompt = AiAdvisor.systemPrompt();
        final String userPrompt = AiAdvisor.buildUserPrompt(snap, shownQuestion, logLines);

        aiBusy = true;
        if (btnAsk != null) {
            btnAsk.setEnabled(false);
        }
        if (lblAiStatus != null) {
            lblAiStatus.setText("AI 思考中…");
            lblAiStatus.setForeground(Theme.AMBER);
        }

        new SwingWorker<AiClient.Result, Void>() {
            @Override
            protected AiClient.Result doInBackground() {
                return AiClient.ask(cfg, systemPrompt, userPrompt);
            }

            @Override
            protected void done() {
                aiBusy = false;
                if (btnAsk != null) {
                    btnAsk.setEnabled(true);
                }
                updateAiStatus();
                AiClient.Result result;
                try {
                    result = get();
                } catch (Exception ex) {
                    result = AiClient.Result.fail("后台任务异常：" + ex.getClass().getSimpleName(), 0);
                }
                if (seq != aiRequestSeq) {
                    // 期间已经发起了更新的问答（例如清空 Key 后用离线回答）：丢弃这次过期结果
                    return;
                }
                if (result.ok) {
                    showAiDialog(shownQuestion, result.answer,
                            "在线 AI（" + cfg.model + "）· 耗时 " + result.elapsedMs + " ms",
                            Theme.GREEN);
                } else {
                    showAiDialog(shownQuestion, offline,
                            "在线 AI 不可用（" + clipText(result.error, 16) + "）· 已用离线参谋",
                            Theme.AMBER);
                }
            }
        }.execute();
    }

    private static String clipText(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        String t = text.replaceAll("\\s+", " ").trim();
        return t.length() <= maxChars ? t : t.substring(0, maxChars) + "…";
    }

    private void showAiDialog(String question, String answer, String source, Color tone) {
        if (aiDialog != null) {
            aiDialog.dispose();
        }
        final JDialog dlg = new JDialog(this, "AI 参谋 · 诊断问答", false);
        aiDialog = dlg;

        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBackground(Theme.PANEL);
        content.setBorder(new EmptyBorder(14, 16, 12, 16));

        JPanel head = new JPanel(new BorderLayout(0, 4));
        head.setOpaque(false);
        JLabel title = new JLabel("AI 回答");
        title.setFont(Theme.font(Font.BOLD, 14));
        title.setForeground(Theme.TEXT);
        JLabel q = new JLabel("问：" + clipText(question, 34));
        q.setFont(Theme.font(Font.PLAIN, 12));
        q.setForeground(Theme.MUTED);
        head.add(title, BorderLayout.NORTH);
        head.add(q, BorderLayout.SOUTH);
        content.add(head, BorderLayout.NORTH);

        JTextArea area = new JTextArea(answer);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(Theme.font(Font.PLAIN, 13));
        area.setForeground(Theme.TEXT);
        area.setBackground(Theme.PANEL_2);
        area.setCaretColor(Theme.TEXT);
        area.setBorder(new EmptyBorder(10, 10, 10, 10));
        area.setCaretPosition(0);

        JScrollPane scroll = new JScrollPane(area);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1, true));
        scroll.getViewport().setBackground(Theme.PANEL_2);
        content.add(scroll, BorderLayout.CENTER);

        JPanel foot = new JPanel(new BorderLayout(8, 0));
        foot.setOpaque(false);
        JLabel src = new JLabel(clipText(source, 40));
        src.setFont(Theme.font(Font.PLAIN, 11));
        src.setForeground(tone);
        src.setToolTipText(source);
        GameButton close = new GameButton("关闭", Theme.PANEL_2, Theme.TEXT, Theme.BORDER);
        close.addActionListener(e -> dlg.dispose());
        foot.add(src, BorderLayout.CENTER);
        foot.add(close, BorderLayout.EAST);
        content.add(foot, BorderLayout.SOUTH);

        dlg.setContentPane(content);
        dlg.setSize(560, 390);
        dlg.setLocationRelativeTo(this);
        dlg.setVisible(true);
    }

    private class AiBarPanel extends JPanel {

        AiBarPanel() {
            setOpaque(false);
            setLayout(new BorderLayout(8, 0));
            setBorder(new EmptyBorder(7, 14, 7, 14));
            setPreferredSize(new Dimension(0, 58));

            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
            left.setOpaque(false);
            btnAutoBalance = new GameButton("AI 调平", Theme.PURPLE, Theme.BG,
                    Theme.mix(Theme.PURPLE, Color.WHITE, 0.25));
            btnAutoBalance.setToolTipText("离线智能控制：按瓶颈自动调节滑块或增减单位，每次只动一步并写入播报");
            btnAutoBalance.addActionListener(e -> autoBalance());
            lblAiForecast = new JLabel("AI 预测：采样中…");
            lblAiForecast.setFont(Theme.font(Font.PLAIN, 12));
            lblAiForecast.setForeground(Theme.MUTED);
            left.add(btnAutoBalance);
            left.add(lblAiForecast);
            add(left, BorderLayout.WEST);

            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
            right.setOpaque(false);
            JLabel lblAi = new JLabel("AI 顾问");
            lblAi.setFont(Theme.font(Font.BOLD, 12));
            lblAi.setForeground(Theme.TEAL);

            txtAsk = new JTextField(11);
            txtAsk.setFont(Theme.font(Font.PLAIN, 12));
            txtAsk.setBackground(Theme.PANEL_2);
            txtAsk.setForeground(Theme.TEXT);
            txtAsk.setCaretColor(Theme.TEXT);
            txtAsk.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                    new EmptyBorder(4, 8, 4, 8)));
            txtAsk.setToolTipText("输入问题（回车提交），例如：为什么 1 号带总满？未填 Key 时用离线参谋回答");
            txtAsk.getAccessibleContext().setAccessibleName("AI 顾问问题输入框");
            txtAsk.addActionListener(e -> askAi());

            JLabel lblKey = new JLabel("Key");
            lblKey.setFont(Theme.font(Font.PLAIN, 11));
            lblKey.setForeground(Theme.MUTED);

            txtKey = new JPasswordField(12);
            txtKey.setFont(Theme.font(Font.PLAIN, 12));
            txtKey.setBackground(Theme.PANEL_2);
            txtKey.setForeground(Theme.TEXT);
            txtKey.setCaretColor(Theme.TEXT);
            txtKey.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                    new EmptyBorder(4, 8, 4, 8)));
            txtKey.setToolTipText("填入 API Key 即启用在线 AI（回车直接发问）；留空只用离线参谋。Key 只在内存中使用，不写盘、不写日志");
            txtKey.getAccessibleContext().setAccessibleName("AI 顾问 Key 输入框");
            txtKey.addActionListener(e -> askAi());
            txtKey.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    refreshAiConfig();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    refreshAiConfig();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    refreshAiConfig();
                }
            });

            btnAsk = new GameButton("问 AI", Theme.TEAL, Theme.BG,
                    Theme.mix(Theme.TEAL, Color.WHITE, 0.25));
            btnAsk.setToolTipText("向 AI 顾问提问；填入 Key（或配置环境变量）则联网回答，否则自动用离线智能参谋");
            btnAsk.addActionListener(e -> askAi());

            lblAiStatus = new JLabel();
            lblAiStatus.setFont(Theme.font(Font.PLAIN, 11));

            right.add(lblAi);
            right.add(txtAsk);
            right.add(lblKey);
            right.add(txtKey);
            right.add(btnAsk);
            right.add(lblAiStatus);
            add(right, BorderLayout.EAST);

            refreshAiConfig();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, getWidth() - 1), Math.max(0, getHeight() - 1), 18, 18);
            g2.dispose();
        }
    }

    // ======================== 底部控制台 ========================

    private class DeckPanel extends JPanel {

        DeckPanel() {
            setOpaque(false);
            setLayout(new BorderLayout(0, 0));
            setBorder(new EmptyBorder(9, 14, 9, 14));
            setPreferredSize(new Dimension(0, 88));

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 5));
            buttons.setOpaque(false);
            GameButton addMachine = new GameButton("＋ 机器", Theme.GREEN, Theme.BG,
                    Theme.mix(Theme.GREEN, Color.WHITE, 0.25));
            GameButton addDispatcher = new GameButton("＋ 分发器", Theme.AMBER, Theme.BG,
                    Theme.mix(Theme.AMBER, Color.WHITE, 0.25));
            GameButton removeMachine = new GameButton("－ 机器", Theme.PANEL_2, Theme.TEXT, Theme.BORDER);
            GameButton removeDispatcher = new GameButton("－ 分发器", Theme.PANEL_2, Theme.TEXT, Theme.BORDER);
            btnPause = new GameButton("暂停", Theme.PANEL_2, Theme.TEXT, Theme.AMBER);

            addMachine.setToolTipText("创建一台机器并启动线程");
            addDispatcher.setToolTipText("创建一个分发器并启动线程");
            removeMachine.setToolTipText("删除选中的机器；未选中时删除最后创建的一台");
            removeDispatcher.setToolTipText("删除选中的分发器；未选中时删除最后创建的一个");

            addMachine.addActionListener(e -> addMachineInternal());
            addDispatcher.addActionListener(e -> addDispatcherInternal());
            removeMachine.addActionListener(e -> removeMachine());
            removeDispatcher.addActionListener(e -> removeDispatcher());
            btnPause.addActionListener(e -> togglePause());

            buttons.add(addMachine);
            buttons.add(addDispatcher);
            buttons.add(removeMachine);
            buttons.add(removeDispatcher);
            buttons.add(btnPause);
            add(buttons, BorderLayout.WEST);

            JPanel sliders = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
            sliders.setOpaque(false);

            sliderProduction = new JSlider(300, 1800, clamp(Machine.MAX_PRODUCTION_TIME, 300, 1800));
            sliderConsumption = new JSlider(500, 2600, clamp(Machine.MAX_CONSUMPTION_TIME, 500, 2600));
            lblProductionVal = new JLabel(sliderProduction.getValue() + " ms");
            lblConsumptionVal = new JLabel(sliderConsumption.getValue() + " ms");

            sliderProduction.addChangeListener(e -> {
                int v = sliderProduction.getValue();
                Machine.MAX_PRODUCTION_TIME = v;
                lblProductionVal.setText(v + " ms");
            });
            sliderConsumption.addChangeListener(e -> {
                int v = sliderConsumption.getValue();
                Machine.MAX_CONSUMPTION_TIME = v;
                lblConsumptionVal.setText(v + " ms");
            });

            sliders.add(buildSliderGroup("最大生产时间", sliderProduction, lblProductionVal, Theme.AMBER));
            sliders.add(buildSliderGroup("最大消费时间", sliderConsumption, lblConsumptionVal, Theme.BLUE));
            add(sliders, BorderLayout.EAST);

            getAccessibleContext().setAccessibleName("控制台");
        }

        private JPanel buildSliderGroup(String title, JSlider slider, JLabel valueLabel, Color tone) {
            JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            panel.setOpaque(false);
            panel.setBorder(BorderFactory.createTitledBorder(
                    BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                    title, TitledBorder.LEADING, TitledBorder.TOP,
                    Theme.font(Font.BOLD, 12), Theme.MUTED));

            slider.setOpaque(false);
            slider.setUI(new FlatSliderUI(slider, Theme.PANEL_2, tone, tone));
            slider.setPreferredSize(new Dimension(136, 28));
            slider.setFocusable(false);
            slider.setToolTipText(title + "（拖动即时生效）");

            valueLabel.setFont(Theme.mono(Font.BOLD, 12));
            valueLabel.setForeground(Theme.TEXT);
            valueLabel.setPreferredSize(new Dimension(56, 20));
            valueLabel.setHorizontalAlignment(JLabel.LEFT);

            panel.add(slider);
            panel.add(valueLabel);
            return panel;
        }

        private int clamp(int value, int min, int max) {
            return Math.max(min, Math.min(max, value));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            gg(g2);
            g2.setColor(Theme.PANEL);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 18, 18);
            g2.setColor(Theme.BORDER);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, Math.max(0, getWidth() - 1), Math.max(0, getHeight() - 1), 18, 18);
            g2.dispose();
        }
    }
}
