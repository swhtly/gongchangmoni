package factory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.JButton;

/** 游戏风厚边框圆角按钮：它仍然是真正的 JButton，只是换了自绘皮肤。 */
public class GameButton extends JButton {

    private final Color bg;
    private final Color fg;
    private final Color border;
    private boolean hover;
    private boolean pressed;

    public GameButton(String text, Color bg, Color fg, Color border) {
        super(text);
        this.bg = bg;
        this.fg = fg;
        this.border = border;
        setFont(Theme.font(Font.BOLD, 13));
        setForeground(fg);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        FontMetrics fm = getFontMetrics(getFont());
        setPreferredSize(new Dimension(Math.max(64, fm.stringWidth(text) + 28), 36));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                pressed = false;
                repaint();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                pressed = true;
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                pressed = false;
                repaint();
            }
        });
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int w = getWidth();
        int h = getHeight();
        Color fill = bg;
        if (!isEnabled()) {
            fill = Theme.mix(bg, Theme.BORDER, 0.7);
        } else if (pressed) {
            fill = Theme.mix(bg, Color.BLACK, 0.22);
        } else if (hover) {
            fill = Theme.mix(bg, Color.WHITE, 0.14);
        }

        int shift = pressed ? 2 : 0;
        g2.setColor(Theme.alpha(Color.BLACK, 100));
        g2.fillRoundRect(1, 4, Math.max(0, w - 2), Math.max(0, h - 4), 12, 12);
        g2.setColor(fill);
        g2.fillRoundRect(0, shift, Math.max(0, w - 2), Math.max(0, h - 5), 12, 12);
        g2.setStroke(new BasicStroke(2f));
        g2.setColor(isEnabled() ? border : Theme.BORDER);
        g2.drawRoundRect(1, 1 + shift, Math.max(0, w - 4), Math.max(0, h - 7), 12, 12);

        g2.setFont(getFont());
        g2.setColor(isEnabled() ? fg : Theme.MUTED);
        FontMetrics fm = g2.getFontMetrics();
        String text = getText();
        int tx = (w - 2 - fm.stringWidth(text)) / 2;
        int ty = shift + (h - 5 + fm.getAscent() - fm.getDescent()) / 2;
        g2.drawString(text, tx, ty);
        g2.dispose();
    }
}
