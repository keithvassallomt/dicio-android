package org.stypox.dicio.skills.timermachine

import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.AlwaysBestScore
import org.dicio.skill.skill.AlwaysWorstScore
import org.dicio.skill.skill.InteractionPlan
import org.dicio.skill.skill.Score
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillOutput
import org.dicio.skill.skill.Specificity
import org.stypox.dicio.R
import org.stypox.dicio.io.graphical.HeadlineSpeechSkillOutput
import org.stypox.dicio.util.getString
import java.time.Duration

sealed interface TimerMachineOutput : SkillOutput {

    class Set(
        private val durationMillis: Long,
        private val name: String?,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String {
            val duration = ctx.parserFormatter!!
                .niceDuration(
                    org.dicio.numbers.unit.Duration(Duration.ofMillis(durationMillis))
                )
                .speech(true)
                .get()
            return if (name == null) {
                ctx.getString(R.string.skill_timer_machine_set, duration)
            } else {
                ctx.getString(R.string.skill_timer_machine_set_name, name, duration)
            }
        }
    }

    class SetAskDuration(
        private val onGotDuration: suspend (Duration) -> SkillOutput,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_timer_machine_no_duration)

        override fun getInteractionPlan(ctx: SkillContext): InteractionPlan {
            val durationSkill = object : Skill<Duration?>(
                TimerMachineInfo, Specificity.HIGH
            ) {
                override fun score(
                    ctx: SkillContext,
                    input: String
                ): Pair<Score, Duration?> {
                    val duration = ctx.parserFormatter!!
                        .extractDuration(input)
                        .first
                        ?.toJavaDuration()

                    return Pair(
                        if (duration == null) AlwaysWorstScore else AlwaysBestScore,
                        duration
                    )
                }

                override suspend fun generateOutput(
                    ctx: SkillContext,
                    inputData: Duration?
                ): SkillOutput {
                    return if (inputData == null) {
                        throw RuntimeException(
                            "AlwaysWorstScore still triggered generateOutput"
                        )
                    } else {
                        onGotDuration(inputData)
                    }
                }
            }

            return InteractionPlan.StartSubInteraction(
                reopenMicrophone = true,
                nextSkills = listOf(durationSkill),
            )
        }
    }

    class Paused(
        private val name: String,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_timer_machine_paused, name)
    }

    class Resumed(
        private val name: String,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_timer_machine_resumed, name)
    }

    class Cancelled(
        private val name: String,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_timer_machine_cancelled, name)
    }

    class AllCancelled : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String =
            ctx.getString(R.string.skill_timer_machine_all_cancelled)
    }

    class TimerList(
        private val timers: List<TimerMachineSkill.TimerInfo>,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String {
            if (timers.isEmpty()) {
                return ctx.getString(R.string.skill_timer_machine_list_none)
            }

            val header = if (timers.size == 1) {
                ctx.getString(R.string.skill_timer_machine_list_one)
            } else {
                ctx.getString(R.string.skill_timer_machine_list_many, timers.size)
            }

            val items = timers.map { timer ->
                ctx.getString(
                    R.string.skill_timer_machine_list_item,
                    timer.name,
                    timer.remaining,
                )
            }

            val itemList = if (items.size == 1) {
                items[0]
            } else {
                items.dropLast(1).joinToString(", ") + ", and " + items.last()
            }

            return "$header $itemList"
        }
    }

    class Error(
        private val speechOutput: String,
    ) : TimerMachineOutput, HeadlineSpeechSkillOutput {
        override fun getSpeechOutput(ctx: SkillContext): String = speechOutput
    }
}
