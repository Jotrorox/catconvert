//! Splitting the picture into regions of one palette colour each.

use std::collections::HashMap;

use super::color::{ALPHA_WEIGHT, CLEAR_BELOW, Lab, distance2, nearest, point};

/// The region id of everything outside the picture.
pub(super) const OUTSIDE: u32 = u32::MAX;

/// Which diagonal of a 2×2 checkerboard is joined into one region.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) enum Diagonal {
    /// Top-left with bottom-right.
    Falling,
    /// Top-right with bottom-left.
    Rising,
}

/// The picture as connected regions of one colour.
#[derive(Debug)]
pub(super) struct Regions {
    pub width: usize,
    pub height: usize,
    /// The region of every pixel, row by row.
    pub map: Vec<u32>,
    /// The palette index of every region; `palette.len()` is see-through.
    pub label: Vec<u16>,
    /// Lattice points (`y * (width + 1) + x`) where two diagonal pixels of
    /// one region meet without a side in common, and which pair it is.
    /// Pixels touching only at a corner are joined where one colour runs
    /// along a one-pixel diagonal, so thin lines don't fall apart.
    pub joined: HashMap<u32, Diagonal>,
}

impl Regions {
    /// The region at (`x`, `y`), or [`OUTSIDE`].
    pub fn at(&self, x: isize, y: isize) -> u32 {
        if x < 0 || y < 0 || x as usize >= self.width || y as usize >= self.height {
            OUTSIDE
        } else {
            self.map[y as usize * self.width + x as usize]
        }
    }
}

struct UnionFind {
    parent: Vec<u32>,
    area: Vec<u32>,
}

impl UnionFind {
    fn new(n: usize) -> Self {
        Self {
            parent: (0..n as u32).collect(),
            area: vec![1; n],
        }
    }

    fn find(&mut self, mut i: u32) -> u32 {
        while self.parent[i as usize] != i {
            let grand = self.parent[self.parent[i as usize] as usize];
            self.parent[i as usize] = grand;
            i = grand;
        }
        i
    }

    /// Merge the set of `from` into the set of `into`, whose root stays.
    fn merge_into(&mut self, from: u32, into: u32) {
        let (a, b) = (self.find(from), self.find(into));
        if a != b {
            self.parent[a as usize] = b;
            self.area[b as usize] += self.area[a as usize];
        }
    }

    fn union(&mut self, a: u32, b: u32) {
        let (a, b) = (self.find(a), self.find(b));
        if a == b {
            return;
        }
        if self.area[a as usize] < self.area[b as usize] {
            self.merge_into(a, b);
        } else {
            self.merge_into(b, a);
        }
    }
}

/// The palette index of every pixel; `palette.len()` for see-through ones.
///
/// See-through competes like a colour, at the distance of the pixel's
/// opacity alone: a faint edge pixel of a shape on nothing is nothing, a
/// faint shadow pixel is the shadow's translucent colour if there is one.
pub(super) fn assign(rgba: &[u8], palette: &[Lab]) -> Vec<u16> {
    let clear = palette.len() as u16;
    // Nearest per cell of 6 bits per colour channel and 3 for opacity,
    // filled in on first use.
    let mut cache = vec![u16::MAX; 1 << 21];
    rgba.as_chunks::<4>()
        .0
        .iter()
        .map(|px| {
            if px[3] < CLEAR_BELOW {
                return clear;
            }
            let key = (usize::from(px[3] >> 5) << 18)
                | (usize::from(px[0] >> 2) << 12)
                | (usize::from(px[1] >> 2) << 6)
                | usize::from(px[2] >> 2);
            if cache[key] == u16::MAX {
                let p = point(px[0], px[1], px[2], px[3]);
                let best = nearest(palette, p);
                let to_clear = p[3] * p[3];
                cache[key] = if palette.is_empty() || to_clear < distance2(palette[best], p) {
                    clear
                } else {
                    best as u16
                };
            }
            cache[key]
        })
        .collect()
}

/// Group pixels into regions and fold specks smaller than `min_area`
/// pixels into the neighbour they blend into best.
pub(super) fn regions(
    labels: &[u16],
    palette: &[Lab],
    width: usize,
    height: usize,
    min_area: u32,
) -> Regions {
    let n = width * height;
    let mut sets = UnionFind::new(n);
    for y in 0..height {
        for x in 0..width {
            let i = y * width + x;
            if x > 0 && labels[i - 1] == labels[i] {
                sets.union(i as u32 - 1, i as u32);
            }
            if y > 0 && labels[i - width] == labels[i] {
                sets.union((i - width) as u32, i as u32);
            }
        }
    }

    // Diagonal joins, on the areas of the side-connected pieces.
    let mut joined = HashMap::new();
    let mut joins = Vec::new();
    for y in 1..height {
        for x in 1..width {
            let tl = (y - 1) * width + x - 1;
            let (tr, bl, br) = (tl + 1, tl + width, tl + width + 1);
            let falling =
                labels[tl] == labels[br] && labels[tl] != labels[tr] && labels[tl] != labels[bl];
            let rising =
                labels[tr] == labels[bl] && labels[tr] != labels[tl] && labels[tr] != labels[br];
            let diagonal = match (falling, rising) {
                (false, false) => continue,
                (true, false) => Diagonal::Falling,
                (false, true) => Diagonal::Rising,
                (true, true) => {
                    // Join the thinner structure: the one in smaller pieces.
                    let mut size = |a: usize, b: usize| {
                        let (ra, rb) = (sets.find(a as u32), sets.find(b as u32));
                        sets.area[ra as usize].min(sets.area[rb as usize])
                    };
                    if size(tl, br) <= size(tr, bl) {
                        Diagonal::Falling
                    } else {
                        Diagonal::Rising
                    }
                }
            };
            joined.insert((y * (width + 1) + x) as u32, diagonal);
            joins.push(match diagonal {
                Diagonal::Falling => (tl, br),
                Diagonal::Rising => (tr, bl),
            });
        }
    }
    for (a, b) in joins {
        sets.union(a as u32, b as u32);
    }

    merge_specks(&mut sets, labels, palette, width, height, min_area);

    let mut id = vec![u32::MAX; n];
    let mut label = Vec::new();
    let mut map = Vec::with_capacity(n);
    for i in 0..n {
        let root = sets.find(i as u32) as usize;
        if id[root] == u32::MAX {
            id[root] = label.len() as u32;
            label.push(labels[root]);
        }
        map.push(id[root]);
    }
    Regions {
        width,
        height,
        map,
        label,
        joined,
    }
}

fn merge_specks(
    sets: &mut UnionFind,
    labels: &[u16],
    palette: &[Lab],
    width: usize,
    height: usize,
    min_area: u32,
) {
    if min_area <= 1 {
        return;
    }
    let n = width * height;
    let clear = palette.len() as u16;
    let colour_gap = |a: u16, b: u16| -> f32 {
        match (a == clear, b == clear) {
            (true, true) => 0.0,
            (false, false) => distance2(palette[a as usize], palette[b as usize]).sqrt(),
            (true, false) => palette[b as usize][3] / ALPHA_WEIGHT,
            (false, true) => palette[a as usize][3] / ALPHA_WEIGHT,
        }
    };
    let mut roots = vec![0u32; n];
    for _ in 0..8 {
        for (i, r) in roots.iter_mut().enumerate() {
            *r = sets.find(i as u32);
        }
        let small = |r: u32, sets: &UnionFind| sets.area[r as usize] < min_area;
        let mut borders: HashMap<(u32, u32), u32> = HashMap::new();
        let mut add = |a: u32, b: u32, sets: &UnionFind| {
            if a != b {
                if small(a, sets) {
                    *borders.entry((a, b)).or_default() += 1;
                }
                if small(b, sets) {
                    *borders.entry((b, a)).or_default() += 1;
                }
            }
        };
        for y in 0..height {
            for x in 0..width {
                let i = y * width + x;
                if x + 1 < width {
                    add(roots[i], roots[i + 1], sets);
                }
                if y + 1 < height {
                    add(roots[i], roots[i + width], sets);
                }
            }
        }
        if borders.is_empty() {
            break;
        }
        let mut by_region: HashMap<u32, Vec<(u32, u32)>> = HashMap::new();
        for ((a, b), count) in borders {
            by_region.entry(a).or_default().push((b, count));
        }
        let mut order: Vec<u32> = by_region.keys().copied().collect();
        order.sort_by_key(|&r| (sets.area[r as usize], r));
        let mut merged = false;
        for r in order {
            let root = sets.find(r);
            if root != r || !small(r, sets) {
                continue;
            }
            let own = labels[r as usize];
            let mut best: Option<(f32, u32)> = None;
            for &(other, count) in &by_region[&r] {
                let other = sets.find(other);
                if other == r {
                    continue;
                }
                let score = count as f32 / (colour_gap(own, labels[other as usize]) + 0.05);
                if best.is_none_or(|(s, o)| score > s || (score == s && other < o)) {
                    best = Some((score, other));
                }
            }
            if let Some((_, into)) = best {
                sets.merge_into(r, into);
                merged = true;
            }
        }
        if !merged {
            break;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn specks_merge_and_diagonals_join() {
        // A one-pixel diagonal line on white, plus a lone speck.
        let (w, h) = (8, 8);
        let mut labels = vec![0u16; w * h];
        for i in 0..6 {
            labels[(i + 1) * w + i + 1] = 1;
        }
        labels[w - 1] = 1;
        let palette = [point(255, 255, 255, 255), point(0, 0, 0, 255)];
        let r = regions(&labels, &palette, w, h, 3);
        // The line holds together (6 px), the speck (1 px) is gone.
        assert_eq!(r.label.len(), 2);
        assert_eq!(r.map[w - 1], r.map[0]);
        assert_eq!(r.map[w + 1], r.map[6 * w + 6]);
        assert_eq!(r.joined.len(), 5);
    }
}
