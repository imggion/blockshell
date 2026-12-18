package dev.t3craft.client;

import java.nio.file.*;
import java.util.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;

/** Keep only the shell live while playing. No prompt, project or thread text goes to a toast. */
final class T3Session {
    static final SystemToast.SystemToastId NOTICE=new SystemToast.SystemToastId(5500);
    private static final Path CONFIG=FabricLoader.getInstance().getConfigDir();
    private static final Path SESSION=CONFIG.resolve("t3craft.session");
    static final SystemToast.SystemToastId FINISHED=new SystemToast.SystemToastId(4300);
    private static final Path DONE=CONFIG.resolve("t3craft.completed");
    private static final Path MUTE=CONFIG.resolve("t3craft.muted");
    private static final Set<String> pending=new LinkedHashSet<>(),presented=new HashSet<>();
    private static Workspace ws;
    private static long retry,lastData,lastPing,showAt;
    private static int generation;
    static boolean muted=Files.exists(MUTE),completions=Files.exists(DONE);

    // Per-environment reducers and draft maps. Only the visible environment owns a socket.
    private static final Map<String,Workspace> workspaces=new HashMap<>();
    private static Workspace create(String id,String name) {
        var w=new Workspace(Minecraft.getInstance()::execute,System::currentTimeMillis,id,name);
        w.open(false);
        w.notify=chat->{
            if (muted || ws!=w) return;
            if (pending.isEmpty()) showAt=System.currentTimeMillis()+350;
            pending.add(chat.id());
        };
        w.onCompletion=chat->{
            if (ws==w && !muted && completions) SystemToast.addOrUpdate(Minecraft.getInstance().gui.toastManager(),FINISHED,
                    Component.literal(w.remote()?w.serverName:"Blockshell"),Component.literal("Thread completed"));
        };
        return w;
    }
    static Workspace current() {
        if(ws==null) {
            ws=workspaces.computeIfAbsent("",id->create(id,"Local"));
            connect();
        }
        return ws;
    }
    static String localId() {
        var local=workspaces.get("");
        return local!=null && local.wire!=null?local.wire.environmentId:localId;
    }
    private static String localId="";
    static boolean switchTo(Workspace source,String id,String name,String project,String thread) {
        if(ws!=source || source.locked() || source.uploads>0 || id.equals(source.serverId)) return false;
        if(!id.isEmpty() && !RelaySession.paired(id)) return false;
        generation++;
        pending.clear();presented.clear();
        var toasts=Minecraft.getInstance().gui.toastManager();
        SystemToast.forceHide(toasts,NOTICE);SystemToast.forceHide(toasts,FINISHED);
        if(!source.remote()) localId=source.wire.environmentId;
        source.wire.close();
        source.disconnected();
        source.wire=null;
        ws=workspaces.computeIfAbsent(id,k->create(k,name));
        ws.requestSelection(project,thread);
        connect();
        return true;
    }
    static void toggleCompletions() {
        try {
            if (completions) Files.deleteIfExists(DONE); else Files.createFile(DONE);
            completions=!completions;
            SystemToast.forceHide(Minecraft.getInstance().gui.toastManager(),FINISHED);
        } catch (java.io.IOException e) { ws.error="Could not save completion preference."; }
    }
    static void toggle() {
        try {
            if (muted) Files.deleteIfExists(MUTE); else Files.createFile(MUTE);
            muted=!muted;
            pending.clear(); presented.clear();
            SystemToast.forceHide(Minecraft.getInstance().gui.toastManager(),NOTICE);
            SystemToast.forceHide(Minecraft.getInstance().gui.toastManager(),FINISHED);
        } catch (java.io.IOException e) { ws.error="Could not save notification preference."; }
    }
    static void connect() {
        var mc=Minecraft.getInstance();
        if (ws.wire!=null) { ws.wire.close(); ws.disconnected(); }
        int n=++generation;
        ws.status="Connecting...";
        lastData=lastPing=System.currentTimeMillis(); retry=0;
        java.util.function.Consumer<com.google.gson.JsonObject> receive=packet->mc.execute(()->{
            if (generation!=n) return;
            lastData=System.currentTimeMillis();
            try {
                boolean connected=ws.online;
                ws.receive(packet);
                if (connected && !ws.online) offline("Connection lost.");
            } catch (RuntimeException e) { offline("Unexpected data from T3 Code."); }
        });
        java.util.function.Consumer<String> failure=message->mc.execute(()->{if(generation==n) offline(message);});
        ws.wire=ws.remote()?new T3Connection(ws.serverId,receive,failure):new T3Connection(SESSION,receive,failure);
        ws.wire.connect();
    }
    private static void offline(String message) {
        generation++;
        ws.wire.close(); ws.disconnected();
        ws.status=message;
        retry=ws.remote()?Long.MAX_VALUE:System.currentTimeMillis()+8000;
    }
    static void tick(Minecraft mc) {
        if (mc.level==null || mc.player==null) {
            if (ws!=null) {
                generation++; ws.wire.close(); ws.disconnected(); ws=null; localId="";retry=0; workspaces.clear(); pending.clear(); presented.clear();
                SystemToast.forceHide(mc.gui.toastManager(),NOTICE);
                SystemToast.forceHide(mc.gui.toastManager(),FINISHED);
            }
            return;
        }
        long now=System.currentTimeMillis();
        if (ws==null) {
            if (now>=retry && Files.isRegularFile(SESSION)) current();
            else if (now>=retry) retry=now+8000;
            return;
        }
        ws.wakeDue();
        if (!presented.isEmpty()) {
            presented.removeIf(id->ws.inbox().stream().noneMatch(c->c.id().equals(id)));
            if (presented.isEmpty()) SystemToast.forceHide(mc.gui.toastManager(),NOTICE);
        }
        if (!pending.isEmpty() && now>=showAt) {
            var alerts=ws.inbox().stream().filter(c->pending.contains(c.id())).toList();
            pending.clear();
            if (!alerts.isEmpty() && !muted && ws.online) {
                presented.clear();alerts.forEach(c->presented.add(c.id()));
                String title=alerts.size()>1?alerts.size()+" threads":alerts.getFirst().reason();
                SystemToast.addOrUpdate(mc.gui.toastManager(),NOTICE,Component.literal((ws.remote()?ws.serverName:"Blockshell")+"  /  "+title),
                        Component.literal("Open Terminal > Inbox"));
            }
        }
        if (retry!=0 && !ws.online) { if(now>=retry) connect(); return; }
        if (now-lastData>30000 || (ws.locked() && now-ws.actionAt>22000)) offline("T3 Code is not responding.");
        else if (now-lastPing>10000) { ws.wire.ping(); lastPing=now; }
    }
}
