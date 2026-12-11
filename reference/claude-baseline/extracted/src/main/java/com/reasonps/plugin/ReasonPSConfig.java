package com.reasonps.plugin;

import java.awt.Color;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup("argentavis")
public interface ReasonPSConfig extends Config
{
	@ConfigItem(keyName = "running", name = "Start / Stop", description = "Enable or disable Argentavis automation", position = 0)
	default boolean running()
	{
		return false;
	}



	@ConfigItem(keyName = "dodgeEnabled", name = "Dodge", description = "Automatically move to a safer, open tile when the tornado approaches", position = 2)
	default boolean dodgeEnabled() { return true; }

	@ConfigItem(keyName = "attackEnabled", name = "Attack boss", description = "Automatically attack the configured boss targets when it is safe to do so", position = 3)
	default boolean attackEnabled() { return true; }


	@Range(min = 10, max = 30)
	@ConfigItem(keyName = "tornadoTimerSize", name = "Tick timer size", description = "Adjust how large the tornado countdown number appears above the tornado (10–30)", position = 20)
	default int tornadoTimerSize() { return 20; }



	@Alpha
	@ConfigItem(keyName = "tornadoColorA", name = "Tornado colour", description = "Colour and opacity of the tornado danger tiles and the outline of the damaging tile (use the alpha slider for opacity)", position = 21)
	default Color tornadoColor() { return new Color(255, 70, 70, 120); }

	@Alpha
	@ConfigItem(keyName = "tornadoNextColorA", name = "Next tile colour", description = "Colour and opacity of the outline showing where the tornado will be next tick", position = 22)
	default Color tornadoNextColor() { return new Color(255, 190, 60, 200); }

	@ConfigItem(keyName = "tornadoTimerShowTile", name = "Highlight tornado tile", description = "Show the highlighted true tile under the tornado", position = 7)
	default boolean tornadoTimerShowTile() { return true; }

	@ConfigItem(keyName = "protectFromMissiles", name = "Prayers", description = "Automatically use the configured defensive prayer when a matching incoming attack is detected", position = 8)
	default boolean protectFromMissiles() { return true; }

	@ConfigItem(keyName = "rigour", name = "Offensive prayer", description = "Automatically activate Rigour while you are in combat", position = 9)
	default boolean rigour() { return true; }

	@ConfigItem(keyName = "prayerMode", name = "Prayer mode", description = "Normal maintains prayers when triggered; Lazy alternates activation and deactivation each game tick", position = 10)
	default PrayerMode prayerMode() { return PrayerMode.NORMAL; }

	enum PrayerMode
	{
		NORMAL,
		LAZY
	}

	@ConfigItem(keyName = "useBoosts", name = "Boosts", description = "Automatically use supported combat boosts and reapply them when their effects expire", position = 11)
	default boolean useBoosts() { return true; }

	@ConfigItem(keyName = "foodSupport", name = "Use food", description = "Eat food when hitpoints reach the threshold", position = 14)
	default boolean foodSupport() { return false; }

	@ConfigItem(keyName = "eatAtHitpoints", name = "Eat at or below HP", description = "Hitpoints threshold for eating food", position = 15)
	default int eatAtHitpoints() { return 50; }

	@ConfigItem(keyName = "prayerPotionSupport", name = "Use prayer potions", description = "Drink a prayer potion when prayer reaches the threshold", position = 16)
	default boolean prayerPotionSupport() { return false; }

	@ConfigItem(keyName = "drinkAtPrayer", name = "Drink at or below prayer", description = "Prayer point threshold for drinking", position = 17)
	default int drinkAtPrayer() { return 20; }
	@ConfigItem(keyName = "lootEnabled", name = "Loot support", description = "Automatically loot configured items after the boss is killed", position = 18)
	default boolean lootEnabled() { return false; }

	@ConfigItem(keyName = "lootItems", name = "Loot item IDs / names", description = "Item IDs or exact item names to loot, separated by commas or new lines", position = 19)
	default String lootItems() { return ""; }

}
