package factory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 离线智能参谋（纯 JDK、无需联网、无需第三方库）。
 *
 * 三件事：
 *  1. 趋势预测：用最近若干个 0.5 秒采样点估算生产/消费速率，外推 5 秒后的积压量；
 *  2. 瓶颈归因：按满带占比、带宽占用给出「消费端瓶颈 / 产线偏空 / 供需基本平衡」；
 *  3. 给具体动作：增加/减少哪类单位、把哪个滑块调到多少毫秒，以及给在线大模型的 prompt 构造。
 *
 * 所有给出的数字都来自传入的快照，不做假数据；没把握时明确说「采样中 / 未运行」。
 */
public final class AiAdvisor {

    private AiAdvisor() {
    }

    /** 供预测与问答使用的只读快照。 */
    public static final class Snapshot {
        public final int machines;
        public final int dispatchers;
        public final int beltCount;
        public final int beltCapacity;
        public final int produced;
        public final int consumed;
        public final int backlog;
        public final int samples;
        public final double avgQueue;
        public final double utilization;
        public final double fullRatio;
        /** 当前实时满着的传送带条数（不受采样滞后影响）。 */
        public final int liveFullBelts;
        /** 当前实时所有传送带上的包裹总数。 */
        public final int liveQueueTotal;
        public final double tps;
        public final int maxProductionTime;
        public final int maxConsumptionTime;
        /** 最近每个采样窗口的消费速率（个/秒），0.5 秒/点。 */
        public final List<Double> consumedHistory;
        /** 最近每个采样窗口的生产速率（个/秒），0.5 秒/点。 */
        public final List<Double> producedHistory;

        public Snapshot(int machines, int dispatchers, int beltCount, int beltCapacity,
                        int produced, int consumed, int backlog, int samples,
                        double avgQueue, double utilization, double fullRatio,
                        int liveFullBelts, int liveQueueTotal, double tps,
                        int maxProductionTime, int maxConsumptionTime,
                        List<Double> consumedHistory, List<Double> producedHistory) {
            this.machines = machines;
            this.dispatchers = dispatchers;
            this.beltCount = beltCount;
            this.beltCapacity = beltCapacity;
            this.produced = produced;
            this.consumed = consumed;
            this.backlog = Math.max(0, backlog);
            this.samples = samples;
            this.avgQueue = avgQueue;
            this.utilization = utilization;
            this.fullRatio = fullRatio;
            this.liveFullBelts = Math.max(0, liveFullBelts);
            this.liveQueueTotal = Math.max(0, liveQueueTotal);
            this.tps = tps;
            this.maxProductionTime = maxProductionTime;
            this.maxConsumptionTime = maxConsumptionTime;
            this.consumedHistory = consumedHistory == null
                    ? Collections.emptyList() : new ArrayList<>(consumedHistory);
            this.producedHistory = producedHistory == null
                    ? Collections.emptyList() : new ArrayList<>(producedHistory);
        }
    }

    /** 预测结果。 */
    public static final class Forecast {
        /** 最近采样平均生产速率（个/秒）。 */
        public final double prodRate;
        /** 最近采样平均消费速率（个/秒）。 */
        public final double consRate;
        /** 预计未来 5 秒的平均吞吐（个/秒）。 */
        public final double expectedTps;
        /** 生产速率 - 消费速率（个/秒）。 */
        public final double netRate;
        /** 5 秒后的积压估计（不小于 0）。 */
        public final double backlogIn5s;
        /** 吞吐趋势：上升 / 下降 / 持平。 */
        public final String trend;
        /** 归因等级：未运行 / 采样中 / 等待生产 / 等待消费 / 消费端瓶颈 / 消费端吃紧 / 产线偏空 / 供需基本平衡。 */
        public final String grade;

        Forecast(double prodRate, double consRate, double expectedTps, double netRate,
                 double backlogIn5s, String trend, String grade) {
            this.prodRate = prodRate;
            this.consRate = consRate;
            this.expectedTps = expectedTps;
            this.netRate = netRate;
            this.backlogIn5s = backlogIn5s;
            this.trend = trend;
            this.grade = grade;
        }
    }

    private static double meanLast(List<Double> values, int n) {
        if (values == null || values.isEmpty()) {
            return 0;
        }
        int count = Math.min(n, values.size());
        double sum = 0;
        for (int i = values.size() - count; i < values.size(); i++) {
            Double v = values.get(i);
            if (v != null && !v.isNaN()) {
                sum += v;
            }
        }
        return count == 0 ? 0 : sum / count;
    }

    public static Forecast forecast(Snapshot s) {
        double prod = meanLast(s.producedHistory, 6);
        double cons = meanLast(s.consumedHistory, 6);
        double net = prod - cons;
        double backlog5 = Math.max(0, s.backlog + net * 5.0);

        String trend = "持平";
        double expectedTps = cons;
        int h = s.consumedHistory.size();
        int m = Math.min(8, h);
        if (m >= 4) {
            int firstN = m / 2;
            int secondN = m - firstN;
            double first = 0;
            for (int i = h - m; i < h - firstN; i++) {
                first += s.consumedHistory.get(i);
            }
            first /= firstN;
            double second = 0;
            for (int i = h - secondN; i < h; i++) {
                second += s.consumedHistory.get(i);
            }
            second /= secondN;
            double delta = second - first;
            if (delta > 0.25) {
                trend = "上升";
            } else if (delta < -0.25) {
                trend = "下降";
            }
            expectedTps = Math.max(0, second + delta * 0.5);
        }

        String grade;
        if (s.machines == 0 && s.dispatchers == 0) {
            grade = "未运行";
        } else if (s.samples < 3) {
            grade = "采样中";
        } else if (s.machines == 0) {
            grade = "等待生产";
        } else if (s.dispatchers == 0) {
            grade = "等待消费";
        } else if (s.fullRatio >= 0.25 || s.liveFullBelts >= Math.max(1, (s.beltCount + 1) / 2)) {
            // 累计满带占比或「当前实时满带条数（至少一半）」任一满足即判为消费端瓶颈，避免采样滞后误判
            grade = "消费端瓶颈";
        } else if (s.utilization < 0.10) {
            // 带子还没堆满、但生产已经快于消费：这是"消费端吃紧"，不能建议再加机器
            grade = (net > 0.3) ? "消费端吃紧" : "产线偏空";
        } else if (net > 0.6) {
            // 堆积速度明显为正：即使传送带暂时没满，也已经偏离平衡
            grade = "消费端吃紧";
        } else if (net < -0.6) {
            // 消费明显快于生产：库存会被吃空
            grade = "产线偏空";
        } else {
            grade = "供需基本平衡";
        }
        return new Forecast(prod, cons, expectedTps, net, backlog5, trend, grade);
    }

    /** 给界面「AI 智能参谋」卡片用：一句归因 + 预测 + 动作，控制在 3 行以内。 */
    public static String diagnose(Snapshot s) {
        Forecast f = forecast(s);
        if ("未运行".equals(f.grade)) {
            return "当前没有运行中的单位，点下方「＋ 机器」「＋ 分发器」开局。";
        }
        if ("采样中".equals(f.grade)) {
            return "正在采样产线数据，稍候给出 AI 预测…";
        }
        if ("等待生产".equals(f.grade)) {
            return "只有分发器在等货：创建机器开始生产。";
        }
        if ("等待消费".equals(f.grade)) {
            return "只有机器在造货：传送带很快会满，创建分发器来消费。";
        }
        if ("消费端瓶颈".equals(f.grade)) {
            return String.format(Locale.ROOT,
                    "消费端瓶颈：产 %.1f / 消 %.1f 个/秒，当前 %d/%d 条带满；5 秒后积压约 %d 个 → 加分发器，或调低「最大消费时间」。",
                    f.prodRate, f.consRate, s.liveFullBelts, s.beltCount, Math.round(f.backlogIn5s));
        }
        if ("消费端吃紧".equals(f.grade)) {
            return String.format(Locale.ROOT,
                    "消费端吃紧：产 %.1f / 消 %.1f 个/秒（%s），5 秒后积压约 %d 个 → 加分发器，或调低「最大消费时间」。",
                    f.prodRate, f.consRate, f.trend, Math.round(f.backlogIn5s));
        }
        if ("产线偏空".equals(f.grade)) {
            return String.format(Locale.ROOT,
                    "产线偏空：带宽占用 %d%%，产 %.1f / 消 %.1f 个/秒（%s）→ 加机器，或调低「最大生产时间」。",
                    Math.round(s.utilization * 100), f.prodRate, f.consRate, f.trend);
        }
        return String.format(Locale.ROOT,
                "供需基本平衡：吞吐 %.1f 个/秒（%s），5 秒后积压约 %d 个；无需调整，可继续观察。",
                f.expectedTps, f.trend, Math.round(f.backlogIn5s));
    }

    /** AI 条上的短预测文案。 */
    public static String shortForecast(Snapshot s) {
        Forecast f = forecast(s);
        if ("未运行".equals(f.grade)) {
            return "预测：暂无运行单位";
        }
        if ("采样中".equals(f.grade)) {
            return "预测：采样中…";
        }
        if ("等待生产".equals(f.grade) || "等待消费".equals(f.grade)) {
            return "预测：产线未齐，等待补齐单位";
        }
        return String.format(Locale.ROOT, "预测：%s｜5 秒后积压约 %d 个｜吞吐 %.1f→%.1f 个/秒",
                f.trend, Math.round(f.backlogIn5s), f.consRate, f.expectedTps);
    }

    /** 离线状态下回答用户问题：诊断 + 预测 + 动作建议，全部来自快照。 */
    public static String offlineAnswer(Snapshot s, String question) {
        Forecast f = forecast(s);
        StringBuilder sb = new StringBuilder();
        sb.append("【离线智能参谋】未配置在线大模型，以下回答由本地统计规则生成。\n\n");
        sb.append("诊断：").append(diagnose(s)).append('\n');
        sb.append(String.format(Locale.ROOT,
                "预测：最近生产 %.1f 个/秒、消费 %.1f 个/秒（净变化 %+.1f），吞吐趋势「%s」，5 秒后积压约 %d 个（当前 %d）。\n",
                f.prodRate, f.consRate, f.netRate, f.trend, Math.round(f.backlogIn5s), s.backlog));
        sb.append("建议：").append(actionAdvice(s, f));
        String q = question == null ? "" : question.trim();
        if (!q.isEmpty()) {
            sb.append("\n你的问题：").append(q);
        }
        return sb.toString();
    }

    private static String actionAdvice(Snapshot s, Forecast f) {
        switch (f.grade) {
            case "未运行":
                return "先点「＋ 机器」和「＋ 分发器」各一个，等 2 秒采样后再看。";
            case "采样中":
                return "再等 1~2 秒让程序积累 3 个采样点。";
            case "等待生产":
                return "点「＋ 机器」创建 1~2 台机器。";
            case "等待消费":
                return "点「＋ 分发器」创建 1~2 个分发器，否则传送带会很快全满。";
            case "消费端瓶颈":
            case "消费端吃紧": {
                int target = clamp((int) Math.round(s.maxConsumptionTime * 0.65 / 50.0) * 50, 500, 2600);
                if (target >= s.maxConsumptionTime) {
                    return String.format(Locale.ROOT,
                            "「最大消费时间」已是下限定值 %d ms，无法再降；建议增加分发器（当前 %d 个，可先加 1~2 个）。",
                            s.maxConsumptionTime, s.dispatchers);
                }
                return String.format(Locale.ROOT,
                        "加分发器 1~2 个，或把「最大消费时间」从 %d ms 调低到约 %d ms；也可以直接点「AI 调平」。",
                        s.maxConsumptionTime, target);
            }
            case "产线偏空": {
                int target = clamp((int) Math.round(s.maxProductionTime * 0.70 / 50.0) * 50, 300, 1800);
                if (target >= s.maxProductionTime) {
                    return String.format(Locale.ROOT,
                            "「最大生产时间」已是下限定值 %d ms，无法再降；建议增加机器（当前 %d 台，可先加 1~2 台）。",
                            s.maxProductionTime, s.machines);
                }
                return String.format(Locale.ROOT,
                        "加机器 1~2 台，或把「最大生产时间」从 %d ms 调低到约 %d ms；也可以直接点「AI 调平」。",
                        s.maxProductionTime, target);
            }
            default:
                if (f.netRate > 0.3) {
                    return "当前基本平衡，但积压略有上升；可预留 1 个分发器，或把「最大消费时间」略调低。";
                }
                if (f.netRate < -0.3) {
                    return "当前基本平衡，但产线略有富余；可再建 1 台机器提高吞吐。";
                }
                return "当前无需调整；想提高吞吐可同步增加 1 台机器和 1 个分发器，再观察 5 秒。";
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 给在线大模型的系统提示：限定只依据快照、只给建议、不改状态。 */
    public static String systemPrompt() {
        return "你是「工厂大作战」产线模拟器的顾问。程序演示多线程生产者-消费者：机器(M)按随机间隔向容量有限的传送带生产包裹，"
                + "分发器(D)取走队头（优先级最小）包裹并按消费时间睡眠；传送带同一时刻最多连 1 台机器 + 1 个分发器。"
                + "请只依据用户给出的产线快照与最近事件作答，不要编造快照里没有的数字；如果信息不足就直说不确定。"
                + "用简体中文回答，不超过 120 字：第一句给结论，随后给 1~2 个具体动作（增加/删除机器或分发器、把「最大生产时间」或"
                + "「最大消费时间」调到多少毫秒）。你只能给建议，不能假设自己修改了任何状态。";
    }

    /** 组装给在线大模型的用户消息：快照 + 最近事件 + 用户问题。 */
    public static String buildUserPrompt(Snapshot s, String question, List<String> recentLogMessages) {
        Forecast f = forecast(s);
        StringBuilder sb = new StringBuilder();
        sb.append("产线快照：\n");
        sb.append(String.format(Locale.ROOT, "- 在岗：机器 %d 台，分发器 %d 个；传送带 %d 条，每条容量 %d\n",
                s.machines, s.dispatchers, s.beltCount, s.beltCapacity));
        sb.append(String.format(Locale.ROOT, "- 累计：已生产 %d 个，已消费 %d 个，当前积压 %d 个\n",
                s.produced, s.consumed, s.backlog));
        sb.append(String.format(Locale.ROOT, "- 最近采样：生产 %.1f 个/秒，消费 %.1f 个/秒，吞吐趋势 %s，预计 5 秒后积压约 %d 个\n",
                f.prodRate, f.consRate, f.trend, Math.round(f.backlogIn5s)));
        sb.append(String.format(Locale.ROOT, "- 指标：平均队长 %.1f，带宽占用 %d%%，满带占比 %d%%\n",
                s.avgQueue, Math.round(s.utilization * 100), Math.round(s.fullRatio * 100)));
        sb.append(String.format(Locale.ROOT, "- 当前参数：最大生产时间 %d ms，最大消费时间 %d ms\n",
                s.maxProductionTime, s.maxConsumptionTime));
        sb.append("- 程序内离线归因：").append(f.grade).append('\n');
        if (recentLogMessages != null && !recentLogMessages.isEmpty()) {
            sb.append("最近事件：\n");
            int from = Math.max(0, recentLogMessages.size() - 8);
            for (int i = from; i < recentLogMessages.size(); i++) {
                sb.append("- ").append(recentLogMessages.get(i)).append('\n');
            }
        }
        sb.append("\n用户问题：").append(question == null || question.trim().isEmpty()
                ? "请诊断当前产线，并给出下一步具体建议。" : question.trim());
        return sb.toString();
    }
}
