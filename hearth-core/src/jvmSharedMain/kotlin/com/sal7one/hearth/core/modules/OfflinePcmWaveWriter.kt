package com.sal7one.hearth.core.modules

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Bounded PCM16 mono WAV sink. It never keeps the complete synthesized article in memory. */
class OfflinePcmWaveWriter(file:File,private val maxBytes:Long=OfflineExtensionProtocol.MAX_FILE_BYTES):AutoCloseable {
    init { require(maxBytes in 45..OfflineExtensionProtocol.MAX_FILE_BYTES) }
    private val output=RandomAccessFile(file,"rw").apply{setLength(0);write(ByteArray(44))}
    private var rate=0
    private var bytes=0L
    private var finished=false
    fun append(samples:FloatArray,sampleRate:Int) {
        check(!finished)
        require(sampleRate in 8000..192000)
        if(rate==0)rate=sampleRate
        require(rate==sampleRate){"Speech engine changed audio sample rate"}
        require(bytes+samples.size.toLong()*2+44<=maxBytes){"Audio exceeds file size limit"}
        val buffer=ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
        for(sample in samples){
            require(sample.isFinite()){"Speech engine produced invalid audio"}
            buffer.putShort((sample.coerceIn(-1f,1f)*32767).roundToInt().toShort())
            if(!buffer.hasRemaining()){output.write(buffer.array());bytes+=buffer.position();buffer.clear()}
        }
        if(buffer.position()>0){output.write(buffer.array(),0,buffer.position());bytes+=buffer.position()}
    }
    fun finish(){
        check(!finished && rate>0 && bytes>0){"Voice engine produced no audio"}
        val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII)).putInt((bytes+36).toInt())
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII)).putInt(16).putShort(1).putShort(1)
        header.putInt(rate).putInt(rate*2).putShort(2).putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII)).putInt(bytes.toInt())
        output.seek(0);output.write(header.array());finished=true
    }
    override fun close(){output.close()}
}
