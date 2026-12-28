package ru.mazda3bl.diagnostic

import android.content.*
import android.content.pm.PackageManager
import android.hardware.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun light24(enabled:Boolean,manual:Float):Float{
    val ctx=LocalContext.current
    var ambient by remember{mutableStateOf<Float?>(null)}
    DisposableEffect(enabled){
        val manager=ctx.getSystemService(SensorManager::class.java)
        val sensor=manager.getDefaultSensor(Sensor.TYPE_LIGHT)
        val listener=object:SensorEventListener{
            override fun onAccuracyChanged(s:Sensor?,accuracy:Int){}
            override fun onSensorChanged(e:SensorEvent){
                val lux=e.values[0]
                val next=when{lux<12->0.4f;lux<100->0.60f;lux<500->0.8f;else->1f}
                if(ambient!=next) ambient=next
            }
        }
        val owner=ctx as? androidx.lifecycle.LifecycleOwner
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME && enabled && sensor!=null)
                manager.registerListener(listener,sensor,SensorManager.SENSOR_DELAY_NORMAL)
            if(event==androidx.lifecycle.Lifecycle.Event.ON_PAUSE) manager.unregisterListener(listener)
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose{owner?.lifecycle?.removeObserver(observer);manager.unregisterListener(listener)}
    }
    return if(enabled) ambient ?: manual else manual
}

private val keys24=setOf("brightnessNight","brightnessDay","night","warningTemp","warningVoltage","warningSound","showRange","showAtf","price23","ambient24","eco24","aux24")
private fun snapshot24(ctx:Context){
    val p=ctx.getSharedPreferences("diagnostic_settings",0)
    val backup=ctx.getSharedPreferences("profiles24",0)
    val target=backup.edit()
    val values=p.all.filterKeys{it in keys24}
    if(values.isEmpty())return
    val serialized=org.json.JSONObject(values).toString()
    val last=backup.getString("latest",null)
    if(last!=null && last!=serialized)target.putString("previous",last)
    target.putString("latest",serialized).apply()
}
@Composable
internal fun Backup24(){
    val ctx=LocalContext.current
    DisposableEffect(ctx){
        val p=ctx.getSharedPreferences("diagnostic_settings",0)
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,k->if(k in keys24)snapshot24(ctx)}
        snapshot24(ctx)
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose{p.unregisterOnSharedPreferenceChangeListener(listener)}
    }
}

@Suppress("DEPRECATION")
private fun checked24(ctx:Context,uri:Uri):File{
    val root=File(ctx.cacheDir,"trip_exports")
    check(root.isDirectory || root.mkdirs())
    val tmp=File.createTempFile("update-",".apk",root)
    try{
        checkNotNull(ctx.contentResolver.openInputStream(uri)).use{src->
            tmp.outputStream().use{out->
                val buf=ByteArray(65536)
                var total=0L
                while(true){
                    val n=src.read(buf)
                    if(n<0)break
                    total+=n
                    require(total<=100L*1024*1024){"APK больше 100 МБ"}
                    out.write(buf,0,n)
                }
            }
        }
        val pm=ctx.packageManager
        val old=pm.getPackageInfo(ctx.packageName,PackageManager.GET_SIGNATURES)
        val next=requireNotNull(pm.getPackageArchiveInfo(tmp.absolutePath,PackageManager.GET_SIGNATURES)){"Не удалось прочитать APK"}
        require(next.packageName==old.packageName && next.versionCode>old.versionCode){"Нужна более новая версия этого приложения"}
        val certs=old.signatures?.toSet().orEmpty()
        require(certs.isNotEmpty() && certs==next.signatures?.toSet()){"Другая подпись APK"}
        val result=File(root,"update-${next.versionCode}.apk")
        check(tmp.renameTo(result))
        return result
    }finally{tmp.delete()}
}

@Composable
internal fun Updates24(){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var note by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) scope.launch{
            busy=true
            try{
                note="Проверяю APK…"
                val f=withContext(Dispatchers.IO){checked24(ctx,uri)}
                val u=androidx.core.content.FileProvider.getUriForFile(ctx,ctx.packageName+".tripfiles",f)
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                note="APK передан установщику Android"
            }catch(e:CancellationException){throw e}
            catch(e:Exception){note=e.message ?: "Не удалось открыть пакет"}
            finally{busy=false}
        }
    }
    Text("Настройки и обновление",style=MaterialTheme.typography.titleLarge)
    Text("Две последние локальные копии настроек приборки, предупреждений и цены. После восстановления перезапустите приложение.")
    val backup=ctx.getSharedPreferences("profiles24",0)
    TextButton(onClick={
        val data=backup.getString("previous",null)
        if(data==null) note="Предыдущей копии пока нет"
        else runCatching{
            val obj=org.json.JSONObject(data)
            val edit=ctx.getSharedPreferences("diagnostic_settings",0).edit()
            for(key in keys24)when(val v=obj.opt(key)){
                is Boolean->edit.putBoolean(key,v)
                is Number->edit.putFloat(key,v.toFloat())
                is String->edit.putString(key,v)
                else->edit.remove(key)
            }
            edit.apply()
            note="Настройки восстановлены. Перезапустите приложение."
        }.onFailure{note="Ошибка чтения копии"}
    }){Text("Вернуть предыдущие настройки")}
    TextButton(onClick={runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/volotovking95-droid/Mazda3BLDiagnostic/actions/workflows/build-apk.yml")))}.onFailure{note="Не удалось открыть браузер"}}){Text("Сборки GitHub")}
    Button(enabled=!busy,onClick={
        if(ctx.packageManager.canRequestPackageInstalls()) pick.launch(arrayOf("*/*"))
        else {
            note="Для выбранного APK требуется разрешение Android. После настройки нажмите ещё раз."
            runCatching{ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+ctx.packageName)))}
        }
    }){Text("Установить обновление из APK")}
    Text(note)
}
