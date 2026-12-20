@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.beixiaoguo.player
import org.junit.Assert.*
import org.junit.Test
class RamByteCacheTest{
 @Test fun directBuffersAndExactCoverage(){
  val c=RamByteCache(16);c.configure(128);c.put("r","w#0",4,"abcd".toByteArray(),0,4);c.put("r","w#0",8,"efgh".toByteArray(),0,4)
  assertTrue(c.usesDirectBuffers());val b=ByteArray(8);assertEquals(8,c.read("r","w#0",4,b,0,8));assertArrayEquals("abcdefgh".toByteArray(),b);assertEquals(0,c.read("r","w#0",3,b,0,1))
 }
 @Test fun intervalMergeAndNoDoubleCount(){
  val c=RamByteCache(32);c.configure(64);c.put("r","w#0",8,"abcdefgh".toByteArray(),0,8);c.put("r","w#0",4,"12345678".toByteArray(),0,8);c.put("r","w#0",16,"xy".toByteArray(),0,2)
  assertEquals(14L,c.snapshot().cachedBytes);val b=ByteArray(14);assertEquals(14,c.read("r","w#0",4,b,0,14));assertArrayEquals("12345678efghxy".toByteArray(),b)
 }
 @Test fun gapsReturnOnlyCoveredPrefix(){val c=RamByteCache(8);c.configure(64);c.put("r","w#0",0,byteArrayOf(1,2,3),0,3);c.put("r","w#0",4,byteArrayOf(5,6),0,2);val b=ByteArray(6);assertEquals(3,c.read("r","w#0",0,b,0,6))}
 @Test fun activeWindowKeepsFutureEpisodes(){
  val c=RamByteCache(8);c.configure(256);val b=byteArrayOf(1,2,3);for(i in 0..4)c.put("r","w#$i|720p",0,b,0,3)
  c.setActiveEpisode("w",1,1,3);assertEquals(5,c.snapshot().cachedEpisodes);c.setActiveEpisode("w",2,1,2);assertEquals(4,c.snapshot().cachedEpisodes)
 }
 @Test fun feedWindowRetainsCrossWorkAndUnlimitedBack(){
  val c=RamByteCache(8);c.configure(512);val b=byteArrayOf(1,2,3);c.put("r","a#0|x",0,b,0,3);c.put("r","b#0|x",0,b,0,3)
  c.setFeedWindow(setOf("b","c"),false);assertEquals(1,c.snapshot().cachedEpisodes);c.put("r","c#0|x",0,b,0,3)
  c.setFeedWindow(setOf("c","d"),true);c.put("r","d#0|x",0,b,0,3);c.setFeedWindow(emptySet(),false);assertEquals(0L,c.snapshot().cachedBytes)
 }
 @Test fun parsesContentRangeTotalLengthAndCountsWarmedFeedWorks(){
  assertEquals(10461065L,parseTotalLengthFromContentRange(mapOf("content-range" to listOf("bytes 0-4194303/10461065"))))
  assertNull(parseTotalLengthFromContentRange(mapOf("Content-Range" to listOf("bytes 0-100/*"))))
  val c=RamByteCache(16);c.configure(256)
  c.put("r","w1#0|1080p",0,byteArrayOf(1,2,3),0,3)
  c.put("r","w2#0|1080p",16,byteArrayOf(4,5,6),0,3)
  c.put("r","w3#0|1080p",0,byteArrayOf(7,8,9),0,3)
  assertEquals(2,c.countWorksWithStartBytes(setOf("w1","w2","w3")))
 }
}