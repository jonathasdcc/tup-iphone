package com.noop.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import com.noop.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.noop.ble.WhoopModel
import com.noop.data.ImportSummary
import com.noop.ingest.AppleHealthImporter
import com.noop.ingest.HealthConnectImporter
import com.noop.ingest.NoopBackupImporter
import com.noop.ingest.WhoopCsvImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// MARK: - OnboardingScreen
//
// Android's first-run flow mirrors the macOS OnboardingWizard shape: a paged,
// full-screen sequence that sets expectations, scans/connects to the strap, captures
// the profile values that power zones/calories, imports history, and then hands off to
// the app shell. It uses the same AppViewModel/Repository/BLE client as the app itself.

@Composable
fun OnboardingScreen(viewModel: AppViewModel, onFinished: () -> Unit) {
    val context = LocalContext.current
    val pages = remember { OnboardingPage.entries }
    // rememberSaveable so a config change (rotation, dark-mode, font-scale, locale,
    // multi-window) doesn't recreate the Activity and throw the user back to page 1.
    // Bringing a copy back restarts the app in the middle of the introduction: go on after that step.
    var pageIndex by rememberSaveable { mutableIntStateOf(if (NoopPrefs.of(context).getBoolean(KEY_BROUGHT_BACK, false)) OnboardingPage.Bluetooth.ordinal else 0) }
    val page = pages[pageIndex]
    val live by viewModel.live.collectAsState()

    // The bonded celebration only makes sense once a strap is actually bonded. Auto-advance to it
    // the moment that happens on the Connect step (mirrors macOS's scan → celebration), and skip
    // it in both directions when nothing is bonded so it never shows a false "You're connected".
    LaunchedEffect(live.bonded) {
        if (live.bonded && page == OnboardingPage.Connect) pageIndex++
    }

    fun complete() {
        NoopPrefs.of(context).edit().remove(KEY_BROUGHT_BACK).apply()
        onFinished()
    }

    // Each permission is requested as the user LEAVES the step that explains it — never on top of
    // the explaining screen, and never at launch: Bluetooth on the "before you connect" step,
    // notifications on the dedicated notifications step. We advance once the prompt is dismissed,
    // whatever the result. blePermissions() is the same shared source of truth Live/Settings use.
    val blePerms = remember { blePermissions() }
    val bleAdvanceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { pageIndex++ }
    val notifAdvanceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { complete() }

    fun advance() {
        when (page) {
            OnboardingPage.Bluetooth -> {
                val granted = blePerms.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
                if (!granted) { bleAdvanceLauncher.launch(blePerms); return }
            }
            OnboardingPage.Connect -> {
                // No strap bonded → skip the celebration and go straight to Profile.
                if (!live.bonded) { pageIndex = pages.indexOf(OnboardingPage.Profile); return }
            }
            OnboardingPage.Notifications -> {
                val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                if (needsNotif) { notifAdvanceLauncher.launch(Manifest.permission.POST_NOTIFICATIONS); return }
            }
            else -> {}
        }
        if (pageIndex == pages.lastIndex) complete() else pageIndex++
    }

    fun back() {
        var target = pageIndex - 1
        // Skip the bonded celebration going back when nothing is bonded.
        if (target >= 0 && pages[target] == OnboardingPage.Bonded && !live.bonded) target--
        if (target >= 0) pageIndex = target
    }
    androidx.activity.compose.BackHandler(enabled = pageIndex > 0) { back() }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Palette.surfaceBase,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        FlatBackdrop()
        if (page == OnboardingPage.Welcome) IntroPhotos(onBegin = { advance() })
        else Column(
            modifier = Modifier
                .fillMaxSize()
                // Edge-to-edge (setDecorFitsSystemWindows=false) draws under the system bars,
                // so inset for them here; the onboarding has no Scaffold to do it for us.
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Metrics.screenPadding)
                .padding(top = 8.dp, bottom = 16.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(44.dp)) {
                if (page != OnboardingPage.Bonded) BackButton({ back() })
                if (!page.fills || page == OnboardingPage.Copy) StepDots(pageIndex, pages.size, Modifier.align(Alignment.Center))
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(if (page.fills) Modifier else Modifier.verticalScroll(rememberScrollState()).padding(top = 20.dp, bottom = 18.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (page) {
                    OnboardingPage.Welcome -> Unit
                    OnboardingPage.Copy -> CopyStep(onRestored = { NoopPrefs.of(context).edit().putBoolean(KEY_BROUGHT_BACK, true).commit() }, onNext = { advance() })
                    OnboardingPage.Bluetooth -> BluetoothStep()
                    OnboardingPage.Connect -> ConnectStep(viewModel, onSkip = { advance() })
                    OnboardingPage.Bonded -> BondedStep(viewModel)
                    OnboardingPage.Profile -> ProfileStep()
                    OnboardingPage.Import -> ImportStep(viewModel)
                    OnboardingPage.Notifications -> NotificationsStep()
                }
            }
            // The Connect step carries its own action, because what it offers changes with the search.
            page.ctaRes?.let { PrimaryPill(uiString(it), { advance() }, Modifier.padding(top = Metrics.gap)) }
        }
        }
    }
}

private const val KEY_BROUGHT_BACK = "noop.onboarding.broughtBack"

/** [fills] pages lay themselves out over the whole height instead of scrolling. */
private enum class OnboardingPage(val ctaRes: Int?, val fills: Boolean = false) {
    Welcome(null, fills = true),
    Copy(null, fills = true),
    Bluetooth(R.string.onboarding_cta_continue),
    Connect(null, fills = true),
    Bonded(R.string.tuup_enter, fills = true),
    Profile(R.string.onboarding_cta_save_continue),
    Import(R.string.onboarding_cta_continue),
    Notifications(R.string.tuup_enter),
}

// MARK: - Shell

@Composable
private fun StepDots(index: Int, count: Int, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val width by animateDpAsState(if (i == index) 18.dp else 6.dp, tween(Motion.durationStandard), label = "dot")
            Box(Modifier.width(width).height(6.dp).clip(CircleShape).background(if (i <= index) Palette.accent else Palette.surfaceInset))
        }
    }
}

@Composable
private fun StepShell(
    title: String? = null,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (title != null || subtitle != null) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                title?.let {
                    // One size for every step title.
                    Text(
                        it,
                        style = NoopType.title1,
                        color = Palette.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                }
                subtitle?.let {
                    Text(
                        it,
                        style = NoopType.body,
                        color = Palette.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        content()
    }
}

// MARK: - Steps

/** Permission and strap in one page; what the app can and cannot measure stays one tap away. */
@Composable
private fun BluetoothStep() {
    var open by rememberSaveable { mutableStateOf(false) }
    StepShell(title = uiString(R.string.tuup_before_connecting)) {
        StrapPicture(Modifier.fillMaxWidth(0.62f))
        NoopCard {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PrepRow(TuupIcons.Strap, Palette.chargeColor, uiString(R.string.tuup_prep_wear))
                PrepRow(Icons.Filled.Bluetooth, Palette.restColor, uiString(R.string.tuup_prep_bluetooth))
                PrepRow(Icons.Filled.Sensors, Palette.statusWarning, uiString(R.string.tuup_prep_other_app))
                PrepRow(Icons.Filled.Lock, Palette.chargeColor, uiString(R.string.tuup_prep_private))
            }
        }
        Text(
            uiString(R.string.l10n_onboarding_screen_what_to_expect_ed98f851),
            style = NoopType.subhead, color = Palette.textSecondary, textAlign = TextAlign.Center,
            modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
    if (open) {
        @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
        androidx.compose.material3.ModalBottomSheet(onDismissRequest = { open = false }, containerColor = Palette.surfaceBase) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Metrics.screenPadding).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(Metrics.gap),
            ) {
                AppChangelog.expectations.forEach { ExpectationCard(it) }
            }
        }
    }
}

@Composable
private fun PrepRow(icon: ImageVector, tint: Color, text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        TileIcon(icon, tint, size = 34.dp)
        Text(text, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ColumnScope.ConnectStep(viewModel: AppViewModel, onSkip: () -> Unit) {
    val context = LocalContext.current
    val live by viewModel.live.collectAsState()
    val selectedModel by viewModel.selectedModel.collectAsState()

    val blePerms = remember { blePermissions() }
    // The Connect button goes through the same shared gate as Live/Settings (requests the permission
    // if missing, then connects).
    val requestConnect = rememberRequestScan { viewModel.connect() }
    var autoConnectStarted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val granted = blePerms.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (!autoConnectStarted && !live.bonded && !live.connected && !live.scanning) {
            autoConnectStarted = true
            // Only auto-scan if permission is already in hand (granted on the Bluetooth step). We
            // never raise the OS prompt here: that would land on top of this step's own content.
            if (granted) viewModel.connect()
        }
    }

    val busy = live.scanning || live.connected
    StrapFinder(searching = busy, found = live.connected || live.bonded, modifier = Modifier.weight(1f).fillMaxWidth())
    Text(
        uiString(if (live.connected) R.string.tuup_connecting else R.string.tuup_bring_strap),
        style = NoopType.title1, color = Palette.textPrimary, textAlign = TextAlign.Center,
    )
    live.statusNote?.let {
        Text(it, style = NoopType.footnote, color = Palette.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
    Spacer(Modifier.height(18.dp))
    NoopCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                TileIcon(TuupIcons.Strap, Palette.chargeColor, size = 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(selectedModel.displayName, style = NoopType.headline, color = Palette.textPrimary)
                    Text(
                        when {
                            live.encryptedBond -> uiString(R.string.onboarding_state_bonded_streaming)
                            live.bonded -> uiString(R.string.onboarding_state_live_hr_unpaired)
                            live.connected -> uiString(R.string.tuup_found)
                            live.scanning -> uiString(R.string.onboarding_state_searching)
                            else -> uiString(R.string.onboarding_state_ready_scan)
                        },
                        style = NoopType.subhead, color = if (live.connected || live.bonded) Palette.chargeColor else Palette.textSecondary,
                    )
                }
            }
            if (!live.bonded) SegmentedPillControl(
                items = WhoopModel.entries.toList(),
                selection = selectedModel,
                label = { it.displayName },
                onSelect = {
                    viewModel.setSelectedModel(it)
                    viewModel.disconnect()
                    requestConnect()
                },
                modifier = Modifier.fillMaxWidth(),
                adaptsToAvailableWidth = true,
            )
            when {
                live.bonded -> PrimaryPill(uiString(R.string.onboarding_cta_continue), onSkip, fill = Palette.accent)
                busy -> PrimaryPill(uiString(R.string.l10n_onboarding_screen_stop_9e253470), { viewModel.disconnect() }, fill = Palette.surfaceInset)
                else -> PrimaryPill(uiString(R.string.tuup_connect), { requestConnect() }, fill = Palette.accent)
            }
        }
    }
    // A strap is not required: history can be imported and a strap paired later.
    if (!live.bonded) Text(
        uiString(R.string.tuup_without_strap), style = NoopType.subhead, color = Palette.textSecondary,
        modifier = Modifier.padding(top = 6.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onSkip).padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

// The Connect step moves here by itself on bond, and the flow skips it when nothing is bonded.
@Composable
private fun ColumnScope.BondedStep(viewModel: AppViewModel) {
    val live by viewModel.live.collectAsState()
    StrapConnected(Modifier.weight(1f).fillMaxWidth())
    Text(uiString(R.string.tuup_connected), style = NoopType.title1, color = Palette.textPrimary)
    Spacer(Modifier.height(18.dp))
    NoopCard {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(uiString(R.string.tuup_now), style = NoopType.headline, color = Palette.textPrimary, modifier = Modifier.weight(1f))
                ValueUnit(live.heartRate?.toString() ?: "\u2013", "bpm", 26f)
            }
            PulseTrace(live.heartRate, Palette.metricRose, Modifier.padding(top = 10.dp), height = 62.dp)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ProfileStep() {
    val context = LocalContext.current
    val profile = remember { ProfileStore.from(context.applicationContext) }
    // The stored profile is always SI. Body measurements and exercise distance can follow regional
    // conventions independently; an unset distance choice follows the body choice for compatibility.
    var unitSystem by remember { mutableStateOf(UnitPrefs.system(context)) }
    var distanceSystemRaw by remember {
        mutableStateOf(NoopPrefs.of(context).getString(NoopPrefs.KEY_DISTANCE_UNIT_SYSTEM, "") ?: "")
    }
    val distanceUnitSystem = UnitPrefs.resolveDistance(unitSystem, distanceSystemRaw)
    var rev by remember { mutableIntStateOf(0) }
    fun mutate(block: () -> Unit) {
        block()
        rev++
    }
    @Suppress("UNUSED_VARIABLE") val tick = rev

    // Wheel-picker option lists — replace the +/- stepper tap-spamming with a tap-to-scroll selector. The
    // stored profile stays SI; Weight/Height option labels re-format per the live unit system, and the
    // picker maps the chosen index back to SI on select. Age is 13..100 (matches setAge's clamp).
    val ageSteps = remember { (13..100).toList() }
    val weightSteps = remember { generateSequence(30.0) { it + 0.5 }.takeWhile { it <= 250.0001 }.toList() }
    val heightSteps = remember { (120..230).toList() }
    val ageOptions = remember { ageSteps.map { "$it" } }
    val weightOptions = remember(unitSystem) { weightSteps.map { UnitFormatter.massFromKilograms(it, unitSystem) } }
    val heightOptions = remember(unitSystem) { heightSteps.map { UnitFormatter.heightFromCentimeters(it.toDouble(), unitSystem) } }

    StepShell(
        title = uiString(R.string.tuup_about_you),
        subtitle = uiString(R.string.tuup_about_you_why),
    ) {
        NoopCard(padding = 18.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                ProfileFieldRow(label = uiString(R.string.l10n_onboarding_screen_age_ff9f1ff3)) {
                    WheelPickerField(
                        value = "${profile.age}",
                        unit = uiString(R.string.onboarding_years),
                        accessibility = uiString(R.string.onboarding_age_accessibility, profile.age),
                        options = ageOptions,
                        selectedIndex = ageSteps.indexOf(profile.age).coerceAtLeast(0),
                        dialogTitle = uiString(R.string.l10n_onboarding_screen_age_ff9f1ff3),
                        // #146: age derives from a stored date of birth; setAge re-anchors it (clamped 13..100).
                        onSelected = { mutate { profile.setAge(ageSteps[it]) } },
                    )
                }
                ThinDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Overline(uiString(R.string.onboarding_sex), color = Palette.textTertiary)
                    SegmentedPillControl(
                        items = ONBOARDING_SEX_OPTIONS,
                        selection = ONBOARDING_SEX_OPTIONS.firstOrNull { it.tag == profile.sex }
                            ?: ONBOARDING_SEX_OPTIONS[0],
                        label = { uiString(it.labelRes) },
                        onSelect = { mutate { profile.sex = it.tag } },
                        modifier = Modifier.fillMaxWidth(),
                        adaptsToAvailableWidth = true,
                    )
                }
                ThinDivider()
                // Keep the two choices explicit: "Metric/Imperial" alone cannot describe common mixed
                // conventions such as Canadian pounds with kilometres.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Overline(uiString(R.string.units_body_measurements), color = Palette.textTertiary)
                    SegmentedPillControl(
                        items = listOf(UnitSystem.METRIC, UnitSystem.IMPERIAL),
                        selection = unitSystem,
                        label = { if (it == UnitSystem.METRIC) uiString(R.string.onboarding_metric) else uiString(R.string.onboarding_imperial) },
                        onSelect = {
                            unitSystem = it
                            NoopPrefs.setUnitSystem(context, it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        adaptsToAvailableWidth = true,
                    )
                }
                ThinDivider()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Overline(uiString(R.string.units_exercise_distance_pace), color = Palette.textTertiary)
                    SegmentedPillControl(
                        items = listOf(UnitSystem.METRIC, UnitSystem.IMPERIAL),
                        selection = distanceUnitSystem,
                        label = {
                            if (it == UnitSystem.METRIC) uiString(R.string.units_kilometres)
                            else uiString(R.string.units_miles)
                        },
                        onSelect = {
                            distanceSystemRaw = it.raw
                            NoopPrefs.setDistanceUnitSystem(context, it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        adaptsToAvailableWidth = true,
                    )
                }
                ThinDivider()
                ProfileFieldRow(label = uiString(R.string.l10n_onboarding_screen_weight_69c0b815)) {
                    WheelPickerField(
                        // Full re-labelled string (e.g. "74.5 kg" / "164.2 lb"); unit folded into value.
                        value = UnitFormatter.massFromKilograms(profile.weightKg, unitSystem),
                        accessibility = uiString(R.string.l10n_onboarding_screen_weight_69c0b815),
                        options = weightOptions,
                        selectedIndex = weightSteps.indices.minByOrNull { kotlin.math.abs(weightSteps[it] - profile.weightKg) } ?: 0,
                        dialogTitle = uiString(R.string.l10n_onboarding_screen_weight_69c0b815),
                        onSelected = { mutate { profile.weightKg = weightSteps[it] } },
                    )
                }
                ThinDivider()
                ProfileFieldRow(label = uiString(R.string.l10n_onboarding_screen_height_3f608b49)) {
                    WheelPickerField(
                        value = UnitFormatter.heightFromCentimeters(profile.heightCm, unitSystem),
                        accessibility = uiString(R.string.l10n_onboarding_screen_height_3f608b49),
                        options = heightOptions,
                        selectedIndex = heightSteps.indices.minByOrNull { kotlin.math.abs(heightSteps[it] - profile.heightCm) } ?: 0,
                        dialogTitle = uiString(R.string.l10n_onboarding_screen_height_3f608b49),
                        onSelected = { mutate { profile.heightCm = heightSteps[it].toDouble() } },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.semantics { contentDescription = uiString(R.string.l10n_onboarding_screen_estimated_max_heart_rate_profile_hrmax_622da889, profile.hrMax) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.FavoriteBorder, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(17.dp))
            Text(
                uiString(R.string.l10n_onboarding_screen_estimated_max_heart_rate_profile_hrmax_06356290, profile.hrMax),
                style = NoopType.footnote,
                color = Palette.textTertiary,
            )
        }
    }
}

@Composable
private fun ImportStep(viewModel: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // busy stays transient: a config change / process death cancels the import coroutine,
    // so a persisted busy=true would strand the buttons disabled with nothing running.
    var busy by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var hcReadCategories by remember {
        mutableStateOf(HealthConnectImporter.selectedCategories(context))
    }
    val importingText = uiString(R.string.onboarding_importing)
    val importLabel = uiString(R.string.onboarding_import_label)
    val importFailed = uiString(R.string.onboarding_failed)
    val healthConnectDenied = uiString(R.string.onboarding_health_connect_denied)

    fun runImport(block: suspend () -> ImportSummary) {
        busy = true
        status = importingText
        scope.launch {
            val summary = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { ImportSummary.failure(importLabel, it.message ?: importFailed) }
            }
            // Import & Data Ingest test mode (Test Centre): emit the parser / per-stage / day-delta trace,
            // tagged IMPORT, iff the mode is on. Gated zero-cost when off; shared with the Data Sources flow.
            emitImportTrace(context, viewModel, summary)
            busy = false
            status = summary.message
            Toast.makeText(context, summary.message, Toast.LENGTH_LONG).show()
        }
    }

    val noopHistory = rememberNoopHistory(viewModel)
    // Someone may pick the NOOP backup here: it is taken just the same.
    val whoopImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            if (withContext(Dispatchers.IO) { NoopBackupImporter.isBackup(context, uri) }) noopHistory.open(uri)
            else runImport { WhoopCsvImporter.importZip(context, uri, viewModel.repo) }
        }
    }

    val appleImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) runImport { AppleHealthImporter.importExport(context, uri, viewModel.repo) } }

    val hcPermissionLauncher = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        val selectedPermissions = HealthConnectImporter.permissionsFor(hcReadCategories)
        if (granted.any { it in selectedPermissions }) {
            runImport { HealthConnectImporter.import(context, viewModel.repo, ProfileStore.from(context).heightCm) }
        } else {
            val message = healthConnectDenied
            status = message
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    val healthConnectAvailable = remember {
        HealthConnectImporter.sdkStatus(context) == HealthConnectClient.SDK_AVAILABLE
    }

    fun startHealthConnect() {
        scope.launch {
            val granted = runCatching {
                HealthConnectImporter.client(context).permissionController.getGrantedPermissions()
            }.getOrDefault(emptySet())
            // #645: a user who predates the selector has nothing stored. Recover their real scope from
            // what Android already grants BEFORE the checkboxes are read back, or a first visit would
            // show Recovery-only and saving it would lock in the narrowing.
            HealthConnectImporter.migrateSelectionFromGrants(context, granted)
            hcReadCategories = HealthConnectImporter.selectedCategories(context)
            val selectedPermissions = HealthConnectImporter.permissionsFor(hcReadCategories)
            if (granted.any { it in selectedPermissions } &&
                !HealthConnectImporter.hasUnaskedPermissions(context, hcReadCategories)
            ) {
                runImport { HealthConnectImporter.import(context, viewModel.repo, ProfileStore.from(context).heightCm) }
            } else {
                // Marked before launching so the request is made ONCE per permission set: a user who
                // declines is not asked again on every visit (#949).
                HealthConnectImporter.markPermissionsAsked(context, hcReadCategories)
                hcPermissionLauncher.launch(selectedPermissions)
            }
        }
    }

    StepShell(
        title = uiString(R.string.tuup_history),
        subtitle = uiString(R.string.tuup_history_why),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NoopCard(padding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OnboardingActionButton(
                        label = uiString(R.string.l10n_onboarding_screen_import_whoop_export_zip_16f4176b),
                        icon = Icons.Filled.FileUpload,
                        enabled = !busy,
                    ) { whoopImportLauncher.launch(arrayOf("*/*")) }
                    OnboardingActionButton(
                        label = uiString(R.string.tuup_nh_button),
                        icon = Icons.Filled.FileUpload,
                        enabled = !busy,
                    ) { noopHistory.pick() }
                    OnboardingActionButton(
                        label = uiString(R.string.l10n_onboarding_screen_import_from_health_connect_35d55e21),
                        icon = Icons.Filled.MonitorHeart,
                        enabled = !busy && healthConnectAvailable,
                    ) { startHealthConnect() }
                    if (healthConnectAvailable) {
                        HealthConnectCategorySelector(
                            selected = hcReadCategories,
                            onSelectionChange = { categories ->
                                hcReadCategories = categories
                                HealthConnectImporter.setSelectedCategories(context, categories)
                            },
                        )
                    }
                    OnboardingActionButton(
                        label = uiString(R.string.l10n_onboarding_screen_import_apple_health_export_077b5624),
                        icon = Icons.Filled.FavoriteBorder,
                        enabled = !busy,
                    ) { appleImportLauncher.launch(arrayOf("*/*")) }
                }
            }

            if (!healthConnectAvailable) {
                Text(
                    uiString(R.string.l10n_onboarding_screen_health_connect_is_not_available_on_0336b16d),
                    style = NoopType.footnote,
                    color = Palette.textTertiary,
                    textAlign = TextAlign.Center,
                )
            }
            status?.let {
                Text(
                    it,
                    style = NoopType.footnote,
                    color = if (busy) Palette.accent else Palette.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun NotificationsStep() {
    StepShell(title = uiString(R.string.tuup_alerts_title)) {
        IconBadge(icon = Icons.Filled.Notifications, tint = Palette.statusWarning, size = 92)
        NoopCard {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                PrepRow(Icons.Filled.CheckCircle, Palette.chargeColor, uiString(R.string.tuup_alerts_what))
                PrepRow(Icons.Filled.Notifications, Palette.statusWarning, uiString(R.string.tuup_alerts_permission))
            }
        }
    }
}

// MARK: - Pieces

@Composable
private fun ExpectationCard(e: AppChangelog.Expectation) {
    NoopCard(padding = 14.dp) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(e.icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(22.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(e.title, style = NoopType.headline, color = Palette.textPrimary)
                Text(e.body, style = NoopType.subhead, color = Palette.textSecondary)
            }
        }
    }
}

@Composable
private fun OnboardingActionButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) =
    NoopButton(text = label, leadingIcon = icon, kind = NoopButtonKind.Secondary, fullWidth = true, enabled = enabled, onClick = onClick)

@Composable
private fun IconBadge(icon: ImageVector, tint: Color, size: Int) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.13f))
            .border(1.dp, tint.copy(alpha = 0.28f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size((size * 0.42f).dp))
    }
}

/** Label-left, control-right form row — mirrors Settings' FormRow so profile editors match. */
@Composable
private fun ProfileFieldRow(label: String, control: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, style = NoopType.body, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        control()
    }
}

@Composable
private fun ThinDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Palette.hairline),
    )
}

private data class OnboardingSexOption(val tag: String, val labelRes: Int)

private val ONBOARDING_SEX_OPTIONS = listOf(
    OnboardingSexOption("male", R.string.onboarding_male),
    OnboardingSexOption("female", R.string.onboarding_female),
    OnboardingSexOption("nonbinary", R.string.onboarding_other),
)
