package dev.t3craft.client;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.Base64TextureProvider2d;
import net.minecraft.resources.Identifier;

import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.ChatImage.Kind.*;

/** Only visible pictures are requested. RPC and decoding stay off the rendering path. */
final class NativeMedia {
    private static final int LIMIT=12<<20;
    private static final int MAX_PENDING=4;
    private final Workspace ws;
    private final SequencedMap<Key,Entry> cache=new LinkedHashMap<>(32,.75f,true);
    private final Set<ChatImage> permitted=new HashSet<>();
    private long epoch=-1;
    private ConnectCatalog mirror;
    private int serial;
    private record Key(ChatImage image,boolean full) {}
    private record Pixels(String png,int w,int h) {}
    static final class Entry {
        Identifier texture;
        int w,h;
        boolean failed;
        boolean ready() { return texture!=null; }
        void draw(GuiGraphicsExtractor g,int x,int y,int width,int height) {
            if(!ready() || width<1 || height<1) return;
            double scale=Math.min((double)width/w,(double)height/h);
            int a=Math.max(1,(int)Math.round(w*scale)),b=Math.max(1,(int)Math.round(h*scale));
            int x0=x+(width-a)/2,y0=y+(height-b)/2;
            g.blit(texture,x0,y0,x0+a,y0+b,0f,1f,0f,1f);
        }
    }
    NativeMedia(Workspace ws) { this.ws=ws; }
    private void release(Entry e) {
        if(e.texture!=null) Minecraft.getInstance().getTextureManager().release(e.texture);
    }
    void close() {
        for(var e:cache.values()) release(e);
        cache.clear();permitted.clear();
    }
    boolean needsConsent(ChatImage image) { return image.kind()==EXTERNAL && !permitted.contains(image); }
    void allow(ChatImage image) { permitted.add(image); }
    void retry(ChatImage image) {
        cache.entrySet().removeIf(e->e.getKey().image.equals(image) && e.getValue().failed);
    }
    private static boolean remote(ChatImage image) {return image.kind()==ICON && image.name().contains("/");}
    Entry load(ChatImage image,boolean full) {
        if(ws.remote() && (image.kind()==LOCAL || image.kind()==EXTERNAL)) return null;
        if(remote(image) && mirror!=ws.connected) {
            mirror=ws.connected;
            cache.entrySet().removeIf(e->{
                if(!remote(e.getKey().image)) return false;
                release(e.getValue());return true;
            });
        }
        if(epoch!=ws.epoch) {
            close();
            epoch=ws.epoch;
        }
        Key key=new Key(image,full);
        Entry old=cache.get(key);
        if(old!=null) return old;
        if(!ws.online || needsConsent(image)) return null;
        int pending=0,large=0;
        for(var e:cache.entrySet()) {
            if(!e.getValue().ready() && !e.getValue().failed) pending++;
            if(e.getKey().full) large++;
        }
        if(pending>=MAX_PENDING) return null;
        if(full && large>0) cache.entrySet().removeIf(e->{
            if(!e.getKey().full) return false;
            release(e.getValue());return true;
        });
        if(cache.size()>=48) release(cache.pollFirstEntry().getValue());
        Entry entry=new Entry();
        cache.put(key,entry);
        int edge=image.kind()==ICON?48:full?2048:640;
        var connection=ws.wire;
        if(remote(image)) {
            // Remote workspace paths must never be handed to this computer's file or asset service.
            var bytes=ws.connected.icons().get(image.name());
            if(bytes==null) entry.failed=true;
            else ws.async(()->decode(bytes,edge),data->register(key,entry,data),()->entry.failed=true);
        } else if(image.kind()==LOCAL || image.kind()==EXTERNAL) {
            boolean allowed=permitted.contains(image);
            ws.async(()->decode(image.read(LIMIT,allowed),edge),data->register(key,entry,data),()->entry.failed=true);
        } else {
            long expected=epoch;
            ws.rpc("assets.createUrl",obj("resource",image.resource()),r->{
                if(expected!=ws.epoch || cache.get(key)!=entry) return;
                String path=str(r,"relativeUrl");
                if(!path.startsWith("/api/assets/")) { entry.failed=true;return; }
                ws.async(()->decode(connection.transfer(path,null,"",LIMIT),edge),
                        data->register(key,entry,data),()->entry.failed=true);
            },()->entry.failed=true);
        }
        return entry;
    }
    private void register(Key key,Entry entry,Pixels p) {
        if(cache.get(key)!=entry) return;
        var id=Identifier.fromNamespaceAndPath("t3craft","media/"+(++serial));
        Minecraft.getInstance().getTextureManager().registerProvider(id,new Base64TextureProvider2d(p.png));
        entry.texture=id;entry.w=p.w;entry.h=p.h;
    }
    private static Pixels decode(byte[] bytes,int edge) throws IOException {
        BufferedImage image;
        if(bytes.length>=22 && bytes[0]==0 && bytes[1]==0 && bytes[2]==1 && bytes[3]==0) {
            image=ico(bytes);
        } else image=raster(bytes,edge);
        int w=image.getWidth(),h=image.getHeight();
        if(Math.max(w,h)>edge) {
            double ratio=(double)edge/Math.max(w,h);
            w=Math.max(1,(int)(w*ratio));h=Math.max(1,(int)(h*ratio));
            var scaled=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            var g=scaled.createGraphics();
            try {
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,0,0,w,h,null);
            } finally { g.dispose(); }
            image=scaled;
        }
        var png=new ByteArrayOutputStream();
        if(!ImageIO.write(image,"png",png)) throw new IOException();
        return new Pixels(Base64.getEncoder().encodeToString(png.toByteArray()),w,h);
    }
    private static BufferedImage raster(byte[] data,int edge) throws IOException {
        try(var in=new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var readers=ImageIO.getImageReaders(in);
            if(!readers.hasNext()) throw new IOException();
            var reader=readers.next();
            try {
                reader.setInput(in,true,true);
                int w=reader.getWidth(0),h=reader.getHeight(0);
                if(w<1 || h<1 || w>16384 || h>16384 || (long)w*h>36000000) throw new IOException();
                var param=reader.getDefaultReadParam();
                int sample=Math.max(1,Math.max(w,h)/edge);
                param.setSourceSubsampling(sample,sample,0,0);
                return reader.read(0,param);
            } finally { reader.dispose(); }
        }
    }
    // Browser favicons can contain embedded PNGs or bottom-up, uncompressed BGRA frames.
    private static BufferedImage ico(byte[] data) throws IOException {
        var b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int count=Short.toUnsignedInt(b.getShort(4));
        if(count>256 || 6+count*16>data.length) throw new IOException();
        BufferedImage best=null;
        for(int i=0;i<count;i++) {
            int p=6+16*i,start=b.getInt(p+12),size=b.getInt(p+8);
            if(start<6+16*count || size<8 || start>data.length-size) continue;
            if(b.getInt(start)==0x474e5089) return raster(Arrays.copyOfRange(data,start,start+size),256);
            if(size<40 || b.getInt(start)!=40 || b.getShort(start+14)!=32 || b.getInt(start+16)!=0) continue;
            int w=b.getInt(start+4),h=b.getInt(start+8)/2;
            if(w<=0 || h<=0 || w>256 || h>256 || size<40+w*h*4 || (best!=null && best.getWidth()>=w)) continue;
            best=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<h;y++) for(int x=0;x<w;x++) best.setRGB(x,h-y-1,b.getInt(start+40+4*(y*w+x)));
        }
        if(best==null) throw new IOException();
        return best;
    }
}
