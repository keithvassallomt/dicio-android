package org.stypox.dicio.skills.timermachine

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.SkillInfo
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.standard.StandardRecognizerData
import org.dicio.skill.standard.StandardRecognizerSkill
import org.stypox.dicio.R
import org.stypox.dicio.sentences.Sentences.TimerMachine
import org.stypox.dicio.util.getString
import java.time.Duration
import kotlin.coroutines.resume

class TimerMachineSkill(
    correspondingSkillInfo: SkillInfo,
    data: StandardRecognizerData<TimerMachine>,
) : StandardRecognizerSkill<TimerMachine>(correspondingSkillInfo, data) {

    companion object {
        private val TIMER_MACHINE_PACKAGES = listOf(
            "io.github.deweyreed.timer",     // release
            "io.github.deweyreed.timer.dog",  // dev
        )
        private const val BROADCAST_ACTION =
            "io.github.deweyreed.timer.BROADCAST_TIMER_CONTROL"
        private const val RECEIVER_CLASS =
            "xyz.aprildown.timer.app.broadcast.TimerBroadcastReceiver"
        private const val LIST_RESPONSE_ACTION =
            "io.github.deweyreed.timer.BROADCAST_TIMER_LIST"
        private const val LIST_TIMEOUT_MS = 3000L
    }

    private fun resolvePackage(ctx: SkillContext): String? {
        val pm = ctx.android.packageManager
        for (pkg in TIMER_MACHINE_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0)
                return pkg
            } catch (_: Exception) {
            }
        }
        return null
    }

    override suspend fun generateOutput(
        ctx: SkillContext,
        inputData: TimerMachine,
    ): SkillOutput {
        return when (inputData) {
            is TimerMachine.Set -> handleSet(ctx, inputData)
            is TimerMachine.Pause -> handlePause(ctx, inputData)
            is TimerMachine.Resume -> handleResume(ctx, inputData)
            is TimerMachine.Cancel -> handleCancel(ctx, inputData)
            is TimerMachine.CancelAll -> handleCancelAll(ctx)
            is TimerMachine.List -> handleList(ctx)
        }
    }

    private suspend fun handleSet(
        ctx: SkillContext,
        input: TimerMachine.Set,
    ): SkillOutput {
        val durationText = input.duration
            ?: return TimerMachineOutput.SetAskDuration { dur ->
                createTimer(ctx, dur, input.name)
            }

        val parsed = ctx.parserFormatter?.extractDuration(durationText)?.mixedWithText
        val duration = parsed
            ?.filterIsInstance<org.dicio.numbers.unit.Duration>()
            ?.firstOrNull()
            ?.toJavaDuration()

        if (duration == null) {
            return TimerMachineOutput.SetAskDuration { dur ->
                createTimer(ctx, dur, input.name)
            }
        }

        // If name wasn't captured explicitly (via "called/named"), extract it
        // from leftover text in the duration capture (e.g. "5 minute pasta")
        val name = input.name?.trim()?.takeIf { it.isNotBlank() }
            ?: parsed.filterIsInstance<String>()
                .joinToString("")
                .trim()
                .takeIf { it.isNotBlank() }

        return createTimer(ctx, duration, name)
    }

    private fun createTimer(
        ctx: SkillContext,
        duration: Duration,
        name: String?,
    ): SkillOutput {
        val trimmedName = name?.trim()?.takeIf { it.isNotBlank() }
        val sent = sendTimerCommand(ctx, "create") {
            putExtra("duration_seconds", duration.seconds)
            if (trimmedName != null) {
                putExtra("name", trimmedName)
            }
        }
        return if (sent) {
            TimerMachineOutput.Set(duration.toMillis(), trimmedName)
        } else {
            TimerMachineOutput.Error(
                ctx.getString(R.string.skill_timer_machine_not_installed)
            )
        }
    }

    private fun handlePause(ctx: SkillContext, input: TimerMachine.Pause): SkillOutput {
        val name = input.name?.trim()?.takeIf { it.isNotBlank() }
            ?: return TimerMachineOutput.Error(
                ctx.getString(R.string.skill_timer_machine_no_name)
            )
        sendTimerCommand(ctx, "pause") { putExtra("timer_name", name) }
        return TimerMachineOutput.Paused(name)
    }

    private fun handleResume(ctx: SkillContext, input: TimerMachine.Resume): SkillOutput {
        val name = input.name?.trim()?.takeIf { it.isNotBlank() }
            ?: return TimerMachineOutput.Error(
                ctx.getString(R.string.skill_timer_machine_no_name)
            )
        sendTimerCommand(ctx, "resume") { putExtra("timer_name", name) }
        return TimerMachineOutput.Resumed(name)
    }

    private fun handleCancel(ctx: SkillContext, input: TimerMachine.Cancel): SkillOutput {
        val name = input.name?.trim()?.takeIf { it.isNotBlank() }
            ?: return TimerMachineOutput.Error(
                ctx.getString(R.string.skill_timer_machine_no_name)
            )
        sendTimerCommand(ctx, "reset") { putExtra("timer_name", name) }
        return TimerMachineOutput.Cancelled(name)
    }

    private fun handleCancelAll(ctx: SkillContext): SkillOutput {
        sendTimerCommand(ctx, "dismiss")
        return TimerMachineOutput.AllCancelled()
    }

    data class TimerInfo(val name: String, val remaining: String)

    private suspend fun handleList(ctx: SkillContext): SkillOutput {
        if (resolvePackage(ctx) == null) {
            return TimerMachineOutput.Error(
                ctx.getString(R.string.skill_timer_machine_not_installed)
            )
        }
        val timers = queryTimerList(ctx)
            ?: return TimerMachineOutput.TimerList(emptyList())
        return TimerMachineOutput.TimerList(timers)
    }

    private suspend fun queryTimerList(ctx: SkillContext): List<TimerInfo>? {
        return withTimeoutOrNull(LIST_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(context: Context?, intent: Intent?) {
                        val names = intent?.getStringArrayExtra("timer_names")
                            ?: emptyArray()
                        val remaining = intent?.getStringArrayExtra("timer_remaining")
                            ?: emptyArray()
                        val timers = names.indices.map { i ->
                            TimerInfo(
                                name = names.getOrElse(i) { "Timer" },
                                remaining = remaining.getOrElse(i) { "" },
                            )
                        }
                        try {
                            ctx.android.unregisterReceiver(this)
                        } catch (_: Exception) {
                        }
                        continuation.resume(timers)
                    }
                }

                val filter = IntentFilter(LIST_RESPONSE_ACTION)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ctx.android.registerReceiver(
                        receiver, filter, Context.RECEIVER_EXPORTED
                    )
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    ctx.android.registerReceiver(receiver, filter)
                }

                continuation.invokeOnCancellation {
                    try {
                        ctx.android.unregisterReceiver(receiver)
                    } catch (_: Exception) {
                    }
                }

                sendTimerCommand(ctx, "list")
            }
        }
    }

    private fun sendTimerCommand(
        ctx: SkillContext,
        command: String,
        extras: Intent.() -> Unit = {},
    ): Boolean {
        val pkg = resolvePackage(ctx) ?: return false
        val intent = Intent(BROADCAST_ACTION).apply {
            component = ComponentName(pkg, RECEIVER_CLASS)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra("command", command)
            extras()
        }
        return try {
            ctx.android.sendBroadcast(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
