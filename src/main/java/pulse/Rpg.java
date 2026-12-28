package pulse;

import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import java.nio.file.*;
import java.util.*;

public class Rpg {
    private record Way(String place, int x, int y, int z, String name) {}
    private record Hit(float amount, long time) {}
    private static final List<Way> ways = new ArrayList<>();
    private static final ArrayDeque<Hit> hits = new ArrayDeque<>();
    private static final Map<String, Long> kills = new LinkedHashMap<>();
    private static LivingEntity target;
    private static float lastHp;
    private static long attackTime;
    private static KeyBinding add, del;
    private static String cdText = "";
    private static long cdTime;

    static void addWay(String place, int x, int y, int z, String name) {
        ways.add(new Way(place, x, y, z, name.replace('\t', ' ').trim()));
        save();
    }
    static void labels(net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext c, MinecraftClient mc, net.minecraft.client.util.math.MatrixStack ms) {
        if (!Config.Mod.WAYPOINTS.on) return;
        var cam = c.camera().getPos();
        String here = place(mc);
        for (var w : ways) {
            if (!w.place.equals(here)) continue;
            var d = new net.minecraft.util.math.Vec3d(w.x+0.5, w.y+2.8, w.z+0.5).subtract(cam);
            double dist = d.length();
            if (dist > 20) d = d.multiply(20/dist);
            ms.push();
            ms.translate(d.x, d.y, d.z);
            ms.multiply(c.camera().getRotation());
            ms.scale(0.035f, -0.035f, 0.035f);
            String s = w.name + "  " + (int)dist + " м";
            mc.textRenderer.draw(s, -mc.textRenderer.getWidth(s)/2f, 0, 0xFFFFD166, false, ms.peek().getPositionMatrix(), c.consumers(),
                    net.minecraft.client.font.TextRenderer.TextLayerType.SEE_THROUGH, 0x80000000,
                    net.minecraft.client.render.LightmapTextureManager.MAX_LIGHT_COORDINATE);
            ms.pop();
        }
    }

    /** Метка, на голограмму которой наведён прицел, или null. */
    private static Way aimedWay(MinecraftClient mc) {
        var cam = mc.gameRenderer.getCamera();
        var look = net.minecraft.util.math.Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
        String here = place(mc);
        Way best = null;
        double bestAngle = Double.MAX_VALUE;
        for (var w : ways) {
            if (!w.place.equals(here)) continue;
            var d = new net.minecraft.util.math.Vec3d(w.x+0.5, w.y+2.9, w.z+0.5).subtract(cam.getPos());
            double angle = Math.acos(Math.max(-1, Math.min(1, look.dotProduct(d.normalize()))));
            // голограмма не рисуется дальше 20 блоков, поэтому размер считаем от этого расстояния
            double limit = Math.max(Math.toRadians(4), Math.min(Math.toRadians(15), Math.atan(1.5 / Math.min(d.length(), 20))));
            if (angle < limit && angle < bestAngle) { best = w; bestAngle = angle; }
        }
        return best;
    }
    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("healvisuals-waypoints.txt"); }

    static void init() {
        add = KeyBindingHelper.registerKeyBinding(new KeyBinding("Метка с названием", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_N, "HealVisuals"));
        del = KeyBindingHelper.registerKeyBinding(new KeyBinding("Удалить метку", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, "HealVisuals"));
        try {
            for (String line : Files.readAllLines(file())) {
                String[] a = line.split("\t");
                ways.add(new Way(a[0], Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]), a.length > 4 ? a[4] : "Остров"));
            }
        } catch (Exception ignored) {}
        ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            String s = msg.getString().toLowerCase();
            var p = MinecraftClient.getInstance().player;
            if (overlay && s.matches("(?s).*(кд|cooldown|перезаряд|откат).*")) { cdText = msg.getString(); cdTime = System.currentTimeMillis(); }
            if (!overlay && p != null && Config.Mod.ALERTS.on && s.matches("(?s).*(босс|boss|ивент|event|фрукт|fruit).*"))
                p.playSound(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 0.6f);
        });
    }
    private static String place(MinecraftClient mc) {
        var s = mc.getCurrentServerEntry();
        return (s == null ? "local" : s.address) + "|" + mc.world.getRegistryKey().getValue();
    }
    private static void save() {
        try { Files.write(file(), ways.stream().map(w -> w.place+"\t"+w.x+"\t"+w.y+"\t"+w.z+"\t"+w.name).toList()); } catch (Exception ignored) {}
    }
    static void attacked(Entity e) {
        if (!(e instanceof LivingEntity l)) return;
        if (l != target) { target = l; lastHp = l.getHealth(); }
        attackTime = System.currentTimeMillis();
    }
    static void tick(MinecraftClient mc) {
        var p = mc.player;
        long now = System.currentTimeMillis();
        while (add.wasPressed()) {
            var aimed = Config.Mod.WAYPOINTS.on ? aimedWay(mc) : null;
            if (aimed != null) {
                ways.remove(aimed); save();
                p.sendMessage(Text.literal("Метка убрана: " + aimed.name), true);
            } else mc.setScreen(new NameScreen(place(mc), p.getBlockX(), p.getBlockY(), p.getBlockZ()));
        }
        // цель под прицелом при использовании скилла (ПКМ)
        if (mc.options.useKey.isPressed() && mc.targetedEntity != null) attacked(mc.targetedEntity);
        while (del.wasPressed()) {
            String here = place(mc);
            ways.stream().filter(w -> w.place.equals(here)).min(Comparator.comparingDouble(w -> p.squaredDistanceTo(w.x, w.y, w.z)))
                    .ifPresent(w -> { ways.remove(w); save(); p.sendMessage(Text.literal("Метка убрана"), true); });
        }
        if (target != null) {
            float hp = target.getHealth();
            if (now - attackTime < 3000 && hp < lastHp) hits.add(new Hit(lastHp - hp, now));
            lastHp = hp;
            if ((hp <= 0 || (target.isRemoved() && hp < target.getMaxHealth()*0.25f)) && now - attackTime < 5000) {
                Progress.kills++;
                if (target.hasCustomName() || target.getMaxHealth() >= 40) kills.put(target.getName().getString(), now);
                target = null;
            }
        }
        while (!hits.isEmpty() && now - hits.peek().time > 5000) hits.poll();
    }
    private static void line(DrawContext g, MinecraftClient mc, String s, int x, int y) {
        int w = mc.textRenderer.getWidth(s)+12;
        Hud.round(g, x-w/2, y, w, 15, 5, 0x90101018);
        g.drawCenteredTextWithShadow(mc.textRenderer, s, x, y+4, 0xFFFFFFFF);
    }
    static void hud(DrawContext g, MinecraftClient mc) {
        var p = mc.player;
        int W = g.getScaledWindowWidth(), H = g.getScaledWindowHeight(), y = 28;
        long now = System.currentTimeMillis();
        if (Config.Mod.WAYPOINTS.on) {
            String here = place(mc);
            int n = 0;
            for (var w : ways) {
                if (!w.place.equals(here) || n++ >= 4) continue;
                double dx = w.x+0.5-p.getX(), dz = w.z+0.5-p.getZ();
                double rel = net.minecraft.util.math.MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(-dx, dz)) - p.getYaw());
                String arrow = Math.abs(rel) < 30 ? "↑" : Math.abs(rel) > 150 ? "↓" : rel > 0 ? "→" : "←";
                line(g, mc, arrow+" "+w.name+": "+(int)Math.hypot(dx,dz)+" м", W/2, y);
                y += 17;
            }
        }
        int rx = W-75, ry = H/2-60;
        if (Config.Mod.BOSSES.on) {
            int n = 0;
            for (var e : mc.world.getEntities())
                if (n < 4 && e instanceof LivingEntity l && l != p && !l.isPlayer() && (l.hasCustomName() || l.getMaxHealth() >= 40) && l.isAlive()
                        && !l.isInvisibleTo(p) && p.distanceTo(l) < 48 && p.canSee(l)) {
                    line(g, mc, mc.textRenderer.trimToWidth(l.getName().getString(), 70)+" "+(int)l.getHealth()+"HP "+(int)p.distanceTo(l)+"м", rx, ry);
                    ry += 17; n++;
                }
        }
        if (Config.Mod.DPS.on && !hits.isEmpty()) {
            float sum = 0; for (var h : hits) sum += h.amount;
            line(g, mc, String.format(Locale.US, "DPS %.1f", sum/5), rx, ry); ry += 17;
        }
        if (Config.Mod.BOSSTIME.on) {
            kills.values().removeIf(t -> now - t > 3_600_000);
            for (var k : kills.entrySet()) {
                long s = (now - k.getValue())/1000;
                line(g, mc, mc.textRenderer.trimToWidth(k.getKey(), 80)+String.format(" %d:%02d", s/60, s%60), rx, ry);
                ry += 17;
            }
        }
        if (Config.Mod.COOLDOWNS.on && now - cdTime < 2000) line(g, mc, cdText, W/2, H-80);
        if (Config.Mod.COOLDOWNS.on) {
            int x = W/2-90;
            for (int i = 0; i < 9; i++) {
                var st = p.getInventory().getStack(i);
                float cd = st.isEmpty() ? 0 : p.getItemCooldownManager().getCooldownProgress(st, 0);
                if (cd <= 0) continue;
                Hud.round(g, x+i*20, H-62, 18, 22, 4, 0x90101018);
                g.drawItem(st, x+i*20+1, H-61);
                g.fill(x+i*20+2, H-43, x+i*20+2+(int)(14*(1-cd)), H-41, Config.flow(0,255));
            }
        }
    }
}
