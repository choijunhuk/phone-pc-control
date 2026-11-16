package com.phonepc.control;

final class TouchMath {
    private TouchMath() { }
    static int delta(float total) { return Math.max(-1920, Math.min(1920, (int) total)); }
    static float[] normalized(float x, float y, float viewWidth, float viewHeight, float imageWidth, float imageHeight) {
        if (viewWidth <= 0 || viewHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) return null;
        float ratio = Math.min(viewWidth / imageWidth, viewHeight / imageHeight);
        float width = imageWidth * ratio, height = imageHeight * ratio;
        float nx = (x - (viewWidth - width) / 2) / width;
        float ny = (y - (viewHeight - height) / 2) / height;
        return nx < 0 || nx > 1 || ny < 0 || ny > 1 ? null : new float[]{nx, ny};
    }
}
