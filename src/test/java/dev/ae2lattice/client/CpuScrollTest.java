package dev.ae2lattice.client;

/** Standalone checks for scrollbar endpoints, rounding and small windows. */
public final class CpuScrollTest {
    public static void main(String[] args) {
        check(CpuScroll.position(0, 8, 140, 15) == 0);
        check(CpuScroll.position(8, 8, 140, 15) == 125);
        check(CpuScroll.index(-100, 8, 140, 15) == 0);
        check(CpuScroll.index(500, 8, 140, 15) == 8);
        for (int i = 0; i <= 8; i++) {
            check(CpuScroll.index(CpuScroll.position(i, 8, 140, 15), 8, 140, 15) == i);
        }
        check(CpuScroll.position(1, 0, 140, 15) == 0);
        check(CpuScroll.index(10, 8, 15, 15) == 0);
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("CPU scrollbar calculation failed");
    }
}
