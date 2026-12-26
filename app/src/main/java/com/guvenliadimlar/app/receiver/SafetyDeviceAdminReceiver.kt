package com.guvenliadimlar.app.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class SafetyDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Cihaz Yöneticisi kapatılırsa Güvenli Adımlar uygulaması çocuk tarafından silinebilir. Kapatmak istediğinizden emin misiniz?"
    }
}
