package com.chemscanner.omniscient.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.chemscanner.omniscient.optical.TorchProbe
import kotlinx.coroutines.*
import java.security.SecureRandom
import kotlin.math.max

/** Physical light link calibration. Never invoked by normal chat, and never sends chat ciphertext. */
class TorchProbeActivity:ComponentActivity(),SensorEventListener{
    private lateinit var cameras:CameraManager
    private lateinit var sensors:SensorManager
    private var flash:String?=null
    private var light:Sensor?=null
    private var job:Job?=null
    private var working by mutableStateOf(false)
    private var status by mutableStateOf("Ready")
    private var sent by mutableStateOf<Int?>(null)
    private var received by mutableStateOf<Int?>(null)
    private var calibration=false
    private var baseline=-1f
    private var level=false
    private var roseAt=0L
    private var lastFall=0L
    private var gap=0L
    private var decoder=TorchProbe.Receiver()
    private var listening=false
    private val lock=Any()
    @Volatile private var transmitting=false
    private var torchPossiblyOn=false
    private val handler=Handler(Looper.getMainLooper())
    private val watchdog=Runnable{if(working&&transmitting){job?.cancel();val off=turnOff();status=if(off)"Probe deadline reached; torch-off requested" else "Torch off request failed; use system flashlight switch"}}
    private var closed=false
    private val permission=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted&&!closed)transmit() else status="Camera permission denied"
    }
    private fun setFlash(on:Boolean):Boolean=synchronized(lock){
        if(on&&!transmitting)return@synchronized false
        val id=flash?:return@synchronized false
        if(on)torchPossiblyOn=true
        val ok=runCatching{cameras.setTorchMode(id,on);true}.getOrDefault(false)
        if(ok&&!on)torchPossiblyOn=false
        ok
    }
    private fun turnOff():Boolean=synchronized(lock){
        transmitting=false
        if(!torchPossiblyOn)return@synchronized true
        val id=flash?:return@synchronized false
        val ok=runCatching{cameras.setTorchMode(id,false);true}.getOrDefault(false)
        if(ok)torchPossiblyOn=false
        ok
    }
    private fun cancelAll():Boolean{
        handler.removeCallbacks(watchdog)
        job?.cancel()
        val off=turnOff()
        if(!off)status="Torch off request failed; use system flashlight switch"
        if(listening){sensors.unregisterListener(this);listening=false}
        calibration=false
        if(job?.isActive!=true && !working)job=null
        return off
    }
    private fun transmit(){
        if(working||closed||flash==null)return
        working=true;received=null
        val nibble=SecureRandom().nextInt(16);sent=nibble
        val widths=TorchProbe.widths(nibble)
        status="Transmitting probe ${nibble.toString(16).uppercase()} (maximum 11 seconds)"
        synchronized(lock){transmitting=true}
        handler.postDelayed(watchdog,TorchProbe.MAX_DURATION_MS+750L)
        job=lifecycleScope.launch{
            var ok=false
            try{
                withContext(Dispatchers.IO){
                    val deadline=SystemClock.elapsedRealtime()+TorchProbe.MAX_DURATION_MS+750L
                    for(width in widths){
                        ensureActive()
                        if(SystemClock.elapsedRealtime()>deadline||!setFlash(true))throw IllegalStateException("Torch unavailable")
                        try{delay(width.toLong())}finally{if(!setFlash(false))throw IllegalStateException("Torch off failed")}
                        delay(TorchProbe.GAP_MS.toLong())
                    }
                    ok=true
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(!closed)status="Torch probe failed"}
            finally{
                handler.removeCallbacks(watchdog)
                val off=turnOff()
                if(!closed){
                    working=false
                    if(!off)status="Torch off request failed; use system flashlight switch"
                    else if(ok)status="Probe played; compare receiver's decoded value"
                }
            }
        }
    }
    private fun listen(){
        val sensor=light?:return
        if(working||closed)return
        working=true;received=null;sent=null
        baseline=-1f;calibration=true;listening=true;level=false;roseAt=0;lastFall=0;gap=0;decoder=TorchProbe.Receiver()
        if(!sensors.registerListener(this,sensor,SensorManager.SENSOR_DELAY_FASTEST)){
            listening=false;working=false;status="Light sensor unavailable";return
        }
        status="Calibrating ambient light; keep the other phone's torch off"
        job=lifecycleScope.launch{
            try{
                delay(1200)
                if(baseline<0){status="No ambient sensor sample";return@launch}
                calibration=false;status="Ready. Aim the other phone's torch at this sensor, not at a person."
                delay(20000)
                if(received==null)status="No valid probe received; sensor timing or light level insufficient"
            }finally{
                sensors.unregisterListener(this@TorchProbeActivity);listening=false;calibration=false;working=false
            }
        }
    }
    override fun onSensorChanged(event:SensorEvent){
        if(!listening||event.sensor.type!=Sensor.TYPE_LIGHT||event.values.isEmpty())return
        val lux=event.values[0];if(!lux.isFinite()||lux<0)return
        if(calibration){baseline=max(baseline,lux);return}
        if(baseline<0)return
        val now=event.timestamp/1_000_000L
        val threshold=max(15f,baseline*0.35f)
        if(!level&&lux>=baseline+threshold){
            level=true;roseAt=now;gap=if(lastFall==0L)0 else now-lastFall
        }else if(level&&lux<=baseline+threshold*0.4f){
            level=false;lastFall=now
            val value=decoder.pulse(now-roseAt,gap)
            if(value!=null){
                received=value
                status="Decoded probe ${value.toString(16).uppercase()} (CRC passed). Compare with sender."
                job?.cancel()
            }
        }
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int)=Unit
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cameras=getSystemService(Context.CAMERA_SERVICE) as CameraManager
        sensors=getSystemService(Context.SENSOR_SERVICE) as SensorManager
        light=sensors.getDefaultSensor(Sensor.TYPE_LIGHT)
        flash=runCatching{cameras.cameraIdList.firstOrNull{
            val c=cameras.getCameraCharacteristics(it)
            c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true&&c.get(CameraCharacteristics.LENS_FACING)==CameraCharacteristics.LENS_FACING_BACK
        }}.getOrNull()
        setContent{
            MaterialTheme(colorScheme=darkColorScheme()){
                Surface(Modifier.fillMaxSize()){
                    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        Text("Torch · physical link probe",style=MaterialTheme.typography.titleLarge)
                        Text("Experimental 4-bit test, not chat or Li-Fi networking. Slow light pulses only. Do not aim at eyes; avoid use if sensitive to flashing lights.")
                        Text("Receiver: tap Calibrate & listen; sender: wait for Ready, then transmit. Compare values.")
                        Text("Flash: ${if(flash!=null)"available" else "unavailable"} · light sensor: ${if(light!=null)"available" else "unavailable"}")
                        Button(enabled=!working&&light!=null,onClick={listen()}){Text("Calibrate & listen")}
                        Button(enabled=!working&&flash!=null,onClick={
                            if(ContextCompat.checkSelfPermission(this@TorchProbeActivity,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)transmit()
                            else permission.launch(Manifest.permission.CAMERA)
                        }){Text("Transmit short probe")}
                        OutlinedButton(onClick={if(cancelAll())status="Stopped (no further pulses requested)"}){Text("Stop")}
                        sent?.let{Text("Sent value: ${it.toString(16).uppercase()}")}
                        received?.let{Text("Received value: ${it.toString(16).uppercase()}")}
                        Text(status)
                    }
                }
            }
        }
    }
    override fun onStop(){super.onStop();cancelAll()}
    override fun onDestroy(){closed=true;cancelAll();super.onDestroy()}
}
