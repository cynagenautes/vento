// SPDX-FileCopyrightText: 2026 Patrick Gaskin
// SPDX-License-Identifier: GPL-3.0-or-later

//! A decoded picture's planes for a caller in C that converts a picture
//! itself rather than having [`Output`](super::Output) do it: FreeRDP, whose
//! AVC444 makes one picture of two before converting, and which reads NV12
//! (Y, then U and V in pairs, what a phone's decoder usually makes) and I420
//! (three planes).
//!
//! Where the decoder left the planes ([`lent`]) when it can be, since FreeRDP
//! then reads only the rectangles an update changed; a copy of the whole
//! picture costs the same however small the update was. Into planes of its own
//! ([`Copy`]) where the reader could run past the decoder's memory, or could
//! not read its layout.

use super::convert::Frame;

/// Bytes on each row and rows below a copied plane past what the picture
/// covers: the planes FreeRDP was handed before came from libavcodec, whose
/// planes have that much and more.
pub const MARGIN: usize = 32;

/// What FreeRDP rounds a picture's width up to for AVC444v2, whose second
/// picture has U's samples in the left half of each row of that width and V's
/// in the right.
const ALIGN: usize = 32;

/// Where a picture's planes are: each one's first sample and the bytes from
/// one row to the next, and the picture's size in samples of Y. NV12 has no
/// third plane: its `data` is null, and the second holds both U and V.
/// `copied` is whether they are a [`Copy`]'s rather than the decoder's.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Planes {
    pub data: [*const u8; 3],
    pub stride: [usize; 3],
    pub width: usize,
    pub height: usize,
    pub copied: bool,
}

impl Planes {
    /// How the picture was handed over, for a log: "NV12 direct".
    pub fn describe(&self) -> &'static str {
        match (self.data[2].is_null(), self.copied) {
            (true, false) => "NV12 direct",
            (true, true) => "NV12 copy",
            (false, false) => "I420 direct",
            (false, true) => "I420 copy",
        }
    }
}

/// Whether the picture is 4:2:0, with its planes where it says.
fn is_420(frame: &Frame<'_>) -> bool {
    frame.fits()
        && frame.planes[0].horiz_subsampling == 1
        && frame.planes[0].vert_subsampling == 1
        && frame.planes[1..]
            .iter()
            .all(|p| p.horiz_subsampling == 2 && p.vert_subsampling == 2)
}

/// U and V in pairs, U first. V first (NV21) is not something FreeRDP reads.
fn is_nv12(frame: &Frame<'_>) -> bool {
    frame.interleaved() && frame.planes[1].offset < frame.planes[2].offset
}

/// `frame` where it is, valid for as long as its bytes are, or `None` where
/// it has to be copied to be read.
///
/// `width` is the one the reader believes the picture to have, if that is
/// more than it has. Each row has to be readable up to the next multiple of
/// [`ALIGN`] samples, or up to the next row where that is sooner. That is
/// past the picture's edge for most widths, and a decoder's buffer may end
/// with its last sample.
pub fn lent(frame: &Frame<'_>, width: usize) -> Option<Planes> {
    let nv12 = is_nv12(frame);
    let in_rows = if nv12 {
        frame.planes[0].col_inc == 1
    } else {
        frame.planes.iter().all(|p| p.col_inc == 1)
    };
    if !is_420(frame) || !in_rows {
        return None;
    }
    let count = if nv12 { 2 } else { 3 };
    let luma = frame.width.max(width).next_multiple_of(ALIGN).min(frame.planes[0].row_inc);
    let mut planes = Planes {
        data: [std::ptr::null(); 3],
        stride: [0; 3],
        width: frame.width,
        height: frame.height,
        copied: false,
    };
    for i in 0..count {
        let plane = &frame.planes[i];
        let row = if i == 0 || nv12 { luma } else { luma.div_ceil(2) };
        let rows = frame.height.div_ceil(plane.vert_subsampling);
        if plane.row_inc < row || plane.offset + (rows - 1) * plane.row_inc + row > frame.bytes[i].len() {
            return None;
        }
        planes.data[i] = frame.bytes[i][plane.offset..].as_ptr();
        planes.stride[i] = plane.row_inc;
    }
    Some(planes)
}

/// One plane: its own memory, its rows 64-byte aligned as libavcodec's are.
#[derive(Default)]
struct Plane {
    buf: Vec<u8>,
    at: usize,
    stride: usize,
}

impl Plane {
    /// Room for `width` bytes by `height` rows and the margin, zeroed where it
    /// had to grow; what an earlier picture left inside is overwritten by
    /// this one's before anything reads it.
    fn fit(&mut self, width: usize, height: usize) {
        let stride = (width + MARGIN).next_multiple_of(64);
        let len = stride * (height + MARGIN) + 64;
        if self.stride != stride || self.buf.len() < len {
            self.buf = vec![0; len];
            self.at = self.buf.as_ptr().align_offset(64);
            self.stride = stride;
        }
    }
}

/// The last picture [`copy`](Copy::copy) was given, kept for its reader until
/// the next.
#[derive(Default)]
pub struct Copy {
    planes: [Plane; 3],
}

impl Copy {
    pub fn new() -> Copy {
        Copy::default()
    }

    /// `frame` into planes of this one's own, valid until the next copy or
    /// until this is dropped: NV12 as it is, and every other layout as I420.
    /// `None` for a picture that is not 4:2:0, or whose planes are not where
    /// it says.
    pub fn copy(&mut self, frame: &Frame<'_>) -> Option<Planes> {
        if !is_420(frame) {
            return None;
        }
        let nv12 = is_nv12(frame);
        let chroma = (frame.width.div_ceil(2), frame.height.div_ceil(2));
        let mut planes = Planes {
            data: [std::ptr::null(); 3],
            stride: [0; 3],
            width: frame.width,
            height: frame.height,
            copied: true,
        };
        for (i, plane) in self.planes.iter_mut().enumerate().take(if nv12 { 2 } else { 3 }) {
            let from = &frame.planes[i];
            // The pairs are copied as the bytes they are.
            let (w, h, col_inc) = match i {
                0 => (frame.width, frame.height, from.col_inc),
                _ if nv12 => (2 * chroma.0, chroma.1, 1),
                _ => (chroma.0, chroma.1, from.col_inc),
            };
            plane.fit(w, h);
            for row in 0..h {
                let src = &frame.bytes[i][from.offset + row * from.row_inc..];
                let at = plane.at + row * plane.stride;
                let dst = &mut plane.buf[at..at + w];
                if col_inc == 1 {
                    dst.copy_from_slice(&src[..w]);
                } else {
                    for (sample, from) in dst.iter_mut().zip(src.iter().step_by(col_inc)) {
                        *sample = *from;
                    }
                }
            }
            planes.data[i] = plane.buf[plane.at..].as_ptr();
            planes.stride[i] = plane.stride;
        }
        Some(planes)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::media::video::convert::Plane as Layout;

    fn at(offset: usize, col_inc: usize, row_inc: usize, sub: usize) -> Layout {
        Layout {
            offset,
            col_inc,
            row_inc,
            horiz_subsampling: sub,
            vert_subsampling: sub,
        }
    }

    fn row(planes: &Planes, plane: usize, row: usize, n: usize) -> Vec<u8> {
        unsafe { std::slice::from_raw_parts(planes.data[plane].add(row * planes.stride[plane]), n) }.to_vec()
    }

    /// A 3x3 picture in 4-byte rows with its chroma in pairs, U or V first.
    fn pairs(bytes: &[u8], u: usize, v: usize) -> Frame<'_> {
        Frame::one(bytes, [at(0, 1, 4, 1), at(u, 2, 4, 2), at(v, 2, 4, 2)], 3, 3, false, false)
    }

    fn bytes() -> Vec<u8> {
        (10..22).chain([100, 200, 101, 201, 102, 202, 103, 203]).collect()
    }

    #[test]
    fn nv12_is_copied_as_it_is() {
        let bytes = bytes();
        let mut copy = Copy::new();
        let planes = copy.copy(&pairs(&bytes, 12, 13)).unwrap();
        assert_eq!(planes.describe(), "NV12 copy");
        assert_eq!((planes.width, planes.height), (3, 3));
        for i in 0..2 {
            assert!((planes.data[i] as usize).is_multiple_of(64));
            assert!(planes.stride[i] >= 3 + MARGIN && planes.stride[i].is_multiple_of(64));
        }
        assert!(planes.data[2].is_null());
        assert_eq!(row(&planes, 0, 0, 3), [10, 11, 12]);
        assert_eq!(row(&planes, 0, 2, 3), [18, 19, 20]);
        assert_eq!(row(&planes, 1, 0, 4), [100, 200, 101, 201]);
        assert_eq!(row(&planes, 1, 1, 4), [102, 202, 103, 203]);
    }

    #[test]
    fn nv21_is_separated() {
        let bytes = bytes();
        let frame = pairs(&bytes, 13, 12);
        assert_eq!(lent(&frame, 3), None);
        let mut copy = Copy::new();
        let planes = copy.copy(&frame).unwrap();
        assert_eq!(planes.describe(), "I420 copy");
        assert_eq!(row(&planes, 1, 1, 2), [202, 203]);
        assert_eq!(row(&planes, 2, 0, 2), [100, 101]);
    }

    /// Three planes of their own, as a software decoder makes.
    #[test]
    fn planar_is_copied_row_by_row() {
        let y: Vec<u8> = (0..16).collect();
        let (u, v) = ([50, 51, 52, 53], [60, 61, 62, 63]);
        let frame = Frame {
            bytes: [&y, &u, &v],
            planes: [at(0, 1, 4, 1), at(0, 1, 2, 2), at(0, 1, 2, 2)],
            width: 4,
            height: 4,
            bt709: false,
            full_range: false,
        };
        let mut copy = Copy::new();
        let planes = copy.copy(&frame).unwrap();
        assert_eq!(row(&planes, 0, 3, 4), [12, 13, 14, 15]);
        assert_eq!(row(&planes, 1, 1, 2), [52, 53]);
        assert_eq!(row(&planes, 2, 0, 2), [60, 61]);

        let planes = lent(&frame, 4).unwrap();
        assert_eq!(planes.describe(), "I420 direct");
        assert_eq!(planes.data, [y.as_ptr(), u.as_ptr(), v.as_ptr()]);
        assert_eq!(planes.stride, [4, 2, 2]);
    }

    #[test]
    fn nv12_is_lent_where_it_is() {
        let bytes = bytes();
        let planes = lent(&pairs(&bytes, 12, 13), 3).unwrap();
        assert_eq!(planes.describe(), "NV12 direct");
        assert_eq!(planes.data, [bytes.as_ptr(), bytes[12..].as_ptr(), std::ptr::null()]);
        assert_eq!(planes.stride, [4, 4, 0]);
        assert_eq!((planes.width, planes.height), (3, 3));
    }

    /// A 40x2 picture in 128-byte rows is read up to 64 in each, or as far as
    /// a wider picture would be, so a buffer that ends before that in its last
    /// row is copied.
    #[test]
    fn what_would_be_read_past_its_end_is_not_lent() {
        let bytes = vec![0u8; 3 * 128];
        let lends = |len: usize, width| {
            let planes = [at(0, 1, 128, 1), at(256, 2, 128, 2), at(257, 2, 128, 2)];
            let frame = Frame::one(&bytes[..len], planes, 40, 2, false, false);
            assert!(Copy::new().copy(&frame).is_some());
            lent(&frame, width).is_some()
        };
        assert!(lends(256 + 64, 40));
        assert!(!lends(256 + 63, 40));
        assert!(!lends(256 + 40, 40));
        assert!(!lends(256 + 64, 80));
        assert!(lends(256 + 96, 80));
        // Never past the end of a row, however wide.
        assert!(lends(256 + 128, 4096));
    }

    #[test]
    fn what_is_not_420_is_refused() {
        let bytes = [0u8; 27];
        let full = at(0, 1, 3, 1);
        let frame = Frame::one(&bytes, [full, full, full], 3, 3, false, false);
        assert_eq!(Copy::new().copy(&frame), None);
        assert_eq!(lent(&frame, 3), None);
        // Planes said to be past the end of their bytes.
        let frame = pairs(&bytes[..10], 12, 13);
        assert_eq!(Copy::new().copy(&frame), None);
        assert_eq!(lent(&frame, 3), None);
    }
}
