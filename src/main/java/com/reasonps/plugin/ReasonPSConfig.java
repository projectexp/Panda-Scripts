package com.reasonps.plugin;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("reasonpspluginstarter")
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
	default boolean galveksEye() { return false; }

	@ConfigItem(keyName = "galveksEyeItemId", name = "Galvek's eye item ID", description = "Custom server item ID; leave 0 until confirmed", position = 9)
	default int galveksEyeItemId() { return 0; }

	@ConfigItem(keyName = "superiorPotion", name = "Use Superior potion", description = "Enable automatic drinking when its item ID is configured", position = 10)
	default boolean superiorPotion() { return false; }

	@ConfigItem(keyName = "superiorPotionItemId", name = "Superior potion item ID", description = "Custom server item ID; leave 0 until confirmed", position = 11)
	default int superiorPotionItemId() { return 0; }
