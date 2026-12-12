package com.reasonps.bandos;

import java.awt.Color;
import java.awt.Font;
import net.runelite.client.config.Alpha;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup("bandosprayer")
public interface BandosConfig extends Config {

    enum FontStyle {
        PLAIN("Plain", Font.PLAIN),
        BOLD("Bold", Font.BOLD),
        ITALIC("Italic", Font.ITALIC);

        private final String label;
        private final int awt;

        FontStyle(String label, int awt) {
            this.label = label;
            this.awt = awt;
        }

        public int awt() {
            return awt;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    enum OffensivePrayer {
        PIETY("Piety", "piety"),
        RIGOUR("Rigour", "rigour"),
        AUGURY("Augury", "augury");

        private final String label;
        public final String widgetKey;

        OffensivePrayer(String label, String widgetKey) {
            this.label = label;
            this.widgetKey = widgetKey;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    @ConfigSection(name = "NPC Overlay", description = "Overlays drawn on the boss and minions", position = 10)
    String npcOverlay = "npcOverlay";

    @ConfigSection(name = "Loot", description = "Pick up drops after the boss dies", position = 30)
    String loot = "loot";

    @ConfigSection(name = "Tuning", description = "Timing calibration for this server", position = 40,
            closedByDefault = true)
    String tuning = "tuning";

    // ---- main -------------------------------------------------------------------------------
    @ConfigItem(keyName = "autoPray", name = "Auto pray", position = 0,
            description = "Automatically switch protection prayers for Graardor and his minions")
    default boolean autoPray() {
        return true;
    }

    @ConfigItem(keyName = "disableOffensive", name = "Disable offensive", position = 1,
            description = "Do not automatically activate an offensive prayer")
    default boolean disableOffensive() {
        return false;
    }

    @ConfigItem(keyName = "offensivePrayer", name = "Offensive prayer", position = 2,
            description = "Offensive prayer to keep on while fighting (ignored if 'Disable offensive' is on)")
    default OffensivePrayer offensivePrayer() {
        return OffensivePrayer.RIGOUR;
    }

    @ConfigItem(keyName = "prayerOverlay", name = "Enable prayer overlay", position = 3,
            description = "Show a countdown badge on the next protection prayer in the prayer book; 1 is the final tick to switch")
    default boolean prayerOverlay() {
        return true;
    }

    @ConfigItem(keyName = "ignoreNonAttacking", name = "Ignore non-attacking", position = 4,
            description = "Ignore NPCs (and their projectiles) that are not targeting you")
    default boolean ignoreNonAttacking() {
        return false;
    }

    // ---- NPC overlay ------------------------------------------------------------------------
    @ConfigItem(keyName = "showAttackTicks", name = "Show attack ticks", position = 11, section = npcOverlay,
            description = "Draw the ticks until each NPC's next attack above it")
    default boolean showAttackTicks() {
        return true;
    }

    @ConfigItem(keyName = "fontStyle", name = "Font style", position = 12, section = npcOverlay,
            description = "Style of the tick counter")
    default FontStyle fontStyle() {
        return FontStyle.BOLD;
    }

    @Range(min = 8, max = 48)
    @ConfigItem(keyName = "fontSize", name = "Font size", position = 13, section = npcOverlay,
            description = "Size of the tick counter")
    default int fontSize() {
        return 20;
    }

    @Range(min = -100, max = 300)
    @ConfigItem(keyName = "fontOffset", name = "Font offset", position = 14, section = npcOverlay,
            description = "Height of the tick counter above the NPC")
    default int fontOffset() {
        return 25;
    }

    @ConfigItem(keyName = "changeTickColor", name = "Change tick color", position = 15, section = npcOverlay,
            description = "Colour the tick counter by minion type (the boss stays white)")
    default boolean changeTickColor() {
        return true;
    }

    @Alpha
    @ConfigItem(keyName = "meleeMinionColor", name = "Melee minion", position = 16, section = npcOverlay,
            description = "Sergeant Strongstack")
    default Color meleeMinionColor() {
        return Color.RED;
    }

    @Alpha
    @ConfigItem(keyName = "rangeMinionColor", name = "Range minion", position = 17, section = npcOverlay,
            description = "Sergeant Grimspike")
    default Color rangeMinionColor() {
        return Color.GREEN;
    }

    @Alpha
    @ConfigItem(keyName = "mageMinionColor", name = "Mage minion", position = 18, section = npcOverlay,
            description = "Sergeant Steelwill")
    default Color mageMinionColor() {
        return Color.CYAN;
    }

    @Alpha
    @ConfigItem(keyName = "hitSquaresColor", name = "Hit squares", position = 19, section = npcOverlay,
            description = "Outline of the tiles each tracked NPC occupies (set alpha to 0 to hide)")
    default Color hitSquaresColor() {
        // Keep the default overlay clean; enable a colour here if tile outlines are wanted.
        return new Color(255, 0, 255, 0);
    }

    // ---- loot -------------------------------------------------------------------------------
    @ConfigItem(keyName = "lootEnabled", name = "Looting", position = 31, section = loot,
            description = "Automatically loot configured items after the boss is killed")
    default boolean lootEnabled() {
        return false;
    }

    @ConfigItem(keyName = "lootItems", name = "Loot item IDs / names", position = 32, section = loot,
            description = "Item IDs or exact item names to loot, separated by commas or new lines")
    default String lootItems() {
        return "";
    }

    // ---- tuning -----------------------------------------------------------------------------
    @Range(min = 0, max = 3)
    @ConfigItem(keyName = "meleeHitDelay", name = "Melee hit delay (ticks)", position = 41, section = tuning,
            description = "Ticks between a melee animation starting and the hit landing. 0 = same tick (OSRS)")
    default int meleeHitDelay() {
        return 0;
    }

    @Range(min = 0, max = 2)
    @ConfigItem(keyName = "switchEarly", name = "Switch early (ticks)", position = 42, section = tuning,
            description = "Switch prayers this many ticks earlier than normal. Raise only if you see late switches")
    default int switchEarly() {
        return 0;
    }
}
