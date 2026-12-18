package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.time.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.UsageReport.*;

final class UsagePanel extends Dashboard {
    private static final String[] TABS={"Cost","Tokens","Limits"};
    private static final int[] DAYS={1,7,30,90};
    private int tab=2,days=90,generation;
    private String filter="";
    private List<JsonObject> providers=List.of();
    private JsonObject summary;
    private Window window;
    UsageReport report;
    private boolean loading,error,byDay;
    UsagePanel(TerminalScreen ui) {super(ui,"Usage");}
    @Override void open() {
        summary=null;report=null;providers=List.of();filter="";
        super.open();
    }
    boolean ready() {return !loading && !error && (tab==2?!providers.isEmpty():report!=null);}
    private boolean money() {return tab==0;}
    @Override void refresh() {
        int request=++generation;
        reset();error=false;loading=true;
        boolean limits=tab==2;
        if(!limits) {window=Window.now(days);summary=null;report=null;}
        fetch(limits?"server.getConfig":"server.getUsageSummary",limits?obj():window.query(),r->{
            if(request!=generation) return;
            loading=false;
            if(limits) providers=objects(r,"providers").stream().filter(p->yes(p,"enabled") && p.has("usageLimits"))
                .map(p->obj("driver","claudeAgent".equals(str(p,"driver"))?"claude":str(p,"driver"),"name",first(p,"displayName","driver"),"usageLimits",child(p,"usageLimits"))).toList();
            else {summary=r;report=new UsageReport(window,r,filter);}
        },()->{if(request==generation) {loading=false;error=true;}});
    }
    private void chooseTab(int i) {
        if(i==tab) return;
        int previous=tab;tab=i;reset();
        if(i==2 || previous==2 || error) refresh();
    }
    private void nextProvider() {
        var ids=new LinkedHashSet<String>();
        ids.add("");
        if(tab==2) for(var p:providers) ids.add(str(p,"driver"));
        else if(report!=null) ids.addAll(report.available);
        var list=new ArrayList<>(ids);
        filter=list.get((list.indexOf(filter)+1)%list.size());
        if(tab!=2 && summary!=null) report=new UsageReport(window,summary,filter);
        reset();
    }
    private static String name(String id) {
        return switch(id) {
            case "" -> "All providers";
            case "claude" -> "Claude";
            case "opencode" -> "OpenCode";
            default -> Panels.pretty(id);
        };
    }
    private int color(String id) {
        return switch(id) {
            case "claude" -> t.light?0xff963f1e:0xffff9863;
            case "codex" -> t.text;
            case "opencode" -> t.light?0xff066777:0xff68daef;
            case "antigravity" -> t.light?0xff2a4b95:0xff8aa9ff;
            default -> t.accent;
        };
    }
    @Override String caption() {return "Usage  /  Local";}
    @Override void header(GuiGraphicsExtractor g) {
        button(g,name(filter)+"  >",x+w-171,y,97,!filter.isEmpty(),this::nextProvider);
        for(int i=0;i<3;i++) {
            int n=i;
            button(g,TABS[i],x+i*44,y+20,42,i==tab,()->chooseTab(n));
        }
        if(tab==2) right(g,"Remaining  /  Reset",x+w-2,y+24,t.ink);
        else {
            int width=Math.min(48,(w-135)/4);
            for(int i=0;i<DAYS.length;i++) {
                int d=DAYS[i];
                button(g,d==1?"24h":width<44?d+"d":d+" days",x+w-(4-i)*width,y+20,width-2,d==days,()->{
                    if(days!=d) {days=d;refresh();}
                });
            }
        }
    }
    @Override void content() {
        gap(4);
        if(loading) {line(tab==2?"Loading limits...":"Reading local usage...",t.muted);return;}
        if(error) {
            wrap(tab==2?"Cannot read limits. Check T3 Code and refresh.":"Usage unavailable. Retry or run pair.command for diagnostics read access.",t.warning);
            return;
        }
        if(tab==2) limits(); else if(report!=null) usage();
    }
    private static String resetTime(String time) {
        try {
            long minutes=Duration.between(Instant.now(),Instant.parse(time)).toMinutes();
            if(minutes<=0) return "Due now";
            if(minutes>=1440) return minutes/1440+"d "+(minutes/60)%24+"h";
            return minutes>=60?minutes/60+"h "+minutes%60+"m":minutes+"m";
        } catch(DateTimeException e) {return "Unknown";}
    }
    private void limits() {
        int shown=0;
        var unavailable=new ArrayList<String>();
        for(var p:providers) {
            String id=str(p,"driver"),name=str(p,"name");
            if(!filter.isBlank() && !filter.equals(id)) continue;
            var limits=child(p,"usageLimits");
            var windows=objects(limits,"windows");
            if(windows.isEmpty()) {unavailable.add(name);continue;}
            shown++;
            int tint=color(id);
            var credits=child(limits,"resetCredits");
            String credit=credits.has("availableCount")?quantity(count(credits,"availableCount"),"reset credit"):"";
            add(14,(g,py)->{
                g.fill(x+4,py+3,x+9,py+8,tint);
                label(g,name,x+14,py+1,w-122,tint);
                right(g,credit,x+w-5,py+1,t.muted);
            });
            for(var win:windows) {
                String label=first(win,"label","kind","id");
                String time=str(win,"resetsAt");
                double left=Math.clamp(100-decimal(win,"usedPercent"),0,100);
                long duration=count(win,"windowDurationMins");
                add(29,(g,py)->{
                    int l=x+6,bar=x+Math.min(133,w/3),r=x+w-64;
                    g.fill(x+1,py,x+w-1,py+26,t.side);
                    label(g,label,l,py+3,bar-l-4,t.text);
                    label(g,win.has("usedPercent")?String.format(Locale.US,"%.0f%% left",left):"Unknown",l,py+15,bar-l-3,
                            left<10?t.danger:tint);
                    g.fill(bar,py+8,r,py+18,t.panel);
                    if(win.has("usedPercent")) g.fill(bar,py+8,bar+(int)Math.round((r-bar)*left/100),py+18,tint);
                    if(duration>0) try {
                        double share=Duration.between(Instant.now(),Instant.parse(time)).toSeconds()/(60.0*duration);
                        int marker=bar+(int)Math.round((r-bar-1)*Math.clamp(share,0,1));
                        g.fill(marker-1,py+7,marker+2,py+19,t.panel);
                        g.fill(marker,py+6,marker+1,py+20,t.text);
                    } catch(DateTimeException ignored) {}
                    right(g,resetTime(time),x+w-6,py+9,t.text);
                    if(g.mouseX()>=x && g.mouseX()<x+w && g.mouseY()>=Math.max(top,py) && g.mouseY()<Math.min(end,py+26))
                        g.setTooltipForNextFrame(Component.literal(label+"\nReset  "+localTime(time)+"\nBar  Quota left\nMarker  Time left"),g.mouseX(),g.mouseY());
                });
            }
            gap(5);
        }
        if(shown==0) line("No limits available for this selection.",t.muted);
        if(!unavailable.isEmpty()) wrap("Unavailable  /  "+String.join(", ",unavailable),t.muted);
    }
    private static String localTime(String value) {
        try {return Instant.parse(value).atZone(ZoneId.systemDefault()).toLocalDateTime().withSecond(0).withNano(0).toString().replace('T',' ');}
        catch(DateTimeException e){return "Unknown";}
    }
    static String usd(double n) {return String.format(Locale.US,"$%,.2f",n);}
    static String compact(double n) {
        if(n<1000) return Long.toString(Math.round(n));
        int unit=n>=1e12?4:n>=1e9?3:n>=1e6?2:1;
        double v=n/Math.pow(1000,unit);
        return String.format(Locale.US,v>=100?"%.0f":v>=10?"%.1f":"%.2f",v).replaceAll("(\\.\\d*?)0+$","$1").replaceAll("\\.$","")+" KMBT".charAt(unit);
    }
    private static String share(double value,double total) {
        if(total<=0) return "-";
        double pct=value*100/total;
        return pct>0 && pct<0.1?"<0.1%":String.format(Locale.US,"%.1f%%",pct);
    }
    private void usage() {
        var r=report;
        if(r.partial) wrap("Some usage sources are incomplete.",t.warning);
        if(r.access) wrap("Allow missing sources in T3 Code to include their usage.",t.warning);
        if(r.refreshing) wrap("T3 is updating these totals. Refresh to check again.",t.warning);
        if(r.records==0) {line("No usage for this period and provider.",t.muted);return;}
        boolean cost=money();
        var total=r.all;
        var ranking=r.providers.entrySet().stream().sorted(Comparator.comparingDouble(e->-e.getValue().value(cost))).toList();
        int left=w>=358?Math.min(197,w*42/100):w;
        int h=Math.max(83,31+ranking.size()*24);
        add(h,(g,py)->{
            label(g,cost?usd(total.cost):compact(total.tokens())+" tokens",x+4,py+2,left-5,t.accent);
            label(g,quantity(total.sessions,"session")+(cost?"  /  API estimate":""),x+4,py+14,left-5,t.muted);
            int y=py+30;
            for(var row:ranking) {
                var a=row.getValue();
                String key=row.getKey(),value=cost?usd(a.cost):compact(a.tokens());
                g.fill(x+4,y+2,x+8,y+7,color(key));
                label(g,name(key),x+13,y,left-21-font.width(value),color(key));
                right(g,value,x+left-5,y,t.text);
                String share=share(a.value(cost),total.value(cost));
                label(g,share+"  /  "+(cost?compact(a.tokens())+" tokens":usd(a.cost)),x+13,y+11,left-18,t.muted);
                if(g.mouseX()>=x && g.mouseX()<x+left && g.mouseY()>=Math.max(top,y) && g.mouseY()<Math.min(end,y+22))
                    g.setTooltipForNextFrame(Component.literal(name(key)+"  /  "+quantity(a.sessions,"session")+"\n"+a.tokens()+" tokens  /  "+usd(a.cost)),g.mouseX(),g.mouseY());
                y+=24;
            }
            if(left<w) plot(g,x+left+5,py,w-left-9,h-3,r,cost);
        });
        if(left==w) add(91,(g,py)->plot(g,x+4,py,w-8,86,r,cost));
        if(total.unpriced>0) wrap(quantity(total.unpriced,"record")+" without pricing excluded from cost.",t.warning);
        gap(4);
        line("Totals  /  "+compact(total.tokens())+" processed  /  "+usd(total.cost)+" estimate",t.accent);
        String[] names={"Input","Cache read","Cache write","Output"};
        long[] counts={total.input,total.read,total.write,total.output};
        int columns=w>=465?4:2;
        for(int start=0;start<4;start+=columns) {
            int from=start;
            add(26,(g,py)->{
                for(int i=0;i<columns;i++) {
                    int n=from+i,z=x+i*w/columns;
                    g.fill(z+1,py,z+w/columns-1,py+24,t.side);
                    label(g,names[n],z+5,py+2,w/columns-9,t.muted);
                    label(g,compact(counts[n])+(total.prices[n]>0?"  "+usd(total.prices[n]):""),z+5,py+13,w/columns-8,t.text);
                }
            });
        }
        line("Cache savings  "+usd(total.savings),t.muted);
        if(cost && (total.fast>0 || total.ultra>0)) {
            wrap("Standard "+usd(Math.max(0,total.cost-total.fast-total.ultra))+"   Fast "+usd(total.fast)+
                (total.ultra>0?"   Ultrafast "+usd(total.ultra):"")+"   Premium "+usd(total.premium),t.muted);
        }
        gap(6);
        add(18,(g,py)->{
            label(g,"Breakdown",x+3,py+4,w-130,t.accent);
            for(int i=0;i<2;i++) {
                int start=x+w-112+i*56;boolean day=i==1;
                boolean over=hit(g,start,py,54,15,"",()->{byDay=day;invalidate();});
                g.fill(start,py,start+54,py+15,byDay==day?t.selected:over?t.hover:t.side);
                label(g,day?(window.hourly()?"Hour":"Day"):"Model",start+11,py+3,43,byDay==day?t.accent:t.text);
            }
        });
        table(byDay?(window.hourly()?"Hour":"Day"):"Model","Cost","Share","Tokens",t.muted,0);
        if(byDay) {
            for(int i=r.periods.length-1;i>=0;i--) breakdown(window.label(i),r.periods[i],total,cost);
        } else r.models.entrySet().stream().sorted(Comparator.comparingDouble(e->-e.getValue().value(cost)))
                .forEach(e->breakdown(e.getKey(),e.getValue(),total,cost));
    }
    private void breakdown(String name,Totals n,Totals total,boolean cost) {
        double sum=total.value(cost);
        table(name,usd(n.cost),share(n.value(cost),sum),compact(n.tokens()),t.text,sum>0?n.value(cost)/sum:0);
    }
    private void table(String name,String price,String share,String tokens,int color,double ratio) {
        add(16,(g,py)->{
            label(g,name,x+3,py+2,w-165,color);
            right(g,price,x+w-99,py+2,color);
            right(g,share,x+w-55,py+2,color);
            right(g,tokens,x+w-4,py+2,color);
            if(ratio>0) g.fill(x+3,py+12,x+3+Math.max(1,(int)((w-165)*ratio)),py+13,t.accent);
        });
    }
    private void plot(GuiGraphicsExtractor g,int left,int py,int width,int h,UsageReport r,boolean cost) {
        double peak=0;
        for(var data:r.series.values()) for(var value:data) peak=Math.max(peak,value.value(cost));
        int bottom=py+h-13,topY=py+15,edge=left+width-1;
        label(g,(r.window.hourly()?"Hourly":"Daily")+(cost?" cost":" tokens"),left,py+2,width-60,t.text);
        right(g,cost?usd(peak):compact(peak),edge,py+2,t.muted);
        for(int i=0;i<3;i++) {
            int y=topY+i*(bottom-topY)/2;
            g.fill(left,y,edge,y+1,t.hover);
        }
        int last=r.periods.length-1;
        label(g,r.window.label(0),left,bottom+4,56,t.muted);
        right(g,r.window.label(last),edge,bottom+4,t.muted);
        for(var e:r.series.entrySet()) {
            int color=color(e.getKey()),prev=bottom;
            var data=e.getValue();
            for(int i=0;i<=last;i++) {
                int point=bottom-(int)Math.round(data[i].value(cost)*(bottom-topY)/Math.max(peak,1e-12));
                if(i>0 && (point!=bottom || prev!=bottom)) {
                    int x1=left+(i-1)*(width-1)/last,x2=left+i*(width-1)/last;
                    int y=prev;
                    for(int j=x1+1;j<=x2;j++) {
                        int next=prev+(point-prev)*(j-x1)/(x2-x1);
                        g.fill(j,Math.min(next,y),j+1,Math.max(next,y)+1,color);y=next;
                    }
                }
                prev=point;
            }
        }
        if(g.mouseX()<left || g.mouseX()>edge || g.mouseY()<Math.max(topY,top) || g.mouseY()>Math.min(bottom,end-1)) return;
        int n=(int)Math.round((double)(g.mouseX()-left)*last/(width-1));
        int px=left+n*(width-1)/last;
        g.fill(px,topY,px+1,bottom+1,t.muted);
        StringBuilder text=new StringBuilder(r.window.label(n));
        for(var e:r.series.entrySet()) {
            var a=e.getValue()[n];
            text.append("\n").append(name(e.getKey())).append("  ").append(usd(a.cost)).append("  /  ").append(compact(a.tokens()));
        }
        g.setTooltipForNextFrame(Component.literal(text.toString()),g.mouseX(),g.mouseY());
    }
}
