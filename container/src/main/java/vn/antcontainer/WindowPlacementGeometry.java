package vn.antcontainer;

/** Fit a saved rectangle onto the current display after rotation/resolution changes. */
final class WindowPlacementGeometry {
    static int[] fit(int x, int y, int width, int height, int screenWidth, int screenHeight) {
        if (width <= 0 || height <= 0 || screenWidth <= 0 || screenHeight <= 0) return null;
        int w = Math.min(width, screenWidth), h = Math.min(height, screenHeight);
        return new int[]{Math.max(0, Math.min(x, screenWidth - w)),
                Math.max(0, Math.min(y, screenHeight - h)), w, h};
    }
}
