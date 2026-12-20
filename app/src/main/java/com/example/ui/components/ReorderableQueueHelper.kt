package com.example.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback

class DragReorderController(
  val lazyListState: LazyListState,
  private val getItemIds: () -> List<Long>,
  private val onSwapIds: (fromId: Long, toId: Long) -> Unit,
  private val onDragFinished: (orderedIds: List<Long>) -> Unit,
) {
  var draggedItemId by mutableStateOf<Long?>(null)
    private set

  var draggedOffsetY by mutableFloatStateOf(0f)
    private set

  fun startDrag(itemId: Long) {
    draggedItemId = itemId
    draggedOffsetY = 0f
  }

  fun dragBy(deltaY: Float) {
    val activeId = draggedItemId ?: return
    draggedOffsetY += deltaY

    val visibleItems = lazyListState.layoutInfo.visibleItemsInfo
    val draggedInfo = visibleItems.firstOrNull { it.key == activeId } ?: return
    val reorderableSet = getItemIds().toSet()

    val draggedTop = draggedInfo.offset + draggedOffsetY
    val draggedCenter = draggedTop + draggedInfo.size / 2f

    val target: LazyListItemInfo? =
      if (draggedOffsetY > 0f) {
        visibleItems
          .filter { info ->
            val keyLong = info.key as? Long ?: return@filter false
            keyLong != activeId &&
              keyLong in reorderableSet &&
              info.index > draggedInfo.index
          }
          .firstOrNull { info ->
            draggedCenter > (info.offset + info.size / 2f)
          }
      } else if (draggedOffsetY < 0f) {
        visibleItems
          .filter { info ->
            val keyLong = info.key as? Long ?: return@filter false
            keyLong != activeId &&
              keyLong in reorderableSet &&
              info.index < draggedInfo.index
          }
          .lastOrNull { info ->
            draggedCenter < (info.offset + info.size / 2f)
          }
      } else {
        null
      }

    if (target != null) {
      val targetId = target.key as? Long ?: return
      val offsetCompensation =
        if (target.index > draggedInfo.index) {
          ((target.offset + target.size) - (draggedInfo.offset + draggedInfo.size)).toFloat()
        } else {
          (target.offset - draggedInfo.offset).toFloat()
        }
      onSwapIds(activeId, targetId)
      draggedOffsetY -= offsetCompensation
    }
  }

  fun endDrag() {
    if (draggedItemId != null) {
      draggedItemId = null
      draggedOffsetY = 0f
      onDragFinished(getItemIds())
    }
  }
}

@Composable
fun rememberDragReorderController(
  lazyListState: LazyListState,
  getItemIds: () -> List<Long>,
  onSwapIds: (fromId: Long, toId: Long) -> Unit,
  onDragFinished: (orderedIds: List<Long>) -> Unit,
): DragReorderController {
  return remember(lazyListState) {
    DragReorderController(
      lazyListState = lazyListState,
      getItemIds = getItemIds,
      onSwapIds = onSwapIds,
      onDragFinished = onDragFinished,
    )
  }
}

@Composable
fun Modifier.dragHandleReorder(
  itemId: Long,
  controller: DragReorderController,
  requireLongPress: Boolean = false,
): Modifier {
  val haptic = LocalHapticFeedback.current
  return this.pointerInput(itemId, controller, requireLongPress) {
    if (requireLongPress) {
      detectDragGesturesAfterLongPress(
        onDragStart = {
          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
          controller.startDrag(itemId)
        },
        onDrag = { change, dragAmount ->
          change.consume()
          controller.dragBy(dragAmount.y)
        },
        onDragEnd = { controller.endDrag() },
        onDragCancel = { controller.endDrag() },
      )
    } else {
      detectDragGestures(
        onDragStart = {
          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
          controller.startDrag(itemId)
        },
        onDrag = { change, dragAmount ->
          change.consume()
          controller.dragBy(dragAmount.y)
        },
        onDragEnd = { controller.endDrag() },
        onDragCancel = { controller.endDrag() },
      )
    }
  }
}
