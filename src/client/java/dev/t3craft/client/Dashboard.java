package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Native full-window view with pinned controls and a scrollable, clipped document. */
abstract class Dashboard {
    final TerminalScreen ui;
    final String title;
    TerminalTheme t;
    Font font;
    int x,y,w,top,end,offset,max;
    private int length,oldWidth;
    private boolean dirty=true;
    private long epoch;
    private final List<Row> rows=new ArrayList<>();
    private record Row(int at,int height,Paint paint) {}
    interface Paint { void draw(GuiGraphicsExtractor g,int y); }
    Dashboard(TerminalScreen ui,String title) { this.ui=ui;this.title=title; }
    int height() { return Math.min(448,ui.height-14); }
    void open() { epoch=ui.ws.epoch;reset();refresh(); }
    void invalidate() { dirty=true; }
    void reset() { offset=max=0;invalidate(); }
    void scroll(int delta) { offset=Math.clamp(offset+delta,0,max); }
    void enter() {}
    boolean back() { return false; }
    boolean requiresConnection() { return true; }
    abstract void refresh();
    abstract void header(GuiGraphicsExtractor g);
    abstract void content();
    String caption() { return title; }
    void fetch(String name,JsonObject input,Consumer<JsonObject> result,Runnable failure) {
        ui.fetch(name,input,value->{result.accept(value);invalidate();},()->{failure.run();invalidate();});
    }
    void button(GuiGraphicsExtractor g,String s,int x,int y,int w,boolean active,Runnable action) {
        ui.button(g,s,x,y,w,16,active?t.primary:t.key,active?t.onPrimary:t.ink,action);
    }
    void label(GuiGraphicsExtractor g,String s,int x,int y,int width,int color) {
        ui.label(g,s,x,y,width,color);
    }
    void right(GuiGraphicsExtractor g,String s,int edge,int y,int color) {
        g.text(font,s,edge-font.width(s),y,color,false);
    }
    boolean hit(GuiGraphicsExtractor g,int left,int py,int width,int h,String title,Runnable action) {
        int a=Math.max(py,top),b=Math.min(py+h,end);
        return b>a && ui.region(g,left,a,width,b-a,title,action);
    }
    void add(int h,Paint paint) { rows.add(new Row(length,h,paint));length+=h; }
    void gap(int h) {length+=h;}
    static String quantity(long count,String unit) {
        return count+" "+unit+(count==1?"":"s");
    }
    void line(String s,int color) { add(13,(g,py)->label(g,s,x+3,py+2,w-6,color)); }
    void wrap(String s,int color) {
        for(var part:font.split(Component.literal(s),w-10)) add(12,(g,py)->g.text(font,part,x+4,py+2,color,false));
    }
    void markdown(String body) {
        if(body.isBlank()) return;
        var msg=new Workspace.Message("","assistant",body,false);
        var lines=new Markdown(font,w-12,msg,t,"",null).rows();
        for(int i=1;i<lines.size();i++) {
            var row=lines.get(i);
            if(row.image()!=null) continue; // PR text cannot open local media.
            add(12,(g,py)->{
                if(row.background()!=0) g.fill(x,py,x+w,py+12,row.background());
                g.text(font,row.text(),x+4+row.indent(),py+2,t.text,false);
            });
        }
    }
    void action(String name,Runnable action) {
        add(20,(g,py)->{
            boolean over=hit(g,x,py,w,18,"",action);
            g.fill(x,py,x+w,py+18,over?t.hover:t.side);
            label(g,"> "+name,x+5,py+5,w-10,t.blue);
        });
    }
    void draw(GuiGraphicsExtractor g) {
        t=ui.theme;font=ui.guiFont();
        int width=Math.min(690,ui.width-14),height=height();
        int a=(ui.width-width)/2,b=(ui.height-height)/2;
        x=a+12;y=b+8;w=width-24;top=y+40;end=b+height-12;
        if(oldWidth!=w) {oldWidth=w;invalidate();}
        var art=new TerminalArt(g);
        if(t==TerminalTheme.CLASSIC) g.fill(a,b,a+width,b+height,t.shell);
        else art.frame(a,b,width,height,t.shell);
        button(g,"<",x,y,18,false,ui::previous);
        label(g,caption(),x+24,y+4,w-100,t.ink);
        button(g,"Refresh",x+w-70,y,49,false,()->{if(!requiresConnection() || ui.ws.online && epoch==ui.ws.epoch) refresh();});
        button(g,"x",x+w-18,y,18,false,ui::closeDashboard);
        art.screen(x-5,top-4,w+10,end-top+8,t.shell,t.panel);
        if(requiresConnection() && (!ui.ws.online || epoch!=ui.ws.epoch)) {
            label(g,"Connection changed. Go back and reopen.",x+5,top+8,w-10,t.warning);return;
        }
        header(g);
        if(dirty) {
            rows.clear();length=0;dirty=false;
            content();
        }
        int visible=end-top;
        max=Math.max(0,length-visible);
        offset=Math.clamp(offset,0,max);
        g.enableScissor(x,top,x+w,end);
        for(Row row:rows) {
            if(row.at+row.height<=offset) continue;
            if(row.at>=offset+visible) break;
            row.paint.draw(g,top+row.at-offset);
        }
        g.disableScissor();
        ui.scrollbar(g,x+w+1,top,visible,offset,visible,max);
    }
}
