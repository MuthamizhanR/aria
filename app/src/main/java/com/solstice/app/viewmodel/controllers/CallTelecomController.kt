package com.solstice.app.viewmodel.controllers

import android.content.Context
import com.solstice.app.service.SolsticeTelecomManager

/**
 * Modular Call & Native Telecom Controller extracted from SolsticeViewModel.
 * Registers Solstice's self-managed VoIP PhoneAccount and coordinates Android TelecomManager
 * call lifecycle events for Bluetooth headsets, smartwatches, and cellular call arbitration.
 */
class CallTelecomController(
    private val appContext: Context
) {
    fun registerPhoneAccount() {
        SolsticeTelecomManager.registerPhoneAccount(appContext)
    }

    fun notifyOutgoingCallStarted(companionName: String) {
        SolsticeTelecomManager.startOutgoingCall(appContext, companionName)
    }

    fun notifyIncomingCallStarted(companionName: String, subtitle: String = "") {
        SolsticeTelecomManager.reportIncomingCall(appContext, companionName, subtitle)
    }

    fun notifyCallAnswered() {
        SolsticeTelecomManager.markActiveConnected()
    }

    fun notifyCallEnded() {
        SolsticeTelecomManager.endActiveCall()
    }
}
