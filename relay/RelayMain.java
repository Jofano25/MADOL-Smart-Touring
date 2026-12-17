package com.madol.touring;
import java.util.concurrent.CountDownLatch;
/** One private touring room. Never put the room password in Git. */
public final class RelayMain {
 public static void main(String[] args) throws Exception {
  String password=System.getenv("MADOL_ROOM_PASSWORD");
  if(password==null || password.length()<4 || password.length()>128 || !password.matches("[!-~]+"))
   throw new IllegalArgumentException("Set MADOL_ROOM_PASSWORD to 4–128 printable ASCII characters (20+ random characters recommended)");
  if(password.length()<20) System.err.println("WARNING: short room password is unsafe on the public Internet. Use a long random password or restrict relay access.");
  Hub hub=new Hub(new Wire(password));
  Runtime.getRuntime().addShutdownHook(new Thread(hub::close));
  System.out.println("MADOL private relay listening on UDP "+Wire.PORT+" (max "+Wire.MAX+" clients)");
  new CountDownLatch(1).await();
 }
}
