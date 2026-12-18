package com.madol.touring;
import java.net.*;
public class ServerEndpointTest {
 public static void main(String[] args)throws Exception {
  var lan=ServerEndpoint.parse("192.168.10.186","47320");assert lan.port()==47320;
  var wan=ServerEndpoint.parse(" relay.example.org "," 47321 ");assert wan.host().equals("relay.example.org")&&wan.port()==47321;
  assert ServerEndpoint.parse("203.0.113.15","65535").port()==65535;
  for(String[] bad:new String[][]{{"","47320"},{"https://example.org","47321"},{"foo..bar","47321"},{"999.0.0.1","47321"},{"x.example","0"},{"x.example","65536"},{"x.example","-1"},{"x.example","abc"},{"example.org:443","47321"}}){
   try{ServerEndpoint.parse(bad[0],bad[1]);throw new AssertionError("Accepted bad endpoint");}catch(IllegalArgumentException expected){}
  }
  // Separate UDP port confirms that a client can use a port different from Wire.PORT.
  try(DatagramSocket peer=new DatagramSocket(0,InetAddress.getLoopbackAddress());DatagramSocket client=new DatagramSocket()){
   var custom=ServerEndpoint.parse("127.0.0.1",Integer.toString(peer.getLocalPort()));peer.setSoTimeout(2000);
   client.connect(InetAddress.getByName(custom.host()),custom.port());byte[] data={42};client.send(new DatagramPacket(data,data.length));
   byte[] rx=new byte[1];peer.receive(new DatagramPacket(rx,rx.length));assert rx[0]==42;
  }
  System.out.println("PASS: server presets, manual endpoint validation, custom UDP port");
 }
}
