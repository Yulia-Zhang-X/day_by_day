package com.growtharchive

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.growtharchive.app.MainActivity
import org.junit.Rule
import org.junit.Test

class JournalCatTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun collapseRecreateAndReactToSavedRecord() {
        fun visible(label: String) = rule.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        rule.waitUntil(15_000) { visible("收起手帐猫") || visible("展开手帐猫") }
        if (visible("展开手帐猫")) rule.onNodeWithContentDescription("展开手帐猫").performClick()
        rule.onNodeWithContentDescription("收起手帐猫").performClick()
        rule.waitUntil { visible("展开手帐猫") }
        rule.activityRule.scenario.recreate()
        rule.waitUntil(10_000) { visible("展开手帐猫") }
        rule.onNodeWithContentDescription("展开手帐猫").performClick()
        rule.onNodeWithContentDescription("搜索").performClick()
        rule.onNodeWithText("取消").performClick()
        rule.onNodeWithContentDescription("新建记录").performClick()
        rule.onNode(hasText("图文记录") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("手帐猫保存测试")
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(10_000) { visible("小猫抬头，点按收起") }
        rule.waitUntil(10_000) { visible("收起手帐猫") }
    }
}
