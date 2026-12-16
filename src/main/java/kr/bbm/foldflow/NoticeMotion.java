package kr.bbm.foldflow;

/** A small downward pull or a horizontal slide can dismiss a transient message. */
final class NoticeMotion {
    enum Axis { NONE, SIDE, DOWN, IGNORE }

    static Axis axis(float dx, float dy, int slop) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) <= slop) return Axis.NONE;
        if (Math.abs(dx) > Math.abs(dy)) return Axis.SIDE;
        return dy > 0 ? Axis.DOWN : Axis.IGNORE;
    }

    static boolean dismiss(Axis axis, float dx, float dy, int width, int height, int slop) {
        if (axis == Axis.SIDE) return Math.abs(dx) >= Math.max(2*slop,Math.min(width*.17f,height*1.15f));
        return axis == Axis.DOWN && dy >= Math.max(2*slop, height*.4f);
    }
}
