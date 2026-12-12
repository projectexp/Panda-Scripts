package com.reasonps.bankdebug;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("pandaBankDebug")
public interface BankDebugConfig extends Config
{
    @ConfigItem(
        keyName = "enabled",
        name = "Enable diagnostics",
        description = "Print Bank, Collect and Presets menu identifiers to the game chat.",
        position = 0
    )
    default boolean enabled()
    {
        return false;
    }
}
