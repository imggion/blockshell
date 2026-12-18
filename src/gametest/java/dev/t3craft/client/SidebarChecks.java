package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.ThreadPlacement.Section.*;

/** No network. Exercise organization and notification rules against a controllable UTC clock. */
final class SidebarChecks {
    private static void require(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static JsonObject row(String id,String status) {
        return obj("id",id,"projectId","p","title","Fixture","latestRunId","r-"+id,"status",status);
    }
    private static void update(Workspace w,JsonObject c) {
        ProjectionChecks.chunk(w,"1",obj("kind","thread.updated","thread",c));
    }
    static void run() {
        var clock=new AtomicLong(Instant.parse("2026-03-01T10:00:00Z").toEpochMilli());
        var w=new Workspace(Runnable::run,clock::get);
        w.wire=new T3Connection(java.nio.file.Path.of("unused"),ignored->{},ignored->{});
        List<String> alerts=new ArrayList<>(),done=new ArrayList<>();
        w.notify=c->alerts.add(c.attention());
        w.onCompletion=c->done.add(c.id());
        JsonArray projects=new JsonArray(),threads=new JsonArray();
        projects.add(obj("id","p","title","P"));projects.add(obj("id","other","title","Other"));
        var active=row("a","completed");
        active.addProperty("projectId","other");
        var deferred=row("s","waiting");
        deferred.addProperty("snoozedAt","2026-03-01T09:00:00Z");
        deferred.addProperty("snoozedUntil","2026-03-01T11:00:00Z");
        deferred.add("pendingRuntimeRequest",obj("kind","user_input","id","quiet","createdAt","2026-03-01T08:30:00Z"));
        var child=row("child","idle");
        child.add("lineage",obj("relationshipToParent","subagent","parentThreadId","s"));
        threads.add(child); threads.add(deferred); threads.add(active);
        for (int i=0;i<320;i++) {
            var c=row("t"+i,"completed");
            c.addProperty("settledOverride","settled");c.addProperty("settledAt",Instant.ofEpochMilli(clock.get()+i).toString());
            threads.add(c);
        }
        var snapshot=obj("kind","snapshot","snapshot",obj("threads",threads,"projects",projects));
        ProjectionChecks.chunk(w,"1",snapshot);
        require(w.index.rows(ACTIVE).size()==1 && w.thread.equals("a") && w.project.equals("other"),"Active across projects");
        require(w.index.rows(SETTLED).size()==320 && w.index.rows(SETTLED).getFirst().id().equals("t319"),"Settled sorting");
        require(w.index.rows(SNOOZED).size()==1 && w.inbox().isEmpty() && alerts.isEmpty() && done.isEmpty(),"Quiet initial snapshot");
        String sub=w.subscription;
        w.drafts.put("a","keep");w.loaded=true;
        var before=w.selected();
        w.organize(before,"thread.settle",0);
        require(w.locked() && w.index.section(before)==ACTIVE,"Optimistic mutation");
        w.receive(obj("_tag","Exit","requestId",w.action,"exit",obj("_tag","Failure")));
        require(!w.locked() && !w.error.isBlank() && w.index.section(w.selected())==ACTIVE,"Rejected action changed state");
        active.addProperty("settledOverride","settled");update(w,active);
        require(w.index.section(w.selected())==SETTLED && w.subscription.equals(sub) && "keep".equals(w.drafts.get("a")),"Move lost draft or subscription");
        w.organize(before,"thread.settle",0);
        require(!w.locked(),"Stale operation applied");
        active.addProperty("settledOverride","active"); update(w,active);
        require(w.index.section(w.selected())==ACTIVE,"Reopen failed");
        clock.addAndGet(3600000);
        w.wakeDue();w.wakeDue();
        require(w.index.rows(SNOOZED).isEmpty() && alerts.equals(List.of("quiet")),"Wake at deadline");
        deferred.addProperty("snoozedUntil","9999-12-31T23:59:59Z");update(w,deferred);
        require(w.index.rows(SNOOZED).size()==1 && w.inbox().isEmpty(),"Snoozed question leaked");
        child.add("pendingRuntimeRequest",obj("kind","approval","id","child-approval"));update(w,child);
        require(w.index.rows(SNOOZED).isEmpty() && w.index.childRequests.contains("s"),"Child request did not wake parent");
        require(alerts.equals(List.of("quiet","child-approval")) && w.inbox().size()==1,"Child approval repeated an old parent question");
        child.remove("pendingRuntimeRequest");update(w,child);
        require(w.index.rows(SNOOZED).size()==1 && w.inbox().isEmpty(),"Resolved approval still visible");
        deferred.add("pendingRuntimeRequest",obj("kind","user_input","id","new-question","createdAt","2026-03-01T10:20:00Z"));
        update(w,deferred);update(w,deferred);
        require(w.index.rows(SNOOZED).isEmpty() && Collections.frequency(alerts,"new-question")==1,"New question wake");
        deferred.add("pendingRuntimeRequest",obj("kind","approval","id","permission"));update(w,deferred);
        require(w.index.rows(SNOOZED).isEmpty() && !w.canSnooze(w.threads.get("s")),"Approval suppression");
        deferred.remove("pendingRuntimeRequest");deferred.addProperty("status","failed");
        deferred.addProperty("latestRunCompletedAt","2026-03-01T10:20:00Z"); update(w,deferred);
        require(w.index.rows(SNOOZED).isEmpty(),"New failure did not wake thread");
        deferred.addProperty("latestRunCompletedAt","2026-03-01T08:20:00Z");update(w,deferred);
        require(w.index.rows(SNOOZED).size()==1,"Old failure ignored snooze");
        // A replay of the completed run from the snapshot must stay quiet.
        active.addProperty("status","running");update(w,active);
        active.addProperty("status","completed");update(w,active);
        require(done.isEmpty(),"Old run alerted twice");
        active.addProperty("latestRunId","r-a-2");
        active.addProperty("status","running");update(w,active);
        active.addProperty("status","completed");update(w,active);update(w,active);
        require(done.equals(List.of("a")) && w.index.section(w.selected())==ACTIVE,"Completion should not settle");
        w.disconnected();ProjectionChecks.chunk(w,"1",snapshot);
        require(done.size()==1,"Completion replayed on reconnect");
        active.addProperty("archivedAt","2026-03-01T11:00:00Z");update(w,active);
        require(w.archived.containsKey("a") && !w.index.sections.containsKey("a"),"Archive counted in sidebar");
        w.wire.close();
    }
}
