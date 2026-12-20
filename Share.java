package local.photopier;
import java.io.*;
import java.util.*;
import java.security.Provider;
import jcifs.*;
import jcifs.config.PropertyConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.*;
import jcifs.util.Crypto;
import org.bouncycastle.jcajce.provider.digest.MD4;
import org.bouncycastle.jcajce.provider.symmetric.AES;

final class Share {
    // Limit the bundled provider to the algorithms requested by jcifs.
    static class SmbProvider extends Provider {
        SmbProvider(){
            super("PhotoPier",1.0,"SMB authentication and signing");
            put("MessageDigest.MD4",MD4.Digest.class.getName());
            put("Mac.AESCMAC",AES.AESCMAC.class.getName());
        }
    }
    static { Crypto.initProvider(new SmbProvider()); }
    final CIFSContext context;
    final String root;
    Share(String ip,String account,String password) throws Exception {
        Properties p=new Properties();
        p.setProperty("jcifs.resolveOrder","DNS");
        String prefix="jcifs.smb.client.";
        p.setProperty(prefix+"minVersion","SMB202");
        p.setProperty(prefix+"maxVersion","SMB302");
        p.setProperty(prefix+"dfs.disabled","true");
        boolean guest=account.isEmpty();
        p.setProperty(prefix+"signingEnforced",Boolean.toString(!guest));
        p.setProperty(prefix+"ipcSigningEnforced",Boolean.toString(!guest));
        p.setProperty(prefix+"connTimeout","6000");
        p.setProperty(prefix+"responseTimeout","15000");
        int sep=account.indexOf('\\');
        CIFSContext base=new BaseContext(new PropertyConfiguration(p));
        context=guest ? base.withGuestCrendentials() : base.withCredentials(
            new NtlmPasswordAuthenticator(sep<0?"":account.substring(0,sep),account.substring(sep+1),password));
        root="smb://"+ip+"/";
    }
    static String pcName(java.net.InetAddress ip){
        try{
            Properties p=new Properties();
            p.setProperty("jcifs.netbios.retryCount","1");
            p.setProperty("jcifs.netbios.retryTimeout","1100");
            CIFSContext base=new BaseContext(new PropertyConfiguration(p));
            try{
                String name="";
                for(NetbiosAddress a:base.getNameServiceClient().getNbtAllByAddress(ip.getHostAddress())){
                    if(a.isGroupAddress(base))continue;
                    if(a.getNameType()==32)return a.getHostName();
                    if(a.getNameType()==0)name=a.getHostName();
                }
                if(!name.isEmpty())return name;
            }finally{base.close();}
        }catch(Exception ignored){}
        return ip.getCanonicalHostName();
    }
    static boolean safe(String s){
        return !s.isEmpty() && !s.endsWith(".") && !s.endsWith(" ") && s.equals(clean(s));
    }
    static String clean(String s){
        return s.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|#%]","_");
    }
    List<String> folders(String path)throws Exception{
        List<String> names=new ArrayList<>();
        try(SmbFile dir=new SmbFile(root+path,context)){
            for(SmbFile item:dir.listFiles()){
                try(SmbFile entry=item){
                    String name=entry.getName().replaceFirst("/$","");
                    if(!safe(name))continue;
                    if(path.isEmpty()){
                        if(name.endsWith("$") || entry.getType()!=SmbConstants.TYPE_SHARE)continue;
                    }else if(!entry.isDirectory())continue;
                    names.add(name);
                }
            }
        }
        Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        return names;
    }
    String upload(String path,String original,InputStream in,long expected)throws Exception{
        if(path.isEmpty())throw new IOException();
        String name=clean(original).trim().replaceFirst("[. ]+$","");
        if(name.isEmpty())name="Photo";
        int dot=name.lastIndexOf('.');
        String ext=dot>0 && name.length()-dot<12?name.substring(dot):"";
        String stem=name.substring(0,name.length()-ext.length());
        if(stem.length()>180)stem=stem.substring(0,180);
        try(SmbFile tmp=new SmbFile(root+path+"PhotoPier-"+UUID.randomUUID()+".part",context)){
            tmp.createNewFile();
            boolean moved=false;
            try{
                long count=0;
                try(OutputStream out=tmp.openOutputStream()){
                    byte[] data=new byte[65536];
                    for(int n;(n=in.read(data))!=-1;){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        out.write(data,0,n);
                        count+=n;
                    }
                }
                if(count==0 || (expected>=0 && count!=expected))throw new IOException("Incomplete photo");
                for(int i=0;i<1000;i++){
                    String next=stem+(i==0?"":" ("+i+")")+ext;
                    try(SmbFile dest=new SmbFile(root+path+next,context)){
                        if(dest.exists())continue;
                        tmp.renameTo(dest,false);
                        moved=true;
                        return next;
                    }
                }
                throw new IOException("Name conflict");
            }finally{
                if(!moved)try{tmp.delete();}catch(Exception ignored){}
            }
        }
    }
}
