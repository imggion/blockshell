package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import static dev.t3craft.client.T3Connection.*;

/** Deterministic protocol regressions. None of these fixtures opens a socket. */
final class ProjectionChecks {
    static void run() {
        Workspace w=new Workspace();
        w.wire=new T3Connection(java.nio.file.Path.of("unused"),ignored->{},ignored->{});
        List<String> alerts=new ArrayList<>();
        w.notify=c->alerts.add(c.attention());
        var thread=obj("id","a","title","Demo","projectId","p","modelSelection",obj("model","demo","instanceId","test"),
                "latestRunId","r","status","waiting","pendingRuntimeRequest",obj("id","old","kind","user_input"));
        JsonArray projects=new JsonArray(),threads=new JsonArray();
        projects.add(obj("id","p","title","Demo")); threads.add(thread);
        var snapshot=obj("kind","snapshot","snapshot",obj("projects",projects,"threads",threads));
        chunk(w,"1",snapshot);
        check(alerts.isEmpty() && w.inbox().size()==1,"Initial state should not create a burst of toasts");
        var update=obj("kind","thread.updated","thread",thread);
        thread.add("pendingRuntimeRequest",obj("id","new","kind","user_input"));
        chunk(w,"1",update);chunk(w,"1",update);
        check(alerts.equals(List.of("new")),"Duplicate notification");
        String old=w.subscription;
        w.disconnected();
        chunk(w,"1",snapshot);
        check(alerts.size()==1,"Repeated notification after reconnect");
        chunk(w,old,obj("kind","event","event",obj("type","message.updated","payload",obj("id","stale","role","user","text","old"))));
        check(w.messages.isEmpty(),"Old subscription crossed into a new one");
        chunk(w,w.subscription,obj("kind","snapshot","projection",obj("thread",thread)));
        w.event("message.updated",obj("id","msg","role","assistant","text","one","streaming",true));
        w.event("message.updated",obj("id","msg","role","assistant","text","two","streaming",false));
        w.older(JsonParser.parseString("""
                {"items":[{"item":{"id":"a","messageId":"early","type":"user_message","text":"before"}},
                          {"item":{"id":"b","messageId":"msg","type":"assistant_message","text":"old"}}]}
                """).getAsJsonObject());
        check(w.messages.size()==2 && "two".equals(w.messages.get("msg").text())
                && w.messages.keySet().iterator().next().equals("early"),"History overwrote streaming data");
        w.event("turn-item.updated",obj("type","approval_request","id","ask","requestId","approve","title","Allow action?",
                "options",JsonParser.parseString("[{\"decision\":\"decline\",\"label\":\"Decline\"}]")));
        w.event("runtime-request.updated",obj("id","approve","status","pending","responseCapability",obj("type","live")));
        w.event("runtime-request.updated",obj("id","offline","status","pending","responseCapability",obj("type","not_resumable")));
        check(w.requests.size()==2 && !w.canRespond("offline"),"Unsupported capability enabled");
        w.respond("approve",obj("decision","accept"));
        check(!w.locked(),"Unoffered approval sent");
        w.respond("approve",obj("decision","decline"));
        check(w.locked(),"Supported decision missing");
        success(w);
        w.respond("approve",obj("decision","decline"));
        check(!w.locked(),"Duplicate request submission");
        w.event("turn-item.updated",obj("type","user_input_request","id","ask2","requestId","q"));
        w.event("runtime-request.updated",obj("id","q","status","pending","responseCapability",obj("type","message")));
        w.respond("q",obj("answers",obj("choice","Oak")));
        check(w.locked(),"Question submission missing");
        success(w);
        w.drafts.put("a","draft");
        w.open(false);w.open(true);
        check("draft".equals(w.drafts.get("a")),"Lost draft on close");
        w.wire.close();
    }
    static void chunk(Workspace w,String id,JsonObject value) {
        var values=new JsonArray();values.add(value);
        w.receive(obj("_tag","Chunk","requestId",id,"values",values));
    }
    private static void success(Workspace w) {
        w.receive(obj("_tag","Exit","requestId",w.action,"exit",obj("_tag","Success","value",obj())));
    }
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
}
