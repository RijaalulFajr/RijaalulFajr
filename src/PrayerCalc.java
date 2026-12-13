package com.rijaalulfajr.app;

import java.util.Calendar;
import java.util.TimeZone;

public final class PrayerCalc {

    public boolean valid;
    public int fajr, sunrise, zuhr, asr, maghrib, isha, ishraq, zStart, zEnd;
    private int[][] seg;

    public static final class Status {
        public double frac;
        public boolean red;
        public int nextIndex;
        public int nextMinute;
    }

    private static int f(double v) {
        return (int) Math.round(v);
    }

    public static PrayerCalc forDay(double lat, double lon, Calendar day, int ishMins, int zawMins, int ghuMins) {
        PrayerCalc p = new PrayerCalc();
        int y = day.get(Calendar.YEAR), m = day.get(Calendar.MONTH), d = day.get(Calendar.DAY_OF_MONTH);
        double R = Math.PI / 180;
        long epochDay = java.time.LocalDate.of(y, m + 1, d).toEpochDay();
        double D = epochDay - 10957.0;
        double M = (357.529 + 0.98560028 * D) * R;
        double q = 280.459 + 0.98564736 * D;
        double L = (q + 1.915 * Math.sin(M) + 0.02 * Math.sin(2 * M)) * R;
        double e = (23.439 - 0.00000036 * D) * R;
        double A = Math.atan2(Math.cos(e) * Math.sin(L), Math.cos(L)) / R;
        double c = Math.asin(Math.sin(e) * Math.sin(L));
        double fl = lat * R;
        Calendar noon = (Calendar) day.clone();
        noon.set(Calendar.HOUR_OF_DAY, 12);
        noon.set(Calendar.MINUTE, 0);
        noon.set(Calendar.SECOND, 0);
        noon.set(Calendar.MILLISECOND, 0);
        TimeZone tz = noon.getTimeZone();
        double tzOffsetMin = -(tz.getOffset(noon.getTimeInMillis()) / 60000.0);
        double N = 720 - 4 * lon - 4 * (((q - A) % 360 + 540) % 360 - 180) - tzOffsetMin;
        double r = N - H(-0.833 * R, fl, c, R);
        double s = N + H(-0.833 * R, fl, c, R);
        double F = N - H(-18 * R, fl, c, R);
        double I = N + H(-18 * R, fl, c, R);
        double S = N + H(Math.atan(1 / (2 + Math.tan(Math.abs(fl - c)))), fl, c, R);
        if (Double.isNaN(r) || Double.isNaN(s) || Double.isNaN(F) || Double.isNaN(I) || Double.isNaN(S)
            || Double.isInfinite(r) || Double.isInfinite(s) || Double.isInfinite(F) || Double.isInfinite(I) || Double.isInfinite(S)) {
            p.valid = false;
            return p;
        }
        p.valid = true;
        p.fajr = f(F);
        p.sunrise = f(r);
        p.ishraq = f(r + ishMins);
        p.zuhr = f(N + 5);
        p.asr = f(S);
        p.maghrib = f(s);
        p.isha = f(I);
        p.zEnd = p.zuhr - 5;
        p.zStart = p.zEnd - zawMins;
        int end = 2;
        p.seg = new int[][]{
            {p.fajr, p.sunrise, end},
            {p.sunrise, p.ishraq, 99},
            {p.ishraq, p.zStart, 0},
            {p.zStart, p.zEnd, 99},
            {p.zEnd, p.asr, end},
            {p.asr, p.maghrib, ghuMins},
            {p.maghrib, p.isha, end},
            {p.isha, p.fajr + 1440, end}
        };
        return p;
    }

    private static double H(double a, double fl, double c, double R) {
        return 4 * Math.acos((Math.sin(a) - Math.sin(fl) * Math.sin(c)) / (Math.cos(fl) * Math.cos(c))) / R;
    }

    public Status status(Calendar now) {
        Status st = new Status();
        double t = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60.0;
        if (t < fajr) t += 1440;
        int[] g = seg[0];
        for (int[] x : seg) {
            if (t >= x[0] && t < x[1]) {
                g = x;
                break;
            }
        }
        st.frac = (t - g[0]) / (g[1] - g[0]);
        st.red = g[1] - t <= g[2];
        int tm = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        // 6 = طلوع آفتاب (فجر اور اشراق کے بیچ)
        int[][] np = {{0, fajr}, {6, sunrise}, {1, ishraq}, {2, zuhr}, {3, asr}, {4, maghrib}, {5, isha}};
        int[] pick = np[0];
        for (int[] x : np) {
            if (x[1] > tm) {
                pick = x;
                break;
            }
        }
        st.nextIndex = pick[0];
        st.nextMinute = pick[1];
        return st;
    }
}
