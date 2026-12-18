package dev.t3craft.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.t3craft.T3Craft;
import com.google.gson.*;
import static dev.t3craft.client.T3Connection.*;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public final class TerminalGameTest implements FabricClientGameTest {
    private static void shell(Workspace w,JsonObject c) {
        ProjectionChecks.chunk(w,"1",obj("kind","thread.updated","thread",c));
    }
    static void click(TerminalScreen s,int x,int y) {
        if (!s.mouseClicked(new MouseButtonEvent(x,y,new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT,0)),false)) throw new AssertionError("Click missed");
    }
    static void check(boolean ok,String msg) { if (!ok) throw new AssertionError(msg); }

    @Override public void runTest(ClientGameTestContext ctx) {
        ProjectionChecks.run();
        SidebarChecks.run();
        InteractionChecks.run();
        DashboardChecks.totals();
        try(var world=ctx.worldBuilder().create()) {
            world.getConnection().waitForChunksDownload();
            var server=world.getServer();
            server.runCommand("gamemode creative @a");
            server.runCommand("fill -6 99 -6 6 99 6 minecraft:grass_block");
            server.runCommand("fill -3 100 -3 3 104 3 minecraft:air");
            server.runCommand("tp @a 0.5 100 -1.5 0 24");
            server.runCommand("item replace entity @a weapon.mainhand with t3craft:terminal");
            BlockPos pos=new BlockPos(0,100,0);
            ctx.waitFor(mc -> mc.player.getMainHandItem().is(T3Craft.TERMINAL.asItem()));
            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atBottomCenterOf(pos),Direction.UP,pos.below(),false)));
            ctx.waitFor(mc -> mc.level.getBlockState(pos).is(T3Craft.TERMINAL));
            server.waitFor(s -> s.overworld().getBlockState(pos).is(T3Craft.TERMINAL));
            server.runCommand("item replace entity @a weapon.mainhand with minecraft:air");
            ctx.waitFor(mc -> mc.player.getMainHandItem().isEmpty());
            world.getConnection().waitForChunksRender();
            ctx.waitTicks(10);
            ctx.runOnClient(mc->mc.gui.hud.getChat().clearMessages(false));
            ctx.takeScreenshot("desk");
            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false)));
            ctx.waitForScreen(TerminalScreen.class);
            String fixture=System.getProperty("t3craft.sandbox");
            if (fixture!=null) {
                var base=java.nio.file.Path.of(fixture);
                ctx.waitTicks(8);
                ctx.runOnClient(mc -> {
                    Workspace w=((TerminalScreen)mc.gui.screen()).ws;
                    w.wire.close(); w.disconnected();
                    w.wire=new T3Connection(13778,base.resolve("session"),m->mc.execute(()->w.receive(m)),
                            e->mc.execute(()->{throw new AssertionError(e);}));
                    w.wire.connect();
                });
                ctx.waitFor(mc -> ((TerminalScreen)mc.gui.screen()).ws.loaded);
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    screen.select(screen.ws.project,"");
                    screen.onFilesDrop(java.util.List.of(base.resolve("test.png")));
                    check(screen.page.equals("Edit"),"Upload did not require a confirmation");
                });
                ctx.waitTicks(4);
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    click(screen,screen.width-56,screen.height-26);
                    check(screen.page.equals("Files"),"Upload confirmation failed");
                });
                ctx.waitFor(mc -> ((TerminalScreen)mc.gui.screen()).ws.uploads==0);
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    check(screen.ws.files(screen.ws.key()).size()==1,"Upload missing "+screen.ws.error);
                    click(screen,screen.width/4+32,87);
                    check(screen.page.equals("Preview"),"File preview panel missing");
                });
                ctx.waitFor(mc -> ((TerminalScreen)mc.gui.screen()).panels.hasImage());
                ctx.waitTicks(4);
                ctx.takeScreenshot("attachment");
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    check(screen.panels.hasImage(),"No attachment image");
                    screen.ws.wire.close();
                    screen.onClose();
                });
                return;
            }
            String liveThread=System.getProperty("t3craft.liveReadTest");
            if (liveThread!=null) {
                ctx.waitFor(mc -> ((TerminalScreen)mc.gui.screen()).ws.online);
                ctx.runOnClient(mc -> {
                    Workspace w=((TerminalScreen)mc.gui.screen()).ws;
                    var chat=w.threads.get(liveThread);
                    if (chat==null) throw new AssertionError("Missing chat in live list");
                    w.select(chat.project(),chat.id());
                });
                ctx.waitFor(mc -> !((TerminalScreen)mc.gui.screen()).ws.messages.isEmpty());
                ctx.waitFor(mc -> !((TerminalScreen)mc.gui.screen()).ws.models.isEmpty());
                ctx.runOnClient(mc -> {
                    Workspace w=((TerminalScreen)mc.gui.screen()).ws;
                    check(w.models.size()>2,"Provider catalog missing");
                    int visible=w.index.lists.values().stream().mapToInt(java.util.List::size).sum();
                    check(visible==w.threads.values().stream().filter(c->!c.agent() && w.projects.containsKey(c.project())).count(),"Sidebar count mismatch");
                    System.out.println("Local sidebar (active / snoozed / settled) "+w.index.lists.values().stream().map(java.util.List::size).toList());
                    check(!w.checks.isEmpty(),"Missing live checkpoints");
                });
                // This conversation grows over time. An earlier agent can fall outside the bounded snapshot.
                for (int page=0;page<6;page++) {
                    int n=page;
                    boolean[] requested={false};
                    ctx.runOnClient(mc -> {
                        var s=(TerminalScreen)mc.gui.screen();
                        var w=s.ws;
                        check(w.error.isBlank(),"Live history failed");
                        System.out.printf("History %d: entries=%d, agents=%d, visible agents=%d, more=%b%n",
                                n,w.messages.size(),w.agents.size(),s.panels.agentCount(),!w.cursor.isEmpty());
                        if (!w.cursor.isEmpty() && (n==0 || w.agents.isEmpty())) {
                            w.history();requested[0]=true;
                        }
                    });
                    if (!requested[0]) break;
                    ctx.waitFor(mc -> !((TerminalScreen)mc.gui.screen()).ws.loadingHistory);
                }
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    Workspace w=screen.ws;
                    check(w.error.isBlank(),"Live history failed");
                    check(screen.panels.agentCount()>0,"Missing live agent after loading earlier pages");
                    System.out.printf("Live read: %d models, %d agents, %d checkpoints, %d messages%n",
                            w.models.size(),w.agents.size(),w.checks.size(),w.messages.size());
                });
                ctx.waitTicks(8);
                // Verify signed URLs from the paired service, without changing T3 state.
                var iconSet=new java.util.ArrayList<ChatImage>();
                ctx.runOnClient(mc -> {
                    var s=(TerminalScreen)mc.gui.screen();
                    for(var project:s.ws.projects.values()) if(project.icon().size()==0) iconSet.add(ChatImage.icon(project));
                    for(var files:s.ws.attachments.values()) for(var f:files.asList()) {
                        var ref=ChatImage.attachment(f.getAsJsonObject());
                        if(ref!=null && ref.name().equals("image.png")) iconSet.add(ref);
                    }
                });
                ctx.waitFor(mc -> {
                    var s=(TerminalScreen)mc.gui.screen();
                    for(var image:iconSet) {
                        var entry=s.media.load(image,false);
                        if(entry==null || (!entry.ready() && !entry.failed)) return false;
                    }
                    return true;
                });
                ctx.runOnClient(mc -> {
                    var s=(TerminalScreen)mc.gui.screen();
                    long icons=iconSet.stream().filter(r->r.kind()==ChatImage.Kind.ICON && s.media.load(r,false).ready()).count();
                    long pictures=iconSet.stream().filter(r->r.kind()==ChatImage.Kind.ATTACHMENT && s.media.load(r,false).ready()).count();
                    System.out.printf("Native assets: %d project icons, %d chat images%n",icons,pictures);
                    check(icons>=1,"No signed project icon loaded");
                    check(pictures>=1,"Missing real screenshot");
                    click(s,Math.clamp(s.width/4,84,182)+4,40);
                    check(s.page.equals("New thread"),"Live picker was not opened");
                });
                ctx.waitTicks(4);
                ctx.getInput().setCursorPos(4,4);
                ctx.waitTicks(2);
                ctx.waitFor(mc->!((TerminalScreen)mc.gui.screen()).ws.connected.servers().isEmpty());
                ctx.waitFor(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    for(var host:s.ws.connected.servers()) for(var p:host.projects()) {
                        if(!s.ws.connected.icons().containsKey(p.id())) continue;
                        var icon=s.media.load(ChatImage.icon(p),false);
                        if(icon==null || !icon.ready() && !icon.failed) return false;
                    }
                    return true;
                });
                ctx.waitTicks(4);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    int icons=0,count=0;
                    for(var host:s.ws.connected.servers()) for(var p:host.projects()) {
                        ++count;
                        check(!s.ws.projects.containsKey(p.id()),"Foreign project in local dispatcher");
                        if(s.ws.connected.icons().containsKey(p.id()) && s.media.load(ChatImage.icon(p),false).ready()) ++icons;
                    }
                    System.out.printf("T3 Connect: %d hosts, %d remote, %d combined, %d/%d images%n",s.ws.connected.servers().size(),count,
                            s.pickerRows().size(),icons,s.ws.connected.icons().size());
                    check(count>0 && s.pickerRows().size()==count+s.ws.projects.size(),"Wrong combined project count");
                });
                ctx.takeScreenshot("connect-all");
                ctx.getInput().pressKey(InputConstants.KEY_TAB);
                ctx.waitTicks(2);
                ctx.getInput().pressKey(InputConstants.KEY_TAB);
                ctx.waitTicks(3);
                ctx.takeScreenshot("connect-host");
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    check(s.pickerRows().equals(s.ws.connected.servers().getFirst().projects()),"Wrong server filter");
                });
                ctx.getInput().pressKey(InputConstants.KEY_RETURN);
                ctx.waitTicks(4);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    check(s.page.equals("T3 Connect") && s.ws.thread.equals(liveThread) && !s.ws.locked(),"Remote selection changed local chat");
                });
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitTicks(3);
                ctx.getInput().pressKey(InputConstants.KEY_TAB);
                ctx.waitTicks(4);
                ctx.takeScreenshot("connect-next");
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitTicks(3);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    click(s,Math.clamp(s.width/4,84,182),s.sideEnd()+10);
                    check(s.page.equals("Usage"),"Usage footer");
                });
                ctx.waitFor(mc->((TerminalScreen)mc.gui.screen()).usagePanel.ready());
                ctx.waitTicks(4);
                ctx.takeScreenshot("limits");
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    var u=s.usagePanel;
                    click(s,u.x+56,u.y+26);
                });
                ctx.waitFor(mc->((TerminalScreen)mc.gui.screen()).usagePanel.report!=null);
                ctx.waitTicks(3);
                ctx.takeScreenshot("tokens");
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    var u=s.usagePanel;
                    check(u.report.all.tokens()>0 && u.report.all.sessions>0 && u.report.all.cost>0,"Empty live usage");
                    System.out.printf("Local usage: %d providers, %d sessions, %d periods%n",u.report.providers.size(),u.report.all.sessions,u.report.periods.length);
                    click(s,u.x+16,u.y+26);
                });
                ctx.waitTicks(3);
                ctx.takeScreenshot("cost");
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    var u=s.usagePanel;
                    click(s,u.x+u.w-((Math.min(48,(u.w-135)/4))*4)+6,u.y+28);
                });
                ctx.waitFor(mc->{
                    var r=((TerminalScreen)mc.gui.screen()).usagePanel.report;
                    return r!=null && r.periods.length==24;
                });
                ctx.waitTicks(3);
                ctx.takeScreenshot("hourly");
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitTicks(3);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    click(s,21+(Math.clamp(s.width/4,84,182)-22)/3,s.sideEnd()+10);
                    check(s.page.equals("Pull requests"),"PR footer");
                });
                ctx.waitFor(mc->((TerminalScreen)mc.gui.screen()).pulls.loadedStats()>0);
                ctx.waitTicks(4);
                ctx.takeScreenshot("prs");
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    var p=s.pulls;
                    System.out.printf("Local PRs: %d entries, %d stats%n",p.loadedEntries(),p.loadedStats());
                    click(s,p.x+55,p.top+23);
                    check(p.selected!=null,"Missing live pull request");
                });
                ctx.waitFor(mc->{
                    var p=((TerminalScreen)mc.gui.screen()).pulls;
                    return p.detail!=null && p.activity!=null;
                });
                ctx.waitTicks(3);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    click(s,s.pulls.x+90,s.pulls.y+27);
                });
                ctx.waitTicks(3);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    click(s,s.pulls.x+145,s.pulls.y+27);
                });
                ctx.waitFor(mc->((TerminalScreen)mc.gui.screen()).pulls.diff!=null);
                ctx.waitTicks(4);
                ctx.runOnClient(mc->{
                    var s=(TerminalScreen)mc.gui.screen();
                    check(s.pulls.diff.has("patch") && !s.ws.locked(),"Missing diff or unexpected write");
                });
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitTicks(3);
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitTicks(3);
                ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).page.equals("Chat"),"Dashboard did not restore chat"));
                ctx.getInput().scroll(4);
                ctx.waitTicks(3);
                ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
                ctx.waitFor(mc -> mc.gui.screen()==null);
                return;
            }
            ctx.waitTicks(12);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                if (screen.isPauseScreen()) throw new AssertionError("Terminal paused the game");
                // Exercise the same reducer as the socket, without credentials or real project data.
                Workspace w=screen.ws;
                w.wire.close();
                w.receive(JsonParser.parseString("""
                    {"_tag":"Chunk","requestId":"1","values":[
                      {"kind":"snapshot","snapshot":{"projects":[{"id":"demo","title":"t3craft"},{"id":"two","title":"website"}],
                        "threads":[{"id":"t","title":"Terminal block","projectId":"demo","status":"completed","runtimeMode":"approval-required",
                          "modelSelection":{"instanceId":"codex","model":"gpt-6.3-astra"}},
                          {"id":"u","title":"New textures","projectId":"demo","status":"running"}]}},
                      {"kind":"snapshot","snapshot":{"threads":[],"projects":[]},"resolvedRepositoryIdentityRoots":[]}
                    ]}
                    """).getAsJsonObject());
                if (w.threads.size()!=2 || w.projects.size()!=2) throw new AssertionError("Lost threads");
                var parent=w.threads.get("t");
                var agent=obj("id","child","projectId","demo","title","Model review","status","running",
                        "lineage",obj("relationshipToParent","subagent","parentThreadId","t"));
                shell(w,agent);
                var a=obj("id","native","origin","provider_native","title","Model review","status","running","childThreadId","child",
                        "model","Claude","prompt","Check the desk geometry and monitor alignment.","progress","Reviewing the keyboard and desk legs.","runId","r");
                w.event("subagent.updated",a);
                w.event("subagent.updated",obj("id","task","title","Texture check","status","completed","origin","app_owned",
                        "progress","Verified 16 x 16 pixel textures.","result","Passed","runId","r"));
                check(screen.panels.agentCount()==2,"Duplicate or missing children");
                check(screen.panels.tree().get(1).id().equals("child"),"Child not under parent");
                check(parent.model().equals(w.model),"Unexpected model");
                w.drafts.put("t","Preserve me");
                screen.select(w.threads.get("child"));
                check(w.readOnly(),"Native transcript writable");
                screen.select(parent);
                check(((MultiLineEditBox)screen.children().getFirst()).getValue().equals("Preserve me"),"Lost draft");
                var moved=obj("id","t","projectId","two","modelSelection",obj("instanceId","codex","model","new-model"));
                shell(w,moved);
                check(w.project.equals("two") && str(w.model,"model").equals("new-model"),"Stale model or project");
                shell(w,obj("id","t","projectId","demo","modelSelection",parent.model(),"title",parent.title(),"runtimeMode",parent.mode(),"status","completed"));
                w.drafts.remove("t");screen.select(w.selected());
                w.loaded=true;
                w.messages.put("1",new Workspace.Message("1","user","How do I open the Terminal?",false));
                w.messages.put("2",new Workspace.Message("2","assistant","Right-click the desk to open chat.\n\n```java\nvar game = Minecraft.getInstance();\ngame.gui.setScreen(new TerminalScreen(pos));\n```\n\nPress `Esc` to return to the game.",false));
                w.event("subagent.updated",a);
                w.event("subagent.updated",obj("id","task","title","Texture check","status","completed","origin","app_owned",
                        "progress","Verified 16 x 16 pixel textures.","result","Passed","runId","r"));
                w.event("run.updated",obj("id","r","ordinal",3,"status","running"));
                w.event("provider-thread.updated",obj("id","p","contextUsage",obj("usedTokens",25000,"maxTokens",100000)));
                w.event("turn-item.updated",obj("id","tool","type","command_execution","title","Run tests","input","./gradlew build","exitCode",0,"output","BUILD SUCCESSFUL","status","completed"));
                w.revision++;
                shell(w,obj("id","later","title","New recipe","projectId","demo","status","idle",
                        "snoozedUntil",java.time.Instant.now().plusSeconds(3*86400).toString()));
                for (int i=0;i<134;i++) shell(w,obj("id","done-"+i,"title","Build "+i,"projectId","two",
                        "status","completed","settledOverride","settled","settledAt","2026-03-01T10:00:00Z"));
            });
            ctx.waitTicks(4);
            ctx.takeScreenshot("terminal");
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,32,screen.sideEnd()-24);
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("sidebar");
            ComposerChecks.exercise(ctx);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                screen.home("More");
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,screen.width/4+32,74);
                check(screen.page.equals("Settings"),"Missing appearance settings");
                check(screen.theme==TerminalTheme.QUARTZ,"Default theme");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("settings");
            for (var t:TerminalTheme.values()) {
                if(t!=TerminalTheme.QUARTZ) ctx.getInput().pressKey(InputConstants.KEY_F6);
                ctx.waitTicks(2);
                ctx.runOnClient(mc -> {
                    var screen=(TerminalScreen)mc.gui.screen();
                    check(screen.page.equals("Settings"),"Cannot open settings from "+screen.theme);
                    int i=t.ordinal(),w=Math.min(screen.width-20,364);
                    click(screen,(screen.width-w)/2+25+i%2*((w-24)/2+4),(screen.height-210)/2+40+i/2*39);
                    check(screen.page.equals("Chat") && screen.theme==t && TerminalTheme.load()==t,"Theme did not apply "+t);
                    check("t".equals(screen.ws.thread) && screen.ws.loaded && screen.ws.messages.size()==2,"Theme lost conversation");
                });
                ctx.waitTicks(3);
                ctx.takeScreenshot("theme-"+t.name().toLowerCase(java.util.Locale.ROOT));
            }
            ctx.getInput().typeChars("draft");
            ctx.getInput().pressKey(InputConstants.KEY_F6);
            ctx.getInput().pressKey(InputConstants.KEY_RIGHT);
            ctx.getInput().pressKey(InputConstants.KEY_RETURN);
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                check(s.theme==TerminalTheme.QUARTZ && TerminalTheme.load()==s.theme,"Keyboard theme switching");
                var box=(MultiLineEditBox)s.children().getFirst();
                check(box.getValue().equals("draft") && !s.ws.locked(),"Theme switch lost or sent a draft");
                box.setValue("");
                click(s,21,s.sideEnd()+10);
                check(s.page.equals("Settings"),"Missing settings shortcut");
            });
            ctx.getInput().pressKey(InputConstants.KEY_RIGHT);
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                check(s.theme==TerminalTheme.QUARTZ && s.page.equals("Chat"),"Escape changed the theme");
            });
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,32,screen.sideEnd()-7);
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                screen.mouseScrolled(36,screen.sideEnd()-25,0,-1);
                var w=screen.ws;
                check(w.index.rows(ThreadPlacement.Section.SETTLED).size()==134,"Settled count");
                check(w.index.rows(ThreadPlacement.Section.ACTIVE).size()==2,"Active count");
                check(w.index.rows(ThreadPlacement.Section.SNOOZED).size()==1,"Snoozed count");
                screen.mouseClicked(new MouseButtonEvent(35,70,new MouseButtonInfo(InputConstants.MOUSE_BUTTON_RIGHT,0)),false);
                check(screen.page.equals("Organize") && screen.target.equals("t"),"Wrong right-click target");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("organize");
            ctx.runOnClient(mc -> ((TerminalScreen)mc.gui.screen()).home("Agents"));
            ctx.waitTicks(3);
            ctx.takeScreenshot("agents");
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,screen.width/4+32,74);
                check(screen.page.equals("Agent"),"Agent details did not open");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("agent");
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                var w=screen.ws;
                w.event("runtime-request.updated",obj("id","q","status","pending","kind","user_input","responseCapability",obj("type","live")));
                w.event("turn-item.updated",JsonParser.parseString("""
                   {"id":"ask","type":"user_input_request","requestId":"q","questions":[
                   {"id":"style","question":"Which material should the desk use?","header":"Desk material",
                    "options":[{"label":"Oak","description":"Light wood"},{"label":"Spruce","description":"Dark wood"}]}]}
                   """).getAsJsonObject());
                screen.home("Requests");
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,screen.width/4+32,74);
                check(screen.page.equals("Request"),"Missing request panel");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("question");
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                click(screen,screen.width/4+32,113);
            });
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                screen.ws.event("runtime-request.updated",obj("id","q","status","resolved"));
                screen.ws.respond("q",obj("decision","accept"));
                check(!screen.ws.locked(),"Responded to an expired request");
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> check(((TerminalScreen)mc.gui.screen()).page.equals("Chat"),"Request still visible"));
            ctx.getInput().setCursorPos(4,4);
            // Use this test world's own screenshot as a real local Markdown image.
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                var w=screen.ws;
                var dir=java.nio.file.Path.of("").toAbsolutePath();
                check(java.nio.file.Files.isRegularFile(dir.resolve("screenshots/0000_desk.png")),"Missing screenshot fixture");
                ProjectionChecks.chunk(w,"1",obj("kind","project.updated","project",obj("id","demo","title","t3craft",
                        "workspaceRoot",dir.toString(),"projectIcon",obj("kind","monogram","text","T3","color","rose"))));
                w.messages.clear();
                w.event("message.updated",obj("id","shot","role","assistant","text","[Terminal screenshot](screenshots/0000_desk.png)"));
            });
            ctx.waitTicks(12);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                var image=ChatImage.local("screenshots/0000_desk.png",s.ws.cwd());
                check(image!=null && s.media.load(image,false).ready(),"Failed to decode local screenshot");
            });
            ctx.takeScreenshot("inline-image");
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                click(s,s.width/4+68,119);
                check(s.page.equals("Image"),"Thumbnail did not open");
            });
            ctx.waitTicks(9);
            ctx.takeScreenshot("expanded-image");
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                var w=s.ws;
                check(s.page.equals("Chat"),"Did not return from screenshot");
                w.messages.clear();
                w.event("message.updated",obj("id","demo","role","assistant","text","I can run the client tests now."));
                w.event("runtime-request.updated",obj("id","ok","status","pending","kind","approval","responseCapability",obj("type","live")));
                w.event("turn-item.updated",obj("id","ask","type","approval_request","requestId","ok",
                        "title","Run client tests?","prompt","./gradlew runClientGameTest",
                        "options",JsonParser.parseString("[{\"decision\":\"accept\",\"label\":\"Approve once\"},{\"decision\":\"decline\",\"label\":\"Decline\"}]")));
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("inline-approval");
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                var w=s.ws;
                int bottom=s.height-(s.height<300?75:93);
                click(s,s.width/4+112,bottom-12);
                check(w.locked() && s.page.equals("Chat"),"Inline approval did not submit from chat");
                w.receive(obj("_tag","Exit","requestId",w.action,"exit",obj("_tag","Success","value",obj())));
                check(!w.canRespond("ok"),"Duplicate approval allowed");
                w.event("runtime-request.updated",obj("id","ok","status","resolved"));
                w.event("runtime-request.updated",obj("id","long","status","pending","kind","approval","responseCapability",obj("type","live")));
                w.event("turn-item.updated",obj("id","long-ask","type","approval_request","requestId","long",
                        "title","Check each file?","prompt","git diff -- README.md\n".repeat(12)));
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                var w=s.ws;
                click(s,s.width-49,s.height-(s.height<300?75:93)-12);
                check(!w.locked() && w.canRespond("long") && s.page.equals("Chat"),"Paging sent a response");
            });
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                var w=s.ws;
                w.event("runtime-request.updated",obj("id","long","status","resolved"));
                String[] ids={"demo","two","scratch","studio","notes","tools","models","assets","engine"};
                String[] titles={"t3craft","website","No project","Studio","Notes","Tools","Models","Assets","Engine"};
                for(int i=0;i<ids.length;i++) {
                    var icon=switch(i) {
                        case 0 -> obj("kind","monogram","text","T3","color","rose");
                        case 1 -> obj("kind","lucide","name","globe-2","color","green");
                        case 2 -> obj("kind","lucide","name","message-square-dashed","color","gray");
                        case 3 -> obj("kind","lucide","name","folder","color","amber");
                        default -> obj("kind","monogram","text",titles[i].substring(0,2).toUpperCase(java.util.Locale.ROOT),"color",i%2==0?"blue":"violet");
                    };
                    ProjectionChecks.chunk(w,"1",obj("kind","project.updated","project",obj("id",ids[i],"title",titles[i],
                            "workspaceRoot","/projects/"+(i==0?"t3craft":ids[i]),"projectIcon",icon)));
                }
                ((MultiLineEditBox)s.children().getFirst()).setValue("Keep my draft");
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                click(s,Math.clamp(s.width/4,84,182)+4,40);
                check(s.page.equals("New thread"),"New thread skipped project picker");
            });
            ctx.waitTicks(3);
            ctx.takeScreenshot("project-picker");
            ctx.getInput().typeChars("web");
            ctx.waitTicks(3);
            ctx.takeScreenshot("project-search");
            ctx.getInput().pressKey(InputConstants.KEY_RETURN);
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> {
                var s=(TerminalScreen)mc.gui.screen();
                check(s.ws.project.equals("two") && s.ws.thread.isBlank() && !s.ws.locked(),"Wrong project or launched before sending");
                check("Keep my draft".equals(s.ws.drafts.get("t")),"Picker lost old draft");
                s.select("demo","t");s.ws.loaded=true;
                ((MultiLineEditBox)s.children().getFirst()).setValue("");
            });
            ctx.waitTicks(2);
            DashboardChecks.exercise(ctx);
            ConnectChecks.exercise(ctx);
            RemoteChecks.exercise(ctx,pos);
            ctx.getInput().typeChars("first");
            // Fabric's synthetic key presses on SDL carry zero modifiers, even with holdShift().
            ctx.runOnClient(mc -> mc.gui.screen().keyPressed(new net.minecraft.client.input.KeyEvent(
                    InputConstants.KEY_RETURN, InputConstants.KEYCODE_RETURN, InputConstants.MOD_SHIFT, false)));
            ctx.getInput().typeChars("second");
            ctx.waitTicks(2);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                var input=(MultiLineEditBox)screen.children().getFirst();
                if (!input.getValue().equals("first\nsecond")) throw new AssertionError("Multiline input: "+input.getValue());
            });
            ctx.getInput().pressKey(InputConstants.KEY_RETURN);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                if (!screen.ws.locked()) throw new AssertionError("Enter did not start a send request");
            });
            ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
            ctx.waitFor(mc -> mc.gui.screen()==null);
            ctx.runOnClient(mc -> {
                Workspace w=T3Session.current();
                check(w.subscription.isEmpty(),"Detail stream retained");
                var c=obj("id","child","title","Model review","projectId","demo","status","waiting",
                        "pendingRuntimeRequest",obj("id","question-1","kind","user_input"));
                shell(w,c);shell(w,c);
                check(w.inbox().size()==1,"Bad inbox count");
            });
            ctx.waitFor(mc -> mc.gui.toastManager().getToast(SystemToast.class,T3Session.NOTICE)!=null);
            ctx.waitTicks(16);
            ctx.takeScreenshot("notification");
            ctx.runOnClient(mc -> {
                Workspace w=T3Session.current();
                shell(w,obj("id","child","title","Model review","projectId","demo","status","completed"));
                check(w.inbox().isEmpty(),"Old alert still visible");
                T3Session.completions=true;
                shell(w,obj("id","u","title","New textures","projectId","demo","status","running","latestRunId","new-run"));
                shell(w,obj("id","u","title","New textures","projectId","demo","status","completed","latestRunId","new-run"));
            });
            ctx.waitFor(mc -> mc.gui.toastManager().getToast(SystemToast.class,T3Session.FINISHED)!=null);
            ctx.waitTicks(14);
            ctx.takeScreenshot("completed");
            // Exercise a new screen construction and a second block interaction with the saved theme.
            ctx.runOnClient(mc -> {
                T3Session.current().disconnected();
                try { TerminalTheme.AVELY.save(); }
                catch (java.io.IOException e) { throw new AssertionError(e); }
            });
            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos),Direction.NORTH,pos,false)));
            ctx.waitForScreen(TerminalScreen.class);
            ctx.runOnClient(mc -> {
                var screen=(TerminalScreen)mc.gui.screen();
                check(screen.theme==TerminalTheme.AVELY,"Reopened Terminal forgot theme");
                screen.onClose();
                try { TerminalTheme.QUARTZ.save(); }
                catch (java.io.IOException e) { throw new AssertionError(e); }
            });
            RemoteChecks.switchOffline(ctx,pos);
        }
    }
}
