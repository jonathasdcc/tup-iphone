package com.noop.ui

import com.noop.R
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.ui.graphics.vector.ImageVector

// MARK: - AppChangelog
//
// Tup's own releases. A new feature raises the middle number, a fix the last one; [CURRENT_VERSION]
// always equals versionName in build.gradle.kts. The numbers were pulled back once, on 2026-12-23: what
// went out as 0.6.x is listed as 0.3.x, so never order versions by name, only by versionCode. NOOP's notes up to 12.0.0 are in its own repository.
//
// Single source of truth for the in-app "What's New" sheet and the expectation-setting
// copy used in onboarding. Mirrored from the macOS `AppChangelog` enum so every surface
// — macOS, Android, the repo CHANGELOG.md — tells the exact same story.
//
// Icon mapping (SF Symbol → Material, all verified to resolve in material-icons-extended):
//   flask           → Icons.Outlined.Science        (independent / experimental)
//   checkmark.seal  → Icons.Outlined.VerifiedUser   (the supported path)
//   hourglass       → Icons.Outlined.HourglassEmpty (scores build over time)
//   lock.shield     → Icons.Outlined.Shield         (everything stays on-device)

object AppChangelog {

    /**
     * Bump this when you add a release below. The "What's New" sheet shows automatically when the
     * stored last-seen version is behind this. (Decoupled from the bundle version on purpose.)
     */
    const val CURRENT_VERSION = "0.4.4.5"

    data class Release(
        val version: String,
        val title: String,
        val date: String,
        val items: List<String>,
    )

    /** Newest first. */
    val releases: List<Release> = listOf(
        Release(
            version = "0.4.4.5",
            title = uiString(R.string.tuup_v445_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v445_a),
                uiString(R.string.tuup_v445_b),
                uiString(R.string.tuup_v445_c),
                uiString(R.string.tuup_v445_sono),
                uiString(R.string.tuup_v445_d),
            ),
        ),
        Release(
            version = "0.4.4",
            title = uiString(R.string.tuup_v44_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v44_d),
                uiString(R.string.tuup_v44_e),
                uiString(R.string.tuup_v44_a),
                uiString(R.string.tuup_v44_b),
                uiString(R.string.tuup_v44_c),
                uiString(R.string.tuup_v44_f),
                uiString(R.string.tuup_v44_g),
                uiString(R.string.tuup_v44_h),
                uiString(R.string.tuup_v44_i),
                uiString(R.string.tuup_v44_j),
            ),
        ),
        Release(
            version = "0.4.3",
            title = uiString(R.string.tuup_v43_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v43_a),
                uiString(R.string.tuup_v43_b),
                uiString(R.string.tuup_v43_c),
            ),
        ),
        Release(
            version = "0.4.2.5",
            title = uiString(R.string.tuup_v425_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v425_a),
                uiString(R.string.tuup_v425_b),
                uiString(R.string.tuup_v425_c),
            ),
        ),
        Release(
            version = "0.4.2",
            title = uiString(R.string.tuup_v42_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v42_a),
                uiString(R.string.tuup_v42_b),
                uiString(R.string.tuup_v42_c),
                uiString(R.string.tuup_v42_d),
                uiString(R.string.tuup_v42_e),
                uiString(R.string.tuup_v42_f),
                uiString(R.string.tuup_v42_g),
                uiString(R.string.tuup_v42_h),
            ),
        ),
        Release(
            version = "0.4.1",
            title = uiString(R.string.tuup_v41_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v41_a),
                uiString(R.string.tuup_v41_b),
                uiString(R.string.tuup_v41_c),
                uiString(R.string.tuup_v41_d),
                uiString(R.string.tuup_v41_e),
                uiString(R.string.tuup_v41_f),
                uiString(R.string.tuup_v41_g),
                uiString(R.string.tuup_v41_h),
                uiString(R.string.tuup_v41_i),
                uiString(R.string.tuup_v41_j),
                uiString(R.string.tuup_v41_k),
            ),
        ),
        Release(
            version = "0.4.0",
            title = uiString(R.string.tuup_v40_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v40_a),
                uiString(R.string.tuup_v40_b),
                uiString(R.string.tuup_v40_c),
                uiString(R.string.tuup_v40_d),
                uiString(R.string.tuup_v40_e),
                uiString(R.string.tuup_v40_f),
                uiString(R.string.tuup_v40_g),
            ),
        ),
        Release(
            version = "0.3.8",
            title = uiString(R.string.tuup_v68_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v68_g),
                uiString(R.string.tuup_v68_h),
                uiString(R.string.tuup_v68_i),
                uiString(R.string.tuup_v68_j),
                uiString(R.string.tuup_v68_k),
                uiString(R.string.tuup_v68_a),
                uiString(R.string.tuup_v68_b),
                uiString(R.string.tuup_v68_c),
                uiString(R.string.tuup_v68_d),
                uiString(R.string.tuup_v68_e),
                uiString(R.string.tuup_v68_f),
            ),
        ),
        Release(
            version = "0.3.7.5",
            title = uiString(R.string.tuup_v675_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v675_a),
                uiString(R.string.tuup_v675_b),
                uiString(R.string.tuup_v675_c),
            ),
        ),
        Release(
            version = "0.3.7",
            title = uiString(R.string.tuup_v67_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v67_a),
                uiString(R.string.tuup_v67_b),
                uiString(R.string.tuup_v67_c),
                uiString(R.string.tuup_v67_d),
            ),
        ),
        Release(
            version = "0.3.6.5",
            title = uiString(R.string.tuup_v665_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v665_a),
                uiString(R.string.tuup_v665_b),
                uiString(R.string.tuup_v665_c),
                uiString(R.string.tuup_v665_d),
            ),
        ),
        Release(
            version = "0.3.6",
            title = uiString(R.string.tuup_v66_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v66_a),
                uiString(R.string.tuup_v66_b),
                uiString(R.string.tuup_v66_c),
                uiString(R.string.tuup_v66_d),
            ),
        ),
        Release(
            version = "0.3.5",
            title = uiString(R.string.tuup_v65_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v65_a),
                uiString(R.string.tuup_v65_b),
                uiString(R.string.tuup_v65_c),
                uiString(R.string.tuup_v65_d),
                uiString(R.string.tuup_v65_e),
                uiString(R.string.tuup_v65_f),
                uiString(R.string.tuup_v65_g),
                uiString(R.string.tuup_v65_h),
                uiString(R.string.tuup_v65_i),
            ),
        ),
        Release(
            version = "0.3.4",
            title = uiString(R.string.tuup_v64_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v64_a),
                uiString(R.string.tuup_v64_b),
                uiString(R.string.tuup_v64_c),
                uiString(R.string.tuup_v64_d),
            ),
        ),
        Release(
            version = "0.3.3",
            title = uiString(R.string.tuup_v63_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v63_a),
                uiString(R.string.tuup_v63_b),
                uiString(R.string.tuup_v63_c),
                uiString(R.string.tuup_v63_d),
                uiString(R.string.tuup_v63_e),
                uiString(R.string.tuup_v63_f),
            ),
        ),
        Release(
            version = "0.3.2",
            title = uiString(R.string.tuup_v62_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v62_a),
                uiString(R.string.tuup_v62_b),
                uiString(R.string.tuup_v62_c),
                uiString(R.string.tuup_v62_d),
                uiString(R.string.tuup_v62_e),
                uiString(R.string.tuup_v62_f),
            ),
        ),
        Release(
            version = "0.3.1",
            title = uiString(R.string.tuup_v61_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v61_a),
                uiString(R.string.tuup_v61_b),
                uiString(R.string.tuup_v61_c),
                uiString(R.string.tuup_v61_d),
            ),
        ),
        Release(
            version = "0.3.0",
            title = uiString(R.string.tuup_v6_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v6_a),
                uiString(R.string.tuup_v6_b),
                uiString(R.string.tuup_v6_c),
                uiString(R.string.tuup_v6_d),
                uiString(R.string.tuup_v6_e),
                uiString(R.string.tuup_v6_f),
            ),
        ),
        Release(
            version = "0.2.2",
            title = uiString(R.string.tuup_v5_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v5_a),
            ),
        ),
        Release(
            version = "0.2.1",
            title = uiString(R.string.tuup_v4_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v4_a),
                uiString(R.string.tuup_v4_b),
            ),
        ),
        Release(
            version = "0.2.0",
            title = uiString(R.string.tuup_v3_title),
            date = uiString(R.string.tuup_v_date),
            items = emptyList(),
        ),
        Release(
            version = "0.1.1",
            title = uiString(R.string.tuup_v2_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v2_a),
            ),
        ),
        Release(
            version = "0.1.0",
            title = uiString(R.string.tuup_v1_title),
            date = uiString(R.string.tuup_v_date),
            items = listOf(
                uiString(R.string.tuup_v1_a),
            ),
        ),
    )

    /**
     * Expectation-setting points shown during onboarding and at the top of "What's New". This is the
     * “what is this and what should I expect” story, so people don't have to go read GitHub.
     */
    data class Expectation(
        val icon: ImageVector,
        val title: String,
        val body: String,
    )

    val expectations: List<Expectation> = listOf(
        Expectation(
            icon = Icons.Outlined.Science,
            title = uiString(R.string.l10n_app_changelog_independent_and_experimental_f9b65317),
            body = uiString(R.string.onboarding_expectation_independent_body),
        ),
        Expectation(
            icon = Icons.Outlined.VerifiedUser,
            title = uiString(R.string.l10n_app_changelog_whoop_4_0_is_the_supported_16893d9d),
            body = uiString(R.string.onboarding_expectation_whoop_support_body),
        ),
        Expectation(
            icon = Icons.Outlined.HourglassEmpty,
            title = uiString(R.string.l10n_app_changelog_your_scores_build_over_a_few_41388c54),
            body = uiString(R.string.onboarding_expectation_scores_body),
        ),
        Expectation(
            icon = Icons.Outlined.Shield,
            title = uiString(R.string.l10n_app_changelog_everything_stays_on_your_device_575125e9),
            body = uiString(R.string.tuup_cp_local),
        ),
    )
}
