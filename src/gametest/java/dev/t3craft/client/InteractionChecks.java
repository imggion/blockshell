package dev.t3craft.client;

import com.google.gson.JsonArray;
import java.util.LinkedHashSet;
import static dev.t3craft.client.T3Connection.*;

final class InteractionChecks {
    private static void check(boolean ok,String message) { if(!ok) throw new AssertionError(message); }
    static void run() {
        check(ProjectBadge.initials("t3craft").equals("T3") && ProjectBadge.automaticColor("t3craft").equals("rose"),"Wrong T3Craft badge");
        check(ProjectBadge.initials("imggion-photo-portfolio").equals("IP"),"Wrong project initials");
        String root="/tmp/data/project";
        check(ChatImage.local("file:///tmp/data/project/screen%20shot.PNG",root).name().equals("screen shot.PNG"),"File URL");
        check(ChatImage.local("image.jpg",root).kind()==ChatImage.Kind.LOCAL,"Relative image");
        check(ChatImage.local("../other.png",root).kind()==ChatImage.Kind.EXTERNAL,"Parent escape");
        check(ChatImage.local("/tmp/data/project-copy/other.png",root).kind()==ChatImage.Kind.EXTERNAL,"Root prefix confusion");
        check(ChatImage.local("https://example.com/image.jpg",root)==null && ChatImage.local("//server/image.png",root)==null,"Remote image autoload");
        check(ChatImage.local("file:///tmp/not-an-image.txt",root)==null,"Non-image reference");
        var refs=new LinkedHashSet<ChatImage>();
        ChatImage.scan("Saved /tmp/data/project/capture.png.",root,refs);
        check(refs.size()==1 && refs.getFirst().name().equals("capture.png"),"Plain screenshot path");
        var ws=new Workspace();
        ws.wire=new T3Connection(java.nio.file.Path.of("unused"),ignored->{},ignored->{});
        JsonArray projects=new JsonArray(),threads=new JsonArray();
        projects.add(obj("id","p","title","Project"));threads.add(obj("projectId","p","id","a","title","Demo"));
        ProjectionChecks.chunk(ws,"1",obj("kind","snapshot","snapshot",obj("projects",projects,"threads",threads)));
        ws.loaded=true;
        var request=obj("id","q","status","pending","kind","approval","responseCapability",obj("type","live"));
        ws.event("runtime-request.updated",request);
        var choices=new JsonArray();
        choices.add(obj("decision","acceptForSession","label","Allow session"));
        var prompt=obj("id","ask","type","approval_request","requestId","q","prompt","Check","options",choices);
        ws.event("turn-item.updated",prompt);
        check(InlineApproval.current(ws)==null,"Session approval in quick actions");
        choices.add(obj("decision","decline","label","Decline"));
        var deny=InlineApproval.current(ws);
        check(deny.decline() && !deny.approve(),"Decline only");
        deny.reply(ws,true);
        check(!ws.locked(),"Unoffered approval");
        choices.add(obj("decision","accept","label","Once","warning","Review warning"));
        var before=InlineApproval.current(ws);
        check(before.approve() && before.details().contains("Review warning"),"Hidden warning");
        ws.event("turn-item.updated",prompt.deepCopy());
        before.reply(ws,true);
        check(!ws.locked(),"Stale prompt");
        var next=InlineApproval.current(ws);
        ws.event("runtime-request.updated",obj("id","q","status","resolved"));
        next.reply(ws,true);
        check(!ws.locked(),"Resolved approval");
        ws.event("runtime-request.updated",request);
        var withHooks=prompt.deepCopy();
        withHooks.add("pushHooks",obj("test",true));
        ws.event("turn-item.updated",withHooks);
        check(InlineApproval.current(ws)==null,"Advanced approval shortcut");
        ws.event("turn-item.updated",prompt);
        InlineApproval.current(ws).reply(ws,false);
        check(ws.locked(),"Decline did not dispatch");
        ws.wire.close();
    }
}
