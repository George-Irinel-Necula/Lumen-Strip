package com.necula.lumenstrip.service

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.necula.lumenstrip.DebugLog
import com.necula.lumenstrip.LumenApplication
import com.necula.lumenstrip.ui.theme.LumenTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Lights & Bluetooth off": switch the strips to the Bluetooth-off color FIRST (while
 * Bluetooth still works), then ask Android to turn Bluetooth off. Started from the Quick
 * Settings tile, the app shortcut or the Auto tab.
 */
class BtOffActivity : ComponentActivity() {
    private val vm by lazy { (application as LumenApplication).controller }
    private var status by mutableStateOf("Switching the lights…")

    private val disable = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        lifecycleScope.launch {
            delay(800) // Bluetooth takes a moment to start shutting down
            if (vm.ble.isBluetoothOn) {
                // the popup didn't turn it off (not supported on this phone, or dismissed):
                // the lights are already set, so open the Bluetooth page for one more tap
                DebugLog.log("BT-off shortcut: Bluetooth still on after the prompt (result ${r.resultCode}), opening Bluetooth settings")
                Toast.makeText(this@BtOffActivity, "Lights are set. Now switch Bluetooth off here.", Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            } else {
                DebugLog.log("BT-off shortcut: Bluetooth turned off")
            }
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LumenTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Row(
                        Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF16161F)).padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(Color(0xFF000000 or vm.btOffColor.toLong()))
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(status, style = MaterialTheme.typography.titleSmall, color = Color.White)
                        Spacer(Modifier.width(14.dp))
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    }
                }
            }
        }
        if (savedInstanceState != null) return
        lifecycleScope.launch {
            val n = vm.sendBtOffColorBeforeShutdown()
            if (n == 0) {
                Toast.makeText(this@BtOffActivity, "No strip connected, couldn't switch the lights", Toast.LENGTH_LONG).show()
            }
            if (!vm.ble.isBluetoothOn) { finish(); return@launch }
            status = "Turning Bluetooth off…"
            delay(150)
            try {
                disable.launch(Intent(ACTION_REQUEST_DISABLE))
                DebugLog.log("BT-off shortcut: asked Android to turn Bluetooth off")
            } catch (e: ActivityNotFoundException) {
                DebugLog.log("BT-off shortcut: no system prompt, opening Bluetooth settings")
                Toast.makeText(this@BtOffActivity, "Lights are set. Turn Bluetooth off here.", Toast.LENGTH_LONG).show()
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                finish()
            } catch (e: SecurityException) {
                DebugLog.log("BT-off shortcut: prompt refused (${e.message}), opening Bluetooth settings")
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                finish()
            }
        }
    }

    companion object {
        /** hidden in the SDK, but the system Settings app handles it on most phones */
        const val ACTION_REQUEST_DISABLE = "android.bluetooth.adapter.action.REQUEST_DISABLE"
    }
}
