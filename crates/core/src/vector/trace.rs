//! The boundaries between regions, as chains shared by the two regions on
//! either side.
//!
//! Boundaries run along pixel edges ("cracks") between lattice points. A
//! lattice point where three or more regions meet (or two meet
//! checkerboard-wise) is a junction; the cracks between two junctions form
//! one chain. Every chain is smoothed and fitted once, and both regions use
//! the same curves, so neighbours fit together without gaps or overlaps.

use super::regions::{Diagonal, OUTSIDE, Regions};

/// Walking directions on the lattice (y grows downwards).
const EAST: u8 = 0;
const SOUTH: u8 = 1;
const WEST: u8 = 2;
const NORTH: u8 = 3;

/// A boundary between two regions from one junction to another (or all
/// the way round, when `closed`).
#[derive(Debug)]
pub(super) struct Chain {
    /// The region on the left when walking from start to end.
    pub left: u32,
    /// The region on the right.
    pub right: u32,
    /// Lattice points, first to last; for a closed chain the last repeats the first.
    pub verts: Vec<(u32, u32)>,
    /// The direction of each crack, `verts.len() - 1` of them.
    pub dirs: Vec<u8>,
    pub closed: bool,
}

/// A chain walked one way: `chain * 2`, plus one when walked backwards.
pub(super) type Oriented = u32;

/// A closed outline of one region, as chains each walked with the region
/// on their left.
#[derive(Debug)]
pub(super) struct Outline {
    pub region: u32,
    pub chains: Vec<Oriented>,
    /// True for an outer outline, false for the edge of a hole.
    pub outer: bool,
}

#[derive(Debug)]
pub(super) struct Boundaries {
    pub chains: Vec<Chain>,
    pub outlines: Vec<Outline>,
    /// The outline each oriented chain belongs to (none when the region on
    /// its left is outside the picture).
    pub outline_of: Vec<u32>,
}

struct Lattice<'a> {
    regions: &'a Regions,
    w: usize,
    h: usize,
}

impl Lattice<'_> {
    fn vertex(&self, x: usize, y: usize) -> usize {
        y * (self.w + 1) + x
    }

    /// The crack leaving lattice point (`x`, `y`) in direction `dir`, as
    /// (crack id, region on the left, region on the right), if there is one
    /// inside the lattice.
    fn crack(&self, x: usize, y: usize, dir: u8) -> Option<(usize, u32, u32)> {
        let r = |dx: isize, dy: isize| self.regions.at(x as isize + dx, y as isize + dy);
        let horizontal = |hx: usize, hy: usize| hy * self.w + hx;
        let vertical = |vx: usize, vy: usize| self.w * (self.h + 1) + vy * (self.w + 1) + vx;
        match dir {
            EAST if x < self.w => Some((horizontal(x, y), r(0, -1), r(0, 0))),
            SOUTH if y < self.h => Some((vertical(x, y), r(0, 0), r(-1, 0))),
            WEST if x > 0 => Some((horizontal(x - 1, y), r(-1, 0), r(-1, -1))),
            NORTH if y > 0 => Some((vertical(x, y - 1), r(-1, -1), r(0, -1))),
            _ => None,
        }
    }

    /// The boundary crack leaving (`x`, `y`) in `dir`, if it is one.
    fn boundary(&self, x: usize, y: usize, dir: u8) -> Option<(usize, u32, u32)> {
        self.crack(x, y, dir).filter(|&(_, l, r)| l != r)
    }

    fn degree(&self, x: usize, y: usize) -> usize {
        (0..4).filter(|&d| self.boundary(x, y, d).is_some()).count()
    }

    fn step(x: usize, y: usize, dir: u8) -> (usize, usize) {
        match dir {
            EAST => (x + 1, y),
            SOUTH => (x, y + 1),
            WEST => (x - 1, y),
            _ => (x, y - 1),
        }
    }

    /// At a checkerboard lattice point, whether `region`'s two diagonal
    /// pixels are the joined pair (see [`Regions::joined`]).
    fn passes(&self, x: usize, y: usize, region: u32) -> bool {
        let Some(&diagonal) = self.regions.joined.get(&(self.vertex(x, y) as u32)) else {
            return false;
        };
        let r = |dx: isize, dy: isize| self.regions.at(x as isize + dx, y as isize + dy);
        match diagonal {
            Diagonal::Falling => r(-1, -1) == region && r(0, 0) == region,
            Diagonal::Rising => r(0, -1) == region && r(-1, 0) == region,
        }
    }
}

const NO_CHAIN: u32 = u32::MAX;

pub(super) fn trace(regions: &Regions) -> Boundaries {
    let (w, h) = (regions.width, regions.height);
    let lattice = Lattice { regions, w, h };
    let cracks = w * (h + 1) + (w + 1) * h;
    let mut chain_of = vec![NO_CHAIN; cracks];
    let mut chains: Vec<Chain> = Vec::new();
    let mut junction = vec![false; (w + 1) * (h + 1)];
    for y in 0..=h {
        for x in 0..=w {
            let degree = lattice.degree(x, y);
            junction[lattice.vertex(x, y)] = degree > 2;
        }
    }

    let walk = |x0: usize, y0: usize, dir0: u8, chain_of: &mut Vec<u32>, id: u32| -> Chain {
        let (_, left, right) = lattice
            .boundary(x0, y0, dir0)
            .expect("walk starts on a boundary");
        let mut verts = vec![(x0 as u32, y0 as u32)];
        let mut dirs = Vec::new();
        let (mut x, mut y, mut dir) = (x0, y0, dir0);
        loop {
            let (crack, _, _) = lattice
                .boundary(x, y, dir)
                .expect("chains follow boundaries");
            chain_of[crack] = id;
            dirs.push(dir);
            (x, y) = Lattice::step(x, y, dir);
            verts.push((x as u32, y as u32));
            if junction[lattice.vertex(x, y)] || (x, y) == (x0, y0) {
                break;
            }
            // The one other boundary crack at this point, not turning back.
            let back = (dir + 2) % 4;
            dir = (0..4)
                .find(|&d| d != back && lattice.boundary(x, y, d).is_some())
                .expect("a lattice point between two cracks has two");
        }
        let closed = (x, y) == (x0, y0) && !junction[lattice.vertex(x0, y0)];
        Chain {
            left,
            right,
            verts,
            dirs,
            closed,
        }
    };

    for y in 0..=h {
        for x in 0..=w {
            if !junction[lattice.vertex(x, y)] {
                continue;
            }
            for dir in 0..4 {
                if let Some((crack, _, _)) = lattice.boundary(x, y, dir)
                    && chain_of[crack] == NO_CHAIN
                {
                    let id = chains.len() as u32;
                    let chain = walk(x, y, dir, &mut chain_of, id);
                    chains.push(chain);
                }
            }
        }
    }
    // Whatever is left are rings without junctions. Start each at its
    // top-left point, heading east.
    for y in 0..h {
        for x in 0..w {
            if let Some((crack, _, _)) = lattice.boundary(x, y, EAST)
                && chain_of[crack] == NO_CHAIN
            {
                let id = chains.len() as u32;
                let chain = walk(x, y, EAST, &mut chain_of, id);
                chains.push(chain);
            }
        }
    }

    // Outlines: follow chains with one region on the left, turning at each
    // junction to the next chain that keeps it there.
    let mut outline_of = vec![u32::MAX; chains.len() * 2];
    let mut outlines = Vec::new();
    let left_of = |o: Oriented| {
        let c = &chains[(o / 2) as usize];
        if o.is_multiple_of(2) { c.left } else { c.right }
    };
    // The end point and arriving direction of an oriented chain.
    let arrival = |o: Oriented| {
        let c = &chains[(o / 2) as usize];
        if o.is_multiple_of(2) {
            let (x, y) = *c.verts.last().unwrap();
            (x as usize, y as usize, *c.dirs.last().unwrap())
        } else {
            let (x, y) = c.verts[0];
            (x as usize, y as usize, (c.dirs[0] + 2) % 4)
        }
    };
    let leaving = |x: usize, y: usize, dir: u8| -> Oriented {
        let (crack, _, _) = lattice.boundary(x, y, dir).expect("leaving on a boundary");
        let id = chain_of[crack];
        let c = &chains[id as usize];
        let forward = c.verts[0] == (x as u32, y as u32) && c.dirs[0] == dir;
        id * 2 + u32::from(!forward)
    };
    for start in 0..(chains.len() * 2) as Oriented {
        let region = left_of(start);
        if region == OUTSIDE || outline_of[start as usize] != u32::MAX {
            continue;
        }
        let index = outlines.len() as u32;
        let mut members = vec![start];
        outline_of[start as usize] = index;
        if !chains[(start / 2) as usize].closed {
            let mut current = start;
            loop {
                let (x, y, dir) = arrival(current);
                let order = if lattice.passes(x, y, region) {
                    [(dir + 1) % 4, dir, (dir + 3) % 4]
                } else {
                    [(dir + 3) % 4, dir, (dir + 1) % 4]
                };
                let next_dir = order
                    .into_iter()
                    .find(|&d| {
                        lattice
                            .boundary(x, y, d)
                            .is_some_and(|(_, l, _)| l == region)
                    })
                    .expect("an outline continues at every junction");
                let next = leaving(x, y, next_dir);
                if next == start {
                    break;
                }
                debug_assert_eq!(
                    outline_of[next as usize],
                    u32::MAX,
                    "outlines don't overlap"
                );
                outline_of[next as usize] = index;
                members.push(next);
                current = next;
            }
        }
        let area: i64 = members
            .iter()
            .map(|&o| {
                let c = &chains[(o / 2) as usize];
                let twice: i64 = c
                    .verts
                    .windows(2)
                    .map(|p| {
                        i64::from(p[0].0) * i64::from(p[1].1)
                            - i64::from(p[1].0) * i64::from(p[0].1)
                    })
                    .sum();
                if o.is_multiple_of(2) { twice } else { -twice }
            })
            .sum();
        outlines.push(Outline {
            region,
            chains: members,
            // Region on the left with y downwards: outer outlines turn
            // anticlockwise on screen, which is a negative area here.
            outer: area < 0,
        });
    }
    Boundaries {
        chains,
        outlines,
        outline_of,
    }
}

/// How a region's colour reads in a pixel: its palette colour (sRGB and
/// opacity, 0–255 per channel), or see-through.
#[derive(Debug, Clone, Copy)]
pub(super) enum Ink {
    Colour([f32; 4]),
    Clear,
}

/// The points a chain passes through, with the boundary placed between
/// pixels where the picture's own anti-aliasing says it is.
///
/// Every crack contributes its midpoint, moved along the crack's normal by
/// how much of the pixels on either side the colour of one region covers:
/// a pixel 30 % of the way from blue to red is taken as 30 % covered by
/// red. Without anti-aliasing the midpoints stay put, and the smoothing
/// that follows takes the corners off the staircase. Junctions are placed
/// the same way from all the cracks meeting there (see [`junction_point`]),
/// so every chain ending at one ends at the same point.
///
/// Also tells whether the edge is aliased: its pixels are either one
/// colour or the other, with no mixes to place it by.
pub(super) fn chain_points(
    chain: &Chain,
    regions: &Regions,
    rgba: &[u8],
    inks: &[Ink],
) -> (Vec<[f64; 2]>, bool) {
    let mut points = Vec::with_capacity(chain.dirs.len() + 2);
    let (mut measured, mut fractional) = (0usize, 0usize);
    if !chain.closed {
        let (x, y) = chain.verts[0];
        points.push(junction_point(regions, rgba, inks, x as usize, y as usize));
    }
    for (i, &dir) in chain.dirs.iter().enumerate() {
        let (x, y) = chain.verts[i];
        let (mid, normal, offset) = crack_offset(regions, rgba, inks, x as usize, y as usize, dir);
        if let Some(o) = offset {
            measured += 1;
            if o.abs() > 0.06 {
                fractional += 1;
            }
        }
        let offset = offset.unwrap_or(0.0);
        points.push([mid[0] + offset * normal[0], mid[1] + offset * normal[1]]);
    }
    if !chain.closed {
        let (x, y) = *chain.verts.last().unwrap();
        points.push(junction_point(regions, rgba, inks, x as usize, y as usize));
    }
    let aliased = measured >= 4 && fractional * 5 < measured;
    (points, aliased)
}

/// The crack leaving lattice point (`x`, `y`) in `dir`: its midpoint, its
/// unit normal (from the left pixel to the right one) and how far the
/// boundary sits along that normal, if the pixels tell.
fn crack_offset(
    regions: &Regions,
    rgba: &[u8],
    inks: &[Ink],
    x: usize,
    y: usize,
    dir: u8,
) -> ([f64; 2], [f64; 2], Option<f64>) {
    let (x, y) = (x as isize, y as isize);
    // The pixel on the left of the crack (`a`), the step from it to the
    // pixel on the right, and the midpoint.
    let (a, step, mid) = match dir {
        EAST => ((x, y - 1), (0, 1), [x as f64 + 0.5, y as f64]),
        SOUTH => ((x, y), (-1, 0), [x as f64, y as f64 + 0.5]),
        WEST => ((x - 1, y), (0, -1), [x as f64 - 0.5, y as f64]),
        _ => ((x - 1, y - 1), (1, 0), [x as f64, y as f64 - 0.5]),
    };
    let b = (a.0 + step.0, a.1 + step.1);
    let (ra, rb) = (regions.at(a.0, a.1), regions.at(b.0, b.1));
    let offset = edge_offset(regions, rgba, inks, a, step, ra, rb, regions.width);
    (mid, [step.0 as f64, step.1 as f64], offset)
}

/// Where the boundaries meeting at lattice point (`x`, `y`) cross: the
/// point that best agrees with the measured offsets of the cracks there.
/// On the picture's frame it stays on the frame.
fn junction_point(regions: &Regions, rgba: &[u8], inks: &[Ink], x: usize, y: usize) -> [f64; 2] {
    // Least squares for the shift d: n·d = offset for every crack that
    // tells, n·d = 0 for the frame, plus a little pull towards no shift.
    let mut m = [[0.05, 0.0], [0.0, 0.05]];
    let mut v = [0.0, 0.0];
    let mut add = |n: [f64; 2], o: f64, weight: f64| {
        m[0][0] += weight * n[0] * n[0];
        m[0][1] += weight * n[0] * n[1];
        m[1][1] += weight * n[1] * n[1];
        v[0] += weight * n[0] * o;
        v[1] += weight * n[1] * o;
    };
    if x == 0 || x == regions.width {
        add([1.0, 0.0], 0.0, 100.0);
    }
    if y == 0 || y == regions.height {
        add([0.0, 1.0], 0.0, 100.0);
    }
    let lattice = Lattice {
        regions,
        w: regions.width,
        h: regions.height,
    };
    for dir in 0..4 {
        if lattice.boundary(x, y, dir).is_none() {
            continue;
        }
        let (_, normal, offset) = crack_offset(regions, rgba, inks, x, y, dir);
        if let Some(o) = offset {
            add(normal, o, 1.0);
        }
    }
    m[1][0] = m[0][1];
    let det = m[0][0] * m[1][1] - m[0][1] * m[1][0];
    let mut d = [
        (v[0] * m[1][1] - v[1] * m[0][1]) / det,
        (m[0][0] * v[1] - m[1][0] * v[0]) / det,
    ];
    let length = d[0].hypot(d[1]);
    if length > 0.75 {
        d = [d[0] * 0.75 / length, d[1] * 0.75 / length];
    }
    [x as f64 + d[0], y as f64 + d[1]]
}

/// How far (in pixels, towards `b`'s side) region `ra`'s colour reaches
/// past the crack between pixel `a` and the next one along `step`.
#[allow(clippy::too_many_arguments)]
fn edge_offset(
    regions: &Regions,
    rgba: &[u8],
    inks: &[Ink],
    a: (isize, isize),
    step: (isize, isize),
    ra: u32,
    rb: u32,
    w: usize,
) -> Option<f64> {
    if ra == OUTSIDE || rb == OUTSIDE || ra == rb {
        return None;
    }
    let (ia, ib) = (inks[ra as usize], inks[rb as usize]);
    // How much of pixel `p` is `ra`'s colour, from 0 to 1.
    let coverage: Box<dyn Fn(usize) -> f32> = match (ia, ib) {
        (Ink::Colour(ca), Ink::Colour(cb)) => {
            // Mixes are straight lines in premultiplied colour.
            let pre = |c: [f32; 4]| {
                [
                    c[0] * c[3] / 255.0,
                    c[1] * c[3] / 255.0,
                    c[2] * c[3] / 255.0,
                    c[3],
                ]
            };
            let (ca, cb) = (pre(ca), pre(cb));
            let d = [ca[0] - cb[0], ca[1] - cb[1], ca[2] - cb[2], ca[3] - cb[3]];
            let dd = d.iter().map(|v| v * v).sum::<f32>();
            // Too close to tell mixes from noise.
            if dd < 24.0 * 24.0 {
                return None;
            }
            Box::new(move |p| {
                let c = &rgba[p * 4..p * 4 + 4];
                let c = pre([
                    f32::from(c[0]),
                    f32::from(c[1]),
                    f32::from(c[2]),
                    f32::from(c[3]),
                ]);
                let t = (0..4).map(|i| (c[i] - cb[i]) * d[i]).sum::<f32>() / dd;
                t.clamp(0.0, 1.0)
            })
        }
        (Ink::Colour(ca), Ink::Clear) => {
            let full = ca[3].max(1.0);
            Box::new(move |p| (f32::from(rgba[p * 4 + 3]) / full).min(1.0))
        }
        (Ink::Clear, Ink::Colour(cb)) => {
            let full = cb[3].max(1.0);
            Box::new(move |p| 1.0 - (f32::from(rgba[p * 4 + 3]) / full).min(1.0))
        }
        (Ink::Clear, Ink::Clear) => return None,
    };
    let index = |(x, y): (isize, isize)| y as usize * w + x as usize;
    let b = (a.0 + step.0, a.1 + step.1);
    let before = (a.0 - step.0, a.1 - step.1);
    let after = (b.0 + step.0, b.1 + step.1);
    // Two pixels either side, as long as they still belong to these
    // regions: the coverage summed over them is where the edge is.
    let mut sum = f64::from(coverage(index(a))) + f64::from(coverage(index(b)));
    let mut on_a_side = 1.0;
    if regions.at(before.0, before.1) == ra {
        sum += f64::from(coverage(index(before)));
        on_a_side += 1.0;
    }
    if regions.at(after.0, after.1) == rb {
        sum += f64::from(coverage(index(after)));
    }
    Some((sum - on_a_side).clamp(-1.0, 1.0))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::vector::color::point;
    use crate::vector::regions::regions;

    #[test]
    fn a_square_inside_a_frame_has_one_ring_and_two_outlines() {
        let (w, h) = (6, 5);
        let mut labels = vec![0u16; w * h];
        for y in 1..4 {
            for x in 2..5 {
                labels[y * w + x] = 1;
            }
        }
        let palette = [point(255, 255, 255, 255), point(0, 0, 0, 255)];
        let r = regions(&labels, &palette, w, h, 1);
        let b = trace(&r);
        // The square's ring and the picture's frame.
        assert_eq!(b.chains.len(), 2);
        assert!(b.chains.iter().all(|c| c.closed));
        let square = r.map[w + 2];
        let mut outlines: Vec<(u32, bool)> =
            b.outlines.iter().map(|o| (o.region, o.outer)).collect();
        outlines.sort();
        let background = r.map[0];
        let mut expected = vec![(square, true), (background, true), (background, false)];
        expected.sort();
        assert_eq!(outlines, expected);
    }

    #[test]
    fn diagonal_neighbours_share_one_outline() {
        // Two black pixels touching at a corner, inside white.
        let (w, h) = (4, 4);
        let mut labels = vec![0u16; w * h];
        labels[w + 1] = 1;
        labels[2 * w + 2] = 1;
        let palette = [point(255, 255, 255, 255), point(0, 0, 0, 255)];
        let r = regions(&labels, &palette, w, h, 1);
        let b = trace(&r);
        let black = r.map[w + 1];
        let black_outlines: Vec<&Outline> =
            b.outlines.iter().filter(|o| o.region == black).collect();
        assert_eq!(black_outlines.len(), 1);
        assert!(black_outlines[0].outer);
        // White goes round the pair once, plus its frame.
        let white = r.map[0];
        assert_eq!(b.outlines.iter().filter(|o| o.region == white).count(), 2);
    }
}
