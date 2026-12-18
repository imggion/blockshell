package dev.t3craft.client;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.T3Connection.*;

/** Read-only T3 pull requests. A selection replaces the list inside the same window. */
final class PullRequests extends Dashboard {
    private static final String[] STATES={"Open","Merged","Closed","All"};
    private static final String[] FILTERS={"Everyone","Authored","Reviewing"};
    private static final String[] SORTS={"Updated","Oldest","Number"};
    private static final String[] TABS={"Summary","Timeline","Code"};
    private final Map<String,JsonObject> entries=new LinkedHashMap<>(),stats=new HashMap<>();
    private JsonObject viewers,more;
    JsonObject selected,detail,activity,diff;
    EditBox search;
    private JsonObject firstResult;
    private int state,filter,sort,tab,listGeneration,selectionGeneration,listOffset;
    private boolean loading,partial,timelineError,detailError,diffError,diffLoading,moreError,statsError;
    private String error="",copyLabel="Copy URL";
    private record Page(String cursor,int start) {}
    private final Deque<Page> history=new ArrayDeque<>();
    private int patchStart;
    private String cursor="";
    PullRequests(TerminalScreen ui) {super(ui,"Pull requests");}
    void bind(EditBox box) {
        String q=search==null?"":search.getValue();
        search=box;
        box.setMaxLength(200);box.setBordered(false);box.setTextShadow(false);
        box.setValue(q);
        box.setResponder(s->{firstResult=null;reset();});
    }
    @Override void open() {
        selected=null;selectionGeneration++;search.setValue("");
        super.open();
    }
    @Override boolean back() {
        if(selected==null) return false;
        selected=null;selectionGeneration++;offset=listOffset;invalidate();return true;
    }
    @Override void enter() {
        if(selected==null && firstResult!=null) select(firstResult);
    }
    @Override String caption() {
        return selected==null?"Pull requests  /  Local":str(selected,"repository")+"  #"+str(selected,"number");
    }
    @Override void header(GuiGraphicsExtractor g) {
        int py=y+20;
        if(selected!=null) {
            for(int i=0;i<3;i++) {
                int n=i;
                button(g,TABS[i],x+60*i,py,58,tab==i,()->{tab=n;reset();if(n==2 && diff==null && !diffLoading) fetchDiff("");});
            }
            button(g,copyLabel,x+w-62,py,62,false,()->{ui.copy(str(selected,"url"));copyLabel="Copied";});
            return;
        }
        int width=w-164;
        g.fill(x,py,x+width,py+16,t.panel);
        search.setX(x+4);search.setY(py+4);search.setWidth(width-8);search.setTextColor(t.text);
        if(search.getValue().isBlank()) label(g,"Search PRs or label:bug",x+11,py+4,width-14,t.muted);
        button(g,STATES[state],x+w-161,py,44,state!=0,()->{state=(state+1)%STATES.length;refresh();});
        button(g,FILTERS[filter],x+w-115,py,61,filter!=0,()->{filter=(filter+1)%FILTERS.length;reset();});
        button(g,SORTS[sort],x+w-52,py,52,sort!=0,()->{sort=(sort+1)%SORTS.length;reset();});
    }
    @Override void refresh() {
        if(selected!=null) {select(selected);return;}
        entries.clear();stats.clear();viewers=obj();more=obj();partial=statsError=false;
        firstResult=null;reset();loadList();
    }
    private static JsonObject ref(JsonObject p) {
        return obj("projectId",str(p,"projectId"),"host",str(p,"host"),"repository",str(p,"repository"),"number",number(p,"number"));
    }
    private static String key(JsonObject p) {return ref(p).toString();}
    private void loadList() {
        int generation=++listGeneration;
        loading=true;error="";moreError=false;invalidate();
        var payload=obj("state",STATES[state].toLowerCase(Locale.ROOT),"limit",100);
        if(more.size()>0) payload.add("cursors",more);
        fetch("pullRequests.list",payload,result->{
            if(generation!=listGeneration) return;
            loading=false;viewers=child(result,"viewers");more=child(result,"nextCursors");
            partial|=!objects(result,"errors").isEmpty() || (yes(result,"truncated") && more.size()==0);
            var refs=new JsonArray();
            for(var p:objects(result,"entries")) {
                entries.put(key(p),p);
                refs.add(ref(p));
            }
            if(refs.isEmpty()) return;
            fetch("pullRequests.listStats",obj("refs",refs),s->{
                for(var row:objects(s,"stats")) if(entries.containsKey(key(row))) stats.put(key(row),row);
            },()->statsError=true);
        },()->{
            if(generation!=listGeneration) return;
            loading=false;moreError=!entries.isEmpty();
            error="Could not read PRs. Check source control in T3 Code, then refresh.";
        });
    }
    void select(JsonObject p) {
        if(selected==null) {listOffset=offset;tab=0;}
        selected=p;detail=activity=diff=null;copyLabel="Copy URL";
        detailError=timelineError=diffError=diffLoading=false;
        history.clear();cursor="";patchStart=0;reset();
        int generation=++selectionGeneration;
        fetch("pullRequests.detail",ref(p),v->{if(generation==selectionGeneration) detail=v;},
            ()->{if(generation==selectionGeneration) detailError=true;});
        fetch("pullRequests.activity",ref(p),v->{if(generation==selectionGeneration) activity=v;},
            ()->{if(generation==selectionGeneration) timelineError=true;});
        if(tab==2) fetchDiff("");
    }
    private void fetchDiff(String page) {
        int generation=selectionGeneration;
        var payload=ref(selected);
        if(!page.isBlank()) payload.addProperty("cursor",page);
        var connection=ui.ws.wire;
        diff=null;cursor=page;diffLoading=true;diffError=false;reset();
        ui.ws.async(()->{
            byte[] data=connection.transfer("/api/pull-requests/diff",payload.toString().getBytes(StandardCharsets.UTF_8),
                    "application/json",12<<20);
            return JsonParser.parseString(new String(data,StandardCharsets.UTF_8)).getAsJsonObject();
        },v->{if(generation==selectionGeneration && ui.dashboardVisible(this)) {diffLoading=false;diff=v;invalidate();}},
        ()->{if(generation==selectionGeneration && ui.dashboardVisible(this)) {diffLoading=false;diffError=true;invalidate();}});
    }
    @Override void content() {
        gap(3);
        if(selected==null) list();
        else if(tab==0) summary();
        else if(tab==1) timeline();
        else code();
    }
    int loadedEntries() {return loading?-1:entries.size();}
    int loadedStats() {return stats.size();}
    private boolean mine(JsonObject p) {
        String login=str(child(p,"author"),"login");
        return !login.isBlank() && login.equalsIgnoreCase(str(viewers,str(p,"host")));
    }
    private static String names(JsonObject p,String field) {
        return objects(p,field).stream().map(o->first(o,"login","name")).collect(Collectors.joining(", "));
    }
    private boolean matches(JsonObject p,String q) {
        if(filter==1 && !mine(p) || filter==2 && !yes(p,"viewerReviewRequested")) return false;
        String labels=names(p,"labels").toLowerCase(Locale.ROOT);
        String all=(str(p,"title")+" "+str(p,"repository")+" "+str(p,"projectTitle")+" #"+str(p,"number")+" "+
                str(child(p,"author"),"login")+" "+str(p,"headBranch")+" "+labels).toLowerCase(Locale.ROOT);
        for(String word:q.split("\\s+")) {
            if(word.startsWith("label:")?!labels.contains(word.substring(6)):!all.contains(word)) return false;
        }
        return true;
    }
    private void list() {
        if(!error.isEmpty()) wrap(error,t.warning);
        if(partial) wrap("Some repositories or results are unavailable.",t.warning);
        if(statsError) wrap("Some line counts are unavailable.",t.warning);
        String q=search.getValue().strip().toLowerCase(Locale.ROOT);
        firstResult=null;
        Comparator<JsonObject> order=Comparator.comparing(p->str(p,"updatedAt"));
        if(sort==0) order=order.reversed();
        if(sort==2) order=Comparator.<JsonObject>comparingInt(p->number(p,"number")).reversed();
        var matches=entries.values().stream().filter(p->matches(p,q)).sorted(order).toList();
        for(boolean authored:new boolean[]{true,false}) {
            var group=matches.stream().filter(p->mine(p)==authored).toList();
            if(group.isEmpty()) continue;
            if(firstResult==null) firstResult=group.getFirst();
            line((authored?"Authored":"Others")+"  /  "+group.size(),t.muted);
            for(var p:group) add(28,(g,py)->drawEntry(g,py,p));
            gap(4);
        }
        if(loading) line("Loading pull requests...",t.muted);
        else if(matches.isEmpty() && error.isBlank()) line("No matching pull requests.",t.muted);
        if(!loading && more.size()>0) action(moreError?"Retry page":"Load more",this::loadList);
    }
    private static String age(String time) {
        try {
            long minutes=Math.max(0,Duration.between(Instant.parse(time),Instant.now()).toMinutes());
            return minutes<1?"now":minutes<60?minutes+"m ago":minutes<1440?minutes/60+"h ago":minutes/1440+"d ago";
        } catch(DateTimeException e) {return "";}
    }
    private void drawEntry(GuiGraphicsExtractor g,int py,JsonObject p) {
        String title="#"+str(p,"number")+"  "+str(p,"title");
        String status=yes(p,"isDraft")?"Draft":Panels.pretty(str(p,"state"));
        boolean conflict=str(p,"mergeability").equals("conflicting");
        String checks=str(p,"checksState");
        boolean over=hit(g,x,py,w,27,title+"\n"+status+(conflict?" / Conflicts":"")+(checks.isBlank()?"":" / Checks "+checks),()->select(p));
        if(over) g.fill(x,py,x+w,py+27,t.hover);
        g.fill(x,py+26,x+w,py+27,t.side);
        int color=conflict || checks.equals("failing")?t.danger:yes(p,"isDraft")?t.muted:
                switch(str(p,"state")){case "merged"->t.blue;case "closed"->t.warning;default->t.accent;};
        new TerminalArt(g).glyph(9,x+2,py+6,color);
        int edge=x+w-4;
        var s=stats.get(key(p));
        if(s!=null) {
            String minus="-"+str(s,"deletions"),plus="+"+str(s,"additions");
            right(g,minus,edge,py+3,t.danger);edge-=font.width(minus)+4;
            right(g,plus,edge,py+3,t.accent);edge-=font.width(plus)+6;
        }
        label(g,(conflict?"! ":"")+title,x+19,py+3,edge-x-20,t.text);
        String age=age(str(p,"updatedAt"));
        right(g,age,x+w-4,py+15,t.muted);
        String author=first(child(p,"author"),"login","name");
        String sub=(state==3 || yes(p,"isDraft")?status+"  /  ":"")+author+"  /  "+str(p,"repository");
        label(g,sub,x+19,py+15,w-29-font.width(age),over?t.text:t.muted);
    }
    private void summary() {
        var p=detail==null?selected:detail;
        wrap(str(p,"title"),t.text);
        String status=yes(p,"isDraft")?"Draft":Panels.pretty(str(p,"state"));
        line(status+"  /  "+first(child(p,"author"),"login","name")+"  /  "+age(str(p,"updatedAt")),t.accent);
        wrap(str(p,"baseBranch")+"  <-  "+str(p,"headBranch"),t.blue);
        if("conflicting".equals(str(p,"mergeability"))) line("Merge conflicts",t.danger);
        if(detail==null) {line(detailError?"Details unavailable. Try Refresh.":"Loading details...",t.warning);return;}
        line(quantity(number(p,"changedFiles"),"file")+"    +"+str(p,"additions")+"   -"+str(p,"deletions")+
                (activity==null?"":"    "+quantity(number(activity,"commentCount"),"comment")),t.muted);
        for(String field:List.of("reviewers","labels")) if(!objects(p,field).isEmpty()) wrap(Panels.pretty(field)+"  /  "+names(p,field),t.muted);
        gap(5);
        var checks=objects(p,"checks");
        line(checks.isEmpty()?"No checks reported":"Checks  /  "+checks.size(),t.muted);
        for(var c:checks) {
            var name=str(c,"status");
            int color=yes(c,"placeholder")?t.muted:switch(name){case "success"->t.accent;case "failure","cancelled"->t.danger;default->t.warning;};
            wrap((yes(c,"placeholder")?"Unknown":Panels.pretty(name))+"  /  "+str(c,"name"),color);
        }
        gap(6);
        if(str(p,"body").isBlank()) line("No description.",t.muted);
        else markdown(str(p,"body"));
    }
    private void timeline() {
        if(activity==null) {line(timelineError?"Activity unavailable. Try Refresh.":"Loading timeline...",t.muted);return;}
        var events=new ArrayList<>(objects(activity,"commits"));
        var seen=new HashSet<String>();
        for(var c:objects(activity,"comments")) if(seen.add(str(c,"id"))) events.add(c);
        for(var thread:objects(activity,"reviewThreads")) for(var c:objects(thread,"comments")) if(seen.add(str(c,"id"))) events.add(c);
        events.sort(Comparator.<JsonObject,String>comparing(e->first(e,"committedDate","createdAt")).reversed());
        if(yes(activity,"commentsTruncated") || yes(activity,"reviewThreadsTruncated")) line("Some activity was omitted by T3.",t.warning);
        if(events.isEmpty()) line("No activity.",t.muted);
        for(var c:events) {
            String date=age(first(c,"createdAt","committedDate"));
            if(c.has("oid")) {
                line("Commit  /  "+names(c,"authors")+"  /  "+date,t.blue);
                wrap(str(c,"messageHeadline"),t.text);
            } else {
                line(first(child(c,"author"),"login","name")+"  /  "+date+"  "+str(c,"reviewState"),t.accent);
                if(!str(c,"path").isBlank()) wrap(str(c,"path"),t.muted);
                markdown(str(c,"body"));
            }
            gap(6);
        }
    }
    private void code() {
        if(!history.isEmpty()) action("Previous page",()->{
            var page=history.pop();
            patchStart=page.start();
            if(!cursor.equals(page.cursor()) || diff==null) fetchDiff(page.cursor());
            else reset();
        });
        if(diff==null) {
            if(diffError) action("Diff unavailable. Retry",()->fetchDiff(cursor));
            else line("Loading diff...",t.muted);
            return;
        }
        String patch=str(diff,"patch");
        if(patch.isBlank()) line("No text changes.",t.muted);
        if(yes(diff,"truncated")) line("Some changes were omitted by T3.",t.warning);
        for(var f:objects(diff,"omittedFileStats")) wrap("Omitted  /  "+str(f,"path"),t.warning);
        // Lay out only a bounded slice even when one server page contains a very large patch.
        int start=patchStart,lines=0;
        while(start<patch.length() && start-patchStart<24000 && lines++<400) {
            int stop=patch.indexOf('\n',start);
            if(stop<0) stop=patch.length();
            int cut=Math.min(stop,start+1500);
            if(cut<stop && Character.isHighSurrogate(patch.charAt(cut-1))) cut--;
            String text=patch.substring(start,cut).replace("\t","    ");
            start=cut<stop?cut:stop+1;
            if(text.startsWith("diff --git")) gap(5);
            int color=text.startsWith("+")?t.accent:text.startsWith("-")?t.danger:
                    text.startsWith("@@") || text.startsWith("diff ")?t.blue:t.text;
            if(text.isEmpty()) gap(11);
            else for(var seq:font.split(Component.literal(text).setStyle(Markdown.FIXED.withColor(color)),w-8))
                add(11,(g,py)->g.text(font,seq,x+3,py+1,color,false));
        }
        int nextOffset=start;
        String next=str(diff,"nextCursor");
        if(start<patch.length() || !next.isBlank()) action("Next page",()->{
            history.push(new Page(cursor,patchStart));
            if(nextOffset<patch.length()) {patchStart=nextOffset;reset();}
            else {patchStart=0;fetchDiff(next);}
        });
    }
}
