package factory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JSlider;
import javax.swing.plaf.basic.BasicSliderUI;

/** 扁平游戏风滑块皮肤：细轨道 + 已填充进度 + 圆形滑块。 */
public class FlatSliderUI extends BasicSliderUI {

    private final Color trackColor;
    private final Color fillColor;
    private final Color thumbColor;

    public FlatSliderUI(JSlider slider, Color trackColor, Color fillColor, Color thumbColor) {
        super(slider);
        this.trackColor = trackColor;
        this.fillColor = fillColor;
        this.thumbColor = thumbColor;
    }

    @Override
    public void paintFocus(Graphics g) {
        // 无焦点框
    }

    @Override
    public void paintTrack(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int cy = trackRect.y + trackRect.height / 2;
        int x1 = trackRect.x + 2;
        int x2 = trackRect.x + trackRect.width - 2;
        if (x2 <= x1) {
            g2.dispose();
            return;
        }
        g2.setColor(trackColor);
        g2.fillRoundRect(x1, cy - 3, x2 - x1, 6, 6, 6);
        int thumbX = xPositionForValue(slider.getValue());
        int fillW = Math.max(0, Math.min(x2 - x1, thumbX - x1));
        g2.setColor(fillColor);
        g2.fillRoundRect(x1, cy - 3, fillW, 6, 6, 6);
        g2.dispose();
    }

    @Override
    public void paintThumb(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int cx = thumbRect.x + thumbRect.width / 2;
        int cy = thumbRect.y + thumbRect.height / 2;
        int r = 8;
        g2.setColor(Theme.alpha(Color.BLACK, 90));
        g2.fillOval(cx - r + 1, cy - r + 2, r * 2, r * 2);
        g2.setColor(thumbColor);
        g2.fillOval(cx - r, cy - r, r * 2 - 1, r * 2 - 1);
        g2.setStroke(new BasicStroke(1.5f));
        g2.setColor(Theme.alpha(Color.WHITE, 160));
        g2.drawOval(cx - r, cy - r, r * 2 - 1, r * 2 - 1);
        g2.setColor(Theme.BG);
        g2.fillOval(cx - 3, cy - 3, 6, 6);
        g2.dispose();
    }

    @Override
    protected Dimension getThumbSize() {
        return new Dimension(18, 18);
    }
}
