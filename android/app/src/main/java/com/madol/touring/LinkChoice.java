package com.madol.touring;
/** Transport selection based on authenticated mix reception, monotonic milliseconds. */
final class LinkChoice {
 enum Mode { NONE, LOCAL, REMOTE }
 private Mode mode=Mode.NONE;
 private long remoteSince=-1;
 Mode choose(long now,boolean local,boolean remote){
  if(remote){if(remoteSince<0)remoteSince=now;}else remoteSince=-1;
  if(mode==Mode.REMOTE&&remote)return mode;
  if(mode==Mode.LOCAL&&local){if(remote&&now-remoteSince>=10000)mode=Mode.REMOTE;return mode;}
  mode=remote?Mode.REMOTE:local?Mode.LOCAL:Mode.NONE;return mode;
 }
}
