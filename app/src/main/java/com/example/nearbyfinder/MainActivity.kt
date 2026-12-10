package com.example.nearbyfinder

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

// Барномаи ёфтани дастгоҳҳои Bluetooth дар атроф (Android 13)
@SuppressLint("MissingPermission")
class MainActivity : AppCompatActivity() {

    private data class Found(
        val address: String,
        var name: String,
        var type: String,
        var rssi: Int
    )

    private val found = LinkedHashMap<String, Found>()
    private val rows = ArrayList<String>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var status: TextView
    private lateinit var scanBtn: Button

    private var btAdapter: BluetoothAdapter? = null
    private var scanning = false
    private val handler = Handler(Looper.getMainLooper())

    // --- Classic Bluetooth (гӯшмонакҳо, калонкаҳо, телефонҳо ва ғ.) ---
    private val classicReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device: BluetoothDevice? =
                        if (Build.VERSION.SDK_INT >= 33)
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                    if (device != null) addDevice(device, rssi, classType(device.bluetoothClass))
                }
            }
        }
    }

    // --- Bluetooth Low Energy (соатҳо, трекерҳо, датчикҳо ва ғ.) ---
    private val bleCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            addDevice(result.device, result.rssi, "BLE дастгоҳ")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }
        status = TextView(this).apply {
            text = "Барои ҷустуҷӯ тугмаро пахш кунед"
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }
        scanBtn = Button(this).apply {
            text = "Ҷустуҷӯро оғоз кун"
            setOnClickListener { if (scanning) stopScan() else checkPermissionsAndScan() }
        }
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, rows)
        val list = ListView(this).apply { this.adapter = this@MainActivity.adapter }

        root.addView(status)
        root.addView(scanBtn)
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        btAdapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    }

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun checkPermissionsAndScan() {
        val missing = neededPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startScan()
        else ActivityCompat.requestPermissions(this, missing.toTypedArray(), 100)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code == 100 && results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) {
            startScan()
        } else {
            Toast.makeText(this, "Иҷозат дода нашуд", Toast.LENGTH_LONG).show()
        }
    }

    private fun startScan() {
        val adapter = btAdapter
        if (adapter == null) {
            Toast.makeText(this, "Bluetooth дар ин дастгоҳ нест", Toast.LENGTH_LONG).show()
            return
        }
        if (!adapter.isEnabled) {
            Toast.makeText(this, "Аввал Bluetooth-ро фаъол кунед", Toast.LENGTH_LONG).show()
            return
        }
        found.clear(); rows.clear(); this.adapter.notifyDataSetChanged()

        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
        ContextCompat.registerReceiver(this, classicReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        adapter.startDiscovery()
        adapter.bluetoothLeScanner?.startScan(bleCallback)

        scanning = true
        scanBtn.text = "Қатъ кун"
        status.text = "Ҷустуҷӯ идома дорад..."
        handler.postDelayed({ if (scanning) stopScan() }, 20_000)
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        handler.removeCallbacksAndMessages(null)
        try {
            btAdapter?.cancelDiscovery()
            btAdapter?.bluetoothLeScanner?.stopScan(bleCallback)
            unregisterReceiver(classicReceiver)
        } catch (_: Exception) {}
        scanBtn.text = "Ҷустуҷӯро оғоз кун"
        status.text = "Тамом шуд. Ёфт шуд: ${found.size}"
    }

    private fun addDevice(device: BluetoothDevice, rssi: Int, type: String) {
        val addr = device.address
        val name = device.name ?: "Номаълум"
        val item = found[addr]
        if (item == null) {
            found[addr] = Found(addr, name, type, rssi)
        } else {
            if (name != "Номаълум") item.name = name
            if (!type.startsWith("BLE") || item.type.startsWith("BLE")) item.type = type
            item.rssi = rssi
        }
        refreshList()
    }

    private fun refreshList() {
        rows.clear()
        found.values.sortedByDescending { it.rssi }.forEach {
            rows.add("${it.name}\n${it.type} • ${it.address} • ${it.rssi} dBm (${distanceLabel(it.rssi)})")
        }
        adapter.notifyDataSetChanged()
        status.text = "Ёфт шуд: ${found.size}"
    }

    private fun distanceLabel(rssi: Int) = when {
        rssi >= -60 -> "хеле наздик"
        rssi >= -75 -> "наздик"
        else -> "дур"
    }

    private fun classType(c: BluetoothClass?): String = when (c?.majorDeviceClass) {
        BluetoothClass.Device.Major.AUDIO_VIDEO -> when (c.deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO -> "Калонка"
            BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
            BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
            BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> "Гӯшмонак"
            else -> "Аудио/видео"
        }
        BluetoothClass.Device.Major.PHONE -> "Телефон"
        BluetoothClass.Device.Major.COMPUTER -> "Компютер"
        BluetoothClass.Device.Major.WEARABLE -> "Соати оқилона"
        BluetoothClass.Device.Major.PERIPHERAL -> "Периферия (мушак/клавиатура)"
        BluetoothClass.Device.Major.IMAGING -> "Принтер/камера"
        BluetoothClass.Device.Major.HEALTH -> "Дастгоҳи тиббӣ"
        else -> "Дастгоҳи дигар"
    }

    override fun onDestroy() {
        stopScan()
        super.onDestroy()
    }
}
