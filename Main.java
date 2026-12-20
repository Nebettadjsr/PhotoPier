package local.photopier;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.net.nsd.*;
import android.net.wifi.*;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class Main extends Activity {
    final int ink=0xff153733,green=0xff006455,muted=0xff506862,paper=0xfff1f6f3;
    LinearLayout body;
    ScrollView scroll;
    ConnectivityManager cm;
    Network wifi;
    NsdManager nsd;
    NsdManager.DiscoveryListener discovery;
    WifiManager.MulticastLock lock;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    volatile int generation;
    String host="",path="";
    volatile Share share;
    List<String> folders=Collections.emptyList();
    boolean busy,home;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    public void onCreate(Bundle b){
        super.onCreate(b);
        cm=getSystemService(ConnectivityManager.class);
        nsd=getSystemService(NsdManager.class);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(paper);
        scroll.setFitsSystemWindows(true);
        if(Build.VERSION.SDK_INT>=35)scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets edges=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(edges.left,edges.top,edges.right,edges.bottom);
            return insets;
        });
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        getWindow().setStatusBarColor(paper);
        body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22),dp(26),dp(22),dp(34));
        scroll.addView(body);
        setContentView(scroll);
        start();
    }
    void add(View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(12);
        body.addView(v,lp);
    }
    TextView label(String t,int size,int color){
        TextView v=new TextView(this);
        v.setText(t);v.setTextColor(color);v.setTextSize(size);
        v.setLineSpacing(dp(2),1);
        if(size>=24 || size<=13)v.setTypeface(Typeface.DEFAULT_BOLD);
        add(v);return v;
    }
    void page(String title,String sub){
        body.removeAllViews();scroll.scrollTo(0,0);
        label("PHOTO  /  PIER",13,green).setLetterSpacing(.15f);
        label(title,29,ink);
        label(sub,16,muted);
    }
    Button button(String text,boolean primary,Runnable action){
        Button b=new Button(this);
        b.setAllCaps(false);b.setText(text);b.setTextSize(17);
        b.setGravity(Gravity.CENTER_VERTICAL|(primary?Gravity.CENTER_HORIZONTAL:Gravity.START));
        b.setPadding(dp(18),dp(14),dp(18),dp(14));
        b.setTextColor(primary?Color.WHITE:ink);
        GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(15));
        bg.setColor(primary?green:Color.WHITE);
        b.setBackground(bg);b.setOnClickListener(v->action.run());add(b);return b;
    }
    EditText input(String hint,boolean secret){
        EditText e=new EditText(this);e.setHint(hint);e.setSingleLine();
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if(secret)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        add(e);return e;
    }
    boolean connected(){
        NetworkCapabilities cap=wifi==null?null:cm.getNetworkCapabilities(wifi);
        return cap!=null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && wifi.equals(cm.getActiveNetwork());
    }
    boolean local(InetAddress addr){
        LinkProperties lp=cm.getLinkProperties(wifi);
        if(lp==null || !(addr instanceof Inet4Address) || !addr.isSiteLocalAddress())return false;
        for(LinkAddress la:lp.getLinkAddresses()){
            if(!(la.getAddress() instanceof Inet4Address) || addr.equals(la.getAddress()))continue;
            int bits=la.getPrefixLength();
            int a=java.nio.ByteBuffer.wrap(addr.getAddress()).getInt();
            int b=java.nio.ByteBuffer.wrap(la.getAddress().getAddress()).getInt();
            if(bits>0 && ((a^b) >>> (32-bits))==0)return true;
        }
        return false;
    }
    void closeShare(){
        Share old=share;share=null;
        if(old!=null)io.execute(()->{try{old.context.close();}catch(Exception ignored){}});
    }
    final Map<String,String> names=new ConcurrentHashMap<>();
    final ExecutorService resolver=Executors.newFixedThreadPool(3);
    String display(String ip){
        String name=names.get(ip);
        return name==null?ip:name+"  ·  "+ip;
    }
    void start(){
        names.clear();
        cm.bindProcessToNetwork(null);
        stopSearch();closeShare();home=true;path="";
        wifi=cm.getActiveNetwork();
        page("Computer finden","Wähle deinen PC aus. Aktiviere am PC die Netzwerkerkennung und Dateifreigabe.");
        if(!connected() || !cm.bindProcessToNetwork(wifi)){
            label("WLAN nicht verfügbar. Prüfe die Verbindung und ggf. dein VPN.",16,ink);
            button("Erneut versuchen",true,this::start);return;
        }
        button("PC oder Netzwerkpfad eingeben",true,()->login(host));
        button("↻   Erneut suchen",false,this::start);
        TextView status=label("SUCHE NACH COMPUTERN…",13,green);
        int id=generation;
        Map<String,Button> found=new HashMap<>();
        java.util.function.BiConsumer<InetAddress,String> show=(a,name)->runOnUiThread(()->{
            if(id!=generation || !local(a))return;
            String ip=a.getHostAddress();
            status.setText("COMPUTER IM WLAN");
            if(name!=null && !name.trim().isEmpty())names.put(ip,name.trim());
            if(found.containsKey(ip)){
                found.get(ip).setText(display(ip)+"    ›");return;
            }
            Button row=button(display(ip)+"    ›",false,()->login(ip));
            found.put(ip,row);
            if(name==null)resolver.execute(()->{
                if(id!=generation)return;
                String value=Share.pcName(a);
                runOnUiThread(()->{
                    if(!home || !row.isAttachedToWindow() || value.equals(ip) || value.isEmpty())return;
                    names.putIfAbsent(ip,value);
                    row.setText(display(ip)+"    ›");
                });
            });
        });
        try{
            lock=getApplicationContext().getSystemService(WifiManager.class).createMulticastLock("PhotoPier");
            lock.acquire();
            discovery=new NsdManager.DiscoveryListener(){
                public void onServiceFound(NsdServiceInfo info){
                    if(id!=generation)return;
                    try{nsd.resolveService(info,new NsdManager.ResolveListener(){
                        public void onServiceResolved(NsdServiceInfo v){if(v.getHost()!=null)show.accept(v.getHost(),info.getServiceName());}
                        public void onResolveFailed(NsdServiceInfo v,int code){}
                    });}catch(Exception ignored){}
                }
                public void onDiscoveryStarted(String s){}
                public void onDiscoveryStopped(String s){}
                public void onStartDiscoveryFailed(String s,int c){}
                public void onStopDiscoveryFailed(String s,int c){}
                public void onServiceLost(NsdServiceInfo i){}
            };
            nsd.discoverServices("_smb._tcp.",1,discovery);
        }catch(Exception ignored){}
        Network net=wifi;
        new Thread(()->probe(net,a->show.accept(a,null))).start();
        body.postDelayed(()->{
            if(id!=generation)return;
            stopSearch();
            if(found.isEmpty())status.setText("Kein PC gefunden. Gib den Namen oder die IPv4-Adresse ein.");
        },5500);
    }
    void stopSearch(){
        generation++;
        if(discovery!=null)try{nsd.stopServiceDiscovery(discovery);}catch(Exception ignored){}
        discovery=null;
        if(lock!=null && lock.isHeld())lock.release();
        lock=null;
    }
    static void probe(Network net,java.util.function.Consumer<InetAddress> show){
        String ws="http://schemas.xmlsoap.org/ws/2005/04/discovery";
        String uuid="urn:uuid:"+UUID.randomUUID();
        String xml="<s:Envelope xmlns:s='http://www.w3.org/2003/05/soap-envelope' xmlns:a='http://schemas.xmlsoap.org/ws/2004/08/addressing' xmlns:d='"+ws+"' xmlns:p='http://schemas.xmlsoap.org/ws/2006/02/devprof'><s:Header><a:Action>"+ws+"/Probe</a:Action><a:MessageID>"+uuid+"</a:MessageID><a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To></s:Header><s:Body><d:Probe><d:Types>p:Device</d:Types></d:Probe></s:Body></s:Envelope>";
        try(MulticastSocket sock=new MulticastSocket()){
            net.bindSocket(sock);sock.setTimeToLive(1);sock.setSoTimeout(450);
            byte[] data=xml.getBytes(StandardCharsets.UTF_8);
            DatagramPacket query=new DatagramPacket(data,data.length,InetAddress.getByName("239.255.255.250"),3702);
            long start=SystemClock.elapsedRealtime();
            byte[] buf=new byte[16384];
            for(int i=0;SystemClock.elapsedRealtime()-start<4500;i++){
                if(i==0 || i==2)sock.send(query);
                DatagramPacket reply=new DatagramPacket(buf,buf.length);
                try{sock.receive(reply);}catch(SocketTimeoutException timeout){continue;}
                String r=new String(buf,0,reply.getLength(),StandardCharsets.UTF_8);
                if(r.contains(uuid) && r.contains("ProbeMatch") && r.contains("Computer"))show.accept(reply.getAddress());
            }
        }catch(Exception ignored){}
    }
    void login(String address){login(address,"",false);}
    void login(String address,String folderName,boolean account){
        home=false;stopSearch();closeShare();
        page(names.getOrDefault(address,"PC verbinden"),"Öffne eine Freigabe direkt oder lass das Ordnerfeld leer, um alle sichtbaren Freigaben anzuzeigen.");
        EditText ip=input("PC-Name oder IPv4-Adresse",false);ip.setText(address);
        EditText folder=input("Freigabe, z. B. Fotos",false);folder.setText(folderName);
        EditText user=input("Benutzername oder PC\\Benutzer",false);
        EditText pass=input("Windows-Kennwort",true);
        Runnable connect=()->{
            String h=ip.getText().toString().trim(),u=account?user.getText().toString().trim():"",p=account?pass.getText().toString():"",f=folder.getText().toString().trim();
            if(!connected()){start();return;}
            h=h.replace('\\','/').replaceFirst("^/+","").replaceFirst("/+$","");
            if(h.contains("/")){
                f=h.substring(h.indexOf('/')+1);h=h.substring(0,h.indexOf('/'));
            }
            if(!h.matches("[a-zA-Z0-9_-][a-zA-Z0-9_.-]{0,252}")){ip.setError("PC-Name oder IPv4-Adresse eingeben");return;}
            if(account && (u.isEmpty() || p.isEmpty())){user.setError("Benutzername und Kennwort eingeben");return;}
            if(!f.isEmpty()&&!Share.safe(f)){folder.setError("Nur den Freigabenamen eingeben");return;}
            host=h;pass.setText("");
            browse(f.isEmpty()?"":f+"/",u,p);
        };
        if(!account){
            user.setVisibility(View.GONE);pass.setVisibility(View.GONE);
            button("Als Gast öffnen",true,connect);
            label("Nur für vertrauenswürdige Netze. Gastzugriff ist unsigniert und muss am PC erlaubt sein.",14,muted);
        }else{
            button("Anmelden",true,connect);
            label("Verwende dein Windows-Kennwort statt der PIN. Prüfe vorher die PC-Adresse.",14,muted);
        }
        button(account?"Zum Gastzugriff":"Mit Windows-Konto anmelden",false,()->login(ip.getText().toString().trim(),folder.getText().toString().trim(),!account));
        button("‹   Computer",false,this::start);
    }
    String resolveHost(String h)throws UnknownHostException{
        for(String ip:names.keySet())if(h.equalsIgnoreCase(names.get(ip)))return ip;
        for(String q:h.contains(".")?new String[]{h}:new String[]{h,h+".local"}){
            try{
                for(InetAddress a:wifi.getAllByName(q))if(local(a)){
                    String ip=a.getHostAddress();
                    if(!ip.equals(h))names.putIfAbsent(ip,h);
                    return ip;
                }
            }catch(UnknownHostException ignored){}
        }
        throw new UnknownHostException();
    }
    void browse(String next,String u,String p){
        busy=true;
        page("Ordner wird geöffnet…",host+" / "+next);
        io.execute(()->{
            try{
                if(!connected())throw new IOException();
                if(u!=null){host=resolveHost(host);share=new Share(host,u,p);}
                List<String> list=share.folders(next);
                runOnUiThread(()->{
                    busy=false;path=next;folders=list;draw("");
                });
            }catch(Exception|LinkageError e){
                runOnUiThread(()->{
                    busy=false;
                    String message=e instanceof UnknownHostException?"PC im lokalen WLAN nicht gefunden. Gib die IPv4-Adresse aus ipconfig ein.":
                        "".equals(u)?(next.isEmpty()?"Die Freigabeliste ist als Gast nicht verfügbar. Gib den Freigabenamen direkt ein oder nutze dein Windows-Konto.":"Gastzugriff fehlgeschlagen. Prüfe den Freigabenamen und den Kennwortschutz am PC. Bei aktivem Schutz benötigst du ein Windows-Konto."):
                        "Ordner nicht erreichbar. Prüfe WLAN, Anmeldedaten und Zugriffsrechte.";
                    if(u!=null)login(host,next.replaceFirst("/$",""),!u.isEmpty());else draw("");
                    new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK",null).show();
                });
            }
        });
    }
    void draw(String note){
        page(path.isEmpty()?"Freigaben":"Ordner wählen",display(host)+"  /  "+path.replace("/","  /  "));
        if(!note.isEmpty())label(note,17,green);
        if(!path.isEmpty())button("Fotos für diesen Ordner wählen",true,this::pick);
        button(path.isEmpty()?"‹   Trennen":"‹   Eine Ebene höher",false,this::back);
        if(!path.isEmpty())button("Trennen",false,this::start);
        label(path.isEmpty()?"FREIGABEN":"UNTERORDNER",13,green);
        for(String f:folders)button("▱    "+f+"    ›",false,()->browse(path+f+"/",null,null));
        if(folders.isEmpty())label(path.isEmpty()?"Keine Freigaben sichtbar. Gib den Freigabenamen direkt ein.":"Keine Unterordner.",15,muted);
    }
    void back(){
        if(busy)return;
        if(home){finish();return;}
        if(share==null || path.isEmpty()){start();return;}
        browse(path.substring(0,path.lastIndexOf('/',path.length()-2)+1),null,null);
    }
    public void onBackPressed(){back();}
    void pick(){
        Intent intent=new Intent(Build.VERSION.SDK_INT>=33?"android.provider.action.PICK_IMAGES":Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        if(Build.VERSION.SDK_INT>=33)intent.putExtra("android.provider.extra.PICK_IMAGES_MAX",android.provider.MediaStore.getPickImagesMaxLimit());
        else intent.addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        try{startActivityForResult(intent,1);}
        catch(ActivityNotFoundException e){
            startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),1);
        }
    }
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=1 || result!=RESULT_OK || data==null || share==null)return;
        LinkedHashSet<Uri> photos=new LinkedHashSet<>();
        if(data.getData()!=null)photos.add(data.getData());
        ClipData items=data.getClipData();
        if(items!=null)for(int i=0;i<items.getItemCount();i++)photos.add(items.getItemAt(i).getUri());
        photos.remove(null);
        if(photos.isEmpty())return;
        new AlertDialog.Builder(this).setTitle(photos.size()+" Foto(s) hochladen?").setMessage(host+" / "+path+"\n\nDuplikate bekommen neue Namen. Lass PhotoPier während des Uploads geöffnet.")
            .setNegativeButton("Abbrechen",null).setPositiveButton("Hochladen",(d,w)->send(photos)).show();
    }
    void send(Set<Uri> photos){
        busy=true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        page("Fotos werden gesendet",host+" / "+path);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(photos.size());add(bar);
        TextView status=label("Vorbereitung…",16,green);
        io.execute(()->{
            int ok=0,index=0;
            StringBuilder errors=new StringBuilder();
            ContentResolver cr=getContentResolver();
            for(Uri uri:photos){
                int num=++index;
                String name="Photo-"+num+".jpg";
                runOnUiThread(()->{bar.setProgress(num-1);status.setText("Foto "+num+" von "+photos.size());});
                try{
                    if(!connected() || !"content".equals(uri.getScheme()))throw new IOException();
                    long size=-1;
                    try(Cursor c=cr.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                        if(c!=null && c.moveToFirst()){
                            if(!c.isNull(0))name=c.getString(0);
                            if(!c.isNull(1))size=c.getLong(1);
                        }
                    }
                    try(InputStream in=cr.openInputStream(uri)){share.upload(path,name,in,size);}
                    ok++;
                }catch(Exception|LinkageError e){
                    if(errors.length()<250)errors.append("\n").append(name);
                }
            }
            String summary=ok+" von "+photos.size()+" hochgeladen."+(ok==photos.size()?"":" Prüfe WLAN und Schreibrechte. Fehlgeschlagene Dateien"+errors);
            runOnUiThread(()->{
                busy=false;
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                draw(summary);
            });
        });
    }
    protected void onDestroy(){
        stopSearch();resolver.shutdownNow();
        io.execute(()->{
            try{if(share!=null)share.context.close();}catch(Exception ignored){}
        });
        io.shutdown();super.onDestroy();
    }
}
