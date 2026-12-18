package dev.t3craft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.Conversation.*;

/** A read-only replica of the last desktop shell. Remote IDs never enter the local reducer. */
record ConnectCatalog(List<Server> servers,Map<String,byte[]> icons,int older) {
    static final ConnectCatalog EMPTY=new ConnectCatalog(List.of(),Map.of(),0);
    static final long MAX_AGE=Duration.ofDays(7).toMillis();
    record ThreadInfo(String id,String title,String status,String updated) {}
    record Server(String id,String name,long at,List<Workspace.Project> projects,Map<String,List<ThreadInfo>> threads) {
        List<ThreadInfo> threads(Workspace.Project p) {return threads.getOrDefault(p.id(),List.of());}
    }
    static boolean uuid(String value) {
        return value.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    }
    Server server(Workspace.Project project) {
        for(var server:servers) if(project.id().startsWith(server.id()+"/")) return server;
        return null;
    }
    static ConnectCatalog load(String local) throws IOException {
        if(!uuid(local)) throw new IOException("Missing local environment");
        Path root=Path.of(System.getProperty("user.home"),"Library/Application Support/t3code-v2");
        var store=DesktopStore.read(root.resolve("IndexedDB"));
        if(!store.environments().contains(local)) throw new IOException("Different T3 profile");
        var servers=new ArrayList<Server>();
        int older=0;
        for(var id:store.environments()) {
            if(!uuid(id) || id.equals(local)) continue;
            try {
                var shell=JsonParser.parseString(store.document(2,id)).getAsJsonObject();
                long at=UsageReport.count(child(shell,"origin"),"snapshotAt");
                if(!recent(at,System.currentTimeMillis())) {older++;continue;}
                var config=JsonParser.parseString(store.document(4,id)).getAsJsonObject();
                var server=server(id,shell,config,at);
                if(server!=null && !server.projects.isEmpty()) servers.add(server);
            } catch(IOException | RuntimeException ignored) {
                // One environment can be in the middle of compaction while the rest are readable.
            }
        }
        servers.sort(Comparator.comparingLong(Server::at).reversed());
        var icons=DesktopIcons.read(root.resolve("Cache/Cache_Data"),servers);
        return new ConnectCatalog(List.copyOf(servers),icons,older);
    }
    static boolean recent(long at,long now) {return at>0 && at<=now+300000 && now-at<=MAX_AGE;}
    static Server server(String id,JsonObject shell,JsonObject config,long at) {
        var info=child(child(config,"config"),"environment");
        String name=str(info,"label");
        if(!uuid(id) || !id.equals(str(shell,"environmentId")) || !id.equals(str(config,"environmentId"))
                || !id.equals(str(info,"environmentId")) || name.isBlank()) return null;
        var snapshot=child(shell,"snapshot");
        var projects=new ArrayList<Workspace.Project>();
        for(var p:objects(snapshot,"projects")) {
            String pid=str(p,"id"),title=str(p,"title");
            if(!uuid(pid) || title.isBlank() || !str(p,"archivedAt").isBlank() || !str(p,"deletedAt").isBlank()) continue;
            String repo=str(child(p,"repositoryIdentity"),"displayName");
            projects.add(new Workspace.Project(id+"/"+pid,title,str(p,"workspaceRoot"),obj(),str(p,"faviconPath"),
                    child(p,"projectIcon"),!yes(p,"hasCustomTitle") && !repo.isBlank()?repo:title));
        }
        projects.sort(Comparator.comparing(Workspace.Project::scratch).thenComparing(Workspace.Project::display,String.CASE_INSENSITIVE_ORDER));
        Map<String,List<ThreadInfo>> threads=new HashMap<>();
        for(var item:objects(snapshot,"threads")) {
            if(!uuid(str(item,"id")) || !str(item,"archivedAt").isBlank() || !str(item,"deletedAt").isBlank() ||
                    !str(child(item,"lineage"),"parentThreadId").isBlank()) continue;
            String key=id+"/"+str(item,"projectId");
            threads.computeIfAbsent(key,k->new ArrayList<>()).add(new ThreadInfo(str(item,"id"),str(item,"title"),
                    str(item,"status"),str(item,"updatedAt")));
        }
        for(var list:threads.values()) list.sort(Comparator.comparing(ThreadInfo::updated).reversed());
        return new Server(id,name,at,List.copyOf(projects),threads);
    }
}
