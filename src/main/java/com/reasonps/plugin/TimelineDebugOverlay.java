package com.reasonps.plugin;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.List;
import javax.inject.Inject;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Live view of the same diagnostic snapshot written into Timeline Recorder sessions. */
public final class TimelineDebugOverlay extends Overlay
{
    private final TimelineRecorder recorder;
    private final ReasonPSTimelineConfig config;

    @Inject
    public TimelineDebugOverlay(TimelineRecorder recorder, ReasonPSTimelineConfig config)
    {
        this.recorder = recorder;
        this.config = config;
        setPosition(OverlayPosition.TOP_LEFT);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        if (!config.showLiveOverlay())
        {
            return null;
        }

        List<String> lines = recorder.getOverlayLines();
        if (lines == null || lines.isEmpty())
        {
            return null;
        }

        Font oldFont = graphics.getFont();
        graphics.setFont(oldFont.deriveFont(Font.PLAIN, 12f));
        int lineHeight = graphics.getFontMetrics().getHeight();
        int width = 0;
        for (String line : lines)
        {
            width = Math.max(width, graphics.getFontMetrics().stringWidth(line));
        }

        int x = 8;
        int y = 25;
        int padding = 7;
        int height = lines.size() * lineHeight + padding * 2;
        graphics.setColor(new Color(0, 0, 0, 175));
        graphics.fillRoundRect(x, y, width + padding * 2, height, 8, 8);
        int baseline = y + padding + graphics.getFontMetrics().getAscent();
        for (int i = 0; i < lines.size(); i++)
        {
            graphics.setColor(i == 0 ? new Color(255, 190, 70) : Color.WHITE);
            graphics.drawString(lines.get(i), x + padding, baseline);
            baseline += lineHeight;
        }
        graphics.setFont(oldFont);
        return null;
    }
}
