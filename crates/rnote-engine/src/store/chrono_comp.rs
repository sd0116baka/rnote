// Imports
use super::{StrokeKey, StrokeStore};
use p2d::bounding_volume::Aabb;
use rayon::slice::ParallelSliceMut;
use std::sync::Arc;

#[path = "stroke_order.rs"]
mod stroke_order;
pub use stroke_order::{ChronoComponent, StrokeLayer};

/// Systems that are related to their chronological ordering.
impl StrokeStore {
    pub(crate) fn update_chrono_to_last(&mut self, key: StrokeKey) {
        if let Some(chrono_comp) = Arc::make_mut(&mut self.chrono_components).get_mut(key) {
            self.chrono_counter += 1;
            Arc::make_mut(chrono_comp).t = self.chrono_counter;
        }
    }

    /// Returns the keys in chronological order, as in first: gets drawn first, last: gets drawn last.
    pub(crate) fn keys_sorted_chrono(&self) -> Vec<StrokeKey> {
        let mut keys = self.stroke_components.keys().collect::<Vec<StrokeKey>>();
        self.sort_keys_chrono(&mut keys);
        keys
    }

    pub(crate) fn keys_sorted_chrono_intersecting_bounds(&self, bounds: Aabb) -> Vec<StrokeKey> {
        let mut keys = self.key_tree.keys_intersecting_bounds(bounds);
        self.sort_keys_chrono(&mut keys);
        keys
    }

    pub(crate) fn keys_sorted_chrono_in_bounds(&self, bounds: Aabb) -> Vec<StrokeKey> {
        let mut keys = self.key_tree.keys_in_bounds(bounds);
        self.sort_keys_chrono(&mut keys);
        keys
    }

    pub(super) fn sort_keys_chrono(&self, keys: &mut [StrokeKey]) {
        let chrono_components = &self.chrono_components;
        keys.par_sort_unstable_by(|&first, &second| {
            if let Some(first_chrono) = chrono_components.get(first)
                && let Some(second_chrono) = chrono_components.get(second)
            {
                first_chrono.draw_order(second_chrono)
            } else {
                std::cmp::Ordering::Equal
            }
        });
    }
}
