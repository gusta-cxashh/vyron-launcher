package dev.vyron.client.launch;

import net.minecraft.launchwrapper.IClassTransformer;
import org.objectweb.asm.*;

public final class VyronTransformer implements IClassTransformer, Opcodes {
    /* Vyron Client - Copyright (c) 2026 Vyron.
     * Todos os direitos reservados sobre o codigo original.
     * Nao modifique nem redistribua sem autorizacao do titular.
     */
    private static final String HOOK = "dev/vyron/client/ClientHooks";
    private static final String MOVEMENT = "dev/vyron/client/Movement";
    private static final String PERFORMANCE = "dev/vyron/client/Performance";
    private static final String PRESENCE = "dev/vyron/client/PlayerPresence";
    private static final String COSMETICS = "dev/vyron/client/PlayerCosmetics";
    public byte[] transform(String name, String transformedName, byte[] bytes) {
        if (bytes == null) return null;
        boolean tick = "ave".equals(name) || "net.minecraft.client.Minecraft".equals(name);
        boolean hud = "avo".equals(name) || "net.minecraft.client.gui.GuiIngame".equals(name);
        boolean block = "bfr".equals(name) || "net.minecraft.client.renderer.RenderGlobal".equals(name);
        boolean screen = "axu".equals(name) || "net.minecraft.client.gui.GuiScreen".equals(name);
        boolean title = "aya".equals(name) || "net.minecraft.client.gui.GuiMainMenu".equals(name);
        boolean button = "avs".equals(name) || "net.minecraft.client.gui.GuiButton".equals(name);
        boolean multiplayer = "azh".equals(name) || "net.minecraft.client.gui.GuiMultiplayer".equals(name);
        boolean renderer = "bfk".equals(name) || "net.minecraft.client.renderer.EntityRenderer".equals(name);
        boolean player = "bew".equals(name) || "net.minecraft.client.entity.EntityPlayerSP".equals(name);
        boolean manager = "biu".equals(name) || "net.minecraft.client.renderer.entity.RenderManager".equals(name);
        boolean effects = "bec".equals(name) || "net.minecraft.client.particle.EffectRenderer".equals(name);
        boolean sprite = "bmi".equals(name) || "net.minecraft.client.renderer.texture.TextureAtlasSprite".equals(name);
        boolean tab = "awh".equals(name) || "net.minecraft.client.gui.GuiPlayerTabOverlay".equals(name);
        boolean living = "bjl".equals(name) || "net.minecraft.client.renderer.entity.RendererLivingEntity".equals(name);
        boolean font = "avn".equals(name) || "net.minecraft.client.gui.FontRenderer".equals(name);
        boolean cape = "bkp".equals(name) || "net.minecraft.client.renderer.entity.layers.LayerCape".equals(name);
        if (!tick && !hud && !block && !screen && !title && !button && !multiplayer && !renderer && !player && !manager && !effects && !sprite && !tab && !living && !font && !cape) return bytes;
        System.out.println("[Vyron] Transforming " + name);
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(ASM5,writer) {
            @Override public FieldVisitor visitField(int access,String field,String desc,String sig,Object value) {
                // Minecraft keeps button dimensions protected in the runtime jar.
                // The development mappings expose them publicly.
                if (button && desc.equals("I") && (field.equals("f") || field.equals("g")
                        || field.equals("width") || field.equals("height")))
                    access=(access & ~(ACC_PRIVATE|ACC_PROTECTED)) | ACC_PUBLIC;
                return super.visitField(access,field,desc,sig,value);
            }
            @Override public MethodVisitor visitMethod(int access,String method,String desc,String sig,String[] exceptions) {
                MethodVisitor base=super.visitMethod(access,method,desc,sig,exceptions);
                boolean isTick=tick && (method.equals("s") || method.equals("runTick")) && desc.equals("()V");
                boolean displayScreen=tick && ((method.equals("a") && desc.equals("(Laxu;)V"))
                    || (method.equals("displayGuiScreen") && desc.equals("(Lnet/minecraft/client/gui/GuiScreen;)V")));
                boolean isHud=hud && (method.equals("a") || method.equals("renderGameOverlay")) && desc.equals("(F)V");
                boolean isBlock=block && ((method.equals("a") && desc.equals("(Lwn;Lauh;IF)V"))
                    || (method.equals("drawSelectionBox") && desc.endsWith(";IF)V")));
                boolean isKeys=screen && (method.equals("l") || method.equals("handleKeyboardInput")) && desc.equals("()V");
                boolean titleDraw=title && (method.equals("a") || method.equals("drawScreen")) && desc.equals("(IIF)V");
                boolean titleClick=title && (method.equals("a") || method.equals("mouseClicked")) && desc.equals("(III)V");
                boolean multiplayerInit=multiplayer && (method.equals("b") || method.equals("initGui")) && desc.equals("()V");
                // Keep vanilla button and slider rendering, including resource-pack textures.
                boolean camera=renderer && (method.equals("f") || method.equals("orientCamera")) && desc.equals("(F)V");
                boolean cameraFrame=renderer && (method.equals("a") || method.equals("updateCameraAndRender")) && desc.equals("(FJ)V");
                boolean playerUpdate=player && (method.equals("m") || method.equals("onLivingUpdate")) && desc.equals("()V");
                boolean shouldRender=manager && (method.equals("a") || method.equals("shouldRender")) && desc.equals("(Lpk;Lbia;DDD)Z");
                boolean addEffect=effects && (method.equals("a") || method.equals("addEffect")) && desc.equals("(Lbeb;)V");
                boolean animation=sprite && (method.equals("j") || method.equals("updateAnimation")) && desc.equals("()V");
                boolean tabName=tab && (method.equals("a") && desc.equals("(Lbdc;)Ljava/lang/String;")
                    || method.equals("getPlayerName") && desc.equals("(Lnet/minecraft/client/network/NetworkPlayerInfo;)Ljava/lang/String;"));
                boolean livingName=living && (method.equals("b") && desc.equals("(Lpr;DDD)V")
                    || method.equals("renderName") && desc.equals("(Lnet/minecraft/entity/EntityLivingBase;DDD)V"));
                boolean glyphWidth=font && (method.equals("a") || method.equals("getCharWidth")) && desc.equals("(C)I");
                boolean glyphDraw=font && (method.equals("a") || method.equals("renderChar")) && desc.equals("(CZ)F");
                boolean capeLayer=cape && ((method.equals("a") && desc.equals("(Lbet;FFFFFFF)V"))
                    || (method.equals("doRenderLayer") && desc.equals("(Lnet/minecraft/client/entity/AbstractClientPlayer;FFFFFFF)V")));
                if (titleDraw) {
                    base.visitCode();
                    base.visitVarInsn(ILOAD,1); base.visitVarInsn(ILOAD,2); base.visitVarInsn(FLOAD,3);
                    base.visitMethodInsn(INVOKESTATIC,HOOK,"drawMain","(IIF)V",false);
                    base.visitInsn(RETURN); base.visitMaxs(0,0); base.visitEnd();
                    return null;
                }
                if (!isTick && !displayScreen && !isHud && !isBlock && !isKeys && !titleClick && !multiplayerInit && !camera && !cameraFrame && !playerUpdate && !shouldRender && !addEffect && !animation && !tabName && !livingName && !glyphWidth && !glyphDraw && !capeLayer) return base;
                return new MethodVisitor(ASM5,base) {
                    @Override public void visitCode() {
                        super.visitCode();
                        if (capeLayer) {
                            super.visitVarInsn(ALOAD,1);
                            String playerType="bkp".equals(name)?"Lbet;":"Lnet/minecraft/client/entity/AbstractClientPlayer;";
                            super.visitMethodInsn(INVOKESTATIC,"dev/vyron/client/ExtraCosmetics","render","("+playerType+")V",false);
                        }
                        if (glyphWidth || glyphDraw) {
                            Label vanilla=new Label();
                            super.visitVarInsn(ILOAD,1); super.visitLdcInsn(0xE000);
                            super.visitJumpInsn(IF_ICMPNE,vanilla);
                            if (glyphWidth) { super.visitIntInsn(BIPUSH,8); super.visitInsn(IRETURN); }
                            else {
                                boolean obf="avn".equals(name);
                                super.visitVarInsn(ALOAD,0); super.visitFieldInsn(GETFIELD,name,obf?"i":"posX","F");
                                super.visitVarInsn(ALOAD,0); super.visitFieldInsn(GETFIELD,name,obf?"j":"posY","F");
                                super.visitMethodInsn(INVOKESTATIC,PRESENCE,"drawGlyph","(FF)F",false);
                                super.visitInsn(FRETURN);
                            }
                            super.visitLabel(vanilla); super.visitFrame(F_SAME,0,null,0,null);
                        }
                        if (displayScreen) {
                            super.visitVarInsn(ALOAD,1);
                            super.visitMethodInsn(INVOKESTATIC,"dev/vyron/client/PauseMenu","replace",
                                desc.equals("(Laxu;)V")?"(Laxu;)Laxu;":
                                    "(Lnet/minecraft/client/gui/GuiScreen;)Lnet/minecraft/client/gui/GuiScreen;",false);
                            super.visitVarInsn(ASTORE,1);
                        }
                        if (cameraFrame) super.visitMethodInsn(INVOKESTATIC,MOVEMENT,"updateCamera","()V",false);
                        if (addEffect || animation) {
                            Label allow=new Label();
                            super.visitVarInsn(ALOAD,addEffect?1:0);
                            super.visitMethodInsn(INVOKESTATIC,PERFORMANCE,addEffect?"allowParticle":"animate",
                                addEffect?"(Lbeb;)Z":"(Lbmi;)Z",false);
                            super.visitJumpInsn(IFNE,allow); super.visitInsn(RETURN);
                            super.visitLabel(allow); super.visitFrame(F_SAME,0,null,0,null);
                        }
                        if (isKeys) super.visitMethodInsn(INVOKESTATIC,HOOK,"keyboardEvent","()V",false);
                        if (titleClick) {
                            Label next=new Label();
                            super.visitVarInsn(ILOAD,1); super.visitVarInsn(ILOAD,2); super.visitVarInsn(ILOAD,3);
                            super.visitMethodInsn(INVOKESTATIC,HOOK,"titleClick","(III)Z",false);
                            super.visitJumpInsn(IFEQ,next); super.visitInsn(RETURN);
                            super.visitLabel(next); super.visitFrame(F_SAME,0,null,0,null);
                        }
                        if (isBlock) {
                            Label vanilla=new Label();
                            super.visitVarInsn(FLOAD,4);
                            super.visitMethodInsn(INVOKESTATIC,HOOK,"blockOutline","(F)Z",false);
                            super.visitJumpInsn(IFEQ,vanilla);
                            super.visitInsn(RETURN);
                            super.visitLabel(vanilla);
                            super.visitFrame(F_SAME,0,null,0,null);
                        }
                    }
                    @Override public void visitFieldInsn(int opcode,String owner,String field,String d) {
                        if (camera && opcode==GETFIELD && owner.equals("pk") && d.equals("F")) {
                            String hook=field.equals("y")?"yaw":field.equals("z")?"pitch":field.equals("A")?"prevYaw":field.equals("B")?"prevPitch":null;
                            if (hook!=null) {
                                super.visitMethodInsn(INVOKESTATIC,MOVEMENT,hook,"(Lpk;)F",false); return;
                            }
                        }
                        super.visitFieldInsn(opcode,owner,field,d);
                    }
                    @Override public void visitMethodInsn(int opcode,String owner,String n,String d,boolean itf) {
                        if (capeLayer && opcode==INVOKEVIRTUAL && (owner.equals("bet") && n.equals("a")
                                && (d.equals("()Z") || d.equals("(Lwo;)Z"))
                            || owner.equals("net/minecraft/client/entity/AbstractClientPlayer")
                                && (n.equals("hasPlayerInfo") && d.equals("()Z")
                                    || n.equals("isWearing") && d.equals("(Lnet/minecraft/entity/player/EnumPlayerModelParts;)Z")))) {
                            super.visitMethodInsn(opcode,owner,n,d,itf);
                            super.visitVarInsn(ALOAD,1);
                            String playerType="bkp".equals(name)?"Lbet;":"Lnet/minecraft/client/entity/AbstractClientPlayer;";
                            super.visitMethodInsn(INVOKESTATIC,COSMETICS,"allowCapeGate","(Z"+playerType+")Z",false);
                            return;
                        }
                        if (capeLayer && opcode==INVOKEVIRTUAL &&
                                (owner.equals("bet") && n.equals("k") && d.equals("()Ljy;")
                                    || owner.equals("net/minecraft/client/entity/AbstractClientPlayer") && n.equals("getLocationCape")
                                        && d.equals("()Lnet/minecraft/util/ResourceLocation;"))) {
                            super.visitMethodInsn(opcode,owner,n,d,itf);
                            super.visitVarInsn(ALOAD,1); super.visitInsn(SWAP);
                            String playerType = "bkp".equals(name) ? "Lbet;" : "Lnet/minecraft/client/entity/AbstractClientPlayer;";
                            String textureType = "bkp".equals(name) ? "Ljy;" : "Lnet/minecraft/util/ResourceLocation;";
                            super.visitMethodInsn(INVOKESTATIC,COSMETICS,"capeTexture",
                                "("+playerType+textureType+")"+textureType,false);
                            return;
                        }
                        if (livingName && opcode==INVOKEINTERFACE && d.equals("()Ljava/lang/String;")
                                && (owner.equals("eu") && n.equals("d")
                                    || owner.equals("net/minecraft/util/IChatComponent") && n.equals("getFormattedText"))) {
                            super.visitMethodInsn(opcode,owner,n,d,itf);
                            // Keep the formatted name below the entity, matching entityName(String, Entity).
                            super.visitVarInsn(ALOAD,1);
                            String entity="bjl".equals(name)?"Lpk;":"Lnet/minecraft/entity/Entity;";
                            super.visitMethodInsn(INVOKESTATIC,PRESENCE,"entityName","(Ljava/lang/String;"+entity+")Ljava/lang/String;",false);
                            return;
                        }
                        if (playerUpdate && opcode==INVOKEVIRTUAL && owner.equals("avb") && n.equals("d") && d.equals("()Z")) {
                            super.visitMethodInsn(INVOKESTATIC,MOVEMENT,"sprintKeyDown","(Lavb;)Z",false); return;
                        }
                        if (cameraFrame && opcode==INVOKEVIRTUAL && (owner.equals("bew") || owner.equals("pk")) && n.equals("c") && d.equals("(FF)V")) {
                            super.visitMethodInsn(INVOKESTATIC,MOVEMENT,"angles","(Lpk;FF)V",false); return;
                        }
                        if (isTick && opcode==INVOKESTATIC && owner.equals("org/lwjgl/input/Keyboard") && n.equals("next") && d.equals("()Z"))
                            super.visitMethodInsn(INVOKESTATIC,HOOK,"keyboardNext","()Z",false);
                        else if (isTick && opcode==INVOKESTATIC && owner.equals("org/lwjgl/input/Mouse")
                                && n.equals("next") && d.equals("()Z"))
                            super.visitMethodInsn(INVOKESTATIC,HOOK,"mouseNext","()Z",false);
                        else super.visitMethodInsn(opcode,owner,n,d,itf);
                    }
                    @Override public void visitInsn(int opcode) {
                        if (opcode==ARETURN && tabName) {
                            super.visitVarInsn(ALOAD,1);
                            String info="awh".equals(name)?"Lbdc;":"Lnet/minecraft/client/network/NetworkPlayerInfo;";
                            super.visitMethodInsn(INVOKESTATIC,PRESENCE,"tabName","(Ljava/lang/String;"+info+")Ljava/lang/String;",false);
                        }
                        if (opcode==RETURN && multiplayerInit) {
                            boolean obfuscated="azh".equals(name);
                            super.visitVarInsn(ALOAD,0);
                            super.visitFieldInsn(GETFIELD,obfuscated?"axu":"net/minecraft/client/gui/GuiScreen",
                                obfuscated?"n":"buttonList","Ljava/util/List;");
                            super.visitVarInsn(ALOAD,0);
                            super.visitFieldInsn(GETFIELD,obfuscated?"axu":"net/minecraft/client/gui/GuiScreen",
                                obfuscated?"l":"width","I");
                            super.visitMethodInsn(INVOKESTATIC,HOOK,"fitMultiplayerButtons","(Ljava/util/List;I)V",false);
                        }
                        if (opcode==IRETURN && shouldRender) {
                            super.visitVarInsn(ALOAD,1);
                            super.visitMethodInsn(INVOKESTATIC,PERFORMANCE,"visible","(ZLpk;)Z",false);
                        }
                        if (opcode==RETURN && (isTick || isHud))
                            super.visitMethodInsn(INVOKESTATIC,HOOK,isTick?"tick":"render","()V",false);
                        super.visitInsn(opcode);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }
}
