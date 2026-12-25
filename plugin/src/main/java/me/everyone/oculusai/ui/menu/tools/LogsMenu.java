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

        public synchronized void clear() {
            entries.clear();
        }

        @Override public void flush() {}
        @Override public void close() {}
    }

    private final Buffer buffer;
    private int page;

    public LogsMenu(OculusAI plugin, Player viewer, Buffer buffer) {
        super(plugin, viewer);
        this.buffer = buffer;
    }

    @Override protected String title() { return panelTitle("Logs"); }
    @Override
    protected Section section() {
        return Section.TOOLS;
    }
    @Override protected boolean requiresInteractPermission() { return false; }

    @Override
    protected void build() {
        int[] slots = grid();
        List<List<String>> entries = buffer.snapshot();
        page = Math.min(page, Math.max(0, (entries.size() - 1) / slots.length));
        pageControl(page, Math.max(0, entries.size() - 1) / slots.length + 1, this::refresh);
        int start = page * slots.length;
        if (entries.isEmpty()) {
            set(22, item(Material.PAPER, ChatColor.GREEN + "No recorded diagnostics", List.of()));
            return;
        }
        button(27, item(Material.BARRIER, ChatColor.RED + "Clear Logs",
                List.of(ChatColor.GRAY + "Clear the shared diagnostic history")), () -> {
            if (!viewer.hasPermission("oculusai.logs")) return;
            buffer.clear();
            page = 0;
            refresh();
        });
        for (int i = 0; i < slots.length && start + i < entries.size(); i++) {
            set(slots[i], item(Material.PAPER, ChatColor.YELLOW + "Plugin diagnostic", entries.get(start + i)));
        }
        if (page > 0) button(29, item(Material.ARROW, ChatColor.WHITE + "Previous page", List.of()), () -> {
            page--;
            refresh();
        });
        if (start + slots.length < entries.size()) {
            button(33, item(Material.ARROW, ChatColor.WHITE + "Next page", List.of()), () -> {
                page++;
                refresh();
            });
        }
    }
}
