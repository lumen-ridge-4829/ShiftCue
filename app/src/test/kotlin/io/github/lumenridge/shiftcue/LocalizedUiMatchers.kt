package io.github.lumenridge.shiftcue

import androidx.annotation.StringRes
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText

internal fun AndroidComposeTestRule<*, MainActivity>.uiString(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) activity.getString(id) else activity.getString(id, *args)

internal fun AndroidComposeTestRule<*, MainActivity>.uiText(@StringRes id: Int) =
    onNodeWithText(uiString(id))

internal fun AndroidComposeTestRule<*, MainActivity>.uiDescription(@StringRes id: Int, vararg args: Any) =
    onNodeWithContentDescription(uiString(id, *args))

internal fun AndroidComposeTestRule<*, MainActivity>.awaitUiText(@StringRes id: Int) {
    val text = uiString(id)
    waitUntil(15000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
}

internal fun AndroidComposeTestRule<*, MainActivity>.hasUiText(@StringRes id: Int) =
    hasText(uiString(id))
