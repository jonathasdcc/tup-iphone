package com.noop.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.noop.R
import com.noop.analytics.Awards.Award
import com.noop.analytics.Awards.Counts
import com.noop.analytics.Awards.Family
import com.noop.analytics.Awards.Tier

// The words and colours of the awards.

/** Name, and what it asks. */
internal fun awardWords(a: Award): Pair<Int, Int> = when (a) {
    Award.REC1 -> R.string.tuup_aw_rec1 to R.string.tuup_aw_rec1_r
    Award.REC2 -> R.string.tuup_aw_rec2 to R.string.tuup_aw_rec2_r
    Award.REC3 -> R.string.tuup_aw_rec3 to R.string.tuup_aw_rec3_r
    Award.REC4 -> R.string.tuup_aw_rec4 to R.string.tuup_aw_rec4_r
    Award.REC5 -> R.string.tuup_aw_rec5 to R.string.tuup_aw_rec5_r
    Award.REC6 -> R.string.tuup_aw_rec6 to R.string.tuup_aw_rec6_r
    Award.REC7 -> R.string.tuup_aw_rec7 to R.string.tuup_aw_rec7_r
    Award.REC8 -> R.string.tuup_aw_rec8 to R.string.tuup_aw_rec8_r
    Award.SONO1 -> R.string.tuup_aw_sono1 to R.string.tuup_aw_sono1_r
    Award.SONO2 -> R.string.tuup_aw_sono2 to R.string.tuup_aw_sono2_r
    Award.SONO3 -> R.string.tuup_aw_sono3 to R.string.tuup_aw_sono3_r
    Award.SONO4 -> R.string.tuup_aw_sono4 to R.string.tuup_aw_sono4_r
    Award.SONO5 -> R.string.tuup_aw_sono5 to R.string.tuup_aw_sono5_r
    Award.SONO6 -> R.string.tuup_aw_sono6 to R.string.tuup_aw_sono6_r
    Award.SONO7 -> R.string.tuup_aw_sono7 to R.string.tuup_aw_sono7_r
    Award.SONO8 -> R.string.tuup_aw_sono8 to R.string.tuup_aw_sono8_r
    Award.COR1 -> R.string.tuup_aw_cor1 to R.string.tuup_aw_cor1_r
    Award.COR2 -> R.string.tuup_aw_cor2 to R.string.tuup_aw_cor2_r
    Award.COR3 -> R.string.tuup_aw_cor3 to R.string.tuup_aw_cor3_r
    Award.COR4 -> R.string.tuup_aw_cor4 to R.string.tuup_aw_cor4_r
    Award.COR5 -> R.string.tuup_aw_cor5 to R.string.tuup_aw_cor5_r
    Award.COR6 -> R.string.tuup_aw_cor6 to R.string.tuup_aw_cor6_r
    Award.COR7 -> R.string.tuup_aw_cor7 to R.string.tuup_aw_cor7_r
    Award.COR8 -> R.string.tuup_aw_cor8 to R.string.tuup_aw_cor8_r
    Award.PAS1 -> R.string.tuup_aw_pas1 to R.string.tuup_aw_pas1_r
    Award.PAS2 -> R.string.tuup_aw_pas2 to R.string.tuup_aw_pas2_r
    Award.PAS3 -> R.string.tuup_aw_pas3 to R.string.tuup_aw_pas3_r
    Award.PAS4 -> R.string.tuup_aw_pas4 to R.string.tuup_aw_pas4_r
    Award.PAS5 -> R.string.tuup_aw_pas5 to R.string.tuup_aw_pas5_r
    Award.PAS6 -> R.string.tuup_aw_pas6 to R.string.tuup_aw_pas6_r
    Award.PAS7 -> R.string.tuup_aw_pas7 to R.string.tuup_aw_pas7_r
    Award.PAS8 -> R.string.tuup_aw_pas8 to R.string.tuup_aw_pas8_r
    Award.ESF1 -> R.string.tuup_aw_esf1 to R.string.tuup_aw_esf1_r
    Award.ESF2 -> R.string.tuup_aw_esf2 to R.string.tuup_aw_esf2_r
    Award.ESF3 -> R.string.tuup_aw_esf3 to R.string.tuup_aw_esf3_r
    Award.ESF4 -> R.string.tuup_aw_esf4 to R.string.tuup_aw_esf4_r
    Award.ESF5 -> R.string.tuup_aw_esf5 to R.string.tuup_aw_esf5_r
    Award.ESF6 -> R.string.tuup_aw_esf6 to R.string.tuup_aw_esf6_r
    Award.ESF7 -> R.string.tuup_aw_esf7 to R.string.tuup_aw_esf7_r
    Award.ESF8 -> R.string.tuup_aw_esf8 to R.string.tuup_aw_esf8_r
    Award.TRE1 -> R.string.tuup_aw_tre1 to R.string.tuup_aw_tre1_r
    Award.TRE2 -> R.string.tuup_aw_tre2 to R.string.tuup_aw_tre2_r
    Award.TRE3 -> R.string.tuup_aw_tre3 to R.string.tuup_aw_tre3_r
    Award.TRE4 -> R.string.tuup_aw_tre4 to R.string.tuup_aw_tre4_r
    Award.TRE5 -> R.string.tuup_aw_tre5 to R.string.tuup_aw_tre5_r
    Award.TRE6 -> R.string.tuup_aw_tre6 to R.string.tuup_aw_tre6_r
    Award.TRE7 -> R.string.tuup_aw_tre7 to R.string.tuup_aw_tre7_r
    Award.TRE8 -> R.string.tuup_aw_tre8 to R.string.tuup_aw_tre8_r
    Award.HAB1 -> R.string.tuup_aw_hab1 to R.string.tuup_aw_hab1_r
    Award.HAB2 -> R.string.tuup_aw_hab2 to R.string.tuup_aw_hab2_r
    Award.HAB3 -> R.string.tuup_aw_hab3 to R.string.tuup_aw_hab3_r
    Award.HAB4 -> R.string.tuup_aw_hab4 to R.string.tuup_aw_hab4_r
    Award.HAB5 -> R.string.tuup_aw_hab5 to R.string.tuup_aw_hab5_r
    Award.HAB6 -> R.string.tuup_aw_hab6 to R.string.tuup_aw_hab6_r
    Award.HAB7 -> R.string.tuup_aw_hab7 to R.string.tuup_aw_hab7_r
    Award.HAB8 -> R.string.tuup_aw_hab8 to R.string.tuup_aw_hab8_r
    Award.CON1 -> R.string.tuup_aw_con1 to R.string.tuup_aw_con1_r
    Award.CON2 -> R.string.tuup_aw_con2 to R.string.tuup_aw_con2_r
    Award.CON3 -> R.string.tuup_aw_con3 to R.string.tuup_aw_con3_r
    Award.CON4 -> R.string.tuup_aw_con4 to R.string.tuup_aw_con4_r
    Award.CON5 -> R.string.tuup_aw_con5 to R.string.tuup_aw_con5_r
    Award.CON6 -> R.string.tuup_aw_con6 to R.string.tuup_aw_con6_r
    Award.CON7 -> R.string.tuup_aw_con7 to R.string.tuup_aw_con7_r
    Award.CON8 -> R.string.tuup_aw_con8 to R.string.tuup_aw_con8_r
    Award.CON9 -> R.string.tuup_aw_con9 to R.string.tuup_aw_con9_r
    Award.CON10 -> R.string.tuup_aw_con10 to R.string.tuup_aw_con10_r
    Award.CON11 -> R.string.tuup_aw_con11 to R.string.tuup_aw_con11_r
    Award.CON12 -> R.string.tuup_aw_con12 to R.string.tuup_aw_con12_r
    Award.SUR1 -> R.string.tuup_aw_sur1 to R.string.tuup_aw_sur1_r
    Award.SUR2 -> R.string.tuup_aw_sur2 to R.string.tuup_aw_sur2_r
    Award.SUR3 -> R.string.tuup_aw_sur3 to R.string.tuup_aw_sur3_r
    Award.SUR4 -> R.string.tuup_aw_sur4 to R.string.tuup_aw_sur4_r
    Award.SUR5 -> R.string.tuup_aw_sur5 to R.string.tuup_aw_sur5_r
    Award.SUR6 -> R.string.tuup_aw_sur6 to R.string.tuup_aw_sur6_r
    Award.SUR7 -> R.string.tuup_aw_sur7 to R.string.tuup_aw_sur7_r
    Award.SUR8 -> R.string.tuup_aw_sur8 to R.string.tuup_aw_sur8_r
}

/** The colours the badges are drawn in, a shade darker on white so the bars still show. */
internal val Family.color: Color
    get() = when (this) {
        Family.RECOVERY -> Palette.chargeColor
        Family.SLEEP -> if (Palette.isLight) Color(0xFF4F6FE0) else Color(0xFF7D9BFF)
        Family.HEART -> if (Palette.isLight) Color(0xFFD9405F) else Color(0xFFFF6B86)
        Family.STEPS -> if (Palette.isLight) Color(0xFF0E93A8) else Color(0xFF35D0E6)
        Family.EFFORT -> if (Palette.isLight) Color(0xFFD65A2A) else Color(0xFFFF8552)
        Family.TRAINING -> if (Palette.isLight) Color(0xFFB07A00) else Color(0xFFFFC24B)
        Family.HABITS -> if (Palette.isLight) Color(0xFF8E4FD6) else Color(0xFFC58CFF)
        Family.TIME -> if (Palette.isLight) Color(0xFF5B6472) else Color(0xFFDDE3EC)
        Family.SURPRISE -> if (Palette.isLight) Color(0xFFC63C97) else Color(0xFFFF7AD0)
    }

@get:StringRes
internal val Family.label: Int
    get() = when (this) {
        Family.RECOVERY -> R.string.tuup_aw_f_recovery
        Family.SLEEP -> R.string.tuup_aw_f_sleep
        Family.HEART -> R.string.tuup_aw_f_heart
        Family.STEPS -> R.string.tuup_aw_f_steps
        Family.EFFORT -> R.string.tuup_aw_f_effort
        Family.TRAINING -> R.string.tuup_aw_f_training
        Family.HABITS -> R.string.tuup_aw_f_habits
        Family.TIME -> R.string.tuup_aw_f_time
        Family.SURPRISE -> R.string.tuup_aw_f_surprise
    }

@get:StringRes
internal val Tier.label: Int
    get() = when (this) {
        Tier.BRONZE -> R.string.tuup_aw_t_bronze
        Tier.SILVER -> R.string.tuup_aw_t_silver
        Tier.GOLD -> R.string.tuup_aw_t_gold
        Tier.DIAMOND -> R.string.tuup_aw_t_diamond
    }

internal val Tier.color: Color
    get() = when (this) {
        Tier.BRONZE -> Color(0xFFC47C48)
        Tier.SILVER -> if (Palette.isLight) Color(0xFF8793A3) else Color(0xFFA9B4C2)
        Tier.GOLD -> Color(0xFFF0A81E)
        Tier.DIAMOND -> if (Palette.isLight) Color(0xFF4FA3DB) else Color(0xFFA9DCFF)
    }

/** "31 of 50 nights". */
internal fun awardProgress(i: AwardItem): String = uiString(
    when (i.award.counts) {
        Counts.NONE -> R.string.tuup_aw_n_none
        Counts.DAYS -> R.string.tuup_aw_n_days
        Counts.NIGHTS -> R.string.tuup_aw_n_nights
        Counts.MORNINGS -> R.string.tuup_aw_n_mornings
        Counts.IN_A_ROW -> R.string.tuup_aw_n_row
        Counts.MINUTES -> R.string.tuup_aw_n_minutes
        Counts.STEPS -> R.string.tuup_aw_n_steps
        Counts.KM -> R.string.tuup_aw_n_km
        Counts.WEEKS -> R.string.tuup_aw_n_weeks
        Counts.WORKOUTS -> R.string.tuup_aw_n_workouts
        Counts.KG -> R.string.tuup_aw_n_kg
        Counts.GROUPS -> R.string.tuup_aw_n_groups
    },
    grouped(i.value.toDouble()), grouped(i.award.target.toDouble()),
)

/** What is missing, or nothing when a figure would not say it. */
internal fun awardLeft(i: AwardItem): String = when {
    i.left == 0 -> ""
    i.left == 1 -> uiString(R.string.tuup_aw_left_one)
    else -> uiString(R.string.tuup_aw_left, grouped(i.left.toDouble()))
}
