package com.transpolink.logs.admin

// Simple data holder for admin device role
// isMaster: true if this phone is an admin/master device
// carPlate: optional car plate when device is in User (Car) mode

data class DeviceRole(
    val isMaster: Boolean = true,
    val carPlate: String? = null
)
