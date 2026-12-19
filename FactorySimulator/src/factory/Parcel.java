package factory;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * 包裹（传送带上的货物）。
 * 类图约定：Parcel&lt;E&gt; implements Comparable&lt;Parcel&lt;?&gt;&gt;
 * 字段：element / colour / consumeTime / priority / timestamp
 * 方法：consume() / toString() / drawBox(Graphics,x,y,width,height) / compareTo(Parcel&lt;?&gt;)
 */
public class Parcel<E> implements Comparable<Parcel<?>> {

    private final E element;
    private final Color colour;
    private final int consumeTime;
    private final int priority;
    private final long timestamp;

    public Parcel(E element, Color colour, int consumeTime, int priority) {
        this.element = element;
        this.colour = (colour == null) ? Color.ORANGE : colour;
        this.consumeTime = Math.max(0, consumeTime);
        this.priority = priority;
        this.timestamp = System.currentTimeMillis();
    }

    public E getElement() {
        return element;
    }

    public Color getColour() {
        return colour;
    }

    public int getConsumeTime() {
        return consumeTime;
    }

    public int getPriority() {
        return priority;
    }

    public long getTimestamp() {
        return timestamp;
    }

    /** 先比优先级（小者优先），优先级相同再比生产时间（先生产者优先）。 */
    @Override
    public int compareTo(Parcel<?> other) {
        if (other == null) {
            return 1;
        }
        int byPriority = Integer.compare(this.priority, other.priority);
        if (byPriority != 0) {
            return byPriority;
        }
        return Long.compare(this.timestamp, other.timestamp);
    }

    /** 包裹名称：元素名称(优先级)。 */
    @Override
    public String toString() {
        return element + "(" + priority + ")";
    }

    /** 按消费时间睡眠；走 SimulationControl，可暂停、可被中断。 */
    public void consume() throws InterruptedException {
        SimulationControl.sleep(consumeTime);
    }

    /** 在 (x, y, width, height) 区域内画一个包裹箱，中间显示包裹名称。 */
    public void drawBox(Graphics g, int x, int y, int width, int height) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int arc = Math.max(4, Math.min(width, height) / 4);
        g2.setColor(colour);
        g2.fillRoundRect(x, y, width, height, arc, arc);

        g2.setStroke(new BasicStroke(1.4f));
        g2.setColor(new Color(255, 255, 255, 110));
        g2.drawRoundRect(x + 1, y + 1, Math.max(0, width - 2), Math.max(0, height - 2), arc, arc);
        g2.setColor(new Color(0, 0, 0, 70));
        g2.drawRoundRect(x, y, Math.max(0, width - 1), Math.max(0, height - 1), arc, arc);

        String label = toString();
        int fontPx = Math.max(9, Math.min(14, Math.min(height / 2, width / 3)));
        Font font = Theme.font(Font.BOLD, fontPx);
        g2.setFont(font);
        FontMetrics fm = g2.getFontMetrics();
        int tx = x + (width - fm.stringWidth(label)) / 2;
        int ty = y + (height + fm.getAscent() - fm.getDescent()) / 2;

        g2.setColor(new Color(0, 0, 0, 130));
        g2.drawString(label, tx + 1, ty + 1);
        g2.setColor(luminance(colour) > 0.52 ? new Color(24, 28, 38) : Color.WHITE);
        g2.drawString(label, tx, ty);

        g2.dispose();
    }

    private static double luminance(Color c) {
        return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255.0;
    }
}
