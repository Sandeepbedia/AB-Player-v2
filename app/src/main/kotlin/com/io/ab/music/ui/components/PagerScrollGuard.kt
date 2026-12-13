package com.io.ab.music.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange

/**
 * FIX: The Home / Video / Explore tabs live as pages of one outer
 * `HorizontalPager` (see NavGraph.kt). Several of those pages also contain
 * their own horizontal-scrolling card rows (Home's Recently Played,
 * Explore's row, Video's rows). Because both the page-swipe gesture and the
 * card-row scroll are on the SAME axis, dragging a card row could also
 * partially drag the outer Pager — so scrolling the cards visibly "switched
 * the tab page" underneath them.
 *
 * `PagerScrollGuard.pagerScrollEnabled` is read by NavGraph as the tab
 * Pager's `userScrollEnabled`, and is flipped off for the duration of a
 * touch on any row using [Modifier.guardPagerScroll]. That alone still left
 * a one-frame gap: flipping a boolean read via `userScrollEnabled` only
 * takes effect on Pager's NEXT recomposition, so a fast flick could get one
 * or two pixels of unwanted page-drag in before it kicked in. To close that
 * gap completely, guardPagerScroll ALSO watches the gesture on Compose's
 * Main pointer pass (which runs leaf-to-root, i.e. strictly AFTER the row's
 * own LazyRow/scrollable has already consumed whatever delta it needed) and
 * consumes any horizontal movement still left over, so the outer Pager
 * (further up the tree, processed even later on that same pass) can never
 * see it — no recomposition required, so there's no timing window left.
 */
object PagerScrollGuard {
    var pagerScrollEnabled by mutableStateOf(true)
}

/**
 * FIX (recreated): "recently played / video / explore cards ka up-down page
 * scroll stuck ho jata hai" — the previous version re-decided every single
 * pointer-event frame whether the current micro-movement was "more
 * horizontal than vertical" and consumed it if so. A vertical drag is never
 * perfectly straight — a few early frames of a scroll-down gesture can have
 * a tiny sideways wobble bigger than the (still-small) vertical delta in
 * that same frame — so this intermittently consumed slivers of a genuinely
 * vertical drag, which fought the page's own LazyColumn scroll and made it
 * feel like it stuttered or "stuck" right over these rows.
 *
 * Recreated to decide direction ONCE per gesture, after a real touch-slop of
 * movement, using the *cumulative* drag vector rather than a single frame:
 *  - If the gesture turns out horizontal-dominant → behave as before (flip
 *    the outer tab Pager's userScrollEnabled off for the touch, and swallow
 *    any horizontal leftover so it can't leak into the Pager).
 *  - If it turns out vertical-dominant → do nothing at all: never touches
 *    pagerScrollEnabled and never consumes a single event, so it's
 *    physically impossible for this modifier to affect a vertical scroll.
 */
fun Modifier.guardPagerScroll(): Modifier = composed {
    this.pointerInput(Unit) {
        awaitEachGesture {
            // Observe only — requireUnconsumed = false so we still see the
            // down event even if a sibling gesture detector reacts to it too.
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)

            val slop = viewConfiguration.touchSlop
            var cumulativeDx = 0f
            var cumulativeDy = 0f
            var directionDecided = false
            var isHorizontalDrag = false

            try {
                var pressed = true
                while (pressed) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Main)
                    event.changes.forEach { change ->
                        if (change.pressed) {
                            val (dx, dy) = change.positionChange()
                            if (dx != 0f || dy != 0f) {
                                cumulativeDx += dx
                                cumulativeDy += dy

                                if (!directionDecided &&
                                    (kotlin.math.abs(cumulativeDx) > slop || kotlin.math.abs(cumulativeDy) > slop)
                                ) {
                                    directionDecided = true
                                    isHorizontalDrag = kotlin.math.abs(cumulativeDx) > kotlin.math.abs(cumulativeDy)
                                    if (isHorizontalDrag) PagerScrollGuard.pagerScrollEnabled = false
                                }

                                if (isHorizontalDrag && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                                    // The row itself (a deeper node) already had
                                    // its turn earlier in this same Main-pass
                                    // dispatch — consuming here only stops it
                                    // from bubbling further up to the tab Pager.
                                    change.consume()
                                }
                            }
                        }
                    }
                    pressed = event.changes.any { it.pressed }
                }
            } finally {
                if (isHorizontalDrag) PagerScrollGuard.pagerScrollEnabled = true
            }
        }
    }
}
