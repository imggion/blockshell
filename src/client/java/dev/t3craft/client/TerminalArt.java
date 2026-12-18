package dev.t3craft.client;

import static dev.t3craft.client.TerminalTheme.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Pixel art painted in logical GUI pixels, shared by live screens and the appearance picker. */
final class TerminalArt {
    private final GuiGraphicsExtractor g;
    private static final int BLACK=0xff0a0c11,WHITE=0xfffcfffb,BRASS=0xffc58a40;
    private static final String[] ICONS={
        "............ / .##########. / .#++++++++#. / .#+......+#. / .#+......+#. / .#+......+#. / .#++++++++#. / .####+#####. / ...#+#...... / ..#+#....... / ..##........ / ............",
        "............ / ...####..... / ..#++++#.... / ..#++++#.##. / ..#++++#.+#. / ...####..##. / ............ / ..######.##. / .#++++++#.+# / .#++++++#.+# / .########### / ............",
        "............ / .....##..... / ....#+#..... / ....#+#..... / ...#++#..##. / .##+#++##+#. / #++##+#++#.. / .##..#+##... / .....#+#.... / .....##..... / ............ / ............",
        "...####..... / .##++++###.. / .#+####++#.. / .#+....#+#.. / .#+++++++#.. / .#+####++#.. / .#+++++++#.. / .#+####++#.. / .#+++++++#.. / .#+####++#.. / .#########.. / ............",
        "............ / ..###..###.. / ..#+#..#+#.. / ..###..###.. / ...#....#... / ...#...##... / ...####..... / ...#........ / ..###....... / ..#+#....... / ..###....... / ............",
        "............ / .....##..... / ..###++###.. / ..#++++++#.. / .#++#..#++#. / .#++#..#++#. / ..#++++++#.. / ..##++++##.. / ....#++#.... / .....##..... / ............ / ............",
        "............ / .....####... / ....#++++#.. / ...#+####+#. / ..#+#..##+#. / .#+#..#+#+#. / #+#..#+##+#. / #+#.#+##+#.. / #+##+##+#... / .#++##+#.... / ..####...... / ............",
        "............ / .##########. / #++++++++++# / #++++++++++# / #++++++++++# / #+##+##+##+# / #+##+##+##+# / #++++++++++# / #++++++++++# / #++++++++++# / .##########. / ............",
        "....####.... / .##.#++#.##. / .#+##++##+#. / .#++++++++#. / ##++####++## / #+++#..#+++# / #+++#..#+++# / ##++####++## / .#++++++++#. / .#+##++##+#. / .##.#++#.##. / ....####....",
        "..##...##... / .#++#.#++#.. / #++++#.#++#. / .#++#.##++## / ..##....#++# / .#++#...#++# / .#++#...#++# / .#++#....##. / ..##....#++# / .#++#..#+++# / .#++#...#++# / ..##.....##.",
        ".....##..... / ....#++#.... / ....#++#.... / ....#++#.##. / .##.#++##++# / #++##++##++# / #++##++##++# / #++##++##++# / #++##++##++# / #++##++##++# / #++##++##++# / .##..##..##.",
        "............ / ....##...... / ...#+#...... / ..#++######. / .#+++++++++# / #++++++++++# / .#+++++++++# / ..#++######. / ...#+#...... / ....##...... / ............ / ............",
        "............ / .##########. / #++++++++++# / #+####++##+# / #++++++++++# / .##########. / .##########. / #++++++++++# / #+####++##+# / #++++++++++# / .##########. / ............"
    };
    private static final String[][] PIXELS=java.util.Arrays.stream(ICONS).map(s->s.split(" / ")).toArray(String[][]::new);
    TerminalArt(GuiGraphicsExtractor graphics) { this.g=graphics; }
    void rect(int x,int y,int w,int h,int color) { g.fill(x,y,x+w,y+h,color); }
    static int shift(int c,int amount) {
        return 0xff000000 | Math.clamp((c>>16&255)+amount,0,255)<<16
                | Math.clamp((c>>8&255)+amount,0,255)<<8 | Math.clamp((c&255)+amount,0,255);
    }
    void plate(int x,int y,int w,int h,int c,int light,int dark,int b) {
        rect(x,y,w,h,dark);rect(x,y,w-b,h-b,light);
        rect(x+b,y+b,w-b*2,h-b*2,c);
        if (b>1) {rect(x+w-b,y,b,b,shift(c,5));rect(x,y+h-b,b,b,shift(c,-10));}
    }
    void raised(int x,int y,int w,int h,int c) { plate(x,y,w,h,c,shift(c,54),shift(c,-56),2); }
    void slot(int x,int y,int w,int h,int base,int inside) {
        plate(x,y,w,h,inside,shift(base,-76),shift(base,52),2);
    }
    void cut(int x,int y,int w,int h,int c) {
        rect(x+3,y,w-6,h,c);rect(x+1,y+1,w-2,h-2,c);rect(x,y+3,w,h-6,c);
    }
    void frame(int x,int y,int w,int h,int c) {
        cut(x+1,y+4,w,h,0x99000000);
        cut(x,y,w,h,BLACK);
        cut(x+2,y+2,w-4,h-4,shift(c,-54));
        cut(x+2,y+2,w-6,h-6,shift(c,56));
        cut(x+4,y+4,w-9,h-9,c);
        rect(x+4,y+h-6,w-9,1,shift(c,-18));
    }
    void glyph(int id,int x,int y,int c) {
        var icon=PIXELS[id];
        for (int j=0;j<icon.length;j++) for (int i=0;i<icon[j].length();i++) {
            char v=icon[j].charAt(i);
            if (v!='.') rect(x+i,y+j,1,1,v=='#'?BLACK:j<4?shift(c,42):c);
        }
    }
    void bolt(int x,int y,int metal) {
        rect(x,y,5,5,BLACK);plate(x+1,y+1,3,3,metal,shift(metal,66),shift(metal,-43),1);
    }
    void vents(int x,int y,int n,int c) {
        for(int i=0;i<n;i++) {rect(x+i*4,y,2,7,shift(c,45));rect(x+i*4,y,2,6,shift(c,-65));}
    }
    void led(int x,int y,int c) {
        rect(x-1,y-1,6,6,BLACK);plate(x,y,4,4,c,shift(c,44),shift(c,-60),1);
    }
    void screen(int x,int y,int w,int h,int frame,int bg) {
        slot(x,y,w,h,frame,BLACK);
        rect(x+3,y+3,w-6,h-6,bg);
        rect(x+3,y+3,w-6,1,shift(bg,-9));
    }
    void cube(int x,int y,int c) {
        for (int i=0;i<12;i++) {
            int k=Math.min(i,11-i)/2;
            rect(x+i,y+2-k,1,8+k*2,BLACK);
            if (i==0 || i==11) continue;
            rect(x+i,y+3-k,1,k*2+1,shift(c,51));
            rect(x+i,y+4+k,1,5,i<6?c:shift(c,-45));
        }
    }
    void server(int x,int y,int color,int led) {
        for(int i=0;i<2;i++) {
            int a=y+5*i;
            rect(x,a,11,4,color);
            rect(x+1,a+1,9,2,BLACK);
            rect(x+7,a+1,2,2,led);
        }
    }
    void terminal(int x,int y,int color,int led) {
        rect(x,y,17,13,BLACK);
        plate(x+1,y+1,15,11,color,shift(color,51),shift(color,-43),1);
        rect(x+3,y+3,11,7,0xff0b1c20);
        rect(x+5,y+4,1,1,led);rect(x+6,y+5,1,1,led);rect(x+5,y+6,1,1,led);
        rect(x+8,y+7,4,1,led);rect(x+6,y+13,5,1,BLACK);rect(x+4,y+14,9,1,BLACK);
    }
    void key(int x,int y,int w,int h,int color,boolean over) {
        rect(x,y,w,h,BLACK);
        int face=over?shift(color,16):color;
        int b=h>=17?2:1;
        plate(x+1,y+1,w-2,h-2,face,shift(face,43),shift(face,-49),b);
        if(over) g.outline(x+1,y+1,w-2,h-2,WHITE);
    }

    private static final String[] AVELY_MARK={
        "......########..","..#############.",".##############.","########..######",
        "######.....#####","######.......###","###########...##","############..##",
        "####.....####..#","###........##..#","###...###......#","###...####....##",
        ".###...##.....##",".####........##.",".######......##.","..########....#."
    };
    void emblem(TerminalTheme t,int x,int y) {
        switch(t) {
            case AVELY -> {
                for (int j=0;j<AVELY_MARK.length;j++) {
                    var row=AVELY_MARK[j];
                    for (int i=0;i<row.length();i++) if (row.charAt(i)=='#') rect(x+i,y+j,1,1,0xff09b15e);
                }
            }
            case AMETHYST -> cluster(x,y);
            case SAKURA -> blossom(x+8,y+7,2);
            case PHOSPHOR -> terminal(x,y,0xff6e7c7d,t.accent);
            case COPPER -> terminal(x,y,0xffd68c4f,t.accent);
            case WORKBENCH -> glyph(3,x+2,y+2,0xffffedaa);
            default -> terminal(x,y,0xff808685,0xff8ef3b0);
        }
    }
    private void crystal(int x,int y,int h,int color) {
        for(int i=0;i<7;i++) {
            int k=Math.abs(i-3);
            rect(x+i,y+k,1,h-k-k/2,0xff231530);
            if(i>0 && i<6) {
                rect(x+i,y+k+1,1,h-k-k/2-2,shift(color,i<3?40:i==3?0:-54));
                rect(x+i,y+k+1,1,3-k,shift(color,75));
            }
        }
        rect(x+2,y+4,1,3,0xfffbe9ff);
    }
    private void cluster(int x,int y) {
        crystal(x,y+5,10,0xff8067d4);
        crystal(x+10,y+3,12,0xff9473e4);
        crystal(x+5,y,16,0xffcc86f8);
    }
    private void star(int x,int y,int c) {
        rect(x-2,y,5,1,c); rect(x,y-2,1,5,c);rect(x,y,1,1,WHITE);
    }
    private void blossom(int x,int y,int s) {
        for (int i=0;i<5;i++) {
            int px=x+(i==0?0:i==1?-2:i==2?2:i==3?-1:1)*s,py=y+(i==0?-2:i<3?0:2)*s;
            cut(px-s-1,py-s-1,2*s+3,2*s+3,0xff923958);
            rect(px-s,py-s,2*s+1,2*s+1,0xffffd6dc);
            rect(px-s,py-s,2*s,1,0xfffff8e9);
        }
        rect(x-s,y-s,2*s+1,2*s+1,0xffc35678);
        rect(x-1,y-1,3,3,0xffffcb71);
    }
    void casing(TerminalTheme t,int width,int height,int top,int divider) {
        int base=t.shell;
        frame(4,top,width-9,height-top-5,base);
        switch (t) {
            case WORKBENCH -> {
                for(int y=top+7;y<height-13;y+=17) {
                    rect(9,y,width-20,1,0xff66351d);
                    rect(9,y+1,width-20,1,0xffbc7334);
                    for(int i=13;i<width-42;i+=38)
                        rect(i,y+4+((i+y)%5),11+(i%13),1,0xffa65e31);
                }
                rect(11,top+6,width-23,20,0xff703c2d);
            }
            case COPPER -> {
                if(divider>36) {
                    raised(9,top+5,divider-6,height-top-15,0xff247474);
                    raised(divider-2,top+9,15,12,0xffc57744);
                    bolt(divider+3,top+12,BRASS);
                }
                rect(width-38,top+25,1,height-top-38,0xff112e38);
                rect(width-37,top+25,1,height-top-38,0xff3d6c78);
            }
            case PHOSPHOR -> {
                if(width>=560) {
                    for(int x:new int[]{11,width-17}) bolt(x,height-23,0xff9ca796);
                    vents(23,height-26,6,base);
                    vents(width-49,height-26,6,base);
                }
            }
            case AVELY -> {
                rect(10,height-12,width-21,2,0xff09b15e);
                rect(10,top+4,width-21,1,WHITE);
            }
            case AMETHYST -> {
                rect(11,top+4,width-23,1,0xffffce7e);
                rect(11,height-12,width-23,1,0xffc89960);
                for(int x=20;x<width-14;x+=47) {
                    star(x,height-11,0xffffdb91);
                    rect(x+11,height-11,2,1,0xfff5ccff);
                }
            }
            case SAKURA -> {
                rect(10,height-12,width-22,2,0xff89344d);
                rect(10,top+4,width-22,1,0xffa04957);
                for (int x=18;x<width-18;x+=72) {
                    rect(x+7,height-13,5,2,0xff626f5a);
                    rect(x+11,height-14,3,2,0xff869e73);
                    blossom(x,height-11,1);
                }
            }
            default -> {}
        }
    }
    void trim(TerminalTheme t,int divider,int top,int bottom) {
        if (divider<40) return;
        int x=divider+3;
        switch(t) {
            case WORKBENCH -> {
                rect(x,top,5,bottom-top,0xff592c24);
                for(int y=top+18;y<bottom-5;y+=36) {
                    rect(x-4,y,13,5,BLACK);
                    plate(x-3,y+1,11,3,BRASS,0xffffca65,0xff865625,1);
                }
            }
            case COPPER -> {
                for(int y:new int[]{top+9,bottom-23}) {
                    raised(x-2,y,9,16,0xffc97d44);
                    bolt(x,y+5,BRASS);
                }
            }
            case AMETHYST -> {
                for(int y=top+11;y<bottom;y+=29) star(x+2,y,0xffffce8c);
            }
            case SAKURA -> {
                for(int y=top+12;y<bottom-4;y+=43) {
                    rect(x+1,y-7,1,14,0xff984d57);
                    rect(x+2,y+4,3,2,0xff647d5a);
                    blossom(x+1,y,1);
                }
            }
            case AVELY -> {
                for(int y=top+13;y<bottom-6;y+=10) rect(x+2,y,1,3,0xffbabeb6);
            }
            default -> {}
        }
    }
    // These small landscapes only occupy unused space beneath Active. Never paint over a row.
    void landscape(TerminalTheme t,int x,int y,int w,int h) {
        if(w<70 || h<32) return;
        int bottom=y+h, cx=x+w/2;
        switch(t) {
            case AMETHYST -> {
                for(int i=1;i<=6;i++) rect(x,bottom-30+(i-1)*5,w,5,shift(t.side,i*4));
                for (int i=0;i<w/4;i++) rect(x+(13+i*29)%w,bottom-8-(i*17)%24,1,1,0xffac95da);
                star(x+14,bottom-23,0xffffda8b);
                star(cx+13,bottom-15,0xffffda8b);
                star(x+w-11,bottom-28,0xfffbc3ff);
                cut(cx-11,bottom-28,12,12,0xfffce4b5);
                cut(cx-7,bottom-29,10,10,shift(t.side,8));
                for(int i=0;i<w;i+=3) {
                    int ridge=3+Math.abs(i*11%37-18)/4+Math.abs(i-w/2)/10;
                    rect(x+i,bottom-ridge,Math.min(3,w-i),ridge,0xff201939);
                }
                cluster(x+4,bottom-18);
                crystal(x+21,bottom-11,10,0xff9876df);
                crystal(x+w-29,bottom-15,13,0xff7967d4);
                crystal(x+w-21,bottom-22,20,0xffb392f3);
                crystal(x+w-13,bottom-14,13,0xffbd7bdc);
                rect(x,bottom-2,w,2,0xff191329);
            }
            case SAKURA -> {
                for(int i=1;i<=6;i++) rect(x,bottom-30+(i-1)*5,w,5,0xffffe6d9-i*0x000202);
                cut(cx+8,bottom-26,15,15,0xfff6908b);
                rect(cx+16,bottom-17,16,2,0xffffdbc9);
                for (int i=0;i<9;i++) {
                    int half=i*3+4;
                    rect(cx-half,bottom-21+i*2,half*2,2,i<3?0xfffffaf1:0xffae8796);
                    if (i>=2) rect(cx+2-i,bottom-21+i*2,half+i-2,2,i<3?0xffead5d6:0xff906e82);
                }
                for(int i=0;i<w;i+=4) {
                    int ridge=4+(i*7%5)+Math.abs(i-w/2)/10;
                    rect(x+i,bottom-ridge,Math.min(4,w-i),ridge,0xff745065);
                }
                for(int i=0;i<7;i++) rect(x+4*i,bottom-30+i,5,2,0xff703c4d);
                rect(x+5,bottom-26,2,9,0xff703c4d);
                blossom(x+6,bottom-18,1);blossom(x+13,bottom-26,1);blossom(x+25,bottom-23,1);
                blossom(x+w-8,bottom-10,1);
                for(int i=0;i<6;i++) rect(x+4+(i*13)%(w-6),bottom-3-(i*7)%15,2,1,0xffff9ead);
            }
            case AVELY -> {
                // A tiny pixel ribbon and a row of profile widgets, inspired by Avely's landing page.
                for (int i=0;i<w;i+=2) {
                    int r=i*64/w;
                    int a=2+(r<22?r:r<38?44-r:r-32)/3;
                    rect(x+i,bottom-a,Math.min(2,w-i),a,0xffc7ead3);
                }
                int[] face={0xfff8d776,0xff171917,0xff09b15e};
                for(int i=0;i<3;i++) {
                    int u=cx-26+i*18,v=bottom-(i==1?29:24);
                    cut(u,v+2,16,16,0xffb2ccbb);cut(u,v,16,16,face[i]);
                    if (i==1) {
                        rect(u+4,v+4,8,2,WHITE); rect(u+4,v+8,6,2,WHITE);rect(u+4,v+12,4,1,WHITE);
                    } else if (i==0) {
                        rect(u+4,v+9,2,3,BLACK);rect(u+7,v+6,2,6,BLACK);rect(u+10,v+4,2,8,BLACK);
                    } else {
                        rect(u+4,v+4,8,8,WHITE);rect(u+6,v+6,4,4,face[i]);rect(u+11,v+3,2,2,WHITE);
                    }
                }
                star(cx-32,bottom-26,0xff09b15e);star(cx+31,bottom-17,0xff09b15e);
            }
            default -> {}
        }
    }
}
