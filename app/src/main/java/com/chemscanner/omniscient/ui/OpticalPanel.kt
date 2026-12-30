package com.chemscanner.omniscient.ui

import android.graphics.Bitmap
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.chemscanner.omniscient.transport.NearbyTransportHub
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors

/** Original QRGenerator/QRScanner concept, corrected camera lifecycle and Y-plane stride. */
@Composable
fun OpticalPanel(hub:NearbyTransportHub){
    val state by hub.optical.collectAsState()
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp)){
        Text(state.detail,style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(state.mode!="scan") OutlinedButton(onClick={hub.opticalScan()}){Text(if(state.mode=="send")"Scan receipt" else "Receive QR")}
            if(state.mode=="scan"||state.mode=="receipt") OutlinedButton(onClick={hub.opticalIdle()}){Text("Close scanner")}
            if(state.mode=="send"||state.mode=="scan") OutlinedButton(onClick={hub.stop()}){Text("Cancel link")}
        }
        if(state.mode=="send"||state.mode=="receipt"){
            val bitmap=remember(state.code){
                runCatching{
                    val m=QRCodeWriter().encode(state.code,BarcodeFormat.QR_CODE,512,512,
                        mapOf(EncodeHintType.MARGIN to 4,EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M))
                    val pixels=IntArray(m.width*m.height){i->if(m[i%m.width,i/m.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE}
                    Bitmap.createBitmap(pixels,m.width,m.height,Bitmap.Config.ARGB_8888)
                }.getOrNull()
            }
            if(bitmap!=null)Image(bitmap.asImageBitmap(),"Encrypted optical frame",Modifier.size(230.dp))
        }else if(state.mode=="scan")OpticalCamera(hub::opticalAccept,Modifier.fillMaxWidth().height(220.dp))
    }
}
@Composable
private fun OpticalCamera(onCode:(String)->Unit,modifier:Modifier){
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val callback by rememberUpdatedState(onCode)
    val preview=remember{PreviewView(context)}
    var error by remember{mutableStateOf(false)}
    DisposableEffect(owner,preview){
        val executor=Executors.newSingleThreadExecutor()
        val future=ProcessCameraProvider.getInstance(context)
        val p=Preview.Builder().build().also{it.setSurfaceProvider(preview.surfaceProvider)}
        val analysis=ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        var disposed=false
        var provider:ProcessCameraProvider?=null
        analysis.setAnalyzer(executor){image->
            try{
                val plane=image.planes[0];val w=image.width;val h=image.height
                val y=ByteArray(w*h);val buf=plane.buffer
                val offset=buf.position()
                for(row in 0 until h)for(col in 0 until w)y[row*w+col]=buf.get(offset+row*plane.rowStride+col*plane.pixelStride)
                val src=PlanarYUVLuminanceSource(y,w,h,0,0,w,h,false)
                val result=MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(src)),mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE)))
                ContextCompat.getMainExecutor(context).execute{if(!disposed)callback(result.text)}
            }catch(_:Exception){}finally{image.close()}
        }
        future.addListener({
            if(!disposed)try{
                provider=future.get();provider?.bindToLifecycle(owner,CameraSelector.DEFAULT_BACK_CAMERA,p,analysis)
            }catch(_:Exception){error=true}
        },ContextCompat.getMainExecutor(context))
        onDispose{disposed=true;analysis.clearAnalyzer();provider?.unbind(p,analysis);executor.shutdown()}
    }
    if(error)Text("Camera unavailable")else AndroidView(factory={preview},modifier=modifier)
}
