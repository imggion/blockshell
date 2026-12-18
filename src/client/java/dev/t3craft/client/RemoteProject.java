package dev.t3craft.client;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Remote catalog inspection is never a local thread creation or a local filesystem operation. */
final class RemoteProject extends Dashboard {
    private final String key;
    private String feedback="";
    private boolean paired;
    private ConnectCatalog snapshot;
    private ConnectCatalog.Server host;
    private Workspace.Project project;
    RemoteProject(TerminalScreen ui,Workspace.Project p) {super(ui,"T3 Connect");key=p.id();}
    @Override void refresh() {
        if(snapshot!=null) ui.ws.refreshCatalog(true);
        feedback="";
        reset();
    }
    static String threadLink(String env,String thread) {
        if(!ConnectCatalog.uuid(env) || !ConnectCatalog.uuid(thread)) throw new IllegalArgumentException();
        return "t3code://threads/"+env+"/"+thread;
    }
    private void launch(ConnectCatalog.ThreadInfo thread) {
        if(ui.ws.connected!=snapshot || !host.threads(project).contains(thread)) return;
        String link=threadLink(host.id(),thread.id());
        ui.ws.async(()->new ProcessBuilder("/usr/bin/open","-a","T3 Code (Nightly)",link).start().waitFor(),
            rc->feedback=rc==0?"Opened in T3 Code":"Could not open T3 Code",()->feedback="Could not open T3 Code");
    }
    @Override void header(GuiGraphicsExtractor g) {
        if(snapshot!=ui.ws.connected) {
            snapshot=ui.ws.connected;host=null;project=null;
            for(var h:snapshot.servers()) for(var p:h.projects()) if(key.equals(p.id())) {host=h;project=p;}
            paired=host!=null && RelaySession.paired(host.id());
            reset();
        }
        if(project==null) return;
        new TerminalArt(g).server(x+1,y+23,t.ink,t.accent);
        label(g,host.name(),x+17,y+24,w-126,t.ink);
        button(g,"Copy path",x+w-69,y+20,69,false,()->{ui.copy(project.cwd());feedback="Path copied";});
        String hint=ui.ws.catalogStatus.isBlank()?feedback:ui.ws.catalogStatus;
        if(!hint.isBlank()) label(g,hint,x+86,y+4,w-165,t.ink);
    }
    @Override void content() {
        if(project==null) {line("Project unavailable. Go back to the catalog.",t.warning);return;}
        gap(5);
        add(22,(g,py)->{
            ProjectBadge.draw(g,font,ui.media,project,x+4,py,18,t.light);
            label(g,project.display(),x+29,py+5,w-34,t.text);
        });
        wrap(project.cwd(),t.muted);
        String time=DateTimeFormatter.ofPattern("MMM d, HH:mm",Locale.US).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(host.at()));
        line("Desktop snapshot  /  "+time,t.blue);
        gap(6);
        if(paired) {
            action("New thread on "+host.name(),()->ui.openRemote(host,project,""));
            action("All live threads",()->ui.switchServer(host.id(),host.name(),"",""));
        } else action("Pair "+host.name()+" in Servers",()->{ui.previous();ui.openDashboard(new ServerBrowser(ui,host.id()));});
        gap(6);
        line(paired?"Recent threads  /  Open in Minecraft":"Recent threads  /  Open in T3 Code",t.accent);
        var threads=host.threads(project);
        if(threads.isEmpty()) line("No recent threads in this snapshot.",t.muted);
        for(var thread:threads) action(thread.title().isBlank()?"Untitled":thread.title(),()->{
            if(paired) ui.openRemote(host,project,thread.id());else launch(thread);
        });
        gap(5);
        if(!paired) wrap("Pair this server to read and write here. Your local draft stays on this Mac.",t.muted);
    }
}
