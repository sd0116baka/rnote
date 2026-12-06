//! Current Rnote envelope and streaming gzip writer used by desktop and iPad.
use serde::{Deserialize, Serialize};
use std::io::{self, Write};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename = "rnotefile_wrapper")]
pub(crate) struct RnotefileWrapper<V, T> {
    pub(crate) version: V,
    pub(crate) data: T,
}

pub(crate) fn write<W: Write, V: Serialize, T: Serialize>(
    output: W,
    wrapper: &RnotefileWrapper<V, T>,
) -> io::Result<W> {
    let mut encoder = flate2::write::GzEncoder::new(output, flate2::Compression::new(5));
    serde_json::to_writer(&mut encoder, wrapper)?;
    encoder.finish()
}
