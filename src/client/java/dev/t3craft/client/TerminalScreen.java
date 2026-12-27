package dev.t3craft.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import dev.t3craft.T3Craft;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.*;
import net.minecraft.util.FormattedCharSequence;
import static dev.t3craft.client.Markdown.*;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.Conversation.*;
import dev.t3craft.client.ThreadPlacement.Section;

final class TerminalScreen extends Screen {
    static final int PANEL=0xff171c24, SIDE=0xff202731, HOVER=0xff354252, ACTIVE=0xff2a423e,
            WARN=0xffffc76d, RED=0xfff4928f;
    private static final int BAR=25, LINE=13;
    private int top,base;
    private record Hit(int x,int y,int w,int h,Runnable action) {
        boolean contains(double a, double b) { return x<=a && a<x+w && y<=b && b<y+h; }
    }
    private record Cached(String text,boolean streaming,String root,JsonArray files,List<Markdown.Row> rows) {}
    private ChatImage enlarged;
    private int zoom=1;
    record Entry(FormattedCharSequence text,int color,Runnable click) {}
    private record Place(String page,String target,int offset) {}
    private final BlockPos block; // Null when opened with /t3code.
    final Workspace ws;
    final NativeMedia media;
    final Panels panels;
    final PullRequests pulls;
    final UsagePanel usagePanel;
    private Dashboard dashboard;

    void servers() {
        openDashboard(new ServerBrowser(this,""));
    }
    void localServer() { switchServer("","Local","",""); }
    void openRemote(ConnectCatalog.Server host,Workspace.Project project,String thread) {
        if(ws.connected.server(project)!=host || !host.projects().contains(project)) return;
        String id=project.id().substring(host.id().length()+1);
        if(!ConnectCatalog.uuid(id) || !thread.isEmpty() && host.threads(project).stream().noneMatch(t->thread.equals(t.id()))) return;
        switchServer(host.id(),host.name(),id,thread);
    }
    void switchServer(String id,String name,String project,String thread) {
        if(minecraft.gui.screen()!=this || ws.locked() || ws.uploads>0 || page.equals("Edit")) return;
        if(id.equals(ws.serverId)) {
            if(project.isBlank()) home("Chat");
            else if(ws.projects.containsKey(project) && (thread.isEmpty() || ws.threads.containsKey(thread)
                    && ws.threads.get(thread).project().equals(project))) select(project,thread);
            else notice("This thread has moved. Refresh the list.");
            return;
        }
        if(T3Session.switchTo(ws,id,name,project,thread)) minecraft.gui.setScreen(new TerminalScreen(block));
    }
    void openDashboard(Dashboard view) {
        if ((view.requiresConnection() && !ws.online) || ws.locked() || page.equals("Edit")) return;
        go(view.title);
        dashboard=view;
        view.open();
        sync();
    }
    void closeDashboard() { dashboard=null;previous(); }
    boolean dashboardVisible(Dashboard view) { return dashboard==view; }
    Font guiFont() { return font; }
    boolean region(GuiGraphicsExtractor g,int x,int y,int w,int h,String hint,Runnable action) {
        return hover(g,new Hit(x,y,w,h,action),hint);
    }
    private final List<Hit> hits = new ArrayList<>();
    private final List<Markdown.Row> lines = new ArrayList<>();
    private final Map<String,Cached> cache = new HashMap<>();
    private final List<Entry> entries=new ArrayList<>();
    private final Deque<Place> back=new ArrayDeque<>();
    private MultiLineEditBox input;
    private int divider,left,right,bottom,scroll,maxScroll,sideScroll,sideMax,offset,limit;
    private boolean sidebar=true,follow=true,setting,editing,projectsView;
    private final EnumMap<Section,Shelf> shelves=new EnumMap<>(Section.class);
    private final Set<String> openParents=new HashSet<>();
    private String tracked="";
    private Section trackedSection;
    private final Map<Hit,Workspace.Chat> menuRows=new LinkedHashMap<>();
    private long revision=-1,built=-1,edits,toastUntil,viewId,frameEpoch;
    private String toast="",visible="",question="",accept="";
    private Consumer<String> callback;
    String page="Chat",target="";
    private static final TerminalTheme[] THEMES=TerminalTheme.values();
    private static final String[] TABS={"Chat","Agents","Activity","Plan","Changes","More"};
    private static final int[] ICON_TINT={0xff8ef3b0,0xff82c6fc,0xffffd678,0xfffafafa,0xffe6a3ff,0xffa4dbea};
    TerminalTheme theme=TerminalTheme.load();
    private int choice;
    private String saveError="";
    private boolean classic() { return theme==TerminalTheme.CLASSIC; }
    private boolean tabsAbove() { return theme.layout==TerminalTheme.Layout.TABS; }
    private boolean keysBelow() { return theme.layout==TerminalTheme.Layout.KEYS; }
    private boolean rail() { return theme.layout==TerminalTheme.Layout.RAIL; }

    void settings() {
        if (page.equals("Edit") || ws.locked()) return;
        choice=theme.ordinal();
        saveError="";
        if (!page.equals("Settings")) go("Settings");
    }
    private void applyTheme(int index) {
        try { THEMES[index].save(); }
        catch (java.io.IOException e) { saveError="Could not save theme. Check config folder.";return; }
        theme=THEMES[index];
        previous();
        if (page.equals("More")) home("Chat");
        rebuildWidgets();
    }
    private void drawSettings(GuiGraphicsExtractor g) {
        var art=new TerminalArt(g);
        int w=Math.min(width-20,364),h=Math.min(210,height-14);
        int x=(width-w)/2,y=(height-h)/2;
        art.frame(x,y,w,h,theme.shell);
        button(g,"< Back",x+10,y+9,43,15,theme.key,theme.ink,this::previous);
        label(g,"Settings  /  Theme",x+61,y+13,w-68,theme.ink);
        int gap=4,cw=(w-24)/2,ch=(h-66)/4;
        for(int i=0;i<THEMES.length;i++) {
            int index=i;
            var t=THEMES[i];
            int l=x+10+(i%2)*(cw+gap),top=y+31+(i/2)*(ch+3);
            var hit=new Hit(l,top,cw,ch,()->applyTheme(index));
            hits.add(hit);
            boolean hover=hit.contains(g.mouseX(),g.mouseY());
            art.key(l,top,cw,ch,t.shell,hover);
            art.emblem(t,l+6,top+(ch-16)/2);
            int mid=top+ch/2;
            label(g,t.label,l+29,mid-4,cw-80,t.ink);
            art.screen(l+cw-41,mid-8,34,16,t.shell,t.panel);
            art.rect(l+cw-35,mid-4,9,2,t.accent);
            art.rect(l+cw-35,mid,16,2,t.text);
            art.rect(l+cw-17,mid+1,4,2,t.blue);
            if(t==theme) {
                art.rect(l+cw-52,mid,2,2,t.ink);
                art.rect(l+cw-50,mid+2,2,2,t.ink);
                for (int k=1;k<6;k++) art.rect(l+cw-50+k,mid+2-k,2,2,t.ink);
            }
            if (choice==i) {
                g.outline(l-1,top-1,cw+2,ch+2,theme.ink);
                g.outline(l+1,top+1,cw-2,ch-2,t.ink);
            }
        }
        label(g,saveError.isEmpty()?"Click to apply  /  Arrow keys + Enter":saveError,x+12,y+h-18,w-20,theme.ink);
    }

    private static final String PICKER="New thread";
    private EditBox search;
    private List<Workspace.Project> filtered=List.of();
    private int projectIndex,projectScroll;
    private long projectsAt=-1;
    private String projectFilter="",serverFilter="";
    private ConnectCatalog shownCatalog;
    private final Set<String> openServers=new HashSet<>();
    List<Workspace.Project> pickerRows() { return filtered; }
    private int pickerWidth() { return Math.min(width-20,470); }
    private int pickerHeight() { return Math.min(height-20,338); }
    private int projectCapacity() { return Math.max(1,(pickerHeight()-76)/27); }

    private void newThread(String preferred) { browse(preferred,""); }
    private void browse(String preferred,String server) {
        if(ws.locked() || !ws.online || ws.uploads>0) { notice("Finish the current operation first.");return; }
        ws.refreshCatalog(false);
        go(PICKER);
        serverFilter=server;
        search.setValue("");
        projectsAt=-1;
        projectScroll=projectIndex=0;
        filterProjects();
        for(int i=0;i<filtered.size();i++) if(filtered.get(i).id().equals(preferred)) projectIndex=i;
        moveProject(0);
        setFocused(search);
    }
    private void filterProjects() {
        String query=search.getValue().strip().toLowerCase(Locale.ROOT);
        if(projectsAt==ws.index.revision && query.equals(projectFilter) && shownCatalog==ws.connected) return;
        shownCatalog=ws.connected;
        String keep=query.equals(projectFilter) && projectIndex<filtered.size()?filtered.get(projectIndex).id():"";
        projectFilter=query;projectsAt=ws.index.revision;
        var choices=new ArrayList<Workspace.Project>();
        if(serverFilter.isEmpty() || serverFilter.equals("local")) choices.addAll(ws.projects.values());
        for(var server:shownCatalog.servers()) if(serverFilter.isEmpty() || serverFilter.equals(server.id()))
            choices.addAll(server.projects());
        var words=query.split("\\s+");
        filtered=choices.stream()
            .filter(p->{
                String label=(hostName(p)+" "+p.title()+" "+p.display()+" "+p.cwd()).toLowerCase(Locale.ROOT);
                for(String word:words) if(!label.contains(word)) return false;
                return true;
            })
            .sorted(Comparator.<Workspace.Project>comparingInt(p->p.id().equals(ws.project)?0:p.scratch()?(shownCatalog.server(p)==null?1:3):2)
                    .thenComparing(Workspace.Project::display,String.CASE_INSENSITIVE_ORDER).thenComparing(this::hostName)).toList();
        projectIndex=0;
        for(int i=0;i<filtered.size();i++) if(filtered.get(i).id().equals(keep)) projectIndex=i;
        moveProject(0);
    }
    private String hostName(Workspace.Project p) {
        var server=ws.connected.server(p);
        return server==null?ws.serverName:server.name();
    }
    private void nextServer() {
        if(ws.remote()) return;
        var ids=new ArrayList<>(List.of("","local"));
        for(var server:ws.connected.servers()) ids.add(server.id());
        serverFilter=ids.get((ids.indexOf(serverFilter)+1)%ids.size());
        projectsAt=-1;projectIndex=projectScroll=0;
        filterProjects();
        moveProject(-filtered.size());
    }
    private void moveProject(int delta) {
        projectIndex=Math.clamp(projectIndex+delta,0,Math.max(0,filtered.size()-1));
        projectScroll=Math.clamp(projectScroll,Math.max(0,projectIndex-projectCapacity()+1),projectIndex);
        projectScroll=Math.min(projectScroll,Math.max(0,filtered.size()-projectCapacity()));
    }
    private void pickProject(Workspace.Project p) {
        if(!page.equals(PICKER) || !ws.online) return;
        var server=ws.connected.server(p);
        if(server!=null && server.projects().contains(p)) openDashboard(new RemoteProject(this,p));
        else if(ws.projects.get(p.id())==p) select(p.id(),"");
    }
    private boolean projectKey(KeyEvent event) {
        filterProjects();
        int key=event.key();
        boolean command=event.hasControlDownWithQuirk() || event.hasControlDown();
        if(key==InputConstants.KEY_TAB) nextServer();
        else if(key==InputConstants.KEY_UP || key==InputConstants.KEY_DOWN) moveProject(key==InputConstants.KEY_UP?-1:1);
        else if(key==InputConstants.KEY_PAGEUP || key==InputConstants.KEY_PAGEDOWN)
            moveProject((key==InputConstants.KEY_PAGEUP?-1:1)*projectCapacity());
        else if(key==InputConstants.KEY_RETURN || key==InputConstants.KEY_NUMPADENTER) {
            if(!event.repeat() && !filtered.isEmpty()) pickProject(filtered.get(projectIndex));
        } else if(command && key>=InputConstants.KEY_1 && key<=InputConstants.KEY_9) {
            int i=key-InputConstants.KEY_1;
            if(i<filtered.size() && !event.repeat()) pickProject(filtered.get(i));
        } else if(key==InputConstants.KEY_BACKSPACE && search.getValue().isEmpty()) previous();
        else search.keyPressed(event);
        return true;
    }
    private void drawPicker(GuiGraphicsExtractor g) {
        filterProjects();
        var art=new TerminalArt(g);
        int w=pickerWidth(),h=pickerHeight(),x=(width-w)/2,y=(height-h)/2;
        if(!classic()) art.frame(x,y,w,h,theme.shell);
        else g.fill(x,y,x+w,y+h,theme.side);
        art.screen(x+6,y+6,w-12,h-12,theme.shell,theme.panel);
        button(g,"<",x+12,y+12,17,16,theme.key,theme.ink,this::previous);
        g.fill(x+34,y+12,x+w-12,y+28,theme.side);
        if(search.getValue().isBlank()) label(g,"Search projects or servers...",x+46,y+16,w-69,theme.muted);
        int filterW=Math.min(145,w-160);
        String filter=serverFilter.isEmpty()?"All servers":serverFilter.equals("local")?"Local":"Unavailable";
        for(var server:ws.connected.servers()) if(serverFilter.equals(server.id())) filter=server.name();
        label(g,"Projects  /  "+filtered.size(),x+14,y+35,w-filterW-84,theme.accent);
        if(ws.remote()) label(g,ws.serverName,x+w-filterW-65,y+34,filterW,theme.ink);
        else button(g,filter+"  >",x+w-filterW-65,y+30,filterW,15,theme.key,theme.ink,this::nextServer);
        if(ws.remote()) button(g,"Servers",x+w-62,y+30,50,15,theme.key,theme.ink,()->{previous();servers();});
        else button(g,"Refresh",x+w-62,y+30,50,15,theme.key,theme.ink,()->ws.refreshCatalog(true));
        int cap=projectCapacity(),start=y+48;
        if(filtered.isEmpty()) label(g,"No matching projects",x+16,start+9,w-32,theme.muted);
        for(int i=projectScroll;i<Math.min(filtered.size(),projectScroll+cap);i++) {
            var p=filtered.get(i);
            int py=start+(i-projectScroll)*27;
            boolean selected=i==projectIndex;
            var hit=new Hit(x+11,py,w-22,26,()->pickProject(p));
            var server=ws.connected.server(p);
            boolean over=hover(g,hit,server!=null?server.name()+"  /  Desktop snapshot\n"+p.cwd():font.width(p.cwd())>w-119?p.cwd():"");
            if(selected || over) g.fill(hit.x,py,x+w-11,py+26,selected?theme.selected:theme.hover);
            if(selected) g.fill(hit.x,py,hit.x+2,py+26,theme.accent);
            ProjectBadge.draw(g,font,media,p,x+17,py+5,16,theme.light);
            label(g,p.display(),x+40,py+3,w-116,theme.text);
            String prefix=(ws.project.equals(p.id())?"Current  /  ":"")+hostName(p);
            int indent=server==null?0:15;
            if(server!=null) art.server(x+40,py+14,theme.muted,theme.blue);
            String path=p.cwd();
            String home=System.getProperty("user.home","");
            if(!ws.remote() && server==null && !home.isBlank() && path.startsWith(home+"/")) path="~"+path.substring(home.length());
            int space=w-font.width(prefix)-74-indent;
            if(font.width(path)>space) path="..."+font.plainSubstrByWidth(path,Math.max(5,space-13),true);
            label(g,prefix,x+40+indent,py+15,w-56-indent,server==null?theme.muted:theme.blue);
            int startPath=x+40+indent+font.width(prefix);
            if(!p.scratch()) label(g,"  /  "+path,startPath,py+15,x+w-startPath-15,theme.muted);
            if(i<9) label(g,(System.getProperty("os.name","").startsWith("Mac")?"Cmd ":"Ctrl ")+(i+1),x+w-55,py+3,41,theme.muted);
        }
        scrollbar(g,x+w-11,start,cap*27,projectScroll,cap,Math.max(0,filtered.size()-cap));
        boolean remote=!filtered.isEmpty() && ws.connected.server(filtered.get(projectIndex))!=null;
        String note=remote?"Enter  View project":"Enter  New thread";
        if(!ws.catalogStatus.isBlank()) note=ws.catalogStatus;
        label(g,ws.online?(ws.remote()?"": "Tab  Server    ")+note+"    Esc  Back":"Disconnected. Press Esc to return.",x+15,y+h-21,w-26,theme.muted);
        super.extractRenderState(g);
    }

    TerminalScreen() { this(null); }
    TerminalScreen(BlockPos block) { this(block,T3Session.current()); }
    TerminalScreen(BlockPos block, Workspace workspace) {
        super(Component.literal("Terminal"));
        this.block=block;
        ws=workspace;
        media=new NativeMedia(ws);
        panels=new Panels(this);
        pulls=new PullRequests(this);
        usagePanel=new UsagePanel(this);
        for (Section section:Section.values()) shelves.put(section,new Shelf(section));
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void extractBackground(GuiGraphicsExtractor g) { g.fill(0,0,width,height,0x9905090e); }
    @Override protected void init() {
        ws.open(true);
        int inset=classic()?0:6;
        divider=sidebar?Math.clamp(width/4,84,182)+6+inset:6;
        left=divider+(classic()?7:11);
        right=width-(classic()?13:rail()?43:17);
        top=classic()?44:tabsAbove()?52:32;
        base=height-(classic()?0:keysBelow()?32:9);
        bottom=base-(height<300?(classic()?63:66):(classic()?78:84));
        approval=null;cache.clear(); revision=built=-1;
        String old=input==null?"":input.getValue();
        int inputX=left+(classic()?0:11);
        input=addRenderableWidget(MultiLineEditBox.builder().setX(inputX).setY(bottom+(classic()?13:21))
                .setShowDecorations(false).setShowBackground(classic()).setTextShadow(false)
                .setCursorColor(theme.accent).setTextColor(theme.text)
                .setPlaceholder(Component.literal(classic()?"Type here...":""))
                .build(font,right-inputX,base-bottom-(classic()?39:49),Component.literal("Message")));
        input.setCharacterLimit(24000);
        input.setValueListener(s->{
            if (!setting && page.equals("Chat") && !ws.locked() && ws.key().equals(visible)) ws.drafts.put(visible,s);
        });
        String oldQuery=search==null?"":search.getValue();
        search=addRenderableWidget(new EditBox(font,(width-pickerWidth())/2+38,(height-pickerHeight())/2+16,
                pickerWidth()-54,12,Component.literal("Search projects")));
        search.setBordered(false);search.setTextShadow(false);search.setMaxLength(160);
        search.setTextColor(theme.text);
        search.setValue(oldQuery);
        pulls.bind(addRenderableWidget(new EditBox(font,0,0,112,12,Component.literal("Search pull requests"))));
        if (dashboard!=null) dashboard.invalidate();
        if (page.equals("Chat")) loadDraft(); else setInput(old);
        sync();
    }
    @Override protected void setInitialFocus() { if (input.isVisible()) setInitialFocus(input); }
    private void setInput(String s) {
        setting=true; input.setValue(s); setting=false;
        if (input.isVisible()) setFocused(input);
    }
    private void loadDraft() {
        visible=ws.key(); edits=ws.edits;
        setInput(ws.drafts.getOrDefault(visible,""));
    }
    private void sync() {
        if (!ws.key().equals(visible)) {
            scroll=0; follow=true; revision=-1;
            home("Chat"); loadDraft();
        } else if (edits!=ws.edits && page.equals("Chat")) loadDraft();
        if (!panels.request.isEmpty() && !ws.requests.containsKey(panels.request)) {
            panels.request=""; home(ws.requests.isEmpty()?"Chat":"Requests");
        }
        pulls.search.setVisible(dashboard==pulls && pulls.selected==null);
        if (dashboard!=null) {
            input.setVisible(false);
            search.setVisible(false);
            setFocused(pulls.search.isVisible()?pulls.search:null);
            return;
        }
        search.setVisible(page.equals(PICKER));
        if(search.isVisible()) { input.setVisible(false);setFocused(search);return; }
        boolean was=input.isVisible();
        input.setVisible(page.equals("Chat")?!ws.readOnly() && !ws.targetMissing && ws.online:page.equals("Edit") && editing);
        input.active=input.isVisible() && !ws.locked();
        if (!was && input.isVisible()) setFocused(input);
        else if (!input.isVisible()) setFocused(null);
    }
    @Override public void tick() {
        if (minecraft.level==null || minecraft.player==null || block!=null
                && (!minecraft.level.getBlockState(block).is(T3Craft.TERMINAL)
                || minecraft.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(block))>64)) {
            onClose(); return;
        }
        if(page.equals(PICKER) || projectsView || dashboard instanceof RemoteProject) ws.refreshCatalog(false);
        sync();
    }
    @Override public void removed() { media.close();panels.leave(); ws.open(false); }

    void select(String project,String thread) {
        if (ws.locked() || !ws.online) return;
        if (ws.uploads>0) { notice("Wait for file uploads to finish."); return; }
        ws.select(project,thread); scroll=0; follow=true;
        home("Chat"); loadDraft(); sync();
    }
    void select(Workspace.Chat c) {
        if (c!=null && ws.threads.containsKey(c.id())) select(ws.threads.get(c.id()).project(),c.id());
    }
    void invalidate() { built=-1; }
    void top() { offset=0; }
    void fetch(String method,JsonObject data,Consumer<JsonObject> result,Runnable failure) {
        long version=viewId,epoch=ws.epoch;
        ws.rpc(method,data,r->{
            if (version==viewId && epoch==ws.epoch) { result.accept(r); invalidate(); }
        },()->{if (version==viewId && epoch==ws.epoch) { failure.run(); invalidate(); }});
    }
    void home(String name) { back.clear(); visit(name,"",0); }
    void go(String name,String id) {
        back.push(new Place(page,target,offset));
        visit(name,id,0);
    }
    void go(String name) { go(name,""); }
    void previous() {
        if (dashboard!=null && dashboard.back()) { hits.clear();sync();return; }
        if (back.isEmpty()) home("Chat");
        else { var p=back.pop(); visit(p.page,p.target,p.offset); }
    }
    private void visit(String name,String id,int position) {
        if (!Set.of("Request","Edit","Files","Preview").contains(name)) panels.request="";
        dashboard=null;
        if(pulls.search!=null) pulls.search.setVisible(false);
        panels.leave();
        viewId++; hits.clear(); entries.clear(); built=-1;
        search.setVisible(PICKER.equals(name));
        page=name; target=id; offset=position; limit=0;
        if (page.equals("Chat")) { panels.request=""; loadDraft(); }
        if (page.equals(PICKER)) filterProjects();
        if (!page.equals("Edit")) { callback=null; editing=false; }
        input.setVisible(page.equals("Chat") && !ws.readOnly());
        setFocused(search.isVisible()?search:input.isVisible()?input:null);
    }
    void query(String title,String initial,String button,Consumer<String> done) {
        go("Edit"); editing=initial!=null;
        question=title; accept=button; callback=done;
        input.setVisible(editing);
        if (editing) setInput(initial);
    }
    void confirm(String text,Runnable ok) { query(text,null,"Confirm",ignored->ok.run()); }
    private void submit() {
        if (ws.locked() || !ws.online || !ws.key().equals(visible) || ws.uploads>0) return;
        if (page.equals("Edit") && callback!=null) {
            if (editing && input.getValue().isBlank()) return;
            var done=callback;
            String value=editing?input.getValue():"";
            previous(); done.accept(value); invalidate();
        } else if (page.equals("Chat") && !ws.readOnly()) {
            if (!ws.requests.isEmpty()) { go("Requests"); return; }
            ws.send(input.getValue()); follow=true;
        }
        input.active=input.isVisible() && !ws.locked();
    }
    void fetch(String method,JsonObject data,Consumer<JsonObject> result) {
        long version=viewId,epoch=ws.epoch;
        ws.rpc(method,data,r->{
            if (version==viewId && epoch==ws.epoch) { result.accept(r); invalidate(); }
        });
    }
    void title(String s) { text(s,MINT); }
    void text(String s) { text(s,PAPER); }
    void text(String s,int color) {
        if (s.isBlank()) return;
        for (var seq:font.split(Component.literal(s),right-left-10)) entries.add(new Entry(seq,theme.tone(color),null));
    }
    void code(String s) {
        if (s.isBlank()) return;
        for (String line:s.replace("\r","").split("\n",-1)) {
            int color=line.startsWith("+")?MINT:line.startsWith("-")?RED:line.startsWith("@@")?BLUE:PAPER;
            for (var seq:font.split(Component.literal(line.isEmpty()?" ":line).setStyle(FIXED.withColor(theme.tone(color))),right-left-10))
                entries.add(new Entry(seq,theme.tone(color),null));
        }
    }
    void option(String s,Runnable action) { option(s,BLUE,action); }
    void option(String s,int color,Runnable action) {
        for (var seq:font.split(Component.literal("> "+s),right-left-10)) entries.add(new Entry(seq,theme.tone(color),action));
    }
    void notice(String message) { toast=message; toastUntil=System.currentTimeMillis()+2200; }
    @Override public void onFilesDrop(List<Path> paths) {
        if (!ws.ready() || paths.isEmpty() || (!page.equals("Files") && !page.equals("Chat"))) return;
        if (page.equals("Chat")) {
            if (ws.readOnly()) return;
            panels.fileKey=ws.key(); go("Files");
        }
        panels.drop(List.copyOf(paths));
    }
    @Override public boolean charTyped(CharacterEvent e) {
        if (dashboard!=null) return !pulls.search.isVisible() || pulls.search.charTyped(e);
        if(page.equals(PICKER)) return search.charTyped(e);
        return !input.active || !input.isVisible() || ws.locked() || super.charTyped(e);
    }
    @Override public boolean keyPressed(KeyEvent event) {
        int key=event.key();
        if (event.isEscape() && !page.equals("Chat")) { previous(); return true; }
        if (ws.locked() && !event.isEscape()) return true;
        if (dashboard!=null) {
            if (key==InputConstants.KEY_PAGEUP || key==InputConstants.KEY_PAGEDOWN)
                dashboard.scroll((key==InputConstants.KEY_PAGEUP?-1:1)*(dashboard.height()-76));
            else if (key==InputConstants.KEY_UP || key==InputConstants.KEY_DOWN) dashboard.scroll(key==InputConstants.KEY_UP?-28:28);
            else if (key==InputConstants.KEY_RETURN || key==InputConstants.KEY_NUMPADENTER) {
                if (!event.repeat()) dashboard.enter();
            } else if (pulls.search.isVisible()) pulls.search.keyPressed(event);
            hits.clear();
            return true;
        }
        if(page.equals(PICKER)) return projectKey(event);
        if(page.equals("Chat") && key==InputConstants.KEY_F7 && !event.repeat()) {servers();return true;}
        if(page.equals("Chat") && key==InputConstants.KEY_N && (event.hasControlDownWithQuirk() || event.hasControlDown())) {
            if(!event.repeat()) newThread(ws.project);
            return true;
        }
        if (page.equals("Settings")) {
            int delta=switch(key) {
                case InputConstants.KEY_LEFT -> -1;
                case InputConstants.KEY_RIGHT -> 1;
                case InputConstants.KEY_UP -> -2;
                case InputConstants.KEY_DOWN -> 2;
                default -> 0;
            };
            choice=Math.floorMod(choice+delta,THEMES.length);
            if ((key==InputConstants.KEY_RETURN || key==InputConstants.KEY_NUMPADENTER) && !event.repeat()) applyTheme(choice);
            return true;
        }
        if (key==InputConstants.KEY_F6 && !event.repeat()) {
            if(page.equals("Chat") || page.equals("More")) settings();
            else notice("Open Chat to change themes.");
            return true;
        }
        if ((key==InputConstants.KEY_RETURN || key==InputConstants.KEY_NUMPADENTER) && !event.hasShiftDown()) {
            if (!event.repeat() && input.isVisible() && !page.equals("Edit")) submit();
            else if (!event.repeat() && editing && limit==offset) submit();
            return true;
        }
        if (key==InputConstants.KEY_PAGEUP || key==InputConstants.KEY_PAGEDOWN) {
            move((key==InputConstants.KEY_PAGEUP?-1:1)*Math.max(1,(bottom-top)/(page.equals("Chat")?messageSpacing():LINE)-1));
            return true;
        }
        return super.keyPressed(event);
    }
    private void move(int delta) {
        if (!page.equals("Chat")) { offset=Math.clamp(offset+delta,0,limit); return; }
        scroll=Math.clamp(scroll+delta,0,maxScroll);
        follow=scroll==maxScroll;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (dashboard!=null) {
            dashboard.scroll((int)-Math.copySign(Math.ceil(Math.abs(dy)*24),dy)); hits.clear();return true;
        }
        if (page.equals("Settings")) return true;
        if(page.equals(PICKER)) {
            int delta=-(int)Math.copySign(Math.ceil(Math.abs(dy)),dy);
            projectScroll=Math.clamp(projectScroll+delta,0,Math.max(0,filtered.size()-projectCapacity()));
            projectIndex=Math.clamp(projectIndex,projectScroll,projectScroll+projectCapacity()-1);
            return true;
        }
        if (page.equals("Image")) { zoom=Math.clamp(zoom+(int)Math.signum(dy),1,4);return true; }
        if (input.isVisible() && input.isMouseOver(x,y)) return super.mouseScrolled(x,y,dx,dy);
        int delta=(int)-Math.copySign(Math.ceil(Math.abs(dy)*2),dy);
        if (page.equals("Chat") && approval!=null && x>=left && x<right && y>=approvalTop && y<bottom) {
            approvalOffset=Math.clamp(approvalOffset+Math.clamp(delta,-approvalCap,approvalCap),0,approvalLimit);
            hits.clear();
            return true;
        }
        if (sidebar && x<divider && !page.equals("Edit")) {
            if (projectsView) sideScroll=Math.clamp(sideScroll+delta,0,sideMax);
            else for (Shelf shelf:shelves.values()) if (y>=shelf.y && y<shelf.end) shelf.scroll(delta);
        }
        else move(delta);
        return true;
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean twice) {
        if (frameEpoch!=ws.epoch || !visible.equals(ws.key())) return true;
        if (ws.locked() && !(classic()?e.x()>=width-25 && e.y()>=9 && e.y()<22
                :e.x()>=width-30 && e.y()>=top-20 && e.y()<top-4)) return true;
        if (e.isRightMouse() && !page.equals("Edit") && ws.online) {
            for (var entry:menuRows.entrySet()) if (entry.getKey().contains(e.x(),e.y())) {
                go("Organize",entry.getValue().id()); return true;
            }
        }
        if (twice && page.equals("Chat") && approval!=null && e.y()>=approvalTop && e.y()<bottom) return true;
        if (e.isLeftMouse()) for (Hit hit:hits.reversed()) {
            if (hit.contains(e.x(),e.y())) { hit.action.run(); hits.clear(); return true; }
        }
        if (dashboard!=null) {
            if(pulls.search.isVisible()) {pulls.search.mouseClicked(e,twice);setFocused(pulls.search);}
            return true;
        }
        if (page.equals(PICKER)) { search.mouseClicked(e,twice);setFocused(search);return true; }
        return !input.isVisible() || super.mouseClicked(e,twice);
    }
    private String fit(String s,int w) {
        if (w<=0) return "";
        s=s.replace('\n',' ');
        return font.width(s)<=w?s:font.plainSubstrByWidth(s,Math.max(0,w-font.width("...")))+"...";
    }
    void label(GuiGraphicsExtractor g,String s,int x,int y,int w,int color) {
        g.text(font,fit(s,w),x,y,color,false);
    }
    void button(GuiGraphicsExtractor g,String title,int x,int y,int w,int h,int bg,int color,Runnable click) {
        Hit hit=new Hit(x,y,w,h,click);
        hits.add(hit);
        boolean over=hit.contains(g.mouseX(),g.mouseY());
        if (!classic() && h>=14 && w>=14) {
            new TerminalArt(g).key(x,y,w,h,bg,over);
        } else {
            int hoverColor=bg==theme.code && theme.light?TerminalArt.shift(theme.code,30):theme.hover;
            g.fill(x,y,x+w,y+h,over?hoverColor:bg);
        }
        String s=fit(title,w-4);
        g.text(font,s,x+(w-font.width(s))/2,y+(h-8)/2,over && classic()?0xffffffff:color,false);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        sync(); hits.clear(); menuRows.clear(); frameEpoch=ws.epoch;
        if (dashboard!=null) {
            dashboard.draw(g);
            if(pulls.search.isVisible()) super.extractRenderState(g);
            return;
        }
        if(page.equals(PICKER)) {drawPicker(g);return;}
        if (page.equals("Settings")) {drawSettings(g);return;}
        if (page.equals("Image")) {drawImage(g);return;}
        String title=ws.selected()==null?"New thread":ws.selected().title();
        String project=ws.projects.containsKey(ws.project)?ws.projects.get(ws.project).title():"T3 Code";
        int avail=right-left;
        if (classic()) classicHeader(g,project,title);
        else themedHeader(g,project,title);
        if (sidebar) drawSidebar(g);
        if (theme==TerminalTheme.PHOSPHOR) {
            for(int y=top+2;y<bottom;y+=3) g.fill(left-2,y,right+2,y+1,0x22000000);
        }
        if (!ws.online) {
            hits.clear();
            if (classic()) button(g,"x",width-25,9,16,13,PANEL,PAPER,this::onClose);
            else button(g,"x",width-30,top-20,17,16,theme.key,theme.ink,this::onClose);
            if(ws.remote()) button(g,"Local",left+80,top+38,60,15,theme.key,theme.ink,this::localServer);
            else button(g,"Servers",left+80,top+38,60,15,theme.key,theme.ink,this::servers);
            if(ws.remote()) button(g,"Servers",left,top+58,75,15,theme.key,theme.ink,this::servers);
            else button(g,"Settings",left,top+58,75,15,theme.key,theme.ink,this::settings);
            textCenter(g,ws.status);
            button(g,"Reconnect",left,top+38,75,15,theme.selected,theme.accent,T3Session::connect);
            return;
        }
        if (page.equals("Chat")) {
            if(ws.targetMissing) {
                textCenter(g,"Thread or project unavailable on "+ws.serverName+". Choose another thread.");
                button(g,"Servers",left,top+44,65,16,theme.key,theme.ink,this::servers);
                return;
            }
            if (!ws.loaded) {
                textCenter(g,"Loading conversation...");
                button(g,"Reconnect",left,top+38,75,15,theme.selected,theme.accent,T3Session::connect);
            } else if (ws.thread.isEmpty()) {
                textCenter(g,ws.project.isEmpty()?"Add a project in T3 Code":"New thread in "+project);
                label(g,ws.baseRef.isEmpty()?"Project directory":"Worktree from "+ws.baseRef,left,top+40,avail,theme.muted);
            } else {
                drawMessages(g,approvalLayout());
                drawApproval(g);
            }
            drawControls(g);
        } else drawPanel(g);
        super.extractRenderState(g);
    }
    private void classicHeader(GuiGraphicsExtractor g,String project,String title) {
        g.fill(4,4,width-4,height-4,0xff080c11);
        g.fill(5,5,width-5,height-5,PANEL);
        g.outline(5,5,width-10,height-10,0xff576572);
        g.fill(6,6,width-6,BAR,SIDE);
        button(g,sidebar?"<":">",9,9,14,13,PANEL,MINT,()->{sidebar=!sidebar;rebuildWidgets();});
        button(g,ws.remote()?ws.serverName:"Servers",26,8,52,15,SIDE,MINT,this::servers);
        int start=Math.max(80,left);
        label(g,(ws.remote()?ws.serverName+"  /  ":"")+project+"  /  "+title,start,11,width-start-133,PAPER);
        g.fill(width-127,13,width-122,18,ws.online?MINT:WARN);
        int count=ws.inbox().size();
        button(g,"Find",width-116,9,33,13,PANEL,BLUE,panels::find);
        button(g,"Inbox "+count,width-80,9,51,13,PANEL,count>0?WARN:MUTED,()->home("Inbox"));
        button(g,"x",width-25,9,16,13,PANEL,PAPER,this::onClose);


        int x=left,avail=right-left;
        int n=panels.agentCount();
        for (String tab:TABS) {
            int w=switch(tab) {
                case "Agents" -> 52;
                case "Activity","Changes" -> 50;
                default -> 36;
            };
            w=tab.equals("More")?right-x:Math.min(w+Math.max(0,(avail-260)/6),w*avail/260);
            String name=tab.equals("Agents") && n>0?tab+" "+n:tab;
            boolean selected=tab.equals(page);
            button(g,name,x,BAR+2,w-1,15,selected?ACTIVE:SIDE,selected?MINT:MUTED,()->home(tab));
            x+=w;
        }
    }
    private boolean hover(GuiGraphicsExtractor g,Hit hit,String hint) {
        hits.add(hit);
        boolean over=hit.contains(g.mouseX(),g.mouseY());
        if (over && !hint.isEmpty() && !page.equals("Edit"))
            g.setTooltipForNextFrame(Component.literal(hint),g.mouseX(),g.mouseY());
        return over;
    }
    private void iconButton(GuiGraphicsExtractor g,int x,int y,int size,int id,int color,String hint,Runnable action) {
        boolean over=hover(g,new Hit(x,y,size,size,action),hint);
        var a=new TerminalArt(g);
        if (classic()) g.fill(x,y,x+size,y+size,over?theme.hover:theme.side);
        else a.slot(x,y,size,size,theme.shell,over?theme.selected:theme.key);
        a.glyph(id,x+(size-12)/2,y+(size-12)/2,color);
    }
    private void themedHeader(GuiGraphicsExtractor g,String project,String title) {
        var art=new TerminalArt(g);
        int frameY=top-26;
        int tabX=sidebar?divider+2:12;
        int end=width-9;
        int join=0,joinWidth=0;
        int agents=panels.agentCount();
        String selected=Arrays.asList(TABS).contains(page)?page:
                page.equals("Agent")?"Agents":"More";
        if (tabsAbove()) {
            int room=end-tabX;
            int names=0;
            for (String tab:TABS) names+=font.width(tab);
            // Keep the labels at inventory scale. Drop rightmost icons first on narrow screens.
            int extra=room-names;
            boolean compact=extra<54;
            int iconCount=compact?6:Math.clamp((extra-54)/13,0,6);
            int pad=compact?0:(extra-13*iconCount)/6;
            int x=tabX;
            for (int i=0;i<6;i++) {
                String tab=TABS[i];
                boolean active=tab.equals(selected);
                int iconWidth=i<iconCount?13:0;
                int w=compact?room*(i+1)/6-room*i/6:font.width(tab)+pad+iconWidth;
                int y=active?3:7;
                String hint=tab+(i==1 && agents>0?"  "+agents:"");
                boolean over=hover(g,new Hit(x,y,w,frameY-y,()->home(tab)),compact||i==1?hint:"");
                int bg=active?theme.shell:theme.key;
                if (over && !active) bg=TerminalArt.shift(bg,20);
                art.frame(x,y,w,32,bg);
                int gx=compact?x+(w-12)/2:x+(w-iconWidth-font.width(tab))/2;
                if (iconWidth>0) art.glyph(i==5?7:i,gx,y+5,ICON_TINT[i]);
                if (!compact) g.text(font,tab,gx+iconWidth,y+7,theme.ink,false);
                if (i==1 && agents>0) art.rect(x+w-7,y+4,3,3,0xff198351);
                if(active) { join=x+4;joinWidth=w-9; }
                x+=w;
            }
        }
        art.casing(theme,width,height,frameY,sidebar?divider:0);
        if (joinWidth>0) {
            art.rect(join,frameY-1,joinWidth,6,theme.shell);
            if(theme==TerminalTheme.AVELY) art.rect(join+2,frameY-4,joinWidth-4,2,theme.primary);
        }
        int y=frameY+6;
        int toggle=rail() && sidebar?18:12;
        button(g,sidebar?"<":">",toggle,y,15,16,theme.key,theme.ink,()->{sidebar=!sidebar;rebuildWidgets();});
        if(sidebar) {
            int emblem=toggle+18;
            int x=divider-(rail()?21:16);
            String brand=ws.remote()?ws.serverName:"Servers";
            int span=x-emblem-2;
            boolean over=hover(g,new Hit(emblem,y,span,16,this::servers),"Servers  /  F7\nCurrent: "+ws.serverName);
            if(over) art.key(emblem,y,span,16,theme.key,true);
            if(ws.remote()) art.server(emblem+2,y+3,theme.ink,theme.primary);
            else art.emblem(theme,emblem,y);
            if(span>40) label(g,brand,emblem+19,y+4,span-20,theme.ink);
            button(g,"+",x,y,16,16,theme.key,theme.ink,()->newThread(ws.project));
        }
        int start=sidebar?left+(rail()?5:0):34;

        int close=width-30;
        int count=ws.inbox().size();
        int inboxWidth=Math.max(47,font.width("Inbox "+count)+9);
        int inbox=close-inboxWidth-3, find=inbox-36;
        int space=find-start-16;
        String heading=project+"  /  "+title;
        if(ws.remote()) heading=ws.serverName+"  /  "+heading;
        label(g,ws.remote() || font.width(heading)<=space?heading:title,start,y+4,space,theme.ink);
        if(font.width(heading)>space && g.mouseX()>=start && g.mouseX()<start+space && g.mouseY()>=y && g.mouseY()<y+16)
            g.setTooltipForNextFrame(Component.literal(heading),g.mouseX(),g.mouseY());
        art.led(find-11,y+6,ws.online?0xff61e295:0xfffba55c);
        button(g,"Find",find,y,33,16,theme.key,theme.ink,panels::find);
        button(g,"Inbox "+count,inbox,y,inboxWidth,16,count>0?0xffffc875:theme.key,count>0?0xff301d0c:theme.ink,()->home("Inbox"));
        button(g,"x",close,y,17,16,theme.key,theme.ink,this::onClose);
        if (keysBelow()) {
            int w=Math.min((width-30)/6,74);
            int x=(width-w*6)/2;
            if(theme==TerminalTheme.PHOSPHOR) art.raised(x-3,height-35,w*6+5,24,0xff24282c);
            for (String tab:TABS) {
                boolean active=tab.equals(selected);
                String name=tab.equals("Agents") && agents>0?"Agents "+agents:tab;
                button(g,font.width(name)>w-6?tab:name,x,height-32,w-2,18,
                        active?theme.primary:theme.key,active?theme.onPrimary:theme.ink,()->home(tab));
                x+=w;
            }
        } else if (rail()) {
            int step=Math.min(32,(height-top-15)/6);
            for(int i=0;i<6;i++) {
                String tab=TABS[i];
                int x=width-34,ty=top+i*step;
                boolean active=tab.equals(selected);
                String hint=i==1 && agents>0?tab+" "+agents:tab;
                boolean over=hover(g,new Hit(x,ty,21,step-2,()->home(tab)),hint);
                art.key(x,ty,21,step-2,active?theme.primary:theme.key,over);
                art.glyph(i==5?7:i,x+5,ty+(step-14)/2,active?0xffffd678:0xff63e9ce);
            }
            art.bolt(width-26,height-20,0xffd79853);
        }
        boolean composer=ws.online && (page.equals("Edit") || (page.equals("Chat") && !ws.readOnly()));
        int endY=composer?bottom+16:base-3;
        art.screen(left-5,top-3,right-left+10,endY-top+3,theme.shell,theme.panel);
        if (composer && input.isVisible()) {
            art.screen(left-5,bottom+17,right-left+10,base-bottom-41,theme.shell,
                    TerminalArt.shift(theme.panel,theme.light?-10:11));
            g.text(font,">",left+1,bottom+25,theme.accent,false);
            if(input.getValue().isEmpty() && !page.equals("Edit"))
                label(g,"Ask a follow-up...",left+22,bottom+25,right-left-25,theme.muted);
        }
        if (sidebar) {
            int sy=sideTop();
            art.screen(9,sy-3,divider-6,base-sy,theme.shell,theme.side);
            art.trim(theme,divider,sy,base-6);
        }
    }
    private int sideTop() { return classic()?46:tabsAbove()?top:top+20; }
    int sideEnd() { return (classic()?height-7:base-6)-23; }
    private void requestsShortcut(GuiGraphicsExtractor g,int x,int y,int size) {
        iconButton(g,x,y,size,3,0xffffce66,"Requests ("+ws.requests.size()+")",()->go("Requests"));
        if(!ws.requests.isEmpty()) new TerminalArt(g).led(x+size-5,y+2,0xffffab44);
    }
    private void sidebarTools(GuiGraphicsExtractor g) {
        int x=sideX()+1, w=divider-x-2, y=sideEnd();
        g.fill(sideX(),y,divider,y+23,theme.panel);
        int size=Math.min(19,w/4);
        int gap=w-size;
        y+=2;
        iconButton(g,x,y,size,8,0xffc7dafa,"Settings  /  F6",this::settings);
        if(ws.remote()) iconButton(g,x+gap/3,y,size,11,0xff74e7ae,"Local  /  Return to this Mac",this::localServer);
        else iconButton(g,x+gap/3,y,size,9,0xff74e7ae,"Pull requests",()->openDashboard(pulls));
        requestsShortcut(g,x+gap*2/3,y,size);
        if(ws.remote()) iconButton(g,x+gap,y,size,12,0xff91cbff,"Servers  /  F7",this::servers);
        else iconButton(g,x+gap,y,size,10,0xff91cbff,"Usage  /  Cost, Tokens, Limits",()->openDashboard(usagePanel));
    }
    private int sideX() { return classic()?7:12; }
    private void textCenter(GuiGraphicsExtractor g,String s) {
        int y=top+8;
        for (var seq:font.split(Component.literal(s),right-left)) { g.text(font,seq,left,y,theme.text,false); y+=LINE; }
    }
    private void drawPanel(GuiGraphicsExtractor g) {
        boolean edit=page.equals("Edit");
        if (edit) hits.clear();
        int end=edit?bottom:base-22;
        button(g,"< Back",left,top+1,43,13,theme.side,theme.muted,this::previous);
        label(g,edit?"Review":page,left+50,top+4,right-left-52,theme.accent);
        if (built!=ws.changes) {
            entries.clear();
            if (edit) text(question); else panels.build();
            built=ws.changes;
        }
        int start=top+17,cap=Math.max(1,(end-start)/LINE);
        limit=Math.max(0,entries.size()-cap); offset=Math.min(offset,limit);
        for (int i=offset;i<Math.min(entries.size(),offset+cap);i++) {
            int y=start+(i-offset)*LINE;
            var row=entries.get(i);
            if (row.click!=null) {
                var hit=new Hit(left,y,right-left,LINE,row.click);
                hits.add(hit);
                g.fill(left,y,right,y+LINE,hit.contains(g.mouseX(),g.mouseY())?theme.hover:theme.side);
            }
            g.text(font,row.text,left+4,y+2,row.color,false);
        }
        scrollbar(g,right+2,start,cap*LINE,offset,cap,limit);
        panels.picture(g,left,start,right-left,end-start);
        if (edit) {
            if (offset==limit && !ws.locked()) button(g,accept,right-90,base-24,90,15,theme.selected,theme.accent,this::submit);
            else label(g,"Scroll to review",left,base-21,right-left,theme.warning);
        }
        state(g,edit?bottom:base-19,"");
    }
    private void state(GuiGraphicsExtractor g,int y,String fallback) {
        String state=ws.locked()?"Sending...":ws.uploads>0?"Uploading files...":!ws.error.isEmpty()?ws.error:
                System.currentTimeMillis()<toastUntil?toast:fallback;
        if (!ws.error.isEmpty()) {
            button(g,"x",right-15,y,15,12,theme.side,theme.warning,()->ws.error="");
            hits.add(new Hit(left,y,right-left-17,12,()->{String error=ws.error;ws.error="";notice(error);}));
        }
        label(g,state,left,y+2,right-left-17,ws.error.isEmpty()?theme.muted:theme.warning);
    }
    private static final int ROW=26, HEAD=16;
    private record SideRow(Workspace.Chat chat,int depth) {}
    private final class Shelf {
        final Section section;
        final List<SideRow> rows=new ArrayList<>();
        boolean open,reveal;
        int offset,y,end,cap;
        long previous=-1;
        Shelf(Section section) { this.section=section;open=section==Section.ACTIVE; }
        void scroll(int delta) { offset=Math.clamp(offset+delta,0,Math.max(0,rows.size()-cap)); }
        void refresh() {
            if (previous==ws.index.revision && !reveal) return;
            previous=ws.index.revision;rows.clear();
            for (var c:ws.index.rows(section)) append(c,0);
        }
        void append(Workspace.Chat c,int depth) {
            rows.add(new SideRow(c,depth));
            if (depth>=24 || !openParents.contains(c.id())) return;
            for (var child:ws.index.children.getOrDefault(c.id(),List.of())) append(child,depth+1);
        }
        void draw(GuiGraphicsExtractor g,int top,int space) {
            y=top;end=top+space;
            int count=ws.index.rows(section).size();
            var header=new Hit(sideX(),top,divider-sideX()-1,HEAD,()->{open=!open;reveal=open;});
            hits.add(header);
            boolean hover=header.contains(g.mouseX(),g.mouseY());
            g.fill(sideX(),top,divider-1,top+HEAD-1,hover?theme.hover:theme.panel);
            String n=String.valueOf(count);
            int color=section==Section.ACTIVE?theme.accent:section==Section.SNOOZED?theme.blue:theme.muted;
            label(g,(open?"- ":"+ ")+section.label,sideX()+4,top+4,divider-font.width(n)-sideX()-14,color);
            g.text(font,n,divider-6-font.width(n),top+4,color,false);
            if (!open) return;
            cap=Math.max(0,(space-HEAD)/ROW);
            if (reveal) {
                for (int i=0;i<rows.size();i++) if (rows.get(i).chat.id().equals(ws.thread)) {
                    if (i<offset || i>=offset+cap) offset=i;
                    break;
                }
                reveal=false;
            }
            scroll(0);
            if (rows.isEmpty() && cap>0) label(g,"No threads",13,top+HEAD+6,divider-17,theme.muted);
            for (int i=0;i<cap && i+offset<rows.size();i++) {
                SideRow row=rows.get(i+offset);
                drawThread(g,row.chat,row.depth,top+HEAD+i*ROW);
            }
            if (section==Section.ACTIVE && !classic()) {
                int start=top+HEAD+Math.max(1,rows.size())*ROW;
                if (end-start>=32) new TerminalArt(g).landscape(theme,sideX(),start,divider-sideX(),end-start);
            }
            scrollbar(g,divider-2,top+HEAD,cap*ROW,offset,cap,Math.max(0,rows.size()-cap));
        }
    }

    private void revealThread() {
        var c=ws.selected();
        if (c==null) { tracked="";trackedSection=null;return; }
        var root=c;
        for (int i=0;i<24 && root.agent();i++) {
            var parent=ws.threads.get(root.parent());
            if (parent==null) break;
            root=parent;
        }
        Section section=ws.index.section(root);
        if (tracked.equals(c.id()) && trackedSection==section) return;
        tracked=c.id();trackedSection=section;
        for (int i=0;i<24 && c.agent() && ws.threads.containsKey(c.parent());i++) {
            openParents.add(c.parent()); c=ws.threads.get(c.parent());
        }
        Shelf selected=shelves.get(section);
        selected.reveal=selected.open=true;
    }
    void reveal(Workspace.Chat c) {
        projectsView=false; tracked="";
        if (!sidebar) { sidebar=true;rebuildWidgets(); }
        select(c);
    }
    private boolean initialShelves=true;
    private void drawSidebar(GuiGraphicsExtractor g) {
        if(classic()) {
            g.fill(6,BAR,divider,height-6,theme.side);
            int half=(divider-27)/2;
            int split=divider<100?half:Math.min(half,divider-27-font.width("Projects")-4);
            button(g,split<font.width("Threads")+4?"Chats":"Threads",8,BAR+2,split,16,projectsView?theme.panel:theme.selected,projectsView?theme.muted:theme.accent,()->{projectsView=false;tracked="";});
            button(g,divider<100?"Tree":"Projects",9+split,BAR+2,divider-27-split,16,projectsView?theme.selected:theme.panel,projectsView?theme.accent:theme.muted,()->projectsView=true);
            button(g,"+",divider-17,BAR+2,15,16,0xff245e4a,theme.text,()->newThread(ws.project));
        } else {
            int y=tabsAbove()?7:top;
            int w=(divider-13)/2;
            button(g,w>=font.width("Threads")+6?"Threads":"Chats",11,y,w,17,
                    projectsView?theme.key:theme.primary,projectsView?theme.ink:theme.onPrimary,()->{projectsView=false;tracked="";});
            button(g,w>=font.width("Projects")+6?"Projects":"Tree",13+w,y,w,17,
                    projectsView?theme.primary:theme.key,projectsView?theme.onPrimary:theme.ink,()->projectsView=true);
        }
        sidebarTools(g);
        if (projectsView) { drawProjects(g);return; }
        revealThread();
        var active=shelves.get(Section.ACTIVE);
        var snooze=shelves.get(Section.SNOOZED);
        var settled=shelves.get(Section.SETTLED);
        for (var s:shelves.values()) s.refresh();
        if(ws.online && ws.remote() && initialShelves) {
            initialShelves=false;
            if(active.rows.isEmpty() && ws.selected()==null) {
                active.open=false;
                if(!snooze.rows.isEmpty()) snooze.open=true;
                else settled.open=true;
            }
        }
        int top=sideTop(),bottom=sideEnd();
        int total=Math.max(0,(bottom-top-HEAD*3)/ROW);
        int lower=total-(active.open && total>0?Math.max(1,Math.min(active.rows.size(),total/2)):0);
        int s=snooze.open?Math.min(Math.max(1,snooze.rows.size()),settled.open?(lower+1)/2:lower):0;
        int t=settled.open?Math.min(Math.max(1,settled.rows.size()),lower-s):0;
        if (snooze.open) s=Math.min(Math.max(1,snooze.rows.size()),lower-t);
        int last=bottom-HEAD-ROW*t, middle=last-HEAD-ROW*s;
        active.draw(g,top,middle-top);
        snooze.draw(g,middle,last-middle);
        settled.draw(g,last,bottom-last);
    }
    private void toggleChildren(Workspace.Chat c) {
        if (!openParents.add(c.id())) openParents.remove(c.id());
        shelves.values().forEach(s->s.previous=-1);
    }
    private void drawThread(GuiGraphicsExtractor g,Workspace.Chat c,int depth,int y) {
        boolean selected=c.id().equals(ws.thread);
        boolean hasChildren=ws.index.children.containsKey(c.id());
        int x=sideX()+4+Math.min(3,depth)*5;
        Hit hit=new Hit(sideX(),y,divider-sideX()-2,ROW-1,()->select(c));
        hits.add(hit);
        if (!c.agent()) menuRows.put(hit,c);
        boolean hover=hit.contains(g.mouseX(),g.mouseY());
        g.fill(sideX(),y,divider-2,y+ROW-1,selected?theme.selected:hover?theme.hover:theme.side);
        if (selected) g.fill(sideX(),y,sideX()+2,y+ROW-1,theme.accent);
        var project=ws.projects.get(c.project());
        String name=c.agent()?"Agent":project==null?"":project.title();
        String status=ws.index.asleep(c)?c.placement().remaining(System.currentTimeMillis()):
                ws.index.attention(c)?"Review":switch(c.status()) {
                    case "completed" -> "Done";
                    case "running","preparing","starting" -> "Live";
                    case "failed" -> "Error";
                    case "queued" -> "Queue";
                    case "waiting" -> "Wait";
                    default -> "";
                };
        int color=ws.index.attention(c)?theme.warning:ws.index.asleep(c)||c.busy()?theme.blue:"Done".equals(status)?theme.accent:theme.muted;
        boolean dots=!c.agent() && (hover || (selected && (classic() || divider>=140)));
        boolean badge=project!=null && !c.agent() && divider>=102;
        if (badge) {
            ProjectBadge.draw(g,font,media,project,x,y+5,13,theme.light);
            x+=16;
        }
        if (hover && !classic() && g.mouseX()<divider-19 && !page.equals("Edit"))
            g.setTooltipForNextFrame(Component.literal(name+"  /  "+c.title()),g.mouseX(),g.mouseY());
        int edge=divider-(dots?22:6)-font.width(status);
        label(g,(c.pinned()?"* ":"")+name,x,y+3,edge-x-3,theme.muted);
        g.text(font,status,edge,y+3,color,false);
        if (hasChildren && badge) {
            int cx=x-16;
            boolean expanded=openParents.contains(c.id());
            var toggle=new Hit(cx-1,y+4,15,18,()->toggleChildren(c));
            hover(g,toggle,expanded?"Hide agents":"Show agents");
            g.fill(cx+7,y+13,cx+15,y+21,0xff091016);
            g.fill(cx+8,y+16,cx+14,y+17,0xffffffff);
            if(!expanded) g.fill(cx+10,y+14,cx+11,y+20,0xffffffff);
        } else if (hasChildren) {
            button(g,openParents.contains(c.id())?"-":"+",x-1,y+13,11,11,theme.panel,theme.accent,()->toggleChildren(c));
            x+=13;
        }
        label(g,c.title(),x,y+15,divider-x-5,selected && classic()?0xffffffff:theme.text);
        if (dots) button(g,"...",divider-18,y+1,14,11,theme.panel,theme.muted,()->go("Organize",c.id()));
    }

    private void drawProjects(GuiGraphicsExtractor g) {
        int y=sideTop()+1, row=0, cap=Math.max(1,(sideEnd()-1-y)/15);
        for(var host:ws.connected.servers()) {
            boolean open=openServers.contains(host.id());
            if(row>=sideScroll && row<sideScroll+cap) {
                int py=y+15*(row-sideScroll),x=sideX();
                Hit hit=new Hit(x,py,divider-x-18,15,()->{
                    if(open) openServers.remove(host.id());else openServers.add(host.id());
                });
                boolean over=hover(g,hit,host.name()+"  /  "+host.projects().size()+" projects");
                g.fill(x,py,divider,py+15,over?theme.hover:theme.panel);
                new TerminalArt(g).server(x+2,py+3,theme.muted,theme.blue);
                label(g,(open?"- ":"+ ")+host.name(),x+16,py+4,divider-x-35,theme.blue);
                button(g,">",divider-17,py,16,15,theme.panel,theme.blue,()->browse("",host.id()));
            }
            row++;
            if(!open) continue;
            for(var p:host.projects()) {
                if(row>=sideScroll && row<sideScroll+cap) {
                    int py=y+15*(row-sideScroll),x=sideX()+5;
                    boolean over=hover(g,new Hit(sideX(),py,divider-sideX(),15,()->openDashboard(new RemoteProject(this,p))),
                            p.display()+"  /  "+host.name()+"\n"+p.cwd());
                    if(over) g.fill(sideX(),py,divider,py+15,theme.hover);
                    ProjectBadge.draw(g,font,media,p,x,py+1,12,theme.light);
                    label(g,p.title(),x+15,py+4,divider-x-19,theme.text);
                }
                row++;
            }
        }
        if(!ws.connected.servers().isEmpty()) {
            if(row>=sideScroll && row<sideScroll+cap) {
                int py=y+15*(row-sideScroll);
                g.fill(sideX(),py,divider,py+15,theme.panel);
                label(g,"Local",sideX()+4,py+4,divider-sideX()-8,theme.accent);
            }
            row++;
        }
        for (var p:ws.projects.values()) {
            boolean open=ws.expanded.contains(p.id());
            if (row>=sideScroll && row<sideScroll+cap) {
                int py=y+15*(row-sideScroll);
                Hit hit=new Hit(sideX(),py,divider-sideX(),15,()->{
                    if (open) ws.expanded.remove(p.id()); else ws.expanded.add(p.id());
                });
                hits.add(hit);
                if (hit.contains(g.mouseX(),g.mouseY())) g.fill(sideX(),py,divider,py+15,theme.hover);
                ProjectBadge.draw(g,font,media,p,sideX()+2,py+1,12,theme.light);
                label(g,(open?"- ":"+ ")+p.title(),sideX()+16,py+4,divider-sideX()-35,p.id().equals(ws.project)?theme.accent:theme.text);
                button(g,"+",divider-17,py,16,15,theme.panel,theme.accent,()->newThread(p.id()));
            }
            row++;
            if (!open) continue;
            for (var c:panels.tree()) {
                if (!c.project().equals(p.id())) continue;
                if (row>=sideScroll && row<sideScroll+cap) {
                    int py=y+15*(row-sideScroll);
                    Hit hit=new Hit(sideX(),py,divider-sideX(),15,()->select(p.id(),c.id()));
                    hits.add(hit);
                    if (!c.agent()) menuRows.put(hit,c);
                    boolean active=c.id().equals(ws.thread);
                    if (hit.contains(g.mouseX(),g.mouseY()) || active)
                        g.fill(sideX(),py,divider,py+15,active?theme.selected:theme.hover);
                    if (active) g.fill(sideX(),py,sideX()+2,py+15,theme.accent);
                    int color=switch(c.status()) {
                        case "waiting" -> theme.warning;
                        case "failed" -> theme.danger;
                        default -> c.busy()?theme.blue:0xff596676;
                    };
                    g.fill(sideX()+8,py+6,sideX()+12,py+10,color);
                    int dx=panels.indent(c);
                    label(g,(c.agent()?"> ":c.pinned()?"* ":"")+c.title(),sideX()+16+dx,py+4,divider-sideX()-20-dx,ws.index.attention(c)?theme.warning:active?theme.text:theme.muted);
                }
                row++;
            }
        }
        sideMax=Math.max(0,row-cap);
        sideScroll=Math.min(sideMax,sideScroll);
        scrollbar(g,divider-2,y,cap*15,sideScroll,cap,sideMax);
    }
    void scrollbar(GuiGraphicsExtractor g,int x,int y,int height,int offset,int cap,int max) {
        if (max<=0 || cap<=0) return;
        int size=Math.max(6,height*cap/(max+cap)), top=y+(height-size)*offset/max;
        g.fill(x,top,x+2,top+size,classic()?0xff637482:theme.muted);
    }
    void copy(String text) {
        minecraft.keyboardHandler.setClipboard(text);
        toast="Copied";
        toastUntil=System.currentTimeMillis()+1400;
    }
    private int messageSpacing() { return !classic() && height<300?11:LINE; }
    private void drawMessages(GuiGraphicsExtractor g,int chatBottom) {
        if (revision!=ws.revision) {
            cache.keySet().retainAll(ws.messages.keySet());
            lines.clear();
            for (var m:ws.messages.values()) {
                Cached c=cache.get(m.id());
                var files=ws.attachments.get(m.id());
                String root=ws.remote()?null:ws.cwd();
                if (c==null || !c.text.equals(m.text()) || c.streaming!=m.streaming() || !Objects.equals(c.root,root) || c.files!=files) {
                    c=new Cached(m.text(),m.streaming(),root,files,new Markdown(font,right-left-10,m,theme,root,files).rows());
                    cache.put(m.id(),c);
                }
                for(var row:c.rows) {
                    if(row.image()==null) lines.add(row);
                    else for(int i=0;i<imageRows();i++) lines.add(row);
                }
            }
            // The final message needs no separator below it.
            if (!classic() && !lines.isEmpty()) lines.removeLast();
            revision=ws.revision;
        }
        int spacing=messageSpacing();
        int cap=Math.max(1,(chatBottom-top-5)/spacing);
        int earlier=ws.cursor.isEmpty()?0:1;
        maxScroll=Math.max(0,lines.size()+earlier-cap);
        scroll=follow?maxScroll:Math.min(scroll,maxScroll);
        int y=top+4;
        g.enableScissor(left-2,top,right+2,chatBottom);
        int first=scroll-earlier;
        if(first<0) {
            if(!ws.loadingHistory) button(g,"Earlier",left+3,y,54,spacing,theme.selected,theme.accent,ws::history);
            y+=spacing;
        }
        for (int i=Math.max(first,0);i<Math.min(lines.size(),first+cap);i++,y+=spacing) {
            var line=lines.get(i);
            if(line.image()!=null) {
                if(i==Math.max(first,0) || lines.get(i-1)!=line) {
                    int start=i;
                    while(start>0 && lines.get(start-1)==line) start--;
                    drawThumbnail(g,line.image(),y-(i-start)*spacing,imageRows()*spacing,chatBottom);
                }
                continue;
            }
            if (line.background()!=0) g.fill(left,y,right,y+spacing,line.background());
            if(!classic() && line.background()==theme.code)
                g.fill(left,y,left+2,y+spacing,theme.light?theme.primary:theme.accent);
            int x=left+4+line.indent();
            g.text(font,line.text(),x,y+2,theme.text,false);
            if (line.copy()!=null) button(g,"Copy",right-36,y,35,spacing,line.background(),line.background()==theme.code?0xffb5cbd6:theme.muted,()->copy(line.copy()));
            if (g.mouseY()>=y && g.mouseY()<y+spacing) links(line.text(),x,y);
        }
        g.disableScissor();
        scrollbar(g,right+3,top+4,cap*spacing,scroll,cap,maxScroll);
    }
    private int imageRows() { return Math.clamp((bottom-top-5)/messageSpacing()-1,5,12); }
    private void openImage(ChatImage ref) {
        if(media.needsConsent(ref)) {
            long epoch=ws.epoch;
            confirm("Show this local image outside the project? It stays on this Mac.\n"+ref.id(),()->{
                if(epoch!=ws.epoch) return;
                media.allow(ref);openImage(ref);
            });
            return;
        }
        media.retry(ref);enlarged=ref;zoom=1;go("Image");
    }
    private void drawThumbnail(GuiGraphicsExtractor g,ChatImage ref,int y,int h,int end) {
        var entry=media.load(ref,false);
        int x=left+3,w=Math.min(right-x-3,Math.max(145,h*2));
        int a=Math.max(y,top),b=Math.min(y+h-2,end);
        if(b<=a) return;
        var hit=new Hit(x,a,w,b-a,()->openImage(ref));
        boolean over=hover(g,hit,"");
        g.fill(x,y,x+w,y+h-2,theme.side);
        if(entry!=null && entry.ready()) entry.draw(g,x+3,y+3,w-6,h-21);
        else {
            String message=media.needsConsent(ref)?"Review local image":entry!=null && entry.failed?"Preview unavailable":"Loading image...";
            label(g,message,x+6,y+h/2-9,w-12,theme.muted);
        }
        g.outline(x,y,w,h-2,over?theme.accent:theme.hover);
        label(g,ref.name(),x+5,y+h-14,w-56,theme.text);
        label(g,"Open  >",x+w-44,y+h-14,41,theme.blue);
    }
    private void drawImage(GuiGraphicsExtractor g) {
        int x=10,y=30,w=width-20,h=height-40;
        g.fill(4,4,width-4,height-4,theme.panel);
        g.outline(4,4,width-8,height-8,theme.hover);
        button(g,"< Back",10,9,47,16,theme.key,theme.ink,this::previous);
        label(g,enlarged.name(),63,13,width-153,theme.text);
        button(g,"-",width-83,9,18,16,theme.key,theme.ink,()->zoom=Math.max(1,zoom-1));
        label(g,zoom==1?"Fit":zoom+"x",width-57,13,26,theme.accent);
        button(g,"+",width-28,9,18,16,theme.key,theme.ink,()->zoom=Math.min(4,zoom+1));
        var entry=media.load(enlarged,true);
        if(entry!=null && entry.ready()) {
            int dx=(int)(Math.clamp((double)(g.mouseX()-x)/w,0,1)*w*(zoom-1));
            int dy=(int)(Math.clamp((double)(g.mouseY()-y)/h,0,1)*h*(zoom-1));
            g.enableScissor(x,y,x+w,y+h);
            entry.draw(g,x-dx,y-dy,w*zoom,h*zoom);
            g.disableScissor();
            hits.add(new Hit(x,y,w,h,()->zoom=zoom==1?2:1));
        } else if (entry!=null && entry.failed) {
            textCenter(g,"Image unavailable. Check the file or format.");
            button(g,"Retry",left,top+42,54,16,theme.key,theme.ink,()->media.retry(enlarged));
        } else textCenter(g,"Loading image...");
    }
    private void links(FormattedCharSequence seq,int x,int y) {
        int[] cursor={x};
        seq.accept((idx,style,cp)->{
            int w=font.width(FormattedCharSequence.codepoint(cp,style));
            if (style.getClickEvent() instanceof ClickEvent.OpenUrl link)
                hits.add(new Hit(cursor[0],y,w,messageSpacing(),()->ConfirmLinkScreen.confirmLinkNow(this,link.uri(),false)));
            if (!ws.remote() && style.getClickEvent() instanceof ClickEvent.OpenFile link) {
                var image=ChatImage.local(link.path(),ws.cwd());
                if (image!=null) hits.add(new Hit(cursor[0],y,w,messageSpacing(),()->openImage(image)));
            }
            cursor[0]+=w;
            return true;
        });
    }
    private InlineApproval approval;
    private List<FormattedCharSequence> approvalLines=List.of();
    private int approvalOffset,approvalLimit,approvalTop,approvalCap;
    private int approvalLayout() {
        if (approval==null || !approval.valid(ws)) {
            approval=InlineApproval.current(ws);
            if(approval==null) return bottom;
            approvalOffset=0;
            approvalLines=font.split(Component.literal(approval.details()),right-left-18);
        }
        approvalCap=Math.min(approvalLines.size(),Math.clamp((bottom-top-58)/11,1,7));
        approvalLimit=Math.max(0,approvalLines.size()-approvalCap);
        approvalOffset=Math.clamp(approvalOffset,0,approvalLimit);
        approvalTop=bottom-37-approvalCap*11;
        return approvalTop-3;
    }
    private void drawApproval(GuiGraphicsExtractor g) {
        var current=approval;
        if(current==null) return;
        int y=approvalTop;
        g.fill(left,y,right,bottom-1,theme.side);
        g.fill(left,y,left+2,bottom-1,theme.warning);
        boolean reviewed=approvalOffset==approvalLimit;
        String suffix=approvalLimit>0?"  "+(approvalOffset+1)+"-"+(approvalOffset+approvalCap)+"/"+approvalLines.size():"";
        label(g,"Approval"+suffix,left+6,y+4,right-left-69,theme.warning);
        button(g,"Details",right-51,y+1,48,13,theme.panel,theme.blue,()->{
            if(current.valid(ws)) go("Request",current.id());
        });
        for(int i=0;i<approvalCap;i++) g.text(font,approvalLines.get(approvalOffset+i),left+6,y+16+11*i,theme.text,false);
        scrollbar(g,right-4,y+15,approvalCap*11,approvalOffset,approvalCap,approvalLimit);
        int x=left+5;
        if(current.decline()) {
            button(g,"Decline",x,bottom-20,50,16,theme.panel,theme.danger,()->current.reply(ws,false));
            x+=54;
        }
        if(current.approve()) {
            if(reviewed) button(g,"Approve once",x,bottom-20,Math.min(right-x-3,88),16,theme.primary,theme.onPrimary,()->current.reply(ws,true));
            else button(g,"Read more",right-67,bottom-20,63,16,theme.panel,theme.warning,
                    ()->approvalOffset=Math.min(approvalLimit,approvalOffset+approvalCap));
        }
    }

    private void drawControls(GuiGraphicsExtractor g) {
        int w=right-left,y=base-(classic()?26:21);
        String state=ws.busy()?"Working  "+ws.lastTool():Panels.pretty(ws.mode());
        if ("plan".equals(ws.interaction())) state="Plan  /  "+state;
        String usage=panels.usage();
        if (!usage.isEmpty()) state=usage+"   "+state;
        if (ws.readOnly()) state="Read-only agent transcript";
        if (!classic() && !usage.isBlank() && ws.requests.isEmpty() && ws.error.isBlank() &&
                !ws.locked() && ws.uploads==0 && System.currentTimeMillis()>=toastUntil && font.width(state)<w-72) {
            int pct=panels.usagePercent();
            for(int i=0;i<10;i++) g.fill(right-51+i*5,bottom+3,right-47+i*5,bottom+9,
                    i*10<pct?(pct>=90?theme.warning:theme.accent):theme.hover);
        }
        boolean singleApproval=approval!=null && approval.valid(ws) && ws.requests.size()==1;
        if (singleApproval && ws.error.isBlank()) state(g,bottom,"Only this request  /  "+ws.requests.size()+" pending");
        else if (!ws.requests.isEmpty() && ws.error.isBlank())
            button(g,"Review requests ("+ws.requests.size()+")",left,bottom,w,12,theme.light?0xffffe2a8:0xff493821,theme.warning,()->go("Requests"));
        else if (ws.selected()!=null && !ws.index.asleep(ws.selected()) && !ws.selected().attention().isEmpty() && ws.error.isEmpty())
            button(g,ws.selected().reason()+"  /  Review",left,bottom,w,12,theme.light?0xffffe2a8:0xff493821,theme.warning,
                    ()->go(ws.selected().reason().startsWith("Plan")?"Plan":"Activity"));
        else state(g,bottom,state);
        if (ws.readOnly()) {
            button(g,"< Parent",left,y,70,15,theme.selected,theme.accent,()->select(ws.threads.get(ws.selected().parent())));
            button(g,"Files",right-43,y,43,15,theme.side,theme.blue,()->panels.files(ws.key()));
            return;
        }
        drawComposerBar(g,y,w);
    }
    private void drawComposerBar(GuiGraphicsExtractor g,int y,int w) {
        boolean busy=ws.busy();
        int size=w<215?16:19;
        int gap=w<215?2:4;
        int sendWidth=w<215?36:w<250?46:61;
        int stopWidth=w<215?30:38;
        int sendX=right-sendWidth;
        int stopX=sendX-gap-stopWidth;
        int modelX=left+3*(size+2)-2+gap;
        int modelWidth=(busy?stopX:sendX)-gap-modelX;
        y+=(19-size)/2;

        int attached=ws.files(ws.key()).size();
        iconButton(g,left,y,size,6,0xfffcfffb,attached>0?"Files ("+attached+")":"Attach files",()->panels.files(ws.key()));
        if(attached>0) {
            String count=attached>9?"9+":Integer.toString(attached);
            int x=left+size-font.width(count);
            g.fill(x-1,y+size-9,left+size+1,y+size+1,theme.primary);
            g.text(font,count,x,y+size-8,theme.onPrimary,false);
        }
        requestsShortcut(g,left+size+2,y,size);
        iconButton(g,left+2*(size+2),y,size,5,0xff82c6fc,"Settings  /  F6",this::settings);

        String model=str(ws.model,"model");
        String arrow="  v";
        String name=fit(model.isBlank()?"Models":model,modelWidth-4-font.width(arrow));
        button(g,name+arrow,modelX,y,modelWidth,size,theme.key,theme.ink,()->go("Models"));
        if(g.mouseX()>=modelX && g.mouseX()<modelX+modelWidth && g.mouseY()>=y && g.mouseY()<y+size)
            g.setTooltipForNextFrame(Component.literal("Models and reasoning"+(model.isBlank()?"":"  /  "+model)),g.mouseX(),g.mouseY());
        if(busy) button(g,"Stop",stopX,y,stopWidth,size,0xff883448,0xfffff1f0,ws::stop);
        button(g,busy?"Queue":sendWidth>50?"Send  >":"Send",sendX,y,sendWidth,size,theme.primary,theme.onPrimary,this::submit);
    }
}
