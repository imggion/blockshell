package dev.t3craft.client;

import java.util.*;
import java.util.concurrent.*;
import dev.t3craft.client.ThreadPlacement.Section;

/** A single shell snapshot. No thread subscriptions, history, agent output or provider calls. */
record ServerThreads(String id,String name,List<Row> rows) {
    record Row(Section section, Workspace.Project project, String thread, String title, String updated) {}
    static ServerThreads capture(Workspace w) {
        var rows=new ArrayList<Row>();
        for(var section:Section.values()) for(var chat:w.index.rows(section)) {
            var p=w.projects.get(chat.project());
            if(p==null) continue;
            // Keep the environment prefix for the desktop icon cache, even when project IDs coincide.
            var badge=new Workspace.Project(w.serverId+"/"+p.id(),p.title(),p.cwd(),p.model(),p.favicon(),p.icon(),p.display());
            rows.add(new Row(section,badge,chat.id(),chat.title(),chat.updated()));
        }
        return new ServerThreads(w.serverId,w.serverName,List.copyOf(rows));
    }
    static ServerThreads read(String id,String name) throws Exception {
        var result=new CompletableFuture<ServerThreads>();
        var w=new Workspace(Runnable::run,System::currentTimeMillis,id,name);
        w.open(false);
        try(var wire=new T3Connection(id,packet->{
            if(result.isDone()) return;
            w.receive(packet);
            if(w.online && w.subscription.isEmpty()) result.complete(capture(w));
        },error->result.completeExceptionally(new java.io.IOException(error)))) {
            w.wire=wire;
            wire.connect();
            return result.get(25,TimeUnit.SECONDS);
        }
    }
}
