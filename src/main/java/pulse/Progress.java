package pulse;

import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.Team;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import java.util.*;
import java.util.regex.Pattern;

public class Progress {
    static int kills;
    private static final Pattern QUEST = Pattern.compile("(?iu)(квест|задани|убито|quest|kill).*?\\d+\\s*/\\s*\\d+");
    private static final Pattern MONEY = Pattern.compile("(?iu)(?:белли|бели|beli|belly)\\D*?(\\d[\\d ,.]*)|(\\d[\\d ,.]*)\\s*(?:белли|бели|beli|belly)");
    private static final Map<String, Integer> items = new HashMap<>();
    private static final ArrayDeque<String> loot = new ArrayDeque<>();
    private static Object world;
    private static long start, lootTime, moneyStart = -1, money, ticks;
    private static double xpStart;
    private static String quest = "";
    private static boolean full;

    static void init() {
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            String s = msg.getString().replaceAll("§.", "");
            if (QUEST.matcher(s).find()) quest = s.trim();
        });
    }
    // всего очков опыта по ванильной формуле
    private static double totalXp(int level, float progress) {
        double base = level <= 16 ? level*level + 6*level : level <= 31 ? 2.5*level*level - 40.5*level + 360 : 4.5*level*level - 162.5*level + 2220;
        int next = level < 16 ? 2*level+7 : level < 31 ? 5*level-38 : 9*level-158;
        return base + next*progress;
    }
    static void tick(MinecraftClient mc) {
        var p = mc.player;
        long now = System.currentTimeMillis();
        if (world != mc.world) {
            world = mc.world; items.clear(); loot.clear();
            if (start == 0) start = now;
            xpStart = -1; ticks = 0;
        }
        if (++ticks < 60 || ticks % 10 != 0) return;
        if (xpStart < 0) { xpStart = totalXp(p.experienceLevel, p.experienceProgress); start = now; kills = 0; moneyStart = -1; }

        Map<String, Integer> current = new HashMap<>();
        int free = 0;
        for (int i = 0; i < 36; i++) {
            var st = p.getInventory().getStack(i);
            if (st.isEmpty()) free++;
            else current.merge(st.getName().getString(), st.getCount(), Integer::sum);
        }
        if (mc.currentScreen == null && !items.isEmpty()) current.forEach((name, n) -> {
            int diff = n - items.getOrDefault(name, 0);
            if (diff > 0) { loot.addFirst("+" + diff + " " + name); lootTime = now; }
        });
        while (loot.size() > 4) loot.removeLast();
        items.clear(); items.putAll(current);

        if (Config.Mod.BAGFULL.on && free <= 2 && !full) {
            p.sendMessage(Text.literal("§cРюкзак почти полон!"), true);
            p.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.5f);
        }
        full = free <= 2;

        var board = mc.world.getScoreboard();
        var side = board.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (side != null) for (var e : board.getScoreboardEntries(side)) {
            String line = Team.decorateName(board.getScoreHolderTeam(e.owner()), e.name()).getString().replaceAll("§.", "");
            var found = MONEY.matcher(line);
            if (!found.find()) continue;
            String digits = (found.group(1) != null ? found.group(1) : found.group(2)).replaceAll("\\D", "");
            if (digits.length() > 15) continue;
            money = Long.parseLong(digits);
            if (moneyStart < 0) moneyStart = money;
        }
    }
    static void hud(DrawContext g, MinecraftClient mc) {
        var p = mc.player;
        if (xpStart < 0) return;
        List<String> lines = new ArrayList<>();
        double hours = Math.max(60_000, System.currentTimeMillis()-start) / 3_600_000.0;
        if (Config.Mod.XPRATE.on) {
            double now = totalXp(p.experienceLevel, p.experienceProgress);
            double rate = (now - xpStart) / hours;
            double left = totalXp(p.experienceLevel+1, 0) - now;
            lines.add(rate > 1 ? String.format("XP/ч %.0f, до уровня %.0f мин", rate, left/rate*60) : "XP/ч: пока нет данных");
        }
        if (Config.Mod.MONEY.on && moneyStart >= 0) lines.add(String.format("Белли %+d за сессию", money - moneyStart));
        if (Config.Mod.KILLS.on) lines.add(String.format("Убийств %d (%.0f/ч)", kills, kills/hours));
        if (Config.Mod.QUEST.on && !quest.isEmpty()) lines.add(mc.textRenderer.trimToWidth(quest, 170));
        if (Config.Mod.LOOT.on && System.currentTimeMillis()-lootTime < 6000) lines.addAll(loot);
        int y = g.getScaledWindowHeight() - 40 - lines.size()*12;
        for (String s : lines) {
            Hud.round(g, 6, y, mc.textRenderer.getWidth(s)+10, 12, 3, 0x90101018);
            g.drawText(mc.textRenderer, s, 11, y+2, 0xFFFFFFFF, true);
            y += 12;
        }
    }
}
