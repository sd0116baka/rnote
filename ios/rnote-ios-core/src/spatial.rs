// The iPad document's array index is its chronological key until a structural edit.
type StrokeKey = usize;
#[allow(dead_code)]
#[path = "../../../crates/rnote-engine/src/store/keytree.rs"]
mod keytree;
#[path = "../../../crates/rnote-engine/src/store/stroke_order.rs"]
mod stroke_order;
use keytree::KeyTree;
use p2d::{bounding_volume::Aabb, math::Vector2};
use stroke_order::{ChronoComponent, StrokeLayer};

#[repr(C)]
pub struct Entry {
    x0: f64,
    y0: f64,
    x1: f64,
    y1: f64,
    layer: i64,
}
impl Entry {
    fn bounds(&self) -> Aabb {
        Aabb::new(
            Vector2::new(self.x0, self.y0),
            Vector2::new(self.x1, self.y1),
        )
    }
    fn order(&self, time: usize) -> ChronoComponent {
        let layer = match self.layer {
            -3 => StrokeLayer::Document,
            -2 => StrokeLayer::Image,
            -1 => StrokeLayer::Highlighter,
            n => StrokeLayer::UserLayer(n as u32),
        };
        ChronoComponent::new(time as u32, layer)
    }
}

#[derive(Default)]
pub struct Index {
    tree: KeyTree,
    order: Vec<ChronoComponent>,
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_index_new(entries: *const Entry, count: usize) -> *mut Index {
    let mut index = Index::default();
    if count > 0 {
        let entries = unsafe { std::slice::from_raw_parts(entries, count) };
        index.tree.rebuild_from_vec(
            entries
                .iter()
                .enumerate()
                .map(|(i, e)| (i, e.bounds()))
                .collect(),
        );
        index.order = entries
            .iter()
            .enumerate()
            .map(|(i, e)| e.order(i))
            .collect();
    }
    Box::into_raw(Box::new(index))
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_index_add(index: &mut Index, entry: Entry) {
    let key = index.order.len();
    index.tree.insert_with_key(key, entry.bounds());
    index.order.push(entry.order(key));
}
#[unsafe(no_mangle)]
pub extern "C" fn rnote_index_query(
    index: &Index,
    area: Entry,
    all: bool,
    len: &mut usize,
) -> *mut usize {
    let mut keys = if all {
        (0..index.order.len()).collect()
    } else {
        index.tree.keys_intersecting_bounds(area.bounds())
    };
    keys.sort_unstable_by(|&a, &b| index.order[a].draw_order(&index.order[b]));
    *len = keys.len();
    Box::into_raw(keys.into_boxed_slice()) as *mut usize
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_index_results_free(keys: *mut usize, len: usize) {
    drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(keys, len)) });
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_index_free(index: *mut Index) {
    drop(unsafe { Box::from_raw(index) });
}
