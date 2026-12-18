package dev.t3craft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.MultiLineEditBox;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.TerminalGameTest.*;

/** Runs only against the disconnected Quartz fixture. Never sends a real message or stop request. */
final class ComposerChecks {
    private static int left(TerminalScreen s) { return Math.clamp(s.width/4,84,182)+23; }
    private static void status(Workspace w,String status) {
        var t=w.selected();
        ProjectionChecks.chunk(w,"1",obj("kind","thread.updated","thread",obj("id",t.id(),"title",t.title(),
                "projectId",t.project(),"modelSelection",t.model(),"runtimeMode",t.mode(),"status",status)));
    }
    private static void returnToChat(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            check(s.page.equals("Chat") && !s.ws.locked() && ((MultiLineEditBox)s.children().getFirst()).getValue().equals("Keep this draft"),
                    "Composer shortcut lost or sent the draft");
        });
    }
    private static void finish(Workspace w) {
        check(w.locked(),"Composer action did not run");
        w.receive(obj("_tag","Exit","requestId",w.action,"exit",obj("_tag","Success","value",obj())));
    }
    static void exercise(ClientGameTestContext ctx) {
        ctx.getInput().setCursorPos(4,4);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var w=s.ws;
            status(w,"running");
            check(w.ready() && w.busy(),"Missing running fixture");
            w.models.put("codex/test",new Workspace.Model("Codex",obj("instanceId","codex","model","test"),obj(),false));
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("composer-working");
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            ((MultiLineEditBox)s.children().getFirst()).setValue("Keep this draft");
            s.ws.files(s.ws.key()).add(obj("id","sample","name","desk.png"));
        });
        ctx.waitTicks(2);
        ctx.takeScreenshot("composer-file");
        int i=0;
        for(var page:java.util.List.of("Files","Requests","Settings","Models")) {
            int dx=new int[]{8,28,47,78}[i++];
            ctx.runOnClient(mc->{
                var s=(TerminalScreen)mc.gui.screen();
                click(s,left(s)+dx,s.height-21);
                check(s.page.equals(page),"Missing composer control "+page+" (opened "+s.page+")");
            });
            ctx.waitTicks(2);
            if(!page.equals("Models")) returnToChat(ctx);
        }
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            click(s,left(s)+8,87);
            check(s.page.equals("Model"),"Model list did not select a model");
        });
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            click(s,left(s)+8,87);
            check(s.page.equals("Chat") && str(s.ws.model,"model").equals("test"),"Model selection not applied");
        });
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var w=s.ws;
            check(w.files(w.key()).size()==1,"Model change lost attachments");
            click(s,s.width-33,s.height-21);
            finish(w);
            check(w.files(w.key()).isEmpty() && !w.drafts.containsKey(w.key()),"Queue did not consume draft");
        });
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            int w=s.width-17-left(s);
            click(s,s.width-17-(w<215?36:w<250?46:61)-12,s.height-21);
            finish(s.ws);
            s.ws.models.remove("codex/test");
            status(s.ws,"completed");
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            ((MultiLineEditBox)s.children().getFirst()).setValue("Test send");
            click(s,s.width-33,s.height-21);
            finish(s.ws);
            check(!s.ws.drafts.containsKey(s.ws.key()),"Send did not consume draft");
        });
        ctx.waitTicks(2);
    }
}
