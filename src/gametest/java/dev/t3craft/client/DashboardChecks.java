package dev.t3craft.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.MultiLineEditBox;
import com.mojang.blaze3d.platform.InputConstants;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.TerminalGameTest.*;

/** Deterministic fixtures. Only the opt-in live test contacts the paired T3 service. */
final class DashboardChecks {
    private static JsonArray array(JsonObject... values) {
        var a=new JsonArray();for(var v:values) a.add(v);return a;
    }
    private static JsonObject sample(String day,int i) {
        return obj("day",day,"model",i%2==0?"Claude Code":"Codex","provider",i%2==0?"claude":"codex",
            "totals",obj("uncachedInputTokens",1440*i,"cachedInputTokens",92000*i,"cacheCreationTokens",2100*i,
                    "outputTokens",1000*i,"reasoningTokens",450*i),
            "costUsd",i*0.25,"cacheSavingsUsd",i*0.68,"categoryCostUsd",obj("input",i*0.02,"cacheRead",i*0.11,
                    "cacheWrite",i*0.06,"output",i*0.06),"sessions",6);
    }
    private static JsonObject source(String provider,int sessions) {
        return obj("fingerprint",obj("provider",provider),"status","ok","distinctSessions",sessions);
    }
    static void totals() {
        var end=Instant.parse("2026-03-29T22:30:00Z");
        var period=new UsageReport.Window(7,end,ZoneId.of("Europe/Rome"));
        check(period.query().get("sinceDay").getAsString().equals("2026-03-24"),"Wrong DST start");
        var hourly=new UsageReport.Window(1,end,period.zone());
        check(hourly.index(obj("hourStart","2026-03-29T21:30:00Z"))==23,"Wrong DST hour");
        check(hourly.index(obj("hourStart","2026-03-28T22:29:59Z"))==-1,"Out-of-window usage");
        var big=sample("2026-03-28",2);
        child(big,"totals").addProperty("cachedInputTokens",12700000000L);
        var data=obj("sources",array(source("claude",2),source("codex",1)),
                "buckets",array(big,sample("2026-03-28",1),sample("2026-03-27",3)));
        var all=new UsageReport(period,data,"");
        check(all.all.tokens()==12700000000L+6*4540+4*92000,"Token overflow or duplicate reasoning");
        check(all.all.sessions==3 && all.all.cost==1.5 && all.periods[4].cost==0.75,"Usage aggregation");
        var codex=new UsageReport(period,data,"codex");
        check(codex.all.sessions==1 && codex.all.cost==1 && codex.available.size()==2,"Provider filtering");
    }
    private static void reply(Workspace ws,long id,JsonObject value) {
        ws.receive(obj("_tag","Exit","requestId",Long.toString(id),"exit",obj("_tag","Success","value",value)));
    }
    private static JsonObject pr(int n,String title,String login) {
        return obj("projectId","demo","repository","studio/t3craft","host","github.com","number",n,"title",title,
                "author",obj("login",login),"baseBranch","main","headBranch","feature/terminal",
                "state","open","additions",n*5,"deletions",n,"updatedAt",Instant.now().minusSeconds(n*3600).toString(),
                "labels",array(obj("name",n==8?"bug":"ui")));
    }
    static void exercise(ClientGameTestContext ctx) {
        var first=pr(12,"Add the Terminal block","Steve");
        var second=pr(8,"Fix the desk texture","Alex");
        var third=pr(4,"Add Quartz colors","Alex");
        var list=array(first,second,third);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            ((MultiLineEditBox)s.children().getFirst()).setValue("Unsent draft");
            click(s,21+(Math.clamp(s.width/4,84,182)-22)/3,s.sideEnd()+10);
            check(s.page.equals("Pull requests"),"Missing PR shortcut");
            reply(s.ws,s.ws.seq,obj("viewers",obj("github.com","Steve"),"entries",list));
            reply(s.ws,s.ws.seq,obj("stats",list));
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("pulls");
        ctx.getInput().typeChars("label:bug");
        ctx.waitTicks(3);
        ctx.getInput().pressKey(InputConstants.KEY_RETURN);
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            check(s.pulls.selected==second && !s.ws.locked(),"PR search, Enter or side effect");
            var pr=second.deepCopy();
            pr.addProperty("body","## Summary\n\nAlign the monitor and keyboard on the oak desk.\n\n- Update the block texture.\n- Cover all four rotations.");
            pr.addProperty("changedFiles",3);
            pr.add("checks",array(obj("name","Fabric client tests","status","success")));
            reply(s.ws,s.ws.seq-1,pr);
            reply(s.ws,s.ws.seq,obj("commentCount",1,"comments",array(obj("id","one","body","Looks good!","author",obj("login","Steve")))));
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("pr-summary");
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            check(s.pulls.selected==null && s.pulls.search.getValue().equals("label:bug"),"PR navigation lost filters");
            s.previous();
        });
        ctx.waitTicks(3);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            click(s,Math.clamp(s.width/4,84,182),s.sideEnd()+10);
            check(s.page.equals("Usage"),"Usage shortcut missing");
            var providers=new JsonArray();
            for(String id:new String[]{"codex","claudeAgent"}) {
                var windows=new JsonArray();
                if(id.equals("claudeAgent")) windows.add(obj("label","Session","usedPercent",18,"windowDurationMins",300,
                        "resetsAt",Instant.now().plusSeconds(9200).toString()));
                windows.add(obj("label","Weekly","usedPercent",id.equals("codex")?45:11,"windowDurationMins",10080,
                        "resetsAt",Instant.now().plusSeconds(360000).toString()));
                providers.add(obj("enabled",true,"displayName",id.equals("codex")?"Codex":"Claude",
                        "driver",id,"usageLimits",obj("windows",windows)));
            }
            reply(s.ws,s.ws.seq,obj("providers",providers));
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("limits");
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var u=s.usagePanel;
            click(s,u.x+11,u.y+27);
            var buckets=new JsonArray();
            for(int i=0;i<90;i++) {
                String date=LocalDate.now().minusDays(i).toString();
                buckets.add(sample(date,2*(i*7%13+1)));
                buckets.add(sample(date,2*(i*3%7)+1));
            }
            reply(s.ws,s.ws.seq,obj("buckets",buckets,"sources",array(source("claude",40),source("codex",28))));
            check(u.ready() && u.report.all.sessions==68,"Usage view missing");
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("cost");
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var u=s.usagePanel;
            click(s,u.x+55,u.y+27);
            check(u.ready(),"Cost to Tokens reloaded the same data");
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("tokens");
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var u=s.usagePanel;
            click(s,u.x+u.w-105,u.y+7);
            check(u.report.all.sessions==40 && u.report.providers.size()==1,"Usage provider button");
        });
        ctx.getInput().pressKey(InputConstants.KEY_ESCAPE);
        ctx.waitTicks(2);
        ctx.runOnClient(mc->{
            var s=(TerminalScreen)mc.gui.screen();
            var box=(MultiLineEditBox)s.children().getFirst();
            check(s.page.equals("Chat") && !s.ws.locked() && box.getValue().equals("Unsent draft"),"Lost or sent dashboard draft");
            box.setValue("");
        });
    }
}
