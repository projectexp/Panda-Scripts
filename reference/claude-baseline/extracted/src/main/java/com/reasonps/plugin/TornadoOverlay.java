package com.reasonps.plugin;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Polygon;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * Shows where the tornado actually hurts: the tile ahead of the NPC (bright), the tiles it
 * will cover next tick (faint outline), the danger area around it, and a tick counter.
 */
public final class TornadoOverlay extends Overlay
{
	private final Client client;
	private final ReasonPSConfig config;
	private volatile WorldPoint now;
	private volatile WorldPoint next;
	private volatile int ticks;
	private volatile int extent = 1;

	@Inject
	public TornadoOverlay(Client client, ReasonPSConfig config)
	{
		this.client = client;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	public void update(WorldPoint now, WorldPoint next, int ticks, int extent)
	{
		this.now = now;
		this.next = next;
		this.ticks = ticks;
		this.extent = extent;
	}

	private static Color withAlpha(Color c, double alpha)
	{
		int a = (int) Math.round(Math.max(0.0, Math.min(1.0, alpha)) * 255);
		return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		WorldPoint centre = now;
		if (centre == null || ticks <= 0 || !config.dodgeEnabled() || client.getLocalPlayer() == null
			|| centre.getPlane() != client.getPlane())
		{
			return null;
		}
		LocalPoint centreLocal = LocalPoint.fromWorld(client, centre);
		if (centreLocal == null)
		{
			return null;
		}

		final Color base = config.tornadoColor() == null ? new Color(255, 70, 70, 120) : config.tornadoColor();
		final Color nextBase = config.tornadoNextColor() == null ? new Color(255, 190, 60, 200) : config.tornadoNextColor();

		if (config.tornadoTimerShowTile())
		{
			int r = extent;
			for (int dx = -r; dx <= r; dx++)
			{
				for (int dy = -r; dy <= r; dy++)
				{
					LocalPoint lp = LocalPoint.fromWorld(client, new WorldPoint(centre.getX() + dx, centre.getY() + dy, centre.getPlane()));
					Polygon poly = lp == null ? null : Perspective.getCanvasTilePoly(client, lp);
					if (poly != null)
					{
						graphics.setColor(withAlpha(base, (dx == 0 && dy == 0 ? 0.7 : 0.35) * base.getAlpha() / 255.0));
						graphics.fillPolygon(poly);
					}
				}
			}
			Polygon tile = Perspective.getCanvasTilePoly(client, centreLocal);
			if (tile != null)
			{
				graphics.setStroke(new BasicStroke(2f));
				graphics.setColor(base.getAlpha() == 0 ? withAlpha(base, 0) : withAlpha(base, Math.min(1.0, 0.5 + base.getAlpha() / 255.0)));
				graphics.drawPolygon(tile);
			}
			WorldPoint nxt = next;
			LocalPoint nextLocal = nxt == null ? null : LocalPoint.fromWorld(client, nxt);
			Polygon nextTile = nextLocal == null ? null : Perspective.getCanvasTilePoly(client, nextLocal);
			if (nextTile != null)
			{
				graphics.setStroke(new BasicStroke(1f));
				graphics.setColor(withAlpha(nextBase, nextBase.getAlpha() / 255.0));
				graphics.drawPolygon(nextTile);
			}
		}

		String label = Integer.toString(ticks);
		Font previousFont = graphics.getFont();
		graphics.setFont(previousFont.deriveFont(Font.BOLD, (float) Math.max(10, Math.min(30, config.tornadoTimerSize()))));
		Point text = Perspective.getCanvasTextLocation(client, graphics, centreLocal, label, 0);
		if (text != null)
		{
			graphics.setColor(Color.BLACK);
			graphics.drawString(label, text.getX() - 1, text.getY() + 1);
			graphics.setColor(Color.WHITE);
			graphics.drawString(label, text.getX(), text.getY());
		}
		graphics.setFont(previousFont);
		return null;
	}
}
