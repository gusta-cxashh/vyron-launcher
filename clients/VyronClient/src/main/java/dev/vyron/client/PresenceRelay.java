package dev.vyron.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.Session;

/** Shared, optional presence service. All network calls run off the game thread. */
final class PresenceRelay {
    private static final org.apache.logging.log4j.Logger LOG=org.apache.logging.log4j.LogManager.getLogger("VyronPresence");
    private static final String endpoint = endpoint();
    private static final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, "Vyron presence");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static final java.util.concurrent.ExecutorService watchers = Executors.newCachedThreadPool(new ThreadFactory() {
        public Thread newThread(Runnable task) {
            Thread thread=new Thread(task,"Vyron presence updates");
            thread.setDaemon(true);
            return thread;
        }
    });
    private static volatile Snapshot current;
    private static volatile Result result = new Result(0, 0, Collections.<UUID>emptySet(), Collections.<UUID>emptySet(),
        Collections.<String>emptySet(), Collections.<String>emptySet(),
        Collections.<UUID,Set<String>>emptyMap(), Collections.<String,Set<String>>emptyMap());
    private static long generation, nextSample;
    private static boolean started;
    // The following fields are confined to the executor.
    private static long workerGeneration, lastPoll, retryAt;
    private static int failures;
    private static Set<String> workerItems=Collections.emptySet();
    private static int reportedMatches=-1, reportedCapes=-1;
    private static long reportedGeneration=-1;
    private static String lease, workerRoom;
    private static volatile long watchEpoch;
    private static volatile boolean pushActive;
    private static Snapshot watched;
    private static String watchedLease;

    private static final class Snapshot {
        final long generation;
        final NetHandlerPlayClient handler;
        final String room, token;
        final GameProfile profile;
        final Set<UUID> ids;
        final Set<String> names;
        final Set<String> items;
        Snapshot(long generation, NetHandlerPlayClient handler, String room, Session session, Set<UUID> ids, Set<String> names, Set<String> items) {
            this.generation=generation; this.handler=handler; this.room=room;
            this.profile=session.getProfile(); this.token=session.getToken();
            this.ids=ids; this.names=names; this.items=items;
        }
    }
    private static final class Result {
        final long generation, expires;
        final Set<UUID> ids, capes;
        final Set<String> names, capeNames;
        final java.util.Map<UUID,Set<String>> items;
        final java.util.Map<String,Set<String>> itemsByName;
        Result(long generation, long expires, Set<UUID> ids, Set<UUID> capes, Set<String> names, Set<String> capeNames, java.util.Map<UUID,Set<String>> items, java.util.Map<String,Set<String>> itemsByName) {
            this.generation=generation; this.expires=expires; this.ids=ids; this.capes=capes;
            this.names=names; this.capeNames=capeNames; this.items=items; this.itemsByName=itemsByName;
        }
    }
    private static final class HttpFailure extends Exception {
        final int status;
        HttpFailure(int status) { this.status=status; }
    }
    private static String endpoint() {
        try {
            Properties p=new Properties();
            try (InputStream in=PresenceRelay.class.getResourceAsStream("/dev/vyron/assets/presence.properties")) {
                if (in!=null) p.load(in);
            }
            String value=System.getProperty("vyron.presence.endpoint",p.getProperty("endpoint","")).trim();
            while (value.endsWith("/")) value=value.substring(0,value.length()-1);
            URI uri=new URI(value);
            boolean local=Boolean.getBoolean("vyron.presence.localTest") && "http".equals(uri.getScheme())
                && "127.0.0.1".equals(uri.getHost());
            if ((!local && !"https".equals(uri.getScheme())) || uri.getHost()==null
                    || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null) return "";
            return value;
        } catch (Exception ignored) { return ""; }
    }
    private static String cleanName(String name) {
        if (name==null) return null;
        // Some proxies append a visible marker to offline profiles.
        name=name.replaceAll("\\u00a7.","").trim();
        while (name.endsWith("*")) name=name.substring(0,name.length()-1).trim();
        if (!name.matches("[A-Za-z0-9_]{3,16}")) return null;
        return name.toLowerCase(Locale.ROOT);
    }
    static boolean contains(UUID id, String name) {
        Snapshot s=current;
        Result r=result;
        if (s==null || r.generation!=s.generation || System.currentTimeMillis()>=r.expires) return false;
        String clean=cleanName(name);
        return (id!=null && r.ids.contains(id)) || (clean!=null && r.names.contains(clean));
    }
    static boolean hasCape(UUID id,String name) { return hasCosmetic(id,name,CosmeticsStore.WINTER_CAPE); }
    static boolean hasCosmetic(UUID id,String name,String item) {
        Snapshot s=current; Result r=result;
        if (s==null) return false;
        String clean=cleanName(name);
        if ((id!=null && s.profile.getId().equals(id)) || (clean!=null && clean.equals(cleanName(s.profile.getName())))) return s.items.contains(item);
        if (r.generation!=s.generation || System.currentTimeMillis()>=r.expires) return false;
        Set<String> a=id==null?null:r.items.get(id), b=clean==null?null:r.itemsByName.get(clean);
        return a!=null && a.contains(item) || b!=null && b.contains(item);
    }
    private static String room(Minecraft mc, NetHandlerPlayClient handler) {
        ServerData server=mc.getCurrentServerData();
        return PresenceRooms.address(handler.getNetworkManager().getRemoteAddress(),server==null?null:server.serverIP);
    }
    static void tick() {
        if (endpoint.isEmpty()) return;
        Minecraft mc=Minecraft.getMinecraft();
        NetHandlerPlayClient handler=mc!=null && mc.theWorld!=null && !mc.isSingleplayer()?mc.getNetHandler():null;
        Snapshot old=current;
        if (handler==null) {
            if (old!=null) { current=null; executor.execute(new Runnable() { public void run() { sync(); } }); }
            return;
        }
        long now=System.currentTimeMillis();
        if (old!=null && old.handler==handler && now<nextSample) return;
        nextSample=now+100;
        Session session=mc.getSession();
        String room=room(mc,handler);
        if (session==null || session.getProfile()==null || session.getProfile().getId()==null || room==null) {
            if (old!=null) { current=null; executor.execute(new Runnable() { public void run() { sync(); } }); }
            return;
        }
        Set<UUID> ids=new LinkedHashSet<UUID>();
        Set<String> names=new LinkedHashSet<String>();
        ids.add(session.getProfile().getId());
        String ownName=cleanName(session.getProfile().getName());
        if (ownName!=null) names.add(ownName);
        // A proxy may omit nearby players from the tab roster. Include the
        // actual player entities received from the current world as well.
        for (Object entity:mc.theWorld.playerEntities) {
            if (ids.size()>=256) break;
            if (!(entity instanceof AbstractClientPlayer)) continue;
            AbstractClientPlayer player=(AbstractClientPlayer)entity;
            if (player.getGameProfile()==null || player.getGameProfile().getId()==null) continue;
            ids.add(player.getGameProfile().getId());
            String playerName=cleanName(player.getGameProfile().getName());
            if (playerName!=null) names.add(playerName);
        }
        for (NetworkPlayerInfo info:handler.getPlayerInfoMap()) {
            if (ids.size()>=256) break;
            if (info!=null && info.getGameProfile()!=null && info.getGameProfile().getId()!=null) {
                ids.add(info.getGameProfile().getId());
                String playerName=cleanName(info.getGameProfile().getName());
                if (playerName!=null) names.add(playerName);
            }
        }
        Set<String> items=CosmeticsStore.equipped();
        boolean sessionChanged=old==null || old.handler!=handler || !old.room.equals(room)
            || !old.profile.getId().equals(session.getProfile().getId());
        boolean itemsChanged=old==null || !old.items.equals(items);
        boolean changed=sessionChanged || itemsChanged;
        long gen=sessionChanged?++generation:old.generation;
        current=new Snapshot(gen,handler,room,session,ids,names,items);
        if (!sessionChanged && (!old.ids.equals(ids) || !old.names.equals(names)))
            executor.execute(new Runnable() { public void run() { restartWatch(); } });
        if (changed) {
            LOG.info("[Vyron] Presence session started; visible profiles="+ids.size()+", names="+names.size()+", cosmetics="+items.size());
            if (!started) {
                started=true;
                executor.scheduleWithFixedDelay(new Runnable() { public void run() { sync(); } },10,10,TimeUnit.SECONDS);
            }
            executor.execute(new Runnable() { public void run() { sync(); } });
        }
    }
    private static String compact(UUID id) { return id.toString().replace("-",""); }
    private static UUID uuid(String value) {
        if (value==null || !value.matches("[a-f0-9]{32}")) return null;
        return UUID.fromString(value.substring(0,8)+"-"+value.substring(8,12)+"-"+value.substring(12,16)
            +"-"+value.substring(16,20)+"-"+value.substring(20));
    }
    private static JsonObject post(String path, JsonObject body, String bearer) throws Exception {
        return post(path,body,bearer,6000);
    }
    private static JsonObject post(String path, JsonObject body, String bearer, int timeout) throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL(endpoint+path).openConnection();
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(6000); c.setReadTimeout(timeout);
        c.setRequestProperty("User-Agent","VyronClient/1.0.19");
        c.setRequestProperty("Accept","application/json");
        c.setRequestMethod("POST"); c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/json; charset=utf-8");
        c.setRequestProperty("Cache-Control","no-store");
        if (bearer!=null) c.setRequestProperty("Authorization","Bearer "+bearer);
        byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(bytes.length);
        try {
            try (OutputStream out=c.getOutputStream()) { out.write(bytes); }
            int code=c.getResponseCode();
            if (code!=200) throw new HttpFailure(code);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try (InputStream in=c.getInputStream()) {
                byte[] buf=new byte[2048];
                for (int n; (n=in.read(buf))!=-1;) {
                    if (out.size()+n>32768) throw new IllegalStateException("Response too large");
                    out.write(buf,0,n);
                }
            }
            return new JsonParser().parse(new String(out.toByteArray(),StandardCharsets.UTF_8)).getAsJsonObject();
        } finally { c.disconnect(); }
    }
    private static String field(JsonObject object,String key,String pattern) {
        String value=object.get(key).getAsString();
        if (!value.matches(pattern)) throw new IllegalStateException("Invalid response");
        return value;
    }
    private static JsonObject roster(Snapshot s) {
        JsonArray ids=new JsonArray();
        for (UUID id:s.ids) ids.add(new JsonPrimitive(compact(id)));
        JsonArray names=new JsonArray();
        for (String name:s.names) names.add(new JsonPrimitive(name));
        JsonObject request=new JsonObject(); request.add("ids",ids); request.add("names",names);
        return request;
    }
    private static java.util.Set<String> cosmeticIds(JsonElement value) {
        Set<String> ids=new HashSet<String>();
        if (value!=null && value.isJsonArray() && value.getAsJsonArray().size()<=16)
            for (JsonElement item:value.getAsJsonArray()) if (item.isJsonPrimitive())
                for (String allowed:CosmeticsStore.ITEMS) if (allowed.equals(item.getAsString())) ids.add(allowed);
        return ids;
    }
    private static synchronized void applyReply(Snapshot s,JsonObject reply) {
        Snapshot latest=current;
        if (latest==null || latest.generation!=s.generation
                || !latest.ids.equals(s.ids) || !latest.names.equals(s.names)) return;
        long gen=s.generation;
            JsonArray found=reply.getAsJsonArray("ids");
            Set<UUID> visible=new HashSet<UUID>();
            if (found==null || found.size()>256) throw new IllegalStateException("Invalid response");
            for (JsonElement element:found) {
                UUID id=uuid(element.getAsString());
                if (id!=null && s.ids.contains(id)) visible.add(id);
            }
            java.util.Map<UUID,Set<String>> itemsById=new java.util.HashMap<UUID,Set<String>>();
            java.util.Map<String,Set<String>> itemsByName=new java.util.HashMap<String,Set<String>>();
            Set<UUID> capes=new HashSet<UUID>();
            Set<String> peerNames=new HashSet<String>();
            Set<String> capeNames=new HashSet<String>();
            JsonArray foundNames=reply.has("names") && reply.get("names").isJsonArray()?reply.getAsJsonArray("names"):null;
            if (foundNames!=null && foundNames.size()<=256) for (JsonElement element:foundNames) {
                if (element.isJsonPrimitive()) {
                    String name=cleanName(element.getAsString());
                    if (name!=null && s.names.contains(name)) peerNames.add(name);
                }
            }
            JsonObject allCosmetics=reply.has("cosmetics") && reply.get("cosmetics").isJsonObject()
                ? reply.getAsJsonObject("cosmetics") : null;
            if (allCosmetics!=null) for (UUID id:visible) {
                Set<String> values=cosmeticIds(allCosmetics.get(compact(id)));
                itemsById.put(id,values);
                if (values.contains(CosmeticsStore.WINTER_CAPE)) capes.add(id);
            }
            JsonObject cosmeticsByName=reply.has("cosmeticsByName") && reply.get("cosmeticsByName").isJsonObject()
                ? reply.getAsJsonObject("cosmeticsByName") : null;
            if (cosmeticsByName!=null) for (String name:peerNames) {
                Set<String> values=cosmeticIds(cosmeticsByName.get(name));
                itemsByName.put(name,values);
                if (values.contains(CosmeticsStore.WINTER_CAPE)) capeNames.add(name);
            }
            result=new Result(gen,System.currentTimeMillis()+35000,Collections.unmodifiableSet(visible),Collections.unmodifiableSet(capes),
                Collections.unmodifiableSet(peerNames),Collections.unmodifiableSet(capeNames),itemsById,itemsByName);
            int matches=Math.max(visible.size(),peerNames.size()), capeCount=Math.max(capes.size(),capeNames.size());
            if (reportedGeneration!=gen || reportedMatches!=matches || reportedCapes!=capeCount) {
                reportedGeneration=gen; reportedMatches=matches; reportedCapes=capeCount;
                LOG.info("[Vyron] Presence connected; matching Vyron players="+matches+", capes="+capeCount);
            }
    }
    // Called on the serial network executor, never on the render thread.
    private static void restartWatch() {
        final Snapshot s=current;
        final String token=lease;
        if (s==null || token==null || workerGeneration!=s.generation) return;
        if (watched!=null && watched.generation==s.generation && token.equals(watchedLease)
                && watched.ids.equals(s.ids) && watched.names.equals(s.names)) return;
        watched=s; watchedLease=token;
        final long epoch=++watchEpoch;
        watchers.execute(new Runnable() { public void run() { watchLoop(s,token,epoch); } });
    }
    private static void watchLoop(Snapshot s,String token,long epoch) {
        String known=null;
        while (epoch==watchEpoch) {
            try {
                JsonObject request=roster(s);
                if (known!=null) request.addProperty("known",known);
                JsonObject reply=post("/v1/watch",request,token,26000);
                if (epoch!=watchEpoch) return;
                known=field(reply,"stamp","[a-f0-9-]{1,24}");
                pushActive=true;
                applyReply(s,reply);
            } catch (Exception failure) {
                if (epoch!=watchEpoch) return;
                pushActive=false;
                if (failure instanceof HttpFailure && ((HttpFailure)failure).status==401) {
                    executor.execute(new Runnable() { public void run() {
                        if (epoch==watchEpoch && token.equals(lease)) {
                            ++watchEpoch; watched=null; watchedLease=null; lease=null;
                            lastPoll=0; retryAt=0; sync();
                        }
                    }});
                    return;
                }
                try { Thread.sleep(failure instanceof HttpFailure && ((HttpFailure)failure).status==409 ? 100 : 2000); }
                catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return; }
            }
        }
    }
    private static void sync() {
        Snapshot s=current;
        long gen=s==null?0:s.generation, now=System.currentTimeMillis();
        if (workerGeneration!=gen) {
            ++watchEpoch; watched=null; watchedLease=null; pushActive=false;
            if (lease!=null) try { post("/v1/leave",new JsonObject(),lease); } catch (Exception ignored) {}
            lease=null; workerItems=Collections.emptySet(); workerRoom=s==null?null:PresenceRooms.resolveHash(s.room);
            workerGeneration=gen; lastPoll=0; retryAt=0; failures=0;
            reportedMatches=-1; reportedCapes=-1; reportedGeneration=gen;
        }
        if (s==null) return;
        if (lease!=null && !workerItems.equals(s.items)) {
            if (now<retryAt) return;
            try {
                JsonObject update=new JsonObject();
                JsonArray cosmetics=new JsonArray();
                for (String item:s.items) cosmetics.add(new JsonPrimitive(item));
                update.add("cosmetics",cosmetics);
                post("/v1/cosmetics",update,lease);
                workerItems=s.items; failures=0; retryAt=0; lastPoll=now;
            } catch (Exception failure) {
                if (failure instanceof HttpFailure && ((HttpFailure)failure).status==401) {
                    lease=null; workerItems=Collections.emptySet(); lastPoll=0; retryAt=0;
                } else {
                    failures=Math.min(4,failures+1);
                    retryAt=now+Math.min(60000,10000L << (failures-1));
                    if (failures==1) LOG.warn("[Vyron] Cosmetic update failed; retrying automatically.");
                }
                return;
            }
        }
        if (pushActive && lease!=null) return;
        if (now<retryAt || lastPoll!=0 && now-lastPoll<9000) return;
        String stage="challenge";
        try {
            if (lease==null) {
                JsonObject request=new JsonObject();
                request.addProperty("id",compact(s.profile.getId())); request.addProperty("room",workerRoom);
                JsonObject challenge=post("/v1/challenge",request,null);
                String key=field(challenge,"challenge","[a-f0-9]{64}");
            JsonObject announce;
            boolean offline=s.token==null || s.token.isEmpty() || "0".equals(s.token);
            if (offline) {
                announce=new JsonObject(); announce.addProperty("challenge",key);
                announce.addProperty("id",compact(s.profile.getId())); announce.addProperty("guest",true);
            } else {
                stage="Minecraft certificate";
                MinecraftPlayerCertificate certificate=MinecraftPlayerCertificate.get(s.profile.getId(),s.token);
                announce=certificate.announce(key,workerRoom);
            }
            announce.addProperty("name",s.profile.getName());
            JsonArray cosmetics=new JsonArray();
            for (String item:s.items) cosmetics.add(new JsonPrimitive(item));
            announce.add("cosmetics",cosmetics);
                stage="registration";
                JsonObject reply=post("/v1/announce",announce,null);
                if (!compact(s.profile.getId()).equals(field(reply,"uuid","[a-f0-9]{32}")))
                    throw new IllegalStateException("Profile mismatch");
                lease=field(reply,"token","[a-f0-9]{64}");
                workerItems=s.items;
            }
            JsonObject request=roster(s);
            stage="player lookup";
            JsonObject reply=post("/v1/peers",request,lease);
            applyReply(s,reply);
            lastPoll=System.currentTimeMillis(); failures=0; retryAt=0;
            restartWatch();
        } catch (Exception failure) {
            if (failure instanceof HttpFailure && ((HttpFailure)failure).status==401) {
                lease=null; workerItems=Collections.emptySet();
            }
            failures=Math.min(4,failures+1);
            retryAt=System.currentTimeMillis()+Math.min(60000,10000L << (failures-1));
            if (failures==1) {
                String reason=failure instanceof HttpFailure?"HTTP "+((HttpFailure)failure).status:
                    failure instanceof MinecraftPlayerCertificate.Failure?"HTTP "+((MinecraftPlayerCertificate.Failure)failure).status:
                    failure instanceof java.net.UnknownHostException?"network unavailable":
                    failure instanceof java.net.SocketTimeoutException?"request timed out":failure.getClass().getSimpleName();
                LOG.warn("[Vyron] Presence "+stage+" failed ("+reason+"); retrying automatically.");
            }
        }
    }
    private PresenceRelay() {}
}

