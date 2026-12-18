package dev.t3craft.client;

import com.google.gson.JsonArray;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.MultiLineEditBox;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.TerminalGameTest.*;

final class ConnectChecks {
    private static final String P="00000000-0000-4000-8000-000000000001";
    private static final String T="00000000-0000-4000-8000-000000000002";

    private static ConnectCatalog.Server host(String name) {
        String id=UUID.randomUUID().toString();
        var projects=new JsonArray();
        projects.add(obj("id",P,"title","Studio assets","workspaceRoot","/srv/studio",
                "projectIcon",obj("kind","monogram","text","SA","color","orange")));
        projects.add(obj("id",T,"title","Old","archivedAt","2026-01-01"));
        var threads=new JsonArray();
        threads.add(obj("id",T,"projectId",P,"title","Export the new icons"));
        threads.add(obj("id",P,"projectId",P,"deletedAt","2026-01-01"));
        var shell=obj("environmentId",id,"snapshot",obj("projects",projects,"threads",threads));
        var config=obj("environmentId",id,"config",obj("environment",obj("environmentId",id,"label",name)));
        long now=System.currentTimeMillis();
        check(ConnectCatalog.server(T,shell,config,now)==null,"Mismatched server accepted");
        check(!ConnectCatalog.recent(now-ConnectCatalog.MAX_AGE-1,now),"Expired catalog");
        var h=ConnectCatalog.server(id,shell,config,now);
        check(h.projects().size()==1 && h.threads(h.projects().getFirst()).size()==1,"Hidden items from remote shell");
        check(RemoteProject.threadLink(id,T).equals("t3code://threads/"+id+"/"+T),"Bad desktop target");
        try { RemoteProject.threadLink(id,"../"+T);throw new AssertionError("Invalid thread link"); }
        catch(IllegalArgumentException expected) {}
        return h;
    }
    static void exercise(ClientGameTestContext ctx) {
        var builder=host("Builder");
        var studio=host("Studio Mac");
        var item=builder.projects().getFirst();
        check(!item.id().equals(studio.projects().getFirst().id()),"Project identity collision");
        try {
            SimpleIcon.render("<svg viewBox='0 0 64 64'><image href='file:///missing'/></svg>".getBytes(StandardCharsets.UTF_8));
            throw new AssertionError("External SVG image");
        } catch(IOException expected) {}
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            s.ws.connected=new ConnectCatalog(List.of(builder,studio),Map.of(),0);
            s.ws.select(item.id(),"");
            check(s.ws.project.equals("demo") && s.ws.thread.equals("t"),"Foreign ID accepted by local dispatcher");
            ((MultiLineEditBox)s.children().getFirst()).setValue("Keep my draft");
            click(s,Math.clamp(s.width/4,84,182)+4,40);
        });
        ctx.waitTicks(3);
        ctx.getInput().typeChars("builder studio");
        ctx.waitTicks(3);
        ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).pickerRows().equals(List.of(item)),"Host search"));
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(3);
        ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).page.equals("T3 Connect"),"Remote detail"));
        ctx.takeScreenshot("remote-project");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).pickerRows().equals(List.of(item)),"Lost query"));
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            check(s.page.equals("Chat") && s.ws.thread.equals("t") && !s.ws.locked(),"Remote selection sent a local request");
            var box=(MultiLineEditBox)s.children().getFirst();
            check(box.getValue().equals("Keep my draft"),"Lost local draft");
            box.setValue("");
            click(s,Math.clamp(s.width/4,84,182)-10,15);
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc->click((TerminalScreen)mc.gui.screen(),35,60));
        ctx.waitTicks(3);
        ctx.takeScreenshot("server-tree");
        ctx.runOnClient(mc->click((TerminalScreen)mc.gui.screen(),35,75));
        ctx.waitTicks(3);
        ctx.runOnClient(mc->check(((TerminalScreen)mc.gui.screen()).page.equals("T3 Connect"),"Server tree"));
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(3);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            click(s,25,15);
            s.ws.connected=ConnectCatalog.EMPTY;
        });
        ctx.waitTicks(2);
    }
}
