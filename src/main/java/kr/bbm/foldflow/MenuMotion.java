package kr.bbm.foldflow;

/** Ignore small reversals. Reveal controls sooner than they are hidden. */
final class MenuMotion {
    private final int threshold;
    private int distance;
    private boolean collapsed;

    MenuMotion(float density, boolean collapsed) {
        this.threshold = Math.max(2, Math.round(14 * density));
        this.collapsed = collapsed;
    }

    boolean update(int y, int oldY) {
        int delta = y - oldY;
        if (y <= 0) {
            distance = 0;
            collapsed = false;
        } else if (delta != 0) {
            if (Integer.signum(distance) != Integer.signum(delta)) distance = 0;
            distance += delta;
            if (distance >= threshold || distance <= -threshold / 2) {
                collapsed = distance > 0;
                distance = 0;
            }
        }
        return collapsed;
    }

    static float emphasis(int cell, float cursor, boolean selected) {
        return selected ? Math.max(0f, 1f - 2f*Math.abs(cell - cursor)) : 0f;
    }

    // Rotate the same capsule, keeping the glyphs upright. The first and last selections
    // share a centre with the rounded end of the bar, so the rim is uniform around the arc.
    static final int LENGTH_DP = 360, THICKNESS_DP = 68, INSET_DP = 5;
    static float capsuleRadius(int width, int height) {
        return Math.min(width, height) * .5f;
    }

    // The left half includes the rail and the gutter before the detail surface.
    static int libraryWidth(int window, int leftInset, int rail, int gutter) {
        return Math.max(1, window / 2 - leftInset - rail - gutter);
    }

    static boolean rail(int width, int height) {
        return width > height && width >= 600 && height >= 480;
    }
    // Ignore fling rebound and changes to the scroll range when content is remeasured.
    boolean gesture(int y, int oldY, int max, int fingerDelta) {
        if (max <= 0) return update(0, 0);
        int now = Math.max(0, Math.min(max, y));
        int before = Math.max(0, Math.min(max, oldY));
        if (fingerDelta == 0 || (now-before) * (long)fingerDelta >= 0) return collapsed;
        return update(now, before);
    }

    static int width(float density, int available, int gap, float shrink) {
        int minimum = Math.round(250 * density); // five 48dp targets and 5dp padding per side
        int space = available - gap;
        int inset = Math.min(Math.round(24 * density), Math.max(0, space - minimum));
        return Math.max(0, Math.min(space - inset, Math.round((LENGTH_DP - 102f * shrink) * density)));
    }
}
