package com.safesteps.app;

import java.util.List;

final class Boundary {
    enum Zone { WAITING, INSIDE, NEAR, OUTSIDE }
    static final class Point {
        final double lat, lon;
        Point(double lat, double lon) { this.lat = lat; this.lon = lon; }
    }
    static final double METERS_PER_DEGREE = 111195;
    static double delta(double a, double b) { return ((a - b + 540) % 360) - 180; }

    static boolean valid(List<Point> shape) {
        int n = shape.size();
        if (n < 3 || n > 80) return false;
        Point origin = shape.get(0);
        double area = 0;
        for (int i = 0; i < n; i++) {
            Point a = shape.get(i), b = shape.get((i + 1) % n);
            if (!Double.isFinite(a.lat) || !Double.isFinite(a.lon) || Math.abs(a.lat) > 85 || Math.abs(a.lon) > 180) return false;
            if (Math.abs(a.lat - origin.lat) > 1 || Math.abs(delta(a.lon, origin.lon)) > 2) return false;
            if (Math.hypot(x(a, b), y(a, b)) < 2) return false;
            area += x(a, origin) * y(b, origin) - x(b, origin) * y(a, origin);
            for (int j = i + 2; j < n; j++) {
                if (i == 0 && j == n - 1) continue;
                Point c = shape.get(j), d = shape.get((j + 1) % n);
                if (intersects(a, b, c, d)) return false;
            }
        }
        return Math.abs(area) >= 200;
    }
    private static double x(Point p, Point origin) {
        return delta(p.lon, origin.lon) * METERS_PER_DEGREE * Math.cos(Math.toRadians(origin.lat));
    }
    private static double y(Point p, Point origin) { return (p.lat - origin.lat) * METERS_PER_DEGREE; }
    private static double cross(double ax, double ay, double bx, double by) { return ax * by - ay * bx; }
    private static boolean intersects(Point a, Point b, Point c, Point d) {
        double bx=x(b,a), by=y(b,a), cx=x(c,a), cy=y(c,a), dx=x(d,a), dy=y(d,a);
        if (Math.max(0,bx)<Math.min(cx,dx) || Math.max(cx,dx)<Math.min(0,bx)
                || Math.max(0,by)<Math.min(cy,dy) || Math.max(cy,dy)<Math.min(0,by)) return false;
        return cross(bx,by,cx,cy)*cross(bx,by,dx,dy)<=0 &&
                cross(dx-cx,dy-cy,-cx,-cy)*cross(dx-cx,dy-cy,bx-cx,by-cy)<=0;
    }
    static boolean reliableAccuracy(double meters) { return meters>0 && meters<=35; }
    static Zone classify(Point fix, double accuracy, List<Point> polygon) {
        if (polygon.size() < 3 || !reliableAccuracy(accuracy)) return Zone.WAITING;
        boolean inside = false;
        double distance = Double.MAX_VALUE;
        for (int i=0, j=polygon.size()-1; i<polygon.size(); j=i++) {
            double ax=x(polygon.get(j),fix), ay=y(polygon.get(j),fix);
            double bx=x(polygon.get(i),fix), by=y(polygon.get(i),fix);
            if ((ay>0) != (by>0) && (ax + (bx-ax)*(-ay)/(by-ay)) > 0) inside = !inside;
            double dx=bx-ax, dy=by-ay, len=dx*dx+dy*dy;
            double t=len==0 ? 0 : Math.max(0, Math.min(1, -(ax*dx + ay*dy)/len));
            distance=Math.min(distance, Math.hypot(ax+t*dx,ay+t*dy));
        }
        if (distance <= accuracy || (inside && distance <= 15 + accuracy)) return Zone.NEAR;
        return inside ? Zone.INSIDE : Zone.OUTSIDE;
    }

    static final class Tracker {
        Zone stable = Zone.WAITING, candidate = Zone.WAITING;
        int consecutive;
        Zone accept(Zone raw) {
            if (raw == Zone.WAITING) { stable = candidate = raw; consecutive=0; return stable; }
            if (raw != candidate) { candidate=raw; consecutive=0; }
            consecutive++;
            if (consecutive >= (raw == Zone.OUTSIDE ? 3 : 2)) stable=raw;
            // While a transition is unresolved, do not report the old inside reading as current.
            return stable == raw ? stable : Zone.WAITING;
        }
    }
}
