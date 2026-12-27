/*
 * ============================================================================
 * File: FocusRouter.kt
 * Why it exists: Provides rock-solid, generic D-Pad routing across all panels,
 *                drawers, nested horizontal rows, and sub-menus without
 *                hardcoded view names.
 * What it does:
 *   - Strictly traps D-Pad Left/Right/Up/Down boundaries inside active modal
 *     overlays (Quick Settings, App Library, Tile Menu) so focus NEVER escapes
 *     to background apps or the home carousel.
 *   - Manages horizontal row navigation for theme swatches, segmented chips,
 *     and quick action tiles.
 *   - Allows SeekBars to handle Left/Right adjustments natively.
 *   - Automatically directs initial focus into opened panels.
 * ============================================================================
 */
package com.example.ui

import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.SeekBar

object FocusRouter {

    private var lastTopBarFocusedView: java.lang.ref.WeakReference<View>? = null

    // Records the last focused view in top navigation bar before moving into carousel or drawer.
    fun recordTopBarFocus(view: View?) {
        lastTopBarFocusedView = if (view != null) java.lang.ref.WeakReference(view) else null
    }

    // Returns the last known focused top bar view for return navigation.
    fun getLastTopBarFocus(): View? = lastTopBarFocusedView?.get()

    // Finds the first visible, enabled, focusable child inside any view hierarchy dynamically.
    fun findFirstFocusable(root: View?): View? {
        if (root == null || root.visibility != View.VISIBLE || !root.isEnabled) return null
        if (root.isFocusable && root !is ViewGroup) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i)
                val found = findFirstFocusable(child)
                if (found != null) return found
            }
            if (root.isFocusable) return root
        }
        return null
    }

    // Checks dynamically whether targetView resides inside container.
    fun isDescendantOf(targetView: View?, container: ViewGroup?): Boolean {
        if (targetView == null || container == null) return false
        var parent: ViewParent? = targetView.parent
        while (parent != null) {
            if (parent === container) return true
            parent = parent.parent
        }
        return false
    }

    // Discovers dynamically if the currently focused view sits inside an inline horizontal sub-menu/row.
    private fun findHorizontalRowAncestor(view: View?): ViewGroup? {
        var parent: ViewParent? = view?.parent
        while (parent != null) {
            if (parent is ViewGroup && (parent.tag == "horizontal_row" || parent.tag == "inline_sub_menu")) {
                return parent
            }
            parent = parent.parent
        }
        return null
    }

    // Maps D-Pad directional keys to standard Android Focus directions.
    fun mapKeyToDirection(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
        KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
        else -> null
    }

    // Handles D-pad key navigation for modal overlay panels (Quick Settings, App Library, Tile Menu).
    // Traps focus inside the open panel so focus NEVER escapes to background apps or carousel.
    fun handleOverlayKeyEvent(
        event: KeyEvent,
        overlayContainer: ViewGroup
    ): Boolean {
        val direction = mapKeyToDirection(event.keyCode) ?: return false
        val currentFocus = overlayContainer.findFocus()

        // If focus is not currently inside overlayContainer, bring it inside immediately
        if (currentFocus == null || !isDescendantOf(currentFocus, overlayContainer)) {
            val target = findFirstFocusable(overlayContainer)
            if (target != null) {
                target.requestFocus()
                return true
            }
            return true
        }

        // Let horizontal sliders (like SeekBar) consume LEFT/RIGHT adjustments natively
        if (currentFocus is SeekBar && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
            return false
        }

        // Let EditText move cursor internally when text exists, but escape smoothly at text boundaries.
        if (currentFocus is android.widget.EditText && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
            val textLen = currentFocus.text?.length ?: 0
            val selStart = currentFocus.selectionStart
            val selEnd = currentFocus.selectionEnd
            val atLeftEdge = selStart <= 0 && selEnd <= 0
            val atRightEdge = selStart >= textLen && selEnd >= textLen
            if ((direction == View.FOCUS_LEFT && !atLeftEdge) || (direction == View.FOCUS_RIGHT && !atRightEdge)) {
                return false
            }
        }

        if (event.action != KeyEvent.ACTION_DOWN) return true

        // 1. If currently inside a horizontal row/sub-menu, handle LEFT/RIGHT navigation specifically:
        val row = findHorizontalRowAncestor(currentFocus)
        if (row != null && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
            val nextH = FocusFinder.getInstance().findNextFocus(row, currentFocus, direction)
            if (nextH != null && nextH !== currentFocus && isDescendantOf(nextH, row)) {
                nextH.requestFocus(direction)
                return true
            }
            // End of row: trap horizontally so focus doesn't jump erratically across sections
            return true
        }

        // 1b. Generic Up/Down exit callback for expanded inline roll-down sub-menus:
        if (direction == View.FOCUS_UP || direction == View.FOCUS_DOWN) {
            var p: ViewParent? = currentFocus.parent
            while (p != null) {
                if (p is ViewGroup && p.tag == "inline_sub_menu") {
                    val exitHandler = p.getTag(INLINE_EXIT_TAG_ID) as? ((Int) -> Boolean)
                    if (exitHandler != null && exitHandler(direction)) {
                        return true
                    }
                    break
                }
                p = p.parent
            }
        }

        // 2. Normal focus movement within overlayContainer
        val nextFocus = FocusFinder.getInstance().findNextFocus(overlayContainer, currentFocus, direction)

        if (nextFocus != null && nextFocus !== currentFocus && isDescendantOf(nextFocus, overlayContainer)) {
            nextFocus.requestFocus(direction)
            return true
        }

        // 3. Boundary reached inside overlay:
        // Strictly trap so focus NEVER escapes into the background carousel or home screen!
        return true
    }

    // View tag key (distinct resource-safe ID in 0x7F range) used to attach inline sub-menu exit callbacks.
    const val INLINE_EXIT_TAG_ID: Int = 0x7A4F2101
}
