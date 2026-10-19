//! Replays native pointer events through the unmodified upstream shape state machines.
use super::*;
use rnote_compose::{
    Constraints, PenEvent,
    builders::buildable::{Buildable, BuilderCreator, BuilderProgress, Previewable},
    builders::*,
    penevent::KeyboardKey,
    penpath::Element,
};
use std::{collections::HashSet, time::Instant};
macro_rules! builders {
    ($($variant:ident: $ty:ty => $name:literal),+ $(,)?) => {
        enum Builder { $($variant($ty)),+ }
        impl Builder {
            fn new(name:&str,element:Element)->Option<Self> {
                Some(match name { $($name => Self::$variant(<$ty>::start(element,Instant::now())),)+ _=>return None })
            }
            fn event(&mut self,event:PenEvent,constraints:Constraints)->BuilderProgress<Shape> {
                match self { $(Self::$variant(b)=>b.handle_event(event,Instant::now(),constraints).progress),+ }
            }
            fn preview(&self,cx:&mut Recording,style:&Style,zoom:f64) {
                match self { $(Self::$variant(b)=>b.draw_preview(cx,style,zoom)),+ }
            }
            fn bounds(&self,style:&Style,zoom:f64)->[f64;4] {
                let bounds=match self { $(Self::$variant(b)=>b.bounds(style,zoom)),+ };
                bounds.map(|b|[b.mins.x,b.mins.y,b.maxs.x,b.maxs.y]).unwrap_or([0.;4])
            }
        }
    }
}
builders! {
    Line:LineBuilder=>"line", Arrow:ArrowBuilder=>"arrow", Rectangle:RectangleBuilder=>"rect",
    Ellipse:EllipseBuilder=>"ellipse", Foci:FociEllipseBuilder=>"foci_ellipse", Grid:GridBuilder=>"grid",
    Coordinate2:CoordSystem2DBuilder=>"coords_2d", Coordinate3:CoordSystem3DBuilder=>"coords_3d",
    Quadrant:QuadrantCoordSystem2DBuilder=>"quadrant", Quad:QuadBezBuilder=>"quadbez",
    Cubic:CubBezBuilder=>"cubbez", Polyline:PolylineBuilder=>"polyline", Polygon:PolygonBuilder=>"polygon",
}
pub fn replay(input: Value) -> Result<Value, String> {
    let events = input["events"].as_array().ok_or("Missing pointer events")?;
    let first = events.first().ok_or("Empty event list")?;
    let element: Element = serde_json::from_value(first.clone()).map_err(|e| e.to_string())?;
    let mut builder = Builder::new(input["kind"].as_str().unwrap_or("line"), element)
        .ok_or("Unknown shape builder")?;
    let style: Style = serde_json::from_value(input["style"].clone()).map_err(|e| e.to_string())?;
    let constraints: Constraints =
        serde_json::from_value(input.get("constraints").cloned().unwrap_or(json!({})))
            .map_err(|e| e.to_string())?;
    let zoom = input["zoom"].as_f64().unwrap_or(1.).max(0.1);
    let mut shapes = vec![];
    let mut finished = false;
    for value in events.iter().skip(1) {
        let element: Element = serde_json::from_value(value.clone()).map_err(|e| e.to_string())?;
        let event = match value["phase"].as_str().unwrap_or("down") {
            "up" => PenEvent::Up {
                element,
                modifier_keys: HashSet::new(),
            },
            "finish" => PenEvent::KeyPressed {
                keyboard_key: KeyboardKey::CarriageReturn,
                modifier_keys: HashSet::new(),
            },
            _ => PenEvent::Down {
                element,
                modifier_keys: HashSet::new(),
            },
        };
        match builder.event(event, constraints.clone()) {
            BuilderProgress::Finished(s) => {
                shapes.extend(s);
                finished = true;
                break;
            }
            BuilderProgress::EmitContinue(s) => shapes.extend(s),
            BuilderProgress::InProgress => {}
        }
    }
    let strokes: Vec<_> = shapes
        .into_iter()
        .map(|shape| json!({"shapestroke":{"shape":shape,"style":style}}))
        .collect();
    let mut recording = Recording::new();
    if !finished {
        builder.preview(&mut recording, &style, zoom);
    }
    Ok(
        json!({"finished":finished,"strokes":strokes,"commands":recording.commands,"bounds":builder.bounds(&style,zoom)}),
    )
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_build_shape_json(input: *const c_char) -> *mut c_char {
    let result = catch_unwind(AssertUnwindSafe(|| {
        if input.is_null() {
            return Err("Missing input".to_string());
        }
        let value = serde_json::from_slice(unsafe { CStr::from_ptr(input) }.to_bytes())
            .map_err(|e| e.to_string())?;
        replay(value)
    }));
    let output = match result {
        Ok(Ok(value)) => value,
        Ok(Err(e)) => json!({"error":e}),
        Err(_) => json!({"error":"Shape builder failed"}),
    };
    CString::new(output.to_string()).unwrap().into_raw()
}
#[cfg(test)]
mod tests {
    use super::*;

    fn sample(pos: [f64; 2], phase: &str) -> Value {
        json!({"phase": phase, "pos": pos, "pressure": 1.0})
    }

    fn drag(start: [f64; 2], end: [f64; 2]) -> Vec<Value> {
        vec![sample(start, "down"), sample(end, "down"), sample(end, "up")]
    }

    fn run(kind: &str, events: Vec<Value>) -> Value {
        replay(json!({"kind": kind, "style": {"smooth": {}}, "events": events})).unwrap()
    }

    fn assert_finished(result: &Value, strokes: usize) {
        assert_eq!(result["finished"], true, "{result}");
        assert_eq!(result["strokes"].as_array().unwrap().len(), strokes);
    }

    #[test]
    fn line_replay_finishes_after_one_drag() {
        assert_finished(&run("line", drag([10., 10.], [90., 70.])), 1);
    }

    #[test]
    fn arrow_replay_finishes_after_one_drag() {
        assert_finished(&run("arrow", drag([10., 10.], [90., 70.])), 1);
    }

    #[test]
    fn rect_replay_finishes_after_one_drag() {
        assert_finished(&run("rect", drag([10., 10.], [90., 70.])), 1);
    }

    #[test]
    fn ellipse_replay_finishes_after_one_drag() {
        assert_finished(&run("ellipse", drag([10., 10.], [90., 70.])), 1);
    }

    #[test]
    fn coordinate_2d_replay_emits_four_axes() {
        assert_finished(&run("coords_2d", drag([10., 10.], [90., 70.])), 4);
    }

    #[test]
    fn quadrant_replay_emits_two_axes() {
        assert_finished(&run("quadrant", drag([10., 10.], [90., 70.])), 2);
    }

    #[test]
    fn quadratic_bezier_replay_waits_for_control_and_end() {
        let result = run(
            "quadbez",
            vec![
                sample([10., 10.], "down"),
                sample([60., 0.], "down"),
                sample([60., 0.], "up"),
                sample([110., 50.], "down"),
                sample([110., 50.], "up"),
            ],
        );
        assert_finished(&result, 1);
    }

    #[test]
    fn polyline_replay_finishes_on_return_key() {
        let result = run(
            "polyline",
            vec![
                sample([10., 10.], "down"),
                sample([60., 20.], "down"),
                sample([60., 20.], "up"),
                sample([120., 10.], "down"),
                sample([120., 10.], "up"),
                sample([120., 10.], "finish"),
            ],
        );
        assert_finished(&result, 1);
    }

    #[test]
    fn polygon_replay_finishes_on_return_key() {
        let result = run(
            "polygon",
            vec![
                sample([10., 10.], "down"),
                sample([80., 20.], "down"),
                sample([80., 20.], "up"),
                sample([60., 90.], "down"),
                sample([60., 90.], "up"),
                sample([60., 90.], "finish"),
            ],
        );
        assert_finished(&result, 1);
    }

    #[test]
    fn grid_replay_finishes_after_cell_and_drag() {
        let result = run(
            "grid",
            vec![
                sample([10., 10.], "down"),
                sample([130., 120.], "down"),
                sample([130., 120.], "up"),
                sample([200., 200.], "down"),
                sample([260., 240.], "down"),
                sample([260., 240.], "up"),
            ],
        );
        assert_eq!(result["finished"], true, "{result}");
        assert!(!result["strokes"].as_array().unwrap().is_empty());
    }

    #[test]
    fn foci_ellipse_replay_finishes_after_foci_and_point() {
        let result = run(
            "foci_ellipse",
            vec![
                sample([10., 10.], "down"),
                sample([60., 10.], "down"),
                sample([60., 10.], "up"),
                sample([100., 10.], "down"),
                sample([100., 10.], "up"),
                sample([80., 70.], "down"),
                sample([80., 70.], "up"),
            ],
        );
        assert_finished(&result, 1);
    }

    #[test]
    fn unknown_builder_reports_error() {
        assert!(replay(json!({"kind": "unknown", "events": [{"pos":[0,0]}]})).is_err());
    }

    #[test]
    fn coordinate_3d_uses_six_upstream_axes() {
        let result=replay(json!({"kind":"coords_3d","style":{"smooth":{}},"events":[{"phase":"down","pos":[10,10],"pressure":1},{"phase":"down","pos":[100,100],"pressure":1},{"phase":"up","pos":[100,100],"pressure":1}]})).unwrap();
        assert_eq!(result["finished"], true);
        assert_eq!(result["strokes"].as_array().unwrap().len(), 6);
    }
    #[test]
    fn cubic_waits_for_three_drags() {
        let mut events = vec![json!({"phase":"down","pos":[0,0],"pressure":1})];
        for (i, p) in [[50, 100], [100, -50], [200, 0]].into_iter().enumerate() {
            events.push(json!({"phase":"down","pos":p,"pressure":1}));
            events.push(json!({"phase":"up","pos":p,"pressure":1}));
            let result =
                replay(json!({"kind":"cubbez","style":{"smooth":{}},"events":events})).unwrap();
            assert_eq!(result["finished"], i == 2);
        }
    }
}
