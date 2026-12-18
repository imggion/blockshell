package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.TerminalScreen.*;
import static dev.t3craft.client.Markdown.*;
import static dev.t3craft.client.Workspace.modelKey;

/** Render individual views only on a data or navigation change. */
final class Panels extends ProjectPanels {
    private final Map<String,JsonObject> answers=new HashMap<>();
    private final Map<String,String> feedback=new HashMap<>();
    private String output="",search="";
    private JsonObject full,options;
    String request="";
    private List<Workspace.Chat> sorted=List.of(),tree=List.of();
    private final Map<String,Integer> depth=new HashMap<>();

    Panels(TerminalScreen screen) { super(screen); }

    List<Workspace.Chat> tree() {
        if (sorted!=w.ordered) {
            sorted=w.ordered;
            depth.clear();
            var children=new HashMap<String,List<Workspace.Chat>>();
            for (var c:sorted) {
                var parent=w.threads.get(c.parent());
                String key=parent!=null && parent.project().equals(c.project())?c.parent():"";
                children.computeIfAbsent(key,k->new ArrayList<>()).add(c);
            }
            tree=new ArrayList<>();
            append(children,"",0);
            for (var c:sorted) if (!depth.containsKey(c.id())) tree.add(c);
        }
        return tree;
    }
    private void append(Map<String,List<Workspace.Chat>> children,String parent,int d) {
        for (var c:children.getOrDefault(parent,List.of())) {
            if (depth.putIfAbsent(c.id(),d)!=null) continue;
            tree.add(c);
            if (d<32) append(children,c.id(),d+1);
        }
    }
    int indent(Workspace.Chat c) { return Math.min(3,depth.getOrDefault(c.id(),0))*7; }
    private Map<String,JsonObject> agents() {
        Map<String,JsonObject> byId=new LinkedHashMap<>();
        Set<String> children=new HashSet<>();
        for (var e:w.agents.entrySet()) {
            String id=str(e.getValue(),"childThreadId");
            if (id.isBlank() || children.add(id)) byId.put(e.getKey(),e.getValue());
        }
        for (var c:w.ordered) if (c.agent() && c.parent().equals(w.thread) && children.add(c.id()))
            byId.put(c.id(),obj("title",c.title(),"childThreadId",c.id(),"status",c.status()));
        return byId;
    }
    int agentCount() { return w.thread.isEmpty()?0:agents().size(); }
    private String turn(JsonObject i) {
        var run=w.runs.get(str(i,"runId"));
        return run==null?"":"Turn "+str(run,"ordinal")+"  /  ";
    }
    private String name(Workspace.Chat c) {
        var p=w.projects.get(c.project());
        return (p==null?"":p.title()+" / ")+(c.agent()?"Agent / ":"")+c.title();
    }
    String usage() {
        int pct=usagePercent();
        return pct<0?"":pct+"% context";
    }
    int usagePercent() {
        var provider=w.selected()==null?null:w.providers.get(w.selected().providerThread());
        if (provider==null && !w.providers.isEmpty()) provider=w.providers.lastEntry().getValue();
        var usage=child(provider,"contextUsage");
        int max=number(usage,"maxTokens"),used=number(usage,"usedTokens");
        return max<=0?-1:(int)Math.round(100.0*used/max);
    }
    static String pretty(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0))+s.substring(1).replace('_',' ').replace('-',' ');
    }
    void find() {
        ui.query("Search project names, thread titles and loaded messages",search,"Find",s->{search=s;ui.home("Search");});
    }
    void build() {
        switch(ui.page) {
            case "Search" -> {
                String needle=search.toLowerCase(Locale.ROOT);
                ui.option("Find again  /  "+search,this::find);
                for (var c:w.ordered) if (name(c).toLowerCase(Locale.ROOT).contains(needle))
                    ui.option(w.index.section(c).label+"  /  "+name(c),()->ui.reveal(c));
                for (var m:w.messages.values()) if (m.text().toLowerCase(Locale.ROOT).contains(needle))
                    ui.option(m.role()+"  /  "+m.text().substring(0,Math.min(m.text().length(),110)),()->show(m.text()));
                history();
            }
            case "Organize" -> organize();
            case "Snooze" -> snooze();
            case "Inbox" -> {
                ui.option("Minecraft notifications  /  "+(T3Session.muted?"Off":"On"),()->{T3Session.toggle();ui.invalidate();});
                ui.option("Thread completed  /  "+(T3Session.completions?"On":"Off"),()->{T3Session.toggleCompletions();ui.invalidate();});
                if (w.inbox().isEmpty()) ui.text("No threads need attention.",MUTED);
                for (var c:w.inbox()) ui.option(c.reason()+"  /  "+name(c),WARN,()->{
                    ui.reveal(c);
                    if (w.thread.equals(c.id()) && !c.reason().equals("Guest message")) ui.go(switch(c.reason()) {
                        case "Plan ready" -> "Plan";
                        case "Run failed" -> "Activity";
                        default -> "Requests";
                    });
                });
            }
            case "Agents" -> {
                if (w.selected()!=null && w.selected().agent())
                    ui.option("Back to parent",()->ui.select(w.threads.get(w.selected().parent())));
                for (var e:agents().entrySet()) {
                    var a=e.getValue();
                    var c=w.threads.get(str(a,"childThreadId"));
                    String status=c!=null && !c.attention().isEmpty()?c.reason():str(a,"status");
                    ui.option(pretty(status)+"  /  "+first(a,"title","model","driver","origin"),active(status)?MINT:BLUE,()->ui.go("Agent",e.getKey()));
                    String summary=first(a,"progress","result");
                    if (!summary.isBlank()) ui.text(turn(a)+summary.substring(0,Math.min(140,summary.length())),MUTED);
                }
                if (agentCount()==0) ui.text("No subagents in this conversation.",MUTED);
                if (!w.thread.isEmpty()) ui.option("Load native agent steps",()->{
                    full=null;ui.go("Native work");
                    ui.fetch("orchestration.getNativeChildWork",obj("threadId",w.thread),r->full=r);
                });
            }
            case "Native work" -> {
                if (full==null) ui.text("Loading...");
                else if (objects(full,"children").isEmpty()) ui.text("No additional steps from the provider.");
                else for (var a:objects(full,"children")) {
                    ui.title(str(a,"role")); ui.text(str(a,"prompt"));
                    for (var s:objects(a,"steps")) {
                        if (str(s,"type").toLowerCase(Locale.ROOT).contains("reason")) continue;
                        ui.text(str(s,"status")+"  "+str(s,"type"),BLUE); ui.text(str(s,"text"));
                        for (var t:objects(s,"toolCalls")) { ui.title(str(t,"name")); ui.code(str(t,"input")); }
                    }
                    if (yes(a,"truncated")) ui.text("Truncated by T3 Code.",WARN);
                }
            }
            case "Agent" -> agent();
            case "Requests" -> {
                if (w.requests.isEmpty()) ui.text(w.loaded?"No open requests.":"Loading...");
                for (var r:w.requests.values()) {
                    String id=str(r,"id");
                    ui.option(pretty(str(r,"kind"))+"  /  "+first(w.prompts.get(id),"title","prompt"),WARN,
                            ()->{request=id;ui.go("Request",id);});
                }
                for (var c:w.inbox()) if (c.parent().equals(w.thread)) ui.option(c.reason()+"  /  "+c.title(),()->ui.select(c));
            }
            case "Request" -> review();
            case "Activity" -> {
                history();
                if (w.items.isEmpty()) ui.text("No activity yet.",MUTED);
                for (var e:w.items.reversed().entrySet()) {
                    var i=e.getValue();
                    ui.option(turn(i)+str(i,"status")+"  /  "+first(i,"title","toolName","fileName","type"),
                            "failed".equals(str(i,"status"))?RED:BLUE,()->detail(i));
                }
            }
            case "Step" -> step();
            case "Plan" -> {
                if (w.plans.isEmpty()) ui.text("No plan yet.",MUTED);
                for (var p:w.plans.reversed().values()) {
                    ui.title(turn(p)+first(p,"status","kind","title"));
                    ui.text(first(p,"markdown","explanation"));
                    if ("proposed_plan".equals(str(p,"kind")) && "active".equals(str(p,"status")) && !w.busy() && !w.readOnly()) {
                        if ("plan".equals(w.interaction())) ui.text("Switch to default mode below to implement the plan.",WARN);
                        else if (w.requests.isEmpty()) ui.option("Implement plan",MINT,()->ui.confirm(
                                "Start work on this plan with "+pretty(w.mode())+" permissions?\n"+str(p,"markdown"),()->{
                            if (w.plans.get(str(p,"id"))==p) {w.implementPlan(str(p,"id"));ui.home("Chat");}
                        }));
                    }
                    for (var s:objects(p,"steps")) ui.text(switch(str(s,"status")) {
                        case "completed" -> "[x] "; case "running" -> "[>] "; default -> "[ ] ";
                    }+str(s,"text"),"running".equals(str(s,"status"))?MINT:PAPER);
                }
                if (!w.requests.isEmpty()) ui.option("Review requests",()->ui.go("Requests"));
                if (!w.readOnly()) ui.option("Toggle plan mode  /  "+pretty(w.interaction()),this::interaction);
            }
            case "Changes" -> changes();
            case "Checkpoint" -> checkpoint();
            case "Output" -> output(output);
            case "Models" -> {
                ui.option("Refresh providers",w::config);
                for (var e:w.models.entrySet()) {
                    var m=e.getValue();
                    boolean selected=modelKey(w.model).equals(e.getKey());
                    ui.option((selected?"* ":"")+m.provider()+"  /  "+str(m.selection(),"model"),selected?MINT:BLUE,
                            ()->{options=(selected?w.model:m.selection()).deepCopy();ui.go("Model",e.getKey());});
                }
            }
            case "Model" -> model();
            case "Queue" -> queue();
            case "More" -> more();
            case "Permissions" -> {
                ui.text("Current mode  /  "+w.mode());
                for (var mode:List.of("approval-required","auto-accept-edits","auto","full-access"))
                    ui.option(pretty(mode),mode.equals(w.mode())?MINT:WARN,()->ui.confirm("Use "+mode+" for this thread?\n"
                            +"Automated permissions can allow changes to files and commands on this computer.",()->{
                        if (w.thread.isEmpty()) w.newMode=mode; else w.command("thread.runtime-mode.set","runtimeMode",mode);
                        ui.home("Chat");
                    }));
            }
            case "Move" -> {
                for (var p:w.projects.values()) if (!p.id().equals(w.project))
                    ui.option(p.title(),()->ui.confirm("Move this thread to "+p.title()+"?",()->{
                        if (!w.busy()) w.write("threads.moveWorkspace",obj("threadId",w.thread,"target",obj("type","project","projectId",p.id())),null);
                        ui.home("Chat");
                    }));
            }
            case "Archive" -> {
                if (w.archived.isEmpty()) ui.text("No archived threads loaded.");
                for (var c:w.archived.values()) ui.option("Restore  /  "+name(c),()->ui.confirm("Restore "+c.title()+"?",
                        ()->w.dispatch(obj("type","thread.unarchive","threadId",c.id()),null)));
            }
            default -> projectPanel();
        }
    }
    private void agent() {
        var a=agents().get(ui.target);
        if (a==null) { ui.text("Agent no longer available.");return; }
        var c=w.threads.get(str(a,"childThreadId"));
        ui.title(first(a,"title","driver","model"));
        ui.text(turn(a)+str(a,"status")+"   "+pretty(str(a,"origin"))+"  "+first(a,"executedModel","model"));
        if (c!=null) ui.option("Open transcript"+(c.attention().isBlank()?"":"  /  "+c.reason()),()->ui.select(c));
        if (active(str(a,"status")) && !str(a,"runId").isBlank() && !a.has("remoteChild")) {
            String id=ui.target;
            ui.option("Stop this agent",RED,()->ui.confirm("Stop only this agent?",()->{
                var current=w.agents.get(id);
                if (current!=null && active(str(current,"status")) && str(current,"runId").equals(str(a,"runId")))
                    w.command("subagent.stop","runId",str(a,"runId"),"subagentId",id);
            }));
        }
        for (String key:List.of("prompt","progress","result")) {
            if (!str(a,key).isEmpty()) { ui.title(pretty(key)); ui.text(str(a,key)); }
        }
        if (a.has("remoteChild")) ui.text("Remote agent. Open its environment in T3 Code.",WARN);
    }

    private void review() {
        String id=ui.target;
        var r=w.requests.get(id); var p=w.prompts.get(id);
        if (r==null || p==null || !w.canRespond(id)) { ui.text("No live response available. Check T3 Code.",WARN); return; }
        ui.title(w.selected().title()+"  /  "+pretty(str(r,"kind")));
        ui.text(first(p,"prompt","title")); ui.text(str(p,"reason"),WARN);
        if ("user_input_request".equals(str(p,"type"))) { questions(id,p); return; }
        if (!"approval_request".equals(str(p,"type")) || first(p,"prompt","title").isBlank()
                || !"live".equals(str(child(r,"responseCapability"),"type"))) {
            ui.text("Review this request in T3 Code.",WARN);return;
        }
        if (p.has("pushHooks")) ui.code(child(p,"pushHooks").toString());
        if (yes(child(r,"responseCapability"),"supportsFeedback"))
            ui.option("Feedback  /  "+feedback.getOrDefault(id,"Add"),()->ui.query("Feedback",feedback.getOrDefault(id,""),"Save",s->feedback.put(id,s)));
        var choices=objects(p,"options");
        if (!p.has("options")) choices=List.of(obj("decision","decline","label","Decline"),obj("decision","accept","label","Approve once"));
        for (var o:choices) {
            String decision=str(o,"decision");
            if (!Set.of("accept","acceptForSession","acceptAlways","decline","cancel").contains(decision)) continue;
            String label=first(o,"label","decision");
            ui.text(str(o,"warning"),WARN);
            ui.option(label,decision.startsWith("accept")?WARN:BLUE,()->ui.confirm(label+"  /  "+decision+"\n"
                    +first(p,"prompt","title")+"\n"+str(o,"warning"),()->{
                if (w.prompts.get(id)!=p) return;
                var data=obj("decision",decision);
                if (feedback.containsKey(id)) data.addProperty("feedback",feedback.get(id));
                w.respond(id,data);
            }));
        }
    }
    private void questions(String id,JsonObject prompt) {
        JsonObject answer=answers.computeIfAbsent(id,k->obj()),files=obj();
        boolean valid=!objects(prompt,"questions").isEmpty();
        for (var q:objects(prompt,"questions")) {
            String qid=str(q,"id"),key="question:"+id+":"+qid;
            boolean multi=yes(q,"multiSelect");
            if (!answer.has(qid) && !str(q,"initialAnswer").isBlank()) answer.addProperty(qid,str(q,"initialAnswer"));
            if (multi && !answer.has(qid)) answer.add(qid,new JsonArray());
            ui.title(str(q,"header"));ui.text(str(q,"question"));
            for (var opt:objects(q,"options")) {
                String value=first(opt,"value","label");
                boolean checked=multi?rows(answer,qid).contains(new JsonPrimitive(value)):str(answer,qid).equals(value);
                ui.option((checked?"[x] ":"[ ] ")+str(opt,"label"),checked?MINT:BLUE,()->{
                    if (multi) {
                        var a=rows(answer,qid);
                        if (checked) a.remove(new JsonPrimitive(value)); else a.add(value);
                    } else answer.addProperty(qid,value);
                    ui.invalidate();
                });
                ui.text(str(opt,"description"),MUTED);ui.text(str(opt,"preview"),MUTED);
            }
            if (!"false".equals(str(q,"allowCustomAnswer")) || rows(q,"options").isEmpty())
                ui.option("Write answer",()->ui.query(str(q,"question"),str(answer,qid),"Save",s->{
                    if (multi) rows(answer,qid).add(s); else answer.addProperty(qid,s);
                }));
            if (answer.has(qid)) ui.text("Answer  /  "+answer.get(qid),MINT);
            ui.option("Attach files ("+w.files(key).size()+")",()->files(key));
            if (!w.files(key).isEmpty()) files.add(qid,w.files(key));
            int count=multi?rows(answer,qid).size():str(answer,qid).isBlank()?0:1;
            int min=Math.max(number(q,"minSelections"),("false".equals(str(q,"required")) || (multi && !yes(q,"required")))?0:1);
            if (count<min && (multi || w.files(key).isEmpty())) {valid=false;ui.text("Minimum selections required  /  "+min,WARN);}
        }
        if (valid && w.uploads==0) ui.option("Submit answers",MINT,()->ui.confirm("Send these answers and attached files to T3 Code?\n"+answer,()->{
            if (w.prompts.get(id)==prompt) w.respond(id,obj("answers",answer,"attachmentsByQuestionId",files));
        }));
    }
    private void history() {
        if (!w.cursor.isBlank()) ui.option(w.loadingHistory?"Loading history...":"Load earlier messages and activity",w::history);
    }
    private void detail(JsonObject i) {
        String item=str(i,"id");
        full=null;output="";
        ui.go("Step",item);
        if (yes(i,"outputOmitted") || yes(i,"filesOmitted") || yes(i,"textOmitted"))
            ui.fetch("orchestration.getTurnItem",obj("threadId",first(i,"threadId").isEmpty()?w.thread:str(i,"threadId"),"itemId",item),
                    r->full=child(r,"item"));
        if ("command_execution".equals(str(i,"type")) && active(str(i,"status"))) {
            w.stream("orchestration.subscribeCommandOutput",obj("threadId",w.thread,"itemId",item),r->{
                output=tail(("append".equals(str(r,"kind"))?output:"")+str(r,"text"));
                ui.invalidate();
            });
        }
    }
    private void step() {
        var current=w.items.get(ui.target);
        if (current==null) return;
        var i=full!=null && full.has("type")?full:current;
        ui.title(turn(i)+first(i,"title","type"));
        ui.text(str(current,"status")+"  "+first(i,"toolName","fileName","driver"));
        for (String key:List.of("input","pattern","patterns","reason","message","failure","summary","markdown",
                "beforeTokenCount","afterTokenCount","fromProviderInstanceIds","toProviderInstanceId","strategy",
                "diffStr","oldStr","newStr","changes","files","results","output","exitCode")) {
            if (!i.has(key) || i.get(key).isJsonNull() || ("output".equals(key) && !output.isEmpty())) continue;
            String value=i.get(key).isJsonPrimitive()?str(i,key):i.get(key).toString();
            if (value.isBlank()) continue;
            ui.option(key+"   /   Copy",MUTED,()->ui.copy(value)); ui.code(tail(value));
        }
        if (!output.isEmpty()) output(output);
        if ("subagent".equals(str(i,"type"))) ui.option("Agent details",()->ui.go("Agent",str(i,"subagentId")));
        if (i.has("planId")) ui.option("View plan",()->ui.go("Plan"));
        if (i.has("requestId") && w.requests.containsKey(str(i,"requestId"))) ui.option("Review request",()->ui.go("Requests"));
    }
    private void changes() {
        if (w.checks.isEmpty()) ui.text("No checkpoints available.",MUTED);
        int last=w.checks.values().stream().mapToInt(c->number(c,"appRunOrdinal")).max().orElse(0);
        if (last>0) {
            ui.option("Latest turn diff",()->diff(last,false));
            ui.option("Full thread diff",()->diff(last,true));
        }
        for (var c:w.checks.reversed().values()) {
            ui.option((number(c,"appRunOrdinal")>0?"Turn "+str(c,"appRunOrdinal"):"Checkpoint "+str(c,"ordinalWithinScope"))+"  /  "+str(c,"status")+"  /  "+rows(c,"files").size()+" files",
                    ()->ui.go("Checkpoint",str(c,"id")));
        }
        for (var i:w.items.reversed().values()) if ("file_change".equals(str(i,"type")))
            ui.option(turn(i)+first(i,"fileName","title"),()->detail(i));
    }
    private void diff(int n,boolean all) {
        var data=obj("threadId",w.thread,"toTurnCount",n);
        if (!all) data.addProperty("fromTurnCount",Math.max(0,n-1));
        show("Loading diff...");
        ui.fetch("orchestration."+(all?"getFullThreadDiff":"getTurnDiff"),data,r->{
            output=str(r,"diff");
            if (output.isBlank()) for (var repo:objects(r,"repositories")) output+=str(repo,"name")+"\n"+str(repo,"diff")+"\n";
            if (output.isBlank()) output="No changes in this range.";
        },()->output="T3 could not resolve the Git checkpoints for this range. Try the latest turn diff or inspect the file list in Changes.");
    }
    private void checkpoint() {
        var c=w.checks.get(ui.target);
        if (c==null) return;
        int n=number(c,"appRunOrdinal");
        if (n>0) ui.option("View diff for turn "+n,()->diff(n,false));
        for (var f:objects(c,"files")) ui.text(str(f,"path")+"  +"+str(f,"additions")+"  -"+str(f,"deletions"));
        if (n>0 && "ready".equals(str(c,"status")) && !w.readOnly() && !w.busy()) for (boolean restore:List.of(false,true)) {
            String label=restore?"Roll back conversation and files":"Roll back conversation only";
            ui.option(label,RED,()->ui.confirm(label+" to turn "+n+"? Later work may be lost."+
                    (restore?" Local file changes may be overwritten.":""),()->{
                if (!w.busy() && w.checks.get(str(c,"id"))==c)
                    w.command("checkpoint.rollback","checkpointId",str(c,"id"),"scopeId",str(c,"scopeId"),"restoreFiles",restore);
            }));
        }
    }
    private void model() {
        var m=w.models.get(ui.target);
        if (m==null) return;
        ui.title(m.provider()+"  /  "+str(options,"model"));
        for (var d:objects(m.capabilities(),"optionDescriptors")) {
            if (!"select".equals(str(d,"type"))) continue;
            String id=str(d,"id");
            String active=objects(options,"options").stream().filter(o->id.equals(str(o,"id")))
                    .map(o->str(o,"value")).findFirst().orElse(str(d,"currentValue"));
            ui.text(first(d,"label","id"));
            for (var o:objects(d,"options")) {
                String value=str(o,"id");
                boolean chosen=active.isBlank()?yes(o,"isDefault"):active.equals(value);
                ui.option((chosen?"[x] ":"[ ] ")+first(o,"label","id"),chosen?MINT:BLUE,()->{
                    var a=new JsonArray();
                    for (var prev:objects(options,"options")) if (!id.equals(str(prev,"id"))) a.add(prev);
                    a.add(obj("id",id,"value",value)); options.add("options",a); ui.invalidate();
                });
            }
        }
        ui.option("Use for next message",MINT,()->{w.model=options;w.modelOverride=true;ui.home("Chat");});
        if (!w.thread.isEmpty() && !w.busy()) ui.option("Set thread default",()->ui.confirm("Change the thread model to "+ui.target+"?",()->{
            String cmd=str(w.selected().model(),"instanceId").equals(str(options,"instanceId"))?"thread.model-selection.set":"provider.switch";
            w.modelOverride=false; w.command(cmd,"modelSelection",options); ui.home("Chat");
        }));
    }
    private void queue() {
        var list=w.runs.values().stream().filter(r->"queued".equals(str(r,"status")))
                .sorted(Comparator.comparingInt(r->number(r,"queuePosition"))).toList();
        if (list.isEmpty()) ui.text("The queue is empty.");
        if (list.stream().anyMatch(r->yes(r,"queueHeld"))) ui.option("Resume queue",()->w.command("queue.resume"));
        for (int i=0;i<list.size();i++) {
            var r=list.get(i); String id=str(r,"id");
            var m=w.messages.get(str(r,"userMessageId"));
            ui.title("Queued "+(i+1));ui.text(m==null?"Message":m.text());
            if (m!=null) ui.option("Edit",()->ui.query("Edit queued message",m.text(),"Update",
                    s->w.command("queued-run.edit","runId",id,"text",s)));
            if (i>0) {
                String before=str(list.get(i-1),"id");
                ui.option("Move up",()->w.command("queued-run.reorder","runId",id,"beforeRunId",before));
            }
            if (i+1<list.size()) ui.option("Move to end",()->w.command("queued-run.reorder","runId",id,"beforeRunId",JsonNull.INSTANCE));
            if (!w.selected().run().isEmpty()) {
                String run=w.selected().run();
                ui.option("Steer active run",()->ui.confirm("Send this to the running agent now?",
                        ()->w.command("queued-message.promote-to-steer","queuedRunId",id,"targetRunId",run)));
            } else ui.option("Start now",()->w.command("queued-run.start","runId",id));
            ui.option("Cancel queued message",RED,()->ui.confirm("Remove this message from the queue?",()->w.command("queued-run.cancel","runId",id)));
        }
    }
    private void interaction() {
        String next="plan".equals(w.interaction())?"default":"plan";
        if (w.thread.isEmpty()) w.newInteraction=next;
        else w.command("thread.interaction-mode.set","interactionMode",next);
        ui.invalidate();
    }
    private void fork(boolean merge) {
        String source=w.thread,target=merge?w.selected().parent():Workspace.uuid();
        ui.confirm(merge?"Merge this conversation back into its parent?":"Fork from the latest stable turn?",()->{
            if (!w.busy()) w.dispatch(obj("type",merge?"thread.merge_back":"thread.fork","sourceThreadId",source,
                    "targetThreadId",target,"sourcePoint",obj("type","latest_stable"),"createdBy","user","creationSource","web"),
                    ()->{if(w.threads.containsKey(target))ui.select(w.threads.get(target));});
        });
    }
    private void organize() {
        var c=w.threads.get(ui.target);
        if (c==null || c.agent()) { ui.text("Thread no longer available.");return; }
        ui.title(name(c));
        ui.text(w.index.section(c).label+"  /  "+pretty(c.status()),MUTED);
        if (w.index.asleep(c)) {
            long until=c.placement().until();
            ui.text(until>=ThreadPlacement.INDEFINITE?"Snoozed indefinitely":"Wake at "+when(until),BLUE);
            ui.option("Unsnooze",MINT,()->apply(c,"thread.unsnooze",0));
        } else if (c.placement().settled()) {
            ui.option("Reopen",MINT,()->apply(c,"thread.unsettle",0));
        }
        if (w.canSnooze(c)) ui.option(w.index.asleep(c)?"Change wake time":"Snooze",()->ui.go("Snooze",c.id()));
        if (!c.placement().settled()) {
            if (!c.busy() && !w.index.childRequests.contains(c.id()) && !Set.of("Approval","Question").contains(c.reason()))
                ui.option("Settle",()->ui.confirm("Move "+c.title()+" to Settled? This clears any pin or snooze.",()->apply(c,"thread.settle",0)));
            else ui.text("Finish the current run or request before settling.",MUTED);
        }
        if (!w.thread.equals(c.id())) ui.option("Open conversation",()->ui.reveal(c));
    }
    private static String when(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("EEE, MMM d  HH:mm",Locale.ENGLISH));
    }
    private void snooze() {
        var c=w.threads.get(ui.target);
        if (c==null || !w.canSnooze(c)) { ui.text("Snooze is unavailable.");return; }
        ui.title(name(c));
        var now=ZonedDateTime.now();
        ui.text("Wake automatically in local time",MUTED);
        preset(c,"30 minutes",now.plusMinutes(30));
        preset(c,"1 hour",now.plusHours(1));
        preset(c,"Tomorrow",now.plusDays(1).with(LocalTime.of(9,0)));
        preset(c,"3 days",now.plusDays(3));
        ui.option("Indefinitely",()->apply(c,"thread.snooze",ThreadPlacement.INDEFINITE));
        ui.text("New approval requests can wake this thread early.",MUTED);
    }
    private void preset(Workspace.Chat c,String label,ZonedDateTime time) {
        long ms=time.toInstant().toEpochMilli();
        ui.option(label+"  /  "+when(ms),()->apply(c,"thread.snooze",ms));
    }
    private void apply(Workspace.Chat c,String type,long until) {
        w.organize(c,type,until);
        if (w.locked()) {
            if (ui.page.equals("Snooze")) ui.previous();
            ui.previous();
        }
    }
    private void more() {
        var c=w.selected();
        ui.option("Settings  /  Theme",MINT,ui::settings);
        ui.option("Servers  /  F7",ui::servers);
        if(w.remote()) ui.option("Return to this Mac",ui::localServer);
        else {
            ui.option("Pull requests",()->ui.openDashboard(ui.pulls));
            ui.option("Usage  /  Cost, Tokens, Limits",()->ui.openDashboard(ui.usagePanel));
        }
        if (c!=null && !c.agent()) ui.option("Organize thread",()->ui.go("Organize",c.id()));
        history();
        if (!w.requests.isEmpty()) ui.option("Requests  /  "+w.requests.size(),WARN,()->ui.go("Requests"));
        if (!w.readOnly()) {
            if (c!=null) ui.option("Message queue",()->ui.go("Queue"));
            ui.option("Models and reasoning",()->ui.go("Models"));
            ui.option("Permissions  /  "+pretty(w.mode()),()->ui.go("Permissions"));
            ui.option("Toggle plan mode  /  "+pretty(w.interaction()),this::interaction);
        }
        ui.option("Files and attachments",()->files(w.key()));
        if(!w.remote()) ui.option("Project tools",()->ui.go("Project"));
        ui.option("Archived threads",()->{ui.go("Archive");w.archives();});
        if (c==null) {
            ui.option(w.baseRef.isEmpty()?"New worktree":"Worktree from "+w.baseRef,()->ui.query(
                    "Base Git ref for a separate worktree when you send the first message",w.baseRef,"Use ref",s->w.baseRef=s.strip()));
            if (!w.baseRef.isEmpty()) ui.option("Use project directory",()->{w.baseRef="";ui.invalidate();});
        } else {
            if (!c.parent().isEmpty()) ui.option("Open parent",()->ui.select(w.threads.get(c.parent())));
            if (!w.readOnly()) {
                ui.option(c.pinned()?"Unpin":"Pin",()->w.command(c.pinned()?"thread.unpin":"thread.pin"));
                ui.option("Rename",()->ui.query("Thread title",c.title(),"Rename",s->w.command("thread.metadata.update","title",s.strip())));
                if (!w.busy()) {
                    ui.option("Move to project",()->ui.go("Move"));
                    if (w.runs.values().stream().anyMatch(r->"completed".equals(str(r,"status")))) ui.option("Fork",()->fork(false));
                    if (!c.parent().isEmpty() && !c.agent()) ui.option("Merge back",()->fork(true));
                    ui.option("Archive thread",WARN,()->ui.confirm("Archive "+c.title()+"?",()->{w.command("thread.archive");ui.home("Chat");}));
                    var m=w.models.get(modelKey(w.model));
                    if (m!=null && m.compact()) ui.option("Request compaction",()->ui.confirm("Send /compact to this provider?",()->{
                        if (w.files(w.key()).isEmpty() && w.drafts.getOrDefault(w.key(),"").isEmpty()) w.send("/compact");
                        else w.error="Clear the draft and files first.";
                    }));
                }
            }
        }
        ui.title(usage());
        for (var p:w.providers.values()) {
            var u=child(p,"contextUsage");
            if (u.has("usedTokens")) ui.text(str(p,"driver")+"  "+str(u,"usedTokens")+" / "+str(u,"maxTokens")+" tokens");
        }
        for (var h:w.handoffs.values()) ui.option("Handoff  /  "+first(h,"strategy","status"),()->show(first(h,"summaryText","summary","strategy")));
        ui.option("Reconnect to T3 Code",()->{if (!w.locked()) {ui.home("Chat");T3Session.connect();}});
    }
    private void show(String s) { output=s;ui.go("Output"); }
}
