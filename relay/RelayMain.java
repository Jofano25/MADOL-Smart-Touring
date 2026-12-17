package com.madol.touring;
import java.util.concurrent.CountDownLatch;
/** One private touring room. Never put the room password in Git. */
public final class RelayMain {
 public static void main(String[] args) throws Exception {
  String password=System.getenv("MADOL_ROOM_PASSWORD");
  if(password==null || password.length()<20 || password.length()>128 || !password.matches("[!-~]+"))
   throw new IllegalArgumentException("Set MADOL_ROOM_PASSWORD to 20–128 random printable ASCII characters");
  Hub hub=new Hub(new Wire(password));
  Runtime.getRuntime().addShutdownHook(new Thread(hub::close));
  System.out.println("MADOL private relay listening on UDP "+Wire.PORT+" (max "+Wire.MAX+" clients)");
  new CountDownLatch(1).await();
 }
}
