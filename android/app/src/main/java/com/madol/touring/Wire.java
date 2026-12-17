package com.madol.touring;
import java.nio.*;import java.security.*;import javax.crypto.*;import javax.crypto.spec.*;import java.util.*;
final class Wire {
 static final int PORT=47320,SAMPLES=320,RATE=16000,MAX=64; static final byte HELLO=1,VOICE=2,MIX=3,STATUS=4,BYE=5;
 private final SecretKeySpec key; private final SecureRandom random=new SecureRandom();
 Wire(String password)throws Exception { byte[] b=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(password.toCharArray(),"MADOL-v4-hybrid-audio".getBytes(java.nio.charset.StandardCharsets.UTF_8),120000,256)).getEncoded();key=new SecretKeySpec(b,"AES"); }
 byte[] pack(byte type,UUID id,byte[] body)throws Exception{byte[] n=new byte[12];random.nextBytes(n);ByteBuffer b=ByteBuffer.allocate(17+body.length);b.put(type).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).put(body);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,n));byte[] enc=c.doFinal(b.array());return ByteBuffer.allocate(12+enc.length).put(n).put(enc).array();}
 Message unpack(byte[] bytes,int len)throws Exception{if(len<45||len>8192)throw new IllegalArgumentException();Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOf(bytes,12)));ByteBuffer b=ByteBuffer.wrap(c.doFinal(bytes,12,len-12));byte type=b.get();UUID id=new UUID(b.getLong(),b.getLong());byte[] body=new byte[b.remaining()];b.get(body);return new Message(type,id,body);}
 record Message(byte type,UUID id,byte[] body){}
 // 8 kHz G.711 mu-law: 160 bytes/20 ms, 4x smaller than V3 PCM.
 static byte muEncode(int v){int sign=v<0?128:0;int mag=Math.min(32635,Math.abs(v))+132;int exp=7;for(int mask=0x4000;exp>0&&(mag&mask)==0;mask>>=1)exp--;return (byte)~(sign|(exp<<4)|((mag>>(exp+3))&15));}
 static short muDecode(byte b){int u=(~b)&255;int v=(((u&15)<<3)+132)<<((u>>4)&7);return (short)((u&128)!=0?132-v:v-132);}
 static byte[] pcm(short[] s){byte[] out=new byte[SAMPLES/2];for(int i=0;i<out.length;i++)out[i]=muEncode(((int)s[i*2]+s[i*2+1])/2);return out;}
 static short[] samples(byte[] b){if(b.length!=SAMPLES/2)return null;short[] s=new short[SAMPLES];for(int i=0;i<b.length;i++){short v=muDecode(b[i]);s[i*2]=v;s[i*2+1]=v;}return s;}
 static short[] mix(int[] sum,short[] own,int count){short[] s=new short[SAMPLES];double gain=1.0/Math.sqrt(Math.max(1,count-(own==null?0:1)));for(int i=0;i<s.length;i++){int v=(int)((sum[i]-(own==null?0:own[i]))*gain);s[i]=(short)Math.max(-32768,Math.min(32767,v));}return s;}
}
