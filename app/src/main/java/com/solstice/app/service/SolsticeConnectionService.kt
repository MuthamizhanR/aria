package com.solstice.app.service

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import com.solstice.app.IncomingCallActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class TelecomCallEvent {
    ANSWERED,
    REJECTED,
    DISCONNECTED,
    HELD,
    UNHELD
}

/**
 * Self-Managed Android Telecom ConnectionService for Solstice v7.0.
 *
 * Registers Solstice as a native VoIP PhoneAccount (identical architecture to WhatsApp/Telegram):
 * - Native Bluetooth earbuds, car head-unit, and smartwatch answer/hang-up button support.
 * - System-level audio focus arbitration (automatically holds/yields if a cellular GSM call arrives).
 * - Seamless fallback to IncomingCallActivity + CallStyle notification on OEMs that restrict Telecom.
 */
class SolsticeConnectionService : ConnectionService() {

    override fun onCreateIncomingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val extras = request?.extras
        val callerName = extras?.getString(EXTRA_CALLER_NAME).orEmpty().ifBlank { "Aria" }
        val subtitle = extras?.getString(EXTRA_CALL_SUBTITLE).orEmpty()
        val wakeLabel = extras?.getString(EXTRA_WAKE_LABEL).orEmpty()

        val conn = SolsticeCallConnection(
            appContext = applicationContext,
            callerName = callerName,
            subtitle = subtitle,
            wakeLabel = wakeLabel,
            isIncoming = true
        )
        conn.setRinging()
        SolsticeTelecomManager.setActiveConnection(conn)
        return conn
    }

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ): Connection {
        val callerName = request?.extras?.getString(EXTRA_CALLER_NAME).orEmpty().ifBlank { "Aria" }
        val conn = SolsticeCallConnection(
            appContext = applicationContext,
            callerName = callerName,
            subtitle = "",
            wakeLabel = "",
            isIncoming = false
        )
        conn.setDialing()
        conn.setActive()
        SolsticeTelecomManager.setActiveConnection(conn)
        return conn
    }

    override fun onCreateIncomingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?
    ) {
        super.onCreateIncomingConnectionFailed(connectionManagerPhoneAccount, request)
        val extras = request?.extras
        val callerName = extras?.getString(EXTRA_CALLER_NAME).orEmpty().ifBlank { "Aria" }
        val subtitle = extras?.getString(EXTRA_CALL_SUBTITLE).orEmpty()
        val wakeLabel = extras?.getString(EXTRA_WAKE_LABEL).orEmpty()
        runCatching {
            startActivity(IncomingCallActivity.createIntent(applicationContext, callerName, subtitle, wakeLabel))
        }
    }

    companion object {
        const val EXTRA_CALLER_NAME = "solstice_telecom_caller_name"
        const val EXTRA_CALL_SUBTITLE = "solstice_telecom_subtitle"
        const val EXTRA_WAKE_LABEL = "solstice_telecom_wake_label"
    }
}

class SolsticeCallConnection(
    private val appContext: Context,
    private val callerName: String,
    private val subtitle: String,
    private val wakeLabel: String,
    private val isIncoming: Boolean
) : Connection() {

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            connectionProperties = PROPERTY_SELF_MANAGED
        }
        connectionCapabilities = CAPABILITY_MUTE or CAPABILITY_SUPPORT_HOLD or CAPABILITY_HOLD
        audioModeIsVoip = true
        setCallerDisplayName(callerName, TelecomManager.PRESENTATION_ALLOWED)
        setAddress(Uri.fromParts("tel", callerName.filter { it.isLetterOrDigit() }.ifBlank { "Solstice" }, null), TelecomManager.PRESENTATION_ALLOWED)
    }

    override fun onShowIncomingCallUi() {
        if (isIncoming) {
            runCatching {
                appContext.startActivity(
                    IncomingCallActivity.createIntent(appContext, callerName, subtitle, wakeLabel)
                )
            }
        }
    }

    override fun onAnswer() {
        setActive()
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.ANSWERED)
    }

    override fun onReject() {
        setDisconnected(DisconnectCause(DisconnectCause.REJECTED))
        destroy()
        SolsticeTelecomManager.clearActiveConnection(this)
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.REJECTED)
    }

    override fun onDisconnect() {
        setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
        destroy()
        SolsticeTelecomManager.clearActiveConnection(this)
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.DISCONNECTED)
    }

    override fun onAbort() {
        setDisconnected(DisconnectCause(DisconnectCause.CANCELED))
        destroy()
        SolsticeTelecomManager.clearActiveConnection(this)
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.DISCONNECTED)
    }

    override fun onHold() {
        setOnHold()
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.HELD)
    }

    override fun onUnhold() {
        setActive()
        SolsticeTelecomManager.emitEvent(TelecomCallEvent.UNHELD)
    }

    @Suppress("DEPRECATION")
    override fun onCallAudioStateChanged(state: CallAudioState?) {
        super.onCallAudioStateChanged(state)
    }
}

object SolsticeTelecomManager {
    private const val ACCOUNT_ID = "solstice_self_managed_voip_v1"

    @Volatile
    private var activeConnection: SolsticeCallConnection? = null

    private val _events = MutableSharedFlow<TelecomCallEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TelecomCallEvent> = _events.asSharedFlow()

    internal fun setActiveConnection(conn: SolsticeCallConnection) {
        activeConnection = conn
    }

    internal fun clearActiveConnection(conn: SolsticeCallConnection) {
        if (activeConnection === conn) {
            activeConnection = null
        }
    }

    internal fun emitEvent(event: TelecomCallEvent) {
        _events.tryEmit(event)
    }

    fun phoneAccountHandle(context: Context): PhoneAccountHandle = PhoneAccountHandle(
        ComponentName(context.applicationContext, SolsticeConnectionService::class.java),
        ACCOUNT_ID
    )

    fun registerPhoneAccount(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            val handle = phoneAccountHandle(context)
            val account = PhoneAccount.builder(handle, "Solstice Voice")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .build()
            tm.registerPhoneAccount(account)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun reportIncomingCall(
        context: Context,
        callerName: String,
        subtitle: String = "",
        wakeLabel: String = ""
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            registerPhoneAccount(context)
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            val handle = phoneAccountHandle(context)
            val extras = Bundle().apply {
                putString(SolsticeConnectionService.EXTRA_CALLER_NAME, callerName)
                putString(SolsticeConnectionService.EXTRA_CALL_SUBTITLE, subtitle)
                putString(SolsticeConnectionService.EXTRA_WAKE_LABEL, wakeLabel)
            }
            tm.addNewIncomingCall(handle, extras)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun startOutgoingCall(context: Context, callerName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return runCatching {
            registerPhoneAccount(context)
            val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager ?: return false
            val handle = phoneAccountHandle(context)
            val uri = Uri.fromParts("tel", callerName.filter { it.isLetterOrDigit() }.ifBlank { "Solstice" }, null)
            val extras = Bundle().apply {
                putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                putBundle(
                    TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS,
                    Bundle().apply {
                        putString(SolsticeConnectionService.EXTRA_CALLER_NAME, callerName)
                    }
                )
            }
            tm.placeCall(uri, extras)
            true
        }.getOrDefault(false)
    }

    fun markActiveConnected() {
        runCatching { activeConnection?.setActive() }
    }

    fun endActiveCall() {
        val conn = activeConnection ?: return
        activeConnection = null
        runCatching {
            conn.setDisconnected(DisconnectCause(DisconnectCause.LOCAL))
            conn.destroy()
        }
    }
}
