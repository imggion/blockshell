package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.Base64TextureProvider2d;
import net.minecraft.resources.Identifier;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.TerminalScreen.*;
import static dev.t3craft.client.Markdown.*;

/** Explicit file uploads and user-initiated T3 project RPCs. No local command execution. */
class ProjectPanels {
    final TerminalScreen ui;
    final Workspace w;
    String fileKey="";
    private static final int LIMIT=10<<20;
    private static final Identifier IMAGE=Identifier.fromNamespaceAndPath("t3craft","attachment");
    private record Preview(String data,int width,int height) {}
    private record Upload(JsonObject meta,byte[] content) {}
    private Preview image;
    private int generation;
    private String content="",shell="",shellStatus="";
    private JsonObject directory,git,refs;
    private final String terminalId="t3craft";
    ProjectPanels(TerminalScreen ui) { this.ui=ui;w=ui.ws; }

    void leave() {
        w.endStream();generation++;
        if (image!=null) Minecraft.getInstance().getTextureManager().release(IMAGE);
        image=null;
    }
    void files(String key) { fileKey=key;ui.go("Files"); }
    void drop(List<Path> paths) {
        if (paths.size()>10 || w.uploads+w.files(fileKey).size()+paths.size()>10) { w.error="Up to 10 files per draft.";return; }
        String key=fileKey;
        ui.query("Upload to "+(w.remote()?w.serverName:"local T3 Code")+"? Files go to the provider when you submit.\n"+
                String.join("\n",paths.stream().map(p->p.getFileName().toString()).toList()),null,"Upload",ignored->{
            if (!key.equals(fileKey)) return;
            w.error="";
            for (var p:paths) upload(key,p);
        });
    }
    private void upload(String key,Path path) {
        long version=w.epoch;
        T3Connection connection=w.wire;
        w.uploads++;
        Runnable fail=()->{w.uploads--;w.changes++;w.error="Could not upload. Use a regular file up to 10 MiB.";};
        w.async(()->{
            if (!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) || Files.size(path)>LIMIT) throw new IOException();
            byte[] data;
            try (var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) { data=in.readNBytes(LIMIT+1); }
            if (data.length==0 || data.length>LIMIT) throw new IOException();
            String mime=Objects.requireNonNullElse(Files.probeContentType(path),"application/octet-stream");
            String type=Set.of("image/png","image/jpeg","image/gif","image/webp").contains(mime)?"image":"file";
            return new Upload(obj("type",type,"mimeType",mime,"sizeBytes",data.length,"name",path.getFileName().toString()),data);
        },u->w.rpc("attachments.createUploadUrl",u.meta,r->{
            if (w.epoch!=version) return;
            String url=str(r,"relativeUrl");
            if (!url.matches("/api/attachments/upload/[A-Za-z0-9._-]+")) {fail.run();return;}
            w.async(()->connection.transfer(url,u.content,str(u.meta,"mimeType"),65536),unused->{
                w.uploads--; u.meta.addProperty("id",str(r,"attachmentId"));
                w.files(key).add(u.meta);w.changes++;ui.notice("Attached "+str(u.meta,"name"));
            },fail);
        },fail),fail);
    }
    private void fileList() {
        var list=w.files(fileKey);
        if (w.uploads>0) ui.text("Uploading "+w.uploads+" files. Stay in this thread.",WARN);
        if (!w.readOnly() || fileKey.startsWith("question:")) {
            ui.text("Drop files here to attach. Up to 10 MiB each.",MUTED);
            for (var f:list.asList()) {
                var j=f.getAsJsonObject();
                ui.option("View  /  "+str(j,"name"),()->preview(j));
                ui.option("Remove from draft",WARN,()->{list.remove(f);ui.invalidate();});
            }
        }
        ui.title("Conversation files");
        if (w.attachments.isEmpty()) ui.text("No files in loaded messages.");
        for (var a:w.attachments.values()) for (var f:a.asList()) if (f.isJsonObject()) {
            var j=f.getAsJsonObject();
            ui.option(str(j,"name")+"  /  "+str(j,"sizeBytes")+" bytes",()->preview(j));
        }
    }
    private void preview(JsonObject file) {
        content="Loading...";
        ui.go("Preview");
        int token=generation;
        var connection=w.wire;
        ui.fetch("assets.createUrl",obj("resource",obj("_tag","attachment","attachmentId",str(file,"id"))),r->{
            String path=str(r,"relativeUrl");
            if (!path.startsWith("/api/assets/")) {content="Unavailable.";return;}
            w.async(()->{
                byte[] data=connection.transfer(path,null,"",LIMIT);
                if ("image".equals(str(file,"type"))) return decode(data);
                if (data.length>524288) throw new IOException();
                String text=new String(data,StandardCharsets.UTF_8);
                if (text.indexOf(0)>=0) throw new IOException();
                return text;
            },value->{
                if (generation!=token) return;
                if (value instanceof Preview p) {
                    image=p;content="";
                    Minecraft.getInstance().getTextureManager().registerProvider(IMAGE,new Base64TextureProvider2d(p.data));
                } else content=value.toString();
                ui.invalidate();
            },()->{if (generation==token) {content="Preview unavailable. Open this file in T3 Code.";ui.invalidate();}});
        });
    }
    private static Preview decode(byte[] data) throws IOException {
        try (var in=new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var reader=ImageIO.getImageReaders(in).next();
            try {
                reader.setInput(in);
                int x=reader.getWidth(0),y=reader.getHeight(0);
                if (x>4096 || y>4096 || (long)x*y>8000000) throw new IOException();
                var png=new ByteArrayOutputStream();
                ImageIO.write(reader.read(0),"png",png);
                return new Preview(Base64.getEncoder().encodeToString(png.toByteArray()),x,y);
            } finally { reader.dispose(); }
        }
    }
    boolean hasImage() { return image!=null; }
    void picture(GuiGraphicsExtractor g,int x,int y,int width,int height) {
        if (image==null) return;
        double scale=Math.min((double)width/image.width,(double)height/image.height);
        int a=(int)(image.width*scale),b=(int)(image.height*scale);
        int x0=x+(width-a)/2,y0=y+(height-b)/2;
        g.blit(IMAGE,x0,y0,x0+a,y0+b,0f,1f,0f,1f);
    }

    static String tail(String s) { return s.length()>60000?"[Showing last 60,000 characters]\n"+s.substring(s.length()-60000):s; }
    void output(String s) {
        if (s.isBlank()) return;
        ui.option("Copy output",()->ui.copy(s));
        ui.code(tail(s));
    }
    private void folder(String path) {
        directory=null;
        if (!ui.page.equals("Directory")) ui.go("Directory",path);
        else { ui.target=path; ui.top(); ui.invalidate(); }
        var p=obj("cwd",w.cwd());
        if (!path.isBlank()) p.addProperty("directoryPath",path);
        ui.fetch("projects.listEntries",p,r->{if(ui.target.equals(path)) directory=r;});
    }
    private void directory() {
        if (directory==null) { ui.text("Loading files...");return; }
        if (!ui.target.isEmpty()) ui.option("..  /  "+ui.target,()->folder(ui.target.substring(0,Math.max(0,ui.target.lastIndexOf('/')))));
        for (var f:objects(directory,"entries")) {
            String path=str(f,"path");
            if ("directory".equals(str(f,"kind"))) ui.option(path+"/",MINT,()->folder(path));
            else ui.option(path,()->{
                ui.go("Preview");content="Loading...";
                ui.fetch("projects.readFile",obj("cwd",w.cwd(),"relativePath",path),r->
                        content=str(r,"contents")+(yes(r,"truncated")?"\n[Truncated by T3]":""));
            });
        }
        if (yes(directory,"truncated")) ui.text("Directory listing truncated.",WARN);
    }
    private void refreshGit() {
        git=refs=null;
        ui.fetch("vcs.refreshStatus",obj("cwd",w.cwd(),"localOnly",true),r->git=r);
        ui.fetch("vcs.listRefs",obj("cwd",w.cwd(),"limit",100),r->refs=r);
    }
    private void git() {
        ui.option("Refresh",this::refreshGit);
        if (git==null) return;
        if (!yes(git,"isRepo")) {ui.text("No repository here.");return;}
        ui.title("Branch  /  "+str(git,"refName"));
        for (var f:objects(child(git,"workingTree"),"files"))
            ui.text(str(f,"path")+"  +"+str(f,"insertions")+"  -"+str(f,"deletions"));
        if (!w.busy() && !w.readOnly()) {
            String cwd=w.cwd();
            ui.option("Pull",WARN,()->ui.confirm("Pull into "+cwd+"? Working files may change.",()->{
                if (cwd.equals(w.cwd()) && !w.busy()) w.write("vcs.pull",obj("cwd",cwd),this::refreshGit);
            }));
            for (var ref:objects(refs,"refs")) if (!yes(ref,"current") && !yes(ref,"isRemote")) {
                String name=str(ref,"name");
                ui.option("Switch  /  "+name,()->ui.confirm("Switch "+cwd+" to "+name+"? Working files may change.",()->{
                    if (cwd.equals(w.cwd()) && !w.busy()) w.write("vcs.switchRef",obj("cwd",cwd,"refName",name),this::refreshGit);
                }));
            }
        }
    }
    private JsonObject terminal() { return obj("terminalId",terminalId,"threadId",w.thread); }
    private void openShell() {
        if (w.thread.isEmpty() || w.readOnly() || !w.ready()) return;
        ui.go("Shell");shell="";shellStatus="Opening...";
        var p=terminal();p.addProperty("cwd",w.cwd());p.addProperty("cols",90);p.addProperty("rows",24);
        ui.fetch("terminal.open",p,r->{
            shell=str(r,"history");shellStatus=str(r,"status");
            var obs=terminal();obs.addProperty("maxHistoryBytes",60000);
            w.stream("terminal.observe",obs,e->{
                switch (str(e,"type")) {
                    case "snapshot","started","restarted" -> {var s=child(e,"snapshot");shell=str(s,"history");shellStatus=str(s,"status");}
                    case "output" -> shell=tail(shell+str(e,"data"));
                    case "closed","error","exited" -> shellStatus=str(e,"type");
                }
                ui.invalidate();
            });
        });
    }
    private void shell() {
        ui.title(w.cwd()+"  /  "+shellStatus);
        if (shellStatus.equals("running")) {
            ui.option("Run command",WARN,()->ui.query("Run in "+w.cwd(),"","Review",s->{
                String cwd=w.cwd();
                ui.confirm("Execute in "+cwd+"?\n"+s,()->{
                    if (!cwd.equals(w.cwd()) || !s.codePoints().allMatch(c->c>=32 || c=='\n')) return;
                    var p=terminal();p.addProperty("data",s+"\r"); w.write("terminal.write",p,null);
                });
            }));
            ui.option("Interrupt",()->{var p=terminal();p.addProperty("data","\u0003");w.write("terminal.write",p,null);});
            ui.option("Close shell",RED,()->ui.confirm("Stop this shell and its running command?",()->w.write("terminal.close",terminal(),ui::previous)));
        } else ui.option("Open shell",this::openShell);
        ui.code(tail(shell).replaceAll("\\x1B\\[[0-9;?]*[ -/]*[@-~]","").replaceAll("[\\p{Cntrl}&&[^\\n\\t]]",""));
    }
    void projectPanel() {
        switch(ui.page) {
            case "Files" -> fileList();
            case "Directory" -> directory();
            case "Preview" -> output(content);
            case "Git" -> git();
            case "Shell" -> shell();
            case "Project" -> {
                ui.title(w.cwd());
                ui.text("Additional permissions may require pair-tools.command. Reconnect after pairing.",MUTED);
                ui.option("Browse project files",()->folder(""));
                ui.option("Git status and branches",()->{ui.go("Git");refreshGit();});
                if (!w.thread.isEmpty() && !w.readOnly()) {
                    ui.option("Open T3 shell",WARN,()->ui.confirm("Start a local shell in "+w.cwd()+"?",this::openShell));
                    ui.option("Open URL in T3 desktop preview",()->ui.query("HTTP or HTTPS URL","","Open",s->{
                        if (s.matches("https?://[^\\s]+")) w.write("preview.open",obj("threadId",w.thread,"url",s,"reveal",true),
                                ()->ui.notice("Opened in T3 Code"));
                        else w.error="Use an HTTP or HTTPS URL.";
                    }));
                }
            }
        }
    }
}
