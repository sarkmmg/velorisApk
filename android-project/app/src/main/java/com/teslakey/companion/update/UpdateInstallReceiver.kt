package com.teslakey.companion.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed interface UpdateInstallEvent {
    data class PendingUserAction(val confirmIntent: Intent) : UpdateInstallEvent
    data object Success : UpdateInstallEvent
    data object Cancelled : UpdateInstallEvent
    data class Error(val message: String) : UpdateInstallEvent
}

object UpdateInstallBus {
    private val _events = MutableSharedFlow<UpdateInstallEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<UpdateInstallEvent> = _events.asSharedFlow()

    fun hasActiveSubscriber(): Boolean = _events.subscriptionCount.value > 0

    fun emit(event: UpdateInstallEvent) {
        _events.tryEmit(event)
    }
}

/**
 * Receives Android [PackageInstaller.Session] commit results on Android 8–15 (API 26–35).
 * Routes [PackageInstaller.STATUS_PENDING_USER_ACTION] to the foreground Activity (avoiding
 * Android 14/15 Background Activity Launch blocks) and surfaces exact OS failure reasons.
 */
class UpdateInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        val rawMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.trim().orEmpty()
        val detailSuffix = if (rawMessage.isNotEmpty()) " ($rawMessage)" else ""

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    if (UpdateInstallBus.hasActiveSubscriber()) {
                        UpdateInstallBus.emit(UpdateInstallEvent.PendingUserAction(confirmIntent))
                    } else {
                        confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        runCatching {
                            context.startActivity(confirmIntent)
                        }.onFailure { err ->
                            UpdateInstallBus.emit(
                                UpdateInstallEvent.Error(
                                    err.message ?: "Unable to open Android update installer."
                                )
                            )
                        }
                    }
                } else {
                    UpdateInstallBus.emit(
                        UpdateInstallEvent.Error("Android did not provide an install confirmation prompt.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                UpdateInstallBus.emit(UpdateInstallEvent.Success)
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                UpdateInstallBus.emit(UpdateInstallEvent.Cancelled)
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                UpdateInstallBus.emit(
                    UpdateInstallEvent.Error(
                        "ხელმოწერა არ ემთხვევა (Signature conflict) — განახლებისთვის ჯერ წაშალეთ ძველი აპი და დააყენეთ ახალი APK.$detailSuffix"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                UpdateInstallBus.emit(
                    UpdateInstallEvent.Error(
                        "ტელეფონში არასაკმარისი მეხსიერებაა განახლების დასაყენებლად.$detailSuffix"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_INVALID -> {
                UpdateInstallBus.emit(
                    UpdateInstallEvent.Error(
                        "ჩამოტვირთული APK ფაილი დაზიანებულია ან არასწორია.$detailSuffix"
                    )
                )
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                UpdateInstallBus.emit(
                    UpdateInstallEvent.Error(
                        "APK ვერსია შეუთავსებელია ამ მოწყობილობასთან.$detailSuffix"
                    )
                )
            }

            else -> {
                UpdateInstallBus.emit(
                    UpdateInstallEvent.Error(
                        "ინსტალაცია ვერ დასრულდა (კოდი $status)$detailSuffix"
                    )
                )
            }
        }
    }
}
