package com.reasonps.bandos;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Polygon;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.api.widgets.Widget;
import java.util.Locale;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

final class BandosOverlay extends Overlay {

    private static final int PRAYER_FIRST = 35454985;
    private static final int PRAYER_LAST = 35455014;

    private final Client client;
    private final BandosConfig config;
    private final BandosTask task;

    BandosOverlay(Client client, BandosConfig config, BandosTask task) {
        this.client = client;
        this.config = config;
        this.task = task;
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
    }

    @Override
    public Dimension render(Graphics2D g) {
        Player me = client.getLocalPlayer();
        if (me == null) return null;
        Font original = g.getFont();
        try {
            if (config.prayerOverlay()) drawPrayerTimer(g);
            for (BandosTask.NpcDraw d : task.getDraws()) {
                if (config.hitSquaresColor().getAlpha() > 0) drawHitSquares(g, d.npc);
                if (config.showAttackTicks() && d.view.countdown > 0) drawTicks(g, d);
            }
        } finally {
            g.setFont(original);
        }
        return null;
    }

    /** Draw a compact countdown badge on the prayer icon that must be selected next. */
    private void drawPrayerTimer(Graphics2D g) {
        BandosTracker.Style style = task.getNextStyle();
        int countdown = task.getPrayerCountdown();
        if (style == null || countdown <= 0) return;

        String prayerName;
        Color color;
        switch (style) {
            case RANGED:
                prayerName = "protect from missiles";
                color = config.rangeMinionColor();
                break;
            case MAGIC:
                prayerName = "protect from magic";
                color = config.mageMinionColor();
                break;
            default:
                prayerName = "protect from melee";
                color = config.meleeMinionColor();
                break;
        }

        for (int id = PRAYER_FIRST; id <= PRAYER_LAST; id++) {
            Widget widget = client.getWidget(id);
            if (widget == null || widget.isHidden() || widget.getName() == null) continue;
            if (!widget.getName().toLowerCase(Locale.ROOT).contains(prayerName)) continue;
            Point location = widget.getCanvasLocation();
            if (location == null) return;
            int size = 19;
            int x = location.getX() + Math.max(0, widget.getWidth() - size);
            int y = location.getY() + Math.max(0, widget.getHeight() - size);
            Font old = g.getFont();
            g.setFont(old.deriveFont(Font.BOLD, 12f));
            g.setColor(new Color(12, 15, 20, 235));
            g.fillRoundRect(x, y, size, size, 7, 7);
            g.setColor(color);
            g.setStroke(new BasicStroke(1.4f));
            g.drawRoundRect(x, y, size, size, 7, 7);
            String value = Integer.toString(countdown);
            int textX = x + (size - g.getFontMetrics().stringWidth(value)) / 2;
            int textY = y + (size - g.getFontMetrics().getHeight()) / 2 + g.getFontMetrics().getAscent();
            g.setColor(Color.WHITE);
            g.drawString(value, textX, textY);
            g.setFont(old);
            return;
        }
    }

    private void drawTicks(Graphics2D g, BandosTask.NpcDraw d) {
        g.setFont(g.getFont().deriveFont(config.fontStyle().awt(), (float) config.fontSize()));
        drawText(g, d.npc.getLocalLocation(), Integer.toString(d.view.countdown),
                config.fontOffset(), tickColor(d.view.id));
    }

    private Color tickColor(int npcId) {
        if (!config.changeTickColor()) return Color.WHITE;
        switch (npcId) {
            case BandosTracker.STRONGSTACK: return config.meleeMinionColor();
            case BandosTracker.GRIMSPIKE: return config.rangeMinionColor();
            case BandosTracker.STEELWILL: return config.mageMinionColor();
            default: return Color.WHITE; // General Graardor
        }
    }

    private void drawText(Graphics2D g, LocalPoint at, String text, int zOffset, Color color) {
        if (at == null) return;
        Point p = Perspective.getCanvasTextLocation(client, g, at, text, zOffset);
        if (p == null) return;
        g.setColor(Color.BLACK); // drop shadow
        g.drawString(text, p.getX() + 1, p.getY() + 1);
        g.setColor(color);
        g.drawString(text, p.getX(), p.getY());
    }

    /** Outlines every tile the NPC occupies (3x3 for Graardor, 1x1 for the sergeants). */
    private void drawHitSquares(Graphics2D g, NPC npc) {
        NPCComposition comp = npc.getComposition();
        int size = comp == null ? 1 : Math.max(1, comp.getSize());
        WorldPoint sw = npc.getWorldLocation();
        if (sw == null) return;
        g.setColor(config.hitSquaresColor());
        g.setStroke(new BasicStroke(1.5f));
        for (int dx = 0; dx < size; dx++) {
            for (int dy = 0; dy < size; dy++) {
                LocalPoint lp = LocalPoint.fromWorld(client,
                        new WorldPoint(sw.getX() + dx, sw.getY() + dy, sw.getPlane()));
                if (lp == null) continue;
                Polygon poly = Perspective.getCanvasTilePoly(client, lp);
                if (poly != null) g.drawPolygon(poly);
            }
        }
    }
}
