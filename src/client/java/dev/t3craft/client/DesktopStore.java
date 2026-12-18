package dev.t3craft.client;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.compression.Snappy;
import java.io.IOException;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32C;

/**
 * Read-only adapter for the T3 desktop shell mirror on macOS. Never opens LevelDB
 * for writing, takes its lock, copies the DB or asks Electron for credentials.
 * Only shell and server-config keys in the connection-runtime database are retained.
 */
final class DesktopStore {
    private static final int MAX_FILE=32<<20, MAX_VALUE=8<<20;
    private static final String DB="t3code_app_0.indexeddb";
    private static final byte[] NAME="t3code:connection-runtime".getBytes(StandardCharsets.UTF_16BE);
    private record Record(long sequence,byte[] value) {}
    private final Map<String,Record> records=new HashMap<>();
    private final Path folder;
    private final int database;
    private DesktopStore(Path folder,int database) {this.folder=folder;this.database=database;}

    static DesktopStore read(Path folder) throws IOException {
        var path=folder.resolve(DB+".leveldb");
        var data=new DesktopStore(folder,1);
        try(var files=Files.list(path)) {
            for(var f:files.filter(p->p.getFileName().toString().matches("[0-9]+\\.(ldb|log)")).limit(128).toList()) {
                var in=buffer(readFile(f,MAX_FILE));
                if(f.toString().endsWith(".ldb")) data.table(in); else data.log(in);
            }
        }
        byte[] db=data.get("database");
        if(db.length!=1 || db[0]!=data.database || !"shell".equals(data.storeName(2)) || !"server-config".equals(data.storeName(4)))
            throw new IOException("Unknown T3 desktop cache format");
        return data;
    }
    private String storeName(int store) {return new String(get("store"+store),StandardCharsets.UTF_16BE);}
    private byte[] get(String key) {return records.getOrDefault(key,new Record(0,new byte[0])).value;}
    Set<String> environments() {
        var ids=new TreeSet<String>();
        for(var e:records.entrySet()) if(e.getKey().startsWith("2/1/") && e.getValue().value.length>0)
            ids.add(e.getKey().substring(4));
        return ids;
    }
    String document(int store,String environment) throws IOException {
        if(store!=2 && store!=4) throw new IOException();
        var in=buffer(get(store+"/1/"+environment));
        varint(in);in=in.slice(); // object version
        if(in.remaining()<4) throw new IOException();
        if(in.get(in.position())==-1 && in.get(in.position()+1)==17 && in.get(in.position()+2)==1) {
            var ext=buffer(get(store+"/3/"+environment));
            if(ext.get()!=0) throw new IOException();
            int id=varint(ext);
            Path file=folder.resolve(DB+".blob").resolve(Integer.toHexString(database))
                    .resolve(String.format(Locale.ROOT,"%02x",(id>>8)&255)).resolve(Integer.toHexString(id));
            in=buffer(readFile(file,MAX_VALUE));
        }
        if(in.get(0)==-1 && in.get(1)==17 && in.get(2)==2) in=unpack(in.slice(3,in.limit()-3));
        // Blink structured clone string. Accept only the known JSON envelope.
        int bound=Math.min(in.limit()-1,40);
        for(int i=in.position();i<bound;i++) if(in.get(i)=='{') {
            var charset=in.get(i+1)==0?StandardCharsets.UTF_16LE:StandardCharsets.UTF_8;
            var json=charset.decode(in.position(i)).toString();
            if(json.startsWith("{\"schemaVersion\":")) return json;
            break;
        }
        throw new IOException("Unsupported T3 snapshot");
    }
    private void save(ByteBuffer key,long seq,boolean deleted,ByteBuffer value) {
        if(key.remaining()<5 || value.remaining()>MAX_VALUE) return;
        String id;
        if(key.getInt(0)==0 && key.get(4)==(byte)201 && key.limit()>=NAME.length &&
                key.slice(key.limit()-NAME.length,NAME.length).equals(buffer(NAME))) id="database";
        else if(key.limit()==7 && key.getInt(0)==256 && key.get(4)==50 && key.get(6)==0) id="store"+key.get(5);
        else {
            int store=key.get(2),index=key.get(3);
            if(key.limit()!=78 || key.get(0)!=0 || key.get(1)!=database || (store!=2 && store!=4)
                    || (index!=1 && index!=3) || key.get(4)!=1 || key.get(5)!=36) return;
            String env=StandardCharsets.UTF_16BE.decode(key.slice(6,72)).toString();
            if(!env.matches("[a-f0-9-]{36}")) return;
            id=store+"/"+index+"/"+env;
        }
        var old=records.get(id);
        if(old==null || old.sequence<seq) records.put(id,new Record(seq,deleted?new byte[0]:bytes(value)));
    }
    private static byte[] readFile(Path p,int limit) throws IOException {
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS) || Files.size(p)>limit) throw new IOException();
        try(var in=Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)) {
            var bytes=in.readNBytes(limit+1);
            if(bytes.length>limit) throw new IOException();
            return bytes;
        }
    }
    private static ByteBuffer buffer(byte[] a) { return ByteBuffer.wrap(a).order(ByteOrder.LITTLE_ENDIAN); }
    private static byte[] bytes(ByteBuffer b) { var out=new byte[b.remaining()];b.get(out);return out; }
    private static int varint(ByteBuffer b) throws IOException {
        long n=0;
        for(int i=0;i<35;i+=7) {
            int v=Byte.toUnsignedInt(b.get());n|=(long)(v&127)<<i;
            if(v<128 && n<=Integer.MAX_VALUE) return (int)n;
        }
        throw new IOException("Invalid length");
    }
    private static ByteBuffer unpack(ByteBuffer in) throws IOException {
        int n=varint(in.duplicate());
        if(n>MAX_VALUE) throw new IOException();
        var src=Unpooled.wrappedBuffer(in);
        var dst=Unpooled.buffer(n,n);
        try {
            new Snappy().decode(src,dst);
            if(dst.readableBytes()!=n) throw new IOException();
            byte[] out=new byte[n];dst.readBytes(out);return buffer(out);
        } finally {src.release();dst.release();}
    }
    private static boolean valid(int masked,int type,ByteBuffer data,boolean log) {
        CRC32C crc=new CRC32C();
        if(log) crc.update(type);
        crc.update(data.duplicate());
        if(!log) crc.update(type);
        return Integer.rotateRight((int)crc.getValue(),15)+0xa282ead8==masked;
    }
    private void table(ByteBuffer f) throws IOException {
        if(f.limit()<48 || f.getLong(f.limit()-8)!=0xdb4775248b80fb57L) throw new IOException();
        f.position(f.limit()-48);
        varint(f);varint(f);
        block(f,f,true);
    }
    private void block(ByteBuffer file,ByteBuffer handle,boolean index) throws IOException {
        int start=varint(handle),size=varint(handle);
        var b=file.slice(start,size).order(ByteOrder.LITTLE_ENDIAN);
        int type=file.get(start+size);
        if(!valid(file.getInt(start+size+1),type,b,false)) throw new IOException("Corrupt block");
        if(type==1) b=unpack(b);else if(type!=0) throw new IOException();
        int restarts=b.getInt(b.limit()-4);
        if(restarts<0 || restarts>b.limit()/4) throw new IOException();
        b.limit(b.limit()-4-restarts*4);
        byte[] key=new byte[128];
        int prev=0;
        while(b.hasRemaining()) {
            int common=varint(b),tail=varint(b),v=varint(b);
            if(common>prev || tail>b.remaining()) throw new IOException();
            int n=common+tail;
            // Keep at most a key prefix for stores outside the two we consume.
            if(common<key.length) b.get(b.position(),key,common,Math.min(tail,key.length-common));
            b.position(b.position()+tail);
            prev=n;
            ByteBuffer value=b.slice(b.position(),v);b.position(b.position()+v);
            if(index) block(file,value,false);
            else if(n>=8 && n<=key.length) {
                long stamp=buffer(key).getLong(n-8);
                save(buffer(key).limit(n-8),stamp>>>8,(stamp&255)==0,value);
            }
        }
    }
    private void log(ByteBuffer b) throws IOException {
        java.io.ByteArrayOutputStream partial=null;
        while(b.remaining()>=7) {
            int space=32768-b.position()%32768;
            if(space<7) {b.position(b.position()+space);continue;}
            int crc=b.getInt(),n=Short.toUnsignedInt(b.getShort()),type=b.get();
            if(type==0 || n>b.remaining()) return; // a live append may not be complete
            var data=b.slice(b.position(),n).order(ByteOrder.LITTLE_ENDIAN);
            b.position(b.position()+n);
            if(!valid(crc,type,data,true)) return;
            if(type==1) batch(data);
            else {
                if(type==2) partial=new java.io.ByteArrayOutputStream();
                if(partial==null || partial.size()+n>MAX_FILE) throw new IOException();
                partial.writeBytes(bytes(data));
                if(type==4) {batch(buffer(partial.toByteArray()));partial=null;}
            }
        }
    }
    private static ByteBuffer field(ByteBuffer b) throws IOException {
        int length=varint(b);
        var part=b.slice(b.position(),length);
        b.position(b.position()+length);return part;
    }
    private void batch(ByteBuffer b) throws IOException {
        long seq=b.getLong();
        int count=b.getInt();
        for(int i=0;i<count;i++) {
            int op=b.get();
            if(op!=0 && op!=1) throw new IOException();
            save(field(b),seq+i,op==0,op==0?buffer(new byte[0]):field(b));
        }
    }
}
