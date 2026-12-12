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

    @ConfigItem(
        keyName = "bankTestEnabled",
        name = "Start / Stop bank test",
        description = "When enabled, sends one Bank booth interaction and checks whether the bank interface opens. Disable to stop the test.",
        position = 1
    )
    default boolean bankTestEnabled()
    {
        return false;
    }
}
