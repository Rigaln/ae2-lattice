package dev.ae2lattice.client;

/** Converts between a CPU list offset and the scrollbar handle position. */
final class CpuScroll {
    static int position(int index, int hidden, int trackHeight, int handleHeight) {
        int travel = Math.max(0, trackHeight - handleHeight);
        if (hidden <= 0 || travel == 0) return 0;
        return (int) Math.round((double) Math.max(0, Math.min(hidden, index)) * travel / hidden);
    }

    static int index(double position, int hidden, int trackHeight, int handleHeight) {
        int travel = Math.max(0, trackHeight - handleHeight);
        if (hidden <= 0 || travel == 0) return 0;
        return (int) Math.round(Math.max(0, Math.min(travel, position)) * hidden / travel);
    }

    private CpuScroll() {}
}
