package com.reasonps.bankdebug;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

/**
 * Standalone RSPS bank-menu diagnostic. This plugin intentionally contains no
 * Argentavis/PvM automation or banking movement logic.
 */
@PluginDescriptor(
    name = "[P] Bank Debug",
    description = "Logs RSPS bank booth menu identifiers and action parameters.",
    tags = {"bank", "debug", "diagnostics", "rsps"},
    enabledByDefault = false
)
public class BankDebugPlugin extends Plugin
{
    private static final int BOOTH_IDENTIFIER = 32666;
    private static final int BANK_IDENTIFIER = 29;
    private static final int BOOTH_INTERACT_ACTION = 4;
    private static final int BANK_ACTION = 11;
    private static final int COLLECT_ACTION = -12;
    private static final int PRESETS_ACTION = 6;

    @Inject
    private Client client;

    @Inject
    private BankDebugConfig config;

    @Provides
    BankDebugConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(BankDebugConfig.class);
    }

    @Subscribe
    public void onMenuEntryAdded(MenuEntryAdded event)
    {
        if (!config.enabled())
        {
            return;
        }

        String option = event.getOption();
        if (option == null ||
            (!"Bank".equalsIgnoreCase(option) &&
             !"Collect".equalsIgnoreCase(option) &&
             !"Presets".equalsIgnoreCase(option)))
        {
            return;
        }

        int actionId = event.getType().getId();
        int identifier = event.getIdentifier();
        String classification = classify(option, identifier, actionId);
        String target = event.getTarget() == null ? "" : event.getTarget();

        String details = "[P] Bank Debug: " + classification
            + " | option=" + option
            + " | target=" + target
            + " | identifier=" + identifier
            + " | actionId=" + actionId
            + " | param0=" + event.getActionParam0()
            + " | param1=" + event.getActionParam1();

        client.addChatMessage(net.runelite.api.ChatMessageType.GAMEMESSAGE, "", details, null);
    }

    private static String classify(String option, int identifier, int actionId)
    {
        if ("Bank".equalsIgnoreCase(option) && identifier == BANK_IDENTIFIER && actionId == BANK_ACTION)
        {
            return "BANK";
        }
        if ("Collect".equalsIgnoreCase(option) && identifier == BANK_IDENTIFIER && actionId == COLLECT_ACTION)
        {
            return "COLLECT";
        }
        if ("Presets".equalsIgnoreCase(option) && identifier == BOOTH_IDENTIFIER && actionId == PRESETS_ACTION)
        {
            return "PRESETS";
        }
        if (identifier == BOOTH_IDENTIFIER && actionId == BOOTH_INTERACT_ACTION)
        {
            return "BOOTH INTERACTION";
        }
        return "UNMATCHED MENU ENTRY";
    }
}
