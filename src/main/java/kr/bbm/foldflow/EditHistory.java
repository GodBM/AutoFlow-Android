package kr.bbm.foldflow;

import java.util.ArrayDeque;
import java.util.List;

/** Immutable snapshots. The persisted shortcut remains the save point. */
final class EditHistory {
    private final ArrayDeque<List<Workflow.Step>> past = new ArrayDeque<>(), future = new ArrayDeque<>();
    String id;
    List<Workflow.Step> current = List.of();
    void reset(String id, List<Workflow.Step> initial) {
        this.id = id;
        past.clear(); future.clear(); current = List.copyOf(initial);
    }
    boolean canUndo() { return !past.isEmpty(); }
    boolean canRedo() { return !future.isEmpty(); }
    void change(List<Workflow.Step> next) {
        if (current.equals(next)) return;
        past.push(current);
        if (past.size() > 50) past.removeLast();
        future.clear();
        current = List.copyOf(next);
    }
    void undo() { if (canUndo()) { future.push(current); current = past.pop(); } }
    void redo() { if (canRedo()) { past.push(current); current = future.pop(); } }
}
