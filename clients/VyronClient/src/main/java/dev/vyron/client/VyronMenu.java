package dev.vyron.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

public final class VyronMenu extends GuiScreen {
    /* Vyron Client - Copyright (c) 2026 Vyron.
     * Todos os direitos reservados sobre o codigo original.
     * Nao modifique nem redistribua sem autorizacao do titular.
     */
    private static final int SEARCH_Y=25, LIST_Y=53, MODEL_SAVE_Y=53, MODEL_LIST_Y=83;
    private final GuiScreen previous=Minecraft.getMinecraft().currentScreen;
    private final long opened=System.currentTimeMillis();
    private final long openedNanos=System.nanoTime();
    private long closing=-1, closingNanos, lastFrameNanos=openedNanos;
    private float hoverStep=1;
    private int mode, selected, tab, target, oldTarget, oldColor;
    private boolean oldRainbow;
    private ColorPicker picker;
    private int left,top,ww,hh,side,cx,cy,cw,ch;
    private int drag=-1, corner=-1, startX,startY,startW,startH,startScale,mouseX,mouseY,dx,dy;
    private int guideX=-1, guideY=-1;
    private int slider=-1;
    private int movementSelected;
    private boolean typingModel, bindingPerspective;
    private String modelName="", modelError="", profileStatus="";
    private ModelStore.Model activeProfile, pendingDelete;
    private final String[] sideNames={"Mods","Editar HUD","Cosmeticos","Perfis","Presets","FPS Boost"};
    private final int[] sideModes={0,2,8,5,6,7};
    private static final String[] COSMETIC_TABS={"Capa","Asas","Escudo","Chapeu"};
    private int cosmeticTab;
    private int sideStep() { return Math.min(27,Math.max(16,(hh-48)/sideNames.length)); }
    private int sideY(int i) { return top+45+i*sideStep(); }
    private final Map<String,Float> hoverLevels=new HashMap<String,Float>();
    private final String[] names={"FPS","CPS","Keystrokes","Block Overlay","Marca d'agua"};
    private final String[] modNames={"FPS","CPS","Keystrokes","Block Overlay","Marca d'agua","Perspective Mode","Toggle Sprint"};
    private static final String[] FILTERS={"Todos","Favoritos","HUD","Visuais","Utilidade"};
    private static final int[] MOD_ICONS={PixelIcons.FPS,PixelIcons.CPS,PixelIcons.KEYS,PixelIcons.BLOCK,
        PixelIcons.BRAND,PixelIcons.CAMERA,PixelIcons.SPRINT};
    private int modFilter;
    private final String[] perfNames={"Entidades ocultas","Incluir jogadores","Cache do HUD","Particulas leves","Animacoes leves","Reuso de memoria"};
    private final MenuList[] lists=new MenuList[8];
    private MenuList list;
    private List<Integer> visible;
    private int scrollDragMode=-1;
    public VyronMenu() {
        for (int i:new int[]{0,3,5,7}) lists[i]=new MenuList();
    }
    private void setMode(int next) {
        if (next==3) return;
        if (list!=null) list.blur();
        mode=next; list=null; visible=null; scrollDragMode=-1;
        pendingDelete=null;
        if (mode==5) { activeProfile=ModelStore.current(); profileStatus=""; }
    }
    private int rowHeight() { return mode==0?59:mode==5?76:25; }
    private int modColumns() { return cw>=350?3:2; }
    private int modCardWidth() { return (cw-(modColumns()-1)*6-6)/modColumns(); }
    private int modCardX(int i) { return cx+(i%modColumns())*(modCardWidth()+6); }
    private boolean filterMod(int i) {
        return modFilter==0 || modFilter==1 && ModFavorites.has(i) || modFilter==2 && (i<=2 || i==4)
            || modFilter==3 && i==3 || modFilter==4 && i>=5;
    }
    private int columns() { return mode==0?modColumns():mode==5 && cw>=300?2:1; }
    private void prepareList() {
        list=lists[mode];
        if (visible==null) visible=new ArrayList<Integer>();
        else visible.clear();
        int count=mode==0?modNames.length:mode==5?ModelStore.list().size():perfNames.length;
        for (int i=0;i<count;i++) {
            String s=mode==0?modNames[i]:mode==5?ModelStore.list().get(i).name:perfNames[i];
            if ((mode!=0 || filterMod(i)) && (list.matches(s) || list.matches(Appearance.text(s)))) visible.add(i);
        }
        int rows=(visible.size()+columns()-1)/columns();
        list.configure(cx,cy+(mode==0?39:SEARCH_Y),cw,cy+(mode==0?65:mode==5?MODEL_LIST_Y:LIST_Y),cy+ch-3,rows*rowHeight());
    }
    private void beginList() { list.drawSearch(); list.begin(width,height); }
    private void endList() { list.end(); }
    private int listCardW() { return (cw-13)/2; }
    private int listX(int i) { return cx+(i%2)*(listCardW()+6); }
    private int profileCardW() { return columns()==2?listCardW():cw-7; }
    private int profileX(int i) { return cx+(i%columns())*(profileCardW()+6); }
    private int listY(int i) { return list.y((i/columns())*rowHeight()); }
    private HudConfig.Widget widget() { return ClientHooks.config.widgets[selected]; }
    public void close() { if (closing<0) { closing=System.currentTimeMillis(); closingNanos=System.nanoTime(); } }
    private float progress() {
        if (!Appearance.animations) return closing>=0?0:1;
        return closing>=0 ? 1-Ui.ease((System.nanoTime()-closingNanos)/180000000f)
                : Ui.ease((System.nanoTime()-openedNanos)/300000000f);
    }
    private void geometry() {
        ww=Math.min(720,Math.min(width-12,(int)(width*.94f)));
        hh=Math.min(420,Math.min(height-12,(int)(height*.94f)));
        left=(width-ww)/2; top=(height-hh)/2;
        side=ww<420?78:108; cx=left+side+10; cy=top+44; cw=ww-side-20; ch=hh-52;
    }
    private static boolean hit(int mx,int my,int x,int y,int w,int h) {
        return mx>=x && my>=y && mx<x+w && my<y+h;
    }
    private void label(String s,int x,int y,int c) { PixelFont.draw(s,x,y,c,11,false); }
    private void title(String s,int x,int y) { PixelFont.draw(s,x,y,Ui.TEXT,15,true); }
    private void button(String s,int x,int y,int w,int h,boolean on,int mx,int my) {
        String key=s+":"+x+":"+y;
        boolean inList=mode>=0 && mode<lists.length && lists[mode]!=null;
        float level=inList?(hit(mx,my,x,y,w,h)?1f:0f):(hoverLevels.containsKey(key)?hoverLevels.get(key):0f);
        float step=hoverStep;
        level+=((hit(mx,my,x,y,w,h)?1f:0f)-level)*step;
        if (!inList) hoverLevels.put(key,level);
        int c=Ui.mix(on?0xE5533B93:0xA62A293E,0xD64C3978,level*.7f);
        Ui.round(x,y,w,h,1,c);
        if (on) Ui.round(x,y,2,h,0,Ui.ACCENT);
        PixelFont.drawFit(s,x,y,w,h,Ui.TEXT,11,on);
    }
    private void actionButton(String id,String s,int x,int y,int w,int h,int style,boolean on,int mx,int my) {
        boolean over=hit(mx,my,x,y,w,h);
        Float previous=hoverLevels.get(id);
        float level=previous==null?0:previous;
        level+=((over?1f:0f)-level)*hoverStep;
        if (over || level>.01f) hoverLevels.put(id,level);
        else hoverLevels.remove(id);
        int base=style==1?(on?0xE5367657:0xD3295845):style==2?0xA34D2B39:0xA62A293E;
        int highlight=style==1?0xF34BA978:style==2?0xE28A4050:0xE65C4986;
        Ui.round(x,y,w,h,3,Ui.mix(base,highlight,level));
        if (on) Ui.round(x,y,2,h,0,style==1?0xFF7CE1A7:Ui.ACCENT);
        PixelFont.drawFit(s,x,y,w,h,Ui.TEXT,10,on);
    }
    private void toggle(String s,int y,boolean on,int mx,int my) {
        button(s,cx,y,cw-30,20,false,mx,my);
        Ui.round(cx+cw-26,y+4,25,13,7,on?0xFF28776C:Ui.BORDER);
        Ui.round(cx+cw-(on?14:24),y+6,9,9,5,on?Ui.TEAL:Ui.MUTED);
    }
    private void slider(String s,int y,int value,int mx,int my) {
        label(s+"  "+value,cx+3,y,Ui.MUTED);
        Ui.round(cx+3,y+17,cw-6,6,3,0xFF50556D);
        Ui.round(cx+3,y+17,(cw-6)*value/255f,6,3,0xFFAA96FF);
        Ui.round(cx+3+(cw-6)*value/255f-5,y+14,10,12,5,0xFF70E8D5);
    }
    @Override public void drawScreen(int mx,int my,float partial) {
        if (closing>=0 && System.currentTimeMillis()-closing>=180) { mc.displayGuiScreen(previous); return; }
        if (mc.theWorld==null) MenuBackdrop.draw(width,height);
        else drawGradientRect(0,0,width,height,0x55312C50,0x4012111E);
        long now=System.nanoTime();
        hoverStep=Appearance.animations?1-(float)Math.exp(-Math.max(0,Math.min(100000000L,now-lastFrameNanos))/85000000.0):1;
        lastFrameNanos=now;
        geometry(); Ui.opacity=progress(); Ui.beginBatch();
        try {
            if (mode==2) drawLayout(mx,my);
            else {
                for (int i=4;i>=1;i--) Ui.round(left-i,top-i+2,ww+2*i,hh+2*i,13+i,0x18000000);
                Ui.gradient(left,top,ww,hh,13,Ui.PANEL,0xC9161826);
                Ui.border(left,top,ww,hh,13,Ui.BORDER);
                Ui.gradient(left+3,top+3,ww-6,34,10,0xB3313049,Ui.SIDE);
                float sheen=(float)(.5+.5*Math.sin(System.currentTimeMillis()/1400.0));
                Ui.round(left+14+(ww-70)*sheen,top+3,38,2,1,0x509C87FF);
                ClientLogo.draw(left+9,top+6,26,255);
                SystemFont.drawCenteredY("Vyron Client",left+40,top+19,Ui.TEXT,17,true);
                button("X",left+ww-27,top+8,18,20,false,mx,my);
                Ui.round(left+5,top+39,side-3,hh-44,7,Ui.SIDE);
                for (int i=0;i<sideNames.length;i++)
                    button(sideNames[i],left+9,sideY(i),side-13,sideStep()-3,
                        mode==sideModes[i] || mode==4 && sideModes[i]==0,mx,my);
                if (mode==0) home(mx,my);
                else if (mode==4) movement(mx,my); else if (mode==5) models(mx,my);
                else if (mode==6) presets(mx,my); else if (mode==7) performance(mx,my);
                else if (mode==8) cosmetics(mx,my); else settings(mx,my);
                if (typingModel && mode==5) {
                    int x=cx+8,y=cy+25,w=cw-16;
                    Ui.gradient(x,y,w,108,8,Ui.PANEL,Ui.SIDE);
                    title("Nome do perfil",x+8,y+4);
                    Ui.round(x+8,y+25,w-16,24,5,Ui.CARD);
                    label(modelName+((System.currentTimeMillis()/500)%2==0?"|":""),x+13,y+28,Ui.TEXT);
                    if (!modelError.isEmpty()) label(modelError,x+8,y+51,0xFFFF9DAA);
                    button("Salvar",x+8,y+73,(w-20)/2,24,false,mx,my);
                    button("Cancelar",x+12+(w-20)/2,y+73,(w-20)/2,24,false,mx,my);
                }
                if (pendingDelete!=null && mode==5) {
                    int x=cx+8,y=cy+25,w=cw-16;
                    Ui.gradient(x,y,w,77,8,Ui.PANEL,Ui.SIDE);
                    title("Excluir perfil?",x+8,y+4);
                    PixelFont.drawFit(pendingDelete.name,x+8,y+23,w-16,18,Ui.MUTED,10,false);
                    button("Excluir",x+8,y+47,(w-20)/2,22,false,mx,my);
                    button("Cancelar",x+12+(w-20)/2,y+47,(w-20)/2,22,false,mx,my);
                }
            }
            if (picker!=null) picker.draw(width,height,mx,my);
        } finally { Ui.endBatch(); Ui.opacity=1; }
    }
    private void movement(int mx,int my) {
        title(modNames[5+movementSelected],cx,cy-2);
        button("Voltar",cx+cw-58,cy-2,58,19,false,mx,my);
        boolean on=movementSelected==0?Movement.perspectiveEnabled:Movement.sprintEnabled;
        toggle("Ativar modulo",cy+25,on,mx,my);
        if (movementSelected==0) {
            button(bindingPerspective?"Pressione uma tecla":("Tecla: "+Keyboard.getKeyName(Movement.perspectiveKey)),
                cx,cy+52,cw,23,bindingPerspective,mx,my);
            label("Segure a tecla para girar apenas a camera.",cx+3,cy+81,Ui.MUTED);
        } else label("Use a tecla de correr do Minecraft para alternar.",cx+3,cy+53,Ui.MUTED);
    }
    private final String[] presetNames={"Minimo","Normal","Alto"};
    private String presetStatus="";
    private void presets(int mx,int my) {
        title("Presets graficos",cx,cy-2);
        for (int i=0;i<3;i++) {
            int y=cy+25+i*35;
            button(presetNames[i],cx,y,cw,29,false,mx,my);
        }
        label(presetStatus.isEmpty()?"Alto usa 16 chunks de renderizacao.":presetStatus,cx+3,cy+136,Ui.MUTED);
    }
    private void performance(int mx,int my) {
        title("FPS Boost",cx,cy-2);
        if (Performance.measuredFps>0 && cw>240) {
            String metric=Performance.metricText;
            PixelFont.draw(metric,cx+cw-PixelFont.width(metric,10,false)-3,cy+1,Ui.MUTED,10,false);
        }
        boolean[] values={Performance.culling,Performance.cullPlayers,Performance.hudCache,
            Performance.particles,Performance.animations,Performance.reuseMemory};
        prepareList(); beginList();
        try {
            for (int i=0;i<visible.size();i++) {
                int index=visible.get(i),y=listY(i);
                if (y+20>list.top() && y<list.bottom()) toggle(perfNames[index],y,values[index],mx,my);
            }
            if (visible.isEmpty()) label("Nenhuma opcao encontrada.",cx+4,list.top()+4,Ui.MUTED);
        } finally { endList(); }
    }
    private void cosmetics(int mx,int my) {
        title(Appearance.text("Cosmeticos"),cx,cy-2);
        int gap=4,tabW=(cw-gap*(COSMETIC_TABS.length-1))/COSMETIC_TABS.length;
        for(int i=0;i<COSMETIC_TABS.length;i++)
            button(Appearance.text(COSMETIC_TABS[i]),cx+i*(tabW+gap),cy+17,tabW,21,i==cosmeticTab,mx,my);
        int x=cx+4,y=cy+46,w=cw-8,h=Math.max(105,ch-53);
        Ui.gradient(x,y,w,h,7,Ui.CARD,Ui.SIDE); Ui.border(x,y,w,h,7,Ui.BORDER);
        String[] titles={"Capa Gorro de Natal","Asas","Escudo","Chapeu"};
        title(Appearance.text(titles[cosmeticTab]),x+12,y+10);
        Ui.round(x+w-54,y+10,42,17,5,0xD3367657);
        PixelFont.drawFit(Appearance.text("Gratis"),x+w-54,y+11,42,15,0xFFFFFFFF,9,true);
        int previewX=x+14,previewY=y+37;
        if (cosmeticTab==0) {
        try {
            net.minecraft.util.ResourceLocation texture=PlayerCosmetics.previewTexture();
            if(texture!=null) {
                mc.getTextureManager().bindTexture(texture);
                net.minecraft.client.renderer.GlStateManager.pushMatrix();
                net.minecraft.client.renderer.GlStateManager.translate(previewX,previewY,0);
                net.minecraft.client.renderer.GlStateManager.scale(4f,4f,1f);
                drawModalRectWithCustomSizedTexture(0,0,12,1,10,16,64,32);
                net.minecraft.client.renderer.GlStateManager.popMatrix();
            }
        } catch (RuntimeException ignored) { }
            label(Appearance.text("Capa vermelha com gorro de Papai Noel pixelado."),x+66,y+42,Ui.MUTED);
        } else {
            cosmeticIcon(cosmeticTab,previewX,previewY);
            label(Appearance.text(titles[cosmeticTab]),x+66,y+42,Ui.MUTED);
        }
        boolean equipped=CosmeticsStore.isEquipped(CosmeticsStore.ITEMS[cosmeticTab]);
        actionButton("cosmetic-winter-"+cosmeticTab,Appearance.text(equipped?"Desequipar":"Equipar"),
            x+66,y+67,Math.min(132,w-78),25,1,equipped,mx,my);
        label(equipped?Appearance.text("Equipado"):Appearance.text("Selecione para usar"),
            x+66,y+98, equipped?0xFF7CE1A7:Ui.MUTED);
    }
    private void cosmeticIcon(int tab,int x,int y) {
        String[][] icons={ {}, {"R.......R","RR.....RR","RWR...RWR",".RWR.RWR.","..RWRWR..","...RRR...","....R...."},
            {".GGGGG.","GRRRRRG","GRWRRRG","GRWWW RG","GRRWRRG",".GRRRG.","..GGG.."},
            {"....RR..","..RRRRR.","..RRRRRR",".RRRRRRR","WWWWWWWW","WWWWWWWW"} };
        String[] rows=icons[tab];
        for(int r=0;r<rows.length;r++) for(int c=0;c<rows[r].length();c++) {
            char v=rows[r].charAt(c); int color=v=='R'?0xFFE53B4D:v=='W'?0xFFFFF1DC:v=='G'?0xFFF5BC55:0;
            if(color!=0) Ui.round(x+c*4,y+r*4,4,4,0,color);
        }
    }
    private void togglePerformance(int i) {
        switch (i) {
            case 0: Performance.culling=!Performance.culling; break;
            case 1: Performance.cullPlayers=!Performance.cullPlayers; break;
            case 2: Performance.hudCache=!Performance.hudCache; break;
            case 3: Performance.particles=!Performance.particles; break;
            case 4: Performance.animations=!Performance.animations; break;
            case 5: Performance.reuseMemory=!Performance.reuseMemory; break;
            default: return;
        }
        Performance.clear();
    }
    private void models(int mx,int my) {
        title("Perfis de HUD",cx,cy-2);
        PixelFont.drawFit(profileStatus.isEmpty()?"Perfis salvos":profileStatus,
            cx,cy+MODEL_SAVE_Y,cw-106,22,Ui.MUTED,10,false);
        button("Criar perfil",cx+cw-100,cy+MODEL_SAVE_Y,100,22,false,mx,my);
        java.util.List<ModelStore.Model> list=ModelStore.list();
        prepareList(); beginList();
        try {
        for (int i=0;i<visible.size();i++) {
            ModelStore.Model model=list.get(visible.get(i));
            int x=profileX(i),y=listY(i),w=profileCardW(),h=68;
            if (y+h<this.list.top() || y>=this.list.bottom()) continue;
            boolean selected=activeProfile!=null && activeProfile.file.equals(model.file);
            Ui.round(x,y,w,h,4,selected?0xD23A5547:0xB0252438);
            Ui.border(x,y,w,h,4,selected?0xFF57A57A:0xB34A4160);
            PixelIcons.draw(PixelIcons.MENU,x+6,y+6,14,selected?0xFF86D9A9:Ui.ACCENT);
            PixelFont.drawFit(model.name,x+22,y+3,w-27,24,Ui.TEXT,11,selected);
            Ui.round(x+5,y+30,w-10,1,0,0x7854486A);
            int half=(w-12)/2;
            String id=model.file.getName();
            actionButton("profile-"+id+"-select",selected?"Selecionado":"Selecionar",
                x+4,y+39,half,22,selected?1:0,selected,mx,my);
            actionButton("profile-"+id+"-delete","Excluir",x+8+half,y+39,w-12-half,22,2,false,mx,my);
        }
        if (visible.isEmpty()) label("Nenhum perfil encontrado.",cx+4,this.list.top()+4,Ui.MUTED);
        } finally { endList(); }
    }
    private void saveProfile() {
        String name=modelName.trim();
        if (name.isEmpty()) { modelError="Digite um nome."; return; }
        if (ModelStore.exists(name)) { modelError="Esse nome ja existe."; return; }
        if (!ModelStore.save(name)) { modelError="Nao foi possivel salvar."; return; }
        typingModel=false; modelName=modelError="";
        activeProfile=ModelStore.current(); profileStatus="Perfil salvo";
        if (list!=null) list.resetScroll();
    }
    private void openMod(int index) {
        if (index>=names.length) { movementSelected=index-names.length; setMode(4); }
        else { selected=index; setMode(1); tab=0; }
    }
    private boolean modEnabled(int index) {
        return index<names.length?ClientHooks.config.widgets[index].enabled:
            index==5?Movement.perspectiveEnabled:Movement.sprintEnabled;
    }
    private void toggleMod(int index) {
        if (index<names.length) ClientHooks.config.widgets[index].enabled=!ClientHooks.config.widgets[index].enabled;
        else if (index==5) {
            Movement.perspectiveEnabled=!Movement.perspectiveEnabled;
            if (!Movement.perspectiveEnabled) Movement.resetCamera();
        } else Movement.sprintEnabled=!Movement.sprintEnabled;
        ClientHooks.changed();
    }
    private void home(int mx,int my) {
        title("Mods",cx,cy-2);
        int fw=(cw-4*(FILTERS.length-1))/FILTERS.length;
        for (int i=0;i<FILTERS.length;i++) {
            int x=cx+i*(fw+4),y=cy+16;
            Ui.round(x,y,fw,19,1,modFilter==i?0xE65B3CA0:0x982C293D);
            if (modFilter==i) Ui.round(x,y+17,fw,2,0,Ui.ACCENT);
            PixelFont.drawFit(FILTERS[i],x,y,fw,19,modFilter==i?Ui.TEXT:Ui.MUTED,10,false);
        }
        prepareList(); beginList();
        try {
        for (int i=0;i<visible.size();i++) {
            int index=visible.get(i),x=modCardX(i),y=listY(i),w=modCardWidth(),h=53;
            if (y+h<list.top() || y>=list.bottom()) continue;
            boolean on=modEnabled(index);
            Ui.round(x,y,w,h,0,hit(mx,my,x,y,w,h)?0xD2382B52:0xB0252438);
            Ui.border(x,y,w,h,0,0xB34A4160);
            Ui.round(x,y,2,h,0,on?Ui.ACCENT:0xFF4B405F);
            PixelIcons.draw(MOD_ICONS[index],x+7,y+7,13,on?Ui.ACCENT:Ui.MUTED);
            PixelFont.drawFit(modNames[index],x+22,y+2,w-39,21,Ui.TEXT,11,false);
            PixelIcons.draw(PixelIcons.STAR,x+w-13,y+5,9,ModFavorites.has(index)?0xFFFFD575:0xFF665C7A);
            Ui.round(x+4,y+25,w-8,1,0,0x7854486A);
            int half=(w-8)/2;
            actionButton("mod-"+index+"-toggle",on?"Desativar":"Ativar",
                x+4,y+29,half-1,20,1,on,mx,my);
            actionButton("mod-"+index+"-settings","Ajustes",
                x+6+half,y+29,w-10-half,20,0,false,mx,my);
        }
        if (visible.isEmpty()) label("Nenhum modulo encontrado.",cx+4,list.top()+4,Ui.MUTED);
        } finally { endList(); }
    }
    private String description(int i) {
        return new String[]{"Quadros por segundo","Cliques por segundo","Teclas e mouse","Linha e faces do bloco",
            "Logo e nome do client","Gire a camera livremente","Corrida com tecla alternavel"}[i];
    }
    private static final String[] BLOCK_TABS={"Geral","Linha","Faces","Nome","Tamanho"};
    private static final String[] KEY_TABS={"Geral","Fundo","Letra","Teclas","Pressionada","Tamanho"};
    private static final String[] BASIC_TABS={"Geral","Fundo","Letra","Tamanho"};
    private String[] tabs() { return selected==3?BLOCK_TABS:selected==2?KEY_TABS:BASIC_TABS; }
    private int tabWidth() { return (cw-3*(tabs().length-1))/tabs().length; }
    private int contentY() { return cy+46; }
    private void settings(int mx,int my) {
        title(names[selected],cx,cy-2);
        String[] tabs=tabs(); int tw=tabWidth();
        for (int i=0;i<tabs.length;i++) button(tabs[i],cx+i*(tw+3),cy+19,tw,21,tab==i,mx,my);
        int y=contentY(); HudConfig.Widget w=widget();
        if (tab==tabs.length-1) {
            label("Tamanho  "+w.scale+"%",cx+3,y,Ui.MUTED);
            float amount=(w.scale-50)/200f;
            Ui.round(cx+3,y+17,cw-6,6,3,Ui.BORDER);
            Ui.round(cx+3,y+17,(cw-6)*amount,6,3,Ui.ACCENT);
            Ui.round(cx+3+(cw-6)*amount-5,y+14,10,12,5,Ui.TEAL);
            button("Restaurar 100%",cx,y+35,cw,21,false,mx,my);
            if (selected==3) label("Escala do nome do bloco no HUD.",cx+3,y+62,Ui.MUTED);
            return;
        }
        if (tab==0) {
            toggle("Ativar modulo",y,w.enabled,mx,my);
            if (selected==1) {
                label("Botoes exibidos",cx+3,y+24,Ui.MUTED);
                String[] opts={"Esquerdo","Direito","Ambos"}; int bw=(cw-6)/3;
                for (int i=0;i<3;i++) button(opts[i],cx+i*(bw+3),y+43,bw,21,w.mouseMode==i,mx,my);
            } else if (selected==2) toggle("Mostrar botoes do mouse",y+24,w.showMouse,mx,my);
            else if (selected==4) label("Logo e nome Vyron Client",cx+3,y+27,Ui.MUTED);
            else if (selected==3) {
                toggle("Nome do bloco no HUD",y+24,w.showBlockName,mx,my);
                toggle("Preencher faces",y+48,w.blockFill,mx,my);
                label("A linha acompanha a mira.",cx+3,y+74,Ui.MUTED);
            }
            if (selected!=3 || w.showBlockName) button("Editar posicao e tamanho",cx,y+83,cw,21,false,mx,my);
        } else {
            target=targetForTab();
            int color=getColor(), alpha=alphaValue();
            if (selected!=3 && tab==1) toggle("Mostrar fundo",y,w.background,mx,my);
            else if (selected==3 && tab==2) toggle("Preencher faces",y,w.blockFill,mx,my);
            else if (selected==3 && tab==3) toggle("Nome do bloco no HUD",y,w.showBlockName,mx,my);
            int py=y+24;
            Ui.round(cx,py,cw,24,6,Ui.CARD);
            Ui.round(cx+5,py+4,20,16,4,0xFF000000|color);
            label(String.format(java.util.Locale.ROOT,"#%06X",color),cx+31,py+3,Ui.TEXT);
            button("Escolher",cx+cw-63,py+2,60,20,false,mx,my);
            toggle("RGB animado",y+52,isRainbow(),mx,my);
            if (target==0 || target==3 || target==4) {
                slider("Opacidade",y+77,alpha,mx,my);
                if (target==3) {
                    label("Espessura  "+w.outlineWidth,cx+3,y+101,Ui.MUTED);
                    Ui.round(cx+3,y+118,cw-6,5,3,Ui.BORDER);
                    Ui.round(cx+3,y+118,(cw-6)*(w.outlineWidth-1)/4f,5,3,Ui.ACCENT);
                }
            }
            if (selected==4 && target==1) slider("Opacidade",y+77,w.opacity,mx,my);
        }
    }
    private int targetForTab() {
        if (selected==3) return tab==1?3:tab==2?4:1;
        return tab==1?0:tab==2?1:tab==3?2:5;
    }
    private int getColor() {
        HudConfig.Widget w=widget();
        switch(target) { case 0:return w.backgroundColor; case 1:return w.textColor; case 2:return w.keyColor;
            case 3:return w.outlineColor; case 5:return w.pressedColor; default:return w.fillColor; }
    }
    private boolean isRainbow() {
        HudConfig.Widget w=widget();
        switch(target) { case 0:return w.backgroundRgb; case 1:return w.textRgb; case 2:return w.keyRgb;
            case 3:return w.outlineRgb; case 5:return w.pressedRgb; default:return w.fillRgb; }
    }
    private void rainbow(boolean b) {
        HudConfig.Widget w=widget();
        switch(target) { case 0:w.backgroundRgb=b; break; case 1:w.textRgb=b; break; case 2:w.keyRgb=b; break;
            case 3:w.outlineRgb=b; break; case 5:w.pressedRgb=b; break; default:w.fillRgb=b; }
    }
    private int alphaValue() { return selected==4 && target==1?widget().opacity:target==0?widget().alpha:target==3?widget().outlineAlpha:widget().fillAlpha; }
    public void pickedColor(int c) {
        ClientHooks.changed();
        HudConfig.Widget w=widget();
        switch(target) { case 0:w.backgroundColor=c; break; case 1:w.textColor=c; break; case 2:w.keyColor=c; break;
            case 3:w.outlineColor=c; break; case 5:w.pressedColor=c; break; default:w.fillColor=c; }
        rainbow(false);
    }
    public void finishPicker() { picker=null; }
    public void cancelPicker() { rainbow(oldRainbow); picker=null; }
    private void openPicker() {
        oldTarget=target; oldColor=getColor(); oldRainbow=isRainbow(); picker=new ColorPicker(this,oldColor);
    }
    private boolean placeable(int i) {
        return i>=0 && i<names.length && HudRender.visible(ClientHooks.config.widgets[i]);
    }
    private void layout() {
        setMode(2);
        if (!placeable(selected)) {
            selected=-1;
            for (int i=0;i<names.length;i++) if (placeable(i)) { selected=i; break; }
        }
    }
    private void drawLayout(int mx,int my) {
        Ui.round(width/2f,0,1,height,0,0x405E507D);
        Ui.round(0,height/2f,width,1,0,0x405E507D);
        for (int i=0;i<names.length;i++) if (placeable(i) && i!=selected)
            HudRender.draw(ClientHooks.config.widgets[i],width,height,true,false);
        if (placeable(selected)) {
            HudConfig.Widget w=widget(); HudRender.draw(w,width,height,true,true);
            int x=HudRender.x(w,width),y=HudRender.y(w,height),a=HudRender.width(w),b=HudRender.height(w);
            for (int i=0;i<4;i++) Ui.round(x+((i&1)==0?0:a)-3,y+((i&2)==0?0:b)-3,6,6,2,Ui.TEAL);
        }
        if (guideX>=0) Ui.round(guideX,0,1,height,0,Ui.TEAL);
        if (guideY>=0) Ui.round(0,guideY,width,1,0,Ui.TEAL);
        int x=(width-150)/2,y=height-29;
        Ui.round(x,y,150,25,7,Ui.PANEL);
        button("Menu",x+3,y+3,44,19,false,mx,my);
        if (placeable(selected)) label(names[selected]+"  "+widget().scale+"%",x+54,y+4,Ui.TEAL);
        else label("Nenhum ativo",x+54,y+4,Ui.MUTED);
        label("Arraste para alinhar | puxe os cantos para redimensionar",8,4,Ui.TEXT);
    }
    private int snap(int raw,int size,int screen,boolean horizontal) {
        int[] positions={4,(screen-size)/2,screen-size-4};
        int best=raw,dist=7,guide=-1;
        for (int i=0;i<3;i++) {
            int d=Math.abs(raw-positions[i]);
            if (d<dist) { dist=d; best=positions[i]; guide=i==0?4:i==1?screen/2:screen-4; }
        }
        if (horizontal) guideX=guide; else guideY=guide;
        return Math.max(0,Math.min(screen-size,best));
    }
    @Override protected void mouseClicked(int mx,int my,int button) throws IOException {
        geometry();
        if (mode>=0 && mode<lists.length && lists[mode]!=null) prepareList();
        if (button!=0) return;
        if (picker!=null) { picker.click(mx,my); return; }
        if (pendingDelete!=null && mode==5) {
            int x=cx+8,y=cy+25,w=cw-16;
            if (hit(mx,my,x+8,y+47,(w-20)/2,22)) {
                profileStatus=ModelStore.delete(pendingDelete)?"Perfil excluido":"Falha ao excluir";
                activeProfile=ModelStore.current(); pendingDelete=null;
            } else if (hit(mx,my,x+12+(w-20)/2,y+47,(w-20)/2,22)) pendingDelete=null;
            return;
        }
        if (typingModel) {
            int x=cx+8,y=cy+25,w=cw-16;
            if (hit(mx,my,x+8,y+73,(w-20)/2,24)) saveProfile();
            else if (hit(mx,my,x+12+(w-20)/2,y+73,(w-20)/2,24)) typingModel=false;
            return;
        }
        if (mode==2) {
            if (hit(mx,my,(width-150)/2+3,height-26,44,19)) { setMode(0); return; }
            for (int n=0;n<names.length;n++) {
                int i=(Math.max(0,selected)+n)%names.length; if (!placeable(i)) continue;
                HudConfig.Widget w=ClientHooks.config.widgets[i];
                int x=HudRender.x(w,width),y=HudRender.y(w,height),a=HudRender.width(w),b=HudRender.height(w);
                for (int c=0;c<4;c++) if (Math.abs(mx-x-((c&1)==0?0:a))<=7 && Math.abs(my-y-((c&2)==0?0:b))<=7) {
                    selected=i; corner=c; drag=i; startX=x; startY=y; startW=a; startH=b; startScale=w.scale; mouseX=mx; mouseY=my; return;
                }
                if (hit(mx,my,x,y,a,b)) { selected=drag=i; dx=mx-x; dy=my-y; corner=-1; return; }
            }
            return;
        }
        if (mode==8) {
            if (hit(mx,my,left+ww-29,top+6,23,24)) { close(); return; }
            for (int i=0;i<sideNames.length;i++) if (hit(mx,my,left+9,sideY(i),side-12,sideStep()-2)) {
                if (sideModes[i]==2) layout(); else setMode(sideModes[i]); return;
            }
            int gap=4,tabW=(cw-gap*(COSMETIC_TABS.length-1))/COSMETIC_TABS.length;
            if(hit(mx,my,cx,cy+17,cw,21)) {
                cosmeticTab=Math.max(0,Math.min(COSMETIC_TABS.length-1,(mx-cx)/(tabW+gap)));
                return;
            }
            if(hit(mx,my,cx+70,cy+113,Math.min(132,cw-86),25)) {
                String item=CosmeticsStore.ITEMS[cosmeticTab];
                boolean equipped=CosmeticsStore.isEquipped(item);
                if(CosmeticsStore.setEquipped(item,!equipped)) {
                    PlayerPresence.tick();
                    ClientHooks.changed();
                }
                return;
            }
            return;
        }
        if (hit(mx,my,left+ww-29,top+6,23,24)) { close(); return; }
        for (int i=0;i<sideNames.length;i++) if (hit(mx,my,left+9,sideY(i),side-12,sideStep()-2)) {
            if (sideModes[i]==2) layout(); else setMode(sideModes[i]); return;
        }
        if (mode>=0 && mode<lists.length && lists[mode]!=null) {
            if (list.click(mx,my)) { if (list.dragging()) scrollDragMode=mode; return; }
        }
        if (mode==7) {
            if (list.contains(mx,my)) for (int i=0;i<visible.size();i++)
                if (hit(mx,my,cx,listY(i),cw-30,20)) { togglePerformance(visible.get(i)); return; }
            return;
        }
        if (mode==4) {
            if (hit(mx,my,cx+cw-58,cy-2,58,19)) { setMode(0); return; }
            if (hit(mx,my,cx,cy+25,cw-30,20)) toggleMod(5+movementSelected);
            else if (movementSelected==0 && hit(mx,my,cx,cy+52,cw,23)) bindingPerspective=true;
            return;
        }
        if (mode==5) {
            if (hit(mx,my,cx+cw-100,cy+MODEL_SAVE_Y,100,22)) {
                typingModel=true; modelName=modelError=""; return;
            }
            java.util.List<ModelStore.Model> list=ModelStore.list();
            if (!this.list.contains(mx,my)) return;
            for (int i=0;i<visible.size();i++) {
                ModelStore.Model model=list.get(visible.get(i));
                int x=profileX(i),y=listY(i),w=profileCardW(),half=(w-12)/2;
                if (hit(mx,my,x+4,y+39,half,22)) {
                    if (ModelStore.apply(model)) { activeProfile=ModelStore.current(); profileStatus=""; }
                    else profileStatus="Falha ao selecionar";
                    return;
                }
                if (hit(mx,my,x+8+half,y+39,w-12-half,22)) { pendingDelete=model; return; }
            }
            return;
        }
        if (mode==6) {
            for (int i=0;i<3;i++) if (hit(mx,my,cx,cy+25+i*35,cw,29)) {
                GraphicsPresets.apply(i); presetStatus=presetNames[i]+" aplicado"; return;
            }
            return;
        }
        if (mode==0) {
            int fw=(cw-4*(FILTERS.length-1))/FILTERS.length;
            for (int i=0;i<FILTERS.length;i++) if (hit(mx,my,cx+i*(fw+4),cy+16,fw,19)) {
                modFilter=i; list.resetScroll(); return;
            }
            if (!list.contains(mx,my)) return;
            for (int i=0;i<visible.size();i++) if (hit(mx,my,modCardX(i),listY(i),modCardWidth(),53)) {
                int index=visible.get(i);
                int x=modCardX(i),y=listY(i),w=modCardWidth();
                if (my<y+21 && mx>=x+w-17) { ModFavorites.toggle(index); return; }
                int half=(w-8)/2;
                if (hit(mx,my,x+4,y+29,half-1,20)) toggleMod(index);
                else if (hit(mx,my,x+6+half,y+29,w-10-half,20) || my<y+26) openMod(index);
                return;
            }
            return;
        }
        if (hit(mx,my,cx,cy+19,cw,21)) {
            tab=Math.min(tabs().length-1,(mx-cx)/(tabWidth()+3)); return;
        }
        ClientHooks.changed();
        int y=contentY(); HudConfig.Widget w=widget();
        if (tab==tabs().length-1) {
            if (hit(mx,my,cx,y,cw,25)) { slider=3; setSlider(mx); }
            else if (hit(mx,my,cx,y+35,cw,21)) w.scale=100;
            return;
        }
        if (tab==0) {
            if (hit(mx,my,cx,y,cw,20)) w.enabled=!w.enabled;
            else if (selected==1 && hit(mx,my,cx,y+43,cw,21)) w.mouseMode=Math.min(2,(mx-cx)/((cw-6)/3+3));
            else if (selected==2 && hit(mx,my,cx,y+24,cw,20)) w.showMouse=!w.showMouse;
            else if (selected==3 && hit(mx,my,cx,y+24,cw,20)) w.showBlockName=!w.showBlockName;
            else if (selected==3 && hit(mx,my,cx,y+48,cw,20)) w.blockFill=!w.blockFill;
            else if ((selected!=3 || w.showBlockName) && hit(mx,my,cx,y+83,cw,21)) layout();
        } else {
            target=targetForTab();
            if (hit(mx,my,cx,y,cw,20)) {
                if (selected!=3 && tab==1) w.background=!w.background;
                else if (selected==3 && tab==2) w.blockFill=!w.blockFill;
                else if (selected==3 && tab==3) w.showBlockName=!w.showBlockName;
            } else if (hit(mx,my,cx,y+24,cw,24)) openPicker();
            else if (hit(mx,my,cx,y+52,cw,20)) rainbow(!isRainbow());
            else if (selected==4 && target==1 && hit(mx,my,cx,y+77,cw,23)) { slider=2; setSlider(mx); }
            else if ((target==0 || target==3 || target==4) && hit(mx,my,cx,y+77,cw,23)) { slider=0; setSlider(mx); }
            else if (target==3 && hit(mx,my,cx,y+101,cw,23)) { slider=1; setSlider(mx); }
        }
    }
    private void setSlider(int mx) {
        int v=Math.max(0,Math.min(255,(mx-cx-3)*255/(cw-6)));
        HudConfig.Widget w=widget();
        if (slider==3) {
            w.scale=50+Math.round(v*200/255f);
            w.x=Math.max(0,Math.min(w.x,width-HudRender.width(w)));
            w.y=Math.max(0,Math.min(w.y,height-HudRender.height(w)));
        } else if (slider==2) w.opacity=v;
        else if (slider==1) w.outlineWidth=1+Math.round(v*4/255f);
        else if (target==0) w.alpha=v; else if (target==3) w.outlineAlpha=v; else w.fillAlpha=v;
    }
    @Override public void handleMouseInput() throws IOException {
        int wheel=Mouse.getEventDWheel();
        if (wheel!=0 && mode>=0 && mode<lists.length && lists[mode]!=null) {
            geometry(); prepareList();
            int mx=Mouse.getEventX()*width/mc.displayWidth;
            int my=height-Mouse.getEventY()*height/mc.displayHeight-1;
            if (list.contains(mx,my)) list.wheel(wheel);
        }
        super.handleMouseInput();
    }
    @Override protected void mouseClickMove(int mx,int my,int button,long elapsed) {
        if (scrollDragMode>=0 && lists[scrollDragMode]!=null) { lists[scrollDragMode].drag(my); return; }
        ClientHooks.changed();
        if (picker!=null) { picker.dragged(mx,my); return; }
        if (slider>=0) { setSlider(mx); return; }
        if (drag<0) return;
        HudConfig.Widget w=ClientHooks.config.widgets[drag];
        if (corner<0) {
            w.x=snap(mx-dx,HudRender.width(w),width,true);
            w.y=snap(my-dy,HudRender.height(w),height,false);
        } else {
            boolean right=(corner&1)!=0,bottom=(corner&2)!=0;
            float fx=(startW+(right?1:-1)*(mx-mouseX))/(float)startW;
            float fy=(startH+(bottom?1:-1)*(my-mouseY))/(float)startH;
            float factor=Math.abs(fx-1)>Math.abs(fy-1)?fx:fy;
            int scale=Math.max(50,Math.min(250,Math.round(startScale*factor)));
            w.scale=scale;
            int nw=HudRender.width(w),nh=HudRender.height(w);
            w.x=Math.max(0,Math.min(width-nw,right?startX:startX+startW-nw));
            w.y=Math.max(0,Math.min(height-nh,bottom?startY:startY+startH-nh));
            guideX=guideY=-1;
        }
    }
    @Override protected void mouseReleased(int mx,int my,int state) {
        if (scrollDragMode>=0) lists[scrollDragMode].release();
        scrollDragMode=-1;
        drag=corner=slider=-1; guideX=guideY=-1; if (picker!=null) picker.release();
    }
    @Override protected void keyTyped(char ch,int code) throws IOException {
        if (picker!=null) { picker.key(ch,code); return; }
        if (pendingDelete!=null) {
            if (code==Keyboard.KEY_ESCAPE) pendingDelete=null;
            return;
        }
        if (bindingPerspective) {
            bindingPerspective=false;
            if (code!=Keyboard.KEY_ESCAPE && code>0 && code<256) {
                Movement.resetCamera(); Movement.perspectiveKey=code; ClientHooks.changed();
            }
            return;
        }
        if (typingModel) {
            if (code==Keyboard.KEY_ESCAPE) typingModel=false;
            else if (code==Keyboard.KEY_RETURN || code==Keyboard.KEY_NUMPADENTER) saveProfile();
            else if (code==Keyboard.KEY_BACK) {
                modelError="";
                if (!modelName.isEmpty()) modelName=modelName.substring(0,modelName.length()-1);
            } else if (ch>=32 && ch!=127 && modelName.length()<32) { modelName+=ch; modelError=""; }
            return;
        }
        if (mode>=0 && mode<lists.length && lists[mode]!=null && lists[mode].key(ch,code)) return;
        if (code==Keyboard.KEY_ESCAPE) { if (mode!=0) setMode(0); else close(); }
    }
    @Override public void onGuiClosed() { ClientHooks.save(); }
    @Override public boolean doesGuiPauseGame() { return false; }
}
