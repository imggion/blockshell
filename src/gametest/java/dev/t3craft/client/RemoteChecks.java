package dev.t3craft.client;

import com.google.gson.*;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.core.BlockPos;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.TerminalGameTest.*;

/** The two servers deliberately reuse both IDs. No network or real credentials in these tests. */
final class RemoteChecks {
    private static final String P="00000000-0000-4000-8000-000000000001",T="00000000-0000-4000-8000-000000000002";
    static final class Recorder extends T3Connection {
        String tag="";
        int writes;
        JsonObject payload;
        Recorder(String id) {super(id,v->{},e->{throw new AssertionError(e);});}
        @Override void connect() {throw new AssertionError("Unexpected network access");}
        @Override void rpc(String id,String method,JsonObject value) {
            if(method.equals("orchestration.dispatchCommand") || method.equals("orchestration.launchThread")) {
                writes++;tag=method;payload=value.deepCopy();
            }
        }
        void verify(String mode,String text) {
            check(writes==1 && tag.equals("orchestration.dispatchCommand") && str(payload,"threadId").equals(T)
                    && str(payload,"type").equals("message.dispatch") && str(payload,"text").equals(text)
                    && str(payload.getAsJsonObject("modelSelection"),"model").equals("gpt-6.3-astra")
                    && str(payload.getAsJsonObject("dispatchMode"),"type").equals(mode),"Wrong remote dispatch");
        }
    }
    private static Workspace fixture(String name,boolean running,String selection) {
        var w=new Workspace(Runnable::run,System::currentTimeMillis,Workspace.uuid(),name);
        w.wire=new Recorder(w.serverId);
        w.requestSelection(P,selection);
        var model=obj("instanceId","codex","model","gpt-6.3-astra");
        var project=obj("id",P,"title",running?"Film index":"Studio assets","workspaceRoot","/srv/studio",
                "projectIcon",obj("kind","monogram","text",running?"FI":"SA","color",running?"blue":"orange"),
                "defaultModelSelection",model);
        var projects=new JsonArray();projects.add(project);
        var thread=obj("id",T,"projectId",P,"title",running?"Search by director":"Export the new icons",
                "runtimeMode","approval-required","modelSelection",model,"status",running?"running":"completed");
        var threads=new JsonArray();
        threads.add(thread);
        if(!running) {
            threads.add(obj("id","later","projectId",P,"title","Review the palette","snoozedUntil","2099-12-01T00:00:00Z"));
            threads.add(obj("id","done","projectId",P,"title","Pack the textures","settledOverride","settled"));
        }
        ProjectionChecks.chunk(w,"1",obj("kind","snapshot","snapshot",obj("projects",projects,"threads",threads)));
        if(!selection.equals(T)) return w;
        check(!w.subscription.isEmpty() && w.selected().id().equals(T),"No remote detail subscription");
        ProjectionChecks.chunk(w,w.subscription,obj("kind","snapshot","projection",obj("thread",thread)));
        w.event("message.updated",obj("id","1","role","user","text","Can you prepare the new icons?"));
        w.event("message.updated",obj("id","2","role","assistant","text","Exported **12 icons** in two sizes.\n\n```sh\nnpm run icons -- --sizes 16,32\n```\n\nThe files are ready in `dist/icons`."));
        check(w.ready() && w.messages.size()==2,"Remote projection missing");
        return w;
    }
    static void exercise(ClientGameTestContext ctx,BlockPos pos) {
        var a=fixture("Builder",false,T);
        var b=fixture("Studio Mac",true,T);
        var absent=fixture("Offline",false,"gone");
        absent.send("Must never fall back");
        check(absent.targetMissing && !absent.ready() && absent.subscription.isEmpty() && ((Recorder)absent.wire).writes==0,"Stale link");
        check(ChatImage.local("/srv/studio/photo.png",null)==null,"Remote workspace treated as local");
        var first=(Recorder)a.wire;
        var second=(Recorder)b.wire;
        b.drafts.put(T,"Other server");
        b.files(T).add(obj("id","other","name","other.png"));
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var view=new ServerBrowser(s,"",false);
            s.openDashboard(view);
            view.addSnapshot(ServerThreads.capture(a));
            view.addSnapshot(ServerThreads.capture(b));
        });
        ctx.waitTicks(4);
        ctx.takeScreenshot("servers");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(2);
        ctx.runOnClient(mc->mc.gui.setScreen(new TerminalScreen(pos,a)));
        ctx.waitTicks(3);
        ctx.getInput().typeChars("Can you run the tests?");
        ctx.waitTicks(3);
        ctx.takeScreenshot("remote-chat");
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            check(s.ws==a && !((MultiLineEditBox)s.children().getFirst()).getValue().isBlank(),"Missing remote draft");
            click(s,s.width-33,s.height-21);
            first.verify("start_immediately","Can you run the tests?");
            check(first.payload.getAsJsonArray("attachments").isEmpty() && second.writes==0 && b.drafts.get(T).equals("Other server"),"Cross-server leak");
            a.receive(obj("_tag","Exit","requestId",a.action,"exit",obj("_tag","Success","value",obj())));
            a.select(P,"");
            a.send("New task");
            check(first.writes==2 && first.tag.equals("orchestration.launchThread") && str(first.payload,"projectId").equals(P)
                    && str(first.payload.getAsJsonObject("initialMessage"),"text").equals("New task"),"Wrong remote project");
            b.send(b.drafts.get(T));
            second.verify("queue_after_active","Other server");
            check(second.payload.getAsJsonArray("attachments").size()==1,"Lost remote attachment");
            var original=T3Session.current();
            mc.gui.setScreen(new TerminalScreen(pos,original));
            original.loaded=true;
        });
        ctx.waitTicks(3);
    }
    static void switchOffline(ClientGameTestContext ctx,BlockPos pos) {
        String id=Workspace.uuid();
        // This intentionally invalid pairing exercises the real switch and failure path without a remote request.
        try {
            ConnectAccount.save(RelaySession.file(id),obj("id","mismatch"));
            ctx.runOnClient(mc->{
                var local=T3Session.current();
                local.drafts.put(local.key(),"Keep on Mac");
                var screen=new TerminalScreen(pos);
                mc.gui.setScreen(screen);
                screen.switchServer(id,"Builder",P,T);
                check(T3Session.current().serverId.equals(id) && local.wire==null,"Local socket stayed active");
            });
            ctx.waitFor(mc->T3Session.current().status.equals("Server mismatch"));
            ctx.getInput().pressKey(InputConstants.KEY_F7);
            ctx.waitTicks(3);
            ctx.runOnClient(mc->{
                var s=(TerminalScreen)mc.gui.screen();
                check(s.page.equals("Servers") && s.ws.remote() && !s.ws.online,"Server list unavailable after disconnect");
                s.ws.send("Do not retry");
                check(!s.ws.locked() && s.ws.drafts.isEmpty(),"Offline write or local draft leak");
                s.localServer();
                var local=T3Session.current();
                check(!local.remote() && ((TerminalScreen)mc.gui.screen()).ws==local &&
                        "Keep on Mac".equals(local.drafts.get(local.key())),"Lost local draft on return");
                mc.gui.screen().onClose();
            });
        } catch(Exception e) {throw new AssertionError(e);}
        finally {
            try {RelaySession.forget(id);} catch(Exception e) {throw new AssertionError(e);}
        }
    }
}
