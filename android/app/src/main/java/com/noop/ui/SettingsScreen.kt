package com.noop.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noop.BuildConfig
import com.noop.analytics.WristSteps
import com.noop.analytics.Baselines
import com.noop.analytics.DayCycleMode
import com.noop.analytics.HrZoneSet
import com.noop.analytics.HrZones
import com.noop.analytics.ProfileWeightSync
import com.noop.analytics.UserProfile
import com.noop.analytics.Zones
import com.noop.R
import com.noop.ble.LiveState
import com.noop.ble.PuffinExperiment
import com.noop.ble.SyncMode
import com.noop.ble.WhoopBleClient
// #174: the R22 card reads the flag COUNT off Whoop5Config.enableR22Sequence rather than restating it —
// the hardcoded "15" outlived the sequence growing to 16 and declared success a flag early.
import com.noop.protocol.Whoop5Config
import com.noop.protocol.EcgRawDataGateReport
import com.noop.ble.WhoopModel
import com.noop.data.DataBackup
import com.noop.ingest.RawSensorExport
import com.noop.ingest.WhoopCsvExporter
import com.noop.testcentre.TestCentre
import com.noop.analytics.ShadowPass
import androidx.compose.material.icons.filled.ContentCopy
import com.noop.testcentre.TestDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.noop.analytics.ClockFormatPreference

// MARK: - Settings (ported from Strand/Screens/SettingsView.swift)
//
// Profile (the numbers that power HR zones / calories / recovery baselines), a
// Backup & restore section wiring DataBackup export/import through the Storage
// Access Framework, and an About section with version + attribution + a Support
// link. Re-skinned to the locked NOOP component system: every surface is a
// NoopCard, every status uses StatePill, the two-column form feel is preserved.
//
// macOS parity notes:
//  - macOS persisted the profile in a ProfileStore (ObservableObject on disk). The
//    Android equivalent is SharedPreferences; this screen owns the only profile
//    store in the app, so HealthScreen's age-agnostic HR-max default can later read
//    from it. Values persist immediately on every change.
//  - macOS used native +/- Steppers; Compose has no Stepper, so each numeric field
//    is a tabular value flanked by round −/+ buttons (same intent, same ranges).
//  - The strap "Re-scan / Disconnect" controls map to the ViewModel's connect() /
//    disconnect() pass-throughs.
//  - Backup export/import run through SAF (CreateDocument / OpenDocument); the macOS
//    alert is mirrored by a Toast. DataBackup.exportTo already checkpoints the WAL,
//    so no separate repo checkpoint call is needed.

// MARK: - Profile store (SharedPreferences-backed; the macOS ProfileStore equivalent)

/**
 * The user's body profile — age / sex / weight / height plus an optional manual
 * HR-max override. Persisted to SharedPreferences so the values survive restarts
 * and other screens (HealthScreen, Coach zones) can read the same source of truth.
 *
 * Mirrors the macOS `ProfileStore` fields and ranges exactly. `hrMaxOverride == 0`
 * means "auto" — fall back to the Tanaka estimate from [age].
 */
class ProfileStore(private val prefs: SharedPreferences) {

    /**
     * Current age in whole years (#146), DERIVED from [dateOfBirthMillis] so it advances on its own
     * instead of going stale until the user bumps a number. Read-only; change age via [setAge] (the
     * +/- stepper) or [dateOfBirthMillis] directly. Every existing reader (Fitness Age / Vitality /
     * Tanaka) keeps reading `profile.age` unchanged.
     */
    val age: Int
        get() = yearsFromDob(dateOfBirthMillis).coerceIn(AGE_MIN, AGE_MAX)

    /**
     * Date of birth as epoch millis — the canonical source of truth for [age] (#146). The getter
     * lazily migrates a pre-#146 stored age (or a restored legacy `age`, see [applyBackup]) into an
     * anchored DOB the first time it's read, then persists it so the derivation is stable. The setter
     * mirrors the derived Int age under the legacy [KEY_AGE] so the `.noopbak` backup whitelist keeps
     * exporting an age with no change to the cross-platform contract.
     */
    var dateOfBirthMillis: Long
        get() {
            if (prefs.contains(KEY_DOB)) return prefs.getLong(KEY_DOB, 0L)
            val legacyAge = (if (prefs.contains(KEY_AGE)) prefs.getInt(KEY_AGE, 30) else 30)
                .coerceIn(AGE_MIN, AGE_MAX)
            val dob = dobForAge(legacyAge)
            prefs.edit().putLong(KEY_DOB, dob).putInt(KEY_AGE, legacyAge).apply()
            return dob
        }
        set(v) = prefs.edit()
            .putLong(KEY_DOB, v)
            .putInt(KEY_AGE, yearsFromDob(v).coerceIn(AGE_MIN, AGE_MAX))
            .apply()

    /** Set age by anchoring a date of birth `years` before today (the +/- stepper and backup restore
     *  both go through here, so age always flows from a DOB). Clamped to [AGE_MIN]..[AGE_MAX]. */
    fun setAge(years: Int) { dateOfBirthMillis = dobForAge(years.coerceIn(AGE_MIN, AGE_MAX)) }

    /** "male" | "female" | "nonbinary" — matches the macOS tag values. */
    var sex: String
        get() = prefs.getString(KEY_SEX, "male") ?: "male"
        set(v) = prefs.edit().putString(KEY_SEX, v).apply()

    var weightKg: Double
        get() = prefs.getFloat(KEY_WEIGHT, 75f).toDouble().coerceIn(WEIGHT_MIN, WEIGHT_MAX)
        set(v) = prefs.edit().putFloat(KEY_WEIGHT, v.coerceIn(WEIGHT_MIN, WEIGHT_MAX).toFloat()).apply()

    /**
     * Opt-in "Use weight from Health Connect", OFF by default. When ON, every Health Connect import
     * copies the newest Health Connect weight into [weightKg] ([HealthConnectWeightSync]) and Settings
     * locks the weight stepper. Android only: Apple platforms have no Health Connect. Deliberately NOT
     * in the `.noopbak` whitelist, like the other install-specific toggles: a restored device needs its
     * own Health Connect grant before this means anything, and there is no Swift twin to keep equal.
     */
    var useHealthConnectWeight: Boolean
        get() = prefs.getBoolean(KEY_USE_HC_WEIGHT, false)
        set(v) = prefs.edit().putBoolean(KEY_USE_HC_WEIGHT, v).apply()

    /**
     * ISO day of the Health Connect reading last copied into [weightKg]; null before the first sync.
     * Provenance for the Settings caption only, never a value input. Not backed up, as above.
     */
    var healthConnectWeightDay: String?
        get() = prefs.getString(KEY_HC_WEIGHT_DAY, null)
        set(v) = prefs.edit().apply {
            if (v == null) remove(KEY_HC_WEIGHT_DAY) else putString(KEY_HC_WEIGHT_DAY, v)
        }.apply()

    var heightCm: Double
        get() = prefs.getFloat(KEY_HEIGHT, 178f).toDouble().coerceIn(HEIGHT_MIN, HEIGHT_MAX)
        set(v) = prefs.edit().putFloat(KEY_HEIGHT, v.coerceIn(HEIGHT_MIN, HEIGHT_MAX).toFloat()).apply()

    /**
     * Waist circumference in cm; 0 = unset (the Fitness Age VO₂max estimate is hidden until a waist
     * is entered). Optional — it only unlocks the VO₂max read-out and never moves the headline Fitness
     * Age (the engine's body term cancels). No coercion floor (0 has to remain a sentinel for "unset");
     * the upper bound is clamped so a fat-fingered entry can't run away.
     */
    var waistCm: Double
        get() = prefs.getFloat(KEY_WAIST, 0f).toDouble().coerceIn(0.0, WAIST_MAX)
        set(v) = prefs.edit().putFloat(KEY_WAIST, v.coerceIn(0.0, WAIST_MAX).toFloat()).apply()

    /** Manual max-heart-rate override in bpm; 0 = automatic (Tanaka). */
    var hrMaxOverride: Int
        get() = prefs.getInt(KEY_HRMAX, 0).coerceIn(0, 230)
        set(v) = prefs.edit().putInt(KEY_HRMAX, v.coerceIn(0, 230)).apply()

    /**
     * Step-calibration divisor (#139/#132): counter ticks per real step for the @57 motion
     * counter. 1.0 = raw pass-through (default — no behavior change). Clamped 0.5–30.0
     * (WHOOP 5/MG motion-counter overcount can reach ~24×, so the ceiling has to be high).
     */
    var stepTicksPerStep: Double
        get() = prefs.getFloat(KEY_STEP_SCALE, 1f).toDouble().coerceIn(STEP_SCALE_MIN, STEP_SCALE_MAX)
        set(v) = prefs.edit()
            .putFloat(KEY_STEP_SCALE, v.coerceIn(STEP_SCALE_MIN, STEP_SCALE_MAX).toFloat())
            .apply()

    /**
     * The analytics [UserProfile] for this store — the ONE place the mapping lives.
     *
     * Every field matters somewhere and a missing one fails silently rather than loudly. Dropping
     * [waistCm] does not blank VO₂max, it swaps the estimator: `FitnessAgeEngine.compute` returns a
     * waist-based Nes value only when a waist is supplied, and `fitnessAgeRows` otherwise falls back to
     * the Uth HR-ratio formula and writes THAT under the same "vo2max_est" key. Two passes built two
     * profiles, one of them lost the waist, and the card alternated between the two estimators with no
     * visible cause — a fit user with a low resting HR saw it swing by ~14 (#1493). Build the profile
     * here so a caller cannot omit a field by writing one out longhand.
     */
    fun toUserProfile(): UserProfile = UserProfile(
        weightKg = weightKg,
        heightCm = heightCm,
        age = age.toDouble(),
        sex = sex,
        stepTicksPerStep = stepTicksPerStep,
        waistCm = waistCm,
    )

    // ── Steps ESTIMATE calibration (WHOOP 4.0; StepsEstimateEngine) ─────────────────────────────
    // Mirror of the macOS ProfileStore fields: the engine writes the auto-fit each analytics pass and
    // the Settings/Steps screen reads them. [stepsManualCoefficient] is the ONLY user-settable field
    // (0 = auto-fit / null to the engine; > 0 = manual override fed into calibrate()); the other three
    // are fitted outputs surfaced read-only.
    /** Fitted (or manually-set) steps-per-unit-of-motion coefficient last persisted by the engine. */
    var stepsCalibrationCoefficient: Double
        get() = prefs.getFloat(KEY_STEPS_COEFF, 0f).toDouble().takeIf { it in WristSteps.MANUAL_SCALE } ?: 0.0
        set(v) = prefs.edit().putFloat(KEY_STEPS_COEFF, v.toFloat()).apply()

    /** How many calibration days fed the last auto-fit (0 when purely manual / not yet fit). */
    var stepsCalibrationSampleDays: Int
        get() = prefs.getInt(KEY_STEPS_SAMPLE_DAYS, 0)
        set(v) = prefs.edit().putInt(KEY_STEPS_SAMPLE_DAYS, v).apply()

    /** 0–1 trust in the last fit (1.0 for a manual coefficient). */
    var stepsCalibrationConfidence: Double
        get() = prefs.getFloat(KEY_STEPS_CONFIDENCE, 0f).toDouble()
        set(v) = prefs.edit().putFloat(KEY_STEPS_CONFIDENCE, v.toFloat()).apply()

    /** True when the persisted coefficient came from the user's manual override, not an auto-fit. */
    var stepsCalibrationManual: Boolean
        get() = prefs.getBoolean(KEY_STEPS_MANUAL_FLAG, false)
        set(v) = prefs.edit().putBoolean(KEY_STEPS_MANUAL_FLAG, v).apply()

    /** User-set manual coefficient. 0 = auto-fit (null to the engine); > 0 = manual override. */
    var stepsManualCoefficient: Double
        get() = prefs.getFloat(KEY_STEPS_MANUAL_COEFF, 0f).toDouble().takeIf { it in WristSteps.MANUAL_SCALE } ?: 0.0
        set(v) = prefs.edit().putFloat(KEY_STEPS_MANUAL_COEFF, v.coerceAtLeast(0.0).toFloat()).apply()

    /** The factor in force on the strap's own step count: hand-set, else fitted, else 1. */
    val stepsScale: Double
        get() = stepsManualCoefficient.takeIf { it > 0 } ?: stepsCalibrationCoefficient.takeIf { it > 0 } ?: 1.0

    /** The manual override to feed into `StepsEstimateEngine.calibrate(points, manualOverride)`:
     *  null when 0 (auto-fit), the positive value otherwise. */
    val stepsManualOverride: Double? get() = stepsManualCoefficient.takeIf { it > 0 }

    /**
     * #1816: true when the strap has banked ANY motion (gravity samples → `dayMotionIntensity > 0`)
     * in the calibration scan window. Written by the analytics engine on every pass so it tracks a
     * fresh strap's first sync without a separate query. The Today tile reads this to decide whether
     * "Need N more days where your phone also counted steps" is the honest caption or a lie: a step
     * estimate is `motion * coefficient`, so with the motion half missing neither the estimate nor the
     * fit moves however many phone-counted days the user collects. The caption that names only the
     * phone half is actively misleading. Twin of the Swift `ProfileStore.stepsHasBankedMotion`.
     */
    var stepsHasBankedMotion: Boolean
        get() = prefs.getBoolean(KEY_STEPS_HAS_MOTION, false)
        set(v) = prefs.edit().putBoolean(KEY_STEPS_HAS_MOTION, v).apply()

    /** The auto (Tanaka) HR-max for the current age. */
    val hrMaxAuto: Int get() = Zones.hrMaxTanaka(age)

    /** Effective HR-max: the manual override if set, else the Tanaka estimate. */
    val hrMax: Int get() = if (hrMaxOverride > 0) hrMaxOverride else hrMaxAuto

    /**
     * Five personalized inclusive zone starts in BPM, or null for the conventional %HRmax zones.
     * Persisted under [KEY_HR_ZONE_THRESHOLDS]; a stored value failing the shared invariant is treated
     * as absent. Mirrors macOS `Profile.hrZoneThresholds`.
     */
    var hrZoneThresholds: List<Int>?
        get() {
            val values = prefs.getString(KEY_HR_ZONE_THRESHOLDS, null)
                ?.split(",")?.mapNotNull(String::toIntOrNull) ?: return null
            return values.takeIf { validZoneThresholds(it) }
        }
        set(values) {
            if (values == null || !validZoneThresholds(values)) {
                prefs.edit().remove(KEY_HR_ZONE_THRESHOLDS).apply()
            } else {
                prefs.edit().putString(KEY_HR_ZONE_THRESHOLDS, values.joinToString(",")).apply()
            }
        }

    /** The single display-zone model used by live HR, workout splits, and haptic coaching. */
    val hrZoneSet: HrZoneSet
        get() = HrZones.zones(maxHR = hrMax.toDouble(), customLowerBounds = hrZoneThresholds?.map(Int::toDouble))

    val hasCustomHrZones: Boolean get() = hrZoneThresholds != null

    /** Enable by seeding the editor with conventional boundaries; disabling restores the defaults. */
    fun setCustomHrZonesEnabled(enabled: Boolean) {
        hrZoneThresholds = if (enabled) HrZones.defaultLowerBounds(hrMax.toDouble()) else null
    }

    /** Move one boundary while preserving strict ordering, with neighbour-aware clamps. */
    fun stepHrZoneThreshold(index: Int, up: Boolean) {
        val current = hrZoneThresholds?.toMutableList() ?: return
        if (index !in current.indices) return
        val floor = if (index == 0) HrZones.customBPMRange.first else current[index - 1] + 1
        val ceiling = if (index == current.lastIndex) HrZones.customBPMRange.last else current[index + 1] - 1
        if (floor > ceiling) return   // no room between neighbours -> no-op (coerceIn throws on empty range)
        current[index] = (current[index] + if (up) 1 else -1).coerceIn(floor, ceiling)
        hrZoneThresholds = current
    }

    // ── Backup settings snapshot/apply (#1000) ──────────────────────────────────────────────────
    // The profile half of a `.noopbak`'s `settings.json`. Canonical key strings mirror
    // `BackupSettingsCodec.WHITELIST` (and the Apple `BackupSettings.whitelist`) exactly — note
    // canonical `profile.hrMax` maps onto this store's `hr_max_override` pref. Lives on ProfileStore
    // because only it knows its private pref keys; `contains` checks keep never-set fields OUT of the
    // snapshot so restoring on another device doesn't stamp defaults over that device's real values.

    /** The user-SET profile fields, keyed canonically, for the backup exporter. */
    fun backupSnapshot(): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        // #146: age is now derived from a DOB; export the current derived Int under the legacy
        // `profile.age` key (the whitelist carries an Int, not a Date). A never-touched profile
        // (neither key set) still stays out of the snapshot.
        if (prefs.contains(KEY_DOB) || prefs.contains(KEY_AGE)) out["profile.age"] = age
        if (prefs.contains(KEY_SEX)) out["profile.sex"] = sex
        if (prefs.contains(KEY_WEIGHT)) out["profile.weightKg"] = weightKg
        if (prefs.contains(KEY_HEIGHT)) out["profile.heightCm"] = heightCm
        if (prefs.contains(KEY_WAIST)) out["profile.waistCm"] = waistCm
        if (prefs.contains(KEY_HRMAX)) out["profile.hrMax"] = hrMaxOverride
        if (prefs.contains(KEY_HR_ZONE_THRESHOLDS)) {
            hrZoneThresholds?.let { out["profile.hrZoneThresholds"] = it.joinToString(",") }
        }
        return out
    }

    /**
     * Apply a restored backup's profile fields (canonical keys, already whitelist-filtered by
     * `BackupSettingsCodec.decode`). Missing keys leave the current values alone; every write goes
     * through the property setters, so the usual range clamps apply.
     */
    fun applyBackup(values: Map<String, Any>) {
        // #146: a restore carries only an Int age. Route it through setAge so the restored age
        // re-anchors this device's DOB (clearing any stale local DOB) and then advances on its own —
        // the deterministic twin of the Apple side clearing `profile.dateOfBirth` on apply.
        (values["profile.age"] as? Number)?.let { setAge(it.toInt()) }
        (values["profile.sex"] as? String)?.let { sex = it }
        (values["profile.weightKg"] as? Number)?.let { weightKg = it.toDouble() }
        (values["profile.heightCm"] as? Number)?.let { heightCm = it.toDouble() }
        (values["profile.waistCm"] as? Number)?.let { waistCm = it.toDouble() }
        (values["profile.hrMax"] as? Number)?.let { hrMaxOverride = it.toInt() }
        (values["profile.hrZoneThresholds"] as? String)?.let {
            hrZoneThresholds = it.split(",").mapNotNull(String::toIntOrNull)
        }
    }

    companion object {
        internal const val PREFS = "noop_profile"
        /** Date of birth as epoch millis — the #146 source of truth for [age]. */
        private const val KEY_DOB = "date_of_birth"
        /** Pre-#146 age key, now kept mirrored from the DOB so the `.noopbak` whitelist (Int age)
         *  keeps round-tripping unchanged. */
        private const val KEY_AGE = "age"
        private const val KEY_SEX = "sex"
        private const val KEY_WEIGHT = "weight_kg"
        private const val KEY_USE_HC_WEIGHT = "use_health_connect_weight"
        private const val KEY_HC_WEIGHT_DAY = "health_connect_weight_day"
        /** Keys a background Health Connect import may rewrite while Settings is open. */
        internal val HEALTH_CONNECT_WEIGHT_KEYS = setOf(KEY_WEIGHT, KEY_USE_HC_WEIGHT, KEY_HC_WEIGHT_DAY)
        private const val KEY_HEIGHT = "height_cm"
        private const val KEY_WAIST = "waist_cm"
        private const val KEY_HRMAX = "hr_max_override"
        private const val KEY_HR_ZONE_THRESHOLDS = "hr_zone_thresholds"

        /** The shared five-boundary invariant (parity with `HRZones.validCustomLowerBounds`). */
        fun validZoneThresholds(values: List<Int>): Boolean =
            values.size == 5 &&
                values.all { it in HrZones.customBPMRange } &&
                values.zipWithNext().all { (a, b) -> a < b }
        private const val KEY_STEP_SCALE = "step_ticks_per_step"
        private const val KEY_STEPS_COEFF = "steps_calibration_coefficient"
        private const val KEY_STEPS_SAMPLE_DAYS = "steps_calibration_sample_days"
        private const val KEY_STEPS_CONFIDENCE = "steps_calibration_confidence"
        private const val KEY_STEPS_MANUAL_FLAG = "steps_calibration_manual"
        private const val KEY_STEPS_MANUAL_COEFF = "steps_manual_coefficient"
        private const val KEY_STEPS_HAS_MOTION = "steps_has_banked_motion"

        private const val AGE_MIN = 13
        private const val AGE_MAX = 100
        private const val WEIGHT_MIN = 30.0
        private const val WEIGHT_MAX = 250.0
        private const val HEIGHT_MIN = 120.0
        private const val HEIGHT_MAX = 230.0
        private const val WAIST_MAX = 200.0
        private const val STEP_SCALE_MIN = 0.5
        private const val STEP_SCALE_MAX = 30.0

        /**
         * Variable step for the calibration stepper so high values stay reachable: fine near the
         * 1.0 default (where most people land), coarse up at the 20s+ a 5/MG needs. A flat 0.1 step
         * from 0.5 to 30 would be ~295 taps — unusable. Mirrors macOS `ProfileStore.stepScaleIncrement`.
         *  - `< 2.0` → 0.1   (precision around the default)
         *  - `2.0–5.0` → 0.5
         *  - `>= 5.0` → 1.0   (ballpark the ~24× overcount in ~19 taps)
         */
        fun stepScaleIncrement(value: Double): Double = when {
            value < 2.0 -> 0.1
            value < 5.0 -> 0.5
            else -> 1.0
        }

        // ── #146 age <-> date-of-birth ──────────────────────────────────────────────────────────
        /** Whole years between the DOB and today (floor — a birthday not yet reached doesn't count).
         *  Uses the device's default zone so the rollover matches the user's local calendar. Mirrors
         *  the Apple `ProfileStore.years(from:to:)`. */
        fun yearsFromDob(dobMillis: Long): Int {
            val zone = java.time.ZoneId.systemDefault()
            val dob = java.time.Instant.ofEpochMilli(dobMillis).atZone(zone).toLocalDate()
            return java.time.temporal.ChronoUnit.YEARS.between(dob, java.time.LocalDate.now(zone)).toInt()
        }

        /** A date of birth `age` whole years before today (anchored to today's month/day, so the
         *  derived age is exactly `age`). Mirrors the Apple `ProfileStore.dateOfBirth(forAge:)`. */
        fun dobForAge(age: Int): Long {
            val zone = java.time.ZoneId.systemDefault()
            return java.time.LocalDate.now(zone).minusYears(age.toLong())
                .atStartOfDay(zone).toInstant().toEpochMilli()
        }

        /**
         * One increment/decrement of the calibration divisor, snapped to the increment grid and
         * clamped to [STEP_SCALE_MIN]..[STEP_SCALE_MAX]. Decrement uses the increment for the
         * *target* band so the up/down sequence is symmetric at band boundaries (e.g. 5.0 −1 → 4.0,
         * 4.0 +0.5 → 4.5). Mirrors macOS `ProfileStore.steppedStepScale`.
         */
        fun steppedStepScale(value: Double, up: Boolean): Double {
            val delta = if (up) stepScaleIncrement(value) else stepScaleIncrement(value - 0.0001)
            val next = Math.round((value + if (up) delta else -delta) / delta) * delta
            return next.coerceIn(STEP_SCALE_MIN, STEP_SCALE_MAX)
        }

        fun from(context: Context): ProfileStore =
            ProfileStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}

/** What only a WHOOP 5.0 has. Kept as it came, for the day there is one; on a 4.0 nothing here does anything. */
@Composable
internal fun Whoop5Page(vm: AppViewModel, live: LiveState) {
    val context = LocalContext.current
    val advertisingNameProbe by vm.advertisingNameProbe.collectAsStateWithLifecycle()
    var rev by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        val prefs = context.getSharedPreferences(PuffinExperiment.PREFS, Context.MODE_PRIVATE)
        val watch = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key in PuffinExperiment.FIVE_MG_GATED_KEYS) rev++ }
        prefs.registerOnSharedPreferenceChangeListener(watch)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(watch) }
    }
    val puffinExperiment = remember { PuffinExperiment.from(context) }
    var puffinExperiments by remember(rev) { mutableStateOf(puffinExperiment.isEnabled) }
    var deepData by remember(rev) { mutableStateOf(puffinExperiment.isDeepDataEnabled) }
    var confirmingDeepDataDisable by remember { mutableStateOf(false) }
    val r22DisableReport by vm.ble.r22DisableReport.collectAsState()
    val r22FlagCount = Whoop5Config.enableR22Sequence.size
    var broadcastHr by remember(rev) { mutableStateOf(puffinExperiment.broadcastHr) }
    var explicitBond by remember(rev) { mutableStateOf(puffinExperiment.explicitBond) }
    var unbondedOffload by remember(rev) { mutableStateOf(puffinExperiment.unbondedOffload) }
    var helloDespiteRefusal by remember(rev) { mutableStateOf(puffinExperiment.helloDespiteBondRefusal) }
    var ecgRawData by remember(rev) { mutableStateOf(puffinExperiment.ecgRawData) }
    val ecgGateReport by vm.ble.ecgRawDataGate.collectAsStateWithLifecycle()
    val ecgVariantIsMG = vm.ble.whoop5VariantFlow.collectAsStateWithLifecycle().value.isMG

                val fiveMgRenameUnlocked = TestCentre.from(context).active(TestDomain.CONNECTION)
                if (live.connected && live.whoop5Detected) {
                    var nameDraft5 by remember(live.advertisingName) { mutableStateOf(live.advertisingName ?: "") }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(uiString(R.string.l10n_settings_screen_strap_name_350de547), style = NoopType.subhead, color = Palette.textPrimary)
                        DetailText(uiString(
                                if (fiveMgRenameUnlocked) R.string.l10n_settings_screen_experimental_on_a_whoop_5_0_711d5341
                                else R.string.l10n_settings_screen_renaming_is_not_supported_on_a_02f7af2c,
                            ))
                        if (fiveMgRenameUnlocked) {
                            OutlinedTextField(
                                value = nameDraft5,
                                onValueChange = { nameDraft5 = it.take(24) },
                                singleLine = true,
                                placeholder = { Text(uiString(R.string.l10n_settings_screen_whoop_a3650379), style = NoopType.body, color = Palette.textTertiary) },
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Palette.textPrimary,
                                    unfocusedTextColor = Palette.textPrimary,
                                    focusedBorderColor = Palette.accent,
                                    unfocusedBorderColor = Palette.hairline,
                                    cursorColor = Palette.accent,
                                    focusedContainerColor = Palette.surfaceInset,
                                    unfocusedContainerColor = Palette.surfaceInset,
                                ),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                NoopButton(
                                    text = uiString(R.string.l10n_settings_screen_rename_d3f4cb89),
                                    leadingIcon = Icons.Filled.Edit,
                                    kind = NoopButtonKind.Primary,
                                    enabled = live.bonded && nameDraft5.isNotBlank(),
                                    onClick = { vm.ble.renameStrap(nameDraft5) },
                                )
                                // Read-only: GET_ADVERTISING_NAME(141), nothing is written. This is how you
                                // check whether the write above did anything at all.
                                NoopButton(
                                    text = uiString(R.string.l10n_settings_screen_check_current_name_read_only_acb2f01a),
                                    leadingIcon = Icons.Filled.Search,
                                    kind = NoopButtonKind.Secondary,
                                    enabled = live.bonded,
                                    onClick = { vm.ble.probeAdvertisingName() },
                                )
                            }
                            (live.renameStatus ?: advertisingNameProbe)?.let {
                                Text(it, style = NoopType.footnote, color = Palette.textSecondary)
                            }
                        }
                    }
                }

        SettingsCard(
            icon = Icons.Filled.Science,
            title = uiString(R.string.l10n_settings_screen_experimental_whoop_5_mg_41ef7041),
            blurb = "Normal WHOOP 5/MG recording and history sync are supported. These remaining controls are developer experiments for unmapped protocol features; they are not required for everyday use.",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_try_whoop_5_mg_protocol_probes_1d584653),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = puffinExperiments,
                        onCheckedChange = {
                            puffinExperiments = it
                            puffinExperiment.isEnabled = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = uiString(R.string.l10n_settings_screen_try_whoop_5_mg_protocol_probes_1d584653)
                        },
                    )
                }
                DetailText(uiString(R.string.l10n_settings_screen_on_a_5_mg_connection_noop_4557c8f8), style = NoopType.caption)

                // --- Broadcast heart rate (turn the strap into a standard BLE HR sensor). (#181) ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_broadcast_strap_hr_garmin_ant_a39d0654),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = broadcastHr,
                        onCheckedChange = {
                            broadcastHr = it
                            puffinExperiment.broadcastHr = it
                            vm.ble.setBroadcastHr(it)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = uiString(R.string.l10n_settings_screen_broadcast_heart_rate_d1af1c79)
                        },
                    )
                }
                DetailText(uiString(R.string.l10n_settings_screen_makes_your_whoop_5_0_mg_b26b94c7), style = NoopType.caption)

                // --- Ask Android to pair — the explicit createBond() experiment. (#1635) ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_ask_android_to_pair_experimental_250a81e9),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = explicitBond,
                        onCheckedChange = {
                            explicitBond = it
                            puffinExperiment.explicitBond = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = uiString(R.string.l10n_settings_screen_ask_android_to_pair_323fccbe)
                        },
                    )
                }

                // --- Try the historical offload on a link that never bonded. (#1635) ---
                // The offload is gated on the CLIENT_HELLO ack, which a strap answering SMP "Pairing Not
                // Supported" can never give — so the gate is ours, not the strap's, and the assumption it
                // rests on has never been measured. This asks, read-only first.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_try_history_sync_without_pairing_experimental_54c31ea2),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = unbondedOffload,
                        onCheckedChange = {
                            unbondedOffload = it
                            puffinExperiment.unbondedOffload = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription =
                                uiString(R.string.l10n_settings_screen_try_history_sync_without_pairing_33ae8594)
                        },
                    )
                }

                // --- Send the hello even when the suppression latch is set. (#1635) ---
                // An HCI capture shows the strap answers createBond with SMP "Pairing Not Supported", so
                // the bond the hello waits behind can never arrive — and with the hello suppressed the app
                // attempts neither handshake. This asks the only question left.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_send_hello_despite_bond_refusal_experimental_2f8de795),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = helloDespiteRefusal,
                        onCheckedChange = {
                            helloDespiteRefusal = it
                            puffinExperiment.helloDespiteBondRefusal = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = uiString(R.string.l10n_settings_screen_send_hello_despite_bond_refusal_65c9d9fd)
                        },
                    )
                }
                DetailText(uiString(R.string.l10n_settings_screen_noop_has_always_hoped_that_writing_19967036), style = NoopType.caption)

                // --- ECG raw-data gate — an opt-in device-config WRITE with a mandatory read-back. (#891) ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_ecg_raw_data_gate_whoop_mg_only),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = ecgRawData,
                        onCheckedChange = {
                            ecgRawData = it
                            puffinExperiment.ecgRawData = it
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription =
                                uiString(R.string.l10n_settings_screen_ecg_raw_data_gate_whoop_mg_only)
                        },
                    )
                }
                DetailText(uiString(R.string.l10n_settings_screen_ecg_gate_blurb), style = NoopType.caption)
                if (ecgRawData) {
                    Text(
                        uiString(R.string.l10n_settings_screen_ecg_gate_persistent_warning),
                        style = NoopType.caption,
                        color = Palette.statusWarning,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NoopButton(
                            text = uiString(R.string.l10n_settings_screen_ecg_gate_turn_on),
                            kind = NoopButtonKind.Primary,
                            enabled = live.bonded && ecgVariantIsMG,
                            onClick = { vm.ble.setEcgRawDataGate(true) },
                        )
                        NoopButton(
                            text = uiString(R.string.l10n_settings_screen_ecg_gate_turn_off),
                            kind = NoopButtonKind.Secondary,
                            enabled = live.bonded && ecgVariantIsMG,
                            onClick = { vm.ble.setEcgRawDataGate(false) },
                        )
                    }
                    ecgGateReport?.let { report ->
                        Text(
                            report.summary,
                            style = NoopType.caption,
                            color = if (report.verdict == EcgRawDataGateReport.Verdict.CONFIRMED) {
                                Palette.statusPositive
                            } else {
                                Palette.textSecondary
                            },
                        )
                    }
                }

                // --- R22 deep-data unlock — the one probe that writes to the strap. (#174) ---
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        uiString(R.string.l10n_settings_screen_unlock_whoop_5_mg_deep_data_2f2bd226),
                        style = NoopType.subhead,
                        color = Palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = deepData,
                        onCheckedChange = {
                            deepData = it
                            puffinExperiment.isDeepDataEnabled = it
                            // #174: turning the switch OFF used to write nothing — it only hid the enable
                            // button, so the strap kept every flag the sequence set while the UI implied it
                            // had been undone. Now it offers the real undo. Turning it ON still writes
                            // nothing until the button is tapped.
                            if (!it) confirmingDeepDataDisable = true
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Palette.surfaceBase,
                            checkedTrackColor = Palette.accent,
                            uncheckedThumbColor = Palette.textSecondary,
                            uncheckedTrackColor = Palette.surfaceInset,
                            uncheckedBorderColor = Palette.hairline,
                        ),
                        modifier = Modifier.semantics {
                            contentDescription = uiString(R.string.l10n_settings_screen_unlock_whoop_5_mg_deep_data_70036ca8)
                        },
                    )
                }
                DetailText(uiString(R.string.l10n_settings_screen_whoop_5_mg_straps_hand_a_b8b239e6), style = NoopType.caption)
                if (deepData) {
                    NoopButton(
                        text = uiString(R.string.l10n_settings_screen_send_enable_sequence_to_strap_04ff8a22),
                        leadingIcon = Icons.Filled.Bolt,
                        kind = NoopButtonKind.Primary,
                        enabled = live.encryptedBond && live.worn,
                        onClick = { vm.ble.enableWhoop5DeepData() },
                    )
                    Text(
                        if (!live.encryptedBond) "Needs the full encrypted bond: close the official WHOOP app and pair the strap to Tup first (a live-HR-only link can't carry the unlock)."
                        else if (!live.worn) "Put the strap on first. The deep stream is on-wrist only."
                        else "Wear the strap, tap once, then let it sync and share your strap log.",
                        style = NoopType.caption,
                        color = Palette.textTertiary,
                    )
                    // #174: the undo. Offered whenever the flags may be set — which is any time the
                    // opt-in has been on, not only right after a send, because the flags persist across
                    // launches and the app has no record of what a previous install wrote. Wear is NOT
                    // required: the on-wrist gate exists because the R22 STREAM is on-wrist only.
                    NoopButton(
                        text = uiString(R.string.l10n_settings_screen_turn_deep_data_back_off_r22disable),
                        leadingIcon = Icons.Filled.Cancel,
                        kind = NoopButtonKind.Secondary,
                        enabled = live.encryptedBond && r22DisableReport != WhoopBleClient.WAITING_DEVICE_CONFIG_PROBE,
                        onClick = { vm.ble.disableWhoop5DeepData() },
                    )
                    Text(
                        if (!live.encryptedBond) uiString(R.string.l10n_settings_screen_r22disable_needs_bond)
                        else uiString(R.string.l10n_settings_screen_r22disable_reason),
                        style = NoopType.caption,
                        color = Palette.textTertiary,
                    )
                    // Live R22 telemetry (#174): proof of what the strap is doing right now. The threshold
                    // and the number are both driven off the sequence itself — they were hardcoded to 15
                    // while the sequence carried 16, so the card declared success one flag early.
                    if (live.r22FlagsAccepted > 0) {
                        Text(
                            if (live.r22FlagsAccepted >= r22FlagCount) {
                                uiString(R.string.l10n_settings_screen_r22_accepted_all, r22FlagCount)
                            } else {
                                uiString(R.string.l10n_settings_screen_r22_accepted_partial, live.r22FlagsAccepted, r22FlagCount)
                            },
                            style = NoopType.caption,
                            color = if (live.r22FlagsAccepted >= r22FlagCount) Palette.statusPositive else Palette.textSecondary,
                        )
                    }
                    if (live.deepPacketsThisSession > 0) {
                        Text(
                            uiString(R.string.l10n_settings_screen_live_deeppacketsthissession_type_0x2f_historical_offload_8fef3d84, live.deepPacketsThisSession),
                            style = NoopType.caption,
                            color = Palette.textSecondary,
                        )
                    } else if (live.r22FlagsAccepted >= r22FlagCount) {
                        DetailText(uiString(R.string.l10n_settings_screen_flags_accepted_but_the_enable_sequence_542b2595), style = NoopType.caption)
                    }

                }

                // #174: the disable run's per-key result. Shown verbatim because the interesting part
                // is the read-back table, not a green tick — a write that acked SUCCESS but did not
                // move the stored value renders here as "unchanged", which is the case worth seeing.
                //
                // OUTSIDE the `if (deepData)` block on purpose. The commonest way to reach a disable run is
                // flipping the switch OFF and confirming, which means the pref is already false while the
                // run is walking its plan — so nesting this inside that block hid the progress line and the
                // whole read-back table for exactly the run a user is most likely to start. The report is
                // about what is on the STRAP, which outlives the app's opt-in.
                val disableReport = r22DisableReport
                if (disableReport != null) {
                    if (disableReport == WhoopBleClient.WAITING_DEVICE_CONFIG_PROBE) {
                        Text(
                            uiString(R.string.l10n_settings_screen_r22disable_running),
                            style = NoopType.caption,
                            color = Palette.textSecondary,
                        )
                    } else {
                        Text(
                            disableReport,
                            style = NoopType.caption.copy(fontFamily = FontFamily.Monospace),
                            color = Palette.textSecondary,
                        )
                        NoopButton(
                            text = uiString(R.string.l10n_settings_screen_r22disable_dismiss),
                            kind = NoopButtonKind.Secondary,
                            onClick = { vm.ble.clearR22DisableReport() },
                        )
                    }
                }

                DetailText(uiString(R.string.raw_diag_moved), style = NoopType.caption)
            }
        }
        if (confirmingDeepDataDisable) {
            AlertDialog(
                onDismissRequest = { confirmingDeepDataDisable = false },
                containerColor = Palette.surfaceOverlay,
                title = {
                    Text(
                        uiString(R.string.l10n_settings_screen_r22disable_confirm_title),
                        style = NoopType.title2,
                        color = Palette.textPrimary,
                    )
                },
                text = {
                    Text(
                        uiString(R.string.l10n_settings_screen_r22disable_confirm_body),
                        style = NoopType.subhead,
                        color = Palette.textSecondary,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmingDeepDataDisable = false
                        vm.ble.disableWhoop5DeepData()
                    }) {
                        Text(
                            uiString(R.string.l10n_settings_screen_r22disable_confirm_action),
                            color = Palette.accent,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmingDeepDataDisable = false }) {
                        Text(
                            uiString(R.string.l10n_settings_screen_r22disable_confirm_cancel),
                            color = Palette.textSecondary,
                        )
                    }
                },
            )
        }
    val profile = remember { ProfileStore.from(context) }
    var ticks by remember { mutableStateOf(profile.stepTicksPerStep) }
    fun step(up: Boolean) { ticks = ProfileStore.steppedStepScale(ticks, up); profile.stepTicksPerStep = ticks }
    SetGroup(null, {
        SetRow(uiString(R.string.tuup_aj_w5_ticks), uiString(R.string.tuup_aj_w5_ticks_n), trailing = {
            StepperField("%.1f".format(ticks), "%.1f".format(ticks), onMinus = { step(false) }, onPlus = { step(true) })
        })
    })
}

/** sRGB [Color] for an HSV triple, via the framework converter (Material3 ships no HSV colour helper). */
private fun hsvColor(h: Float, s: Float, v: Float): Color =
    Color(android.graphics.Color.HSVToColor(floatArrayOf(h.coerceIn(0f, 360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))))

/** #accent: the CUSTOM chrome-accent picker — a standard HSV colour picker (a saturation × brightness square
 *  plus a hue rail), the recognisable "colour picker" UX with no third-party dependency. iOS uses the native
 *  SwiftUI `ColorPicker`; this is its Compose counterpart (Material3 ships none). Emits `#RRGGBB` on every
 *  change; the Palette accent updates live via [AccentPrefs]. Shown only when the accent picker is Custom. */
@Composable
internal fun AccentCustomPicker(hex: String, onHexChange: (String) -> Unit) {
    // Seed HSV from the current hex once (the picker only mounts while Custom is selected).
    val seed = remember(Unit) {
        FloatArray(3).also {
            val c = AccentColor.parseHex(hex, Color(0xFF149A78))
            android.graphics.Color.RGBToHSV(
                (c.red * 255).roundToInt(), (c.green * 255).roundToInt(), (c.blue * 255).roundToInt(), it,
            )
        }
    }
    var hue by remember { mutableStateOf(seed[0]) }    // 0..360
    var sat by remember { mutableStateOf(seed[1]) }    // 0..1
    var value by remember { mutableStateOf(seed[2]) }  // 0..1
    fun emit() {
        val c = hsvColor(hue, sat, value)
        onHexChange(
            String.format("#%02X%02X%02X", (c.red * 255).roundToInt(), (c.green * 255).roundToInt(), (c.blue * 255).roundToInt()),
        )
    }
    val density = LocalDensity.current

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Saturation (x) × brightness (y) square, tinted by the current hue.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, Palette.hairline, RoundedCornerShape(12.dp)),
        ) {
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brush.horizontalGradient(listOf(Color.White, hsvColor(hue, 1f, 1f))))
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // Consume the down so the vertically-scrolling settings list can't steal a
                            // drag inside the picker (esp. the square's vertical brightness axis).
                            val down = awaitFirstDown().also { it.consume() }
                            fun set(x: Float, y: Float) {
                                sat = (x / wPx).coerceIn(0f, 1f)
                                value = (1f - y / hPx).coerceIn(0f, 1f)
                                emit()
                            }
                            set(down.position.x, down.position.y)
                            drag(down.id) { set(it.position.x, it.position.y); it.consume() }
                        }
                    },
            )
            Box(
                Modifier
                    .offset(
                        x = with(density) { (sat * wPx).toDp() } - 9.dp,
                        y = with(density) { ((1f - value) * hPx).toDp() } - 9.dp,
                    )
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(hsvColor(hue, sat, value))
                    .border(2.dp, Color.White, CircleShape),
            )
        }
        // Hue rail (0..360°).
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(50)),
        ) {
            val wPx = constraints.maxWidth.toFloat()
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brush.horizontalGradient((0..6).map { hsvColor(it * 60f, 1f, 1f) }))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            // Consume the down so the vertically-scrolling settings list can't steal a
                            // drag inside the picker (esp. the square's vertical brightness axis).
                            val down = awaitFirstDown().also { it.consume() }
                            fun set(x: Float) {
                                hue = (x / wPx).coerceIn(0f, 1f) * 360f
                                emit()
                            }
                            set(down.position.x)
                            drag(down.id) { set(it.position.x); it.consume() }
                        }
                    },
            )
            Box(
                Modifier
                    .offset(x = with(density) { ((hue / 360f) * wPx).toDp() } - 11.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(hsvColor(hue, 1f, 1f))
                    .border(2.dp, Color.White, CircleShape),
            )
        }
    }
}

/** #theme: the theme-PRESET picker — a pill showing the current (derived) preset, opening a menu of the
 *  selectable presets. Picking one writes accent + chart world + backdrop + card opacity at once; the
 *  granular controls below stay available and flip this back to Custom when tweaked. */
@Composable
internal fun ThemePresetDropdown(current: ThemePreset, onSelect: (ThemePreset) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .clickable { expanded = true }
                .background(Palette.surfaceInset)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(current.label, style = NoopType.subhead, color = Palette.textPrimary)
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Palette.textSecondary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ThemePreset.selectable.forEach { p ->
                DropdownMenuItem(
                    text = { Text(p.label, color = Palette.textPrimary) },
                    onClick = {
                        expanded = false
                        onSelect(p)
                    },
                )
            }
        }
    }
}

/** Compose may provide a themed ContextWrapper rather than the Activity directly. */
internal fun Context.hostingActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

/** One recent-background preset: a small cropped thumbnail (accent-ringed when active) over its fill-mode
 *  label. Tapping re-applies that image + scaling via [BackgroundImageStore.applyRecent]. */
@Composable
internal fun BackgroundRecentThumb(
    thumb: ImageBitmap?,
    mode: BackgroundFillMode,
    active: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(shape)
                .border(
                    width = if (active) 2.dp else 1.dp,
                    color = if (active) Palette.accent else Palette.hairline,
                    shape = shape,
                )
                .clickable(onClick = onClick),
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.fillMaxSize().background(Palette.surfaceInset))
            }
        }
        Text(
            text = fillName(mode),
            style = NoopType.caption,
            color = if (active) Palette.accent else Palette.textTertiary,
        )
    }
}
