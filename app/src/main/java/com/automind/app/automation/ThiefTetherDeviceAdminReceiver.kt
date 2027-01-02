package com.ruhxmind.app.automation

import android.app.admin.DeviceAdminReceiver

/**
 * User-approved device administrator used only for the explicit SIM-change auto-lock option.
 * The app never activates or removes this administrator without the system confirmation UI.
 */
class ThiefTetherDeviceAdminReceiver : DeviceAdminReceiver()
