package me.everyone.oculusai.ui.menu.checks;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.punishment.Animations;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Picks what is played before a kick or a ban. */
public final class AnimationMenu extends Menu {

    private static final int[] SLOTS = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};
    private static final int SLOT_BACK = 27;

    private final Runnable back;

    public AnimationMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("punish-simple.animation.title"));
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected void build() {
        String current = plugin.config().punishmentAnimation();
        for (int i = 0; i < Animations.ALL.size() && i < SLOTS.length; i++) {
            String id = Animations.ALL.get(i);
            boolean chosen = id.equals(current);
            List<String> lore = new ArrayList<>();
            if (Animations.isRandomPool(id)) {
                lore.add(plugin.lang().textOr("punish-menu." + id + "-note",
                        plugin.lang().text("punish-menu.random-note")));
            }
            lore.add(plugin.lang().text(chosen
                    ? "punish-menu.animation-chosen" : "punish-menu.animation-pick"));
            ItemStack icon = item(icon(id),
                    heading(ChatColor.stripColor(plugin.lang().textOr("kickanim." + id, id))), lore);
            if (chosen) {
                glow(icon);
            }
            button(SLOTS[i], icon, () -> {
                plugin.getConfig().set("punishment.animation", id);
                plugin.saveConfig();
                plugin.reloadEverything();
                refresh();
            });
        }
        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null), () -> afterClick(back));
    }

    static Material icon(String id) {
        return switch (id) {
            case Animations.ASCEND -> Material.FEATHER;
            case Animations.VORTEX -> Material.ENDER_EYE;
            case Animations.LIGHTNING -> Material.BLAZE_ROD;
            case Animations.WARDEN -> {
                Material sculk = Material.matchMaterial("SCULK_SHRIEKER");
                yield sculk != null ? sculk : Material.SOUL_LANTERN;
            }
            case Animations.TCK_BUS -> Material.MINECART;
            case Animations.FPV_DRONE -> Material.TNT;
            case Animations.RANDOM -> Material.ENDER_PEARL;
            case Animations.RANDOM_CLASSIC -> Material.NETHER_STAR;
            case Animations.RANDOM_RU -> Material.FIRE_CHARGE;
            default -> Material.BARRIER;
        };
    }
}
