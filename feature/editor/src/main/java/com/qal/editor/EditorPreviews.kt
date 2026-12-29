@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.qal.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.qal.design.theme.QalTheme
import com.qal.model.EditorTool

@Preview(name = "Editor — dark, sheet closed", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun EditorDarkPreview() {
    QalTheme(darkTheme = true, editor = true) {
        PreviewHost { animated ->
            EditorScreen(
                state = sampleEditorState(),
                onBack = {},
                onToolSelected = {},
                onCloseSheet = {},
                onSheetDrag = {},
                onSheetSettle = {},
                onSelectCaption = {},
                onToggleLeftHanded = {},
                onCaptionTextChange = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

@Preview(name = "Editor — style sheet at half detent", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun EditorSheetPreview() {
    QalTheme(darkTheme = true, editor = true) {
        PreviewHost { animated ->
            EditorScreen(
                state = sampleEditorState().copy(openTool = EditorTool.STYLE, sheetProgress = 0f),
                onBack = {},
                onToolSelected = {},
                onCloseSheet = {},
                onSheetDrag = {},
                onSheetSettle = {},
                onSelectCaption = {},
                onToggleLeftHanded = {},
                onCaptionTextChange = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

@Preview(name = "Editor — left-handed timeline", showBackground = true, widthDp = 412, heightDp = 892)
@Composable
private fun EditorLeftHandedPreview() {
    QalTheme(darkTheme = true, editor = true) {
        PreviewHost { animated ->
            EditorScreen(
                state = sampleEditorState().copy(leftHanded = true, activeCaptionId = "c2"),
                onBack = {},
                onToolSelected = {},
                onCloseSheet = {},
                onSheetDrag = {},
                onSheetSettle = {},
                onSelectCaption = {},
                onToggleLeftHanded = {},
                onCaptionTextChange = {},
                sharedTransitionScope = this,
                animatedVisibilityScope = animated,
            )
        }
    }
}

@Composable
private fun PreviewHost(content: @Composable SharedTransitionScope.(AnimatedVisibilityScope) -> Unit) {
    SharedTransitionLayout {
        AnimatedContent(targetState = true, label = "editor-preview") { _ ->
            content(this@SharedTransitionLayout, this@AnimatedContent)
        }
    }
}
