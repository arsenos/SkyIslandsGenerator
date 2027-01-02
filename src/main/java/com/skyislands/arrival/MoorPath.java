package com.skyislands.arrival;

/**
 * Pull #62: how the empty arrival boat goes to the sky dock once its player has jumped: up over the pipes of the landing tower, around its south side, down beside the
 * dock, a rest, and away. Plain Java, in world blocks. The spot and the way were measured against the files of the lobby, the dock and the hut.
 */
final class MoorPath {

    /** From the middle of the lobby's clock tower; the bow looks east. */
    static final double X = -86.5, Y = 70.5, Z = -53.5;
    /** Seconds: up, around, down, rest, away. */
    static final double UP = 4, AROUND = 18, DOWN = 4, REST = 180, AWAY = 9, ALL = UP + AROUND + DOWN + REST + AWAY;
    private static final double OVER_PLAZA = 38, LAST = 6;

    private final double[][] p;
    private final double fromY, hx, hz;

    /** {@code lobby}: where its middle stands; (x, y, z): the boat now, its bow to (hx, hz); {@code plaza}: the height it jumped to. */
    MoorPath(int[] lobby, double x, double y, double z, double hx, double hz, double plaza) {
        double ax = lobby[0] + X, ay = lobby[1] + Y + LAST, az = lobby[2] + Z, top = Math.max(y, plaza + OVER_PLAZA);
        p = new double[][]{{x, top, z}, {x - 15, top + 2, az + 90}, {ax - 75, ay + 22, az}, {ax, ay, az}};
        fromY = y;
        this.hx = hx;
        this.hz = hz;
    }

    private static double smooth(double t) {
        double u = Math.clamp(t, 0, 1);
        return u * u * (3 - 2 * u);
    }

    /** x, y, z and the way the bow looks (x, z), this many seconds after it left. */
    double[] at(double s) {
        if (s < UP) {
            double u = smooth(s / UP), was = Math.atan2(hz, hx);
            double a = was + Math.IEEEremainder(Math.atan2(p[1][2] - p[0][2], p[1][0] - p[0][0]) - was, 2 * Math.PI) * u;   // the short way round
            return turned(p[0][0], fromY + (p[0][1] - fromY) * u, p[0][2], Math.cos(a), Math.sin(a));
        }
        if (s < UP + AROUND) {
            double u = smooth((s - UP) / AROUND), v = 1 - u;
            double[] c = {v * v * v, 3 * v * v * u, 3 * v * u * u, u * u * u}, d = {-v * v, v * v - 2 * v * u, 2 * v * u - u * u, u * u}, at = new double[3], to = new double[3];
            for (int i = 0; i < 4; i++) for (int k = 0; k < 3; k++) {
                at[k] += c[i] * p[i][k];
                to[k] += d[i] * p[i][k];
            }
            return turned(at[0], at[1], at[2], to[0], to[2]);
        }
        double down = LAST * smooth((s - UP - AROUND) / DOWN), away = 45 * smooth((s - UP - AROUND - DOWN - REST) / AWAY);
        return new double[]{p[3][0], p[3][1] - down + away, p[3][2], 1, 0};
    }

    private static double[] turned(double x, double y, double z, double dx, double dz) {
        double l = Math.hypot(dx, dz);
        return l < 1e-6 ? new double[]{x, y, z, 1, 0} : new double[]{x, y, z, dx / l, dz / l};
    }
}
