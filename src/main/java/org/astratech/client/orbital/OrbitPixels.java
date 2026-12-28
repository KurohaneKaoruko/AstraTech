package org.astratech.client.orbital;

import java.util.Arrays;

/** Software projection onto a small, opaque pixel-art viewport. Positive Z faces the viewer. */
final class OrbitPixels {
    static final int WIDTH = 146, HEIGHT = 116;
    private static final double TAU = 2.0 * Math.PI;
    private static final double CX = (WIDTH - 1) * .5, CY = (HEIGHT - 1) * .5;
    private static final int[] SUN = {0xd64b22, 0xef6923, 0xff9027, 0xffaf35, 0xffca49, 0xffdf72, 0xfff59b};
    private static final int[] RADIUS = {61, 54, 48, 64};
    private static final int[] PERIOD = {492, 427, 353, 697};
    private static final double[] TILT = {-.105, -.725, 1.245, .325};
    private static final double[] FLAT = {.215, .235, .185, .60};
    private static final double[] PHASE = {.32, 2.85, 3.37, 5.85};
    private static final int[] TINT = {0x54dce8, 0x94e784, 0xc1a0ff, 0xbbbdcb};
    private final int[] color = new int[WIDTH * HEIGHT];
    private final float[] depth = new float[color.length];
    private final int[] counts = new int[4];
    private double eyeX, eyeY;

    int[] render(long ticks, float partial, int equator, int inclined, int polar, int unassigned,
                 int selected, int layers) {
        counts[0] = equator;
        counts[1] = inclined;
        counts[2] = polar;
        counts[3] = unassigned;
        double turn = angle(ticks, partial, 1320);
        eyeX = Math.sin(turn) * .043;
        eyeY = Math.cos(turn) * .036;
        Arrays.fill(depth, -1000f);
        stars(ticks, partial);
        solarDisk(ticks, partial);
        if (layers > 0) shell(turn, Math.min(layers, 4));
        for (int plane = 0; plane < 4; plane++) {
            if (plane == 3 && unassigned <= 0) continue;
            orbit(plane, plane == selected, angle(ticks, partial, PERIOD[plane]) + PHASE[plane]);
        }
        return color;
    }

    private static double angle(long ticks, float partial, int period) {
        double phase = (Math.floorMod(ticks, period) + (double) partial) % period;
        return TAU * phase / period;
    }

    private static int noise(int x, int y) {
        int hash = x * 0x6a09e667 + y * 0x3c6ef373;
        hash = (hash ^ hash >>> 16) * 0x45d9f3b;
        return hash ^ hash >>> 16;
    }

    private static int shade(int color, int light) {
        return (((color & 0xff00ff) * light >>> 8) & 0xff00ff) | (((color & 0xff00) * light >>> 8) & 0xff00);
    }

    private void put(int x, int y, double z, int rgb) {
        if (x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT) return;
        int i = y * WIDTH + x;
        if ((float) z < depth[i]) return;
        depth[i] = (float) z;
        color[i] = rgb;
    }

    private void stars(long ticks, float partial) {
        for (int y = 0; y < HEIGHT; y++) {
            int tone = y < 25 ? 0x080e21 : y < 70 ? 0x0c1329 : y < 96 ? 0x0c1125 : 0x080e21;
            Arrays.fill(color, y * WIDTH, (y + 1) * WIDTH, tone);
        }
        double phase = angle(ticks, partial, 110);
        for (int i = 0; i < 181; i++) {
            int h = noise(i, 771);
            int x = Math.floorMod(h, WIDTH), y = Math.floorMod(h >>> 13, HEIGHT);
            int bright = i < 12 ? 200 + (int) (39 * Math.sin(phase + i * 9)) : 54 + (h & 63);
            int tint = i % 7 == 0 ? 0xffd9b3 : 0xb0dfff;
            if (i < 6) {
                put(x + 1, y, -201, 0x36547c);
                put(x - 1, y, -201, 0x36547c);
                put(x, y + 1, -201, 0x36547c);
                put(x, y - 1, -201, 0x36547c);
            }
            put(x, y, -200, shade(tint, bright));
        }
    }

    private void solarDisk(long ticks, float partial) {
        double pulse = angle(ticks, partial, 165);
        int drift = (int) Math.floor(Math.sin(angle(ticks, partial, 720)) * 4);
        for (int y = 31; y <= 84; y++) {
            for (int x = 46; x <= 99; x++) {
                double dx = x - CX, dy = y - CY;
                double r2 = dx * dx + dy * dy;
                if (r2 > 729) continue;
                if (r2 > 289) {
                    int edge = noise(x, y) & 31;
                    int halo = r2 + edge < 344 ? 0x9e4222 : r2 + edge < 410 ? 0x5b2530
                            : r2 + edge < 527 ? 0x321c2d : 0x1e192e;
                    put(x, y, -160, halo);
                    continue;
                }
                double z = Math.sqrt(289 - r2);
                int grain = noise((x + drift) / 2, y / 2) & 3;
                int heat = (int) ((z - dx * .12 - dy * .27) * .21) + grain;
                if ((noise(x + drift, y) & 7) == 0) heat++;
                put(x, y, z, SUN[Math.max(0, Math.min(SUN.length - 1, heat))]);
            }
        }
        // Broken, looping prominences anchored on the solar limb.
        for (int i = 0; i < 7; i++) {
            double a = i * TAU / 7 + .35;
            double ca = Math.cos(a), sa = Math.sin(a);
            double extent = (i % 3 == 0 ? 7 : 4) + Math.sin(pulse + i);
            for (int j = 0; j <= 34; j++) {
                double t = j * Math.PI / 34;
                double radius = 16 + extent * Math.sin(t), side = 3.6 * Math.cos(t) + Math.sin(t * 2 + i);
                int x = (int) Math.round(CX + ca * radius - sa * side);
                int y = (int) Math.round(CY + sa * radius + ca * side);
                put(x, y + 1, -4, 0xce4b28);
                put(x, y, -3, j < 14 ? 0xffac31 : 0xf67224);
            }
        }
    }

    private int screenX(double x, double z) { return (int) Math.round(CX + x + eyeX * z); }
    private int screenY(double y, double z) { return (int) Math.round(CY + y + eyeY * z); }

    private void orbit(int plane, boolean selected, double phase) {
        double ca = Math.cos(TILT[plane]), sa = Math.sin(TILT[plane]);
        int radius = RADIUS[plane], tint = TINT[plane];
        double flat = FLAT[plane], rise = Math.sqrt(1 - flat * flat);
        int count = Math.min(counts[plane], plane == 3 ? 8 : 18);
        int light = plane == 3 ? 100 : selected ? 236 : count == 0 ? 69 : 130;
        int front = shade(tint, light), back = shade(tint, light * 53 / 100);
        int steps = radius * 8;
        for (int i = 0; i < steps; i++) {
            if ((plane == 3 || count == 0 && !selected) && i % 12 >= 6) continue;
            double a = i * TAU / steps;
            double u = radius * Math.cos(a), v = radius * Math.sin(a), z = v * rise;
            int x = screenX(ca * u - sa * v * flat, z);
            int y = screenY(sa * u + ca * v * flat, z);
            if (selected && i % radius == 0) {
                put(x, y - 1, z, tint);
                put(x, y + 1, z, tint);
            }
            put(x, y, z, z < 0 ? back : front);
        }
        for (int i = 0; i < count; i++) {
            double a = phase + i * TAU / count;
            double u = radius * Math.cos(a), v = radius * Math.sin(a), z = v * rise;
            int x = screenX(ca * u - sa * v * flat, z);
            int y = screenY(sa * u + ca * v * flat, z);
            // The foreshortened far panels stay small enough for the solar disk to occult them.
            reflector(x, y, z, tint, selected, plane, count, u / radius);
        }
    }

    private void reflector(int x, int y, double z, int tint, boolean selected, int plane, int count, double turn) {
        int wing = count > 12 ? 2 : z < -10 || count > 6 ? 3 : 4;
        int panel = shade(tint, z < 0 ? 117 : 211);
        int glint = z < 0 ? 0xacc1d7 : 0xeaffff;
        int metal = z < 0 ? 0xae8045 : 0xffc34a;
        double side = plane == 1 ? -.50 : plane == 2 ? .70 : plane == 3 ? .28 : -.14;
        double d = z + 2;
        for (int sign = -1; sign <= 1; sign += 2) {
            for (int j = 1; j <= wing; j++) {
                int a = x + j * sign, b = y + (int) Math.round(j * sign * (side + turn * .22));
                put(a, b - 2, d, 0x0b1426);
                put(a, b + 2, d, 0x0b1426);
                put(a, b - 1, d, j == 1 ? 0x20304a : glint);
                put(a, b, d, j == 1 ? 0xc5ccd9 : panel);
                put(a, b + 1, d, shade(panel, 116));
            }
        }
        put(x, y - 2, d, 0x1b1722);
        put(x, y - 1, d, selected ? 0xfffcaf : glint);
        put(x, y, d, metal);
        put(x, y + 1, d, 0x995030);
        put(x, y + 2, d, 0x1b1722);
    }

    private void shell(double turn, int layers) {
        int meridians = 3 + layers, bands = layers + 2;
        for (int m = 0; m < meridians; m++) {
            double longitude = turn + m * Math.PI / meridians;
            double ca = Math.cos(longitude), sa = Math.sin(longitude);
            for (int i = 0; i < 320; i++) {
                double a = i * TAU / 320, v = 43 * Math.cos(a);
                cagePixel(ca * v, 43 * Math.sin(a), sa * v, i % 40 == 0);
            }
        }
        for (int band = 1; band <= bands; band++) {
            double latitude = Math.PI * band / (bands + 1);
            double radius = 43 * Math.sin(latitude), y = 43 * Math.cos(latitude);
            for (int i = 0; i < 320; i++) {
                double a = turn + i * TAU / 320;
                cagePixel(radius * Math.cos(a), y, radius * Math.sin(a), i % 40 == 0);
            }
        }
    }

    private void cagePixel(double x, double y, double z, boolean joint) {
        double sy = y * .96 - z * .28, sz = z * .96 + y * .28;
        int px = screenX((x * 24 + sy * 7) / 25, sz), py = screenY((sy * 24 - x * 7) / 25, sz);
        // Leave open gaps over the photosphere to show the star through the shell.
        if (Math.abs(px - CX) < 17 && Math.abs(py - CY) < 17 && ((px + py) & 3) != 0) return;
        put(px, py, sz, sz < 0 ? 0x283753 : joint ? 0x9fc6d4 : 0x496781);
    }
}
