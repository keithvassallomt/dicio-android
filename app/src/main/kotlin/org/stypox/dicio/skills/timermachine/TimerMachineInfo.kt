package org.stypox.dicio.skills.timermachine

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Timer
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import org.dicio.skill.context.SkillContext
import org.dicio.skill.skill.Skill
import org.dicio.skill.skill.SkillInfo
import org.stypox.dicio.R
import org.stypox.dicio.sentences.Sentences

object TimerMachineInfo : SkillInfo("timer_machine") {
    override fun name(context: Context) =
        context.getString(R.string.skill_name_timer_machine)

    override fun sentenceExample(context: Context) =
        context.getString(R.string.skill_sentence_example_timer_machine)

    @Composable
    override fun icon() =
        rememberVectorPainter(Icons.Default.Timer)

    override fun isAvailable(ctx: SkillContext): Boolean {
        return Sentences.TimerMachine[ctx.sentencesLanguage] != null
                && ctx.parserFormatter != null
    }

    override fun build(ctx: SkillContext): Skill<*> {
        return TimerMachineSkill(
            TimerMachineInfo,
            Sentences.TimerMachine[ctx.sentencesLanguage]!!,
        )
    }
}
