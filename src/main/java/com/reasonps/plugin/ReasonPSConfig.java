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


	@ConfigItem(keyName = "onlyMovingHazards", name = "Only dodge moving tornadoes", description = "Ignore stationary NPCs with the tornado ID", position = 1)
	default boolean onlyMovingHazards() { return true; }

	@ConfigItem(keyName = "dodgeEnabled", name = "Enable dodging", description = "Automatically move away from tornado hazards", position = 2)
	default boolean dodgeEnabled() { return true; }

	@ConfigItem(keyName = "attackEnabled", name = "Enable NPC attacking", description = "Automatically attack configured NPCs", position = 3)
	default boolean attackEnabled() { return true; }

	@ConfigItem(keyName = "attackRange", name = "Attack range", description = "Maximum distance to select an NPC for attacking", position = 4)
	default int attackRange() { return 20; }

	@ConfigItem(keyName = "projectilePrayer", name = "Projectile prayer support", description = "React to projectile ID 1607", position = 5)
	default boolean projectilePrayer() { return true; }

	@ConfigItem(keyName = "protectFromMissiles", name = "Protect from Missiles", description = "Activate Protect from Missiles for projectile 1607", position = 6)
	default boolean protectFromMissiles() { return true; }

	@ConfigItem(keyName = "rigour", name = "Activate Rigour", description = "Activate Rigour for projectile 1607", position = 7)
	default boolean rigour() { return true; }

	@ConfigItem(keyName = "galveksEye", name = "Use Galvek's eye", description = "Enable automatic use when its item ID is configured", position = 8)
	default boolean galveksEye() { return true; }

	@ConfigItem(keyName = "galveksEyeItemId", name = "Galvek's eye item ID", description = "Custom server item ID; leave 0 until confirmed", position = 9)
	default int galveksEyeItemId() { return 30591; }

	@ConfigItem(keyName = "superiorPotion", name = "Use Superior potion", description = "Enable automatic drinking when its item ID is configured", position = 10)
	default boolean superiorPotion() { return true; }

	@ConfigItem(keyName = "superiorPotionItemId", name = "Superior potion item ID", description = "Custom server item ID; leave 0 until confirmed", position = 11)
	default int superiorPotionItemId() { return 30594; }

	@ConfigItem(keyName = "galveksEyeTrigger", name = "Galvek's eye expiry chat text", description = "Text in the expiry game message", position = 12)
	default String galveksEyeTrigger() { return "galvek"; }

	@ConfigItem(keyName = "superiorPotionTrigger", name = "Superior potion expiry chat text", description = "Text in the expiry game message", position = 13)
	default String superiorPotionTrigger() { return "superior"; }

	@ConfigItem(keyName = "foodSupport", name = "Use food", description = "Eat food when hitpoints reach the threshold", position = 14)
	default boolean foodSupport() { return false; }

	@ConfigItem(keyName = "eatAtHitpoints", name = "Eat at or below HP", description = "Hitpoints threshold for eating food", position = 15)
	default int eatAtHitpoints() { return 50; }

	@ConfigItem(keyName = "prayerPotionSupport", name = "Use prayer potions", description = "Drink a prayer potion when prayer reaches the threshold", position = 16)
	default boolean prayerPotionSupport() { return false; }

	@ConfigItem(keyName = "drinkAtPrayer", name = "Drink at or below prayer", description = "Prayer point threshold for drinking", position = 17)
	default int drinkAtPrayer() { return 20; }
}
