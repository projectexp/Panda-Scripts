package com.reasonps.plugin;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Font;
import java.awt.BasicStroke;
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

/** Highlights the tornado's true tile and displays its remaining tick count. */
public final class TornadoOverlay extends Overlay
{
	private final Client client;
	private final ReasonPSConfig config;
	private WorldPoint centre;
	private int remaining;

	@Inject
	public TornadoOverlay(Client client, ReasonPSConfig config)
	{
		this.client = client;
		this.config = config;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ABOVE_SCENE);
	}

	public void update(WorldPoint centre, int remaining)
	{
		this.centre = centre;
		this.remaining = remaining;
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		if (centre == null || remaining <= 0 || !config.dodgeEnabled() || client.getLocalPlayer() == null
			|| centre.getPlane() != client.getPlane())
		{
			return null;
		}

		LocalPoint centreLocal = LocalPoint.fromWorld(client, centre);
		if (centreLocal == null)
		{
			return null;
		}

		// The NPC world location is its true tile. Outline and lightly fill it.
		Polygon tile = Perspective.getCanvasTilePoly(client, centreLocal);
		if (config.tornadoTimerShowTile() && tile != null)
		{
			graphics.setColor(new Color(255, 70, 70, 55));
			graphics.fillPolygon(tile);
			graphics.setColor(new Color(255, 90, 90, 220));
			graphics.drawPolygon(tile);
		}

		if (!config.tornadoTimerShowText())
		{
			return null;
		}

		String label = Integer.toString(remaining);
		Font previousFont = graphics.getFont();
		graphics.setFont(previousFont.deriveFont(Font.BOLD, (float) Math.max(10, Math.min(30, config.tornadoTimerSize()))));
		Point text = Perspective.getCanvasTextLocation(client, graphics, centreLocal, label, 0);
		if (text != null)
		{
			int width = graphics.getFontMetrics().stringWidth(label);
			int ascent = graphics.getFontMetrics().getAscent();
			int height = graphics.getFontMetrics().getHeight();
			if (config.tornadoTimerShowBackground())
			{
				graphics.setColor(new Color(0, 0, 0, 220));
				graphics.fillRoundRect(text.getX() - 6, text.getY() - ascent - 4,
					width + 12, height + 8, 6, 6);
			}
			graphics.setColor(new Color(0, 0, 0, 255));
			graphics.setStroke(new BasicStroke(3.0f));
			graphics.drawString(label, text.getX() - 1, text.getY() + 1);
			graphics.setColor(Color.WHITE);
			graphics.drawString(label, text.getX(), text.getY());
		}
		graphics.setFont(previousFont);
		return null;
	}
}
