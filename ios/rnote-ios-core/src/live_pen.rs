use super::*;
use p2d::math::Vector2;
use rnote_compose::{
    Constraints, PenEvent,
    builders::{
        PenPathCurvedBuilder, PenPathModeledBuilder, PenPathSimpleBuilder,
        buildable::{Buildable, BuilderCreator, BuilderProgress},
    },
    penpath::{Element, Segment},
};
use std::{
    collections::HashSet,
    time::{Duration, Instant},
};

pub(super) struct StrokeBuilder {
    builder: Box<dyn Buildable<Emit = Segment>>,
    start: Instant,
    first_time: f64,
    elapsed: f64,
    last: Element,
    pub(super) path: PenPath,
}
impl StrokeBuilder {
    pub(super) fn new(first: Element, time: f64, mode: i32) -> Self {
        let start = Instant::now();
        let builder: Box<dyn Buildable<Emit = Segment>> = match mode {
            0 => Box::new(PenPathSimpleBuilder::start(first, start)),
            1 => Box::new(PenPathCurvedBuilder::start(first, start)),
            _ => Box::new(PenPathModeledBuilder::start(first, start)),
        };
        Self {
            builder,
            start,
            first_time: time,
            elapsed: 0.,
            last: first,
            path: PenPath::new_w_segments(first, []),
        }
    }
    fn event(&mut self, event: PenEvent, elapsed: f64) {
        let progress = self
            .builder
            .handle_event(
                event,
                self.start + Duration::from_secs_f64(elapsed),
                Constraints::default(),
            )
            .progress;
        if let BuilderProgress::EmitContinue(s) | BuilderProgress::Finished(s) = progress {
            self.path.segments.extend(s);
        }
    }
    pub(super) fn push(&mut self, element: Element, time: f64) {
        self.elapsed = (time - self.first_time)
            .max(self.elapsed + 0.0001)
            .min(86400.);
        self.last = element;
        self.event(
            PenEvent::Down {
                element,
                modifier_keys: HashSet::new(),
            },
            self.elapsed,
        );
    }
    pub(super) fn finish(&mut self) {
        self.event(
            PenEvent::Up {
                element: self.last,
                modifier_keys: HashSet::new(),
            },
            self.elapsed + 0.008,
        );
    }
}
#[repr(C)]
#[derive(Clone, Copy)]
pub struct Sample {
    x: f64,
    y: f64,
    pressure: f64,
    time: f64,
}
impl Sample {
    fn element(self) -> Element {
        Element::new(Vector2::new(self.x, self.y), self.pressure)
    }
}
pub struct LivePen {
    builder: StrokeBuilder,
    style: Style,
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_live_new(
    first: Sample,
    mode: i32,
    style: *const c_char,
) -> *mut LivePen {
    let Ok(style) = serde_json::from_slice(unsafe { CStr::from_ptr(style) }.to_bytes()) else {
        return std::ptr::null_mut();
    };
    Box::into_raw(Box::new(LivePen {
        builder: StrokeBuilder::new(first.element(), first.time, mode),
        style,
    }))
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_live_push(
    pen: &mut LivePen,
    samples: *const Sample,
    count: usize,
) -> *mut c_char {
    if count == 0 {
        return std::ptr::null_mut();
    }
    let begin = pen.builder.path.segments.len();
    for &sample in unsafe { std::slice::from_raw_parts(samples, count) } {
        pen.builder.push(sample.element(), sample.time);
    }
    let added = pen.builder.path.segments.len() - begin;
    if added == 0 {
        return std::ptr::null_mut();
    }
    let range = pen.builder.path.last_segments(added);
    let mut recording = Recording::new();
    let bounds = range.composed_bounds(&pen.style);
    range.draw_composed(&mut recording, &pen.style);
    for _ in 0..added {
        pen.style.advance_seed();
    }
    let end = pen.builder.path.segments.last().unwrap().end();
    CString::new(json!({"commands":recording.commands,"bounds":[bounds.mins.x,bounds.mins.y,bounds.maxs.x,bounds.maxs.y],"end":[end.pos.x,end.pos.y]}).to_string()).unwrap().into_raw()
}
#[unsafe(no_mangle)]
pub extern "C" fn rnote_live_finish(pen: &mut LivePen) -> *mut c_char {
    pen.builder.finish();
    CString::new(serde_json::to_string(&pen.builder.path).unwrap())
        .unwrap()
        .into_raw()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_live_free(pen: *mut LivePen) {
    drop(unsafe { Box::from_raw(pen) });
}
