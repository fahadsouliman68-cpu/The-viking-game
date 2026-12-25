package com.theviking.lounge

import android.Manifest
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** يعيد إنتاج: بدء جلسة بمبلغ محدد ثم انتهاء الوقت، والتطبيق ظاهر أو في الخلفية. */
@RunWith(AndroidJUnit4::class)
class PriceStartTest {
    @get:Rule(order = 0) val perm: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    // كل اختبار يبدأ من أجهزة فارغة، قبل فتح التطبيق
    @get:Rule(order = 0) val clean = object : org.junit.rules.ExternalResource() {
        override fun before() {
            java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "state.json").delete()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private fun startByPrice() {
        rule.onAllNodesWithText("السعر")[0].performTextInput("100") // 100 ل.س بسعر 7000/ساعة ≈ 51 ثانية
        rule.onAllNodesWithText("لاعبين")[0].performClick()
        Thread.sleep(3_000)
    }

    @Test fun startByPriceThenWaitForegroundAlarm() {
        startByPrice()
        Thread.sleep(70_000) // يمر وقت المنبّه والتطبيق ظاهر
        // إن انهار التطبيق فهذا يرمي استثناءً
        rule.onAllNodesWithText("إسكات")[0].performClick()
    }

    @Test fun startByPriceThenWaitBackgroundAlarm() {
        startByPrice()
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).pressHome()
        Thread.sleep(75_000) // يمر وقت المنبّه والتطبيق في الخلفية
    }
}
