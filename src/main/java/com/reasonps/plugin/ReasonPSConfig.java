package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("argentavis")
public interface ReasonPSConfig extends Config
{
	@ConfigItem(keyName = "running", name = "Run", description = "Turn auto dodge + attack on or off", position = 0)
	default boolean running()
	{
		return false;
	}



	@ConfigItem(keyName = "dodgeEnabled", name = "Enable dodging", description = "Automatically move away from tornado hazards", position = 2)
	default boolean dodgeEnabled() { return true; }

	@ConfigItem(keyName = "attackEnabled", name = "Enable NPC attacking", description = "Automatically attack configured NPCs", position = 3)
	default boolean attackEnabled() { return true; }


	@ConfigItem(keyName = "projectilePrayer", name = "Projectile prayer support", description = "React to projectile ID 1607", position = 5)
	default boolean projectilePrayer() { return true; }

	@ConfigItem(keyName = "protectFromMissiles", name = "Protect from Missiles", description = "Activate Protect from Missiles for projectile 1607", position = 6)
	default boolean protectFromMissiles() { return true; }

	@ConfigItem(keyName = "rigour", name = "Activate Rigour", description = "Activate Rigour for projectile 1607", position = 7)
	default boolean rigour() { return true; }

	@ConfigItem(keyName = "useBoosts", name = "Use boosts", description = "Automatically reuse Galvek's eye and Superior potion when their effects expire", position = 8)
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
