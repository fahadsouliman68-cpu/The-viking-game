package com.theviking.lounge

import android.Manifest
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** يفتح تبويب المشتركين ويضيف مشتركاً. */
@RunWith(AndroidJUnit4::class)
class MembersSmokeTest {
    @get:Rule(order = 0) val perm: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun addMember() {
        rule.onNodeWithText("المشتركون").performClick()
        rule.onNodeWithText("＋ مشترك جديد").performClick()
        rule.onNodeWithText("اسم المشترك").performTextInput("سامر")
        rule.onNodeWithText("حفظ").performClick()
        assertTrue(rule.onAllNodesWithText("سامر").fetchSemanticsNodes().isNotEmpty())
    }
}
