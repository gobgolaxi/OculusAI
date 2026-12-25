package me.everyone.oculusai.ui;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

public final class Sidebar {

    public static final int MAX_LINES = 15;
    private static final int PREFIX_LIMIT = 64;

    private final Scoreboard board;
    private Objective objective;
    private final List<String> shown = new ArrayList<>();
    private String title;

    public Sidebar(String title) {
        this.board = Bukkit.getScoreboardManager().getNewScoreboard();
        this.title = title;
        restoreObjective();
    }

    private void restoreObjective() {
        objective = board.getObjective("oai_side");
        if (objective == null) {
            objective = board.registerNewObjective("oai_side", "dummy", title);
            hideScoreNumbers();
        }
        if (objective.getDisplaySlot() != DisplaySlot.SIDEBAR) {
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        }
    }

    private void hideScoreNumbers() {
        try {
            Class<?> format = Class.forName("io.papermc.paper.scoreboard.numbers.NumberFormat");
            Object blank = format.getMethod("blank").invoke(null);
            Objective.class.getMethod("numberFormat", format).invoke(objective, blank);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    public void show(Player player) {
        if (player.getScoreboard() != board) {
            player.setScoreboard(board);
        }
    }

    public void title(String value) {
        restoreObjective();
        if (!value.equals(title)) {
            objective.setDisplayName(value);
            title = value;
        }
    }

    public void lines(List<String> lines) {
        int count = Math.min(lines.size(), MAX_LINES);
        List<String> next = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String text = lines.get(i);
            next.add(text);
            String entry = entry(i);
            Team team = board.getTeam("oai_line_" + i);
            boolean created = team == null;
            if (created) {
                team = board.registerNewTeam("oai_line_" + i);
            }
            if (!team.hasEntry(entry)) {
                team.addEntry(entry);
            }
            if (created || i >= shown.size() || !text.equals(shown.get(i))) {
                setLine(team, text);
            }
            int score = count - i;
            if (!objective.getScore(entry).isScoreSet() || objective.getScore(entry).getScore() != score) {
                objective.getScore(entry).setScore(score);
            }
        }
        for (int i = count; i < shown.size(); i++) {
            board.resetScores(entry(i));
        }
        shown.clear();
        shown.addAll(next);
    }

    private static void setLine(Team team, String text) {
        try {
            team.setPrefix(text);
        } catch (IllegalArgumentException tooLong) {
            if (text.length() <= PREFIX_LIMIT) {
                throw tooLong;
            }
            // Older servers limit the encoded prefix, including RGB formatting.
            String plain = ChatColor.stripColor(text);
            int end = Math.min(plain.length(), PREFIX_LIMIT);
            if (end > 0 && Character.isHighSurrogate(plain.charAt(end - 1))) {
                end--;
            }
            team.setPrefix(plain.substring(0, end));
        }
    }

    private static String entry(int index) {
        return ChatColor.values()[index].toString() + ChatColor.RESET;
    }
}
