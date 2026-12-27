package com.buddyapps.kokerqualizer;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Owns the deck's undo/redo history and the snapshot taken when a drag starts.
 *
 * <p>Every gesture that can be undone (knob drag, tilt seek, deck band drag, morph pad) follows the
 * same two-step shape: {@link #beginDrag(EqStore.EqPreset)} once at the start, then
 * {@link #commitDrag()} when the finger lifts. Keeping the snapshot here means a gesture started in
 * one card and finished in another cannot leave a half-pushed history entry behind.
 */
class MainUndoController {
    private static final int MAX_UNDO = 30;

    private final Deque<EqStore.EqPreset> undoStack = new ArrayDeque<>();
    private final Deque<EqStore.EqPreset> redoStack = new ArrayDeque<>();
    private EqStore.EqPreset dragSnapshot = null;

    /** The preset as it was when the current drag started, or null when nothing is being dragged. */
    EqStore.EqPreset getDragSnapshot() {
        return dragSnapshot;
    }

    boolean isDragging() {
        return dragSnapshot != null;
    }

    /** Take the pre-drag snapshot; a second call during the same gesture is ignored. */
    void beginDrag(EqStore.EqPreset preset) {
        if (preset != null && dragSnapshot == null) {
            dragSnapshot = preset.copy(preset.id, preset.name, preset.builtIn);
        }
    }

    /** Push the pre-drag snapshot onto the undo stack and end the gesture. */
    void commitDrag() {
        if (dragSnapshot == null) return;
        pushSnapshot(dragSnapshot);
        dragSnapshot = null;
    }

    /** Drop the snapshot without recording history (the gesture was abandoned). */
    void clearDrag() {
        dragSnapshot = null;
    }

    /** Record {@code preset} as the state an undo should return to. */
    void pushUndo(EqStore.EqPreset preset) {
        if (preset == null) return;
        pushSnapshot(preset.copy(preset.id, preset.name, preset.builtIn));
    }

    private void pushSnapshot(EqStore.EqPreset snapshot) {
        undoStack.push(snapshot);
        if (undoStack.size() > MAX_UNDO) undoStack.removeLast();
        redoStack.clear();
    }

    boolean canUndo() {
        return !undoStack.isEmpty();
    }

    boolean canRedo() {
        return !redoStack.isEmpty();
    }

    /** Next undo snapshot, or null. Does not pop. */
    EqStore.EqPreset peekUndo() {
        return undoStack.isEmpty() ? null : undoStack.peek();
    }

    /** Next redo snapshot, or null. Does not pop. */
    EqStore.EqPreset peekRedo() {
        return redoStack.isEmpty() ? null : redoStack.peek();
    }

    /** Move {@code current} onto the redo stack and return the state to restore, or null. */
    EqStore.EqPreset undo(EqStore.EqPreset current) {
        if (undoStack.isEmpty()) return null;
        if (current != null) redoStack.push(current.copy(current.id, current.name, current.builtIn));
        return undoStack.pop();
    }

    /** Move {@code current} onto the undo stack and return the state to restore, or null. */
    EqStore.EqPreset redo(EqStore.EqPreset current) {
        if (redoStack.isEmpty()) return null;
        if (current != null) undoStack.push(current.copy(current.id, current.name, current.builtIn));
        return redoStack.pop();
    }

    /** Forget all history, e.g. after switching presets by hand. */
    void clear() {
        undoStack.clear();
        redoStack.clear();
        dragSnapshot = null;
    }
}
