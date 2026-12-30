package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.security.TorchProbe
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Original flashlight and ambient-light sensor, repaired as a bounded Manchester probe.
 * Full encrypted optical chat uses the separate QR screen/camera transport. */
@Singleton
class LiFiService @Inject constructor(
    @ApplicationContext private val context:Context,
    private val globalKnowledge:GlobalKnowledgeRepository,
    private val shadowMesh:Lazy<ShadowMeshService>
):SensorEventListener{
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    private val sensorManager=context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor=sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    private val camera=context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraId=runCatching{camera.cameraIdList.firstOrNull{
        camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)==true
    }}.getOrNull()
    private val _isLinkActive=MutableStateFlow(false)
    val isLinkActive=_isLinkActive.asStateFlow()
    @Volatile private var lux=Float.NaN
    @Volatile private var transmitting=false
    private var transmission:Job?=null
    private var receive:Job?=null
    private val chipMs=120L
    @Synchronized fun toggleOpticalLink(active:Boolean){
        if(!active){
            _isLinkActive.value=false;transmission?.cancel();receive?.cancel()
            sensorManager.unregisterListener(this);runCatching{flash(false)};return
        }
        if(_isLinkActive.value)return
        if(sensor==null||!sensorManager.registerListener(this,sensor,SensorManager.SENSOR_DELAY_FASTEST)){
            globalKnowledge.logEvent("LIFI","Ambient light sensor unavailable",2);return
        }
        lux=Float.NaN;_isLinkActive.value=true
        receive=scope.launch{
            var low=Float.NaN
            while(isActive&&_isLinkActive.value){
                val v=lux
                if(!transmitting&&v.isFinite()){
                    if(low.isNaN())low=v
                    val rise=v-low
                    if(rise>maxOf(4f,low*.15f)){
                        val threshold=low+rise*.45f
                        val chips=BooleanArray(TorchProbe.CHIPS)
                        // First bright edge is Manchester preamble bit 1; sample chip centers.
                        delay(chipMs/2)
                        for(i in chips.indices){chips[i]=lux>threshold;if(i<chips.lastIndex)delay(chipMs)}
                        val decoded=TorchProbe.decode(chips)
                        if(decoded>=0&&!transmitting&&_isLinkActive.value)
                            globalKnowledge.logEvent("LIFI","Torch probe received: $decoded (CRC OK; not authenticated)",4)
                        low=Float.NaN
                    }else low=low*.95f+v*.05f
                }else low=Float.NaN
                delay(10)
            }
        }
        globalKnowledge.logEvent("LIFI","Torch probe receiver enabled; QR is the encrypted optical route",4)
    }
    @Synchronized fun transmitData(payload:String){
        if(payload!="VG"||!_isLinkActive.value||cameraId==null||transmitting)return
        transmitting=true
        val code=java.security.SecureRandom().nextInt(65536)
        transmission=scope.launch {
            try{
                withTimeout(10000){
                    flash(false);delay(300)
                    for(chip in TorchProbe.encode(code)){ensureActive();if(!_isLinkActive.value)return@withTimeout;flash(chip);delay(chipMs)}
                }
                if(_isLinkActive.value)globalKnowledge.logEvent("LIFI","Torch probe emitted: $code; receipt unknown",4)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){globalKnowledge.logEvent("LIFI","Torch unavailable: ${e.javaClass.simpleName}",2)}
            finally{runCatching{flash(false)};transmitting=false}
        }
    }
    private fun flash(on:Boolean){cameraId?.let{camera.setTorchMode(it,on)}}
    override fun onSensorChanged(event:SensorEvent?){if(event!=null)lux=event.values[0]}
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){}
}
