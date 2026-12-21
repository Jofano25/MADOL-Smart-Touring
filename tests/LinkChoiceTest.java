package com.madol.touring;
public final class LinkChoiceTest {
 public static void main(String[] args){
  LinkChoice c=new LinkChoice();
  assert c.choose(0,false,false)==LinkChoice.Mode.NONE;
  assert c.choose(1000,true,true)==LinkChoice.Mode.REMOTE;
  assert c.choose(4000,true,false)==LinkChoice.Mode.LOCAL;
  assert c.choose(5000,true,true)==LinkChoice.Mode.LOCAL;
  assert c.choose(14999,true,true)==LinkChoice.Mode.LOCAL;
  assert c.choose(15000,true,true)==LinkChoice.Mode.REMOTE;
  assert c.choose(16000,false,false)==LinkChoice.Mode.NONE;
  assert c.choose(17000,true,false)==LinkChoice.Mode.LOCAL;
  assert c.choose(18000,false,false)==LinkChoice.Mode.NONE;
  assert c.choose(19000,true,false)==LinkChoice.Mode.LOCAL;
  System.out.println("LinkChoice test passed");
 }
}
