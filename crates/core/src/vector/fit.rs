//! Turning a chain's points into lines and cubic Bézier curves.
//!
//! 1. Corners: points where the outline turns sharply at a small scale and
//!    no further at twice that scale (a curve keeps turning, a corner
//!    doesn't). They are pulled onto the meeting point of the straight runs
//!    either side, which restores the tips that pixel edges round off.
//! 2. Between corners the points are smoothed, which flattens the stairs
//!    of pixel edges.
//! 3. Each run is fitted with as few cubic curves as stay within the
//!    tolerance (least squares with Newton reparametrisation, splitting at
//!    the worst point, as in Schneider's algorithm), keeping the curve
//!    smooth across every split. Curves that are straight become lines.

pub(super) type Point = [f64; 2];

#[derive(Debug, Clone, Copy, PartialEq)]
pub(super) enum Seg {
    Line(Point),
    Cubic(Point, Point, Point),
}

impl Seg {
    pub fn end(self) -> Point {
        match self {
            Seg::Line(p) | Seg::Cubic(_, _, p) => p,
        }
    }
}

/// A fitted chain: where it starts and the segments from there.
#[derive(Debug, Clone, PartialEq)]
pub(super) struct Fitted {
    pub start: Point,
    pub segs: Vec<Seg>,
}

impl Fitted {
    /// The same path walked the other way.
    pub fn reversed(&self) -> Fitted {
        let mut segs = Vec::with_capacity(self.segs.len());
        for (i, seg) in self.segs.iter().enumerate().rev() {
            let from = if i == 0 {
                self.start
            } else {
                self.segs[i - 1].end()
            };
            segs.push(match *seg {
                Seg::Line(_) => Seg::Line(from),
                Seg::Cubic(c1, c2, _) => Seg::Cubic(c2, c1, from),
            });
        }
        Fitted {
            start: self.segs.last().map_or(self.start, |s| s.end()),
            segs,
        }
    }
}

#[derive(Debug, Clone, Copy)]
pub(super) struct FitParams {
    /// Largest distance in pixels between the points and their curve.
    pub tolerance: f64,
    /// Smallest turn, in radians, that can be a corner.
    pub corner_angle: f64,
    /// Rounds of smoothing between corners.
    pub smoothing: usize,
}

/// Scale in pixels at which turns are measured for corners.
const CORNER_SCALE: f64 = 2.2;

/// Fit `points`; for a `closed` chain the last point connects to the first.
/// Open chains keep their two end points exactly.
pub(super) fn fit(points: &[Point], closed: bool, params: FitParams) -> Fitted {
    let n = points.len();
    if n < 2 {
        let p = points.first().copied().unwrap_or([0.0, 0.0]);
        return Fitted {
            start: p,
            segs: Vec::new(),
        };
    }
    if closed && n < 3 {
        return Fitted {
            start: points[0],
            segs: vec![Seg::Line(points[1]), Seg::Line(points[0])],
        };
    }
    let mut points = points.to_vec();
    let corners = corners(&points, closed, params.corner_angle);
    sharpen(&mut points, &corners, closed);

    let mut segs = Vec::new();
    if closed {
        if corners.is_empty() {
            // A smooth ring: smooth it all round, then fit it as two halves
            // joined smoothly at both ends.
            smooth_ring(&mut points, params.smoothing);
            let half = n / 2;
            let tangent_at = |i: usize| {
                let a = points[(i + n - 2) % n];
                let b = points[(i + 2) % n];
                normalize(sub(b, a))
            };
            let (t0, th) = (tangent_at(0), tangent_at(half));
            let first: Vec<Point> = points[..=half].to_vec();
            let mut second: Vec<Point> = points[half..].to_vec();
            second.push(points[0]);
            fit_run(&first, t0, neg(th), params.tolerance, &mut segs);
            fit_run(&second, th, neg(t0), params.tolerance, &mut segs);
            return Fitted {
                start: points[0],
                segs,
            };
        }
        // Start at the first corner and run back round to it.
        let start = corners[0];
        let ring: Vec<Point> = (0..=n).map(|i| points[(start + i) % n]).collect();
        let mut fixed: Vec<usize> = corners.iter().map(|&c| (c + n - start) % n).collect();
        fixed.push(n);
        let mut ring = ring;
        fit_between(&mut ring, &fixed, params, &mut segs);
        return Fitted {
            start: ring[0],
            segs,
        };
    }
    let mut fixed = Vec::with_capacity(corners.len() + 2);
    fixed.push(0);
    fixed.extend(corners.iter().copied().filter(|&c| c > 0 && c < n - 1));
    fixed.push(n - 1);
    fit_between(&mut points, &fixed, params, &mut segs);
    Fitted {
        start: points[0],
        segs,
    }
}

/// Smooth and fit each run of `points` between consecutive `fixed` indices.
fn fit_between(points: &mut [Point], fixed: &[usize], params: FitParams, segs: &mut Vec<Seg>) {
    for pair in fixed.windows(2) {
        let (a, b) = (pair[0], pair[1]);
        let run = &mut points[a..=b];
        smooth_run(run, params.smoothing);
        let t1 = end_tangent(run.iter().copied());
        let t2 = end_tangent(run.iter().rev().copied());
        fit_run(run, t1, t2, params.tolerance, segs);
    }
}

/// The direction a run leaves its first point in: towards the average of
/// the points within a couple of pixels.
fn end_tangent(mut run: impl Iterator<Item = Point>) -> Point {
    let Some(first) = run.next() else {
        return [1.0, 0.0];
    };
    let mut sum = [0.0, 0.0];
    let mut last = first;
    for p in run {
        last = p;
        if dist(p, first) > 2.5 {
            break;
        }
        sum = add(sum, sub(p, first));
    }
    if len(sum) < 1e-9 {
        sum = sub(last, first);
    }
    normalize(sum)
}

fn smooth_run(run: &mut [Point], rounds: usize) {
    let n = run.len();
    if n < 3 {
        return;
    }
    let mut next = run.to_vec();
    for _ in 0..rounds {
        for i in 1..n - 1 {
            next[i] = [
                (run[i - 1][0] + 2.0 * run[i][0] + run[i + 1][0]) / 4.0,
                (run[i - 1][1] + 2.0 * run[i][1] + run[i + 1][1]) / 4.0,
            ];
        }
        run[1..n - 1].copy_from_slice(&next[1..n - 1]);
    }
}

fn smooth_ring(ring: &mut [Point], rounds: usize) {
    let n = ring.len();
    let mut next = ring.to_vec();
    for _ in 0..rounds {
        for i in 0..n {
            let (a, b, c) = (ring[(i + n - 1) % n], ring[i], ring[(i + 1) % n]);
            next[i] = [
                (a[0] + 2.0 * b[0] + c[0]) / 4.0,
                (a[1] + 2.0 * b[1] + c[1]) / 4.0,
            ];
        }
        ring.copy_from_slice(&next);
    }
}

/// The point `scale` pixels away from point `i`, walking in `step`
/// (+1 or -1) direction, if there is one within reach.
fn reach(points: &[Point], closed: bool, i: usize, step: isize, scale: f64) -> Option<usize> {
    let n = points.len() as isize;
    let limit = if closed { n / 2 } else { n };
    let mut j = i as isize;
    for _ in 0..limit {
        j += step;
        if closed {
            j = j.rem_euclid(n);
        } else if j < 0 || j >= n {
            return None;
        }
        if dist(points[j as usize], points[i]) >= scale {
            return Some(j as usize);
        }
    }
    None
}

/// How much the outline turns at point `i`, measured `scale` pixels out.
fn turn(points: &[Point], closed: bool, i: usize, scale: f64) -> Option<f64> {
    let back = reach(points, closed, i, -1, scale)?;
    let ahead = reach(points, closed, i, 1, scale)?;
    let (u, v) = (sub(points[i], points[back]), sub(points[ahead], points[i]));
    Some(cross(u, v).abs().atan2(dot(u, v)))
}

/// Indices of the corners, in order along the chain.
fn corners(points: &[Point], closed: bool, min_angle: f64) -> Vec<usize> {
    if min_angle >= std::f64::consts::PI {
        return Vec::new();
    }
    let mut candidates: Vec<(f64, usize)> = Vec::new();
    for i in 0..points.len() {
        let Some(near) = turn(points, closed, i, CORNER_SCALE) else {
            continue;
        };
        if near < min_angle {
            continue;
        }
        let sharp = match turn(points, closed, i, 2.0 * CORNER_SCALE) {
            Some(far) => far < 1.5 * near,
            None => near > 1.3 * min_angle,
        };
        if sharp {
            candidates.push((near, i));
        }
    }
    candidates.sort_by(|a, b| b.0.total_cmp(&a.0).then(a.1.cmp(&b.1)));
    let mut chosen: Vec<usize> = Vec::new();
    for (_, i) in candidates {
        if chosen
            .iter()
            .all(|&c| dist(points[c], points[i]) >= CORNER_SCALE)
        {
            chosen.push(i);
        }
    }
    chosen.sort_unstable();
    chosen
}

/// Move each corner to where the straight runs before and after it meet.
fn sharpen(points: &mut [Point], corners: &[usize], closed: bool) {
    let n = points.len();
    let original = points.to_vec();
    for &c in corners {
        let side = |step: isize| -> Option<(Point, Point)> {
            let mut members = Vec::new();
            let mut j = c as isize;
            for _ in 0..n {
                j += step;
                if closed {
                    j = j.rem_euclid(n as isize);
                } else if j < 0 || j >= n as isize {
                    break;
                }
                let p = original[j as usize];
                let d = dist(p, original[c]);
                if d > 3.5 || (j as usize != c && corners.contains(&(j as usize))) {
                    break;
                }
                if d >= 0.6 {
                    members.push(p);
                }
            }
            if members.len() < 2 {
                return None;
            }
            line_fit(&members)
        };
        let (Some((p1, d1)), Some((p2, d2))) = (side(-1), side(1)) else {
            continue;
        };
        let denom = cross(d1, d2);
        if denom.abs() < 0.3 {
            continue;
        }
        let t = cross(sub(p2, p1), d2) / denom;
        let meet = add(p1, scale(d1, t));
        if dist(meet, original[c]) < 1.5 {
            points[c] = meet;
        }
    }
}

/// The line through `points` with the least squared distances: a point on
/// it and its unit direction.
fn line_fit(points: &[Point]) -> Option<(Point, Point)> {
    let n = points.len() as f64;
    let mean = points.iter().fold([0.0, 0.0], |s, p| add(s, *p));
    let mean = scale(mean, 1.0 / n);
    let (mut sxx, mut sxy, mut syy) = (0.0, 0.0, 0.0);
    for p in points {
        let d = sub(*p, mean);
        sxx += d[0] * d[0];
        sxy += d[0] * d[1];
        syy += d[1] * d[1];
    }
    let angle = 0.5 * (2.0 * sxy).atan2(sxx - syy);
    if sxx + syy < 1e-12 {
        return None;
    }
    Some((mean, [angle.cos(), angle.sin()]))
}

/// One curve of a run and the points it covers.
struct Piece {
    from: usize,
    to: usize,
    bez: [Point; 4],
}

/// Fit `pts` from end to end. `t1` is the direction leaving the first
/// point, `t2` the direction leaving the last point backwards.
///
/// Splits until every curve is within the tolerance, then merges
/// neighbours wherever a single curve still fits both: splitting at the
/// worst point is rarely where the fewest curves would meet.
fn fit_run(pts: &[Point], t1: Point, t2: Point, tolerance: f64, out: &mut Vec<Seg>) {
    let tol2 = tolerance * tolerance;
    let mut pieces = Vec::new();
    split_fit(pts, 0, pts.len() - 1, t1, t2, tol2, &mut pieces, 0);
    loop {
        let mut merged = false;
        let mut i = 0;
        while i + 1 < pieces.len() {
            let (a, b) = (&pieces[i], &pieces[i + 1]);
            let start = direction(a.bez[0], a.bez[1], a.bez[3]);
            let end = direction(b.bez[3], b.bez[2], b.bez[0]);
            let (bez, error, _) = fit_one(&pts[a.from..=b.to], start, end);
            if error <= tol2 {
                pieces[i] = Piece {
                    from: a.from,
                    to: b.to,
                    bez,
                };
                pieces.remove(i + 1);
                merged = true;
            } else {
                i += 1;
            }
        }
        if !merged {
            break;
        }
    }
    for piece in pieces {
        push(out, &piece.bez, tol2);
    }
}

/// The unit direction from `from` towards `handle`, or towards `other`
/// when the handle is degenerate.
fn direction(from: Point, handle: Point, other: Point) -> Point {
    let d = sub(handle, from);
    if len(d) > 1e-9 {
        normalize(d)
    } else {
        normalize(sub(other, from))
    }
}

#[allow(clippy::too_many_arguments)]
fn split_fit(
    all: &[Point],
    from: usize,
    to: usize,
    t1: Point,
    t2: Point,
    tol2: f64,
    out: &mut Vec<Piece>,
    depth: usize,
) {
    let pts = &all[from..=to];
    let (bez, error, split) = fit_one(pts, t1, t2);
    if error <= tol2 || pts.len() <= 2 || depth > 40 {
        out.push(Piece { from, to, bez });
        return;
    }
    let split = split.clamp(1, pts.len() - 2);
    // The tangent at the split, from points a couple of pixels either
    // side: neighbouring points alone are too noisy for a direction.
    let at = pts[split];
    let back = (0..split)
        .rev()
        .find(|&i| dist(pts[i], at) >= 2.0)
        .unwrap_or(0);
    let ahead = (split + 1..pts.len())
        .find(|&i| dist(pts[i], at) >= 2.0)
        .unwrap_or(pts.len() - 1);
    let mut centre = sub(pts[back], pts[ahead]);
    if len(centre) < 1e-9 {
        centre = sub(pts[0], pts[pts.len() - 1]);
    }
    let centre = normalize(centre);
    split_fit(all, from, from + split, t1, centre, tol2, out, depth + 1);
    split_fit(all, from + split, to, neg(centre), t2, tol2, out, depth + 1);
}

/// The best single curve through `pts` with these end directions: its
/// control points, its largest squared distance from a point, and where.
fn fit_one(pts: &[Point], t1: Point, t2: Point) -> ([Point; 4], f64, usize) {
    let n = pts.len();
    let (first, last) = (pts[0], pts[n - 1]);
    if n == 2 {
        let third = scale(sub(last, first), 1.0 / 3.0);
        return ([first, add(first, third), sub(last, third), last], 0.0, 0);
    }
    let mut u = chord_lengths(pts);
    let mut bez = generate(pts, &u, t1, t2);
    let (mut error, mut split) = max_error(pts, &bez, &u);
    let mut best = (bez, error, split);
    for _ in 0..8 {
        reparametrize(pts, &mut u, &bez);
        bez = generate(pts, &u, t1, t2);
        (error, split) = max_error(pts, &bez, &u);
        if error < best.1 * 0.995 {
            best = (bez, error, split);
        } else {
            if error < best.1 {
                best = (bez, error, split);
            }
            break;
        }
    }
    best
}

/// Add a fitted curve, as a line when it is one.
fn push(out: &mut Vec<Seg>, bez: &[Point; 4], tol2: f64) {
    let [p0, c1, c2, p3] = *bez;
    let chord = sub(p3, p0);
    let length = len(chord);
    let flat = (0.1f64).max(0.2 * tol2.sqrt());
    if length > 1e-9 {
        let dir = scale(chord, 1.0 / length);
        let off = |c: Point| {
            let v = sub(c, p0);
            let along = dot(v, dir);
            cross(dir, v).abs() <= flat && (-flat..=length + flat).contains(&along)
        };
        if off(c1) && off(c2) {
            out.push(Seg::Line(p3));
            return;
        }
    }
    out.push(Seg::Cubic(c1, c2, p3));
}

fn chord_lengths(pts: &[Point]) -> Vec<f64> {
    let mut u = Vec::with_capacity(pts.len());
    u.push(0.0);
    for i in 1..pts.len() {
        u.push(u[i - 1] + dist(pts[i], pts[i - 1]));
    }
    let total = *u.last().unwrap();
    if total > 0.0 {
        for v in &mut u {
            *v /= total;
        }
    }
    u
}

fn bezier(b: &[Point; 4], t: f64) -> Point {
    let mt = 1.0 - t;
    let (a, bb, c, d) = (mt * mt * mt, 3.0 * mt * mt * t, 3.0 * mt * t * t, t * t * t);
    [
        a * b[0][0] + bb * b[1][0] + c * b[2][0] + d * b[3][0],
        a * b[0][1] + bb * b[1][1] + c * b[2][1] + d * b[3][1],
    ]
}

/// The curve between the run's ends with the given end directions whose
/// handle lengths fit the points best at parameters `u`.
fn generate(pts: &[Point], u: &[f64], t1: Point, t2: Point) -> [Point; 4] {
    let (first, last) = (pts[0], *pts.last().unwrap());
    let mut c = [[0.0; 2]; 2];
    let mut x = [0.0; 2];
    for (p, &t) in pts.iter().zip(u) {
        let mt = 1.0 - t;
        let b1 = 3.0 * mt * mt * t;
        let b2 = 3.0 * mt * t * t;
        let a1 = scale(t1, b1);
        let a2 = scale(t2, b2);
        c[0][0] += dot(a1, a1);
        c[0][1] += dot(a1, a2);
        c[1][1] += dot(a2, a2);
        let base = add(scale(first, mt * mt * mt + b1), scale(last, b2 + t * t * t));
        let rest = sub(*p, base);
        x[0] += dot(a1, rest);
        x[1] += dot(a2, rest);
    }
    c[1][0] = c[0][1];
    let det = c[0][0] * c[1][1] - c[0][1] * c[1][0];
    let seg = dist(first, last);
    let (mut alpha1, mut alpha2) = if det.abs() > 1e-12 {
        (
            (x[0] * c[1][1] - x[1] * c[0][1]) / det,
            (c[0][0] * x[1] - c[1][0] * x[0]) / det,
        )
    } else {
        (seg / 3.0, seg / 3.0)
    };
    // Degenerate or wild handles: fall back to a third of the chord.
    let eps = 1e-6 * seg;
    if alpha1 < eps || alpha2 < eps || alpha1 > 2.0 * seg || alpha2 > 2.0 * seg {
        alpha1 = seg / 3.0;
        alpha2 = seg / 3.0;
    }
    [
        first,
        add(first, scale(t1, alpha1)),
        add(last, scale(t2, alpha2)),
        last,
    ]
}

fn max_error(pts: &[Point], bez: &[Point; 4], u: &[f64]) -> (f64, usize) {
    let mut worst = 0.0;
    let mut at = pts.len() / 2;
    for i in 1..pts.len() - 1 {
        let d = sub(bezier(bez, u[i]), pts[i]);
        let e = dot(d, d);
        if e >= worst {
            worst = e;
            at = i;
        }
    }
    (worst, at)
}

/// One Newton step per point towards the parameter of its closest point.
fn reparametrize(pts: &[Point], u: &mut [f64], b: &[Point; 4]) {
    let d1 = [
        scale(sub(b[1], b[0]), 3.0),
        scale(sub(b[2], b[1]), 3.0),
        scale(sub(b[3], b[2]), 3.0),
    ];
    let d2 = [scale(sub(d1[1], d1[0]), 2.0), scale(sub(d1[2], d1[1]), 2.0)];
    for (p, t) in pts.iter().zip(u.iter_mut()) {
        let q = bezier(b, *t);
        let mt = 1.0 - *t;
        let q1 = add(
            add(scale(d1[0], mt * mt), scale(d1[1], 2.0 * mt * *t)),
            scale(d1[2], *t * *t),
        );
        let q2 = add(scale(d2[0], mt), scale(d2[1], *t));
        let diff = sub(q, *p);
        let num = dot(diff, q1);
        let den = dot(q1, q1) + dot(diff, q2);
        if den.abs() > 1e-12 {
            *t = (*t - num / den).clamp(0.0, 1.0);
        }
    }
}

fn add(a: Point, b: Point) -> Point {
    [a[0] + b[0], a[1] + b[1]]
}
fn sub(a: Point, b: Point) -> Point {
    [a[0] - b[0], a[1] - b[1]]
}
fn scale(a: Point, s: f64) -> Point {
    [a[0] * s, a[1] * s]
}
fn neg(a: Point) -> Point {
    [-a[0], -a[1]]
}
fn dot(a: Point, b: Point) -> f64 {
    a[0] * b[0] + a[1] * b[1]
}
fn cross(a: Point, b: Point) -> f64 {
    a[0] * b[1] - a[1] * b[0]
}
fn len(a: Point) -> f64 {
    dot(a, a).sqrt()
}
fn dist(a: Point, b: Point) -> f64 {
    len(sub(a, b))
}
fn normalize(a: Point) -> Point {
    let l = len(a);
    if l < 1e-12 {
        [1.0, 0.0]
    } else {
        scale(a, 1.0 / l)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const PARAMS: FitParams = FitParams {
        tolerance: 0.5,
        corner_angle: 1.0,
        smoothing: 1,
    };

    #[test]
    fn straight_runs_become_lines_and_corners_stay_sharp() {
        // Midpoints of the cracks round a 10×10 square, starting at its
        // top-left corner's neighbour: the corners themselves are cut.
        let mut ring = Vec::new();
        for i in 0..10 {
            ring.push([i as f64 + 0.5, 0.0]);
        }
        for i in 0..10 {
            ring.push([10.0, i as f64 + 0.5]);
        }
        for i in 0..10 {
            ring.push([9.5 - i as f64, 10.0]);
        }
        for i in 0..10 {
            ring.push([0.0, 9.5 - i as f64]);
        }
        let fitted = fit(&ring, true, PARAMS);
        assert_eq!(fitted.segs.len(), 4, "{fitted:?}");
        let mut corners: Vec<Point> = fitted.segs.iter().map(|s| s.end()).collect();
        corners.sort_by(|a, b| a.partial_cmp(b).unwrap());
        for (got, want) in corners
            .iter()
            .zip([[0.0, 0.0], [0.0, 10.0], [10.0, 0.0], [10.0, 10.0]])
        {
            assert!(dist(*got, want) < 0.05, "{got:?} vs {want:?}");
        }
        assert!(fitted.segs.iter().all(|s| matches!(s, Seg::Line(_))));
    }

    #[test]
    fn circles_stay_round() {
        let ring: Vec<Point> = (0..80)
            .map(|i| {
                let a = i as f64 / 80.0 * std::f64::consts::TAU;
                [20.0 + 12.0 * a.cos(), 20.0 + 12.0 * a.sin()]
            })
            .collect();
        let fitted = fit(&ring, true, PARAMS);
        assert!(fitted.segs.len() <= 4, "{fitted:?}");
        for s in &fitted.segs {
            assert!(matches!(s, Seg::Cubic(..)));
            assert!((dist(s.end(), [20.0, 20.0]) - 12.0).abs() < 0.3);
        }
    }

    #[test]
    fn reversing_twice_is_the_identity() {
        let fitted = Fitted {
            start: [0.0, 0.0],
            segs: vec![
                Seg::Line([1.0, 0.0]),
                Seg::Cubic([2.0, 0.0], [3.0, 1.0], [3.0, 2.0]),
            ],
        };
        let back = fitted.reversed();
        assert_eq!(back.start, [3.0, 2.0]);
        assert_eq!(back.segs.last().unwrap().end(), [0.0, 0.0]);
        assert_eq!(back.reversed(), fitted);
    }
}
