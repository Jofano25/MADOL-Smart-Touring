package com.madol.touring;
import java.nio.*;import java.security.*;import javax.crypto.*;import javax.crypto.spec.*;import java.util.*;
final class Wire {
 static final int PORT=47320,SAMPLES=320,RATE=16000,MAX=64; static final byte HELLO=1,VOICE=2,MIX=3,STATUS=4,BYE=5;
 private final SecretKeySpec key; private final SecureRandom random=new SecureRandom();
 Wire(String password)throws Exception { byte[] b=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(password.toCharArray(),"MADOL-v3-local-audio".getBytes(java.nio.charset.StandardCharsets.UTF_8),120000,256)).getEncoded();key=new SecretKeySpec(b,"AES"); }
 byte[] pack(byte type,UUID id,byte[] body)throws Exception{byte[] n=new byte[12];random.nextBytes(n);ByteBuffer b=ByteBuffer.allocate(17+body.length);b.put(type).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).put(body);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,n));byte[] enc=c.doFinal(b.array());return ByteBuffer.allocate(12+enc.length).put(n).put(enc).array();}
 Message unpack(byte[] bytes,int len)throws Exception{if(len<45||len>8192)throw new IllegalArgumentException();Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Arrays.copyOf(bytes,12)));ByteBuffer b=ByteBuffer.wrap(c.doFinal(bytes,12,len-12));byte type=b.get();UUID id=new UUID(b.getLong(),b.getLong());byte[] body=new byte[b.remaining()];b.get(body);return new Message(type,id,body);}
 record Message(byte type,UUID id,byte[] body){}
 static byte[] pcm(short[] s){ByteBuffer b=ByteBuffer.allocate(s.length*2).order(ByteOrder.LITTLE_ENDIAN);for(short v:s)b.putShort(v);return b.array();}
 static short[] samples(byte[] b){if(b.length!=SAMPLES*2)return null;short[] s=new short[SAMPLES];ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);return s;}
 static short[] mix(int[] sum,short[] own,int count){short[] s=new short[SAMPLES];double gain=1.0/Math.sqrt(Math.max(1,count-(own==null?0:1)));for(int i=0;i<s.length;i++){int v=(int)((sum[i]-(own==null?0:own[i]))*gain);s[i]=(short)Math.max(-32768,Math.min(32767,v));}return s;}
}
