package factory;

import javax.swing.SwingUtilities;

/**
 * 工厂模拟器启动入口。
 *
 * 用法：
 *   java -cp out factory.FactorySimulator                 启动游戏风图形界面
 *   java -cp out factory.FactorySimulator --selftest      跑模型层自检（无界面）
 *   java -cp out factory.FactorySimulator --belts=4 --capacity=10   自定义传送带数量/容量
 */
public final class FactorySimulator {

    private FactorySimulator() {
    }

    public static void main(String[] args) {
        boolean selftest = false;
        int belts = 4;
        int capacity = 10;

        for (String arg : args) {
            String a = (arg == null) ? "" : arg.trim();
            if (a.isEmpty()) {
                continue;
            }
            if (a.equals("--selftest") || a.equals("-t") || a.equals("selftest")) {
                selftest = true;
            } else if (a.startsWith("--belts=")) {
                belts = parseIntOr(a.substring("--belts=".length()), belts);
            } else if (a.startsWith("--capacity=")) {
                capacity = parseIntOr(a.substring("--capacity=".length()), capacity);
            } else if (a.equals("--help") || a.equals("-h")) {
                printUsage();
                return;
            } else {
                System.out.println("[warn] 未识别的参数：" + arg);
            }
        }

        if (selftest) {
            int code = SelfTest.run();
            System.exit(code);
            return;
        }

        final int beltCount = Math.max(1, Math.min(8, belts));
        final int cap = Math.max(2, Math.min(20, capacity));
        SwingUtilities.invokeLater(() -> {
            FactorySimulatorGUI gui = new FactorySimulatorGUI(beltCount, cap);
            gui.setVisible(true);
        });
    }

    private static int parseIntOr(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            System.out.println("[warn] 无法解析数字：" + text + "，使用默认值 " + fallback);
            return fallback;
        }
    }

    private static void printUsage() {
        System.out.println("工厂模拟器（Java Swing 多线程）");
        System.out.println("  --selftest         运行模型层自检并退出");
        System.out.println("  --belts=N          传送带数量（1~8，默认 4）");
        System.out.println("  --capacity=N       每条传送带容量（2~20，默认 10）");
    }
}
