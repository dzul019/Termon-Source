package com.ilmi.termon.ui.widget;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LogoPieceSplitter {
    private static class Component {
        final int[] coords;
        final float centerX;
        Component(int[] coords, float centerX) {
            this.coords = coords;
            this.centerX = centerX;
        }
    }

    public static Bitmap[] split(Bitmap source) {
        if (source == null) return new Bitmap[0];
        int w = source.getWidth();
        int h = source.getHeight();
        if (w <= 0 || h <= 0) return new Bitmap[]{source};

        int total = w * h;
        int[] pixels = new int[total];
        source.getPixels(pixels, 0, w, 0, 0, w, h);

        boolean[] visited = new boolean[total];
        int[] queue = new int[total];
        List<Component> components = new ArrayList<>();

        for (int idx = 0; idx < total; idx++) {
            if (visited[idx] || !isForeground(pixels[idx])) continue;

            int head = 0;
            int tail = 0;
            queue[tail++] = idx;
            visited[idx] = true;
            long sumX = 0L;

            while (head < tail) {
                int cur = queue[head++];
                int cx = cur % w;
                int cy = cur / w;
                sumX += cx;

                if (cx + 1 < w) {
                    int n = cur + 1;
                    if (!visited[n] && isForeground(pixels[n])) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cx - 1 >= 0) {
                    int n = cur - 1;
                    if (!visited[n] && isForeground(pixels[n])) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cy + 1 < h) {
                    int n = cur + w;
                    if (!visited[n] && isForeground(pixels[n])) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
                if (cy - 1 >= 0) {
                    int n = cur - w;
                    if (!visited[n] && isForeground(pixels[n])) {
                        visited[n] = true;
                        queue[tail++] = n;
                    }
                }
            }

            if (tail >= 40) {
                int[] coords = new int[tail];
                System.arraycopy(queue, 0, coords, 0, tail);
                components.add(new Component(coords, (float) sumX / tail));
            }
        }

        if (components.size() <= 1) {
            return new Bitmap[]{source};
        }

        Collections.sort(components, (a, b) -> Float.compare(a.centerX, b.centerX));

        Bitmap[] pieces = new Bitmap[components.size()];
        for (int i = 0; i < components.size(); i++) {
            int[] out = new int[total];
            int[] coords = components.get(i).coords;
            for (int pos : coords) {
                out[pos] = pixels[pos];
            }
            Bitmap piece = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            piece.setPixels(out, 0, w, 0, 0, w, h);
            pieces[i] = piece;
        }
        return pieces;
    }


    private static boolean isForeground(int argb) {
        return ((argb >>> 24) & 0xFF) > 36;
    }
}
