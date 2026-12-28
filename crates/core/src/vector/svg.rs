//! Writing the fitted outlines as SVG.
//!
//! Regions are stacked rather than cut out: each is drawn as its outer
//! outline only, and whatever lies in its holes is drawn over it later.
//! Shapes then never meet edge to edge on top of the background, so no
//! hairline seams show where renderers anti-alias both sides of an edge.
//! Holes are cut only where something see-through lies in them.
//!
//! The drawing order comes from nesting depth: regions touching the frame
//! first, then whatever lies in their holes, and so on. Regions at the
//! same depth never overlap, so all of one colour at one depth share a
//! single `<path>`.

use std::collections::BTreeMap;
use std::fmt::Write as _;

use super::fit::{Fitted, Point, Seg};
use super::regions::OUTSIDE;
use super::trace::{Boundaries, Oriented};

const ROOT: u32 = u32::MAX;

pub(super) struct Drawing<'a> {
    /// Size of the SVG canvas.
    pub width: u32,
    pub height: u32,
    /// SVG units per pixel of the traced picture.
    pub unit: f64,
    pub boundaries: &'a Boundaries,
    /// One fitted path per chain.
    pub fitted: &'a [Fitted],
    /// The sRGB colour and opacity of every region, `None` for see-through ones.
    pub colours: &'a [Option<[u8; 4]>],
}

pub(super) fn write(d: &Drawing) -> String {
    let b = d.boundaries;
    let regions = d.colours.len();
    let mut outlines_of: Vec<Vec<u32>> = vec![Vec::new(); regions];
    for (i, o) in b.outlines.iter().enumerate() {
        outlines_of[o.region as usize].push(i as u32);
    }
    let left_of = |o: Oriented| {
        let c = &b.chains[(o / 2) as usize];
        if o.is_multiple_of(2) { c.left } else { c.right }
    };

    // Nesting depth and the hole each region sits in, outwards in.
    let mut depth = vec![u32::MAX; regions];
    let mut parent = vec![ROOT; regions];
    let mut queue = std::collections::VecDeque::new();
    for (i, o) in b.outlines.iter().enumerate() {
        let r = o.region as usize;
        if o.outer && depth[r] == u32::MAX && o.chains.iter().any(|&c| left_of(c ^ 1) == OUTSIDE) {
            depth[r] = 0;
            queue.push_back(r);
        }
        let _ = i;
    }
    while let Some(r) = queue.pop_front() {
        for &oi in &outlines_of[r] {
            let o = &b.outlines[oi as usize];
            for &c in &o.chains {
                let other = left_of(c ^ 1);
                if other == OUTSIDE || depth[other as usize] != u32::MAX {
                    continue;
                }
                let theirs = &b.outlines[b.outline_of[(c ^ 1) as usize] as usize];
                if !theirs.outer {
                    continue;
                }
                let other = other as usize;
                if o.outer {
                    depth[other] = depth[r];
                    parent[other] = parent[r];
                } else {
                    depth[other] = depth[r] + 1;
                    parent[other] = oi;
                }
                queue.push_back(other);
            }
        }
    }

    // Holes with something see-through or translucent inside, up through
    // every ancestor: there, what is underneath would show.
    let mut cut = vec![false; b.outlines.len()];
    for r in 0..regions {
        if d.colours[r].is_some_and(|c| c[3] == 255) {
            continue;
        }
        let mut hole = parent[r];
        while hole != ROOT && !cut[hole as usize] {
            cut[hole as usize] = true;
            hole = parent[b.outlines[hole as usize].region as usize];
        }
    }

    let mut groups: BTreeMap<(u32, [u8; 4]), Vec<u32>> = BTreeMap::new();
    for r in 0..regions {
        let Some(colour) = d.colours[r] else {
            continue;
        };
        let level = if depth[r] == u32::MAX { 0 } else { depth[r] };
        let members = groups.entry((level, colour)).or_default();
        members.extend(
            outlines_of[r]
                .iter()
                .copied()
                .filter(|&o| b.outlines[o as usize].outer || cut[o as usize]),
        );
    }

    let decimals = if d.width.max(d.height) < 1000 { 2 } else { 1 };
    let mut svg = String::new();
    let _ = writeln!(
        svg,
        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"{w}\" height=\"{h}\" viewBox=\"0 0 {w} {h}\">",
        w = d.width,
        h = d.height
    );
    for ((_, colour), members) in groups {
        let mut path = PathWriter::new(d.unit, decimals);
        for o in members {
            let outline = &b.outlines[o as usize];
            for (k, &c) in outline.chains.iter().enumerate() {
                let forward = &d.fitted[(c / 2) as usize];
                let reversed;
                let fitted = if c % 2 == 0 {
                    forward
                } else {
                    reversed = forward.reversed();
                    &reversed
                };
                if k == 0 {
                    path.move_to(fitted.start);
                }
                for &seg in &fitted.segs {
                    path.seg(seg);
                }
            }
            path.close();
        }
        let [r, g, bl, a] = colour;
        let opacity = if a == 255 {
            String::new()
        } else {
            let mut o = format!("{:.3}", f64::from(a) / 255.0);
            while o.ends_with('0') {
                o.pop();
            }
            format!(" fill-opacity=\"{}\"", o.trim_start_matches('0'))
        };
        let _ = writeln!(
            svg,
            "<path fill=\"{}\"{opacity} d=\"{}\"/>",
            hex(r, g, bl),
            path.out
        );
    }
    svg.push_str("</svg>\n");
    svg
}

fn hex(r: u8, g: u8, b: u8) -> String {
    let short = |c: u8| c >> 4 == c & 15;
    if short(r) && short(g) && short(b) {
        format!("#{:x}{:x}{:x}", r & 15, g & 15, b & 15)
    } else {
        format!("#{r:02x}{g:02x}{b:02x}")
    }
}

/// Compact path data: relative commands on a fixed grid, so rounding never
/// adds up along a path, with separators only where they're needed.
struct PathWriter {
    out: String,
    factor: f64,
    decimals: u32,
    /// The pen, in grid units.
    pen: (i64, i64),
    /// Where the current subpath started.
    start: (i64, i64),
    command: char,
    /// Whether the last thing written was a number with a decimal point,
    /// or a number at all.
    last_had_point: bool,
    last_was_number: bool,
}

impl PathWriter {
    fn new(unit: f64, decimals: u32) -> Self {
        Self {
            out: String::new(),
            factor: unit * 10f64.powi(decimals as i32),
            decimals,
            pen: (0, 0),
            start: (0, 0),
            command: ' ',
            last_had_point: false,
            last_was_number: false,
        }
    }

    fn grid(&self, p: Point) -> (i64, i64) {
        (
            (p[0] * self.factor).round() as i64,
            (p[1] * self.factor).round() as i64,
        )
    }

    fn command(&mut self, c: char) {
        if self.command != c || c == 'm' || c == 'M' {
            self.out.push(c);
            self.command = c;
            self.last_was_number = false;
        }
    }

    fn number(&mut self, v: i64) {
        let scale = 10i64.pow(self.decimals);
        let (whole, frac) = (v.abs() / scale, v.abs() % scale);
        let mut text = String::new();
        if v < 0 {
            text.push('-');
        }
        if whole != 0 || frac == 0 {
            let _ = write!(text, "{whole}");
        }
        if frac != 0 {
            let mut digits = format!("{frac:0width$}", width = self.decimals as usize);
            while digits.ends_with('0') {
                digits.pop();
            }
            text.push('.');
            text.push_str(&digits);
        }
        let needs_space = self.last_was_number
            && !text.starts_with('-')
            && !(text.starts_with('.') && self.last_had_point);
        if needs_space {
            self.out.push(' ');
        }
        self.last_had_point = text.contains('.');
        self.last_was_number = true;
        self.out.push_str(&text);
    }

    fn point(&mut self, p: (i64, i64)) {
        self.number(p.0 - self.pen.0);
        self.number(p.1 - self.pen.1);
    }

    fn move_to(&mut self, p: Point) {
        let p = self.grid(p);
        if self.out.is_empty() {
            self.command('M');
            self.number(p.0);
            self.number(p.1);
        } else {
            self.command('m');
            self.point(p);
        }
        self.pen = p;
        self.start = p;
    }

    fn seg(&mut self, seg: Seg) {
        match seg {
            Seg::Line(p) => {
                let p = self.grid(p);
                if p == self.pen {
                    return;
                }
                if p.1 == self.pen.1 {
                    self.command('h');
                    self.number(p.0 - self.pen.0);
                } else if p.0 == self.pen.0 {
                    self.command('v');
                    self.number(p.1 - self.pen.1);
                } else {
                    self.command('l');
                    self.point(p);
                }
                self.pen = p;
            }
            Seg::Cubic(c1, c2, p) => {
                let (c1, c2, p) = (self.grid(c1), self.grid(c2), self.grid(p));
                self.command('c');
                self.point(c1);
                self.point(c2);
                self.point(p);
                self.pen = p;
            }
        }
    }

    fn close(&mut self) {
        self.out.push('z');
        self.command = 'z';
        self.last_was_number = false;
        self.pen = self.start;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn path_data_is_compact_and_exact() {
        let mut p = PathWriter::new(1.0, 2);
        p.move_to([1.5, 2.0]);
        p.seg(Seg::Line([3.0, 2.0]));
        p.seg(Seg::Line([3.0, 0.25]));
        p.seg(Seg::Cubic([2.5, 0.0], [2.0, 0.0], [1.5, 0.5]));
        p.close();
        p.move_to([10.0, 10.0]);
        p.seg(Seg::Line([9.0, 9.5]));
        p.close();
        assert_eq!(p.out, "M1.5 2h1.5v-1.75c-.5-.25-1-.25-1.5.25zm8.5 8l-1-.5z");
        assert_eq!(hex(255, 0, 0), "#f00");
        assert_eq!(hex(18, 52, 86), "#123456");
    }
}
