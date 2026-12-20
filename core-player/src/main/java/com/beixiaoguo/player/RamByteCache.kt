@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.beixiaoguo.player
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.nio.ByteBuffer
import java.util.LinkedHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.max
import kotlin.math.min

internal class RamByteCache(private val chunkBytes:Int=DEFAULT_CHUNK_BYTES) {
    companion object { const val DEFAULT_CHUNK_BYTES=512*1024 }
    internal data class Snapshot(val effectiveBudgetBytes:Long,val allocatedBytes:Long,val cachedBytes:Long,val cachedEpisodes:Int,val hitBytes:Long)
    private data class ChunkKey(val scopeKey:String,val resourceKey:String,val chunkIndex:Long)
    private data class ResourceKey(val scopeKey:String,val resourceKey:String)
    private data class Range(val start:Int,val endExclusive:Int)
    private class Chunk(val buffer:ByteBuffer,val allocation:Long){val coverage=ArrayList<Range>(2);var covered=0}
    private val chunks=LinkedHashMap<ChunkKey,Chunk>(16,.75f,true)
    private val lengths=HashMap<ResourceKey,Long>()
    private val feedWorkIds=LinkedHashSet<String>()
    private var budget=0L;private var allocated=0L;private var cached=0L;private var hits=0L
    init{require(chunkBytes>0)}
    @Synchronized fun configure(maxBytes:Long){budget=maxBytes.coerceAtLeast(0L);if(budget==0L)clearLocked(true) else evictToBudget(0L)}
    @Synchronized fun setResourceLength(resourceKey:String,scopeKey:String,totalLength:Long){if(resourceKey.isNotBlank()&&scopeKey.isNotBlank()&&totalLength>=0)lengths[ResourceKey(scopeKey,resourceKey)]=totalLength}
    @Synchronized fun resourceLength(resourceKey:String,scopeKey:String)=lengths[ResourceKey(scopeKey,resourceKey)]
    @Synchronized fun setActiveEpisode(workId:String,episodeIndex:Int,backCacheEpisodes:Int,forwardCacheEpisodes:Int=0){
        if(workId.isBlank()||episodeIndex<0){pruneFeedWindow();return}
        val back=backCacheEpisodes.coerceIn(0,50);val forward=forwardCacheEpisodes.coerceIn(0,70)
        val first=if(back==0)0 else (episodeIndex-back).coerceAtLeast(0)
        val last=(episodeIndex.toLong()+forward).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        prune { scope->val work=scope.substringBefore('#');if(work in feedWorkIds)true else if(work!=workId)false
            else scope.substringAfter('#',"").substringBefore('|').toIntOrNull()?.let{it in first..last}==true}
    }
    @Synchronized fun setFeedWindow(keepWorkIds:Set<String>,unlimitedBack:Boolean){
        val valid=keepWorkIds.filterTo(LinkedHashSet()){it.isNotBlank()}
        if(unlimitedBack)feedWorkIds.addAll(valid) else {feedWorkIds.clear();feedWorkIds.addAll(valid)}
        if(!unlimitedBack&&valid.isEmpty())prune{false}else pruneFeedWindow()
    }
    @Synchronized fun clearFeedWindow(){feedWorkIds.clear()}
    @Synchronized fun read(resourceKey:String,scopeKey:String,position:Long,target:ByteArray,targetOffset:Int,length:Int):Int{
        if(budget<=0||length<=0||position<0||targetOffset<0||targetOffset>target.size||length>target.size-targetOffset)return 0
        var copied=0;var cursor=position
        while(copied<length){
            val offset=(cursor%chunkBytes).toInt()
            val chunk=chunks[ChunkKey(scopeKey,resourceKey,cursor/chunkBytes)]?:break
            val range=chunk.coverage.firstOrNull{offset>=it.start&&offset<it.endExclusive}?:break
            val count=min(length-copied,range.endExclusive-offset);if(count<=0)break
            val view=chunk.buffer.duplicate();view.position(offset);view.limit(offset+count);view.get(target,targetOffset+copied,count)
            copied+=count;cursor+=count
        }
        if(copied>0)hits+=copied.toLong()
        return copied
    }
    @Synchronized fun hasCoveredByte(resourceKey:String,scopeKey:String,position:Long):Boolean{
        if(budget<=0||position<0)return false
        val offset=(position%chunkBytes).toInt()
        val chunk=chunks[ChunkKey(scopeKey,resourceKey,position/chunkBytes)]?:return false
        return chunk.coverage.any{offset>=it.start&&offset<it.endExclusive}
    }
    @Synchronized fun isFullyCached(resourceKey:String,scopeKey:String):Boolean{
        val total=lengths[ResourceKey(scopeKey,resourceKey)]?:return false
        if(total<=0)return false
        var cursor=0L
        while(cursor<total){
            val index=cursor/chunkBytes;val offset=(cursor%chunkBytes).toInt()
            val chunk=chunks[ChunkKey(scopeKey,resourceKey,index)]?:return false
            val range=chunk.coverage.firstOrNull{offset>=it.start&&offset<it.endExclusive}?:return false
            val next=min(total,index*chunkBytes+range.endExclusive);if(next<=cursor)return false;cursor=next
        }
        return true
    }
    @Synchronized fun put(resourceKey:String,scopeKey:String,position:Long,source:ByteArray,sourceOffset:Int,length:Int){
        if(budget<=0||resourceKey.isBlank()||scopeKey.isBlank()||position<0||sourceOffset<0||sourceOffset>source.size||length<=0||length>source.size-sourceOffset)return
        var copied=0;var cursor=position
        while(copied<length){
            val offset=(cursor%chunkBytes).toInt();val count=min(length-copied,chunkBytes-offset)
            val key=ChunkKey(scopeKey,resourceKey,cursor/chunkBytes);var chunk=chunks[key]
            if(chunk==null){
                val bytes=chunkBytes.toLong();if(bytes>budget)return;evictToBudget(bytes);if(allocated+bytes>budget)return
                val direct=try{ByteBuffer.allocateDirect(chunkBytes)}catch(_:OutOfMemoryError){return}
                chunk=Chunk(direct,bytes);chunks[key]=chunk;allocated+=bytes
            }
            val end=offset+count;val additional=count-overlap(chunk.coverage,offset,end)
            val view=chunk.buffer.duplicate();view.position(offset);view.limit(end);view.put(source,sourceOffset+copied,count)
            merge(chunk.coverage,offset,end)
            if(additional>0){chunk.covered+=additional;cached+=additional.toLong()}
            cursor+=count;copied+=count
        }
    }
    @Synchronized fun clear(){clearLocked(true)}
    @Synchronized fun trimToBudget(maxBytes:Long){
        val target=maxBytes.coerceAtLeast(0L);if(target==0L){clearLocked(false);return}
        val it=chunks.entries.iterator();while(allocated>target&&it.hasNext())remove(it,it.next().value)
    }
    @Synchronized fun snapshot()=Snapshot(budget,allocated,cached,chunks.keys.asSequence().map{it.scopeKey}.distinct().count(),hits)
    @Synchronized internal fun usesDirectBuffers()=chunks.values.all{it.buffer.isDirect}
    @Synchronized fun countWorksWithStartBytes(workIds:Set<String>):Int{
        if(budget<=0L||workIds.isEmpty())return 0
        return chunks.entries.asSequence()
            .filter{(key,chunk)->
                key.chunkIndex==0L&&
                    key.scopeKey.substringBefore('#') in workIds&&
                    chunk.coverage.any{0>=it.start&&0<it.endExclusive}
            }
            .map{it.key.scopeKey.substringBefore('#')}.distinct().count()
    }
    private fun overlap(ranges:List<Range>,start:Int,end:Int)=ranges.sumOf{(min(end,it.endExclusive)-max(start,it.start)).coerceAtLeast(0)}
    private fun merge(ranges:MutableList<Range>,start:Int,end:Int){
        var left=start;var right=end;var inserted=false;val result=ArrayList<Range>(ranges.size+1)
        for(r in ranges)when{
            r.endExclusive<left->result+=r
            right<r.start->{if(!inserted){result+=Range(left,right);inserted=true};result+=r}
            else->{left=min(left,r.start);right=max(right,r.endExclusive)}
        }
        if(!inserted)result+=Range(left,right);ranges.clear();ranges.addAll(result)
    }
    private fun pruneFeedWindow(){if(feedWorkIds.isNotEmpty())prune{it.substringBefore('#') in feedWorkIds}}
    private fun prune(retain:(String)->Boolean){
        val it=chunks.entries.iterator();while(it.hasNext()){val e=it.next();if(!retain(e.key.scopeKey))remove(it,e.value)}
        val keys=lengths.keys.iterator();while(keys.hasNext())if(!retain(keys.next().scopeKey))keys.remove()
    }
    private fun evictToBudget(requested:Long){val it=chunks.entries.iterator();while(allocated+requested>budget&&it.hasNext()){val e=it.next();remove(it,e.value)}}
    private fun remove(it:MutableIterator<MutableMap.MutableEntry<ChunkKey,Chunk>>,chunk:Chunk){
        it.remove();allocated=(allocated-chunk.allocation).coerceAtLeast(0);cached=(cached-chunk.covered).coerceAtLeast(0)
    }
    private fun clearLocked(resetHits:Boolean){chunks.clear();lengths.clear();allocated=0;cached=0;if(resetHits)hits=0}
}

internal fun parseTotalLengthFromContentRange(headers:Map<String,List<String>>):Long?{
    val raw=headers.entries.firstOrNull{it.key.equals("Content-Range",ignoreCase=true)}
        ?.value?.firstOrNull()?.trim()?:return null
    val slash=raw.lastIndexOf('/')
    if(slash<0||slash>=raw.lastIndex)return null
    return raw.substring(slash+1).trim().toLongOrNull()?.takeIf{it>0L}
}

internal class RamCachingDataSource(
    private val upstreamFactory:DataSource.Factory,private val cache:RamByteCache,private val resourceKey:String,private val scopeKey:String,
):DataSource{
    private val listeners=CopyOnWriteArrayList<TransferListener>()
    private val upstreamLock=Any()
    private var spec:DataSpec?=null;private var position=0L;private var remaining=C.LENGTH_UNSET.toLong();@Volatile private var upstream:DataSource?=null;private var opened=false
    override fun addTransferListener(listener:TransferListener){listeners.addIfAbsent(listener);upstream?.addTransferListener(listener)}
    override fun open(dataSpec:DataSpec):Long{
        closeUpstream();spec=dataSpec;position=dataSpec.position;opened=true
        if(dataSpec.length!=C.LENGTH_UNSET.toLong()){remaining=dataSpec.length;return remaining}
        cache.resourceLength(resourceKey,scopeKey)?.let{remaining=(it-position).coerceAtLeast(0L);return remaining}
        if(cache.hasCoveredByte(resourceKey,scopeKey,position)){remaining=C.LENGTH_UNSET.toLong();return remaining}
        val source=upstreamFactory.createDataSource();listeners.forEach(source::addTransferListener)
        return try{
            val len=source.open(dataSpec)
            synchronized(upstreamLock){upstream=source}
            remaining=len
            parseTotalLengthFromContentRange(source.responseHeaders)?.let{cache.setResourceLength(resourceKey,scopeKey,it)}
                ?:if(len!=C.LENGTH_UNSET.toLong())cache.setResourceLength(resourceKey,scopeKey,position+len)else Unit
            len
        }
        catch(t:IOException){runCatching{source.close()};opened=false;spec=null;throw t}
    }
    override fun read(buffer:ByteArray,offset:Int,length:Int):Int{
        if(!opened)throw IllegalStateException("DataSource is not open");if(length==0)return 0;if(remaining==0L)return C.RESULT_END_OF_INPUT
        val allowed=if(remaining==C.LENGTH_UNSET.toLong())length else min(length.toLong(),remaining).toInt();if(allowed<=0)return C.RESULT_END_OF_INPUT
        val hit=cache.read(resourceKey,scopeKey,position,buffer,offset,allowed)
        if(hit>0){closeUpstream();advance(hit);return hit}
        val source=ensureUpstream();val start=position;val n=source.read(buffer,offset,allowed)
        if(n>0){cache.put(resourceKey,scopeKey,start,buffer,offset,n);advance(n)}
        else if(n==C.RESULT_END_OF_INPUT){
            remaining=0L
            val requestedLength = spec?.length ?: C.LENGTH_UNSET.toLong()
            val knownLength = cache.resourceLength(resourceKey, scopeKey)
            if (requestedLength == C.LENGTH_UNSET.toLong() && (knownLength == null || position >= knownLength)) {
                cache.setResourceLength(resourceKey, scopeKey, position)
            }
        }
        return n
    }
    override fun getUri():Uri?=upstream?.uri?:spec?.uri
    override fun getResponseHeaders():Map<String,List<String>> = upstream?.responseHeaders?:emptyMap()
    override fun close(){opened=false;spec=null;remaining=C.LENGTH_UNSET.toLong();closeUpstream()}
    private fun ensureUpstream():DataSource{
        upstream?.let{return it};val original=spec?:throw IllegalStateException("DataSource is not open")
        val delta=(position-original.position).coerceAtLeast(0L);val adjusted=if(delta>0L)original.subrange(delta)else original
        val source=upstreamFactory.createDataSource();listeners.forEach(source::addTransferListener)
        val len=source.open(adjusted)
        synchronized(upstreamLock){upstream=source}
        parseTotalLengthFromContentRange(source.responseHeaders)?.let{total->
            cache.setResourceLength(resourceKey,scopeKey,total)
            if(remaining==C.LENGTH_UNSET.toLong())remaining=(total-position).coerceAtLeast(0L)
        }?:if(original.length==C.LENGTH_UNSET.toLong()&&len!=C.LENGTH_UNSET.toLong()){
            if(remaining==C.LENGTH_UNSET.toLong())remaining=len
            cache.setResourceLength(resourceKey,scopeKey,position+len)
        }else Unit
        return source
    }
    private fun closeUpstream(){val s=synchronized(upstreamLock){val cur=upstream;upstream=null;cur};s?.close()}
    private fun advance(n:Int){position+=n;if(remaining!=C.LENGTH_UNSET.toLong())remaining=(remaining-n).coerceAtLeast(0L)}
}
