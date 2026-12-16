package kr.bbm.foldflow;

/** Pixel tracking for edge drags, with a progress fallback for coordinate-free gestures. */
final class BackMotion {
    enum Target { SYSTEM, PAGE, SELECTION, EDITOR }

    // Top-level tabs are peers. Only a layer above the current tab can consume Back.
    static Target target(boolean pageOpen, boolean selecting, boolean editing) {
        if (pageOpen) return Target.PAGE;
        if (selecting) return Target.SELECTION;
        return editing ? Target.EDITOR : Target.SYSTEM;
    }

    private final float start;
    private final boolean rightEdge;
    private boolean tracking;

    BackMotion(float start, boolean rightEdge) {
        this.start = start;
        this.rightEdge = rightEdge;
    }

    float position(int width, float x, float progress) {
        if (width <= 0) return 0;
        // Both edges reveal the previous page on the left. Only finger travel is mirrored.
        float delta = rightEdge ? start - x : x - start;
        if (Float.isFinite(delta) && delta > 0 && start >= 0 && x >= 0) tracking = true;
        float distance = tracking && Float.isFinite(delta) ? delta : progress * width;
        return Math.max(0, Math.min(width, distance));
    }

    static int duration(int width, float distance) {
        if (width <= 0 || distance == 0) return 0;
        return Math.round(80 + 220 * Math.min(1f, Math.abs(distance) / width));
    }
}
