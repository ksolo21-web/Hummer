package com.kreativstudio.app.ui

import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.kreativstudio.app.BuildConfig
import com.kreativstudio.app.MainActivity
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w880dp-h820dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AtelierTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun googleSignInReflectsBuildConfiguration() {
        if (BuildConfig.FIREBASE_API_KEY.isNotBlank() &&
            BuildConfig.FIREBASE_APP_ID.isNotBlank() &&
            BuildConfig.FIREBASE_PROJECT_ID.isNotBlank() &&
            BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()
        ) {
            rule.onNodeWithText("Continue with Google").performScrollTo().assertIsEnabled()
        } else {
            rule.onNodeWithText("Google sign-in unavailable in this build").performScrollTo().assertIsNotEnabled()
        }
    }

    @Test
    fun oliviaPreviewToStudioAndBack() {
        rule.onNodeWithText("Open Olivia's private preview").performScrollTo().performClick()
        rule.onNodeWithText("Studio").performClick()
        rule.onNodeWithText("Back to Atelier").performClick()
        rule.onNodeWithText("Wildflower").performScrollTo().performClick()
        rule.waitUntil(10000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithContentDescription("Studio menu").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithContentDescription("Studio menu").performClick()
        rule.onNodeWithText("Back to Atelier").performScrollTo().performClick()
        rule.onNodeWithText("Gallery").performClick()
        rule.onNodeWithText("Open").performScrollTo().performClick()
        rule.waitUntil(10000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            rule.onAllNodesWithContentDescription("Studio menu").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
