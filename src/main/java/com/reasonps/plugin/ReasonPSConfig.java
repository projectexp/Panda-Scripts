package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("argentavis")
public interface ReasonPSConfig extends Config
{
	@ConfigItem(keyName = "running", name = "Start / Stop", description = "Start or stop Argentavis automation", position = 0, hidden = true)
	default boolean running()
	{
		return false;
	}



	@ConfigItem(keyName = "dodgeEnabled", name = "Dodge", description = "Automatically move to a safer, open tile when the tornado approaches", position = 2)
	default boolean dodgeEnabled() { return true; }

	@ConfigItem(keyName = "attackEnabled", name = "Attack boss", description = "Automatically attack the configured boss targets when it is safe to do so", position = 3)
	default boolean attackEnabled() { return true; }


	@ConfigItem(keyName = "protectFromMissiles", name = "Prayers", description = "Automatically use the configured defensive prayer when a matching incoming attack is detected", position = 5)
	default boolean protectFromMissiles() { return true; }

	@ConfigItem(keyName = "rigour", name = "Offensive prayer", description = "Automatically activate Rigour while you are in combat", position = 6)
	default boolean rigour() { return true; }

	@ConfigItem(keyName = "prayerMode", name = "Prayer mode", description = "Normal maintains prayers when triggered; Lazy alternates activation and deactivation each game tick", position = 7)
	default PrayerMode prayerMode() { return PrayerMode.NORMAL; }

	enum PrayerMode
	{
		NORMAL,
		LAZY
	}

	@ConfigItem(keyName = "useBoosts", name = "Boosts", description = "Automatically use supported combat boosts and reapply them when their effects expire", position = 8)
	default boolean useBoosts() { return true; }

	@ConfigItem(keyName = "foodSupport", name = "Use food", description = "Eat food when hitpoints reach the threshold", position = 14)
	default boolean foodSupport() { return false; }

	@ConfigItem(keyName = "eatAtHitpoints", name = "Eat at or below HP", description = "Hitpoints threshold for eating food", position = 15)
	default int eatAtHitpoints() { return 50; }

	@ConfigItem(keyName = "prayerPotionSupport", name = "Use prayer potions", description = "Drink a prayer potion when prayer reaches the threshold", position = 16)
	default boolean prayerPotionSupport() { return false; }

	@ConfigItem(keyName = "drinkAtPrayer", name = "Drink at or below prayer", description = "Prayer point threshold for drinking", position = 17)
	default int drinkAtPrayer() { return 20; }
}
