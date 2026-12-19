package com.appforge.studio

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.appforge.studio.io.AppIconProcessor
import kotlinx.coroutines.*
import java.io.File

internal class PixelSession {
    var book by mutableStateOf(PixelBook(32))
    var rev by mutableIntStateOf(0)
    var interval by mutableIntStateOf(160)
    var layer by mutableIntStateOf(0)
    var ink by mutableIntStateOf(-1)
    var mode by mutableStateOf("Kalem")
    var ghost by mutableStateOf(false)
    var pending by mutableStateOf("")
    var note by mutableStateOf("")
}

@Composable
private fun Tools(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),content=content)
}

@Composable
internal fun PixelStudioEntry(background:String, applyIcon:(String,String)->Unit) {
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val activity=generateSequence(LocalContext.current){(it as? android.content.ContextWrapper)?.baseContext}
        .filterIsInstance<androidx.activity.ComponentActivity>().firstOrNull() ?: return
    val session=remember(activity){
        androidx.lifecycle.ViewModelProvider(activity)[PixelScratch::class.java].session
    }
    OutlinedButton({open=true},Modifier.fillMaxWidth()){Text("Piksel çiz")}
    if(!open)return
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    with(session) {
        val b=book
        val n=b.size
        var playing by remember(b,rev){mutableStateOf(false)}
        var preview by remember(b,rev){mutableIntStateOf(0)}
        LaunchedEffect(playing,b,rev,interval){
            while(playing) {delay(interval.toLong()); preview=(preview+1)%b.count}
        }
        val shown=if(playing)preview else b.position
        val pixels=remember(b,rev,shown){b.flat(shown)}
        val busy=pending.isNotEmpty()||playing
        var reset by remember { mutableIntStateOf(0) }
        fun save(uri:Uri?) {
            val kind=pending
            if(kind.isEmpty())return
            if(uri==null && kind!="icon"){pending="";return}
            val sheet=kind=="sheet" || kind=="atlas"
            val data=if(sheet)b.sheet() else pixels
            val width=if(sheet)n*b.count else n
            scope.launch {
                try {
                    val prepared=withContext(Dispatchers.IO) {
                        if(kind=="project" || kind=="gif"){
                            checkNotNull(context.contentResolver.openOutputStream(checkNotNull(uri),"wt")).use{out->
                                if(kind=="project")b.write(out,interval)
                                else PixelFormats.gif(out,b,interval)
                            }
                            return@withContext null
                        }
                        val bitmap=Bitmap.createBitmap(data,width,n,Bitmap.Config.ARGB_8888)
                        try {
                            if(kind=="atlas"){
                                checkNotNull(context.contentResolver.openOutputStream(checkNotNull(uri),"wt")).use{out->
                                    PixelFormats.atlas(out,n,b.count,interval){check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
                                }
                                null
                            } else if(kind=="icon"){
                                val temp=File.createTempFile("pixel-", ".png",context.cacheDir)
                                try {
                                    temp.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))}
                                    AppIconProcessor.prepare(context,Uri.fromFile(temp),background)
                                } finally { temp.delete() }
                            } else {
                                val format=if(kind=="webp" && Build.VERSION.SDK_INT>=30)
                                    Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG
                                checkNotNull(context.contentResolver.openOutputStream(checkNotNull(uri),"wt"))
                                    .use{check(bitmap.compress(format,100,it))}
                                null
                            }
                        } finally { bitmap.recycle() }
                    }
                    if(prepared!=null){applyIcon(prepared.uri,prepared.name);open=false}
                    note="Kaydedildi • ${width}×$n"
                } catch(e:CancellationException){throw e}
                catch(e:Exception){note="Kaydedilemedi. Hedefi ve boş alanı kontrol edin."}
                finally{pending=""}
            }
        }
        val png=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){save(it)}
        val webp=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/webp")){save(it)}
        val gif=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/gif")){save(it)}
        val atlas=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){save(it)}
        val project=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){save(it)}
        val load=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
            if(uri==null)pending="" else scope.launch {
                try {
                    val (restored,ms)=withContext(Dispatchers.IO){
                        checkNotNull(context.contentResolver.openInputStream(uri)).use{PixelBook.read(it)}
                    }
                    book=restored;interval=ms;layer=0;rev++;note="Çizim açıldı."
                }catch(e:CancellationException){throw e}
                catch(e:Exception){note="Çizim okunamadı. Mevcut çalışma korundu."}
                finally{pending=""}
            }
        }
        fun export(kind:String){
            pending=kind
            try {
                when(kind){
                    "icon"->save(null)
                    "open"->load.launch(arrayOf("*/*"))
                    "project"->project.launch("pixel.afpixel")
                    "atlas"->atlas.launch("sprite.zip")
                    "gif"->gif.launch("pixel.gif")
                    "webp"->webp.launch("pixel.webp")
                    "sheet"->png.launch("sprite-${n}x$n-${b.count}.png")
                    else->png.launch("pixel.png")
                }
            } catch(e:Exception){pending=""; note="Dosya seçici açılamadı."}
        }
        Dialog({if(playing)playing=false else if(!busy)open=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){
                Column(Modifier.safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState())){
                    Tools {
                        TextButton({open=false},enabled=!busy){Text("Kapat")}
                        TextButton({b.undo();rev++},enabled=!busy&&b.canUndo){Text("Geri al")}
                        TextButton({b.redo();rev++},enabled=!busy&&b.canRedo){Text("Yinele")}
                    }
                    Text("Piksel • ${n}×$n • Katman ${layer+1} • Kare ${shown+1}/${b.count}")
                    if(b.count>1)TextButton({playing=!playing},enabled=pending.isEmpty()){
                        Text(if(playing)"Durdur" else "Animasyonu oynat")
                    }
                    if(pending.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
                    var stroke by remember(b){mutableStateOf(emptySet<Int>())}
                    val color=if(mode=="Silgi")0 else ink
                    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).pointerInput(b,mode,layer,color,busy,rev){
                        if(busy)return@pointerInput
                        try {
                            awaitEachGesture {
                                val down=awaitFirstDown()
                                down.consume()
                                val points=linkedSetOf<Int>()
                                var last:Int?=null
                                fun mark(p:Offset){
                                    if(p.x<0||p.y<0||p.x>=size.width||p.y>=size.height)return
                                    val idx=(p.y*n/size.height).toInt()*n+(p.x*n/size.width).toInt()
                                    val from=last ?: idx
                                    val dx=idx%n-from%n
                                    val dy=idx/n-from/n
                                    val steps=maxOf(1,kotlin.math.abs(dx),kotlin.math.abs(dy))
                                    for(k in 1..steps) points.add((from/n+dy*k/steps)*n+from%n+dx*k/steps)
                                    last=idx
                                    stroke=points.toSet()
                                }
                                mark(down.position)
                                while(true){
                                    val event=awaitPointerEvent()
                                    val c=event.changes.firstOrNull{it.id==down.id}?:break
                                    if(c.isConsumed){points.clear();break}
                                    if(mode=="Kalem"||mode=="Silgi")mark(c.position)
                                    c.consume()
                                    if(!c.pressed)break
                                }
                                if(points.isNotEmpty()){
                                    if(mode=="Seç"){ink=pixels[points.first()];mode="Kalem"}
                                    else b.paint(layer,points,color,mode=="Doldur")
                                    rev++;note=""
                                }
                                stroke=emptySet()
                            }
                        }finally{stroke=emptySet()}
                    }){
                        val w=size.width/n
                        val h=size.height/n
                        val prev=if(!playing&&ghost&&b.position>0)b.flat(b.position-1) else null
                        for(i in pixels.indices){
                            val x=i%n
                            val y=i/n
                            val pos=Offset(x*w,y*h)
                            val tile=Size(w+0.25f,h+0.25f)
                            drawRect(if((x+y)%2==0)Color.DarkGray else Color.Gray,pos,tile)
                            val v=if(i in stroke)color else pixels[i]
                            if(v!=0)drawRect(Color(v),pos,tile)
                            else if(prev!=null)drawRect(Color(prev[i]),pos,tile,alpha=.28f)
                        }
                    }
                    Tools {
                        listOf("Kalem","Silgi","Doldur","Seç").forEach{m->
                            FilterChip(mode==m,{mode=m},{Text(m)},enabled=!busy)
                        }
                    }
                    Tools {
                        listOf(0xffffffff,0xff000000,0xff00dfef,0xff2980ff,0xff9b55ff,0xffff425b,0xffffa234,0xffffeb55,0xff20d583).forEach{v->
                            val c=v.toInt()
                            Box(Modifier.size(46.dp).padding(4.dp).background(Color(c))
                                .border(if(ink==c)4.dp else 1.dp,MaterialTheme.colorScheme.primary)
                                .clickable(enabled=!busy){ink=c;mode="Kalem"})
                        }
                    }
                    Tools {
                        TextButton({layer=1-layer},enabled=!busy){Text("Katman değiştir")}
                        TextButton({b.swapLayers();layer=1-layer;rev++},enabled=!busy){Text("Katmanları sırala")}
                        TextButton({b.transform(layer,false);rev++},enabled=!busy){Text("Aynala")}
                        TextButton({b.transform(layer,true);rev++},enabled=!busy){Text("Döndür")}
                    }
                    Tools {
                        TextButton({b.select(b.position-1);rev++},enabled=!busy&&b.position>0){Text("Önceki")}
                        TextButton({b.select(b.position+1);rev++},enabled=!busy&&b.position+1<b.count){Text("Sonraki")}
                        TextButton({b.duplicate();rev++},enabled=!busy&&b.count<12){Text("Kare ekle")}
                        TextButton({b.deleteFrame();rev++},enabled=!busy&&b.count>1){Text("Kare sil")}
                        FilterChip(ghost,{ghost=!ghost},{Text("Önceki kareyi göster")},enabled=!busy)
                    }
                    if(b.count>1) Tools {
                        TextButton({interval=maxOf(20,interval-20)},enabled=!busy&&interval>20){Text("Hızlandır")}
                        TextButton({},enabled=false){Text("$interval ms / kare")}
                        TextButton({interval=minOf(2000,interval+20)},enabled=!busy&&interval<2000){Text("Yavaşlat")}
                    }
                    Tools {
                        TextButton({export("project")},enabled=!busy){Text("Çizimi kaydet")}
                        TextButton({reset=-1},enabled=!busy){Text("Çizim aç")}
                    }
                    Button({export("icon")},enabled=!busy&&pixels.any{it!=0}){Text("Proje ikonu yap")}
                    Tools {
                        TextButton({export("png")},enabled=!busy){Text("PNG")}
                        if(Build.VERSION.SDK_INT>=30)TextButton({export("webp")},enabled=!busy){Text("WebP")}
                        TextButton({export("gif")},enabled=!busy){Text("GIF")}
                        TextButton({export("atlas")},enabled=!busy){Text("Atlas ZIP")}
                        TextButton({export("sheet")},enabled=!busy){Text("Sprite şeridi")}
                    }
                    Text(note.ifEmpty{"Geçici çizim • Çıkmadan önce dışa aktarın."})
                    Tools { listOf(16,32,64,128,256).forEach{k->
                        TextButton({reset=k},enabled=!busy){Text("Yeni $k")}
                    } }
                }
            }
        }
        if(reset<0)AlertDialog(onDismissRequest={reset=0},title={Text("Çizim açılsın mı?")},
            text={Text("Geçerli bir .afpixel dosyası seçersen kaydedilmemiş çizimin yerini alır.")},
            confirmButton={TextButton({reset=0;export("open")}){Text("Dosya seç")}},
            dismissButton={TextButton({reset=0}){Text("Vazgeç")}})
        if(reset>0)AlertDialog(onDismissRequest={reset=0},title={Text("Çizim silinsin mi?")},
            text={Text("Tüm kareler ve katmanlar sıfırlanacak.")},
            confirmButton={TextButton({book=PixelBook(reset);layer=0;rev++;reset=0;note=""}){Text("Yeni çizim")}},
            dismissButton={TextButton({reset=0}){Text("Vazgeç")}})
    }
}
internal class PixelScratch:androidx.lifecycle.ViewModel(){internal val session=PixelSession()}

@Composable
internal fun ProjectMediaEntry(folder:String?) {
    if(folder.isNullOrBlank())return
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    key(folder){
        var job by remember {mutableStateOf<Job?>(null)}
        var result by remember {mutableStateOf("")}
        DisposableEffect(folder){ onDispose {job?.cancel()} }
        OutlinedButton({
            if(job!=null)job?.cancel() else {
                result=""
                job=scope.launch {
                    try {
                        result=withContext(Dispatchers.IO){
                            ProjectMedia.inspect(context.filesDir,folder){ensureActive()}
                        }
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){result="Proje okunamadı veya güvenli tarama sınırını aştı."}
                    finally{job=null}
                }
            }
        }){Text(if(job==null)"Proje varlıklarını incele" else "Taramayı iptal et")}
        if(result.isNotEmpty())Text(result)
    }
}
