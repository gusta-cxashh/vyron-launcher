package dev.vyron.client;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Shared launcher/game cosmetic selection. */
final class CosmeticsStore {
    static final String WINTER_CAPE="vyron_winter_cape", WINTER_WINGS="vyron_winter_wings",
        WINTER_SHIELD="vyron_winter_shield", WINTER_HAT="vyron_winter_hat";
    static final String[] ITEMS={WINTER_CAPE,WINTER_WINGS,WINTER_SHIELD,WINTER_HAT};
    private static final String[] KEYS={"cape","wings","shield","hat"};
    private static long modified=Long.MIN_VALUE, length=-1;
    private static Set<String> cached=Collections.emptySet();

    static synchronized Set<String> equipped() {
        File file=file();
        if (file==null) return Collections.emptySet();
        long m=file.isFile()?file.lastModified():-1, n=file.isFile()?file.length():-1;
        if (m!=modified || n!=length) {
            Properties p=new Properties();
            if (file.isFile()) try (FileInputStream in=new FileInputStream(file)) { p.load(in); }
            catch (IOException ignored) { }
            Set<String> items=new LinkedHashSet<String>();
            for (int i=0;i<ITEMS.length;i++) if (ITEMS[i].equals(p.getProperty(KEYS[i]))) items.add(ITEMS[i]);
            cached=Collections.unmodifiableSet(items); modified=m; length=n;
        }
        return cached;
    }
    static boolean isEquipped(String id) { return equipped().contains(id); }
    static boolean capeEquipped() { return isEquipped(WINTER_CAPE); }
    static boolean setCapeEquipped(boolean enabled) { return setEquipped(WINTER_CAPE,enabled); }

    static synchronized boolean setEquipped(String id,boolean enabled) {
        int index=-1;
        for (int i=0;i<ITEMS.length;i++) if (ITEMS[i].equals(id)) index=i;
        File file=file();
        if (index<0 || file==null) return false;
        File parent=file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) return false;
        File temporary=new File(parent,".vyron-cosmetics-"+Long.toHexString(System.nanoTime())+".tmp");
        Properties p=new Properties();
        if (file.isFile()) try (FileInputStream in=new FileInputStream(file)) { p.load(in); }
        catch (IOException ignored) { }
        if (enabled) p.setProperty(KEYS[index],id); else p.remove(KEYS[index]);
        try {
            try (FileOutputStream out=new FileOutputStream(temporary)) { p.store(out,"Vyron Client cosmetics"); }
            try { Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            modified=Long.MIN_VALUE; length=-1;
            return true;
        } catch (IOException failure) { temporary.delete(); return false; }
    }
    private static File file() {
        Minecraft mc=Minecraft.getMinecraft();
        return mc==null || mc.mcDataDir==null?null:new File(mc.mcDataDir,"config/vyron-cosmetics.properties");
    }
    private CosmeticsStore() { }
}
