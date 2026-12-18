package dev.t3craft.client;

import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import static dev.t3craft.client.Markdown.*;
import static dev.t3craft.client.TerminalScreen.*;

/** Per-profile appearance. Shell and text palettes stay separate so light cases can hold dark displays. */
enum TerminalTheme {
    QUARTZ("Quartz", Layout.TABS,
            0xc7c9c7,0xa2a5a5,0x262832,0x71bd7d,0x102816,
            0x161f29,0x343d46,0x445667,0x225348,0xf6f9fc,0x8ef3b0,0xc0ccd6,0x99d1ff,0x293949,0x0c131c),
    COPPER("Copper", Layout.RAIL,
            0x244553,0x267875,0xe6fffb,0xe39858,0x291913,
            0x102530,0x0d3036,0x1b5053,0x185851,0xeafbf4,0x6aefd4,0xa1c6c7,0xffcf84,0x20404b,0x081a21),
    WORKBENCH("Workbench", Layout.KEYS,
            0x874624,0x89502d,0xfff1cf,0xf2bd54,0x402413,
            0xfae9c2,0xf1d8a2,0xe7bf80,0xe4c17e,0x40281d,0x115647,0x65452e,0x842f18,0xefcf97,0x253734),
    PHOSPHOR("Phosphor", Layout.KEYS,
            0x3d464a,0x4c575c,0xf2f9ee,0x9aca83,0x112217,
            0x091d17,0x0c241b,0x193e2f,0x214b36,0xd4ffda,0xbaf784,0x96c69e,0x77e59e,0x153929,0x122f22),
    CLASSIC("Classic", Layout.FLAT,
            0x202731,0x202731,0xe6e9ed,0x2a423e,0x7be5bc,
            0x171c24,0x202731,0x354252,0x2a423e,0xe6e9ed,0x7be5bc,0xa5aeba,0x90bff9,0x253340,0x0f131a),
    AVELY("Avely", Layout.TABS,
            0xf8f6f0,0xe3e2da,0x121411,0x09b15e,0x021809,
            0xfffefa,0xf3f2eb,0xe2ece2,0xc5f4d8,0x161815,0x006e3b,0x525850,0x194ca0,0xe1f8e9,0x121c18),
    AMETHYST("Amethyst", Layout.TABS,
            0x483568,0x684d8f,0xfff2d5,0xcb9eff,0x201636,
            0x15132b,0x221b40,0x41305c,0x52336d,0xf9edff,0xffdb91,0xcebfe7,0xc0adff,0x30264b,0x0d0b1c),
    SAKURA("Sakura", Layout.TABS,
            0xe9a8a9,0xf9d6c6,0x4d202e,0x902f52,0xfff6ec,
            0xfff7e9,0xffe6d9,0xf8cdca,0xf3bbc2,0x442732,0x882047,0x734457,0x135c59,0xffdfdf,0x32232f);

    enum Layout { TABS, RAIL, KEYS, FLAT }
    final String label;
    final Layout layout;
    final int shell,key,ink,primary,onPrimary,panel,side,hover,selected,text,accent,muted,blue,user,code;
    final boolean light;
    final int warning,danger;
    TerminalTheme(String label,Layout layout,int shell,int key,int ink,int primary,int onPrimary,
                  int panel,int side,int hover,int selected,int text,int accent,int muted,int blue,int user,int code) {
        this.label=label;this.layout=layout;
        this.shell=opaque(shell);this.key=opaque(key);this.ink=opaque(ink);
        this.primary=opaque(primary);this.onPrimary=opaque(onPrimary);
        this.panel=opaque(panel);this.side=opaque(side);this.hover=opaque(hover);
        this.selected=opaque(selected);this.text=opaque(text);this.accent=opaque(accent);
        this.muted=opaque(muted);this.blue=opaque(blue);this.user=opaque(user);this.code=opaque(code);
        light=(panel>>16)>180;
        warning=light?0xff773800:WARN;
        danger=light?0xff972d33:RED;
    }
    private static int opaque(int c) { return 0xff000000|c; }
    int tone(int role) {
        return switch(role) {
            case PAPER -> text; case MINT -> accent; case MUTED -> muted; case BLUE -> blue;
            case RED -> danger; case WARN -> warning;
            case SIDE -> side; case ACTIVE -> selected; case HOVER -> hover; case PANEL -> panel;
            default -> role;
        };
    }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("t3craft.theme"); }
    static TerminalTheme load() { return read(file()); }
    static TerminalTheme read(Path path) {
        try {
            return valueOf(Files.readString(path).strip().toUpperCase(Locale.ROOT));
        } catch (IOException | IllegalArgumentException e) { return QUARTZ; }
    }
    void save() throws IOException { save(file()); }
    void save(Path path) throws IOException {
        Path dir=path.getParent();
        Files.createDirectories(dir);
        Path stage=Files.createTempFile(dir,"t3craft-theme-", ".tmp");
        try {
            Files.writeString(stage,name().toLowerCase(Locale.ROOT)+"\n");
            try { Files.move(stage,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(stage,path,StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(stage); }
    }
}
