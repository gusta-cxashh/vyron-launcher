package dev.vyron.client;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;

/** Client-only rendering for cosmetics worn by Vyron players. */
public final class PlayerCosmetics {
    private static ResourceLocation winterCape;

    /** Custom capes do not depend on the vanilla cape preference or texture. */
    public static boolean allowCapeGate(boolean vanilla, AbstractClientPlayer player) {
        return vanilla || player != null && player.getGameProfile() != null
            && hasCape(player.getUniqueID(), player.getGameProfile().getName());
    }

    public static ResourceLocation capeTexture(AbstractClientPlayer player, ResourceLocation original) {
        if (player == null || !hasCape(player.getUniqueID(),player.getGameProfile().getName())) return original;
        ResourceLocation texture = previewTexture();
        return texture == null ? original : texture;
    }

    static ResourceLocation previewTexture() {
        try {
            if (winterCape == null) {
                try (InputStream in = PlayerCosmetics.class.getResourceAsStream("/dev/vyron/assets/cape-winter.png")) {
                    if (in == null) return null;
                    BufferedImage image = ImageIO.read(in);
                    if (image == null || image.getWidth() != 64 || image.getHeight() != 32) return null;
                    winterCape = Minecraft.getMinecraft().getTextureManager()
                        .getDynamicTextureLocation("vyron_winter_cape", new DynamicTexture(image));
                }
            }
            return winterCape;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean hasCape(UUID id,String name) {
        if (id == null) return false;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.thePlayer != null && id.equals(mc.thePlayer.getUniqueID()))
            return CosmeticsStore.capeEquipped();
        return PlayerPresence.hasCape(id,name);
    }
    private PlayerCosmetics() { }
}
