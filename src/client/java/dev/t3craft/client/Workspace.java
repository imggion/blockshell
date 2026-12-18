package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.time.Instant;
import static dev.t3craft.client.ThreadPlacement.Section.*;
import java.net.URLEncoder;
import static java.nio.charset.StandardCharsets.UTF_8;
import static dev.t3craft.client.T3Connection.*;

/** Client-thread state. The shell subscription belongs to the player session, detail to the screen. */
final class Workspace extends Conversation {
    record Project(String id,String title,String cwd,JsonObject model,String favicon,JsonObject icon,String display) {
        boolean scratch() { return title.equals("No project") && cwd.endsWith("/scratch"); }
    }
    record Chat(String id,String project,String title,String status,String updated,String mode,JsonObject model,
                String parent,boolean agent,boolean pinned,String interaction,String worktree,String branch,
                String run,String providerThread,String attention,String reason,ThreadPlacement placement) {
        boolean busy() { return active(status); }
    }
    record Model(String provider,JsonObject selection,JsonObject capabilities,boolean compact) {}
    final Map<String,Project> projects=new LinkedHashMap<>();
    final Map<String,Chat> threads=new LinkedHashMap<>(), archived=new LinkedHashMap<>();
    final Map<String,Model> models=new LinkedHashMap<>();
    final Map<String,String> drafts=new HashMap<>();
    final Map<String,JsonArray> files=new HashMap<>();
    final Set<String> expanded=new HashSet<>(), writableAgents=new HashSet<>();
    final ThreadIndex index=new ThreadIndex();
    final String serverId,serverName;
    boolean remote() {return !serverId.isEmpty();}
    private String requestedProject="",requestedThread="";
    boolean targetMissing;
    void requestSelection(String projectId,String threadId) {
        requestedProject=projectId;requestedThread=threadId;targetMissing=false;
    }
    private void resolveSelection() {
        if(requestedProject.isEmpty()) return;
        var target=threads.get(requestedThread);
        if(!projects.containsKey(requestedProject) || !requestedThread.isEmpty() &&
                (target==null || !requestedProject.equals(target.project()))) {
            targetMissing=true;
            project=thread="";
        } else {
            project=requestedProject;thread=requestedThread;
            newMode="approval-required";newInteraction="default";modelOverride=false;baseRef="";
        }
        requestedProject=requestedThread="";
    }
    ConnectCatalog connected=ConnectCatalog.EMPTY;
    String catalogStatus="";
    private long nextCatalog;
    private boolean readingCatalog;

    void refreshCatalog(boolean force) {
        if(remote() || !online || wire==null || !ConnectCatalog.uuid(wire.environmentId) || readingCatalog ||
                (!force && clock.getAsLong()<nextCatalog)) return;
        String local=wire.environmentId;
        // The live local server and the desktop mirror must belong to this same profile.
        readingCatalog=true;
        catalogStatus="Syncing...";
        var source=wire;
        Thread.startVirtualThread(()->{
            try {
                var result=ConnectCatalog.load(local);
                main.accept(()->{if(wire==source && online) catalogReady(result,"");});
            } catch(Exception e) {
                main.accept(()->{if(wire==source && online) catalogReady(ConnectCatalog.EMPTY,"Desktop unavailable");});
            }
        });
    }
    private void catalogReady(ConnectCatalog state,String status) {
        connected=state;readingCatalog=false;catalogStatus=status;changes++;
        nextCatalog=clock.getAsLong()+60000;
    }
    private final Map<String,String> notified=new HashMap<>(),completed=new HashMap<>();
    private final LongSupplier clock;
    Consumer<Chat> onCompletion=c->{};
    private record Call(Consumer<JsonObject> result,Runnable failure,long epoch) {}
    private final Map<String,Call> callbacks=new HashMap<>();
    int uploads;
    private final Set<String> submitted=new HashSet<>();
    private final Consumer<Runnable> main;
    private Consumer<JsonObject> streamHandler;
    private String stream="",sentKey="",newId="";
    private Runnable success;
    private boolean initialized,opened=true;
    List<Chat> ordered=List.of();
    String project="",thread="",subscription="",action="",error="",status="Connecting...";
    String newMode="approval-required",newInteraction="default",baseRef="";
    JsonObject model=new JsonObject();
    boolean online,loaded,modelOverride;
    long seq=1,actionAt,epoch,edits;
    T3Connection wire;
    Consumer<Chat> notify=c->{};

    Workspace() { this(Runnable::run); }
    Workspace(Consumer<Runnable> main) { this(main,System::currentTimeMillis); }
    Workspace(Consumer<Runnable> main,LongSupplier clock) { this(main,clock,"","Local"); }
    Workspace(Consumer<Runnable> main,LongSupplier clock,String serverId,String serverName) {
        this.main=main;this.clock=clock;this.serverId=serverId;this.serverName=serverName;
    }
    String key() { return thread.isEmpty()?"new:"+project:thread; }
    Chat selected() { return threads.get(thread); }
    boolean busy() { return selected()!=null && selected().busy(); }
    boolean readOnly() { return selected()!=null && selected().agent && !writableAgents.contains(thread); }
    boolean locked() { return !action.isEmpty(); }
    boolean ready() { return online && !targetMissing && loaded && !locked() && projects.containsKey(project); }
    String mode() { return selected()==null?newMode:selected().mode; }
    String interaction() { return selected()==null?newInteraction:selected().interaction; }
    String cwd() { return selected()!=null && !selected().worktree.isEmpty()?selected().worktree:
            projects.containsKey(project)?projects.get(project).cwd:""; }
    String id() { return Long.toString(++seq); }
    static String uuid() { return UUID.randomUUID().toString(); }
    static String modelKey(JsonObject m) { return str(m,"instanceId")+"/"+str(m,"model"); }
    JsonArray files(String k) { return files.computeIfAbsent(k,x->new JsonArray()); }
    List<Chat> inbox() { return index.inbox; }

    void config() {
        rpc("server.getConfig",obj(),config->{
            models.clear();
            for (var p:objects(config,"providers")) {
                if (!yes(p,"enabled") || !yes(p,"installed") || !"ready".equals(str(p,"status"))) continue;
                boolean compact=objects(p,"slashCommands").stream().anyMatch(a->"compact".equals(str(a,"name")));
                for (var m:objects(p,"models")) {
                    var selection=obj("instanceId",str(p,"instanceId"),"model",str(m,"slug"));
                    models.put(modelKey(selection),new Model(first(p,"displayName","instanceId"),selection,
                            child(m,"capabilities"),compact));
                }
            }
            if (thread.isEmpty() && !modelOverride) defaultModel();
            changes++;
        });
    }
    private void defaultModel() {
        model=projects.containsKey(project)?projects.get(project).model:new JsonObject();
        if (!models.isEmpty() && !models.containsKey(modelKey(model))) model=models.values().iterator().next().selection;
    }
    void open(boolean open) {
        if (opened==open) return;
        opened=open;
        if (!open) { unsubscribe(); resetContent(); loaded=false; }
        else if (online) { subscribe(); config(); refreshCatalog(false); }
    }
    void select(String projectId,String threadId) {
        if (locked() || !projects.containsKey(projectId) || (!threadId.isEmpty() && !threads.containsKey(threadId))) return;
        if (!threadId.isEmpty() && !threads.get(threadId).project().equals(projectId)) return;
        targetMissing=false;
        project=projectId; thread=threadId; expanded.add(project);
        error=""; modelOverride=false; baseRef="";
        newMode="approval-required"; newInteraction="default";
        if (selected()!=null) model=selected().model; else defaultModel();
        subscribe();
    }
    private void unsubscribe() {
        epoch++; uploads=0;
        endStream();
        if (!subscription.isEmpty() && online) wire.interrupt(subscription);
        subscription="";
    }
    private void subscribe() {
        unsubscribe();
        resetContent();
        loaded=thread.isEmpty();
        if (opened && selected()!=null && online) {
            subscription=id();
            wire.request(subscription,"subscribeThread",obj("threadId",thread,"acceptBoundedSnapshot",true));
        }
    }
    void disconnected() {
        readingCatalog=false;nextCatalog=0;connected=ConnectCatalog.EMPTY;catalogStatus="";
        if (locked()) error="Check T3 before retrying. Outcome unknown.";
        action=subscription=newId=sentKey=stream="";
        success=null; streamHandler=null; callbacks.clear();
        online=loaded=loadingHistory=false; uploads=0;
        epoch++; changes++;
    }
    private void project(JsonObject p) {
        String id=str(p,"id");
        if (!str(p,"archivedAt").isBlank() || !str(p,"deletedAt").isBlank()) projects.remove(id);
        else if (!id.isEmpty()) {
            String title=str(p,"title");
            String repo=str(child(p,"repositoryIdentity"),"displayName");
            projects.put(id,new Project(id,title,str(p,"workspaceRoot"),child(p,"defaultModelSelection"),
                    str(p,"faviconPath"),child(p,"projectIcon"),!yes(p,"hasCustomTitle") && !repo.isBlank()?repo:title));
        }
    }
    private void chat(JsonObject t,boolean archive,boolean snapshot) {
        String id=str(t,"id");
        if (id.isBlank()) return;
        if (!str(t,"deletedAt").isEmpty()) { threads.remove(id); archived.remove(id); return; }
        var lineage=child(t,"lineage");
        String state=str(t,"status"),run=str(t,"latestRunId"),reason="",attention="";
        var placement=ThreadPlacement.read(t);
        var request=child(t,"pendingRuntimeRequest");
        if (!str(request,"id").isBlank()) {
            attention=str(request,"id");
            reason="user_input".equals(str(request,"kind"))?"Question":"Approval";
        } else if (placement.guest()) {
            attention="guest:"+str(child(t,"latestVisibleMessage"),"id"); reason="Guest message";
        } else if (yes(t,"hasActionableProposedPlan")) {
            attention="plan:"+run; reason="Plan ready";
        } else if ("waiting".equals(state) && !yes(t,"blockedOnThreadWait")) {
            attention="wait:"+run; reason="Waiting";
        } else if ("failed".equals(state)) { attention="error:"+run; reason="Run failed"; }
        Chat c=new Chat(id,str(t,"projectId"),str(t,"title"),state,str(t,"updatedAt"),str(t,"runtimeMode"),
                child(t,"modelSelection"),str(lineage,"parentThreadId"),"subagent".equals(str(lineage,"relationshipToParent")),
                !str(t,"pinnedAt").isEmpty(),str(t,"interactionMode"),str(t,"worktreePath"),str(t,"branch"),
                str(t,"activeRunId"),str(t,"activeProviderThreadId"),attention,reason,placement);
        if (archive || !str(t,"archivedAt").isBlank()) { threads.remove(id); archived.put(id,c); return; }
        archived.remove(id);
        var before=threads.put(id,c);
        if (state.equals("completed") && !run.isBlank()) {
            String last=completed.put(id,run);
            if (!snapshot && before!=null && before.busy() && !c.agent() && !run.equals(last)
                    && (before.placement.latestRun().equals(run) || before.run.equals(run))
                    && attention.isEmpty() && placement.section(c,clock.getAsLong(),false)==ACTIVE)
                onCompletion.accept(c);
        }
    }
    private void order() {
        ordered=threads.values().stream().sorted(Comparator.comparing(Chat::pinned).reversed()
                .thenComparing(c->c.placement.orderKey(c))).toList();
        classify();
    }
    void wakeDue() { if (online && clock.getAsLong()>=index.nextWake) classify(); }
    private void classify() {
        index.update(ordered,threads,projects.keySet(),clock.getAsLong());
        for (var c:ordered) if (index.asleep(c)) notified.remove(c.id);
        for (var c:inbox()) {
            String last=notified.put(c.id,c.attention);
            if (initialized && !c.attention.equals(last) && !(c.attention.startsWith("wait:") && last!=null))
                notify.accept(c);
        }
        changes++;
    }
    private void reconcile(boolean initial) {
        if(initial) resolveSelection();
        if(targetMissing) { if(initial) subscribe(); return; }
        if (selected()!=null) {
            if (!project.equals(selected().project)) { project=selected().project; expanded.add(project); }
            if (!modelOverride) model=selected().model;
        }
        if (locked()) return;
        boolean missing=!projects.containsKey(project) || (!thread.isEmpty() && selected()==null);
        if (missing && remote() && (!thread.isEmpty() || !project.isEmpty())) {
            targetMissing=true; project=thread="";subscribe();return;
        }
        if (missing) {
            var active=index.rows(ACTIVE);
            if (!active.isEmpty()) {
                var current=active.getFirst();
                project=current.project; thread=current.id;
            } else {
                if (!projects.containsKey(project)) project=projects.keySet().stream().findFirst().orElse("");
                thread="";
            }
            modelOverride=false; baseRef=""; newMode="approval-required"; newInteraction="default";
        }
        if (!modelOverride) {
            if (selected()!=null) model=selected().model; else defaultModel();
        }
        if (initial || missing) { expanded.add(project); subscribe(); }
    }
    private void shell(JsonObject update) {
        boolean initial=false;
        switch(str(update,"kind")) {
            case "snapshot" -> {
                initial=!update.has("resolvedRepositoryIdentityRoots");
                if (initial) { projects.clear(); threads.clear(); archived.clear(); }
                var s=child(update,"snapshot");
                for (var p:objects(s,"projects")) project(p);
                for (var t:objects(s,"threads")) chat(t,false,true);
                for (var t:objects(s,"archivedThreads")) chat(t,true,true);
                if (initial) online=true;
            }
            case "thread.updated" -> chat(child(update,"thread"),"archive".equals(str(update,"location")),false);
            case "thread.removed" -> { threads.remove(str(update,"threadId")); archived.remove(str(update,"threadId")); }
            case "project.updated" -> project(child(update,"project"));
            case "project.removed" -> projects.remove(str(update,"projectId"));
            default -> { return; }
        }
        order(); reconcile(initial);
        if (initial) initialized=true;
        if (initial && opened) {config();refreshCatalog(false);}
    }
    void archives() {
        rpc("orchestration.getArchivedShellSnapshot",obj(),s->{
            archived.clear();
            for (var t:objects(s,"threads")) if (!threads.containsKey(str(t,"id"))) chat(t,true,true);
            changes++;
        });
    }
    private void detail(JsonObject update) {
        if ("snapshot".equals(str(update,"kind"))) {
            var p=child(update,"projection");
            if (!thread.equals(str(child(p,"thread"),"id"))) return;
            resetContent();
            snapshot(p);
            cursor=yes(update,"hasMoreHistory")?str(update,"historyCursor"):"";
            loaded=true;
        } else {
            var e=child(update,"event");
            event(str(e,"type"),child(e,"payload"));
        }
        for (var a:agents.values()) {
            String child=str(a,"childThreadId");
            if (child.isBlank()) continue;
            if ("app_owned".equals(str(a,"origin"))) writableAgents.add(child);
            else writableAgents.remove(child);
        }
    }
    void history() {
        if (loadingHistory || cursor.isEmpty() || !online) return;
        loadingHistory=true;
        var connection=wire;
        String path="/api/orchestration/threads/"+URLEncoder.encode(thread,UTF_8)+"/history?cursor="
                +URLEncoder.encode(cursor,UTF_8)+"&view=conversation";
        async(()->JsonParser.parseString(new String(connection.transfer(path,null,"",24<<20),UTF_8)).getAsJsonObject(),
                page->{older(page);loadingHistory=false;},()->{loadingHistory=false;error="History unavailable. Retry.";});
    }
    <T> void async(java.util.concurrent.Callable<T> job,Consumer<T> done,Runnable failed) {
        long version=epoch;
        Thread.startVirtualThread(()->{
            try {
                T value=job.call();
                main.accept(()->{if (epoch==version) done.accept(value);});
            } catch (Exception e) { main.accept(()->{if(epoch==version) failed.run();}); }
        });
    }
    void rpc(String method,JsonObject payload,Consumer<JsonObject> result) {
        rpc(method,payload,result,null);
    }
    void rpc(String method,JsonObject payload,Consumer<JsonObject> result,Runnable failure) {
        if (!online) return;
        String token=id();
        callbacks.put(token,new Call(result,failure,epoch));
        wire.rpc(token,method,payload);
    }
    void stream(String method,JsonObject payload,Consumer<JsonObject> result) {
        endStream();
        stream=id(); streamHandler=result;
        wire.rpc(stream,method,payload);
    }
    void endStream() {
        if (!stream.isEmpty() && online) wire.interrupt(stream);
        stream=""; streamHandler=null;
    }
    void receive(JsonObject msg) {
        String id=str(msg,"requestId");
        if ("Chunk".equals(str(msg,"_tag"))) {
            for (var v:objects(msg,"values")) {
                if ("1".equals(id)) shell(v);
                else if (subscription.equals(id)) detail(v);
                else if (stream.equals(id) && streamHandler!=null) streamHandler.accept(v);
            }
            return;
        }
        if (!"Exit".equals(str(msg,"_tag"))) return;
        var exit=child(msg,"exit");
        boolean ok="Success".equals(str(exit,"_tag"));
        var value=child(exit,"value");
        var callback=callbacks.remove(id);
        String problem=!ok && exit.toString().contains("EnvironmentAuthorizationError")?
                (remote()?"Access denied. Check this server in Servers.":"Access denied. See pair-tools.command."):
                "T3 declined the request. Check T3 Code.";
        if (id.equals(action)) {
            var complete=success; success=null;
            action="";
            if (ok) {
                if (!sentKey.isEmpty()) { drafts.remove(sentKey); files.remove(sentKey); edits++; }
                if (!newId.isEmpty()) {
                    if (!threads.containsKey(newId)) { chat(child(child(value,"projection"),"thread"),false,true); order(); }
                    if (threads.containsKey(newId)) select(project,newId);
                }
            } else error=problem;
            newId=sentKey="";
            reconcile(false);
            if (ok && complete!=null) complete.run();
        } else if (callback!=null) {
            if (ok) callback.result.accept(value);
            else if (callback.epoch==epoch) {
                if (callback.failure!=null) callback.failure.run();
                else error=problem;
            }
        } else if (id.equals(stream)) {
            if (!ok) error=problem;
            stream=""; streamHandler=null;
        } else if (id.equals(subscription) || "1".equals(id)) {
            error="Subscription lost. Reconnect.";
            if ("1".equals(id)) online=false;
        }
        changes++;
    }

    void write(String method,JsonObject payload,Runnable done) {
        if (!ready()) return;
        error=""; success=done;
        action=id(); actionAt=System.currentTimeMillis();
        wire.rpc(action,method,payload);
    }
    void dispatch(JsonObject payload,Runnable done) {
        payload.addProperty("commandId",uuid());
        write("orchestration.dispatchCommand",payload,done);
    }
    void command(String type,Object... fields) {
        var p=obj(fields);
        p.addProperty("threadId",thread); p.addProperty("type",type);
        dispatch(p,null);
    }
    boolean canSnooze(Chat c) {
        return !c.agent && !index.childRequests.contains(c.id) && !c.placement.guest()
                && !c.reason.equals("Approval") && !c.placement.settled();
    }
    void organize(Chat expected,String type,long until) {
        Chat c=threads.get(expected.id);
        if (!ready() || c==null || c.agent || !expected.placement.equals(c.placement)
                || !expected.status.equals(c.status) || !expected.attention.equals(c.attention)) {
            error="Thread changed. Review it again."; return;
        }
        var cmd=obj("type",type,"threadId",c.id);
        boolean allowed=switch(type) {
            case "thread.snooze" -> {
                cmd.addProperty("snoozedUntil",Instant.ofEpochMilli(until).toString());
                yield canSnooze(c) && until>clock.getAsLong();
            }
            case "thread.unsnooze" -> { cmd.addProperty("reason","user");yield index.asleep(c); }
            case "thread.unsettle" -> { cmd.addProperty("reason","user");yield c.placement.settled(); }
            case "thread.settle" -> {
                if (!c.placement.latestRun().isBlank()) cmd.addProperty("expectedLatestRunId",c.placement.latestRun());
                yield !c.busy() && !c.placement.settled() && !index.childRequests.contains(c.id)
                        && !c.reason.equals("Approval") && !c.reason.equals("Question");
            }
            default -> false;
        };
        if (allowed) dispatch(cmd,null);
        else error="Action no longer available.";
    }
    void send(String text) {
        if (!ready() || readOnly() || !requests.isEmpty()) return;
        if (uploads>0) { error="Wait for file uploads to finish.";return; }
        JsonArray pending=files(key());
        if (text.isBlank() && pending.isEmpty()) return;
        if (str(model,"model").isEmpty()) { error="Choose an available model."; return; }
        sentKey=key();
        if (thread.isEmpty()) {
            newId=uuid();
            String title=text.strip().lines().findFirst().orElse("Attachments");
            title=title.substring(0,title.offsetByCodePoints(0,Math.min(64,title.codePointCount(0,title.length()))));
            write("orchestration.launchThread",obj("commandId",uuid(),"threadId",newId,"projectId",project,
                    "title",title,"creationSource","web","modelSelection",model,"runtimeMode",newMode,
                    "interactionMode",newInteraction,"workspaceStrategy",baseRef.isEmpty()?obj("type","root"):obj("type","worktree","baseRef",baseRef),
                    "initialMessage",obj("messageId",uuid(),"text",text,"attachments",pending)),null);
        } else {
            dispatch(obj("type","message.dispatch","createdBy","user","creationSource","web","threadId",thread,
                    "messageId",uuid(),"text",text,"attachments",pending,"modelSelection",model,
                    "dispatchMode",obj("type",busy()?"queue_after_active":"start_immediately")),()->modelOverride=false);
        }
    }
    void stop() { if (busy() && !readOnly()) command("thread.stop"); }
    void implementPlan(String id) {
        var p=plans.get(id);
        if (!ready() || busy() || readOnly() || !requests.isEmpty() || !"active".equals(str(p,"status"))
                || !"proposed_plan".equals(str(p,"kind")) || !"default".equals(interaction())) return;
        dispatch(obj("type","message.dispatch","createdBy","user","creationSource","web","threadId",thread,
                "messageId",uuid(),"text","Implement the proposed plan.","attachments",new JsonArray(),
                "sourcePlanRef",obj("threadId",thread,"planId",id),"modelSelection",model,
                "dispatchMode",obj("type","start_immediately")),null);
    }
    boolean canRespond(String id) {
        return ready() && requests.containsKey(id) && !submitted.contains(id)
                && Set.of("live","message").contains(str(child(requests.get(id),"responseCapability"),"type"));
    }
    void respond(String id,JsonObject payload) {
        if (!canRespond(id) || uploads>0) return;
        var prompt=prompts.get(id);
        if ("approval_request".equals(str(prompt,"type"))) {
            String decision=str(payload,"decision");
            if (!"live".equals(str(child(requests.get(id),"responseCapability"),"type"))) return;
            if (prompt.has("options") ? objects(prompt,"options").stream().noneMatch(o->decision.equals(str(o,"decision")))
                    : !Set.of("decline","accept").contains(decision)) return;
        } else if (!"user_input_request".equals(str(prompt,"type")) || !payload.has("answers")) return;
        payload.addProperty("threadId",thread); payload.addProperty("type","runtime-request.respond");
        payload.addProperty("requestId",id);
        dispatch(payload,()->{submitted.add(id);files.keySet().removeIf(k->k.startsWith("question:"+id+":"));});
    }
}
