package dev.t3craft.client;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import static dev.t3craft.client.T3Connection.*;

/** Switch the whole terminal, including its subscriptions, rather than routing individual messages. */
final class ServerBrowser extends Dashboard {
    private final Map<String,String> hosts=new LinkedHashMap<>();
    private final Map<String,ServerThreads> live=new LinkedHashMap<>();
    private final Set<String> loading=new HashSet<>(),failed=new HashSet<>();
    private ConnectCatalog snapshot;
    @Override boolean requiresConnection() { return false; }
    // A reconnect on the current host must not cancel discovery on the other hosts.
    private <T> void async(java.util.concurrent.Callable<T> operation,java.util.function.Consumer<T> done,Runnable failed) {
        var client=Minecraft.getInstance();
        Thread.startVirtualThread(()->{
            try {
                T value=operation.call();
                client.execute(()->{if(client.gui.screen()==ui && ui.dashboardVisible(this)) done.accept(value);});
            } catch(Exception e) {
                client.execute(()->{if(client.gui.screen()==ui && ui.dashboardVisible(this)) failed.run();});
            }
        });
    }
    private void loadThreads() {
        for(var entry:hosts.entrySet()) {
            String id=entry.getKey(),name=entry.getValue();
            if(id.equals(ui.ws.serverId)) {
                if(ui.ws.online) live.put(id,ServerThreads.capture(ui.ws)); else failed.add(id);
            }
            else if(RelaySession.paired(id) && loading.add(id)) {
                async(()->ServerThreads.read(id,name),result->{
                    loading.remove(id);addSnapshot(result);
                },()->{loading.remove(id);failed.add(id);invalidate();});
            }
        }
        invalidate();
    }
    void addSnapshot(ServerThreads threads) {
        hosts.put(threads.id(),threads.name());live.put(threads.id(),threads);invalidate();
    }
    private String selected="",status="";
    private boolean busy,signed;
    private final boolean discover;
    ServerBrowser(TerminalScreen ui,String focus) {this(ui,focus,true);}
    ServerBrowser(TerminalScreen ui,String focus,boolean discover) {
        super(ui,"Servers");selected=focus;this.discover=discover;
    }
    private void update() {
        snapshot=ui.ws.connected;
        for(var server:snapshot.servers()) hosts.put(server.id(),server.name());
        reset();
    }
    @Override void refresh() {
        if(busy || !loading.isEmpty()) return;
        hosts.clear();live.clear();failed.clear();
        update();
        if(!discover) return;
        ui.ws.refreshCatalog(true);
        var w=ui.ws;
        String local=w.remote()?T3Session.localId():w.wire.environmentId;
        signed=ConnectAccount.signedIn();
        busy=true;status="Loading servers...";
        async(()->{
            var results=ConnectAccount.savedServers();
            if(signed) for(var env:ConnectAccount.environments()) {
                var j=env.getAsJsonObject();
                String id=str(j,"environmentId");
                if(!id.equals(local) && ConnectCatalog.uuid(id)) results.putIfAbsent(id,str(j,"label"));
            }
            return results;
        },results->{
            busy=false;status="";
            hosts.putAll(results);update();loadThreads();
        },()->{busy=false;status="Account unavailable. Sign in again.";hosts.putAll(ConnectAccount.savedServers());update();loadThreads();});
    }
    @Override boolean back() {
        if(selected.isBlank()) return false;
        selected="";reset();return true;
    }
    private void authorize(String id) {
        if(busy) return;
        String code=id.isEmpty()?"":Minecraft.getInstance().keyboardHandler.getClipboard();
        busy=true;
        status=id.isEmpty()?"Complete sign-in in your browser.":"Pairing with "+hosts.get(id)+"...";
        reset();
        async(()->{
            try {
                if(id.isEmpty()) ConnectAccount.signIn();
                else RelaySession.pair(id,code);
                return "";
            } catch(ConnectAccount.Problem e) {return e.getMessage();}
        },error->{
            busy=false;status=error;
            if(error.isEmpty()) {selected="";refresh();} else reset();
        },()->{busy=false;status="Could not connect. Try again.";reset();});
    }
    @Override void header(GuiGraphicsExtractor g) {
        if(snapshot!=ui.ws.connected) update();
        new TerminalArt(g).server(x+1,y+23,t.ink,t.accent);
        label(g,"Current  /  "+ui.ws.serverName,x+17,y+24,w-87,t.ink);
        if(discover && !busy && loading.isEmpty()) button(g,signed?"Account":"Sign in",x+w-63,y+20,63,false,()->{
            if(!signed) authorize(""); else {selected="account";reset();}
        });
    }
    @Override void content() {
        gap(4);
        if(!status.isBlank()) wrap(status,busy?t.muted:t.warning);
        if(selected.equals("account")) {
            wrap("Blockshell uses T3 Connect to find servers. Each paired server has a separate chat session.",t.text);
            action("Sign in again",()->authorize(""));
            action("Sign out of discovery",()->{
                try {ConnectAccount.signOut();selected="";refresh();}
                catch(Exception e) {status="Could not sign out.";reset();}
            });
            wrap("To revoke a chat session, open Sharing & access on that server and revoke Blockshell (formerly T3Craft).",t.muted);
            return;
        }
        if(!selected.isEmpty() && hosts.containsKey(selected)) {
            String id=selected;
            String name=hosts.get(id);
            line(name,t.accent);
            boolean paired=RelaySession.paired(id);
            if(paired) action("Open live threads",()->ui.switchServer(id,name,"",""));
            if(!paired || signed) {
                gap(5);
                line(paired?"Replace pairing":"Pair this server",t.blue);
                wrap("In T3 Code, select "+name+" and open Settings > Sharing & access. Create a pairing link and copy the code only.",t.text);
                wrap("Allow viewing and operating threads. Blockshell reads the code from your clipboard only when you click below.",t.muted);
                if(!busy && loading.isEmpty() && signed) action("Pair from clipboard",()->authorize(id));
                else if(!busy && !signed) action("Sign in to T3 Connect",()->authorize(""));
            }
            return;
        }
        if(ui.ws.remote()) action("Local  /  Return to this Mac",ui::localServer);
        if(hosts.isEmpty() && !busy) wrap("Sign in to T3 Connect to find your servers.",t.muted);
        for(var entry:hosts.entrySet()) {
            String id=entry.getKey(),name=entry.getValue();
            boolean current=id.equals(ui.ws.serverId);
            boolean paired=live.containsKey(id) || RelaySession.paired(id);
            gap(3);
            add(22,(g,py)->{
                String hint=current && ui.ws.online?"Current":loading.contains(id)?"Loading":failed.contains(id)?"Offline":
                        paired?live.containsKey(id)?quantity(live.get(id).rows().size(),"chat"):"Open chats":"Pair";
                int main=paired && (!current || !ui.ws.online)?w-22:w;
                boolean over=hit(g,x,py,main,20,name,()->{
                    if(current) {ui.home("Chat");if(!ui.ws.online) T3Session.connect();}
                    else if(paired) ui.switchServer(id,name,"","");
                    else {selected=id;reset();}
                });
                g.fill(x,py,x+w,py+20,over?t.hover:t.side);
                new TerminalArt(g).server(x+5,py+5,t.muted,paired?t.accent:t.warning);
                label(g,name,x+22,py+6,main-font.width(hint+" >")-36,t.text);
                right(g,hint+" >",x+main-6,py+6,paired && !failed.contains(id)?t.accent:t.warning);
                if(main<w) {
                    boolean menu=hit(g,x+w-20,py+2,19,16,"Pairing",()->{selected=id;reset();});
                    new TerminalArt(g).key(x+w-20,py+2,19,16,t.key,menu);
                    label(g,"...",x+w-15,py+5,14,t.ink);
                }
            });
        }
        for(var section:ThreadPlacement.Section.values()) {
            record Item(ServerThreads host,ServerThreads.Row row) {}
            var items=new ArrayList<Item>();
            for(var host:live.values()) for(var row:host.rows())
                if(row.section()==section) items.add(new Item(host,row));
            if(items.isEmpty()) continue;
            items.sort(Comparator.comparingLong((Item i)->ThreadPlacement.instant(i.row.updated())).reversed());
            gap(7);
            line(section.label+"  /  "+items.size(),t.accent);
            for(var item:items) {
                var host=item.host;
                var row=item.row;
                var p=row.project();
                chatRow(host.name(),p,row.title(),()->ui.switchServer(host.id(),host.name(),
                        p.id().substring(host.id().length()+1),row.thread()));
            }
        }
        if(snapshot.servers().isEmpty()) return;
        record Row(ConnectCatalog.Server host,Workspace.Project project,ConnectCatalog.ThreadInfo thread) {}
        var rows=new ArrayList<Row>();
        for(var server:snapshot.servers()) if(!live.containsKey(server.id()) && !loading.contains(server.id())) for(var project:server.projects())
            for(var thread:server.threads(project)) rows.add(new Row(server,project,thread));
        rows.sort(Comparator.comparing((Row r)->r.thread.updated()).reversed());
        if(!rows.isEmpty()) {
            gap(8);
            line("Recent threads  /  Desktop snapshot",t.muted);
        }
        for(var r:rows) chatRow(r.host.name(),r.project,r.thread.title(),()->{
            if(RelaySession.paired(r.host.id())) ui.openRemote(r.host,r.project,r.thread.id());
            else {selected=r.host.id();reset();}
        });
    }
    private void chatRow(String server,Workspace.Project p,String title,Runnable choose) {
        add(28,(g,py)->{
            boolean over=hit(g,x,py,w,27,title,choose);
            if(over) g.fill(x,py,x+w,py+27,t.hover);
            ProjectBadge.draw(g,font,ui.media,p,x+4,py+6,14,t.light);
            label(g,title.isBlank()?"Untitled":title,x+24,py+4,w-29,t.text);
            label(g,server+"  /  "+p.display(),x+24,py+15,w-29,t.blue);
        });
    }
}
