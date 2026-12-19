# 工厂模拟器（Java Swing · 多线程）

《Java 程序设计》大作业——老师指定题 **题目三：工厂模拟器** 的实现。
纯 JDK（开发环境 JDK 17），**零第三方依赖**，Swing 桌面程序；游戏风自绘界面（卡通流水线 / 计分板 HUD / 事件播报 / 效率面板），并带有 **AI 智能参谋**（离线趋势预测 + 瓶颈归因 + 一键调平）与 **可选在线 AI 顾问**（兼容 OpenAI 接口，不配置也能完整运行）。

> 路线说明：本作业走的是 **Java Swing**（不是 Java Web，不需要数据库）。题目三原文要求的 `Graphics` 绘制、`JSlider`、`JPanel` + `BorderFactory` 文字边框、`JButton`、`JLabel` 全部保留为真 Swing 组件。

## 快速开始

Windows 下双击或在命令行执行：

```bat
build.bat        :: 编译 + 打包 FactorySimulator.jar
run.bat          :: 启动图形界面（首次会自动编译）
selftest.bat     :: 跑模型层自检（80 项，无界面）
```

### 可选：启用在线 AI 顾问（在界面里填 Key 即可；不填只用离线参谋）

纯 JDK `HttpClient` 调用兼容 OpenAI `/chat/completions` 的服务。**推荐做法是界面里直接填**：

1. 启动程序，在底部 AI 条「AI 顾问」旁找到 **Key** 输入框（`JPasswordField`，输入内容显示为圆点）。
2. 粘贴 API Key，右侧状态立刻从「离线参谋 · 未填 Key」变成「在线 AI 已就绪（界面 Key）」，点「问 AI」即走在线模型；
3. 把 Key 清空，状态回到「离线参谋 · 未填 Key」，点「问 AI」又走离线——**不用重启、不用改任何配置**。

只填 Key 时默认走 DeepSeek 兼容接口（`https://api.deepseek.com/v1/chat/completions`，模型 `deepseek-chat`）。若要换厂商或换模型，用环境变量指定端点/模型即可（Key 仍可在界面填；也可以连同 Key 一起放环境变量，此时界面留空自动生效）：

```bat
set FACTORY_AI_ENDPOINT=https://api.deepseek.com/v1/chat/completions
set FACTORY_AI_MODEL=deepseek-chat
run.bat
```

- `FACTORY_AI_ENDPOINT`：完整地址或 `.../v1`（会自动补 `/chat/completions`）
- `FACTORY_AI_KEY`：API Key；界面 Key 为空时回退到它
- `FACTORY_AI_MODEL`：模型名；只填 Key 且未配端点时缺省 `deepseek-chat`（配了端点但没配模型时缺省 `gpt-4o-mini`）
- **Key 安全**：界面输入框用密码掩码显示，Key 只存在于本次运行内存，不写盘、不进日志、不进请求体；状态栏与对话框只显示模型名和端点；窗口关闭时清空输入框。
- 连接超时 8 秒、请求超时 20 秒，调用在 `SwingWorker` 后台线程；未配置 / 断网 / 超时 / 非 2xx / 解析失败都会**自动退回离线智能参谋**并在对话框底部说明原因。
- 在线 AI 只接收「产线快照 + 最近 8 条事件 + 你的问题」，**只返回文字建议**，不会修改任何线程、滑块或单位。

或直接命令：

```bash
javac -encoding UTF-8 -d out src/factory/*.java
java -cp out factory.FactorySimulator                 # 启动界面
java -cp out factory.FactorySimulator --selftest      # 模型自检
java -cp out factory.FactorySimulator --belts=4 --capacity=10   # 自定义传送带数量/容量
java -jar FactorySimulator.jar                        # 打包后启动
```

启动后默认是 **一键演示开局**：4 条传送带（容量 10）、2 台机器、2 个分发器 自动创建并开始运行。

## 界面怎么玩

| 区域 | 说明 |
|---|---|
| 顶部 HUD | 左侧「产线 Lv.1 / 工厂大作战」；右侧 **JLabel 实时显示在岗机器数 / 分发器数** + 状态胶囊（运行中 / 已暂停）；下方四张计分卡：机器、分发器、已生产、已消费 |
| 流水线画布 | 每条传送带一行：左槽=已连接的机器、中间=传送带（`容量格 + 包裹箱 + 占用/容量`）、右槽=已连接的分发器；空槽是虚线占位。**箱子文字 = 字母(优先级)**；**绿框 = 下一个出队（队头）**；满带时传送带红框并显示「满 10/10」。下方「未连线」区列出没连上传送带的单位及其实时状态（找带中 / 消费中…） |
| 交互 | 鼠标**悬停**包裹看详情（元素、优先级、消费时间、创建时间、队内名次）；悬停机器/分发器看状态与所在传送带；**点击**单位卡选中（高亮），再点删除按钮优先删它 |
| 产线效率 | 吞吐量滚动曲线（个/秒）、平均队长、平均带宽占用、满带时间比、积压包裹；「AI 智能参谋」卡片给出归因 + 预测 + 动作（消费端瓶颈 / 消费端吃紧 / 产线偏空 / 供需基本平衡） |
| 事件播报 | 创建/删除、机器连上与断开（满带）、产出、取走并消费、暂停、AI 调平（紫色点）等，按时间倒序滚动，带类别色点 |
| AI 条 | 左：「AI 调平」按钮 +「AI 预测」实时文字（趋势 / 5 秒后积压 / 吞吐预估）；右：「AI 顾问」问题输入框 + **Key 密码框** +「问 AI」按钮 + 状态（`在线 AI 已就绪（界面 Key）` / `在线 AI 已就绪（环境变量）` / `离线参谋 · 未填 Key`）。填入 Key 立刻启用在线模型，清空即回离线；点「问 AI」在独立对话框显示回答，未配置或调用失败自动用离线参谋 |
| 底部控制台 | `＋ 机器` `＋ 分发器` `－ 机器` `－ 分发器` `暂停/继续`；两个 **JSlider**（在 `JPanel` + `BorderFactory` 文字边框中）分别设置 `MAX_PRODUCTION_TIME` 与 `MAX_CONSUMPTION_TIME`，拖动即时生效 |

操作细节：

- 创建：new `Machine`/`Dispatcher` 并 `start()`；删除：`stopRunning()`（置标志位 + `interrupt`）+ `join(250)`，事件播报会显示「线程已停止」。
- 删除按钮：若画布上选中了同类型单位就删它，否则删最后创建的一个；该类型没有单位时只记一条播报。
- 暂停：所有生产/消费睡眠按「活跃毫秒」计时，暂停期间不计时，可继续；统计采样也跳过暂停段，避免污染效率指标。
- AI 调平：按当前归因单步执行——消费端瓶颈/吃紧 → 最大消费时间 ×0.65（如 2600→1700 ms）或加分发器；产线偏空 → 最大生产时间 ×0.70 或加机器；缺单位 → 补 1 台机器 + 1 个分发器；已平衡则只播报不动作。可在播报里看到每次调整记录。
- 离线归因阈值：累计满带时间比 ≥25% 或当前至少一半带子满 → 消费端瓶颈；否则平均带宽占用 <10% 且生产快于消费、或净速率 >0.6 个/秒 → 消费端吃紧；净速率 < -0.6 → 产线偏空；其余为供需基本平衡。公式都是可解释的统计量，代码在 `AiAdvisor.forecast/diagnose`。

## 目录结构

```
FactorySimulator/
├─ src/factory/
│  ├─ Parcel.java              # 包裹：泛型 Parcel<E>，Comparable，toString、consume、drawBox
│  ├─ ConveyorBelt.java        # 传送带：优先队列、连接规则、post/peek/retrieve、drawBelt
│  ├─ Machine.java             # 机器（生产者线程）：找带→连上→生产→满带断开
│  ├─ Dispatcher.java          # 分发器（消费者线程）：找带→取包→断开→consume
│  ├─ SimulationControl.java   # 暂停/继续 + 可中断的分片睡眠
│  ├─ SimulationMonitor.java   # 全局计数 + 事件播报环形缓冲（模型→界面只读观察口）
│  ├─ AiAdvisor.java           # 离线智能参谋：预测、归因、建议、给大模型的 prompt 构造
│  ├─ AiClient.java            # 在线 AI 客户端：JDK HttpClient + 手工 JSON 转义/解析 + 全路径失败返回
│  ├─ FactorySimulatorGUI.java # 主界面：自绘 HUD/画布/效率面板/控制台/AI 条 + 交互 + 采样
│  ├─ FactorySimulator.java    # main：GUI 启动 / --selftest / --belts / --capacity
│  ├─ SelfTest.java            # 模型层 + AI 自检 80 项（无外部测试库）
│  ├─ Theme.java               # 调色板、字体探测、颜色混合
│  ├─ GameButton.java          # 游戏风 JButton 皮肤（仍是真 JButton）
│  └─ FlatSliderUI.java        # 扁平 JSlider 皮肤
├─ screenshots/                # 报告截图：ui_* 界面状态 + ai_* AI 功能（最终版 1254×852）
├─ checklist.md                # 逐条对应评分点、验证方式与报告素材索引
├─ build.bat / run.bat / selftest.bat
└─ README.md
```

## 类图对齐（题目三图 3-2、3-4）

- `Parcel<E> implements Comparable<Parcel<?>>`，字段 `element / colour / consumeTime / priority / timestamp`；方法 `consume()`、`toString()`、`drawBox(Graphics,x,y,width,height)`、`compareTo(Parcel<?>)` —— 与图 3-2 一致。
- `ConveyorBelt`：字段 `maxCapacity / connectedMachine / connectedDispatcher / queue(PriorityQueue<Parcel<?>>)`；构造 `ConveyorBelt()`（默认容量 **10**）与 `ConveyorBelt(int)`；方法 `connectMachine / connectDispatcher / disconnectMachine / disconnectDispatcher / size / isEmpty / isFull / postParcel(Parcel<?>, Machine) / getFirstParcel(Dispatcher) / retrieveParcel(Dispatcher) / drawBelt(Graphics,x,y,width,height)` —— 与图 3-4 一致。
- `Machine` / `Dispatcher` 按题目文字实现为 `Thread` 子类，构造方法接收 `ConveyorBelt[]`；`Machine` 的四个公有静态字段 `MIN_CONSUMPTION_TIME / MAX_CONSUMPTION_TIME / MIN_PRODUCTION_TIME / MAX_PRODUCTION_TIME` 可被滑块动态修改。

## 线程与并发设计（答辩可讲）

1. **共享状态集中加锁**：`ConveyorBelt` 的队列与连接字段只在 `synchronized` 实例方法里访问；`snapshot()` 给界面返回拷贝，绘制时不再直接碰 `PriorityQueue`。
2. **消费睡眠不持锁**：分发器「取到包裹 → 立即 `disconnectDispatcher` → 再 `consume()`」；机器在 `sleep` 生产等待时也不持锁（锁是方法级、睡眠发生在连接之后），所以不会把整条传送带堵死。
3. **停机干净**：`stopRunning()` = `volatile running=false` + `interrupt()`；睡眠用 `SimulationControl.sleep` 分片（≤30ms），中断立刻抛 `InterruptedException`；`finally` 里统一把 `connect*` 状态清掉，`run()` 末尾置状态 STOPPED。删除后 `join(250)` 回查，日志才写「线程已停止」。
4. **满带与重试**：机器只会在自己当前连着的带子上产包，`belt.isFull()` 后断开并从下一条扫描；所有带子都不可用时进入「未连线 · 找带中」并短睡眠轮询，不空转烧 CPU。
5. **界面线程安全**：独立的匿名刷新线程（每 33ms）只负责 `SwingUtilities.invokeLater(tick)`，所有采样/重绘都在 EDT 上执行；统计计数用 `AtomicInteger`。窗口初始尺寸按屏幕可用区域收敛（最小 1150×680），侧栏在高度较小时会自动压缩图表/让位，避免小屏上「事件播报」或底部滑块被挤出屏幕。
6. **在线 AI 健壮性**：`AiClient` 复用同一个静态 `HttpClient`（避免每次提问都新建客户端与后台线程）；界面用 `aiBusy` 单飞标志防止连按回车发出多个并发请求，并用请求序号丢弃过期回调（如在途时清空 Key 改走离线）。

关于「机器什么时候断开」：按题目原文「当传送带满时，机器会与传送带断开，并寻找下一条可用的传送带」，实现为**连上后持续生产直到该带满，再断开换下一条**。为了让默认演示在 4 条带上都有包裹、画面更热闹，默认参数设为：生产 250~900 ms、消费 500~1400 ms（消费慢于生产，带子会逐步填满并轮转；想在演示中看到机械在各带间轮转更频繁，可把「最大消费时间」调低或「最大生产时间」调高）。

## AI 设计说明（答辩可讲）

1. **离线智能参谋**（`AiAdvisor`，不联网）：
   - 每 0.5 秒采样一次的生产/消费速率，取最近 6 点平均得到 `prodRate / consRate`，净速率 `net = prod - cons`，外推 `5 秒后积压 = max(0, 当前积压 + net × 5)`；吞吐趋势用最近 8 点前后半段均值差判「上升/下降/持平」。
   - 归因顺序：当前没有单位 → 未运行；采样不足 3 点 → 采样中；缺机器/缺分发器单独提示；累计满带时间比 ≥25% 或**当前至少一半带子满** → 消费端瓶颈；平均带宽占用 <10% 且净速率为正（或净速率 >0.6）→ 消费端吃紧；净速率 <-0.6 → 产线偏空；其余 → 供需基本平衡。
   - 同时看「实时满带条数」是为了避免累计采样滞后：带子全满但历史满带占比还不到 25% 时，也不会误报成平衡。
   - 这是可解释的统计预测与规则归因，不是训练模型；如实写在报告里，被追问也站得住。
2. **AI 调平**：按归因单步执行，全部走已有线程管理逻辑（`addMachineInternal` / `addDispatcherInternal` / 真实 `JSlider.setValue`），每次写一条紫色播报，方便追溯与手改回。
3. **在线 AI 顾问**（`AiClient`，可选）：
   - 仅用 JDK `HttpClient`（Java 11+）；请求体手工转义 JSON，响应用小型扫描器解析 `choices[0].message.content`（支持 `\n \" \\ \uXXXX`），不引第三方 JSON 库。
   - Key 来源优先取界面 Key 输入框（`Config.fromUiKey`，仅在内存中使用），为空再退回环境变量/系统属性（`Config.fromEnvironment`）；请求头带 `Authorization: Bearer ***`，界面、日志、请求体都不出现 Key；`Config` 会把 `.../v1` 自动补成 `.../v1/chat/completions`。
   - 界面改动 Key 时只重建配置对象并刷新状态标签，不发任何网络请求；发起问答时在 EDT 上取当前配置快照传给后台线程，输入中清空/更换 Key 不会影响在途请求的展示。
   - 调用在 `SwingWorker.doInBackground`，连接 8s / 请求 20s 超时；`ask()` 永不抛异常，统一以 `Result.ok/fail` 返回；`done()` 在 EDT 上弹对话框，失败时显示离线参谋回答与失败原因。
   - 提示词限定只依据快照作答、不超过 120 字、只给建议；模型无法改程序状态。
4. **线程安全**：`buildSnapshot()` 只在 EDT 调用，读取 `AtomicInteger` 计数与 `synchronized` 的传送带方法；SwingWorker 只拿到不可变快照与字符串，不碰模型对象。

## 自检与验证记录

- `selftest.bat` / `--selftest`：**80 项断言全部通过**，覆盖 Parcel、ConveyorBelt 所有连接/断开/满空/归属规则、优先队列出队顺序、线程联调与停机清理，以及 AI 预测/归因（瓶颈、吃紧、偏空、实时满带覆盖滞后占比）/离线回答（含滑块到下限时的建议）/prompt 构造/JSON 转义与解析/未配置安全失败/界面 Key 配置生成。
- 界面冒烟（开发期自动化，真实 JFrame + Robot，未随项目分发）：核心交互 15 项全部通过（初始 2+2、四个增删按钮、暂停/继续、两个滑块改写 `MAX_*`、满带、删空）；离线 AI 7 项通过（AI 条预测文案、状态、AI 调平 2600→1700 ms、离线问答对话框）；在线 AI 11 项通过（环境变量路径：Bearer 头、请求体含快照/事件/问题且不含 Key、回答渲染、停服后自动降级离线）；**界面 Key 输入框 19 项通过**（密码框掩码、初始为空与离线状态、不填 Key 提问不发请求、键入 Key 立即显示在线并就绪、请求头带 `Bearer ui-key-456`、请求体与对话框均不含 Key、清空 Key 回到离线且不再发请求）。
- BUG 自查（2026-12-16，详见 `checklist.md` 第九节）：额外做了 12 轮随机并发压力（9420 项不变量检查 0 失败）、界面健壮性审计 12 项、小屏/最小尺寸布局实拍；修复了在线问答连按重复提交、`HttpClient` 线程累积、滑块到下限时建议文案、小屏窗口与侧栏布局、界面刷新线程合规这 5 处问题。
- 截图文件（均 1254×852，真实运行后裁边）：`ui_1_initial`、`ui_4_overview`、`ui_5_selected_machine`、`ui_6_machine_stopped`、`ui_7_paused`、`ui_8_hover_parcel`、`ui_9_full_bottleneck`（= `ui_2_full`）、`ui_10_cleared`（= `ui_3_empty`）、`ai_2_autobalance`、`ai_3_offline_dialog`、`ai_4_online_dialog`、`ai_5_fallback_dialog`、`ai_6_ui_key`（填入 Key 后状态在线）、`ai_7_ui_key_cleared`（清空 Key 回到离线）；`selftest_output.txt` 为自检输出文本。

## 报告写作提示

- 功能模块图可按：`工厂模拟器` → {模拟内核（Parcel / ConveyorBelt / Machine / Dispatcher）, 运行支撑（SimulationControl / SimulationMonitor）, AI 参谋（AiAdvisor / AiClient）, 界面（HUD / 流水线画布 / 效率与播报 / AI 条 / 控制台）, 自检（SelfTest）}。
- 每个功能配 1 张截图 + 1 段关键代码（`code` 块）；图题放图**下方**。
- 成员分工：独做则一行，贡献值写 `1`。
- 模板里的「数据库设计」小节：本作业无数据库，按模板说明删除该节。
- 完整截图—章节对应表、AI 配置方法与答辩话术见 `checklist.md` 第五~七节。
