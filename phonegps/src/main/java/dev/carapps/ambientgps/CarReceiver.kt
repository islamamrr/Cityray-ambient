package dev.carapps.ambientgps

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts sending when the car's Bluetooth connects, stops when it disconnects. */
class CarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
        val car = Link.carAddress(context) ?: return
        if (device.address != car || !Link.autoStart(context)) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> GpsService.start(context)
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> GpsService.stop(context)
        }
    }
}
