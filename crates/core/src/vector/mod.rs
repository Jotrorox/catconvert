//! Tracing pictures into SVG vector graphics, written for CatConvert.
//!
//! 1. **Palette** ([`color`]): the colours the picture is made of, found by
//!    clustering in Oklab. Anti-aliased edge pixels, recognised as mixes of
//!    their neighbours, barely count, so outlines don't add in-between shades.
//! 2. **Regions** ([`regions`]): every pixel takes its nearest palette
//!    colour; connected pixels of one colour form a region, one-pixel
//!    diagonals stay connected, and specks fold into the neighbour they
//!    blend into best.
//! 3. **Boundaries** ([`trace`]): the edges between regions, split into
//!    chains between junctions. Each chain is placed with sub-pixel
//!    precision from the picture's anti-aliasing, then fitted once
//!    ([`fit`]), so neighbouring shapes share exactly the same curve.
//! 4. **SVG** ([`svg`]): regions stacked by nesting depth, one compact
//!    `<path>` per colour and depth.
//!
//! Pictures above [`MAX_PIXELS`] are traced at that size and scaled back up.

mod color;
mod fit;
mod regions;
mod svg;
mod trace;

use std::ffi::OsString;
use std::path::Path;

use crate::{Error, Result};

use color::{Lab, PaletteGoal};
use fit::FitParams;
use trace::Ink;

/// Most pixels traced; bigger pictures are shrunk to this first. Past it,
/// shapes get no better, only the files bigger and the wait longer.
pub const MAX_PIXELS: usize = 4_000_000;

/// Most colours a traced picture can have.
pub const MAX_COLORS: u8 = 64;

/// How a picture is traced.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct VectorOptions {
    /// Exactly this many colours (2 to [`MAX_COLORS`]), or `None` to pick
    /// as many as the picture needs.
    pub colors: Option<u8>,
    /// 0 = simplest shapes and fewest colours, 100 = every detail.
    pub detail: u8,
}

impl Default for VectorOptions {
    fn default() -> Self {
        Self {
            colors: None,
            detail: 60,
        }
    }
}

/// The settings `detail` stands for.
struct Settings {
    goal: PaletteGoal,
    min_area: u32,
    /// Fitting for anti-aliased edges, whose points are already exact.
    fit: FitParams,
    /// Fitting for aliased edges, whose stairs need smoothing away.
    fit_aliased: FitParams,
}

/// Smallest turn that makes a corner: about 54°.
const CORNER_ANGLE: f64 = 0.95;

/// Boundaries between colours closer than this (Oklab) fit more loosely,
/// up to four times the tolerance.
const LOOSE_BELOW: f64 = 0.35;

/// Texture smoothing before the palette is applied: radius in pixels and
/// how different (sRGBA, summed over channels) a neighbour may be.
const SMOOTH_RADIUS: usize = 2;
const SMOOTH_THRESHOLD: i32 = 60;

/// Region colours that close (Oklab) to their palette colour snap to it.
const SNAP: f32 = 0.015;

fn lerp(t: f64, a: f64, b: f64) -> f64 {
    a + (b - a) * t
}

fn settings(options: VectorOptions, pixels: usize) -> Settings {
    let t = f64::from(options.detail.min(100)) / 100.0;
    // Specks are judged relative to the picture's size, from ~0.5 MP up.
    let size = ((pixels as f64).sqrt() / 700.0).max(1.0);
    let min_area = (lerp(t, 30.0, 2.0) * size).round().max(1.0) as u32;
    Settings {
        goal: PaletteGoal {
            colors: options.colors.map(|c| usize::from(c.clamp(2, MAX_COLORS))),
            max_auto: lerp(t, 6.0, 48.0).round() as usize,
            distinct: lerp(t, 0.13, 0.055) as f32,
            min_mass: (pixels as f32 * 0.0004).max(min_area as f32 * 3.0),
        },
        min_area,
        // Tolerances shrink tenfold (anti-aliased) and threefold (aliased)
        // from no detail to full detail: 0.13 px and 0.39 px by default.
        fit: FitParams {
            tolerance: 0.5 * 0.1f64.powf(t),
            corner_angle: CORNER_ANGLE,
            smoothing: 0,
        },
        fit_aliased: FitParams {
            tolerance: 0.8 * 0.3f64.powf(t),
            corner_angle: CORNER_ANGLE,
            smoothing: 2,
        },
    }
}

/// Trace an RGBA picture (8 bits per channel, not premultiplied, row by
/// row) into an SVG document of the same size.
///
/// # Errors
///
/// [`Error::Unsupported`] if the picture is empty or `rgba` doesn't hold
/// `width × height` pixels.
pub fn vectorize(width: u32, height: u32, rgba: &[u8], options: VectorOptions) -> Result<String> {
    let (w, h) = (width as usize, height as usize);
    if w == 0 || h == 0 || rgba.len() != w * h * 4 {
        return Err(Error::unsupported(
            "the picture to trace is empty or incomplete",
        ));
    }
    let shrunk;
    let (tw, th, pixels, unit) = if w * h > MAX_PIXELS {
        let f = (MAX_PIXELS as f64 / (w * h) as f64).sqrt();
        let (sw, sh) = (
            ((w as f64 * f) as usize).max(1),
            ((h as f64 * f) as usize).max(1),
        );
        shrunk = shrink(rgba, w, h, sw, sh);
        (sw, sh, &shrunk[..], w as f64 / sw as f64)
    } else {
        (w, h, rgba, 1.0)
    };
    let svg = trace_pixels(tw, th, pixels, options, unit, width, height);
    Ok(svg)
}

fn trace_pixels(
    w: usize,
    h: usize,
    rgba: &[u8],
    options: VectorOptions,
    unit: f64,
    out_w: u32,
    out_h: u32,
) -> String {
    let settings = settings(options, w * h);
    let lab: Vec<Lab> = rgba
        .as_chunks::<4>()
        .0
        .iter()
        .map(|p| color::point(p[0], p[1], p[2], p[3]))
        .collect();
    let weights = color::sample_weights(rgba, w, h);
    let palette = color::palette(rgba, &lab, &weights, settings.goal);
    // Pixels take their palette colour from a copy with texture and noise
    // smoothed out, so photos split into coherent regions rather than
    // speckle; edges and region colours still come from the original.
    let smoothed = sigma_filter(rgba, w, h, SMOOTH_RADIUS, SMOOTH_THRESHOLD);
    let labels = regions::assign(&smoothed, &palette);
    drop(smoothed);
    let regions = regions::regions(&labels, &palette, w, h, settings.min_area);
    let boundaries = trace::trace(&regions);
    let inks: Vec<Ink> = regions
        .label
        .iter()
        .map(|&l| {
            palette.get(l as usize).map_or(Ink::Clear, |&c| {
                let [r, g, b] = color::to_srgb(c).map(f32::from);
                Ink::Colour([r, g, b, f32::from(color::alpha_of(c))])
            })
        })
        .collect();

    // A boundary between two similar colours barely shows: it can follow
    // the pixels more loosely, which keeps photos' many soft edges small.
    let looseness = |a: u32, b: u32| -> f64 {
        let lab = |r: u32| {
            regions
                .label
                .get(r as usize)
                .and_then(|&l| palette.get(l as usize))
                .copied()
        };
        match (lab(a), lab(b)) {
            (Some(x), Some(y)) => {
                let contrast = f64::from(color::distance2(x, y).sqrt());
                (LOOSE_BELOW / contrast.max(1e-3)).clamp(1.0, 4.0)
            }
            _ => 1.0,
        }
    };
    let looseness = &looseness;

    // Chains are independent: fit them on every core.
    let chains = &boundaries.chains;
    let threads = std::thread::available_parallelism()
        .map_or(1, |n| n.get())
        .min(16);
    let per = chains.len().div_ceil(threads).max(256);
    let fitted: Vec<fit::Fitted> = std::thread::scope(|scope| {
        let workers: Vec<_> = chains
            .chunks(per)
            .map(|part| {
                let (regions, inks, settings) = (&regions, &inks, &settings);
                scope.spawn(move || {
                    part.iter()
                        .map(|chain| {
                            let (points, aliased) = trace::chain_points(chain, regions, rgba, inks);
                            let mut params = if aliased {
                                settings.fit_aliased
                            } else {
                                settings.fit
                            };
                            params.tolerance *= looseness(chain.left, chain.right);
                            fit::fit(&points, chain.closed, params)
                        })
                        .collect::<Vec<_>>()
                })
            })
            .collect();
        workers
            .into_iter()
            .flat_map(|w| w.join().expect("fitting doesn't panic"))
            .collect()
    });

    let colours = region_colours(&regions, &palette, rgba, &weights);
    svg::write(&svg::Drawing {
        width: out_w,
        height: out_h,
        unit,
        boundaries: &boundaries,
        fitted: &fitted,
        colours: &colours,
    })
}

/// The colour each region is drawn in: the mean of its own pixels, with
/// edge mixes barely counting, so shading in photos survives the palette.
/// Means close to the palette colour snap to it, so the regions of one
/// colour in flat artwork stay exactly alike. sRGB and opacity.
fn region_colours(
    regions: &regions::Regions,
    palette: &[Lab],
    rgba: &[u8],
    weights: &[f32],
) -> Vec<Option<[u8; 4]>> {
    let mut sums = vec![[0.0f64; 5]; regions.label.len()];
    for (i, &r) in regions.map.iter().enumerate() {
        let p = &rgba[i * 4..i * 4 + 4];
        // Edge mixes count a little: in photos most pixels look like mixes.
        let w = f64::from(weights[i]).max(0.05);
        let a = f64::from(p[3]) * w;
        let s = &mut sums[r as usize];
        s[0] += f64::from(p[0]) * a;
        s[1] += f64::from(p[1]) * a;
        s[2] += f64::from(p[2]) * a;
        s[3] += a;
        s[4] += w;
    }
    regions
        .label
        .iter()
        .zip(&sums)
        .map(|(&label, s)| {
            let own = *palette.get(label as usize)?;
            if s[3] <= 0.0 {
                let [r, g, b] = color::to_srgb(own);
                return Some([r, g, b, color::alpha_of(own)]);
            }
            let rgb = [0, 1, 2].map(|c| (s[c] / s[3]).round().clamp(0.0, 255.0) as u8);
            let alpha = (s[3] / s[4]).round().clamp(0.0, 255.0) as u8;
            let mean = color::point(rgb[0], rgb[1], rgb[2], alpha);
            let pick = if color::distance2(mean, own) < SNAP * SNAP {
                own
            } else {
                mean
            };
            let [r, g, b] = color::to_srgb(pick);
            // Nearly opaque is opaque: no needless fill-opacity.
            let a = match color::alpha_of(pick) {
                a if a >= 250 => 255,
                a => a,
            };
            Some([r, g, b, a])
        })
        .collect()
}

/// Smooth texture and noise but not edges: each pixel becomes the average
/// of the pixels around it (up to `r` away) whose colour is within
/// `threshold` of its own (sRGB, summed over channels).
fn sigma_filter(rgba: &[u8], w: usize, h: usize, r: usize, threshold: i32) -> Vec<u8> {
    let mut out = rgba.to_vec();
    for y in 0..h {
        for x in 0..w {
            let i = (y * w + x) * 4;
            let c = &rgba[i..i + 4];
            if c[3] < color::CLEAR_BELOW {
                continue;
            }
            let mut s = [0u32; 3];
            let mut n = 0u32;
            for yy in y.saturating_sub(r)..=(y + r).min(h - 1) {
                for xx in x.saturating_sub(r)..=(x + r).min(w - 1) {
                    let j = (yy * w + xx) * 4;
                    let p = &rgba[j..j + 4];
                    let d: i32 = (0..3)
                        .map(|k| (i32::from(p[k]) - i32::from(c[k])).abs())
                        .sum();
                    let d = d + (i32::from(p[3]) - i32::from(c[3])).abs();
                    if d <= threshold && p[3] >= color::CLEAR_BELOW {
                        for k in 0..3 {
                            s[k] += u32::from(p[k]);
                        }
                        n += 1;
                    }
                }
            }
            for k in 0..3 {
                out[i + k] = ((s[k] + n / 2) / n) as u8;
            }
        }
    }
    out
}

/// Shrink by averaging the pixels each target pixel covers, weighting
/// colours by opacity so see-through pixels don't darken edges.
fn shrink(rgba: &[u8], w: usize, h: usize, tw: usize, th: usize) -> Vec<u8> {
    let (fx, fy) = (w as f64 / tw as f64, h as f64 / th as f64);
    let mut out = vec![0u8; tw * th * 4];
    for ty in 0..th {
        let (y0, y1) = (ty as f64 * fy, (ty + 1) as f64 * fy);
        for tx in 0..tw {
            let (x0, x1) = (tx as f64 * fx, (tx + 1) as f64 * fx);
            let mut sum = [0.0f64; 4];
            let mut area = 0.0;
            for y in (y0 as usize)..(y1.ceil() as usize).min(h) {
                let wy = (y1.min(y as f64 + 1.0) - y0.max(y as f64)).max(0.0);
                for x in (x0 as usize)..(x1.ceil() as usize).min(w) {
                    let wx = (x1.min(x as f64 + 1.0) - x0.max(x as f64)).max(0.0);
                    let weight = wx * wy;
                    let p = &rgba[(y * w + x) * 4..][..4];
                    let a = f64::from(p[3]) * weight;
                    sum[0] += f64::from(p[0]) * a;
                    sum[1] += f64::from(p[1]) * a;
                    sum[2] += f64::from(p[2]) * a;
                    sum[3] += a;
                    area += weight;
                }
            }
            let o = &mut out[(ty * tw + tx) * 4..][..4];
            if sum[3] > 0.0 {
                for c in 0..3 {
                    o[c] = (sum[c] / sum[3]).round() as u8;
                }
            }
            o[3] = (sum[3] / area.max(1e-9)).round() as u8;
        }
    }
    out
}

/// Read a binary PAM picture (what ffmpeg's `pam` encoder writes): its
/// size and RGBA pixels.
pub(crate) fn read_pam(data: &[u8]) -> Result<(u32, u32, Vec<u8>)> {
    let bad = || Error::unsupported("the picture to trace isn't a readable PAM file");
    let header_end = data
        .windows(7)
        .position(|w| w == b"ENDHDR\n")
        .ok_or_else(bad)?;
    let header = std::str::from_utf8(&data[..header_end]).map_err(|_| bad())?;
    let mut lines = header.lines();
    if lines.next() != Some("P7") {
        return Err(bad());
    }
    let (mut width, mut height, mut depth, mut maxval) = (0usize, 0usize, 0usize, 0u32);
    for line in lines {
        let mut parts = line.split_whitespace();
        let value = |v: Option<&str>| v.and_then(|v| v.parse().ok()).ok_or_else(bad);
        match parts.next() {
            Some("WIDTH") => width = value(parts.next())?,
            Some("HEIGHT") => height = value(parts.next())?,
            Some("DEPTH") => depth = value(parts.next())?,
            Some("MAXVAL") => maxval = value(parts.next())? as u32,
            _ => {}
        }
    }
    if width == 0 || height == 0 || !(1..=4).contains(&depth) || !(1..=65535).contains(&maxval) {
        return Err(bad());
    }
    let wide = maxval > 255;
    let sample_bytes = if wide { 2 } else { 1 };
    let body = &data[header_end + 7..];
    let samples = width
        .checked_mul(height)
        .and_then(|n| n.checked_mul(depth))
        .ok_or_else(bad)?;
    if body.len() < samples * sample_bytes {
        return Err(bad());
    }
    let sample = |i: usize| -> u8 {
        let v = if wide {
            u32::from(u16::from_be_bytes([body[i * 2], body[i * 2 + 1]]))
        } else {
            u32::from(body[i])
        };
        ((v * 255 + maxval / 2) / maxval) as u8
    };
    let mut rgba = Vec::with_capacity(width * height * 4);
    for p in 0..width * height {
        let s = p * depth;
        let px = match depth {
            1 => {
                let g = sample(s);
                [g, g, g, 255]
            }
            2 => {
                let g = sample(s);
                [g, g, g, sample(s + 1)]
            }
            3 => [sample(s), sample(s + 1), sample(s + 2), 255],
            _ => [sample(s), sample(s + 1), sample(s + 2), sample(s + 3)],
        };
        rgba.extend(px);
    }
    Ok((width as u32, height as u32, rgba))
}

/// Trace the PAM picture `input` into the SVG file `output`, which must
/// not exist yet.
///
/// # Errors
///
/// [`Error::Io`] if a file can't be read or written, [`Error::Unsupported`]
/// if `input` isn't a PAM picture.
pub fn vectorize_file(input: &Path, output: &Path, options: VectorOptions) -> Result<()> {
    let io = |path: &Path| {
        let path = path.to_path_buf();
        move |source| Error::Io { path, source }
    };
    let data = std::fs::read(input).map_err(io(input))?;
    let (width, height, rgba) = read_pam(&data)?;
    let svg = vectorize(width, height, &rgba, options)?;
    use std::io::Write;
    let mut file = std::fs::OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(output)
        .map_err(io(output))?;
    file.write_all(svg.as_bytes()).map_err(io(output))
}

/// The arguments of the built-in step that traces `input` into `output`,
/// as `catconvert vectorize` takes them.
pub(crate) fn step_args(input: &Path, output: &Path, options: VectorOptions) -> Vec<OsString> {
    let colors = options
        .colors
        .map_or_else(|| "auto".to_owned(), |c| c.to_string());
    vec![
        input.into(),
        output.into(),
        "--colors".into(),
        colors.into(),
        "--detail".into(),
        options.detail.to_string().into(),
    ]
}

/// Read the arguments of a step made by [`step_args`].
pub(crate) fn parse_step(args: &[OsString]) -> Option<(&Path, &Path, VectorOptions)> {
    let [input, output, rest @ ..] = args else {
        return None;
    };
    let mut options = VectorOptions::default();
    let mut rest = rest.iter();
    while let Some(flag) = rest.next() {
        let value = rest.next()?.to_str()?;
        match flag.to_str()? {
            "--colors" if value == "auto" => options.colors = None,
            "--colors" => {
                let c: u8 = value.parse().ok()?;
                (2..=MAX_COLORS).contains(&c).then_some(())?;
                options.colors = Some(c);
            }
            "--detail" => {
                let d: u8 = value.parse().ok()?;
                (d <= 100).then_some(())?;
                options.detail = d;
            }
            _ => return None,
        }
    }
    Some((Path::new(input), Path::new(output), options))
}

/// Run a step made by [`step_args`].
pub(crate) fn run_step(args: &[OsString]) -> Result<()> {
    let (input, output, options) =
        parse_step(args).ok_or_else(|| Error::unsupported("malformed tracing step"))?;
    vectorize_file(input, output, options)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn disc(size: usize, clear_background: bool) -> Vec<u8> {
        // A red disc, anti-aliased by 4×4 supersampling, on white or nothing.
        let mut rgba = Vec::with_capacity(size * size * 4);
        let (c, r) = (size as f64 / 2.0, size as f64 * 0.35);
        for y in 0..size {
            for x in 0..size {
                let mut inside = 0.0;
                for sy in 0..4 {
                    for sx in 0..4 {
                        let (px, py) = (
                            x as f64 + (sx as f64 + 0.5) / 4.0,
                            y as f64 + (sy as f64 + 0.5) / 4.0,
                        );
                        if (px - c).hypot(py - c) < r {
                            inside += 1.0 / 16.0;
                        }
                    }
                }
                if clear_background {
                    rgba.extend([220, 20, 20, (inside * 255.0f64).round() as u8]);
                } else {
                    let mix = |a: f64, b: f64| (a * inside + b * (1.0 - inside)).round() as u8;
                    rgba.extend([mix(220.0, 255.0), mix(20.0, 255.0), mix(20.0, 255.0), 255]);
                }
            }
        }
        rgba
    }

    #[test]
    fn traces_a_disc_on_white_as_two_smooth_shapes() {
        let svg = vectorize(64, 64, &disc(64, false), VectorOptions::default()).unwrap();
        assert!(
            svg.starts_with("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"64\" height=\"64\"")
        );
        assert_eq!(svg.matches("<path").count(), 2, "{svg}");
        assert!(svg.contains("fill=\"#fff\""), "{svg}");
        assert!(svg.contains("fill=\"#dc1414\""), "{svg}");
        // The disc is a handful of curves, not a staircase.
        let disc = svg.lines().find(|l| l.contains("#dc1414")).unwrap();
        assert!(disc.matches('c').count() <= 8, "{disc}");
    }

    #[test]
    fn see_through_backgrounds_stay_see_through() {
        let svg = vectorize(48, 48, &disc(48, true), VectorOptions::default()).unwrap();
        assert_eq!(svg.matches("<path").count(), 1, "{svg}");
    }

    #[test]
    fn big_pictures_are_traced_smaller_but_keep_their_size() {
        let (w, h) = (2600, 1600);
        let mut rgba = vec![255u8; w * h * 4];
        for y in 400..1200 {
            for x in 600..2000 {
                rgba[(y * w + x) * 4..][..3].copy_from_slice(&[0, 0, 0]);
            }
        }
        let svg = vectorize(w as u32, h as u32, &rgba, VectorOptions::default()).unwrap();
        assert!(svg.contains("viewBox=\"0 0 2600 1600\""));
        assert_eq!(svg.matches("<path").count(), 2, "{svg}");
    }

    #[test]
    fn reads_pam_and_round_trips_step_arguments() {
        let pam = b"P7\nWIDTH 2\nHEIGHT 1\nDEPTH 3\nMAXVAL 255\nTUPLTYPE RGB\nENDHDR\n\x01\x02\x03\x04\x05\x06";
        let (w, h, rgba) = read_pam(pam).unwrap();
        assert_eq!((w, h), (2, 1));
        assert_eq!(rgba, [1, 2, 3, 255, 4, 5, 6, 255]);
        assert!(read_pam(b"P6\n2 1\n255\n").is_err());

        let options = VectorOptions {
            colors: Some(12),
            detail: 80,
        };
        let args = step_args(Path::new("in.pam"), Path::new("out.svg"), options);
        let (input, output, parsed) = parse_step(&args).unwrap();
        assert_eq!(
            (input, output, parsed),
            (Path::new("in.pam"), Path::new("out.svg"), options)
        );
        let bad = step_args(Path::new("a"), Path::new("b"), VectorOptions::default());
        assert!(parse_step(&bad[..3]).is_none());
    }
}
