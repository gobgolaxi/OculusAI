package me.everyone.oculusai.util.ui;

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
    private final Objective objective;
    private final List<String> shown = new ArrayList<>();
    private String title;

    public Sidebar(String title) {
        this.board = Bukkit.getScoreboardManager().getNewScoreboard();
        this.objective = board.registerNewObjective("oai_side", "dummy", title);
        hideScoreNumbers();
        this.objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        this.title = title;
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
            if (text.length() > PREFIX_LIMIT) {
                text = text.substring(0, PREFIX_LIMIT);
            }
            next.add(text);
            String entry = entry(i);
            Team team = team(i, entry);
            if (i >= shown.size() || !text.equals(shown.get(i))) {
                team.setPrefix(text);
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

    private Team team(int index, String entry) {
        String name = "oai_line_" + index;
        Team team = board.getTeam(name);
        if (team == null) {
            team = board.registerNewTeam(name);
            team.addEntry(entry);
        }
        return team;
    }

    private static String entry(int index) {
        return ChatColor.values()[index].toString() + ChatColor.RESET;
    }
}
