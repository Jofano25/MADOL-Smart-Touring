package com.madol.touring;
import android.net.ConnectivityManager;import android.net.Network;import android.net.NetworkCapabilities;import android.Manifest;import android.app.*;import android.content.*;import android.content.pm.*;import android.location.*;import android.media.*;import android.media.audiofx.*;import android.os.*;import org.json.*;import java.net.*;import java.util.*;import java.util.concurrent.*;
public class TourService extends Service implements LocationListener {
 static volatile TourService current; static volatile String state="Belum terhubung"; final ConcurrentHashMap<UUID,Rider> riders=new ConcurrentHashMap<>();static final class Rider {JSONObject info;long seen;Rider(JSONObject i){info=i;seen=System.currentTimeMillis();}}
 volatile boolean running,muted; volatile Location loc; boolean hybrid,backupHost; String backupIp; Path localPath,remotePath; volatile Path active; final LinkChoice linkChoice=new LinkChoice(); ConnectivityManager connectivity; String name,role; boolean internetMode; UUID id=UUID.randomUUID(); Wire wire;Hub hub;AudioRecord record; AudioTrack track;AudioManager audio; LocationManager gps;PowerManager.WakeLock wake;ScheduledExecutorService timer; AcousticEchoCanceler aec;NoiseSuppressor ns; final ArrayBlockingQueue<short[]> play=new ArrayBlockingQueue<>(5);
 public IBinder onBind(Intent i){return null;}
 @Override public int onStartCommand(Intent i,int flags,int startId){if(i==null){stopSelf();return START_NOT_STICKY;}if("stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}if(running)return START_NOT_STICKY;current=this;state="Menyiapkan intercom…";name=i.getStringExtra("name");role=i.getStringExtra("role");boolean share=i.getBooleanExtra("gps",false)&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;boolean host=i.getBooleanExtra("host",false);internetMode=i.getBooleanExtra("internet",false);hybrid=i.getBooleanExtra("hybrid",false);backupHost=i.getBooleanExtra("backupHost",false);backupIp=i.getStringExtra("backupIp");String address=i.getStringExtra("ip"),password=i.getStringExtra("password");int port=internetMode?i.getIntExtra("port",Wire.PORT):Wire.PORT;NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("tour","MADOL Intercom",NotificationManager.IMPORTANCE_LOW));PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,TourService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);Notification n=new Notification.Builder(this,"tour").setContentTitle("MADOL Smart Touring").setContentText("Intercom aktif • mikrofon digunakan").setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Keluar",stop).build()).build();try{if(Build.VERSION.SDK_INT>=29)startForeground(4,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE|(share?ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION:0));else startForeground(4,n);running=true;wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MADOL:Tour");wake.acquire();if(share){gps=getSystemService(LocationManager.class);gps.requestLocationUpdates(LocationManager.GPS_PROVIDER,2000,5,this);}new Thread(()->start(host,address,port,password),"madol-start").start();}catch(Exception e){state="Gagal: "+e.getMessage();stopSelf();}return START_NOT_STICKY;}
 void start(boolean host,String address,int port,String pass){try{wire=new Wire(pass);if(!running)return;connectivity=getSystemService(ConnectivityManager.class);if(host||backupHost)hub=new Hub(wire);
 if(!internetMode||hybrid)localPath=new Path(host||backupHost?"127.0.0.1":hybrid?backupIp:address,Wire.PORT,true,host||backupHost);
 if(internetMode)remotePath=new Path(address,port,false,false);
 audio=getSystemService(AudioManager.class);audio.setMode(AudioManager.MODE_IN_COMMUNICATION);route();int ri=Math.max(2560,AudioRecord.getMinBufferSize(Wire.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT));record=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,Wire.RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,ri);if(AcousticEchoCanceler.isAvailable()){aec=AcousticEchoCanceler.create(record.getAudioSessionId());if(aec!=null)aec.setEnabled(true);}if(NoiseSuppressor.isAvailable()){ns=NoiseSuppressor.create(record.getAudioSessionId());if(ns!=null)ns.setEnabled(true);}int bi=Math.max(2560,AudioTrack.getMinBufferSize(Wire.RATE,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT));track=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(new AudioFormat.Builder().setSampleRate(Wire.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()).setBufferSizeInBytes(bi).setTransferMode(AudioTrack.MODE_STREAM).build();if(!running)return;record.startRecording();track.play();new Thread(this::capture,"madol-mic").start();new Thread(this::speaker,"madol-play").start();timer=Executors.newScheduledThreadPool(3);if(localPath!=null)timer.scheduleWithFixedDelay(()->tick(localPath),0,1,TimeUnit.SECONDS);if(remotePath!=null)timer.scheduleWithFixedDelay(()->tick(remotePath),0,1,TimeUnit.SECONDS);timer.scheduleAtFixedRate(this::heartbeat,0,1,TimeUnit.SECONDS);state="Menghubungkan…";}catch(Exception e){if(running){state="Gagal: "+e.getMessage();stopSelf();}}}
 void route(){try{if(Build.VERSION.SDK_INT>=31){for(AudioDeviceInfo d:audio.getAvailableCommunicationDevices())if(d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET){audio.setCommunicationDevice(d);return;}}else if(audio.isBluetoothScoAvailableOffCall()){audio.startBluetoothSco();audio.setBluetoothScoOn(true);}}catch(Exception ignored){}}
 // One UDP socket per path. Recreate it after a network handoff or timeout.
 final class Path {
  final String address; final int port; final boolean local,loopback;
  volatile DatagramSocket socket; volatile Network network; volatile long lastMix,opened; 
  final ArrayBlockingQueue<short[]> bridgeAudio=new ArrayBlockingQueue<>(5);
  Path(String a,int p,boolean l,boolean loop){address=a;port=p;local=l;loopback=loop;}
  boolean ready(long now){return socket!=null&&lastMix>0&&now-lastMix<3000;}
  synchronized void close(){DatagramSocket old=socket;socket=null;lastMix=0;bridgeAudio.clear();if(old!=null)old.close();}
  synchronized void open(Network n)throws Exception{
   close(); if(!running)return;
   InetAddress dst=n!=null?n.getByName(address):InetAddress.getByName(address);
   if(local&&!loopback&&!dst.isSiteLocalAddress()&&!dst.isLinkLocalAddress())throw new IllegalArgumentException("IP host harus lokal");
   DatagramSocket next=new DatagramSocket(null);
   try{next.bind(new InetSocketAddress(0));if(n!=null)n.bindSocket(next);next.connect(dst,port);if(!running){next.close();return;}network=n;opened=SystemClock.elapsedRealtime();socket=next;new Thread(()->receive(this,next),"madol-rx-"+(local?"local":"remote")).start();}
   catch(Exception ex){next.close();throw ex;}
  }
  void send(byte type,byte[] body){DatagramSocket out=socket;if(out==null)return;try{byte[] bytes=wire.pack(type,id,body);out.send(new DatagramPacket(bytes,bytes.length));}catch(Exception ignored){}}
 }
 Network wifiNetwork(){
  if(connectivity==null)return null;
  for(Network n:connectivity.getAllNetworks()){NetworkCapabilities c=connectivity.getNetworkCapabilities(n);if(c!=null&&(c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return n;}
  return null;
 }
 Network remoteNetwork(){if(connectivity==null)return null;Network n=connectivity.getActiveNetwork();if(n!=null)return n;return wifiNetwork();}
 void tick(Path path){if(!running)return;try{
  Network n=path.loopback?null:path.local?wifiNetwork():remoteNetwork();
  if(!path.loopback&&n==null){path.close();return;}
  long now=SystemClock.elapsedRealtime();
  if(path.socket==null||!Objects.equals(n,path.network)||(!path.ready(now)&&now-path.opened>5000))path.open(n);
  JSONObject j=new JSONObject();j.put("name",name);j.put("role",role);j.put("muted",muted);Location l=loc;
  if(l!=null&&l.hasAccuracy()&&System.currentTimeMillis()-l.getTime()<15000){j.put("lat",l.getLatitude());j.put("lon",l.getLongitude());j.put("acc",l.getAccuracy());}
  path.send(Wire.HELLO,j.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }catch(Exception ignored){}}
 void heartbeat(){if(!running)return;long now=SystemClock.elapsedRealtime();boolean local=localPath!=null&&localPath.ready(now),remote=remotePath!=null&&remotePath.ready(now);
  LinkChoice.Mode selected=linkChoice.choose(now,local,remote);
  Path next=selected==LinkChoice.Mode.REMOTE?remotePath:selected==LinkChoice.Mode.LOCAL?localPath:null;
  if(active!=next){play.clear();if(!backupHost)riders.clear();active=next;}
  state=backupHost&&local&&remote?"AUTO HOST • INTERNET + WI-FI":next==null?"Menyambung ulang otomatis…":next.local?"WI-FI LOKAL • Tanpa data":"INTERNET • Hands-free";
  long wall=System.currentTimeMillis();riders.entrySet().removeIf(e->wall-e.getValue().seen>20000);
  route();
 }
 static void enqueue(ArrayBlockingQueue<short[]> queue,short[] f){if(!queue.offer(f)){queue.poll();queue.offer(f);}}
 static short[] add(short[] a,short[] b){short[] result=new short[Wire.SAMPLES];for(int i=0;i<result.length;i++){int v=(a==null?0:a[i])+(b==null?0:b[i]);result[i]=(short)Math.max(-32768,Math.min(32767,v));}return result;}
 void capture(){short[] f=new short[Wire.SAMPLES];while(running){try{
  int off=0;while(running&&off<f.length){int n=record.read(f,off,f.length-off);if(n<=0)throw new IllegalStateException("Mic error "+n);off+=n;}if(off!=f.length)continue;
  if(backupHost){
   // Exactly one bridge per group. Each hub returns mix-minus for this host ID.
   // Forward the OTHER hub's mix, never a hub's own mix back to itself.
   long now=SystemClock.elapsedRealtime();boolean l=localPath!=null&&localPath.ready(now),r=remotePath!=null&&remotePath.ready(now);
   short[] lm=l?localPath.bridgeAudio.poll():null,rm=r?remotePath.bridgeAudio.poll():null,m=muted?null:f;
   if(l)localPath.send(Wire.VOICE,Wire.pcm(add(m,rm)));
   if(r)remotePath.send(Wire.VOICE,Wire.pcm(add(m,lm)));
   if(l||r)enqueue(play,add(lm,rm));
  }else{Path p=active;if(p!=null&&!muted)p.send(Wire.VOICE,Wire.pcm(f));}
 }catch(Exception e){if(running)try{Thread.sleep(30);}catch(Exception ignored){}}}}
 void receive(Path path,DatagramSocket input){byte[] b=new byte[8192];while(running&&path.socket==input){try{
  DatagramPacket d=new DatagramPacket(b,b.length);input.receive(d);Wire.Message m=wire.unpack(b,d.getLength());
  if(path.socket!=input)break;
  if(m.type()==Wire.MIX){short[] f=Wire.samples(m.body());if(f!=null){path.lastMix=SystemClock.elapsedRealtime();if(backupHost)enqueue(path.bridgeAudio,f);else if(path==active)enqueue(play,f);}}
  else if(m.type()==Wire.STATUS&&(backupHost||path==active)){riders.put(m.id(),new Rider(new JSONObject(new String(m.body(),java.nio.charset.StandardCharsets.UTF_8))));}
 }catch(Exception e){if(!running||input.isClosed())return;try{Thread.sleep(30);}catch(InterruptedException ignored){return;}}}}
 void speaker(){while(running){try{short[] f=play.poll(60,TimeUnit.MILLISECONDS);if(f==null)f=new short[Wire.SAMPLES];track.write(f,0,f.length);}catch(Exception e){if(!running)return;}}}
 public void onLocationChanged(Location l){loc=l;} public void onProviderEnabled(String p){}public void onProviderDisabled(String p){}public void onStatusChanged(String p,int s,Bundle b){}
 public void onDestroy(){running=false;if(timer!=null)timer.shutdownNow();if(localPath!=null){localPath.send(Wire.BYE,new byte[0]);localPath.close();}if(remotePath!=null){remotePath.send(Wire.BYE,new byte[0]);remotePath.close();}if(hub!=null)hub.close();if(gps!=null)gps.removeUpdates(this);if(record!=null){try{record.stop();}catch(Exception ignored){}record.release();}if(track!=null){try{track.stop();}catch(Exception ignored){}track.release();}if(aec!=null)aec.release();if(ns!=null)ns.release();if(audio!=null){try{if(Build.VERSION.SDK_INT>=31)audio.clearCommunicationDevice();else audio.stopBluetoothSco();audio.setMode(AudioManager.MODE_NORMAL);}catch(Exception ignored){}}if(wake!=null&&wake.isHeld())wake.release();current=null;if(!state.startsWith("Gagal"))state="Belum terhubung";super.onDestroy();}
}
