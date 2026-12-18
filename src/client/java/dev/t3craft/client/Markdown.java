package dev.t3craft.client;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import com.google.gson.JsonArray;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.commonmark.ext.gfm.tables.*;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;

/** Layout in Minecraft GUI units. No HTML, image loads, command links or chat packets. */
final class Markdown {
    static final int PAPER=0xffe6e9ed, MINT=0xff7be5bc, MUTED=0xffa5aeba, BLUE=0xff90bff9;
    static final FontDescription MONO = new FontDescription.Resource(Identifier.fromNamespaceAndPath("t3craft","mono"));
    static final Style BODY = Style.EMPTY.withColor(PAPER);
    static final Style FIXED = BODY.withFont(MONO);
    private static final Parser PARSER = Parser.builder().extensions(List.of(TablesExtension.create())).build();
    private static final Pattern TOKENS = Pattern.compile(
            "//.*|#.*|\"[^\"\\n]*+\"|'[^'\\n]*+'|\\b(?:class|public|private|static|final|var|void|new|import|package|"
            + "if|else|for|while|return|try|except|catch|throw|def|from|in|as|is|not|and|or|function|const|let|export|"
            + "async|await|true|false|null|None|True|False|int|boolean|String|str)\\b|\\b\\d+(?:\\.\\d+)?|\\b\\w+(?=\\()");
    record Row(FormattedCharSequence text, int background, int indent, String copy, ChatImage image) {
        Row(FormattedCharSequence text,int background,int indent,String copy) { this(text,background,indent,copy,null); }
    }
    private final String root;
    private final LinkedHashSet<ChatImage> pictures=new LinkedHashSet<>();
    private final List<Row> lines = new ArrayList<>();
    private final Font font;
    private final int width;
    private final int background;

    private final TerminalTheme theme;
    Markdown(Font font, int width, Workspace.Message m,TerminalTheme theme,String root,JsonArray files) {
        this.root=root;
        if(files!=null) for(var f:files.asList()) if (f.isJsonObject()) {
            var image=ChatImage.attachment(f.getAsJsonObject());
            if(image!=null) pictures.add(image);
        }
        this.theme=theme;
        this.font = font;
        this.width = width;
        boolean user = m.role().equals("user");
        background = user ? theme.user : 0;
        header(user?"You":m.streaming()?"T3 Code  ...":"T3 Code",user?theme.blue:theme.accent,m.text());
        Node doc = PARSER.parse(m.text());
        blocks(doc,0,"",BODY.withColor(theme.text),0);
        if (user && theme!=TerminalTheme.CLASSIC && lines.size()==2 && font.width(lines.get(1).text())+74<=width) {
            var head=lines.getFirst();
            var body=lines.removeLast();
            lines.set(0,new Row(FormattedCharSequence.composite(head.text(),Component.literal("   ").getVisualOrderText(),body.text()),
                    theme.user,0,m.text()));
        }
        for(var picture:pictures) lines.add(new Row(FormattedCharSequence.EMPTY,0,0,null,picture));
        lines.add(new Row(FormattedCharSequence.EMPTY,0,0,null));
    }
    List<Row> rows() { return lines; }
    private void header(String text, int color, String copy) {
        var title = font.plainSubstrByWidth(text,Math.max(30,width-48));
        lines.add(new Row(Component.literal(title).setStyle(Style.EMPTY.withColor(color).withBold(true))
                .getVisualOrderText(),color==MUTED ? theme.code : background,0,copy));
    }
    private void wrap(Component text,int indent,int bg) {
        for (var seq:font.split(text,width-indent)) lines.add(new Row(seq,bg,indent,null));
    }
    private void code(String label,String source,int indent) {
        header(label.isBlank()?"code":label,MUTED,source);
        for (String line:source.replace("\t","    ").replaceFirst("\\n$","").split("\n",-1)) {
            var out = Component.empty();
            var matcher = TOKENS.matcher(line);
            int i=0;
            while (matcher.find()) {
                if (matcher.start()>i) out.append(Component.literal(line.substring(i,matcher.start())).setStyle(FIXED));
                String token = matcher.group();
                int color = switch (token.charAt(0)) {
                    case '#','/' -> 0x8895a4;
                    case '"',39 -> 0xb3e6ab;
                    default -> Character.isDigit(token.charAt(0))?0xf9bd7a:
                            matcher.end()<line.length() && line.charAt(matcher.end())=='('?0x8bc8ff:0xdfa6fa;
                };
                out.append(Component.literal(token).setStyle(FIXED.withColor(color)));
                i=matcher.end();
            }
            if (i<line.length()) out.append(Component.literal(line.substring(i)).setStyle(FIXED));
            if (line.isEmpty()) lines.add(new Row(FormattedCharSequence.EMPTY,theme.code,indent,null));
            else wrap(out,indent,theme.code);
        }
    }
    private void blocks(Node parent,int indent,String prefix,Style style,int depth) {
        if (depth>20) return;
        indent = Math.min(indent,width/3);
        int index = parent instanceof OrderedList ol && ol.getMarkerStartNumber()!=null ? ol.getMarkerStartNumber() : 1;
        for (Node node=parent.getFirstChild();node!=null;node=node.getNext()) {
            switch(node) {
                case FencedCodeBlock f -> code(f.getInfo(),f.getLiteral(),indent);
                case IndentedCodeBlock c -> code("code",c.getLiteral(),indent);
                case BlockQuote b -> blocks(b,indent+6,"> ",style.withColor(theme.muted),depth+1);
                case ListItem l -> blocks(l,indent+5,parent instanceof OrderedList ? index++ + ". " : "• ",style,depth+1);
                case ThematicBreak ignored -> wrap(Component.literal("------").setStyle(style.withColor(theme.muted)),indent,background);
                case TableRow row -> {
                    var text = Component.empty();
                    for(Node c=row.getFirstChild();c!=null;c=c.getNext()) {
                        if (c!=row.getFirstChild()) text.append(Component.literal(" | ").setStyle(style.withColor(theme.muted)));
                        inline(c,text,row.getParent() instanceof TableHead?style.withBold(true).withColor(theme.accent):style,0);
                    }
                    wrap(text,indent,theme.light?theme.side:theme.code);
                }
                case HtmlBlock html -> wrap(Component.literal(html.getLiteral()).setStyle(style),indent,background);
                case Heading ignored -> {
                    var text=Component.literal(prefix);
                    inline(node,text,style.withBold(true).withColor(theme.accent),0);
                    wrap(text,indent,background);
                }
                case Paragraph ignored -> {
                    var text=Component.literal(prefix);
                    inline(node,text,style,0);
                    wrap(text,indent,background);
                }
                default -> blocks(node,indent,"",style,depth+1);
            }
            prefix="";
        }
    }
    private Style pictureLink(Style style,ChatImage ref) {
        pictures.add(ref);
        // TerminalScreen handles this marker itself. It never hands paths to the OS.
        return style.withUnderlined(true).withClickEvent(new ClickEvent.OpenFile(ref.id()));
    }
    private void inline(Node parent,MutableComponent out,Style style,int depth) {
        if (depth>24) return;
        for (Node n=parent.getFirstChild();n!=null;n=n.getNext()) {
            switch(n) {
                case Text t -> {
                    if(style.getClickEvent()==null) ChatImage.scan(t.getLiteral(),root,pictures);
                    out.append(Component.literal(t.getLiteral()).setStyle(style));
                }
                case Code c -> {
                    var ref=ChatImage.local(c.getLiteral(),root);
                    Style code=FIXED.withColor(theme.light?0x913413:0xffcb86);
                    if (ref!=null && style.getClickEvent()==null) code=pictureLink(code,ref);
                    out.append(Component.literal(c.getLiteral()).setStyle(code));
                }
                case StrongEmphasis e -> inline(e,out,style.withBold(true),depth+1);
                case Emphasis e -> inline(e,out,style.withItalic(true),depth+1);
                case SoftLineBreak ignored -> out.append("\n");
                case HardLineBreak ignored -> out.append("\n");
                case HtmlInline h -> out.append(Component.literal(h.getLiteral()).setStyle(style));
                case Image image -> {
                    var ref=ChatImage.local(image.getDestination(),root);
                    if(ref!=null) pictures.add(ref);
                    else if (!image.getDestination().startsWith("t3-context://")) {
                        try {
                            URI uri=URI.create(image.getDestination());
                            if(uri.getHost()!=null && java.util.Set.of("https","http").contains(uri.getScheme()))
                                out.append(Component.literal("Open external image").setStyle(style.withColor(theme.blue)
                                        .withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(uri))));
                        } catch(IllegalArgumentException ignored) {}
                    }
                }
                case Link link -> {
                    Style target = style.withColor(theme.blue);
                    var ref=ChatImage.local(link.getDestination(),root);
                    if(ref!=null) target=pictureLink(target,ref);
                    try {
                        URI uri=URI.create(link.getDestination());
                        if (uri.getHost()!=null && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())))
                            target=target.withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(uri));
                    } catch (IllegalArgumentException ignored) {}
                    inline(link,out,target,depth+1);
                }
                default -> inline(n,out,style,depth+1);
            }
        }
    }
}
