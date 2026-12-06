//! Native iPad adapter. Geometry, pressure curves, textured and rough rendering
//! execute the same rnote-compose code used by the desktop application.
use kurbo::{Affine, PathEl, Point, Rect, Shape as KurboShape};
use piet::{
    Color, Error, FixedGradient, ImageFormat, InterpolationMode, IntoBrush, NullImage, NullText,
    NullTextLayout, RenderContext, StrokeStyle,
};
use rnote_compose::{PenPath, Shape, Style, style::Composer};
use serde::Deserialize;
use serde_json::{Value, json};
use std::{
    borrow::Cow,
    ffi::{CStr, CString, c_char},
    panic::{AssertUnwindSafe, catch_unwind},
};

#[derive(Clone)]
struct Brush(Color);
struct Recording {
    commands: Vec<Value>,
    matrix: Affine,
    stack: Vec<Affine>,
    text: NullText,
}
impl Recording {
    fn new() -> Self {
        Self {
            commands: vec![],
            matrix: Affine::IDENTITY,
            stack: vec![],
            text: NullText,
        }
    }
    fn path(shape: impl KurboShape) -> Vec<Vec<f64>> {
        shape
            .path_elements(0.05)
            .map(|p| match p {
                PathEl::MoveTo(p) => vec![0., p.x, p.y],
                PathEl::LineTo(p) => vec![1., p.x, p.y],
                PathEl::QuadTo(a, b) => vec![2., a.x, a.y, b.x, b.y],
                PathEl::CurveTo(a, b, c) => vec![3., a.x, a.y, b.x, b.y, c.x, c.y],
                PathEl::ClosePath => vec![4.],
            })
            .collect()
    }
    fn paint(
        &mut self,
        shape: impl KurboShape,
        brush: &impl IntoBrush<Self>,
        op: &str,
        width: f64,
        style: Option<&StrokeStyle>,
    ) {
        let bbox = shape.bounding_box();
        let brush = brush.make_brush(self, || bbox);
        let (r, g, b, a) = brush.0.as_rgba();
        let mut command = json!({"op":op,"path":Self::path(shape),"color":[r,g,b,a],"width":width,"transform":self.matrix.as_coeffs()});
        if let Some(s) = style {
            command["cap"] = json!(match s.line_cap {
                piet::LineCap::Butt => 0,
                piet::LineCap::Round => 1,
                piet::LineCap::Square => 2,
            });
            command["join"] = json!(match s.line_join {
                piet::LineJoin::Miter { .. } => 0,
                piet::LineJoin::Round => 1,
                piet::LineJoin::Bevel => 2,
            });
            command["dash"] = json!(s.dash_pattern.to_vec());
            command["dashOffset"] = json!(s.dash_offset);
            command["miter"] = json!(s.miter_limit().unwrap_or(10.));
        }
        self.commands.push(command);
    }
}
impl IntoBrush<Recording> for Brush {
    fn make_brush<'b>(&'b self, _: &mut Recording, _: impl FnOnce() -> Rect) -> Cow<'b, Brush> {
        Cow::Borrowed(self)
    }
}
impl RenderContext for Recording {
    type Brush = Brush;
    type Image = NullImage;
    type Text = NullText;
    type TextLayout = NullTextLayout;
    fn status(&mut self) -> Result<(), Error> {
        Ok(())
    }
    fn solid_brush(&mut self, color: Color) -> Brush {
        Brush(color)
    }
    fn gradient(&mut self, _: impl Into<FixedGradient>) -> Result<Brush, Error> {
        Err(Error::NotSupported)
    }
    fn clear(&mut self, region: impl Into<Option<Rect>>, color: Color) {
        if let Some(r) = region.into() {
            self.fill(r, &color)
        }
    }
    fn stroke(&mut self, shape: impl KurboShape, brush: &impl IntoBrush<Self>, width: f64) {
        self.paint(shape, brush, "stroke", width, None)
    }
    fn stroke_styled(
        &mut self,
        shape: impl KurboShape,
        brush: &impl IntoBrush<Self>,
        width: f64,
        style: &StrokeStyle,
    ) {
        self.paint(shape, brush, "stroke", width, Some(style))
    }
    fn fill(&mut self, shape: impl KurboShape, brush: &impl IntoBrush<Self>) {
        self.paint(shape, brush, "fill", 0., None)
    }
    fn fill_even_odd(&mut self, shape: impl KurboShape, brush: &impl IntoBrush<Self>) {
        self.paint(shape, brush, "evenodd", 0., None)
    }
    fn clip(&mut self, shape: impl KurboShape) {
        self.commands.push(
            json!({"op":"clip","path":Self::path(shape),"transform":self.matrix.as_coeffs()}),
        );
    }
    fn text(&mut self) -> &mut NullText {
        &mut self.text
    }
    fn draw_text(&mut self, _: &NullTextLayout, _: impl Into<Point>) {}
    fn save(&mut self) -> Result<(), Error> {
        self.stack.push(self.matrix);
        self.commands.push(json!({"op":"save"}));
        Ok(())
    }
    fn restore(&mut self) -> Result<(), Error> {
        self.matrix = self.stack.pop().ok_or(Error::StackUnbalance)?;
        self.commands.push(json!({"op":"restore"}));
        Ok(())
    }
    fn finish(&mut self) -> Result<(), Error> {
        Ok(())
    }
    fn transform(&mut self, t: Affine) {
        self.matrix *= t
    }
    fn current_transform(&self) -> Affine {
        self.matrix
    }
    fn capture_image_area(&mut self, _: impl Into<Rect>) -> Result<NullImage, Error> {
        Err(Error::NotSupported)
    }
    fn make_image_with_stride(
        &mut self,
        _: usize,
        _: usize,
        _: usize,
        _: &[u8],
        _: ImageFormat,
    ) -> Result<NullImage, Error> {
        Err(Error::NotSupported)
    }
    fn draw_image(&mut self, _: &NullImage, _: impl Into<Rect>, _: InterpolationMode) {}
    fn draw_image_area(
        &mut self,
        _: &NullImage,
        _: impl Into<Rect>,
        _: impl Into<Rect>,
        _: InterpolationMode,
    ) {
    }
    fn blurred_rect(&mut self, _: Rect, _: f64, _: &impl IntoBrush<Self>) {}
}
#[derive(Deserialize)]
struct BrushStroke {
    path: PenPath,
    style: Style,
}
#[derive(Deserialize)]
struct ShapeStroke {
    shape: Shape,
    style: Style,
}

pub fn compose(value: Value) -> Result<Value, String> {
    let mut recording = Recording::new();
    let bounds = if let Some(brush) = value.get("brushstroke") {
        let stroke: BrushStroke =
            serde_json::from_value(brush.clone()).map_err(|e| e.to_string())?;
        if matches!(stroke.style, Style::Rough(_)) {
            return Err("Rough brush strokes are not supported by upstream".into());
        }
        let bounds = stroke.path.composed_bounds(&stroke.style);
        stroke.path.draw_composed(&mut recording, &stroke.style);
        bounds
    } else if let Some(shape) = value.get("shapestroke") {
        let stroke: ShapeStroke =
            serde_json::from_value(shape.clone()).map_err(|e| e.to_string())?;
        if matches!(stroke.style, Style::Textured(_)) && !matches!(stroke.shape, Shape::Line(_)) {
            return Err("Textured shapes are not supported by upstream".into());
        }
        let bounds = stroke.shape.composed_bounds(&stroke.style);
        stroke.shape.draw_composed(&mut recording, &stroke.style);
        bounds
    } else {
        return Err("Expected a brushstroke or shapestroke".into());
    };
    Ok(
        json!({"bounds":[bounds.mins.x,bounds.mins.y,bounds.maxs.x,bounds.maxs.y],"commands":recording.commands}),
    )
}

/// All string results are owned by Rust and must be released with rnote_string_free.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_compose_json(input: *const c_char) -> *mut c_char {
    let result = catch_unwind(AssertUnwindSafe(|| {
        if input.is_null() {
            return Err("Missing input".into());
        }
        let bytes = unsafe { CStr::from_ptr(input) }.to_bytes();
        let value = serde_json::from_slice(bytes).map_err(|e| e.to_string())?;
        compose(value)
    }));
    let output = match result {
        Ok(Ok(value)) => value,
        Ok(Err(e)) => json!({"error":e}),
        Err(_) => json!({"error":"Composition failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_string_free(value: *mut c_char) {
    if !value.is_null() {
        drop(unsafe { CString::from_raw(value) });
    }
}

/// Rasterize an SVG using resvg; original vector data stays in the document.
/// Returns a PNG in an owned byte buffer. Caller releases with rnote_bytes_free.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_svg_png(
    input: *const u8,
    len: usize,
    max_dimension: u32,
    out_len: *mut usize,
) -> *mut u8 {
    if input.is_null() || out_len.is_null() {
        return std::ptr::null_mut();
    }
    unsafe {
        *out_len = 0;
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = resvg::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        let tree = resvg::usvg::Tree::from_data(data, &options).ok()?;
        let size = tree.size();
        let scale = max_dimension.clamp(1, 4096) as f32 / size.width().max(size.height());
        let w = (size.width() * scale).ceil() as u32;
        let h = (size.height() * scale).ceil() as u32;
        let mut pixmap = resvg::tiny_skia::Pixmap::new(w.max(1), h.max(1))?;
        resvg::render(
            &tree,
            resvg::tiny_skia::Transform::from_scale(scale, scale),
            &mut pixmap.as_mut(),
        );
        pixmap.encode_png().ok()
    }));
    if let Ok(Some(bytes)) = result {
        let mut bytes = bytes.into_boxed_slice();
        unsafe { *out_len = bytes.len() };
        let ptr = bytes.as_mut_ptr();
        std::mem::forget(bytes);
        ptr
    } else {
        std::ptr::null_mut()
    }
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_bytes_free(data: *mut u8, len: usize) {
    if !data.is_null() {
        drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(data, len)) });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn upstream_pressure_and_shape_composition() {
        let brush = json!({"brushstroke":{"path":{"start":{"pos":[0,0],"pressure":0.25},"segments":[{"lineto":{"end":{"pos":[100,100],"pressure":0.9}}}]},"style":{"smooth":{"stroke_width":8}}}});
        let result = compose(brush).unwrap();
        assert!(!result["commands"].as_array().unwrap().is_empty());
        let shape = json!({"shapestroke":{"shape":{"rect":{"cuboid":{"half_extents":[50,30]},"affine":[1,0,0,1,100,100]}},"style":{"rough":{"stroke_width":3,"seed":42}}}});
        let result = compose(shape).unwrap();
        assert!(result["commands"].as_array().unwrap().len() > 2);
    }
    #[test]
    fn invalid_input_reports_error() {
        assert!(compose(json!({"brushstroke":{}})).is_err());
    }
}

/// Converts PDF pages with the same interpreter used by desktop Rnote.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_pdf_pages(input: *const u8, len: usize) -> *mut c_char {
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<Value, String> {
        if input.is_null() {
            return Err("PDF is missing or too large".into());
        }
        let data = unsafe { std::slice::from_raw_parts(input, len) }.to_vec();
        let pdf = hayro_syntax::Pdf::new(std::sync::Arc::new(data))
            .map_err(|e| format!("Could not open PDF: {e:?}"))?;
        let interpreter = hayro_interpret::InterpreterSettings::default();
        let renderer = hayro_svg::SvgRenderSettings {
            bg_color: [255, 255, 255, 255],
        };
        let pages:Vec<Value>=pdf.pages().iter().map(|page| {
            let (width,height)=page.render_dimensions();
            json!({"width":width,"height":height,"svg":hayro_svg::convert(page,&interpreter,&renderer)})
        }).collect();
        Ok(json!({"pages":pages}))
    }));
    let output = match result {
        Ok(Ok(v)) => v,
        Ok(Err(e)) => json!({"error":e}),
        Err(_) => json!({"error":"PDF conversion failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}

/// Run captured Pencil samples through Rnote's original stroke modeler.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_build_path(input: *const c_char, mode: i32) -> *mut c_char {
    use rnote_compose::{
        Constraints, PenEvent,
        builders::{
            PenPathCurvedBuilder, PenPathModeledBuilder, PenPathSimpleBuilder,
            buildable::{Buildable, BuilderCreator, BuilderProgress},
        },
        penpath::Element,
    };
    use std::{
        collections::HashSet,
        time::{Duration, Instant},
    };
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<Value, String> {
        if input.is_null() {
            return Err("Missing samples".into());
        }
        let values: Vec<Value> =
            serde_json::from_slice(unsafe { CStr::from_ptr(input) }.to_bytes())
                .map_err(|e| e.to_string())?;
        if values.is_empty() || values.len() > 100_000 {
            return Err("Invalid sample count".into());
        }
        let elements: Vec<Element> = values
            .iter()
            .map(|v| serde_json::from_value(v.clone()))
            .collect::<Result<_, _>>()
            .map_err(|e| e.to_string())?;
        let first = elements[0];
        let now = Instant::now();
        let mut builder: Box<dyn Buildable<Emit = rnote_compose::penpath::Segment>> = match mode {
            0 => Box::new(PenPathSimpleBuilder::start(first, now)),
            1 => Box::new(PenPathCurvedBuilder::start(first, now)),
            _ => Box::new(PenPathModeledBuilder::start(first, now)),
        };
        let mut segments = vec![];
        let first_time = values[0]["time"].as_f64().unwrap_or(0.);
        let mut previous_time = 0.;
        for (i, element) in elements.iter().enumerate().skip(1) {
            let time = (values[i]["time"].as_f64().unwrap_or(i as f64 / 120.) - first_time)
                .max(previous_time + 0.0001)
                .min(86400.);
            previous_time = time;
            let result = builder.handle_event(
                PenEvent::Down {
                    element: *element,
                    modifier_keys: HashSet::new(),
                },
                now + Duration::from_secs_f64(time),
                Constraints::default(),
            );
            if let BuilderProgress::EmitContinue(s) | BuilderProgress::Finished(s) = result.progress
            {
                segments.extend(s)
            }
        }
        let result = builder.handle_event(
            PenEvent::Up {
                element: *elements.last().unwrap(),
                modifier_keys: HashSet::new(),
            },
            now + Duration::from_secs_f64(previous_time + 0.008),
            Constraints::default(),
        );
        if let BuilderProgress::EmitContinue(s) | BuilderProgress::Finished(s) = result.progress {
            segments.extend(s)
        }
        serde_json::to_value(PenPath::new_w_segments(first, segments)).map_err(|e| e.to_string())
    }));
    let output = match result {
        Ok(Ok(v)) => v,
        Ok(Err(e)) => json!({"error":e}),
        Err(_) => json!({"error":"Stroke modeling failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}

fn svg_fonts() -> std::sync::Arc<resvg::usvg::fontdb::Database> {
    static FONTS: std::sync::OnceLock<std::sync::Arc<resvg::usvg::fontdb::Database>> =
        std::sync::OnceLock::new();
    FONTS
        .get_or_init(|| {
            let mut fonts = resvg::usvg::fontdb::Database::new();
            fonts.load_fonts_dir("/System/Library/Fonts");
            fonts.load_font_data(
                include_bytes!("../../../crates/rnote-engine/data/fonts/TT2020Base-Regular.ttf")
                    .to_vec(),
            );
            fonts.load_font_data(
                include_bytes!("../../../crates/rnote-engine/data/fonts/GrapeNuts-Regular.ttf")
                    .to_vec(),
            );
            fonts.load_font_data(
                include_bytes!("../../../crates/rnote-engine/data/fonts/Virgil.ttf").to_vec(),
            );
            fonts.load_font_data(
                include_bytes!("../../../crates/rnote-engine/data/fonts/OpenDyslexic-Regular.ttf")
                    .to_vec(),
            );
            fonts.set_sans_serif_family("Helvetica");
            fonts.set_serif_family("Times New Roman");
            fonts.set_monospace_family("Menlo");
            std::sync::Arc::new(fonts)
        })
        .clone()
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_svg_size(
    input: *const u8,
    len: usize,
    out_width: *mut f64,
    out_height: *mut f64,
) -> bool {
    if input.is_null() || out_width.is_null() || out_height.is_null() {
        return false;
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = resvg::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        resvg::usvg::Tree::from_data(data, &options).map(|tree| tree.size())
    }));
    if let Ok(Ok(size)) = result {
        unsafe {
            *out_width = size.width() as f64;
            *out_height = size.height() as f64;
        };
        true
    } else {
        false
    }
}

mod shape_builder;
mod spatial;
mod archive_bridge;

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_model_path(input: *const c_char) -> *mut c_char {
    unsafe { rnote_build_path(input, 2) }
}

/// Converts SVG primitives to PDF paths, gradients, clips, text and images.
/// Only SVG filter effects, which PDF cannot represent, require rasterization.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_svg_pdf(
    input: *const u8,
    len: usize,
    out_len: *mut usize,
) -> *mut u8 {
    if input.is_null() || out_len.is_null() {
        return std::ptr::null_mut();
    }
    unsafe { *out_len = 0 };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = svg2pdf::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        let tree = svg2pdf::usvg::Tree::from_data(data, &options).ok()?;
        svg2pdf::to_pdf(
            &tree,
            svg2pdf::ConversionOptions::default(),
            svg2pdf::PageOptions::default(),
        )
        .ok()
    }));
    if let Ok(Some(data)) = result {
        let mut data = data.into_boxed_slice();
        unsafe { *out_len = data.len() };
        let pointer = data.as_mut_ptr();
        std::mem::forget(data);
        pointer
    } else {
        std::ptr::null_mut()
    }
}
