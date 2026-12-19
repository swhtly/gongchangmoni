package factory;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 模型层自检（不依赖 JUnit，任何装了 JDK 的机器都能跑）：
 *   java -cp out factory.FactorySimulator --selftest
 * 覆盖：Parcel 比较/命名/消费、ConveyorBelt 各类连接与装卸规则、优先队列顺序、
 *       Machine / Dispatcher 线程联调与停机清理。
 */
public final class SelfTest {

    private static int passed = 0;
    private static final List<String> failures = new ArrayList<>();

    private SelfTest() {
    }

    public static int run() {
        passed = 0;
        failures.clear();

        final int oldMinProd = Machine.MIN_PRODUCTION_TIME;
        final int oldMaxProd = Machine.MAX_PRODUCTION_TIME;
        final int oldMinCons = Machine.MIN_CONSUMPTION_TIME;
        final int oldMaxCons = Machine.MAX_CONSUMPTION_TIME;

        SimulationControl.setPaused(false);
        SimulationMonitor.reset();
        try {
            testParcelBasics();
            testBeltRules();
            testQueueOrdering();
            testThreads();
            testAi();
        } catch (Throwable t) {
            failures.add("Unexpected exception: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimulationControl.setPaused(false);
            Machine.MIN_PRODUCTION_TIME = oldMinProd;
            Machine.MAX_PRODUCTION_TIME = oldMaxProd;
            Machine.MIN_CONSUMPTION_TIME = oldMinCons;
            Machine.MAX_CONSUMPTION_TIME = oldMaxCons;
            SimulationMonitor.reset();
        }

        System.out.println();
        if (!failures.isEmpty()) {
            for (String f : failures) {
                System.out.println("[FAIL] " + f);
            }
        }
        if (failures.isEmpty()) {
            System.out.println("ALL " + passed + " CHECKS PASSED");
            return 0;
        }
        System.out.println(passed + " passed, " + failures.size() + " failed");
        return 1;
    }

    private static void check(boolean condition, String name) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + name);
        } else {
            failures.add(name);
            System.out.println("[FAIL] " + name);
        }
    }

    private static void testParcelBasics() throws Exception {
        System.out.println("== Parcel ==");
        Parcel<Character> p2 = new Parcel<>('A', Color.RED, 30, 2);
        Thread.sleep(3);
        Parcel<Character> p2Later = new Parcel<>('C', Color.GREEN, 30, 2);
        Parcel<Character> p1 = new Parcel<>('B', Color.BLUE, 30, 1);

        check(p1.compareTo(p2) < 0, "compareTo: smaller priority comes first");
        check(p2.compareTo(p1) > 0, "compareTo: larger priority comes later");
        check(p2.compareTo(p2Later) < 0, "compareTo: equal priority -> earlier timestamp first");
        check(p2Later.compareTo(p2) > 0, "compareTo: equal priority -> later timestamp later");
        check("A(2)".equals(p2.toString()), "toString formats as element(priority)");

        long t0 = System.nanoTime();
        new Parcel<>('X', Color.BLACK, 45, 1).consume();
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
        check(elapsedMs >= 35, "consume sleeps for about consumeTime ms");

        // 暂停开关：暂停期间 consume 不计入睡眠时间，可被 interrupt 唤醒
        SimulationControl.setPaused(true);
        final boolean[] interrupted = {false};
        Thread sleeper = new Thread(() -> {
            try {
                new Parcel<>('Y', Color.BLACK, 30, 1).consume();
            } catch (InterruptedException e) {
                interrupted[0] = true;
            }
        });
        sleeper.start();
        Thread.sleep(120);
        boolean pausedHeld = sleeper.isAlive();
        sleeper.interrupt();
        sleeper.join(1000);
        SimulationControl.setPaused(false);
        check(pausedHeld && interrupted[0], "consume() respects pause and wakes on interrupt");
    }

    private static void testBeltRules() {
        System.out.println("== ConveyorBelt ==");
        ConveyorBelt standard = new ConveyorBelt();
        check(standard.getMaxCapacity() == 10, "default capacity is 10");
        check(standard.isEmpty() && !standard.isFull(), "new belt is empty and not full");

        ConveyorBelt belt = new ConveyorBelt(2);
        ConveyorBelt[] belts = {belt};
        Machine m1 = new Machine("T-M1", belts);
        Machine m2 = new Machine("T-M2", belts);
        Dispatcher d1 = new Dispatcher("T-D1", belts);
        Dispatcher d2 = new Dispatcher("T-D2", belts);
        Parcel<Character> pA = new Parcel<>('A', Color.RED, 10, 2);
        Parcel<Character> pB = new Parcel<>('B', Color.BLUE, 10, 1);
        Parcel<Character> pC = new Parcel<>('C', Color.GREEN, 10, 3);

        check(!belt.connectMachine(null), "connectMachine(null) rejected");
        check(!belt.connectDispatcher(d1), "dispatcher cannot connect to empty belt");
        check(belt.connectMachine(m1), "machine connects to non-full free belt");
        check(!belt.connectMachine(m2), "second machine rejected while belt is occupied");
        check(!belt.postParcel(pA, m2), "unconnected machine cannot post parcel");
        check(belt.postParcel(pA, m1), "connected machine posts parcel");
        check(belt.postParcel(pB, m1), "connected machine posts second parcel");
        check(belt.isFull() && belt.size() == 2, "belt is full at capacity 2");
        check(!belt.postParcel(pC, m1), "post rejected when belt is full");

        check(belt.disconnectMachine(m1), "disconnectMachine returns true for connected machine");
        check(!belt.disconnectMachine(m1), "disconnectMachine twice returns false");
        check(!belt.connectMachine(m2), "machine rejected when belt is full");
        check(!belt.connectDispatcher(null), "connectDispatcher(null) rejected");
        check(belt.connectDispatcher(d1), "dispatcher connects to non-empty free belt");
        check(!belt.connectDispatcher(d2), "second dispatcher rejected while belt is occupied");
        check(belt.getFirstParcel(d1) == pB, "getFirstParcel returns head without removing");
        check(belt.getFirstParcel(d2) == null, "unconnected dispatcher cannot peek parcel");
        check(belt.retrieveParcel(d2) == null, "unconnected dispatcher cannot retrieve parcel");
        Parcel<?> taken = belt.retrieveParcel(d1);
        check(taken == pB && belt.size() == 1, "retrieveParcel removes head and keeps the rest");
        check(belt.getFirstParcel(d1) == pA, "after retrieve, next head is exposed");
        check(belt.disconnectDispatcher(d1), "disconnectDispatcher returns true");
        check(!belt.disconnectDispatcher(d1), "disconnectDispatcher twice returns false");
        check(belt.connectMachine(m2), "machine connects after space and lock are freed");
        check(!belt.connectMachine(m1), "another machine still rejected while occupied");
        check(belt.connectDispatcher(d2), "another dispatcher connects after previous disconnected");

        // 清空后分发器不能再连
        check(belt.retrieveParcel(d2) == pA, "retrieve last parcel");
        belt.disconnectDispatcher(d2);
        belt.disconnectMachine(m2);
        check(belt.isEmpty() && !belt.connectDispatcher(d2), "empty belt rejects dispatcher again");
        standard.disconnectMachine(null);
    }

    private static void testQueueOrdering() throws Exception {
        System.out.println("== PriorityQueue ordering ==");
        ConveyorBelt belt = new ConveyorBelt(5);
        ConveyorBelt[] belts = {belt};
        Machine m = new Machine("T-Q", belts);
        belt.connectMachine(m);

        Parcel<Character> q3 = new Parcel<>('C', Color.BLACK, 1, 3);
        Thread.sleep(2);
        Parcel<Character> q1a = new Parcel<>('A', Color.BLACK, 1, 1);
        Thread.sleep(2);
        Parcel<Character> q2 = new Parcel<>('B', Color.BLACK, 1, 2);
        Thread.sleep(2);
        Parcel<Character> q1b = new Parcel<>('D', Color.BLACK, 1, 1);

        belt.postParcel(q3, m);
        belt.postParcel(q1a, m);
        belt.postParcel(q2, m);
        belt.postParcel(q1b, m);
        List<Parcel<?>> snapshot = belt.snapshot();
        boolean ordered = snapshot.size() == 4
                && snapshot.get(0) == q1a && snapshot.get(1) == q1b
                && snapshot.get(2) == q2 && snapshot.get(3) == q3;
        check(ordered, "snapshot order: priority asc, then timestamp asc");
        Dispatcher probe = new Dispatcher("T-Q-D", belts);
        belt.disconnectMachine(m);
        boolean connected = belt.connectDispatcher(probe);
        check(connected && belt.getFirstParcel(probe) == q1a,
                "queue head is the smallest priority / earliest parcel");
        belt.disconnectDispatcher(probe);
    }

    private static void testThreads() throws Exception {
        System.out.println("== Threads (Machine / Dispatcher) ==");
        Machine.MIN_PRODUCTION_TIME = 10;
        Machine.MAX_PRODUCTION_TIME = 25;
        Machine.MIN_CONSUMPTION_TIME = 15;
        Machine.MAX_CONSUMPTION_TIME = 30;
        SimulationMonitor.reset();

        ConveyorBelt belt = new ConveyorBelt(5);
        ConveyorBelt[] belts = {belt};
        Machine machine = new Machine("T-Thread-M", belts);
        machine.start();

        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline && SimulationMonitor.producedCount() < 5) {
            Thread.sleep(10);
        }
        check(SimulationMonitor.producedCount() >= 5, "machine thread produces parcels until belt is full");

        deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline && belt.getConnectedMachine() != null) {
            Thread.sleep(5);
        }
        check(belt.isFull() && belt.size() == 5, "belt holds exactly 5 parcels");
        check(belt.getConnectedMachine() == null, "machine disconnects once belt is full");

        int producedAtFull = SimulationMonitor.producedCount();
        Thread.sleep(90);
        check(SimulationMonitor.producedCount() == producedAtFull,
                "machine produces nothing while all belts are full");

        Dispatcher dispatcher = new Dispatcher("T-Thread-D", belts);
        dispatcher.start();
        deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline && SimulationMonitor.consumedCount() < 2) {
            Thread.sleep(10);
        }
        check(SimulationMonitor.consumedCount() >= 2, "dispatcher thread consumes parcels");

        deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline && SimulationMonitor.producedCount() <= producedAtFull) {
            Thread.sleep(10);
        }
        check(SimulationMonitor.producedCount() > producedAtFull,
                "machine resumes production after belt has space");

        machine.stopRunning();
        dispatcher.stopRunning();
        machine.join(1500);
        dispatcher.join(1500);
        check(!machine.isAlive(), "machine thread stops promptly after stopRunning()");
        check(!dispatcher.isAlive(), "dispatcher thread stops promptly after stopRunning()");
        check(belt.getConnectedMachine() == null && belt.getConnectedDispatcher() == null,
                "belt connections are cleaned up after stop");
        check(SimulationMonitor.recentLogs(200).size() > 0, "monitor recorded event logs");
    }

    private static void testAi() {
        System.out.println("== AI advisor & client ==");
        List<Double> consFlat = Arrays.asList(1.0, 1.0, 1.0, 1.0, 1.0, 1.0);
        List<Double> prodHigh = Arrays.asList(2.0, 2.0, 2.0, 2.0, 2.0, 2.0);

        AiAdvisor.Snapshot bottleneck = new AiAdvisor.Snapshot(2, 2, 4, 10,
                30, 20, 10, 10, 6.0, 0.35, 0.40, 2, 14, 1.0, 900, 1400, consFlat, prodHigh);
        AiAdvisor.Forecast f1 = AiAdvisor.forecast(bottleneck);
        check("消费端瓶颈".equals(f1.grade), "AI forecast: high full ratio attributes consumption bottleneck");
        check(Math.abs(f1.netRate - 1.0) < 1e-6 && f1.backlogIn5s >= 14.99 && f1.backlogIn5s <= 15.01,
                "AI forecast: net rate and 5s backlog extrapolated from samples");
        check(AiAdvisor.diagnose(bottleneck).contains("消费端瓶颈"), "AI diagnose mentions consumption bottleneck");

        AiAdvisor.Snapshot balanced = new AiAdvisor.Snapshot(2, 2, 4, 10,
                20, 19, 1, 10, 4.0, 0.20, 0.05, 0, 4, 1.8, 900, 1400, consFlat, consFlat);
        check("供需基本平衡".equals(AiAdvisor.forecast(balanced).grade),
                "AI forecast: mid utilization with low full ratio is balanced");
        check(AiAdvisor.diagnose(balanced).contains("供需基本平衡"), "AI diagnose mentions balanced");

        AiAdvisor.Snapshot empty = new AiAdvisor.Snapshot(0, 0, 4, 10,
                0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 900, 1400,
                new ArrayList<>(), new ArrayList<>());
        check("未运行".equals(AiAdvisor.forecast(empty).grade), "AI forecast: no units reports not running");
        check(AiAdvisor.diagnose(empty).contains("没有运行中的单位"), "AI diagnose: empty guidance");

        AiAdvisor.Snapshot idle = new AiAdvisor.Snapshot(1, 1, 4, 10,
                5, 5, 0, 10, 0.5, 0.05, 0.0, 0, 1, 0.4, 900, 1400,
                Arrays.asList(0.4, 0.4, 0.4, 0.4), Arrays.asList(0.4, 0.4, 0.4, 0.4));
        check("产线偏空".equals(AiAdvisor.forecast(idle).grade), "AI forecast: low utilization with steady rates reports idle line");

        AiAdvisor.Snapshot strained = new AiAdvisor.Snapshot(2, 2, 4, 10,
                18, 7, 11, 10, 3.5, 0.09, 0.0, 0, 4, 1.6, 900, 1400,
                Arrays.asList(1.6, 1.6, 1.6, 1.6, 1.6, 1.6), Arrays.asList(3.5, 3.5, 3.5, 3.5, 3.5, 3.5));
        check("消费端吃紧".equals(AiAdvisor.forecast(strained).grade),
                "AI forecast: low utilization but production > consumption reports strained consumption");
        check(AiAdvisor.diagnose(strained).contains("加分发器") && !AiAdvisor.diagnose(strained).contains("加机器"),
                "AI diagnose: strained line advises dispatchers, not machines");

        AiAdvisor.Snapshot liveFull = new AiAdvisor.Snapshot(2, 2, 4, 10,
                76, 35, 41, 30, 12.9, 0.32, 0.23, 4, 40, 1.5, 300, 2600,
                Arrays.asList(1.5, 1.5, 1.5, 1.5, 1.5, 1.5), Arrays.asList(2.0, 2.0, 2.0, 2.0, 2.0, 2.0));
        check("消费端瓶颈".equals(AiAdvisor.forecast(liveFull).grade),
                "AI forecast: live full belts override lagging cumulative full ratio");
        check(AiAdvisor.diagnose(liveFull).contains("4/4 条带满"),
                "AI diagnose reports live full belt count");

        AiAdvisor.Snapshot drifting = new AiAdvisor.Snapshot(2, 2, 4, 10,
                33, 17, 16, 10, 5.7, 0.14, 0.0, 0, 12, 2.0, 900, 1400,
                Arrays.asList(1.0, 1.0, 1.0, 1.0, 1.0, 1.0), Arrays.asList(3.4, 3.4, 3.4, 3.4, 3.4, 3.4));
        check("消费端吃紧".equals(AiAdvisor.forecast(drifting).grade),
                "AI forecast: positive net rate with mid utilization reports strained consumption");
        AiAdvisor.Snapshot draining = new AiAdvisor.Snapshot(2, 2, 4, 10,
                20, 24, 0, 10, 4.0, 0.20, 0.0, 0, 6, 3.0, 900, 1400,
                Arrays.asList(3.0, 3.0, 3.0, 3.0, 3.0, 3.0), Arrays.asList(1.8, 1.8, 1.8, 1.8, 1.8, 1.8));
        check("产线偏空".equals(AiAdvisor.forecast(draining).grade),
                "AI forecast: negative net rate reports idle production line");

        String off = AiAdvisor.offlineAnswer(bottleneck, "为什么总堵？");
        check(off.contains("离线") && off.contains("为什么总堵") && off.contains("最大消费时间"),
                "AI offline answer carries diagnosis, advice and the user question");

        AiAdvisor.Snapshot consAtFloor = new AiAdvisor.Snapshot(2, 2, 4, 10,
                30, 20, 10, 10, 6.0, 0.35, 0.40, 2, 14, 1.0, 900, 500, consFlat, prodHigh);
        String consAdvice = AiAdvisor.offlineAnswer(consAtFloor, "");
        check(consAdvice.contains("已是下限定值 500 ms") && consAdvice.contains("增加分发器")
                        && !consAdvice.contains("调低到约 500 ms"),
                "AI advice: consumption time at lower bound suggests more dispatchers instead of lowering again");
        AiAdvisor.Snapshot prodAtFloor = new AiAdvisor.Snapshot(2, 2, 4, 10,
                5, 5, 0, 10, 0.5, 0.05, 0.0, 0, 1, 0.4, 300, 1400,
                Arrays.asList(0.4, 0.4, 0.4, 0.4), Arrays.asList(0.4, 0.4, 0.4, 0.4));
        String prodAdvice = AiAdvisor.offlineAnswer(prodAtFloor, "");
        check(prodAdvice.contains("已是下限定值 300 ms") && prodAdvice.contains("增加机器")
                        && !prodAdvice.contains("调低到约 300 ms"),
                "AI advice: production time at lower bound suggests more machines instead of lowering again");
        check(AiAdvisor.shortForecast(bottleneck).startsWith("预测：") && AiAdvisor.shortForecast(bottleneck).contains("积压"),
                "AI short forecast has prediction line");

        String prompt = AiAdvisor.buildUserPrompt(bottleneck, "怎么调？",
                Arrays.asList("10:00:01 M1 产出 A(1)", "10:00:02 D1 取走 A(1)"));
        check(prompt.contains("机器 2 台") && prompt.contains("怎么调？") && prompt.contains("M1 产出"),
                "AI prompt includes snapshot, recent events and the question");
        check(AiAdvisor.systemPrompt().contains("120") && AiAdvisor.systemPrompt().contains("只能给建议"),
                "AI system prompt limits length and forbids state edits");

        AiClient.Config unconf = new AiClient.Config("", "", "");
        check(!unconf.isConfigured(), "AI client: blank config reports not configured");
        check(!AiClient.ask(unconf, "s", "u").ok, "AI client: unconfigured ask fails safely without network");
        check("https://api.example.com/v1/chat/completions"
                        .equals(AiClient.normalizeEndpoint("https://api.example.com/v1/")),
                "AI client: normalizes /v1 base URL to /v1/chat/completions");
        check("https://api.example.com/v1/chat/completions"
                        .equals(AiClient.normalizeEndpoint("https://api.example.com/v1/chat/completions")),
                "AI client: keeps full endpoint unchanged");

        AiClient.Config uiCfg = AiClient.Config.fromUiKey("  sk-ui-test  ");
        check(uiCfg != null && uiCfg.isConfigured(), "AI config: UI key alone enables online AI");
        check("sk-ui-test".equals(uiCfg.apiKey) && uiCfg.endpoint.endsWith("/chat/completions")
                        && uiCfg.model != null && !uiCfg.model.isEmpty(),
                "AI config: UI key trimmed, endpoint normalized and model filled");
        check(AiClient.Config.fromUiKey("   ") == null && AiClient.Config.fromUiKey(null) == null,
                "AI config: blank UI key means offline only");

        String quoted = AiClient.jsonQuote("说\"堵\"\\\n尾");
        check(quoted.startsWith("\"") && quoted.endsWith("\"")
                        && quoted.contains("\\\"") && quoted.contains("\\\\") && quoted.contains("\\n"),
                "AI client: JSON escaping handles quotes, backslash and newline");

        String response = "{\"id\":\"x\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
                + "\"content\":\"建议加分发器\\n并调低\\\"最大消费时间\\\"\"}}]}";
        check("建议加分发器\n并调低\"最大消费时间\"".equals(AiClient.extractContent(response)),
                "AI client: parses OpenAI-compatible content with escaped chars");
        check(AiClient.extractContent("{\"choices\":[{\"message\":{\"content\":null}}]}") == null,
                "AI client: null content yields null (game falls back to offline)");
        check(AiClient.extractContent("{\"error\":{\"message\":\"bad key\"}}") == null,
                "AI client: error payload yields null");
        check("工厂".equals(AiClient.parseJsonString("\"\\u5de5\\u5382\"", 0)),
                "AI client: decodes \\uXXXX escapes");
    }
}
