//! Colours in Oklab and the palette the picture is reduced to.
//!
//! Oklab is close to perceptually uniform, so plain Euclidean distances
//! there are a good stand-in for how different two colours look, and the
//! mix of two colours lies (nearly) on the straight line between them. Both
//! matter: the palette is clustered with distances, and the boundary
//! positions are read back from how far an edge pixel sits along that line.

/// A colour in Oklab (lightness, then the green–red and blue–yellow axes)
/// followed by its opacity, scaled by [`ALPHA_WEIGHT`].
pub(super) type Lab = [f32; 4];

/// How much opacity counts against colour in distances: fully opaque
/// against fully clear is about as far apart as black from white.
pub(super) const ALPHA_WEIGHT: f32 = 0.8;

/// Pixels below this opacity are see-through.
pub(super) const CLEAR_BELOW: u8 = 12;

/// sRGB channel value to linear light.
fn linear_table() -> &'static [f32; 256] {
    static TABLE: std::sync::OnceLock<[f32; 256]> = std::sync::OnceLock::new();
    TABLE.get_or_init(|| {
        let mut table = [0.0; 256];
        for (i, v) in table.iter_mut().enumerate() {
            let c = i as f32 / 255.0;
            *v = if c <= 0.040_45 {
                c / 12.92
            } else {
                ((c + 0.055) / 1.055).powf(2.4)
            };
        }
        table
    })
}

/// A pixel as a point to cluster: its Oklab colour and weighted opacity.
pub(super) fn point(r: u8, g: u8, b: u8, a: u8) -> Lab {
    let [l, x, y] = oklab(r, g, b);
    [l, x, y, f32::from(a) / 255.0 * ALPHA_WEIGHT]
}

/// The opacity (0–255) of a clustered point.
pub(super) fn alpha_of(c: Lab) -> u8 {
    (c[3] / ALPHA_WEIGHT * 255.0).round().clamp(0.0, 255.0) as u8
}

pub(super) fn oklab(r: u8, g: u8, b: u8) -> [f32; 3] {
    let t = linear_table();
    let (r, g, b) = (t[r as usize], t[g as usize], t[b as usize]);
    let l = (0.412_221_46 * r + 0.536_332_55 * g + 0.051_445_995 * b).cbrt();
    let m = (0.211_903_5 * r + 0.680_699_5 * g + 0.107_396_96 * b).cbrt();
    let s = (0.088_302_46 * r + 0.281_718_85 * g + 0.629_978_7 * b).cbrt();
    [
        0.210_454_26 * l + 0.793_617_8 * m - 0.004_072_047 * s,
        1.977_998_5 * l - 2.428_592_2 * m + 0.450_593_7 * s,
        0.025_904_037 * l + 0.782_771_77 * m - 0.808_675_77 * s,
    ]
}

pub(super) fn to_srgb([lightness, a, b, _]: Lab) -> [u8; 3] {
    let l = (lightness + 0.396_337_78 * a + 0.215_803_76 * b).powi(3);
    let m = (lightness - 0.105_561_346 * a - 0.063_854_17 * b).powi(3);
    let s = (lightness - 0.089_484_18 * a - 1.291_485_5 * b).powi(3);
    let linear = [
        4.076_741_7 * l - 3.307_711_6 * m + 0.230_969_94 * s,
        -1.268_438 * l + 2.609_757_4 * m - 0.341_319_38 * s,
        -0.004_196_086_3 * l - 0.703_418_6 * m + 1.707_614_7 * s,
    ];
    linear.map(|c| {
        let c = c.clamp(0.0, 1.0);
        let v = if c <= 0.003_130_8 {
            c * 12.92
        } else {
            1.055 * c.powf(1.0 / 2.4) - 0.055
        };
        (v * 255.0).round() as u8
    })
}

pub(super) fn distance2(a: Lab, b: Lab) -> f32 {
    let d = [a[0] - b[0], a[1] - b[1], a[2] - b[2], a[3] - b[3]];
    d[0] * d[0] + d[1] * d[1] + d[2] * d[2] + d[3] * d[3]
}

/// How much each pixel says about which colours the picture is made of.
///
/// Anti-aliased edges are mixes of the colours on either side; left in,
/// they pull the palette towards in-between shades that exist only along
/// outlines. A pixel that sits on the line between its two opposite
/// neighbours (left–right, top–bottom or a diagonal), with those two
/// clearly different, is such a mix and barely counts. Renderers mix
/// premultiplied, gamma-encoded sRGB, so that is where the line is drawn;
/// edges into see-through areas are caught the same way.
pub(super) fn sample_weights(rgba: &[u8], width: usize, height: usize) -> Vec<f32> {
    // Neighbours this different (0–255 per channel) have an edge between them.
    const CONTRAST2: f32 = 40.0 * 40.0;
    let px = |i: usize| {
        let p = &rgba[i * 4..i * 4 + 4];
        let a = f32::from(p[3]) / 255.0;
        [
            f32::from(p[0]) * a,
            f32::from(p[1]) * a,
            f32::from(p[2]) * a,
            f32::from(p[3]),
        ]
    };
    let mut weights = vec![1.0f32; width * height];
    for y in 0..height {
        for x in 0..width {
            let i = y * width + x;
            if rgba[i * 4 + 3] < CLEAR_BELOW {
                weights[i] = 0.0;
                continue;
            }
            let p = px(i);
            let mut pairs = [None; 4];
            if x > 0 && x + 1 < width {
                pairs[0] = Some((i - 1, i + 1));
            }
            if y > 0 && y + 1 < height {
                pairs[1] = Some((i - width, i + width));
                if x > 0 && x + 1 < width {
                    pairs[2] = Some((i - width - 1, i + width + 1));
                    pairs[3] = Some((i - width + 1, i + width - 1));
                }
            }
            let blend = pairs.into_iter().flatten().any(|(a, b)| {
                let (pa, pb) = (px(a), px(b));
                let d = [pb[0] - pa[0], pb[1] - pa[1], pb[2] - pa[2], pb[3] - pa[3]];
                let dd = d[0] * d[0] + d[1] * d[1] + d[2] * d[2] + d[3] * d[3];
                if dd < CONTRAST2 {
                    return false;
                }
                let v = [p[0] - pa[0], p[1] - pa[1], p[2] - pa[2], p[3] - pa[3]];
                let t = (v[0] * d[0] + v[1] * d[1] + v[2] * d[2] + v[3] * d[3]) / dd;
                if !(0.1..=0.9).contains(&t) {
                    return false;
                }
                let off = [
                    v[0] - t * d[0],
                    v[1] - t * d[1],
                    v[2] - t * d[2],
                    v[3] - t * d[3],
                ];
                let perp = off[0] * off[0] + off[1] * off[1] + off[2] * off[2] + off[3] * off[3];
                perp < 0.04 * dd
            });
            if blend {
                weights[i] = 0.002;
            }
        }
    }
    weights
}

/// One cell of the colour histogram.
#[derive(Debug, Clone, Copy)]
struct Bin {
    lab: Lab,
    weight: f32,
}

/// Histogram of the opaque pixels over 5 bits per channel, each cell holding
/// the weighted mean of the exact colours that fell into it.
fn histogram(rgba: &[u8], lab: &[Lab], weights: &[f32]) -> Vec<Bin> {
    let mut sums = vec![[0.0f64; 5]; 1 << 18];
    for (i, px) in rgba.as_chunks::<4>().0.iter().enumerate() {
        let w = weights[i];
        if w <= 0.0 {
            continue;
        }
        let key = (usize::from(px[3] >> 5) << 15)
            | (usize::from(px[0] >> 3) << 10)
            | (usize::from(px[1] >> 3) << 5)
            | usize::from(px[2] >> 3);
        let s = &mut sums[key];
        let w = f64::from(w);
        for c in 0..4 {
            s[c] += f64::from(lab[i][c]) * w;
        }
        s[4] += w;
    }
    sums.into_iter()
        .filter(|s| s[4] > 0.0)
        .map(|s| Bin {
            lab: [0, 1, 2, 3].map(|c| (s[c] / s[4]) as f32),
            weight: s[4] as f32,
        })
        .collect()
}

/// How the palette is chosen.
#[derive(Debug, Clone, Copy)]
pub(super) struct PaletteGoal {
    /// Exactly this many colours (fewer if the picture has fewer), or
    /// `None` to pick the count from the picture.
    pub colors: Option<usize>,
    /// Most colours an automatic count may reach.
    pub max_auto: usize,
    /// Colours at least this far apart (Oklab units) count as different.
    pub distinct: f32,
    /// Automatic counts add colours while some palette colour stands for
    /// at least this many pixels' worth of a clearly different one.
    pub min_mass: f32,
}

/// Cluster the picture's colours into a palette.
///
/// Divisive: start from one colour and keep splitting. A cluster that
/// holds pixels clearly different from its centre (a small shape in a
/// colour of its own, say) gets a new centre where those pixels are;
/// otherwise the cluster with the most error is cut along its main axis.
/// After each split a few rounds of k-means settle the centres. An
/// automatic count stops once no cluster holds enough clearly different
/// pixels to matter. Deterministic.
pub(super) fn palette(rgba: &[u8], lab: &[Lab], weights: &[f32], goal: PaletteGoal) -> Vec<Lab> {
    let bins = histogram(rgba, lab, weights);
    if bins.is_empty() {
        return Vec::new();
    }
    let target = goal.colors.unwrap_or(goal.max_auto).max(1);
    let far2 = goal.distinct * goal.distinct;
    let mut centres = vec![mean(&bins, bins.iter().map(|_| true))];
    let mut assignment = vec![0usize; bins.len()];
    while centres.len() < target {
        let stats = cluster_stats(&bins, &assignment, &centres, far2);
        let outliers =
            (0..centres.len()).max_by(|&a, &b| stats[a].far_mass.total_cmp(&stats[b].far_mass));
        let outliers = outliers.filter(|&c| stats[c].far_mass > 0.0);
        if goal.colors.is_none() && outliers.is_none_or(|c| stats[c].far_mass < goal.min_mass) {
            break;
        }
        if let Some(c) = outliers {
            // Seed at the outlying colour that weighs most, by mass and
            // distance; k-means gathers the rest of it.
            let centre = centres[c];
            let seed = bins
                .iter()
                .zip(&assignment)
                .filter(|&(b, &a)| a == c && distance2(b.lab, centre) > far2)
                .max_by(|(x, _), (y, _)| {
                    let score = |b: &Bin| b.weight * distance2(b.lab, centre);
                    score(x).total_cmp(&score(y))
                })
                .map(|(b, _)| b.lab)
                .expect("a cluster with outliers has an outlying bin");
            centres.push(seed);
        } else {
            // The cluster with the most error that holds more than one colour.
            let Some(worst) = (0..centres.len())
                .filter(|&c| stats[c].spread > 1e-6)
                .max_by(|&a, &b| stats[a].sse.total_cmp(&stats[b].sse))
            else {
                break;
            };
            let axis = principal_axis(&bins, &assignment, worst, centres[worst]);
            let centre = centres[worst];
            let side = |b: &Bin| {
                (0..4)
                    .map(|i| (b.lab[i] - centre[i]) * axis[i])
                    .sum::<f32>()
                    > 0.0
            };
            let inside: Vec<bool> = assignment.iter().map(|&a| a == worst).collect();
            let low = mean(&bins, inside.iter().zip(&bins).map(|(&m, b)| m && !side(b)));
            let high = mean(&bins, inside.iter().zip(&bins).map(|(&m, b)| m && side(b)));
            centres[worst] = low;
            centres.push(high);
        }
        lloyd(&bins, &mut centres, &mut assignment, 6);
    }
    lloyd(&bins, &mut centres, &mut assignment, 10);
    // Drop clusters that ended up empty and merge near-duplicates.
    let stats = cluster_stats(&bins, &assignment, &centres, far2);
    let mut kept: Vec<(Lab, f32)> = Vec::new();
    for (c, s) in centres.iter().zip(&stats) {
        if s.weight <= 0.0 {
            continue;
        }
        match kept
            .iter_mut()
            .find(|(k, _)| distance2(*k, *c) < 0.012 * 0.012)
        {
            Some((k, w)) => {
                let t = s.weight / (*w + s.weight);
                *k = [0, 1, 2, 3].map(|i| k[i] + (c[i] - k[i]) * t);
                *w += s.weight;
            }
            None => kept.push((*c, s.weight)),
        }
    }
    // Most common first: the order the regions inherit doesn't matter, but
    // a stable one keeps the output stable.
    kept.sort_by(|a, b| b.1.total_cmp(&a.1));
    kept.into_iter().map(|(c, _)| c).collect()
}

fn mean(bins: &[Bin], members: impl Iterator<Item = bool>) -> Lab {
    let mut s = [0.0f64; 5];
    for (b, m) in bins.iter().zip(members) {
        if m {
            let w = f64::from(b.weight);
            for c in 0..4 {
                s[c] += f64::from(b.lab[c]) * w;
            }
            s[4] += w;
        }
    }
    if s[4] <= 0.0 {
        return [0.0; 4];
    }
    [0, 1, 2, 3].map(|c| (s[c] / s[4]) as f32)
}

#[derive(Debug, Clone, Copy, Default)]
struct ClusterStats {
    weight: f32,
    sse: f32,
    /// Largest distance² of a member from the centre.
    spread: f32,
    /// Weight of the members further than `far` from the centre.
    far_mass: f32,
}

fn cluster_stats(
    bins: &[Bin],
    assignment: &[usize],
    centres: &[Lab],
    far2: f32,
) -> Vec<ClusterStats> {
    let mut stats = vec![ClusterStats::default(); centres.len()];
    for (b, &a) in bins.iter().zip(assignment) {
        let d = distance2(b.lab, centres[a]);
        let s = &mut stats[a];
        s.weight += b.weight;
        s.sse += d * b.weight;
        s.spread = s.spread.max(d);
        if d > far2 {
            s.far_mass += b.weight;
        }
    }
    stats
}

/// Direction along which the members of cluster `c` spread the most (power
/// iteration on their weighted covariance).
fn principal_axis(bins: &[Bin], assignment: &[usize], c: usize, centre: Lab) -> Lab {
    let mut cov = [[0.0f64; 4]; 4];
    for (b, &a) in bins.iter().zip(assignment) {
        if a != c {
            continue;
        }
        let v = [0, 1, 2, 3].map(|i| f64::from(b.lab[i] - centre[i]));
        let w = f64::from(b.weight);
        for i in 0..4 {
            for j in 0..4 {
                cov[i][j] += v[i] * v[j] * w;
            }
        }
    }
    // Start off the lightness axis, the usual main direction.
    let mut axis = [1.0f64, 0.3, 0.2, 0.1];
    for _ in 0..24 {
        let next = [0, 1, 2, 3].map(|i| (0..4).map(|j| cov[i][j] * axis[j]).sum::<f64>());
        let len = next.iter().map(|v| v * v).sum::<f64>().sqrt();
        if len < 1e-30 {
            break;
        }
        axis = next.map(|v| v / len);
    }
    axis.map(|v| v as f32)
}

/// A few rounds of weighted k-means over the histogram.
fn lloyd(bins: &[Bin], centres: &mut [Lab], assignment: &mut [usize], rounds: usize) {
    for _ in 0..rounds {
        let mut changed = false;
        for (b, a) in bins.iter().zip(assignment.iter_mut()) {
            let best = nearest(centres, b.lab);
            if best != *a {
                *a = best;
                changed = true;
            }
        }
        let mut sums = vec![[0.0f64; 5]; centres.len()];
        for (b, &a) in bins.iter().zip(assignment.iter()) {
            let w = f64::from(b.weight);
            let s = &mut sums[a];
            for c in 0..4 {
                s[c] += f64::from(b.lab[c]) * w;
            }
            s[4] += w;
        }
        for (c, s) in centres.iter_mut().zip(&sums) {
            if s[4] > 0.0 {
                *c = [0, 1, 2, 3].map(|i| (s[i] / s[4]) as f32);
            }
        }
        if !changed {
            break;
        }
    }
}

pub(super) fn nearest(centres: &[Lab], lab: Lab) -> usize {
    let mut best = 0;
    let mut best_d = f32::INFINITY;
    for (i, c) in centres.iter().enumerate() {
        let d = distance2(*c, lab);
        if d < best_d {
            best_d = d;
            best = i;
        }
    }
    best
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn oklab_round_trips() {
        for rgb in [
            [0, 0, 0],
            [255, 255, 255],
            [255, 0, 0],
            [12, 200, 77],
            [128, 128, 128],
        ] {
            assert_eq!(to_srgb(point(rgb[0], rgb[1], rgb[2], 255)), rgb);
        }
    }

    #[test]
    fn finds_the_flat_colours_and_ignores_edge_blends() {
        // Red and blue halves with a column of purple mix between them.
        let (w, h) = (20, 10);
        let mut rgba = Vec::new();
        for _ in 0..h {
            for x in 0..w {
                let px = match x {
                    0..10 => [255, 0, 0, 255],
                    10 => [128, 0, 128, 255],
                    _ => [0, 0, 255, 255],
                };
                rgba.extend(px);
            }
        }
        let lab: Vec<Lab> = rgba
            .chunks(4)
            .map(|p| point(p[0], p[1], p[2], p[3]))
            .collect();
        let weights = sample_weights(&rgba, w, h);
        let goal = PaletteGoal {
            colors: None,
            max_auto: 16,
            distinct: 0.1,
            min_mass: 4.0,
        };
        let colors: Vec<[u8; 3]> = palette(&rgba, &lab, &weights, goal)
            .into_iter()
            .map(to_srgb)
            .collect();
        assert_eq!(colors.len(), 2, "{colors:?}");
        assert!(
            colors.contains(&[255, 0, 0]) && colors.contains(&[0, 0, 255]),
            "{colors:?}"
        );
    }
}
