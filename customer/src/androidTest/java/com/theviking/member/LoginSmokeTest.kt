package com.theviking.member

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** يتأكد أن تطبيق الزبون يفتح ويعرض شاشة الدخول دون انهيار. */
@RunWith(AndroidJUnit4::class)
class LoginSmokeTest {
    @get:Rule(order = 0) val perm: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun showsLogin() {
        rule.onNodeWithText("دخول").assertIsDisplayed()
    }
}
