package com.appforge.studio

/** Two transparent planes per frame. Never mutate a previous revision. */
internal class PixelBook(val size: Int) {
    init { require(size in sizes) }
    companion object {
        val sizes=listOf(16,32,64,128,256)
        private const val MAGIC=0x41465031
        fun read(input:java.io.InputStream):Pair<PixelBook,Int>{
            val stream=java.util.zip.CheckedInputStream(input.buffered(),java.util.zip.CRC32())
            val data=java.io.DataInputStream(stream)
            require(data.readInt()==MAGIC)
            val book=PixelBook(data.readUnsignedShort())
            val count=data.readUnsignedByte()
            val index=data.readUnsignedByte()
            val delay=data.readUnsignedShort()
            require(count in 1..12 && index<count && delay in 20..2000 && delay%10==0)
            val frames=List(count){
                Frame(List(2){
                    IntArray(book.area){
                        val c=data.readInt()
                        require(c==0 || c ushr 24==255)
                        c
                    }
                })
            }
            val expected=stream.checksum.value.toInt()
            require(data.readInt()==expected && data.read()==-1)
            book.state=State(frames,index)
            return book to delay
        }
    }
    fun write(output:java.io.OutputStream,delayMs:Int){
        require(delayMs in 20..2000 && delayMs%10==0)
        val stream=java.util.zip.CheckedOutputStream(output.buffered(),java.util.zip.CRC32())
        val data=java.io.DataOutputStream(stream)
        data.writeInt(MAGIC)
        data.writeShort(size)
        data.writeByte(count)
        data.writeByte(position)
        data.writeShort(delayMs)
        for(f in state.frames)for(layer in f.layers)for(c in layer)data.writeInt(c)
        data.writeInt(stream.checksum.value.toInt())
        data.flush()
    }
    fun swapLayers(){
        val frames=state.frames.toMutableList()
        frames[position]=Frame(frames[position].layers.reversed())
        commit(State(frames,position))
    }
    private val area = size*size
    private data class Frame(val layers:List<IntArray>)
    private data class State(val frames:List<Frame>,val position:Int)
    private var state = State(listOf(Frame(List(2){ IntArray(area) })),0)
    private val undo = ArrayDeque<State>()
    private val redo = ArrayDeque<State>()
    private val limit = minOf(48, 1048576/area)
    val count get() = state.frames.size
    val position get() = state.position
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    fun select(i:Int) { require(i in state.frames.indices); state=state.copy(position=i) }
    private fun commit(s:State) {
        if(undo.size>=limit) undo.removeFirst()
        undo.addLast(state)
        redo.clear()
        state=s
    }
    fun duplicate() {
        require(count<12)
        val frames=state.frames.toMutableList()
        frames.add(position+1,frames[position])
        commit(State(frames,position+1))
    }
    fun deleteFrame() {
        require(count>1)
        val frames=state.frames.toMutableList()
        frames.removeAt(position)
        commit(State(frames,minOf(position,frames.lastIndex)))
    }
    fun undo() { if(canUndo){ redo.addLast(state); state=undo.removeLast() } }
    fun redo() { if(canRedo){ undo.addLast(state); state=redo.removeLast() } }
    fun flat(i:Int=position):IntArray {
        val layers=state.frames[i].layers
        return IntArray(area){ layers[1][it].takeIf { c->c!=0 } ?: layers[0][it] }
    }
    fun sheet():IntArray {
        val result=IntArray(count*area)
        repeat(count){f->
            val src=flat(f)
            repeat(size){y->src.copyInto(result,(y*count+f)*size,y*size,(y+1)*size)}
        }
        return result
    }
    private fun change(layer:Int, edit:(IntArray)->Unit) {
        val planes=state.frames[position].layers.toMutableList()
        val next=planes[layer].copyOf()
        edit(next)
        if(next.contentEquals(planes[layer]))return
        planes[layer]=next
        val frames=state.frames.toMutableList()
        frames[position]=Frame(planes)
        commit(State(frames,position))
    }
    fun paint(layer:Int, cells:Collection<Int>, color:Int, fill:Boolean=false) {
        require(color==0 || color ushr 24==255)
        require(cells.all{it in 0 until area})
        change(layer){a->
            if(!fill) { cells.forEach{ a[it]=color }; return@change }
            val start=cells.firstOrNull() ?: return@change
            val old=a[start]
            if(old==color)return@change
            val q=IntArray(area)
            var end=0
            var head=0
            fun visit(i:Int) {
                if(i in a.indices && a[i]==old){ a[i]=color; q[end++]=i }
            }
            visit(start)
            while(head<end) {
                val i=q[head++]
                if(i%size>0)visit(i-1)
                if(i%size<size-1)visit(i+1)
                visit(i-size); visit(i+size)
            }
        }
    }
    fun transform(layer:Int, rotate:Boolean) = change(layer){ a->
        val src=a.copyOf()
        for(i in src.indices) {
            val x=i%size
            val y=i/size
            a[if(rotate) x*size+size-1-y else y*size+size-1-x]=src[i]
        }
    }
}
