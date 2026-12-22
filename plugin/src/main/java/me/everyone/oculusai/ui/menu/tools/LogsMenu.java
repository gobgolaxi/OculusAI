package me.everyone.oculusai.ui.menu.tools;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.network.ApiDiagnostic;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

public final class LogsMenu extends Menu {
    public static final class Buffer extends Handler {
        private static final int CAPACITY = 84;
        private final ArrayDeque<List<String>> entries = new ArrayDeque<>();

        @Override
        public synchronized void publish(LogRecord record) {
            Throwable error = record.getThrown();
            if (!(record instanceof ApiDiagnostic)
                    && record.getLevel().intValue() < Level.WARNING.intValue()) {
                return;
            }
            List<String> lines = new ArrayList<>();
            lines.add(ChatColor.GRAY.toString() + Instant.ofEpochMilli(record.getMillis()));
            if (record instanceof ApiDiagnostic) {
                for (String line : record.getMessage().split("; ")) {
                    lines.add(ChatColor.YELLOW + line);
                }
            }
            if (error != null) {
                lines.add(ChatColor.RED + error.getClass().getName());
                StackTraceElement[] frames = error.getStackTrace();
                for (int i = 0; i < Math.min(7, frames.length); i++) {
                    lines.add(ChatColor.GRAY + frames[i].getClassName() + "." + frames[i].getMethodName()
                            + ":" + frames[i].getLineNumber());
                }
            } else {
                lines.add(ChatColor.RED + record.getLevel().getName());
                if (record.getSourceClassName() != null) lines.add(ChatColor.GRAY + record.getSourceClassName());
                if (record.getSourceMethodName() != null) lines.add(ChatColor.GRAY + record.getSourceMethodName());
            }
            // Exception messages can contain credentials, URLs, or user input.
            if (entries.size() == CAPACITY) entries.removeLast();
            entries.addFirst(List.copyOf(lines));
        }

        public synchronized List<List<String>> snapshot() {
            return List.copyOf(entries);
        }

        @Override public void flush() {}
        @Override public void close() {}
    }

    private final List<List<String>> entries;
    private int page;

    public LogsMenu(OculusAI plugin, Player viewer, List<List<String>> entries) {
        super(plugin, viewer);
        this.entries = entries;
    }

    @Override protected String title() { return plugin.theme().title("Logs"); }
    @Override protected int size() { return 45; }
    @Override protected boolean requiresInteractPermission() { return false; }

    @Override
    protected void build() {
        int[] slots = grid();
        int start = page * slots.length;
        if (entries.isEmpty()) {
            set(22, item(Material.PAPER, ChatColor.GREEN + "No recorded diagnostics", List.of()));
            return;
        }
        for (int i = 0; i < slots.length && start + i < entries.size(); i++) {
            set(slots[i], item(Material.PAPER, ChatColor.YELLOW + "Plugin diagnostic", entries.get(start + i)));
        }
        if (page > 0) button(38, item(Material.ARROW, ChatColor.WHITE + "Previous page", List.of()), () -> {
            page--;
            refresh();
        });
        if (start + slots.length < entries.size()) {
            button(42, item(Material.ARROW, ChatColor.WHITE + "Next page", List.of()), () -> {
                page++;
                refresh();
            });
        }
    }
}
