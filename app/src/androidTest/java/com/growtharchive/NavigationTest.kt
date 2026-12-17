package com.growtharchive

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.growtharchive.app.MainActivity
import com.growtharchive.design.themes
import org.junit.Rule
import org.junit.Test

class NavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun fiveTabsGrowthSubTabsJournalTemplatesAndThemeFromMine() {
        fun tab(name: String) = rule.onNode(hasText(name) and hasClickAction() and isSelectable())
        rule.waitUntil(15_000) { rule.onAllNodesWithText("首页").fetchSemanticsNodes().isNotEmpty() }

        listOf("成长", "AI 助手", "记账", "我的", "首页").forEach { name ->
            tab(name).performClick().assertIsSelected()
        }

        tab("成长").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("展示").fetchSemanticsNodes().isNotEmpty() }
        tab("计划").performClick()
        rule.onNodeWithText("36个10天").assertIsDisplayed()

        tab("日记").performClick()
        rule.onNodeWithContentDescription("新建日记").performClick()
        rule.onNode(hasText("随手记") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        rule.onNodeWithText("使用模板").performClick()
        rule.onNodeWithText("日记模板").assertIsDisplayed()
        rule.onNodeWithText("完成").performClick()

        tab("我的").performClick()
        val themeRow = rule.onNode(hasText("外观主题") and hasClickAction()).performScrollTo()
        val names = themes.map { it.name }
        val initial = themeRow.fetchSemanticsNode().config[SemanticsProperties.Text].first { it.text in names }.text
        try {
            themeRow.performClick()
            rule.onNodeWithText("深夜炭灰").performClick()
            rule.onNodeWithText("完成").performClick()
        } finally {
            if (initial != "深夜炭灰") {
                themeRow.performClick()
                rule.onNodeWithText(initial).performClick()
                rule.onNodeWithText("完成").performClick()
            }
        }
    }
}
