package factory;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 游戏风界面的统一调色板与字体。
 * 全部是纯 JDK 自绘所需常量，不依赖任何外部库或图片资源。
 */
public final class Theme {

    public static final Color BG = new Color(0x141824);
    public static final Color PANEL = new Color(0x1D2334);
    public static final Color PANEL_2 = new Color(0x252D42);
    public static final Color CARD = new Color(0x2D3650);
    public static final Color CARD_HOVER = new Color(0x36405E);
    public static final Color BORDER = new Color(0x3B4564);

    public static final Color TEXT = new Color(0xEEF2FB);
    public static final Color MUTED = new Color(0x93A0BD);

    public static final Color AMBER = new Color(0xF2B544);
    public static final Color GREEN = new Color(0x59D98C);
    public static final Color BLUE = new Color(0x64A9FF);
    public static final Color RED = new Color(0xFF6B7A);
    public static final Color PURPLE = new Color(0xB58CFF);
    public static final Color TEAL = new Color(0x4FD1C5);
    public static final Color PINK = new Color(0xFF8FB1);

    /** 传送带绘制用的暖色木质感底色。 */
    public static final Color BELT_BG = new Color(0x2C2821);
    public static final Color BELT_SLOT = new Color(0x393327);
    public static final Color BELT_SLOT_LINE = new Color(0x4C4434);

    /** 包裹箱的随机色板：高饱和、深浅色上都能配出可读文字。 */
    public static final Color[] CRATE_COLOURS = {
            new Color(0xF2B544), new Color(0xFF7A6B), new Color(0x4FD1C5),
            new Color(0x8E7CFF), new Color(0xFF8FB1), new Color(0x6FCF6F),
            new Color(0x64A9FF), new Color(0xE0C36A)
    };

    private static String family;
    private static String monoFamily;

    private Theme() {
    }

    private static void ensureFonts() {
        if (family != null) {
            return;
        }
        String chosen = "SansSerif";
        String chosenMono = "Monospaced";
        try {
            String[] names = GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .getAvailableFontFamilyNames(Locale.ROOT);
            Set<String> set = new HashSet<>();
            for (String n : names) {
                set.add(n);
            }
            String[] prefs = {"Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC",
                    "Noto Sans CJK SC", "Source Han Sans SC", "SimHei"};
            for (String p : prefs) {
                if (set.contains(p)) {
                    chosen = p;
                    break;
                }
            }
            if (set.contains("Consolas")) {
                chosenMono = "Consolas";
            }
        } catch (Throwable ignored) {
            // 极端环境下退回逻辑字体
        }
        family = chosen;
        monoFamily = chosenMono;
    }

    public static Font font(int style, int size) {
        ensureFonts();
        return new Font(family, style, size);
    }

    public static Font mono(int style, int size) {
        ensureFonts();
        return new Font(monoFamily, style, size);
    }

    public static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    public static Color mix(Color a, Color b, double ratio) {
        double r = Math.max(0, Math.min(1, ratio));
        return new Color(
                (int) Math.round(a.getRed() * (1 - r) + b.getRed() * r),
                (int) Math.round(a.getGreen() * (1 - r) + b.getGreen() * r),
                (int) Math.round(a.getBlue() * (1 - r) + b.getBlue() * r));
    }
}
