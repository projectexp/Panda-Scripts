package com.reasonps.plugin.task;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.runelite.api.Client;
import net.runelite.api.GameObject;
import net.runelite.api.Scene;
import net.runelite.api.Tile;
import net.runelite.api.coords.WorldPoint;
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

	/** World tiles on the current plane that hold a game object with one of the given IDs. */
	List<WorldPoint> gameObjectLocations(Set<Integer> ids)
	{
		List<WorldPoint> out = new ArrayList<>();
		if (ids == null || ids.isEmpty())
		{
			return out;
		}
		Scene scene = client.getScene();
		Tile[][][] planes = scene == null ? null : scene.getTiles();
		int plane = plane();
		if (planes == null || plane < 0 || plane >= planes.length || planes[plane] == null)
		{
			return out;
		}
		for (Tile[] row : planes[plane])
		{
			if (row == null)
			{
				continue;
			}
			for (Tile tile : row)
			{
				GameObject[] objects = tile == null ? null : tile.getGameObjects();
				if (objects == null)
				{
					continue;
				}
				for (GameObject o : objects)
				{
					if (o != null && ids.contains(o.getId()))
					{
						out.add(tile.getWorldLocation());
						break;
					}
				}
			}
		}
		return out;
	}

	CollisionData[] collisionMaps()
	{
		return (CollisionData[]) call("getCollisionMaps", 0);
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

	/** Varp value, or -1 if this client has no such method. */
	int varp(int id)
	{
		Object r = call("getVarpValue", 1, id);
		return r instanceof Number ? ((Number) r).intValue() : -1;
	}

	/** Run energy in whatever units the client uses, or -1 if unknown. */
	int energy()
	{
		Object r = call("getEnergy", 0);
		return r instanceof Number ? ((Number) r).intValue() : -1;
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

	// ---- Item access: net.runelite.api.Item is an interface upstream but a class in this fork,
	// so calling it directly throws IncompatibleClassChangeError. Go through reflection instead.
	private static java.lang.reflect.Method itemGetId;
	private static java.lang.reflect.Method itemGetQuantity;

	private static int itemInt(Object item, boolean quantity)
	{
		if (item == null)
		{
			return 0;
		}
		try
		{
			java.lang.reflect.Method m = quantity ? itemGetQuantity : itemGetId;
			if (m == null || !m.getDeclaringClass().isInstance(item))
			{
				m = item.getClass().getMethod(quantity ? "getQuantity" : "getId");
				m.setAccessible(true);
				if (quantity)
				{
					itemGetQuantity = m;
				}
				else
				{
					itemGetId = m;
				}
			}
			return ((Number) m.invoke(item)).intValue();
		}
		catch (ReflectiveOperationException | RuntimeException e)
		{
			return 0;
		}
	}

	static int itemId(Object item)
	{
		return itemInt(item, false);
	}

	static int itemQuantity(Object item)
	{
		return itemInt(item, true);
	}
}
