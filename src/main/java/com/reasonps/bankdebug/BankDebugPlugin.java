package com.reasonps.bankdebug;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.ChatMessageType;
import net.runelite.api.MenuAction;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetInfo;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

/**
 * Standalone RSPS bank-menu diagnostic and one-shot bank-opening test.
 * This plugin intentionally contains no banking movement or item-management logic.
 */
@PluginDescriptor(
    name = "[P] Bank Debug",
    description = "Logs RSPS bank menu identifiers and provides a one-shot bank booth test.",
    tags = {"bank", "debug", "diagnostics", "rsps"},
    enabledByDefault = false
)
public class BankDebugPlugin extends Plugin
{
    private static final int BOOTH_IDENTIFIER = 32666;
    private static final int BANK_IDENTIFIER = 30;
    private static final int BOOTH_INTERACT_ACTION = 4;
    private static final int BANK_ACTION = 11;
    private static final int COLLECT_BANK_ACTION = 12;
    private static final int COLLECT_BOOTH_ACTION = 5;
    private static final int PRESETS_ACTION = 6;
    private static final int BANK_OPEN_TIMEOUT_TICKS = 10;

    @Inject
    private Client client;

    @Inject
    private BankDebugConfig config;

    @Provides
    BankDebugConfig provideConfig(ConfigManager configManager)
    {
        return configManager.getConfig(BankDebugConfig.class);
    }

    private boolean testWasEnabled;
    private boolean testWaitingForBank;
    private int testTicksRemaining;

    @Override
    protected void shutDown()
    {
        stopBankTest("Plugin stopped.");
    }

    @Subscribe
    public void onGameTick(GameTick event)
    {
        boolean enabled = config.bankTestEnabled();

        if (enabled && !testWasEnabled)
        {
            startBankTest();
        }
        else if (!enabled && testWasEnabled)
        {
            stopBankTest("Bank test stopped by user.");
        }

        testWasEnabled = enabled;

        if (!testWaitingForBank)
        {
            return;
        }

        Widget bankContainer = client.getWidget(WidgetInfo.BANK_CONTAINER);
        if (bankContainer != null && !bankContainer.isHidden())
        {
            testWaitingForBank = false;
            client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[P] Bank Debug: SUCCESS - bank interface opened.", null);
            return;
        }

        if (--testTicksRemaining <= 0)
        {
            testWaitingForBank = false;
            client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[P] Bank Debug: TIMEOUT - bank interface did not open within 10 ticks. Disable and re-enable the test to retry.", null);
        }
    }

    private void startBankTest()
    {
        if (testWaitingForBank)
        {
            return;
        }

        Widget bankContainer = client.getWidget(WidgetInfo.BANK_CONTAINER);
        if (bankContainer != null && !bankContainer.isHidden())
        {
            client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[P] Bank Debug: Bank is already open. Close it before starting the test.", null);
            return;
        }

        testWaitingForBank = true;
        testTicksRemaining = BANK_OPEN_TIMEOUT_TICKS;
        client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[P] Bank Debug: START - sending Bank booth interaction (id=32666, action=4, param0=56, param1=50).", null);

        // Replays the observed booth menu entry: action 4 is GAME_OBJECT_SECOND_OPTION in this client.
        client.menuAction(
            56,
            50,
            MenuAction.GAME_OBJECT_SECOND_OPTION,
            BOOTH_IDENTIFIER,
            -1,
            "Bank",
            "Bank booth"
        );
    }

    private void stopBankTest(String message)
    {
        if (testWaitingForBank || testWasEnabled)
        {
            testWaitingForBank = false;
            client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "[P] Bank Debug: " + message, null);
        }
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

        int actionId = event.getType();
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

        client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", details, null);
    }

    private static String classify(String option, int identifier, int actionId)
    {
        if ("Bank".equalsIgnoreCase(option) && identifier == BANK_IDENTIFIER && actionId == BANK_ACTION)
        {
            return "BANK";
        }
        if ("Collect".equalsIgnoreCase(option) &&
            ((identifier == BANK_IDENTIFIER && actionId == COLLECT_BANK_ACTION) ||
             (identifier == BOOTH_IDENTIFIER && actionId == COLLECT_BOOTH_ACTION)))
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
