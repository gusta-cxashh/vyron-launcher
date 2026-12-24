package dev.vyron.client;

import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.Entity;

public final class PlayerPresence {
    public static final char GLYPH = '\uE000';

    public static void tick() { PresenceRelay.tick(); }

    private static String mark(String name) {
        if (name == null || name.isEmpty() || name.charAt(0) == '\u00a7' && name.length() > 2
                && name.charAt(1) == 'f' && name.charAt(2) == GLYPH) return name;
        return "\u00a7f" + GLYPH + "\u00a7r " + name;
    }
    private static boolean self(UUID id) {
        Minecraft mc = Minecraft.getMinecraft();
        return id != null && mc != null && mc.theWorld != null && !mc.isSingleplayer()
            && mc.thePlayer != null && id.equals(mc.thePlayer.getUniqueID());
    }
    private static boolean visible(UUID id,String name) {
        return id != null && self(id) || PresenceRelay.contains(id,name);
    }
    public static String tabName(String name, NetworkPlayerInfo info) {
        return info != null && info.getGameProfile() != null
            && visible(info.getGameProfile().getId(),info.getGameProfile().getName())
            ? mark(name) : name;
    }
    public static String entityName(String name, Entity entity) {
        if (!(entity instanceof AbstractClientPlayer)) return name;
        AbstractClientPlayer player=(AbstractClientPlayer)entity;
        return visible(entity.getUniqueID(),player.getGameProfile().getName()) ? mark(name) : name;
    }
    public static boolean hasCape(UUID id,String name) { return PresenceRelay.hasCape(id,name); }
    public static boolean hasCosmetic(UUID id,String name,String item) {
        if (self(id)) return CosmeticsStore.isEquipped(item);
        return PresenceRelay.hasCosmetic(id,name,item);
    }
    public static float drawGlyph(float x, float y) {
        ClientLogo.drawFontGlyph(x, y);
        return 8.0f;
    }
    private PlayerPresence() {}
}
