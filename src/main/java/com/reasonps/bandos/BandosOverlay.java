package com.reasonps.bandos;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Perspective;
import net.runelite.api.Player;
import net.runelite.api.Point;
import net.runelite.api.widgets.Widget;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

final class BandosOverlay extends Overlay {

    private static final int PRAYER_FIRST = 35454985;
    private static final int PRAYER_LAST = 35455014;
    private static final Color BOSS_GOLD = new Color(255, 214, 120);
    private static final Color NEUTRAL = new Color(232, 236, 245);

    private final Client client;
    private final BandosConfig config;
    private final BandosTask task;

    BandosOverlay(Client client, BandosConfig config, BandosTask task) {
        this.client = client;
        this.config = config;
        this.task = task;
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_SCENE);
    }

    @Override
    public Dimension render(Graphics2D g) {
        Player me = client.getLocalPlayer();
        if (me == null) return null;
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        Object tx = g.getRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING);
        Font original = g.getFont();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        try {
            if (config.prayerOverlay()) drawPrayerTimer(g);
            List<BandosTask.NpcDraw> draws = task.getDraws();
            // Tile outlines are integral to the NPC overlay and share the attack-tick accent colours.
            for (BandosTask.NpcDraw d : draws) {
                Polygon hull = footprint(d.npc);
                if (hull != null) paintFootprint(g, hull, accent(d.view.id), d.view.countdown == 1);
            }
            if (config.showAttackTicks()) {
                Font f = original.deriveFont(config.fontStyle().awt(), (float) config.fontSize());
                for (BandosTask.NpcDraw d : draws) {
                    if (d.view.countdown <= 0) continue;
                    Point at = Perspective.getCanvasTextLocation(client, g, d.npc.getLocalLocation(), "", config.fontOffset());
                    if (at != null) paintTickLabel(g, f, at.getX(), at.getY(), d.view.countdown, accent(d.view.id));
                }
            }
        } finally {
            g.setFont(original);
            if (aa != null) g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
            if (tx != null) g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, tx);
        }
        return null;
    }

    private Color accent(int npcId) {
        if (!config.changeTickColor()) return NEUTRAL;
        switch (npcId) {
            case BandosTracker.STRONGSTACK: return config.meleeMinionColor();
            case BandosTracker.GRIMSPIKE: return config.rangeMinionColor();
            case BandosTracker.STEELWILL: return config.mageMinionColor();
            default: return BOSS_GOLD;
        }
    }

    private Polygon footprint(NPC npc) {
        NPCComposition comp = npc.getComposition();
        int size = comp == null ? 1 : Math.max(1, comp.getSize());
        WorldPoint sw = npc.getWorldLocation();
        if (sw == null) return null;
        List<int[]> pts = new ArrayList<>();
        int[][] corners = {{0, 0}, {size - 1, 0}, {0, size - 1}, {size - 1, size - 1}};
        for (int[] c : corners) {
            LocalPoint lp = LocalPoint.fromWorld(client,
                    new WorldPoint(sw.getX() + c[0], sw.getY() + c[1], sw.getPlane()));
            if (lp == null) return null;
            Polygon poly = Perspective.getCanvasTilePoly(client, lp);
            if (poly == null) return null;
            for (int i = 0; i < poly.npoints; i++) pts.add(new int[]{poly.xpoints[i], poly.ypoints[i]});
        }
        return hull(pts);
    }

    static Polygon hull(List<int[]> pts) {
        List<int[]> p = new ArrayList<>(pts);
        p.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
        int n = p.size();
        if (n < 3) return null;
        int[][] h = new int[2 * n][];
        int k = 0;
        for (int i = 0; i < n; i++) {
            while (k >= 2 && cross(h[k - 2], h[k - 1], p.get(i)) <= 0) k--;
            h[k++] = p.get(i);
        }
        for (int i = n - 2, t = k + 1; i >= 0; i--) {
            while (k >= t && cross(h[k - 2], h[k - 1], p.get(i)) <= 0) k--;
            h[k++] = p.get(i);
        }
        Polygon out = new Polygon();
        for (int i = 0; i < k - 1; i++) out.addPoint(h[i][0], h[i][1]);
        return out;
    }

    private static long cross(int[] o, int[] a, int[] b) {
        return (long) (a[0] - o[0]) * (b[1] - o[1]) - (long) (a[1] - o[1]) * (b[0] - o[0]);
    }

    private static void paintFootprint(Graphics2D g, Polygon hull, Color base, boolean imminent) {
        int a = base.getAlpha();
        Color rgb = new Color(base.getRed(), base.getGreen(), base.getBlue());
        g.setColor(alpha(rgb, Math.min(a, imminent ? 78 : 38)));
        g.fill(hull);
        g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(alpha(rgb, Math.min(a, imminent ? 70 : 34)));
        g.draw(hull);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(alpha(rgb, Math.min(a, imminent ? 255 : 215)));
        g.draw(hull);
    }

    private static void paintTickLabel(Graphics2D g, Font font, int ax, int ay, int countdown, Color accent) {
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        String s = Integer.toString(countdown);
        float tx = ax - fm.stringWidth(s) / 2.0f;
        Color fg = countdown == 1 ? Color.WHITE : opaque(accent);
        g.setColor(new Color(0, 0, 0, 220));
        g.drawString(s, tx - 1.5f, ay);
        g.drawString(s, tx + 1.5f, ay);
        g.drawString(s, tx, ay - 1.5f);
        g.drawString(s, tx, ay + 1.5f);
        g.setColor(fg);
        g.drawString(s, tx, ay);
    }

    private void drawPrayerTimer(Graphics2D g) {
        BandosTracker.Style style = task.getNextStyle();
        int countdown = task.getPrayerCountdown();
        if (style == null || countdown <= 0) return;
        String prayerName;
        Color color;
        switch (style) {
            case RANGED: prayerName = "protect from missiles"; color = config.rangeMinionColor(); break;
            case MAGIC: prayerName = "protect from magic"; color = config.mageMinionColor(); break;
            default: prayerName = "protect from melee"; color = config.meleeMinionColor(); break;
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

    private static Color opaque(Color c) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), 255);
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }
}
