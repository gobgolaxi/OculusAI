package me.everyone.oculusai.ui.menu.checks;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Mitigation;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class MitigationMenu extends Menu {

    private static final int SLOT_MASTER = 29;
    private static final int SLOT_BACK = 27;

    private final Runnable back;

    public MitigationMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new ProtectionMenu(plugin, viewer).open());
    }

    public MitigationMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected String title() {
        return panelTitle(text("Троллинг", "Troll Menu"));
    }

    private String text(String ru, String en) {
        return "ru".equalsIgnoreCase(plugin.config().language()) ? ru : en;
    }

    @Override
    protected void build() {
        boolean enabled = plugin.config().mitigationEnabled();
        String aimMode = plugin.mitigation().aimMode();
        String crystalMode = plugin.mitigation().crystalMode();

        // Row 0: Aim / Combat trolling & mitigation (slots 2..7)
        aimButton(2, "hits", Material.IRON_SWORD, aimMode,
                text("Снижает или отменяет урон ударов", "Reduces or cancels hit damage"));
        aimButton(3, "ghost_hits", Material.FEATHER, aimMode,
                text("Фейковые удары: 0 урона, есть звук", "Fake hits: 0 damage with hit sound"));
        aimButton(4, "uno_reverse", Material.SLIME_BALL, aimMode,
                text("Откидывает самого читера назад", "Knocks the cheater backward instead"));
        aimButton(5, "butter_fingers", Material.GOLD_INGOT, aimMode,
                text("Случайно переключает слот в руке", "Scrambles held hotbar slot on hit"));
        aimButton(6, "dizzy", Material.PUFFERFISH, aimMode,
                text("Тошнота и замедление при ударе", "Applies Nausea & Slowness on hit"));
        aimButton(7, "off", Material.GRAY_DYE, aimMode,
                text("Отключить троллинг Aim", "Disable Aim trolling"));

        // Row 1: Crystal trolling & mitigation (slots 11..14)
        crystalButton(11, "chicken_pop", Material.EGG, crystalMode,
                text("Кристалл превращается в курицу (0 урона)", "Turns crystal into a chicken (0 dmg)"));
        crystalButton(12, "confetti", Material.FIREWORK_ROCKET, crystalMode,
                text("Фейерверк с искрами вместо взрыва", "Firework burst instead of explosion"));
        crystalButton(13, "crystal_reverse", Material.ENDER_PEARL, crystalMode,
                text("Кристалл отбрасывает самого читера", "Launches the cheater back instead"));
        crystalButton(14, "off", Material.GRAY_DYE, crystalMode,
                text("Отключить троллинг кристаллов", "Disable Crystal trolling"));

        // Row 2: Troll tuning settings (slots 20..24)
        double startAt = plugin.config().mitigationStartAt();
        button(20, item(Material.COMPARATOR,
                        heading(text("Порог буфера", "Buffer threshold")),
                        List.of(
                                "§7" + text("Текущий", "Current") + " §8» §f" + Msg.round(startAt, 1),
                                "",
                                plugin.theme().accent("ЛКМ / ПКМ") + " §7±0.5 (Shift ±1.0)")),
                click -> {
                    double step = click.shift() ? 1.0D : 0.5D;
                    double next = Math.max(1.0D, Math.min(20.0D, startAt + (click.right() ? -step : step)));
                    plugin.getConfig().set("mitigation.start-at", Math.round(next * 10.0D) / 10.0D);
                    plugin.saveConfig();
                    plugin.reloadEverything();
                    refresh();
                });

        int chancePct = (int) Math.round(plugin.mitigation().trollChance() * 100.0D);
        button(21, item(Material.EMERALD,
                        heading(text("Шанс троллинга", "Troll chance")),
                        List.of(
                                "§7" + text("Текущий", "Current") + " §8» §f" + chancePct + "%",
                                "",
                                plugin.theme().accent("ЛКМ / ПКМ") + " §7±10%")),
                click -> {
                    int next = Math.max(10, Math.min(100, chancePct + (click.right() ? -10 : 10)));
                    plugin.getConfig().set("mitigation.troll-chance", next / 100.0D);
                    plugin.saveConfig();
                    refresh();
                });

        double power = plugin.mitigation().reversePower();
        button(22, item(Material.PISTON,
                        heading(text("Сила отброса", "Reverse power")),
                        List.of(
                                "§7" + text("Множитель", "Multiplier") + " §8» §f" + Msg.round(power, 1) + "×",
                                "",
                                plugin.theme().accent("ЛКМ / ПКМ") + " §7±0.1")),
                click -> {
                    double next = Math.max(0.4D, Math.min(2.5D, power + (click.right() ? -0.1D : 0.1D)));
                    plugin.getConfig().set("mitigation.reverse-power", Math.round(next * 10.0D) / 10.0D);
                    plugin.saveConfig();
                    refresh();
                });

        int durSec = plugin.mitigation().trollDurationSeconds();
        button(23, item(Material.CLOCK,
                        heading(text("Длительность", "Duration")),
                        List.of(
                                "§7" + text("Курица / эффекты", "Chicken / effects") + " §8» §f" + durSec + "s",
                                "",
                                plugin.theme().accent("ЛКМ / ПКМ") + " §7±1s")),
                click -> {
                    int next = Math.max(1, Math.min(10, durSec + (click.right() ? -1 : 1)));
                    plugin.getConfig().set("mitigation.troll-duration-sec", next);
                    plugin.saveConfig();
                    refresh();
                });

        boolean fx = plugin.mitigation().trollEffects();
        ItemStack fxIcon = item(fx ? Material.NOTE_BLOCK : Material.GRAY_DYE,
                heading(text("Звуки и частицы", "Sounds & Particles")),
                List.of("§7" + text("Статус", "Status") + " §8» "
                        + (fx ? "§a" + text("Вкл", "On") : "§7" + text("Выкл", "Off"))));
        if (fx) {
            glow(fxIcon);
        }
        button(24, fxIcon, () -> {
            plugin.getConfig().set("mitigation.troll-effects", !fx);
            plugin.saveConfig();
            refresh();
        });

        // Master toggle
        ItemStack masterIcon = item(enabled ? Material.REDSTONE_TORCH : Material.LEVER,
                heading(text("Троллинг / Подавление", "Trolling / Mitigation")) + " §8· "
                        + (enabled ? "§a" + text("Вкл", "On") : "§7" + text("Выкл", "Off")),
                List.of("§7" + text("Общий переключатель", "Master toggle")));
        if (enabled) {
            glow(masterIcon);
        }
        button(SLOT_MASTER, masterIcon, () -> {
            plugin.getConfig().set("mitigation.enabled", !enabled);
            plugin.saveConfig();
            plugin.reloadEverything();
            refresh();
        });

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(back));
    }

    private void aimButton(int slot, String id, Material mat, String current, String desc) {
        boolean selected = id.equals(current);
        ItemStack icon = item(mat,
                heading("Aim · " + Mitigation.displayMode(id)),
                List.of(
                        selected ? "§a● " + text("Выбрано", "Active") : "§7○ " + text("Нажми для выбора", "Click to select"),
                        "§7" + desc));
        if (selected) {
            glow(icon);
        }
        button(slot, icon, () -> {
            plugin.getConfig().set("mitigation.aim-mode", id);
            plugin.saveConfig();
            refresh();
        });
    }

    private void crystalButton(int slot, String id, Material mat, String current, String desc) {
        boolean selected = id.equals(current);
        ItemStack icon = item(mat,
                heading("Crystal · " + Mitigation.displayMode(id)),
                List.of(
                        selected ? "§a● " + text("Выбрано", "Active") : "§7○ " + text("Нажми для выбора", "Click to select"),
                        "§7" + desc));
        if (selected) {
            glow(icon);
        }
        button(slot, icon, () -> {
            plugin.getConfig().set("mitigation.crystal-mode", id);
            plugin.saveConfig();
            refresh();
        });
    }
}
