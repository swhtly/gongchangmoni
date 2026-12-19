# 工厂模拟器 · 验收清单（checklist）

逐条对应《Java大作业选择.docx》题目三原文 + 《Java大作业课程报告模板.docx》的要求，每项给出实现位置和验证方式。
状态均为「已实现 / 已验证」，验证依据见文末「验证记录」。

## 一、硬性评分点（题目三原文逐条）

### 1. 包裹 Parcel（图 3-2 类图对齐）

| # | 要求 | 实现位置 | 验证 |
|---|---|---|---|
| P1 | `Parcel<E>` 泛型，`implements Comparable<Parcel<?>>` | `Parcel.java` | 编译签名；`SelfTest.testParcelBasics` |
| P2 | 五字段：`element(E)`、`colour(Color)`、`consumeTime(int)`、`priority(int)`、`timestamp(long)` | `Parcel.java` 字段 | 构造与 getter；时间戳取 `System.currentTimeMillis()` |
| P3 | 构造方法 `Parcel(element, colour, consumeTime, priority)` | `Parcel.java` | 机器/测试多处 `new Parcel<>(...)` |
| P4 | 比较规则：先比优先级（小优先），相等再比生产时间（早优先） | `Parcel.compareTo` | 4 条 compareTo 断言（`testParcelBasics`）+ 队列顺序断言（`testQueueOrdering`） |
| P5 | `toString()` 输出 `元素名称(优先级)` | `Parcel.toString` | 断言 `A(2)` |
| P6 | `consume()` 按 consumeTime 睡眠 | `Parcel.consume` → `SimulationControl.sleep` | 断言实际耗时 ≥ 阈值；暂停/中断断言 |
| P7 | 用 `Graphics` 画包裹，中间显示包裹名称：`drawBox(g,x,y,width,height)` | `Parcel.drawBox` | 界面所有包裹箱即调它绘制；见截图（箱内 `S(1)` 等） |

### 2. 传送带 ConveyorBelt（图 3-4 类图对齐）

| # | 要求 | 实现位置 | 验证 |
|---|---|---|---|
| B1 | 两个构造方法；`maxCapacity` 默认 10 | `ConveyorBelt()` → `this(DEFAULT_MAX_CAPACITY)`；`ConveyorBelt(int)` | 断言默认容量 == 10 |
| B2 | 包裹存于 `PriorityQueue<Parcel<?>>` | `ConveyorBelt.queue` | 出队顺序断言 |
| B3 | 同一时刻最多 1 台机器相连，满了或已有机器时 `connectMachine` 返回 `false` | `connectMachine` / `disconnectMachine` | 断言：连上、第二台被拒、满带时被拒、断开返回 true/false |
| B4 | 同一时刻最多 1 个分发器相连，空带或已有分发器时 `connectDispatcher` 返回 `false` | `connectDispatcher` / `disconnectDispatcher` | 断言：空带拒连、连上、第二台被拒、断开、清空后再拒 |
| B5 | 只有相连的机器能放包裹：`postParcel(Parcel<?>, Machine)`；满时拒收 | `postParcel` | 断言：未相连机器被拒、相连可放、满时被拒 |
| B6 | 只有相连的分发器能取包裹：`getFirstParcel(Dispatcher)` / `retrieveParcel(Dispatcher)` | 两方法均校验 `connectedDispatcher == dispatcher` | 断言：未相连为 `null`；peek 不移除；poll 移除队头并保留其余 |
| B7 | 用 `Graphics` 画出传送带：`drawBelt(g,x,y,width,height)` | `ConveyorBelt.drawBelt` | 界面流水线格子/包裹/`4/10`/满带红框均由它画 |

### 3. 机器 Machine（生产者线程）

| # | 要求 | 实现位置 | 验证 |
|---|---|---|---|
| M1 | `Thread` 子类、持续运行；构造方法传入 `ConveyorBelt[]` | `Machine extends Thread`，`Machine(ConveyorBelt[])` | 线程联调断言 |
| M2 | 四个公有静态成员：`MIN_CONSUMPTION_TIME`、`MAX_CONSUMPTION_TIME`、`MIN_PRODUCTION_TIME`、`MAX_PRODUCTION_TIME` | `Machine.java` 顶部 `public static volatile int` | 滑块联动断言（改写 300 / 2600） |
| M3 | 循环遍历传送带数组，找「未满且未被占用」，连不上找下一条 | `Machine.run()` 扫描循环 + `connectMachine` | 线程断言 + 界面「未连线 · 找带中」显示 |
| M4 | 生产前 `sleep` 随机生产时间（MIN~MAX_PRODUCTION_TIME） | `SimulationControl.sleep(randomBetween(...))` | 满带耗时/产量断言 |
| M5 | 随机颜色、随机优先级 1~3、随机字母 A~Z、随机消费时间（MIN~MAX_CONSUMPTION_TIME） | `Machine.createParcel()` | 界面包裹箱肉眼可见（不同字母、`(1)~(3)`、多色）；代码走查 |
| M6 | 传送带满时与传送带断开并找下一条 | `run()`：`isFull()` → `fullReached` → `finally disconnectMachine` → 事件「断开（已满）」 | 断言：满后 `getConnectedMachine()==null`、产量不再增长 |
| M7 | 删除机器时停止对应线程 | `stopRunning()`（标志位 + `interrupt`）；`finally` 清理连接 | 断言：`stopRunning` 后 `join` 结束、`!isAlive()` |

### 4. 分发器 Dispatcher（消费者线程）

| # | 要求 | 实现位置 | 验证 |
|---|---|---|---|
| D1 | 线程类；构造方法传入 `ConveyorBelt[]` | `Dispatcher extends Thread` | 线程联调断言 |
| D2 | 循环寻找「非空且未被占用」的传送带，连不上找下一条 | `Dispatcher.run()` + `connectDispatcher` | 线程断言 + 界面 |
| D3 | 连接成功后取包裹，并调用包裹的 `consume()` 睡眠对应消费时间 | `getFirstParcel` → `retrieveParcel` → `parcel.consume()` | 断言：消费数上升；日志显示「取走 X(1)，消费 480 ms」 |
| D4 | 取走后包裹从传送带移除并立即断开，再找下一条 | `finally { belt.disconnectDispatcher(this); }` 在 `consume()` **之前** | 代码可查；界面「未连线 · 消费中」 |
| D5 | `consume` 睡眠期间不占传送带锁 | 断开后才 `consume()`；传送带方法本身是短同步方法 | 代码走查；运行时机器可继续占用/生产不被阻塞 |

### 5. 界面 FactorySimulatorGUI

| # | 要求 | 实现位置 | 验证 |
|---|---|---|---|
| G1 | 类名 `FactorySimulatorGUI`，动态显示生产/消费过程 | `FactorySimulatorGUI.java` | 启动可见 |
| G2 | 有机器列表与分发器列表（`List` 存储） | `List<Machine> machines` / `List<Dispatcher> dispatchers` | 代码可查 |
| G3 | 传送带数量/容量可指定 | 默认 4 条 × 容量 10；`--belts` / `--capacity` | 参数解析；图 4 条带 |
| G4 | **顶部 `JLabel`** 显示当前运行的机器数量与分发器数量（中文） | `HudPanel.lblCounts`：「在岗：机器 2 · 分发器 2」，每个 tick 更新 | 界面冒烟：计数随增删变化 |
| G5 | 底部 `JButton` 创建/删除机器与分发器（四个动作） | `DeckPanel`：`＋ 机器`、`＋ 分发器`、`－ 机器`、`－ 分发器`（真 `JButton` 子类） | 界面冒烟 4 项计数断言 |
| G6 | 创建时同时启动线程，删除时停止对应线程 | `addMachineInternal/addDispatcherInternal` → `start()`；`remove*` → `stopRunning()` + `join(250)` | 冒烟 + 自检停下断言；日志「线程已停止」 |
| G7 | 两个 `JSlider` 设置 `MAX_PRODUCTION_TIME` / `MAX_CONSUMPTION_TIME` | `DeckPanel` 两个 `JSlider` + `ChangeListener` 直接写静态字段 | 界面冒烟：拖到 300 / 2600 后静态字段相等 |
| G8 | 滑块外围的带文字边框用 **`JPanel` + `BorderFactory`** 实现 | `DeckPanel.buildSliderGroup`：`JPanel` + `BorderFactory.createTitledBorder(BorderFactory.createLineBorder(...))` | 代码可查；截图底部两个带标题框的滑块 |
| G9 | 界面持续刷新（独立线程，匿名类实现） | `refreshThread` 匿名 `Thread` 每 33ms `SwingUtilities.invokeLater(tick)` → 在 EDT 采样 + 重绘 HUD / 画布 / 侧栏 | 运行时数字、包裹、曲线持续变化 |
| G10 | 界面允许与示例图不同、可自由加功能 | 游戏风自绘皮肤 + 额外功能（见第三节） | 截图 |

## 二、扣分风险点防御（老师按 BUG 扣分）

| 风险 | 防御 |
|---|---|
| `PriorityQueue` 并发修改异常 | 所有队列访问都在 `ConveyorBelt` 的 `synchronized` 方法里；界面只读 `snapshot()` 拷贝；自检线程联调跑通 |
| 分发器持锁睡眠导致机器全卡 | 取包后立即 `disconnectDispatcher`，`consume()` 在断开之后调用 |
| 两条机器/分发器同时抢一条带 | `connectMachine` / `connectDispatcher` 在同一个 synchronized 临界区内完成「检查 + 占用」 |
| 满带/空带边界 | `postParcel` 与 `connect*` 内再校验一次容量/非空，`connect` 返回 `false` 不抛异常；自检逐条覆盖 |
| 删除后线程仍在跑/仍在产包 | `volatile running` + `interrupt()` + 分片睡眠；`finally` 断开所有连接；删除时 `join(250)` 回查，日志才写「线程已停止」 |
| 界面线程与模型线程冲突 | 模型计数用 `AtomicInteger`；日志队列加锁拷贝后交给界面；`refreshThread` 只做 `invokeLater`，模型读取与重绘全在 EDT（刷新线程/按钮） |
| 重复删除/无单位可删 | 删除前判空并只记日志；`disconnect*` 幂等返回 `false`；`finally` 重复清理无害 |
| 暂停后统计失真 | 暂停期间跳过采样并重置吞吐基线 |
| AI 联网调用卡住界面 | 请求放在 `SwingWorker.doInBackground`，连接 8s / 请求 20s 超时，`ask()` 全异常捕获返回 `Result.fail` |
| API Key 泄露 | 优先来自界面 `JPasswordField`（圆点掩码，仅内存），其次环境变量/系统属性；不写盘、不写日志、不进请求体；界面只显示模型名与端点；关闭窗口时清空输入框 |
| AI 建议给错方向 | 归因同时看实时满带条数与累计指标；离线调平只做单步确定性动作并写播报，可手动改回；在线模型只答文字不改状态 |

## 三、加分项 / 创新点

| 加分项 | 实现 | 展示位置 |
|---|---|---|
| ① 线程状态灯 | 机器卡片：找带中（琥珀）/ 已连接（蓝）/ 生产中（绿）/ 已停止（灰）；分发器：找带中 / 已连接 / 消费中 / 已停止 | 流水线左右槽 + 未连线区 |
| ② 产线效率面板 | 吞吐量滚动折线（26 个采样点，500ms/点）、平均队长、平均带宽占用、满带时间比、积压包裹 | 右侧面板上半 |
| ③ 出队顺序可视化 | 包裹按 `Comparable` 出队顺序从左到右排；队头绿框「下一个出队」；悬停显示元素/优先级/消费时间/创建时间/队内名次 | 传送带内 |
| ④ AI 智能参谋（离线） | 用最近 6 个采样点估算生产/消费速率并外推 5 秒后积压；归因「消费端瓶颈 / 消费端吃紧 / 产线偏空 / 供需基本平衡」；给具体动作（加分发器、滑块调到多少 ms）；底部固定显示「AI 预测」 | 右侧中部「AI 智能参谋」卡片 + AI 条左侧预测文字；截图 `ui_4_overview.png`、`ui_9_full_bottleneck.png` |
| ⑤ 事件播报 | 连接、产出、满带断开、取走并消费、创建/删除（线程已停止）、暂停/继续、AI 调平（紫色点）；类别色点 + 时间戳倒序 | 右侧面板下半 |
| ⑥ 游戏风界面 | 深色底 + 暖色传送带 + 彩色包裹箱 + 厚边框游戏按钮 + 胶囊标签 + 计分卡片 | 全局；见 `screenshots/` |
| ⑦ 交互增强 | 点击单位可选中（高亮，删除优先级更高）；悬停详情；「未连线」区展示闲置/消费中单位 | 全部可手动演示 |
| ⑧ 暂停 / 继续 | `SimulationControl` 分片睡眠，暂停不计时；状态胶囊变「已暂停」 | 底部 `暂停` 按钮 |
| ⑨ 一键演示开局 | 启动即 2 机器 + 2 分发器在 4 条带上跑 | 启动截图 `ui_1_initial.png` |
| ⑩ 自检模式（不依赖 JUnit） | `--selftest` 跑 80 项断言（含 AI 预测/归因/prompt/JSON 解析/界面 Key 配置） | `selftest.bat` / `selftest_output.txt` |
| ⑪ AI 自动调平 | 点「AI 调平」按归因单步执行：消费瓶颈 → 最大消费时间 ×0.65（如 2600→1700 ms）；偏空 → 生产时间 ×0.70 或加机器；缺单位 → 补单位；每次写播报 | AI 条左侧按钮；截图 `ai_2_autobalance.png` |
| ⑫ 在线 AI 顾问（可选） | 纯 JDK `HttpClient` 调兼容 OpenAI 的 `/chat/completions`；AI 条「AI 顾问」旁**密码框填 Key 即启用**（清空即回离线，无需重启）；不填时回退环境变量；`SwingWorker` 后台调用、8s 连接 / 20s 请求超时；回答在独立对话框展示；只给建议不改模型状态 | AI 条右侧「AI 顾问」问题框 + Key 密码框 +「问 AI」；截图 `ai_4_online_dialog.png`、`ai_6_ui_key.png` |
| ⑬ 失败自动降级 | 未配置 Key、断网、超时、非 2xx、响应解析失败 → 对话框底部提示原因并展示离线智能参谋回答，界面不报错、不卡 EDT | 截图 `ai_5_fallback_dialog.png` |

## 四、报告模板清单（`Java大作业课程报告模板.docx`）

| 模板要求 | 本作业怎么填 |
|---|---|
| 封面：姓名/学号/班级/指导教师 | 按本人信息填写（模板里已有专业/学院/教师姓名） |
| 1 作业简介 | 工厂模拟器是什么 + 功能列表（生产/消费、连接规则、游戏风界面、效率面板、**AI 离线预测与调平、可选在线大模型问答**、自检） |
| 2.1 数据库设计 | **本题为 Swing 路线、无数据库 → 按模板提示整节删除** |
| 2.2 功能模块设计 | 建议功能模块图：模拟内核（Parcel/ConveyorBelt/Machine/Dispatcher）、运行支撑（SimulationControl/SimulationMonitor）、**AI 参谋（AiAdvisor 离线预测/归因、AiClient 在线调用）**、界面（HUD/流水线画布/效率与播报/AI 条/控制台）、自检（SelfTest）；图标题放图**下方** |
| 3 功能实现 | 每个功能：文字 + 关键代码 + 截图；建议顺序：① 包裹与比较器 ② 传送带连接规则 ③ 机器产包/满带断开 ④ 分发器取包/消费/断开 ⑤ 界面与滑块 ⑥ 效率面板 ⑦ AI 智能参谋与 AI 调平 ⑧ 在线 AI 顾问与失败降级 ⑨ 自检输出 |
| 4 成员分工 | 独做：一行，分工写「全部设计与实现、报告撰写」，贡献值 **1**（贡献值之和 = 1） |
| 截图素材 | 见下方「截图与报告章节对应表」；**图题放图下方** |

## 五、截图与报告章节对应表（2026-12-16 最终版实拍，1254×852）

| 报告位置 | 建议用图 | 画面里能看到什么 |
|---|---|---|
| 1 作业简介 / 2.2 功能模块 | `screenshots/ui_4_overview.png` | 总览：顶部「在岗：机器 2 · 分发器 2」+ 四张计分卡；两条带 6/10、7/10；效率面板有吞吐曲线；**AI 智能参谋**提前预警「消费端吃紧：产 3.2 / 消 1.9 个/秒，5 秒后积压约 21 个 → 加分发器，或调低最大消费时间」；底部 AI 条「AI 预测…｜吞吐 1.9→1.9 个/秒」+ 按钮/滑块 |
| 1 作业简介（备选） | `screenshots/ui_1_initial.png` | 启动 1.3 秒的演示开局：2 机器 + 2 分发器，第一条带已有包裹 |
| 3 ① 包裹与比较器 | `screenshots/ui_8_hover_parcel.png` | 悬停队头包裹气泡：「下一个出队 · 元素 / 优先级 / 消费时间 / 创建时间 / 队列 n/10」；箱面文字 `字母(优先级)`，绿框标队头 |
| 3 ② 传送带连接规则 | `screenshots/ui_4_overview.png` 或 `ui_9_full_bottleneck.png` | 每条带左右各一个槽（最多 1 机器 + 1 分发器），带内显示 `占用/容量`（如 `6/10`）；满带红框「满 10/10」 |
| 3 ③ 机器产包 / 满带断开 | `screenshots/ui_9_full_bottleneck.png` | 四条带全部红框「满 10/10」，播报「M2 断开 1 号带（已满）」，AI 智能参谋「消费端瓶颈：产…/消…，当前 4/4 条带满…」 |
| 3 ④ 分发器取包 / 消费 / 断开 | `screenshots/ui_4_overview.png`（或局部裁剪右侧播报） | 播报「D1 取走 D(1)，消费 612 ms」；未连线区 `D1 · 消费中` `D2 · 消费中`（取包后立即断开，睡眠不占带） |
| 3 ⑤ 界面组件与滑块 | `screenshots/ui_4_overview.png` | 顶部真 `JLabel` 计数、四个真 `JButton`、底部两个 `JSlider` 位于 `JPanel + BorderFactory` 文字边框内（`最大生产时间 900 ms` / `最大消费时间 1400 ms`） |
| 3 ⑥ 创建 / 删除线程 | `screenshots/ui_5_selected_machine.png` → `ui_6_machine_stopped.png` | 点击 M1 卡片白框选中；再点「－ 机器」后 HUD 变「机器 1」，1 号带左槽变虚线空位，播报「删除 M1，线程已停止」 |
| 3 ⑦ 暂停 / 继续 | `screenshots/ui_7_paused.png` | 胶囊变「已暂停」、按钮变「继续」、播报「已暂停，所有线程等待继续」 |
| 3 ⑧ AI 调平 | `screenshots/ai_2_autobalance.png` | 满载时点「AI 调平」：播报紫点「AI 调平：消费 2600→1700 ms」，滑块变为 `1700 ms`，AI 卡同步刷新归因与预测 |
| 3 ⑨ 离线 AI 问答 | `screenshots/ai_3_offline_dialog.png` | 未填 Key 时点「问 AI」：对话框展示离线参谋的「诊断 / 预测 / 建议」，底部注明「未填 Key（离线参谋）· 填入 Key 后可用在线 AI」 |
| 3 ⑩ 在线 AI 问答（界面填 Key） | `screenshots/ai_6_ui_key.png` + `screenshots/ai_4_online_dialog.png` | `ai_6`：AI 条 Key 框已填入（显示为圆点），状态「在线 AI 已就绪（界面 Key）」；`ai_4`：用真实 DeepSeek Key 提问「如何保证不满」，对话框显示模型回答（建议把最大消费时间从 1400 ms 降到 900 ms 左右，仍满再加 1 个分发器），底部「在线 AI（deepseek-chat）· 耗时 510 ms」 |
| 3 ⑪ 失败自动降级 | `screenshots/ai_5_fallback_dialog.png` + `ai_7_ui_key_cleared.png` | `ai_5`：端点不可达时对话框仍给离线参谋回答，底部「在线 AI 不可用（ConnectException）· 已用离线参谋」；`ai_7`：清空 Key 后状态回到「离线参谋 · 未填 Key」 |
| 3 ⑫ 删空 / 停止后状态 | `screenshots/ui_10_cleared.png`（与 `ui_3_empty.png` 同图） | 在岗 0/0、四条带全空、四条「删除 X，线程已停止」播报、AI 卡提示「当前没有运行中的单位…」 |
| 3 ⑬ 自检输出 | `selftest_output.txt`（或运行 `selftest.bat` 截控制台） | 80 项全 PASS，末行 `ALL 80 CHECKS PASSED` |

> 说明：全部截图由程序真实运行后 Robot 抓窗口、再裁掉不可见缩放边框（1254×852），未做 P 图；`ui_2_full.png` 与 `ui_9_full_bottleneck.png` 同图、`ui_3_empty.png` 与 `ui_10_cleared.png` 同图，保留双名是为兼容旧稿引用。`ai_4_online_dialog.png` 与 `ai_6_ui_key.png` 为 16:51 用真实 DeepSeek Key 在界面中实拍替换（Key 仅显示为圆点，不落盘、不进日志）；其余 `ui_*` / `ai_2` / `ai_3` / `ai_5` / `ai_7` 为未填 Key 的离线默认状态。`ui_2_full.miora` 是工具临时文件，可忽略。

## 六、验证记录

| 验证 | 命令 / 方式 | 结果 |
|---|---|---|
| 编译 | `javac -encoding UTF-8 -d out src/factory/*.java` | 通过（0 错误） |
| 模型自检 | `selftest.bat`（`--selftest`） | **80 项全部 PASS**：Parcel、ConveyorBelt、优先队列、线程联调 48 项 + AI 预测/归因/建议/prompt/JSON 解析/降级/界面 Key 配置/下限建议 32 项 |
| 界面冒烟（核心交互） | 开发期临时驱动 `GuiFlowTest`（真实 JFrame + Robot） | **15 项 PASS**：初始 2+2；增删四个按钮计数；暂停不产出、按钮变「继续」、继续恢复；两个 `JSlider` 改写 `MAX_*`；快产慢销逼出满带；删空为 0 |
| 界面冒烟（离线 AI） | 开发期临时驱动 `AiSmoke` | **7 项 PASS**：AI 条实时预测文案存在；未填 Key 状态显示离线；AI 调平/问 AI 按钮与输入框存在；瓶颈时 AI 调平把 `MAX_CONSUMPTION_TIME` 从 2600 改到 1700；离线问答打开对话框并含问题与离线回答 |
| 在线 AI 与降级（环境变量路径） | 开发期临时驱动 `AiOnlineTest`（本机 `HttpServer` mock，OpenAI 兼容） | **11 项 PASS**：配置后状态「已就绪」；Answer 渲染 mock 内容；来源显示模型名；请求头 `Bearer <key>`；请求体含模型/快照/最近事件/问题且**不含 Key**；停掉 mock 后自动降级离线并提示原因 |
| 界面 Key 输入框 | 开发期临时驱动 `UiKeyTest`（本机 `HttpServer` mock，只配端点不配 Key） | **19 项 PASS**：存在密码框（掩码显示、初始为空）；未填 Key 状态为「离线参谋 · 未填 Key」、提问走离线且不发网络请求；键入 Key 后状态立即变「在线 AI 已就绪（界面 Key）」；提问请求头带 `Bearer ui-key-456`，请求体与对话框均不含 Key；清空 Key 立刻回到离线、再问不再发请求 |
| 打包 | `build.bat` → `FactorySimulator.jar`；`java -jar FactorySimulator.jar --selftest` | 通过，`ALL 80 CHECKS PASSED` |
| 视觉核对 | 实拍窗口截图（`screenshots/`） | 初始 / 总览 / 选中 / 删除 / 暂停 / 悬停 / 满载 / 调平 / 离线问答 / 在线问答 / 降级 / 填 Key 在线 / 清 Key 离线 / 删空，文字无重叠、AI 条无截断 |
| 并发压力（BUG 排查） | 临时驱动 `ModelStress`（12 轮随机 1~8 条带、容量 1~20、0~8 台机器/分发器，随机暂停、运行中删一半、暂停中全删） | **9420 项不变量检查 0 失败**：容量不越界、快照按优先级有序、计数单调、删除后线程全部终止、传送带连接清空 |
| 界面健壮性审计 | 临时驱动 `GuiAudit`（本机 mock 服务端延迟 800ms） | **12 项 PASS**：最小尺寸无控件越界/重叠；连按回车只发 1 个请求；快速增删 8+8 个单位计数与线程一致；暂停中删除线程立即终止 |
| 小屏/最小尺寸布局 | `SizeAudit3` 在 1150×680、1270×728、1200×760、1270×860 实拍 | 所有尺寸下 HUD、流水线、AI 条、控制台与侧栏指标/参谋/播报均可见；1270×860 与既有截图布局一致 |

## 七、AI 功能配置与答辩要点

**离线部分（零配置，随时可演示）**
- `AiAdvisor`：每 0.5 秒采样一次生产/消费速率，取最近 6 点均值外推 5 秒后的积压；吞吐趋势用最近 8 点前后半段均值差判断（上升/下降/持平）。
- 归因阈值（可解释启发式，非机器学习）：累计满带时间比 ≥25% 或当前至少一半传送带满 → 消费端瓶颈；否则平均带宽占用 <10% 且生产>消费 或 净速率>0.6 个/秒 → 消费端吃紧；净速率<-0.6 → 产线偏空；其余 → 供需基本平衡。
- 答辩时如实说：它是「统计预测 + 规则归因 + 自动单步调参」，不是训练出来的模型；好处是不联网、可解释、不会因模型胡说给错建议。

**在线部分（可选，不配也不影响任何硬性评分点）**
- 最简用法：启动后在 AI 条「AI 顾问」旁的 **Key 输入框**粘贴 API Key，状态立刻变「在线 AI 已就绪（界面 Key）」，点「问 AI」即联网；清空 Key 就回离线，无需重启。
- 只填 Key 时默认走 DeepSeek 兼容接口（`https://api.deepseek.com/v1/chat/completions`，模型 `deepseek-chat`）；要换厂商/模型，用环境变量：
```bat
set FACTORY_AI_ENDPOINT=https://api.deepseek.com/v1/chat/completions
set FACTORY_AI_MODEL=deepseek-chat
run.bat
```
（任何兼容 OpenAI `/chat/completions` 的服务均可；`/v1` 结尾会自动补全路径。PowerShell 用 `$env:FACTORY_AI_ENDPOINT="..."`。也可把 `FACTORY_AI_KEY` 放环境变量，界面 Key 留空时自动回退到它。）
- **Key 安全**：界面输入为 `JPasswordField`（圆点掩码），优先于环境变量；Key 只在本次运行内存中，不写盘、不进日志、不进请求体；对话框与状态栏只显示模型名与端点，窗口关闭时清空输入框。
- **不卡界面**：网络请求在 `SwingWorker` 后台线程执行，连接 8 秒、请求 20 秒超时；失败只改对话框文案并退回离线回答。
- **权限边界**：模型只收到快照与最近 8 条事件，**只返回文字建议**，不修改任何单位/滑块；「AI 调平」是本地确定性规则，单步执行并写播报，可手动改回。
- 不填 Key 时状态显示「离线参谋 · 未填 Key」，点「问 AI」直接出离线回答；这正是演示时最稳的形态。

## 八、已知取舍（如实说明）

- 「机器何时断开」：按原文「当传送带满时，机器会与传送带断开」实现为**连上后持续生产，直到该带满再断开换下一条**。想让演示里机器更快换带、多条带铺满：调快生产（降「最大生产时间」）+ 调慢消费（升「最大消费时间」）；`ui_9_full_bottleneck.png` 就是 300 ms / 2600 ms 的满载画面。
- 效率面板的「平均带宽占用」「满带时间比」是**从启动到当前的采样平均**，实时性不如 AI 卡里的「当前 x/4 条带满」，因此归因同时看实时满带条数，避免采样滞后误判；截图 `ui_4_overview.png` 里满带时间比 0% 而 AI 已预警「消费端吃紧」，正是预测提前量的体现。
- AI 归因阈值是启发式规则：默认 2 机器 + 2 分发器的产能本就略偏生产（生产 250~900ms、消费 500~1400ms），所以开局跑几秒后会稳定进入「消费端吃紧」，直到满带后转为「消费端瓶颈」；两种提示的动作方向一致（消费端加力/调低最大消费时间），不是矛盾。
- 分发器在 `consume()` 睡眠期间被删除：该包裹已从传送带取走，但「已消费」计数要等睡眠完成才 +1；被中断时不计数，属正常停止语义。
- 暂停为全局开关，会影响同时运行的所有单位。
- 在线 AI 的回答质量取决于所配模型；程序只做「快照入、文字出」，不保证模型建议一定最优。`ai_4_online_dialog.png` 已是真实 DeepSeek（`deepseek-chat`）调用的实拍画面，回答内容仅供演示参考。

## 九、BUG 自查与修复记录（2026-12-16）

| 问题 | 原因 | 修复 | 验证 |
|---|---|---|---|
| 在线问答进行中连按回车/重复提交会发出多个并发请求 | 按钮虽被禁用，但输入框回车仍会触发 `askAi()`，且没有在途标记 | 新增 `aiBusy` 单飞标志 + `aiRequestSeq` 请求序号；在途时忽略再次提交，过期回调直接丢弃 | `GuiAudit`：mock 延迟 800ms 下连按两次，请求数由 2 变为 1 |
| 多次在线提问后后台 `HttpClient` 线程持续累积 | 每次 `AiClient.ask` 都新建 `HttpClient`，每个实例带常驻 SelectorManager/Worker 线程 | 改为静态共享单例 `HTTP`（线程安全，可复用） | `AiThreadLeak`：15 次提问后仅 1 个客户端（4 个 HTTP 守护线程），修复前为 30+ 个且随调用增长 |
| 滑块已到下限定值时离线建议仍说「调低到约 500/300 ms」 | `actionAdvice` 在 `target >= 当前值` 时仍生成同值建议 | 到达下限时改说「已是下限定值，无法再降；建议增加分发器/机器」 | 自检新增 2 项断言（共 80 项全 PASS） |
| 1366×768 等小屏上默认窗口 860 高会超出可用高度；最小 1200×760 时侧栏「事件播报」行数为 0 | 初始尺寸写死、侧栏布局固定像素 | 初始尺寸按 `getMaximumWindowBounds()` 收敛、最小尺寸降为 1150×680；侧栏在高 <410 时压缩/让出图表区，优先保留指标、AI 参谋与播报 | `SizeAudit3` 四种尺寸实拍 + `GuiAudit` 最小尺寸 0 越界/重叠 |
| 刷新机制与题面「界面也需要一个线程」的严格对应 | 原实现使用 `javax.swing.Timer` | 改为匿名刷新线程（33ms，`invokeLater` 回 EDT 刷新），行为与线程安全不变 | 核心界面冒烟 15 项、离线 AI 7 项、在线 11 项、Key 19 项回归全部 PASS |

> 排查结论：核心模型层（`Parcel / ConveyorBelt / Machine / Dispatcher`）在 12 轮随机并发压力下 9420 项不变量检查 0 失败；未发现死锁、队列越界、连接残留、线程泄漏或删除后继续产出问题。已知取舍见第八节。
