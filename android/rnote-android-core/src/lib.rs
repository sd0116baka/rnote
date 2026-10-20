//! Native Android adapter for the upstream Rnote drawing core.
//!
//! Brush modeling, pressure curves, textured/rough composition and the shape
//! state machines run the same `rnote-compose` code as the desktop application.
//! The Android layer only supplies pointer samples and paints the returned
//! platform-neutral display list.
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

/// Applies browser-like transform ops to a brush stroke path or a shape.
/// Input: `{"value": <stroke object>, "ops": [{"type":"translate",...}, ...]}`.
/// Ops are applied in order: translate, scale about a center, rotate about a center.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_transform_json(input: *const c_char) -> *mut c_char {
    use rnote_compose::{PenPath, Shape, Transformable};
    use parry2d_f64::math::Vector2;
    fn center(op: &Value) -> Vector2 {
        let values = op["center"].as_array();
        Vector2::new(
            values
                .and_then(|v| v.first())
                .and_then(Value::as_f64)
                .unwrap_or(0.),
            values
                .and_then(|v| v.get(1))
                .and_then(Value::as_f64)
                .unwrap_or(0.),
        )
    }
    fn apply_ops<T: Transformable>(target: &mut T, ops: &[Value]) -> Result<(), String> {
        for op in ops {
            match op["type"].as_str().ok_or("Transform op has no type")? {
                "translate" => target.translate(Vector2::new(
                    op["dx"].as_f64().unwrap_or(0.),
                    op["dy"].as_f64().unwrap_or(0.),
                )),
                "scale" => {
                    let scale = Vector2::new(
                        op["sx"].as_f64().unwrap_or(1.),
                        op["sy"].as_f64().unwrap_or(1.),
                    );
                    let pivot = center(op);
                    target.translate(-pivot);
                    target.scale(scale);
                    target.translate(pivot);
                }
                "rotate" => target.rotate(op["angle"].as_f64().unwrap_or(0.), center(op)),
                other => return Err(format!("Unknown transform op: {other}")),
            }
        }
        Ok(())
    }
    let result = catch_unwind(AssertUnwindSafe(|| -> Result<Value, String> {
        if input.is_null() {
            return Err("Missing input".into());
        }
        let request: Value = serde_json::from_slice(unsafe { CStr::from_ptr(input) }.to_bytes())
            .map_err(|e| e.to_string())?;
        let mut stroke = request["value"].clone();
        if !stroke.is_object() {
            return Err("The value must be a stroke object".into());
        }
        let ops = request["ops"]
            .as_array()
            .ok_or("Missing transform ops")?
            .clone();
        if let Some(brushstroke) = stroke.get_mut("brushstroke") {
            let mut path: PenPath = serde_json::from_value(
                brushstroke
                    .get("path")
                    .cloned()
                    .ok_or("brushstroke has no path")?,
            )
            .map_err(|e| e.to_string())?;
            apply_ops(&mut path, &ops)?;
            brushstroke["path"] = serde_json::to_value(path).map_err(|e| e.to_string())?;
            return Ok(stroke);
        }
        if let Some(shapestroke) = stroke.get_mut("shapestroke") {
            let mut shape: Shape = serde_json::from_value(
                shapestroke
                    .get("shape")
                    .cloned()
                    .ok_or("shapestroke has no shape")?,
            )
            .map_err(|e| e.to_string())?;
            apply_ops(&mut shape, &ops)?;
            shapestroke["shape"] = serde_json::to_value(shape).map_err(|e| e.to_string())?;
            return Ok(stroke);
        }
        Err("Unsupported object kind".into())
    }));
    let output = match result {
        Ok(Ok(value)) => value,
        Ok(Err(e)) => json!({"error":e}),
        Err(_) => json!({"error":"Transform failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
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

/// Rasterizes SVG data with resvg and returns a PNG. The caller releases the
/// buffer with rnote_bytes_free.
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
    let result = catch_unwind(AssertUnwindSafe(|| -> Option<Vec<u8>> {
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = resvg::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        let tree = resvg::usvg::Tree::from_data(data, &options).ok()?;
        let size = tree.size();
        let scale = max_dimension.clamp(1, 4096) as f32 / size.width().max(size.height());
        let width = (size.width() * scale).ceil() as u32;
        let height = (size.height() * scale).ceil() as u32;
        let mut pixmap = resvg::tiny_skia::Pixmap::new(width.max(1), height.max(1))?;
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
        drop(unsafe { Vec::from_raw_parts(data, len, len) });
    }
}

/// Returns the intrinsic size of SVG data.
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
    let result = catch_unwind(AssertUnwindSafe(|| -> Option<(f64, f64)> {
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = resvg::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        resvg::usvg::Tree::from_data(data, &options)
            .ok()
            .map(|tree| {
                let size = tree.size();
                (size.width() as f64, size.height() as f64)
            })
    }));
    if let Ok(Some((width, height))) = result {
        unsafe {
            *out_width = width;
            *out_height = height;
        };
        true
    } else {
        false
    }
}

/// Shapes and lays out text with cosmic-text, returning per-line and per-cluster
/// positions. Android draws the clusters at these positions with its own fonts,
/// so wrapping, bidi and alignment follow the shared Rust layout.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_text_layout(
    input: *const u8,
    len: usize,
) -> *mut c_char {
    use cosmic_text::{Attrs, Buffer, Family, Metrics, Shaping, Style, Weight};
    let result = catch_unwind(AssertUnwindSafe(|| -> Value {
        if input.is_null() {
            return json!({"error":"Missing input"});
        }
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let Ok(request) = serde_json::from_slice::<Value>(data) else {
            return json!({"error":"Invalid text layout request"});
        };
        let text = request["text"].as_str().unwrap_or("");
        let font_size = request["fontSize"].as_f64().unwrap_or(32.0) as f32;
        let max_width = request["maxWidth"].as_f64().unwrap_or(0.0) as f32;
        let weight = request["weight"].as_u64().unwrap_or(400) as u16;
        let italic = request["italic"].as_bool().unwrap_or(false);
        let alignment = request["alignment"].as_str().unwrap_or("start");
        let family_name = request["family"].as_str().unwrap_or("sans-serif");
        let family = match family_name {
            "serif" => Family::Serif,
            "monospace" => Family::Monospace,
            other => Family::Name(other),
        };
        let font_size = font_size.clamp(1.0, 512.0);
        let line_height = (font_size * 1.2).max(font_size);

        #[derive(Clone, Default)]
        struct RangeStyle {
            start: usize,
            end: usize,
            italic: Option<bool>,
            weight: Option<u16>,
            color: Option<[f64; 4]>,
            family: Option<String>,
            underline: bool,
            strikethrough: bool,
        }
        fn char_to_byte(text: &str, char_index: usize) -> usize {
            text.char_indices()
                .nth(char_index)
                .map(|(byte, _)| byte)
                .unwrap_or(text.len())
        }
        let mut ranges: Vec<RangeStyle> = vec![];
        if let Some(items) = request["ranges"].as_array() {
            for item in items {
                let start = item["start"].as_u64().unwrap_or(0) as usize;
                let end = item["end"].as_u64().unwrap_or(0) as usize;
                if end <= start {
                    continue;
                }
                let color = item["color"].as_array().and_then(|values| {
                    if values.len() < 4 {
                        return None;
                    }
                    Some([
                        values[0].as_f64().unwrap_or(0.0),
                        values[1].as_f64().unwrap_or(0.0),
                        values[2].as_f64().unwrap_or(0.0),
                        values[3].as_f64().unwrap_or(1.0),
                    ])
                });
                ranges.push(RangeStyle {
                    start: char_to_byte(text, start),
                    end: char_to_byte(text, end),
                    italic: item["italic"].as_bool(),
                    weight: item["weight"].as_u64().map(|value| value as u16),
                    color,
                    family: item["family"].as_str().map(|value| value.to_string()),
                    underline: item["underline"].as_bool().unwrap_or(false),
                    strikethrough: item["strikethrough"].as_bool().unwrap_or(false),
                });
            }
        }
        let mut boundaries = std::collections::BTreeSet::new();
        boundaries.insert(0usize);
        boundaries.insert(text.len());
        for range in &ranges {
            boundaries.insert(range.start.min(text.len()));
            boundaries.insert(range.end.min(text.len()));
        }
        let boundary_list: Vec<usize> = boundaries.into_iter().collect();
        let font_system = text_fonts().lock().map_err(|_| ()).ok();
        let Some(font_system) = font_system else {
            return json!({"error":"Font system unavailable"});
        };
        let mut font_system = font_system;
        let attrs = Attrs::new()
            .family(family)
            .weight(Weight(weight))
            .style(if italic { Style::Italic } else { Style::Normal });
        let mut buffer = Buffer::new(&mut font_system, Metrics::new(font_size, line_height));
        let width_opt = if max_width > 1.0 { Some(max_width) } else { None };
        buffer.set_size(&mut font_system, width_opt, None);
        let mut spans: Vec<(&str, Attrs)> = Vec::new();
        for pair in boundary_list.windows(2) {
            let (start, end) = (pair[0], pair[1]);
            if start >= end {
                continue;
            }
            let mut segment_attrs = attrs;
            for range in &ranges {
                if range.start <= start && start < range.end {
                    if let Some(range_italic) = range.italic {
                        segment_attrs = segment_attrs.style(if range_italic {
                            Style::Italic
                        } else {
                            Style::Normal
                        });
                    }
                    if let Some(range_weight) = range.weight {
                        segment_attrs = segment_attrs.weight(Weight(range_weight));
                    }
                    if let Some(ref range_family) = range.family {
                        segment_attrs = segment_attrs.family(Family::Name(range_family));
                    }
                }
            }
            spans.push((&text[start..end], segment_attrs));
        }
        if spans.is_empty() {
            spans.push((text, attrs));
        }
        buffer.set_rich_text(&mut font_system, spans, attrs, Shaping::Advanced);
        buffer.shape_until_scroll(&mut font_system, false);

        let mut lines: Vec<Value> = vec![];
        let mut widest: f32 = 0.0;
        for run in buffer.layout_runs() {
            widest = widest.max(run.line_w);
        }
        let limit = width_opt.unwrap_or(widest.max(1.0));
        for run in buffer.layout_runs() {
            let offset = match alignment {
                "center" => ((limit - run.line_w) / 2.0).max(0.0),
                "end" => (limit - run.line_w).max(0.0),
                _ => 0.0,
            };
            let mut clusters: Vec<Value> = vec![];
            let mut last_start: Option<(usize, usize)> = None;
            for glyph in run.glyphs {
                let range = glyph.start.min(run.text.len())..glyph.end.min(run.text.len());
                if range.is_empty() {
                    continue;
                }
                let cluster_text = &run.text[range.clone()];
                if last_start == Some((glyph.start, glyph.end)) {
                    continue;
                }
                last_start = Some((glyph.start, glyph.end));
                let mut cluster = json!({
                    "text": cluster_text,
                    "x": (glyph.x + offset) as f64,
                });
                let mut italic_opt: Option<bool> = None;
                let mut weight_opt: Option<u16> = None;
                let mut color_opt: Option<[f64; 4]> = None;
                let mut underline = false;
                let mut strikethrough = false;
                for range_style in &ranges {
                    if range_style.start <= glyph.start && glyph.start < range_style.end {
                        if let Some(value) = range_style.italic {
                            italic_opt = Some(value);
                        }
                        if let Some(value) = range_style.weight {
                            weight_opt = Some(value);
                        }
                        if let Some(value) = range_style.color {
                            color_opt = Some(value);
                        }
                        underline |= range_style.underline;
                        strikethrough |= range_style.strikethrough;
                    }
                }
                if let Some(value) = italic_opt {
                    cluster["italic"] = json!(value);
                }
                if let Some(value) = weight_opt {
                    cluster["weight"] = json!(value);
                }
                if let Some(value) = color_opt {
                    cluster["color"] = json!(value);
                }
                if underline {
                    cluster["underline"] = json!(true);
                }
                if strikethrough {
                    cluster["strikethrough"] = json!(true);
                }
                clusters.push(cluster);
            }
            lines.push(json!({
                "baseline": run.line_y as f64,
                "top": run.line_top as f64,
                "width": run.line_w as f64,
                "clusters": clusters,
            }));
        }
        if lines.is_empty() {
            lines.push(json!({"baseline": 0.0, "top": 0.0, "width": 0.0, "clusters": []}));
        }
        let height = (lines.len() as f32 * line_height).max(line_height);
        json!({
            "width": limit.max(1.0),
            "height": height,
            "lineHeight": line_height,
            "widestLine": widest.max(0.0),
            "lines": lines,
        })
    }));
    let output = match result {
        Ok(value) => value,
        Err(_) => json!({"error":"Text layout failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}

fn text_fonts() -> &'static std::sync::Mutex<cosmic_text::FontSystem> {
    use std::sync::OnceLock;
    static FONTS: OnceLock<std::sync::Mutex<cosmic_text::FontSystem>> = OnceLock::new();
    FONTS.get_or_init(|| {
        let mut font_system = cosmic_text::FontSystem::new_with_fonts(core::iter::empty());
        {
            let db = font_system.db_mut();
            db.load_fonts_dir("/system/fonts");
            db.load_fonts_dir("/System/Library/Fonts");
            for data in [
                &include_bytes!("../../../crates/rnote-engine/data/fonts/TT2020Base-Regular.ttf")
                    [..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/GrapeNuts-Regular.ttf")
                    [..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/Virgil.ttf")[..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/OpenDyslexic-Regular.ttf")
                    [..],
            ] {
                db.load_font_data(data.to_vec());
            }
            db.set_sans_serif_family("Roboto");
            db.set_serif_family("Noto Serif");
            db.set_monospace_family("Droid Sans Mono");
        }
        std::sync::Mutex::new(font_system)
    })
}

/// Converts SVG data into flat path commands for the Android renderers.
/// Unsupported features (gradients, images, filters) set "fallback": true so
/// the caller can rasterize the SVG instead.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_svg_paths(
    input: *const u8,
    len: usize,
) -> *mut c_char {
    use resvg::usvg::tiny_skia_path::{PathSegment, Transform};
    use resvg::usvg::{Node, Paint};
    fn paint_json(paint: &Paint, opacity: f32) -> Option<Value> {
        let opacity = opacity.clamp(0.0, 1.0);
        match paint {
            Paint::Color(color) => Some(json!([
                color.red as f64 / 255.0,
                color.green as f64 / 255.0,
                color.blue as f64 / 255.0,
                opacity as f64
            ])),
            Paint::LinearGradient(gradient) => {
                let stops = gradient_stops(gradient.stops(), opacity);
                let transform = gradient.transform();
                Some(json!({
                    "type": "linear",
                    "x1": gradient.x1() as f64,
                    "y1": gradient.y1() as f64,
                    "x2": gradient.x2() as f64,
                    "y2": gradient.y2() as f64,
                    "spread": spread_name(gradient.spread_method()),
                    "stops": stops,
                    "transform": [
                        transform.sx as f64,
                        transform.ky as f64,
                        transform.kx as f64,
                        transform.sy as f64,
                        transform.tx as f64,
                        transform.ty as f64,
                    ],
                }))
            }
            Paint::RadialGradient(gradient) => {
                let stops = gradient_stops(gradient.stops(), opacity);
                let transform = gradient.transform();
                Some(json!({
                    "type": "radial",
                    "cx": gradient.cx() as f64,
                    "cy": gradient.cy() as f64,
                    "r": gradient.r().get() as f64,
                    "fx": gradient.fx() as f64,
                    "fy": gradient.fy() as f64,
                    "spread": spread_name(gradient.spread_method()),
                    "stops": stops,
                    "transform": [
                        transform.sx as f64,
                        transform.ky as f64,
                        transform.kx as f64,
                        transform.sy as f64,
                        transform.tx as f64,
                        transform.ty as f64,
                    ],
                }))
            }
            Paint::Pattern(_) => None,
        }
    }
    fn spread_name(spread: resvg::usvg::SpreadMethod) -> &'static str {
        match spread {
            resvg::usvg::SpreadMethod::Pad => "pad",
            resvg::usvg::SpreadMethod::Reflect => "reflect",
            resvg::usvg::SpreadMethod::Repeat => "repeat",
        }
    }
    fn gradient_stops(stops: &[resvg::usvg::Stop], opacity: f32) -> Vec<Value> {
        stops
            .iter()
            .map(|stop| {
                let color = stop.color();
                json!([
                    stop.offset().get() as f64,
                    color.red as f64 / 255.0,
                    color.green as f64 / 255.0,
                    color.blue as f64 / 255.0,
                    (stop.opacity().get() * opacity) as f64
                ])
            })
            .collect()
    }
    fn segments_of(path: &resvg::usvg::Path, transform: Transform) -> Option<Vec<Value>> {
        let transformed = path.data().clone().transform(transform)?;
        let mut segments = vec![];
        for segment in transformed.segments() {
            match segment {
                PathSegment::MoveTo(point) => {
                    segments.push(json!([0, point.x, point.y]));
                }
                PathSegment::LineTo(point) => {
                    segments.push(json!([1, point.x, point.y]));
                }
                PathSegment::QuadTo(control, point) => {
                    segments.push(json!([2, control.x, control.y, point.x, point.y]));
                }
                PathSegment::CubicTo(control1, control2, point) => {
                    segments.push(json!([
                        3,
                        control1.x,
                        control1.y,
                        control2.x,
                        control2.y,
                        point.x,
                        point.y
                    ]));
                }
                PathSegment::Close => segments.push(json!([4])),
            }
        }
        if segments.is_empty() {
            None
        } else {
            Some(segments)
        }
    }
    fn emit_path(
        path: &resvg::usvg::Path,
        transform: Transform,
        commands: &mut Vec<Value>,
        fallback: &mut bool,
    ) {
        let fill = match path.fill() {
            Some(fill) => match paint_json(fill.paint(), fill.opacity().get()) {
                Some(paint) => Some((paint, fill.rule())),
                None => {
                    *fallback = true;
                    return;
                }
            },
            None => None,
        };
        let stroke = match path.stroke() {
            Some(stroke) => match paint_json(stroke.paint(), stroke.opacity().get()) {
                Some(paint) => Some((paint, stroke)),
                None => {
                    *fallback = true;
                    return;
                }
            },
            None => None,
        };
        if fill.is_none() && stroke.is_none() {
            return;
        }
        let Some(segments) = segments_of(path, transform) else {
            return;
        };
        let mut command = json!({"path": segments});
        if let Some((color, rule)) = fill {
            command["fill"] = color;
            command["evenOdd"] = json!(matches!(
                rule,
                resvg::usvg::FillRule::EvenOdd
            ));
        }
        if let Some((color, stroke)) = stroke {
            command["stroke"] = color;
            command["width"] = json!(stroke.width().get() as f64);
            command["cap"] = json!(match stroke.linecap() {
                resvg::usvg::LineCap::Butt => "butt",
                resvg::usvg::LineCap::Round => "round",
                resvg::usvg::LineCap::Square => "square",
            });
            command["join"] = json!(match stroke.linejoin() {
                resvg::usvg::LineJoin::Miter | resvg::usvg::LineJoin::MiterClip => "miter",
                resvg::usvg::LineJoin::Round => "round",
                resvg::usvg::LineJoin::Bevel => "bevel",
            });
            command["miter"] = json!(stroke.miterlimit().get() as f64);
            if let Some(dash) = stroke.dasharray() {
                command["dash"] = json!(dash.iter().map(|v| *v as f64).collect::<Vec<_>>());
                command["dashOffset"] = json!(stroke.dashoffset() as f64);
            }
        }
        commands.push(command);
    }
    fn check_group(group: &resvg::usvg::Group, fallback: &mut bool) {
        if group.opacity().get() < 0.999
            || group.clip_path().is_some()
            || group.mask().is_some()
            || !group.filters().is_empty()
            || !matches!(group.blend_mode(), resvg::usvg::BlendMode::Normal)
        {
            *fallback = true;
        }
    }
    fn walk_node(
        node: &Node,
        commands: &mut Vec<Value>,
        fallback: &mut bool,
    ) {
        match node {
            Node::Group(group) => {
                check_group(group, fallback);
                for child in group.children() {
                    walk_node(child, commands, fallback);
                }
            }
            Node::Path(path) => {
                emit_path(path, path.abs_transform(), commands, fallback)
            }
            Node::Image(_) => *fallback = true,
            Node::Text(text) => {
                walk_flattened_group(
                    text.flattened(),
                    text.abs_transform(),
                    commands,
                    fallback,
                );
            }
        }
    }
    fn walk_flattened_group(
        group: &resvg::usvg::Group,
        base: Transform,
        commands: &mut Vec<Value>,
        fallback: &mut bool,
    ) {
        check_group(group, fallback);
        let transform = base.pre_concat(group.transform());
        for child in group.children() {
            match child {
                Node::Group(child_group) => {
                    walk_flattened_group(child_group, transform, commands, fallback)
                }
                Node::Path(path) => emit_path(path, transform, commands, fallback),
                Node::Image(_) => *fallback = true,
                Node::Text(text) => walk_flattened_group(
                    text.flattened(),
                    transform.pre_concat(text.abs_transform()),
                    commands,
                    fallback,
                ),
            }
        }
    }
    let result = catch_unwind(AssertUnwindSafe(|| -> Value {
        if input.is_null() {
            return json!({"error":"Missing input"});
        }
        let data = unsafe { std::slice::from_raw_parts(input, len) };
        let options = resvg::usvg::Options {
            fontdb: svg_fonts(),
            ..Default::default()
        };
        let Ok(tree) = resvg::usvg::Tree::from_data(data, &options) else {
            return json!({"error":"Could not parse the SVG"});
        };
        let mut commands = vec![];
        let mut fallback = false;
        walk_node(
            &Node::Group(Box::new(tree.root().clone())),
            &mut commands,
            &mut fallback,
        );
        let size = tree.size();
        json!({
            "fallback": fallback,
            "width": size.width() as f64,
            "height": size.height() as f64,
            "commands": commands,
        })
    }));
    let output = match result {
        Ok(value) => value,
        Err(_) => json!({"error":"SVG path conversion failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}

fn svg_fonts() -> std::sync::Arc<resvg::usvg::fontdb::Database> {
    static FONTS: std::sync::OnceLock<std::sync::Arc<resvg::usvg::fontdb::Database>> =
        std::sync::OnceLock::new();
    FONTS
        .get_or_init(|| {
            let mut fonts = resvg::usvg::fontdb::Database::new();
            // Android system fonts plus the fonts shipped with Rnote.
            fonts.load_fonts_dir("/system/fonts");
            for data in [
                &include_bytes!("../../../crates/rnote-engine/data/fonts/TT2020Base-Regular.ttf")
                    [..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/GrapeNuts-Regular.ttf")
                    [..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/Virgil.ttf")[..],
                &include_bytes!("../../../crates/rnote-engine/data/fonts/OpenDyslexic-Regular.ttf")
                    [..],
            ] {
                fonts.load_font_data(data.to_vec());
            }
            fonts.set_sans_serif_family("Roboto");
            std::sync::Arc::new(fonts)
        })
        .clone()
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_string_free(value: *mut c_char) {
    if !value.is_null() {
        drop(unsafe { CString::from_raw(value) });
    }
}

/// Run captured pointer samples through Rnote's original stroke modeler.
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

mod shape_builder;

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_model_path(input: *const c_char) -> *mut c_char {
    unsafe { rnote_build_path(input, 2) }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_core_version() -> *mut c_char {
    CString::new(env!("CARGO_PKG_VERSION")).unwrap().into_raw()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn take_string(output: *mut c_char) -> String {
        assert!(!output.is_null());
        let text = unsafe { CStr::from_ptr(output) }.to_str().unwrap().to_owned();
        unsafe { rnote_string_free(output) };
        text
    }

    fn call_build_path(samples: &Value, mode: i32) -> Value {
        let input = CString::new(samples.to_string()).unwrap();
        let output = unsafe { rnote_build_path(input.as_ptr(), mode) };
        serde_json::from_str(&take_string(output)).unwrap()
    }

    #[test]
    fn string_free_is_safe_on_null() {
        unsafe { rnote_string_free(std::ptr::null_mut()) };
    }

    #[test]
    fn core_version_round_trips_through_c_abi() {
        let version = take_string(unsafe { rnote_core_version() });
        assert_eq!(version, env!("CARGO_PKG_VERSION"));
    }

    #[test]
    fn build_path_modes_emit_pen_path_json() {
        let samples = json!([
            {"pos":[20.0,20.0],"pressure":0.3},
            {"pos":[60.0,25.0],"pressure":0.5},
            {"pos":[100.0,45.0],"pressure":0.7},
            {"pos":[140.0,40.0],"pressure":0.8},
            {"pos":[180.0,60.0],"pressure":0.9}
        ]);
        for mode in 0..=2 {
            let value = call_build_path(&samples, mode);
            assert!(value.get("error").is_none(), "mode {mode}: {value}");
            assert_eq!(value["start"]["pos"], json!([20.0, 20.0]), "mode {mode}");
            assert!(
                !value["segments"].as_array().unwrap().is_empty(),
                "mode {mode}: {value}"
            );
        }
    }

    #[test]
    fn compose_rejects_unknown_object() {
        assert!(compose(json!({"unknown":{}})).is_err());
        assert!(compose(json!({})).is_err());
    }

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
    fn transform_moves_brush_and_shape() {
        let brush = json!({"brushstroke":{"path":{"start":{"pos":[0,0],"pressure":0.5},"segments":[{"lineto":{"end":{"pos":[10,0],"pressure":0.5}}}]},"style":{"smooth":{"stroke_width":2}}}});
        let request = json!({"value":brush,"ops":[{"type":"translate","dx":100,"dy":50}]});
        let ptr = unsafe {
            rnote_transform_json(CString::new(request.to_string()).unwrap().as_ptr())
        };
        let out: Value = serde_json::from_str(&take_string(ptr)).unwrap();
        assert_eq!(out["brushstroke"]["path"]["start"]["pos"], json!([100.0, 50.0]));
        let shape = json!({"shapestroke":{"shape":{"rect":{"cuboid":{"half_extents":[10,5]},"affine":[1,0,0,1,0,0]}},"style":{"smooth":{"stroke_width":2}}}});
        let request = json!({"value":shape,"ops":[{"type":"scale","sx":2.0,"sy":2.0,"center":[0.0,0.0]}]});
        let ptr = unsafe { rnote_transform_json(CString::new(request.to_string()).unwrap().as_ptr()) };
        let out: Value = serde_json::from_str(&take_string(ptr)).unwrap();
        assert!(out.get("error").is_none(), "{out}");
        // Shapes keep their geometry and carry the transform in the affine.
        let affine = out["shapestroke"]["shape"]["rect"]["affine"].as_array().unwrap();
        assert_eq!(affine[0], json!(2.0));
        assert_eq!(affine[3], json!(2.0));
    }

    #[test]
    fn svg_rasterizes_to_png_and_reports_size() {
        let svg = br##"<svg xmlns="http://www.w3.org/2000/svg" width="10" height="5"><rect width="10" height="5" fill="#ff0000"/></svg>"##;
        let mut width = 0f64;
        let mut height = 0f64;
        assert!(unsafe {
            rnote_svg_size(svg.as_ptr(), svg.len(), &mut width, &mut height)
        });
        assert!((width - 10.0).abs() < 0.01);
        assert!((height - 5.0).abs() < 0.01);

        let mut length = 0usize;
        let pointer = unsafe { rnote_svg_png(svg.as_ptr(), svg.len(), 64, &mut length) };
        assert!(!pointer.is_null());
        let bytes = unsafe { std::slice::from_raw_parts(pointer, length) };
        assert_eq!(&bytes[..8], b"\x89PNG\r\n\x1a\n");
        unsafe { rnote_bytes_free(pointer, length) };
    }

    #[test]
    fn text_layout_shapes_lines_and_clusters() {
        let request = json!({
            "text": "Hello world",
            "fontSize": 32.0,
            "maxWidth": 400.0
        })
        .to_string();
        let pointer =
            unsafe { rnote_text_layout(request.as_ptr(), request.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        assert!(value["error"].is_null(), "layout failed: {value}");
        let lines = value["lines"].as_array().unwrap();
        assert_eq!(lines.len(), 1);
        let clusters = lines[0]["clusters"].as_array().unwrap();
        assert!(!clusters.is_empty());
        assert!(clusters[0]["x"].as_f64().unwrap() >= 0.0);
        assert!(
            clusters.last().unwrap()["x"].as_f64().unwrap()
                > clusters[0]["x"].as_f64().unwrap()
        );
        assert!(value["width"].as_f64().unwrap() > 0.0);

        let narrow = json!({
            "text": "one two three four five six seven",
            "fontSize": 32.0,
            "maxWidth": 100.0
        })
        .to_string();
        let pointer =
            unsafe { rnote_text_layout(narrow.as_ptr(), narrow.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        assert!(value["lines"].as_array().unwrap().len() > 1);

        let centered = json!({
            "text": "Hi",
            "fontSize": 32.0,
            "maxWidth": 400.0,
            "alignment": "center"
        })
        .to_string();
        let pointer =
            unsafe { rnote_text_layout(centered.as_ptr(), centered.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        let x = value["lines"][0]["clusters"][0]["x"].as_f64().unwrap();
        assert!(x > 1.0, "center alignment must offset the line: {x}");
    }

    #[test]
    fn text_layout_applies_ranged_attributes() {
        let request = json!({
            "text": "Hello world",
            "fontSize": 32.0,
            "maxWidth": 600.0,
            "ranges": [{
                "start": 0,
                "end": 5,
                "italic": true,
                "weight": 700,
                "color": [1.0, 0.0, 0.0, 1.0],
                "underline": true
            }]
        })
        .to_string();
        let pointer = unsafe { rnote_text_layout(request.as_ptr(), request.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        assert!(value["error"].is_null(), "layout failed: {value}");
        let clusters = value["lines"][0]["clusters"].as_array().unwrap();
        let italic_cluster = clusters.iter().find(|c| c["text"] == "H").unwrap();
        assert_eq!(italic_cluster["italic"], true);
        assert_eq!(italic_cluster["weight"], 700);
        assert_eq!(italic_cluster["underline"], true);
        assert_eq!(italic_cluster["color"][0], 1.0);
        let plain_cluster = clusters.iter().find(|c| c["text"] == "w").unwrap();
        assert!(plain_cluster.get("italic").is_none());
        assert!(plain_cluster.get("weight").is_none());
    }

    #[test]
    fn svg_paths_convert_solid_geometry_and_gradients() {
        let svg = br##"<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><rect width="10" height="10" fill="#ff0000"/></svg>"##;
        let pointer = unsafe { rnote_svg_paths(svg.as_ptr(), svg.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        assert_eq!(value["fallback"], false);
        assert_eq!(value["commands"].as_array().unwrap().len(), 1);
        assert_eq!(value["commands"][0]["fill"][0], 1.0);

        let gradient = br##"<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"><defs><linearGradient id="g"><stop offset="0" stop-color="#ff0000"/><stop offset="1" stop-color="#0000ff"/></linearGradient></defs><rect width="10" height="10" fill="url(#g)"/></svg>"##;
        let pointer = unsafe { rnote_svg_paths(gradient.as_ptr(), gradient.len()) };
        let value: Value = serde_json::from_str(&take_string(pointer)).unwrap();
        assert_eq!(value["fallback"], false);
        let fill = &value["commands"][0]["fill"];
        assert_eq!(fill["type"], "linear");
        assert_eq!(fill["stops"].as_array().unwrap().len(), 2);
        assert_eq!(fill["stops"][0][1], 1.0);
    }

    #[test]
    fn invalid_input_reports_error() {
        assert!(compose(json!({"brushstroke":{}})).is_err());
    }
}
