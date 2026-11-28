package com.coop.racemgr.notify;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders a compact dark-themed PNG lap-time evolution chart for Discord race announcements,
 * showing human drivers and labeling each lap dot with its race position (P1, P2, ...).
 */
public final class LapChartRenderer {
    static {
        System.setProperty("java.awt.headless", "true");
    }

    public record LapPoint(int lap, long timeMillis, Integer position) {}

    public record DriverSeries(String name, List<LapPoint> points) {}

    private static final Color[] PALETTE = {
            new Color(0xe5, 0x39, 0x35),
            new Color(0x1e, 0x88, 0xe5),
            new Color(0x43, 0xa0, 0x47),
            new Color(0xfb, 0x8c, 0x00),
            new Color(0x8e, 0x24, 0xaa),
            new Color(0x00, 0xac, 0xc1),
            new Color(0xd8, 0x1b, 0x60),
            new Color(0x7c, 0xb3, 0x42),
    };

    private static final Color BG = new Color(0x16, 0x1a, 0x20);
    private static final Color GRID = new Color(0x2c, 0x33, 0x3f);
    private static final Color TEXT_MUTED = new Color(0x9e, 0xa7, 0xb3);
    private static final Color TEXT_BRIGHT = new Color(0xf0, 0xf3, 0xf6);

    private LapChartRenderer() {}

    public static byte[] renderPng(List<DriverSeries> seriesList) {
        if (seriesList == null || seriesList.isEmpty()) {
            return null;
        }
        List<DriverSeries> nonEmpty = seriesList.stream()
                .filter(s -> s.points() != null && !s.points().isEmpty())
                .toList();
        if (nonEmpty.isEmpty()) {
            return null;
        }

        try {
            int width = 760;
            int height = 310;
            int padLeft = 72;
            int padRight = 22;
            int padTop = 32;
            int padBottom = 56;

            int minLap = Integer.MAX_VALUE;
            int maxLap = Integer.MIN_VALUE;
            long minTime = Long.MAX_VALUE;
            long maxTime = Long.MIN_VALUE;
            for (DriverSeries s : nonEmpty) {
                for (LapPoint p : s.points()) {
                    minLap = Math.min(minLap, p.lap());
                    maxLap = Math.max(maxLap, p.lap());
                    minTime = Math.min(minTime, p.timeMillis());
                    maxTime = Math.max(maxTime, p.timeMillis());
                }
            }
            long span = Math.max(1L, maxTime - minTime);
            int plotW = width - padLeft - padRight;
            int plotH = height - padTop - padBottom;

            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = img.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                g.setColor(BG);
                g.fillRect(0, 0, width, height);

                Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, 13);
                Font axisFont = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
                Font posFont = new Font(Font.SANS_SERIF, Font.BOLD, 10);

                g.setFont(titleFont);
                g.setColor(TEXT_BRIGHT);
                g.drawString("Human Players — Lap Pace", padLeft, 20);

                // Horizontal gridlines & lap time labels
                g.setFont(axisFont);
                FontMetrics axisFm = g.getFontMetrics();
                for (int i = 0; i <= 4; i++) {
                    double frac = i / 4.0;
                    int y = (int) Math.round(padTop + frac * plotH);
                    g.setColor(GRID);
                    g.drawLine(padLeft, y, width - padRight, y);
                    long t = Math.round(minTime + frac * span);
                    String label = formatLap(t);
                    g.setColor(TEXT_MUTED);
                    g.drawString(label, padLeft - 8 - axisFm.stringWidth(label), y + 4);
                }

                // X-axis lap labels
                List<Integer> lapTicks = new ArrayList<>();
                if (minLap == maxLap) {
                    lapTicks.add(minLap);
                } else {
                    int step = Math.max(1, (maxLap - minLap) / 8);
                    for (int l = minLap; l <= maxLap; l += step) {
                        lapTicks.add(l);
                    }
                    if (lapTicks.get(lapTicks.size() - 1) != maxLap) {
                        lapTicks.add(maxLap);
                    }
                }
                for (int lap : lapTicks) {
                    int x = mapX(lap, minLap, maxLap, padLeft, plotW);
                    String lbl = "L" + lap;
                    g.setColor(TEXT_MUTED);
                    g.drawString(lbl, x - axisFm.stringWidth(lbl) / 2, padTop + plotH + 16);
                }

                // Series lines, dots, and P-labels
                for (int idx = 0; idx < nonEmpty.size(); idx++) {
                    DriverSeries s = nonEmpty.get(idx);
                    Color c = PALETTE[idx % PALETTE.length];
                    g.setColor(c);
                    g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                    List<LapPoint> pts = s.points();
                    for (int i = 1; i < pts.size(); i++) {
                        LapPoint a = pts.get(i - 1);
                        LapPoint b = pts.get(i);
                        int x1 = mapX(a.lap(), minLap, maxLap, padLeft, plotW);
                        int y1 = mapY(a.timeMillis(), minTime, span, padTop, plotH);
                        int x2 = mapX(b.lap(), minLap, maxLap, padLeft, plotW);
                        int y2 = mapY(b.timeMillis(), minTime, span, padTop, plotH);
                        g.drawLine(x1, y1, x2, y2);
                    }

                    g.setFont(posFont);
                    FontMetrics posFm = g.getFontMetrics();
                    for (LapPoint p : pts) {
                        int px = mapX(p.lap(), minLap, maxLap, padLeft, plotW);
                        int py = mapY(p.timeMillis(), minTime, span, padTop, plotH);
                        g.setColor(c);
                        g.fillOval(px - 4, py - 4, 8, 8);
                        if (p.position() != null && p.position() > 0) {
                            String posLabel = "P" + p.position();
                            g.drawString(posLabel, px - posFm.stringWidth(posLabel) / 2, py - 7);
                        }
                    }
                }

                // Legend at bottom
                g.setFont(axisFont);
                int lx = padLeft;
                int ly = height - 14;
                for (int idx = 0; idx < nonEmpty.size(); idx++) {
                    String name = nonEmpty.get(idx).name();
                    Color c = PALETTE[idx % PALETTE.length];
                    int itemW = 14 + axisFm.stringWidth(name) + 14;
                    if (lx + itemW > width - padRight) {
                        break;
                    }
                    g.setColor(c);
                    g.fillOval(lx, ly - 8, 8, 8);
                    g.setColor(TEXT_BRIGHT);
                    g.drawString(name, lx + 12, ly);
                    lx += itemW;
                }
            } finally {
                g.dispose();
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int mapX(int lap, int minLap, int maxLap, int padLeft, int plotW) {
        if (minLap == maxLap) {
            return padLeft + plotW / 2;
        }
        return (int) Math.round(padLeft + ((double) (lap - minLap) / (maxLap - minLap)) * plotW);
    }

    private static int mapY(long time, long minTime, long span, int padTop, int plotH) {
        return (int) Math.round(padTop + ((double) (time - minTime) / span) * plotH);
    }

    private static String formatLap(long ms) {
        return String.format(Locale.ROOT, "%d:%02d.%03d", ms / 60000, (ms / 1000) % 60, ms % 1000);
    }
}
