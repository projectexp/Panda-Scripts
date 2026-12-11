package com.reasonps.plugin.task;

import java.lang.reflect.InvocationTargetException;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.GameObject;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.runelite.api.Client;
import net.runelite.api.CollisionData;
import net.runelite.api.GraphicsObject;
import net.runelite.api.MenuAction;
import net.runelite.api.NPC;
import net.runelite.api.Projectile;

/**
 * Calls Client methods by name so the plugin keeps working on forks where return
 * types or signatures differ slightly from upstream RuneLite.
 */
final class ClientCompat
{
	private final Client client;

	ClientCompat(Client client)
	{
		this.client = client;
	}

	@SuppressWarnings("unchecked")
	private <T> List<T> list(String name)
	{
		Object result = call(name, 0);
		if (result == null)
		{
			return Collections.emptyList();
		}
		List<T> out = new ArrayList<>();
		if (result instanceof Iterable)
		{
			for (Object o : (Iterable<Object>) result)
			{
				out.add((T) o);
			}
		}
		else if (result instanceof Object[])
		{
			for (Object o : Arrays.asList((Object[]) result))
			{
				out.add((T) o);
			}
		}
		return out;
	}

	List<Projectile> projectiles()
	{
		return list("getProjectiles");
	}

	List<GraphicsObject> graphicsObjects()
	{
		return list("getGraphicsObjects");
	}

	List<NPC> npcs()
	{
		return list("getNpcs");
	}

	CollisionData[] collisionMaps()
	{
		return (CollisionData[]) call("getCollisionMaps", 0);
	}

	/** Returns world locations for matching scene game objects. */
	List<WorldPoint> gameObjectLocations(Set<Integer> ids)
	{
		if (ids == null || ids.isEmpty()) return Collections.emptyList();
		List<WorldPoint> out = new ArrayList<>();
		Scene scene = client.getScene();
		if (scene == null) return out;
		Tile[][][] tiles = scene.getTiles();
		if (tiles == null) return out;
		for (Tile[][] planeTiles : tiles)
		{
			if (planeTiles == null) continue;
			for (Tile[] row : planeTiles)
			{
				if (row == null) continue;
				for (Tile tile : row)
				{
					if (tile == null) continue;
					GameObject[] gameObjects = tile.getGameObjects();
					if (gameObjects != null)
					{
						for (GameObject object : gameObjects)
						{
							if (object != null && ids.contains(object.getId()) && object.getWorldLocation() != null)
							{
								// Game objects can occupy several tiles. Recording only
								// their anchor tile lets the route planner walk into the
								// side of a large tree even though its origin is clear.
								WorldPoint origin = object.getWorldLocation();
								int sizeX = Math.max(1, object.getSizeX());
								int sizeY = Math.max(1, object.getSizeY());
								for (int dx = 0; dx < sizeX; dx++)
								{
									for (int dy = 0; dy < sizeY; dy++)
									{
										WorldPoint occupied = new WorldPoint(origin.getX() + dx,
											origin.getY() + dy, origin.getPlane());
										if (!out.contains(occupied))
										{
											out.add(occupied);
										}
									}
								}
							}
						}
					}
					if (tile.getWallObject() != null && ids.contains(tile.getWallObject().getId()) && tile.getWallObject().getWorldLocation() != null)
						out.add(tile.getWallObject().getWorldLocation());
					if (tile.getDecorativeObject() != null && ids.contains(tile.getDecorativeObject().getId()) && tile.getDecorativeObject().getWorldLocation() != null)
						out.add(tile.getDecorativeObject().getWorldLocation());
					if (tile.getGroundObject() != null && ids.contains(tile.getGroundObject().getId()) && tile.getGroundObject().getWorldLocation() != null)
						out.add(tile.getGroundObject().getWorldLocation());
				}
			}
		}
		return out;
	}

	int plane()
	{
		Object o = call("getPlane", 0);
		return o instanceof Number ? ((Number) o).intValue() : 0;
	}

	void menuAction(int p0, int p1, MenuAction action, int id, int itemId, String option, String target)
	{
		Method upstream = find("menuAction", 7);
		if (upstream != null)
		{
			invoke(upstream, p0, p1, action, id, itemId, option, target);
			return;
		}
		Method old = find("invokeMenuAction", 6);
		if (old != null && old.getParameterTypes()[0] == String.class)
		{
			// invokeMenuAction(option, target, identifier, opcode, param0, param1)
			invoke(old, option, target, id, action.getId(), p0, p1);
			return;
		}
		StringBuilder sb = new StringBuilder("No usable menu action method on Client. Methods with 'menu' in the name: ");
		for (Method m : Client.class.getMethods())
		{
			if (m.getName().toLowerCase().contains("menu"))
			{
				sb.append(m).append("; ");
			}
		}
		throw new IllegalStateException(sb.toString());
	}

	private Object call(String name, int argc, Object... args)
	{
		Method m = find(name, argc);
		if (m == null)
		{
			throw new IllegalStateException("Client has no method " + name + " with " + argc + " args");
		}
		return invoke(m, args);
	}

	private Method find(String name, int argc)
	{
		for (Method m : Client.class.getMethods())
		{
			if (m.getName().equals(name) && m.getParameterCount() == argc)
			{
				return m;
			}
		}
		return null;
	}

	private Object invoke(Method m, Object... args)
	{
		try
		{
			return m.invoke(client, args);
		}
		catch (InvocationTargetException e)
		{
			Throwable c = e.getCause() == null ? e : e.getCause();
			throw new RuntimeException(c);
		}
		catch (IllegalAccessException e)
		{
			throw new RuntimeException(e);
		}
	}
}
