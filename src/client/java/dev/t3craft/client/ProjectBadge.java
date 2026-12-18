package dev.t3craft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import static dev.t3craft.client.T3Connection.str;
import static dev.t3craft.client.Conversation.first;
import java.util.Locale;

final class ProjectBadge {
    private static final String[] GLOBE={
        "....####....","..##....##..",".#..#..#..#.",".#..#..#..#.",
        "#..#....#..#","############","#..#....#..#","#..#....#..#",
        ".#..#..#..#.",".#..#..#..#.","..##....##..","....####...."};
    private static final String[] SCRATCH={
        ".###.##.###.","#..........#","#..........#","............",
        "#..........#","#..........#","............","#..........#",
        "#..........#","#..#.##.###.","#.#.........","##.........."};
    private static final String[] FOLDER={
        "............","#####.......","#....#......","#.....######","#..........#",
        "#..........#","#..........#","#..........#","#..........#","#..........#","############","............"};
    private static int color(String color) {
        return switch(color) {
            case "red" -> 0xffff6973;case "orange" -> 0xffff9948;
            case "amber","yellow" -> 0xffffd446;case "lime" -> 0xffb5fb47;
            case "green","emerald" -> 0xff27e58d;case "cyan","teal" -> 0xff52e6ea;
            case "blue","sky" -> 0xff7bbcff;case "indigo","violet" -> 0xffa4a4ff;
            case "purple","fuchsia" -> 0xffd58bff;case "pink" -> 0xffff75c0;
            case "rose" -> 0xffff6389;default -> 0xffc7cfda;
        };
    }
    private static final String[] PALETTE={"gray","red","orange","amber","yellow","lime","green",
            "emerald","teal","cyan","sky","blue","indigo","violet","purple","fuchsia","pink","rose"};
    // T3's automatic monograms use a normalized project title and a rolling palette index.
    private static String normalized(String title) {
        return java.text.Normalizer.normalize(title,java.text.Normalizer.Form.NFKC).strip();
    }
    static String automaticColor(String title) {
        String key=normalized(title).toLowerCase(Locale.US);
        int n=(key.isBlank()?"project":key).codePoints().reduce(0,(i,c)->(i*31+c)%PALETTE.length);
        return PALETTE[n];
    }
    static String initials(String title) {
        var words=java.util.regex.Pattern.compile("[\\p{L}\\p{N}]+").matcher(normalized(title));
        if(!words.find()) return "PR";
        String first=words.group();
        int a=first.codePointAt(0),last=first.codePointBefore(first.length());
        boolean many=false;
        while(words.find()) { last=words.group().codePointAt(0);many=true; }
        if(!many && first.length()==Character.charCount(a)) return first.toUpperCase(Locale.ROOT);
        int b=first.codePoints().skip(1).filter(Character::isDigit).findFirst().orElse(last);
        return new String(new int[]{Character.toUpperCase(a),Character.toUpperCase(b)},0,2);
    }
    static void draw(GuiGraphicsExtractor g,Font font,NativeMedia media,Workspace.Project p,int x,int y,int size,boolean light) {
        var icon=p.icon();
        String kind=str(icon,"kind");
        if(kind.isBlank() && !p.cwd().isBlank()) {
            var entry=media.load(ChatImage.icon(p),false);
            if(entry!=null && entry.ready()) { entry.draw(g,x,y,size,size);return; }
        }
        int tint=color(str(icon,"color"));
        String text=first(icon,"text","monogramText","monogram","emoji");
        var art=new TerminalArt(g);
        if(kind.equals("lucide") && text.isBlank()) {
            String[] pixels=switch(str(icon,"name")) {
                case "globe-2","globe","earth" -> GLOBE;
                case "message-square-dashed" -> SCRATCH;
                case "folder","folder-open" -> FOLDER;
                default -> null;
            };
            if(pixels!=null) {
                if(light) tint=TerminalArt.shift(tint,-99);
                for(int j=0;j<12;j++) for(int i=0;i<12;i++)
                    if(pixels[j].charAt(i)=='#') art.rect(x+(size-12)/2+i,y+(size-12)/2+j,1,1,tint);
                return;
            }
        }
        if(text.isBlank()) {
            text=initials(p.title());
            if(kind.isBlank()) tint=color(automaticColor(p.title()));
        }
        if(!kind.equals("emoji")) art.cut(x,y,size,size,0xff000000|((tint>>3)&0x1f1f1f)+0x090612);
        String glyph=font.plainSubstrByWidth(text,size);
        g.text(font,glyph,x+(size-font.width(glyph)+1)/2,y+(size-8)/2,tint,false);
    }
}
