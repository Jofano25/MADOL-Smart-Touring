package com.madol.touring;

/** Client endpoint only. The local hosting port is still Wire.PORT. */
record ServerEndpoint(String host, int port) {
 static ServerEndpoint parse(String hostText,String portText) {
  String host=hostText.trim(), p=portText.trim();
  if(host.isEmpty()||host.length()>253||!host.matches("[A-Za-z0-9.-]+")||!p.matches("[0-9]{1,5}"))throw new IllegalArgumentException("Invalid endpoint");
  int port=Integer.parseInt(p);
  if(port<1||port>65535)throw new IllegalArgumentException("Invalid port");
  for(String label:host.split("\\.",-1))if(label.isEmpty()||label.length()>63||label.startsWith("-")||label.endsWith("-"))throw new IllegalArgumentException("Invalid hostname");
  if(host.matches("[0-9.]+")){
   String[] parts=host.split("\\.",-1);
   if(parts.length!=4)throw new IllegalArgumentException("Invalid IPv4");
   for(String part:parts)if(part.length()>3||Integer.parseInt(part)>255)throw new IllegalArgumentException("Invalid IPv4");
  }
  return new ServerEndpoint(host,port);
 }
}
