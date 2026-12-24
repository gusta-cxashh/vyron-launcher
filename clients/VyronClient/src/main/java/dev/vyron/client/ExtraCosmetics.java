package dev.vyron.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RenderPlayer;
import org.lwjgl.opengl.GL11;

/** Client-side cosmetic meshes attached to the player's animated model. */
public final class ExtraCosmetics {
    private static final int RED=0xA81932, LIGHT=0xE53B4D, DARK=0x641326, GOLD=0xF5BC55, WHITE=0xFFF1DC;

    private static boolean has(AbstractClientPlayer p,String item) {
        return PlayerPresence.hasCosmetic(p.getUniqueID(),p.getGameProfile().getName(),item);
    }
    public static void render(AbstractClientPlayer player) {
        if (player==null || player.isInvisible() || player.getGameProfile()==null) return;
        boolean wings=has(player,CosmeticsStore.WINTER_WINGS), hat=has(player,CosmeticsStore.WINTER_HAT),
            shield=has(player,CosmeticsStore.WINTER_SHIELD);
        if (!wings && !hat && !shield) return;
        Minecraft mc=Minecraft.getMinecraft();
        if (mc==null) return;
        Render<?> renderer=mc.getRenderManager().getEntityRenderObject(player);
        if (!(renderer instanceof RenderPlayer)) return;
        Object main=((RenderPlayer)renderer).getMainModel();
        if (!(main instanceof ModelBiped)) return;
        ModelBiped model=(ModelBiped)main;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_CURRENT_BIT|GL11.GL_LIGHTING_BIT|GL11.GL_TEXTURE_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_CULL_FACE);
        try {
            if (wings) {
                GL11.glPushMatrix();
                model.bipedBody.postRender(0.0625f);
                GL11.glScalef(0.0625f,0.0625f,0.0625f);
                float flap=(float)Math.sin(player.ticksExisted*0.12)*7f;
                wing(1,flap); wing(-1,-flap);
                GL11.glPopMatrix();
            }
            if (hat) {
                GL11.glPushMatrix();
                model.bipedHead.postRender(0.0625f);
                GL11.glScalef(0.0625f,0.0625f,0.0625f);
                box(-5,-9,-5,10,1,10,WHITE);
                box(-4,-11,-4,8,2,8,RED);
                box(-3,-13,-3,6,2,6,LIGHT);
                box(-1,-14,-2,4,1,4,RED);
                box(2,-15,-1,2,2,2,WHITE);
                GL11.glPopMatrix();
            }
            if (shield) {
                GL11.glPushMatrix();
                model.bipedLeftArm.postRender(0.0625f);
                GL11.glScalef(0.0625f,0.0625f,0.0625f);
                box(-3,1,-4,8,8,1,GOLD);
                box(-2,2,-4.3f,6,7,0.7f,RED);
                box(-1,9,-4,4,2,1,GOLD);
                box(0,4,-4.6f,2,4,0.5f,WHITE);
                box(-1,5,-4.7f,4,2,0.5f,WHITE);
                GL11.glPopMatrix();
            }
        } finally { GL11.glPopAttrib(); }
    }
    private static void wing(int side,float flap) {
        GL11.glPushMatrix();
        GL11.glTranslatef(side*2f,2f,3.2f);
        GL11.glRotatef(side*flap,0,1,0);
        GL11.glScalef(side,1,1);
        box(0,0,0,3,7,1.4f,DARK);
        box(2,-1,0,3,8,1.3f,RED);
        box(4,-2,0,3,8,1.2f,LIGHT);
        box(6,-3,0,3,7,1.1f,RED);
        box(8,-4,0,3,6,1, LIGHT);
        box(10,-5,0,2,5,1,RED);
        box(3,6,0,2,4,1,RED);
        box(5,5,0,2,4,1,WHITE);
        box(7,3,0,2,4,1,WHITE);
        box(9,1,0,2,4,1,WHITE);
        GL11.glPopMatrix();
    }
    private static void color(int rgb,float light) {
        GL11.glColor4f(((rgb>>16)&255)*light/255f,((rgb>>8)&255)*light/255f,(rgb&255)*light/255f,1);
    }
    private static void v(float x,float y,float z) { GL11.glVertex3f(x,y,z); }
    private static void box(float x,float y,float z,float w,float h,float d,int c) {
        float X=x+w,Y=y+h,Z=z+d;
        GL11.glBegin(GL11.GL_QUADS);
        color(c,1f); v(x,y,z);v(X,y,z);v(X,Y,z);v(x,Y,z);
        color(c,.78f); v(X,y,Z);v(x,y,Z);v(x,Y,Z);v(X,Y,Z);
        color(c,.88f); v(x,y,Z);v(x,y,z);v(x,Y,z);v(x,Y,Z);
        color(c,.9f); v(X,y,z);v(X,y,Z);v(X,Y,Z);v(X,Y,z);
        color(c,1f); v(x,y,Z);v(X,y,Z);v(X,y,z);v(x,y,z);
        color(c,.7f); v(x,Y,z);v(X,Y,z);v(X,Y,Z);v(x,Y,Z);
        GL11.glEnd();
    }
    private ExtraCosmetics() { }
}
