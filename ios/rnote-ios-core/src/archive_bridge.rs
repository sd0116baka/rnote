#[path = "../../../crates/rnote-engine/src/fileformats/rnoteformat/archive.rs"]
mod archive;
use serde::{
    Serialize, Serializer,
    ser::{Error, SerializeSeq},
};
use serde_json::{Value, value::RawValue};
use std::{
    ffi::{CStr, c_char, c_void},
    fs::File,
    io::BufWriter,
};

type Fetch = unsafe extern "C" fn(*mut c_void, usize, bool, *mut c_void) -> bool;

// Swift owns the snapshot for the duration of this synchronous call.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_archive_bytes(sink: *mut c_void, bytes: *const u8, len: usize) {
    let buffer = unsafe { &mut *sink.cast::<Vec<u8>>() };
    buffer.extend_from_slice(unsafe { std::slice::from_raw_parts(bytes, len) });
}

struct Components {
    ctx: *mut c_void,
    count: usize,
    chrono: bool,
    fetch: Fetch,
}
impl Serialize for Components {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        #[derive(Serialize)]
        struct Component<T> {
            value: T,
            version: u32,
        }
        #[derive(Serialize)]
        struct Chrono<'a> {
            t: usize,
            layer: &'a RawValue,
        }
        let mut seq = serializer.serialize_seq(Some(self.count + 1))?;
        seq.serialize_element(&Component {
            value: Value::Null,
            version: 0,
        })?;
        let mut buffer = Vec::<u8>::new();
        for i in 0..self.count {
            buffer.clear();
            if !unsafe {
                (self.fetch)(
                    self.ctx,
                    i,
                    self.chrono,
                    (&mut buffer as *mut Vec<u8>).cast(),
                )
            } {
                return Err(S::Error::custom("invalid stroke data"));
            }
            let raw: &RawValue = serde_json::from_slice(&buffer).map_err(S::Error::custom)?;
            if self.chrono {
                seq.serialize_element(&Component {
                    value: Chrono {
                        t: i + 1,
                        layer: raw,
                    },
                    version: 1,
                })?;
            } else {
                seq.serialize_element(&Component {
                    value: raw,
                    version: 1,
                })?;
            }
        }
        seq.end()
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn rnote_write_archive(
    path: *const c_char,
    meta: *const u8,
    len: usize,
    count: usize,
    ctx: *mut c_void,
    fetch: Fetch,
) -> bool {
    #[derive(Serialize)]
    struct Snapshot {
        #[serde(flatten)]
        meta: Value,
        stroke_components: Components,
        chrono_components: Components,
        chrono_counter: usize,
    }
    #[derive(Serialize)]
    struct Data {
        engine_snapshot: Snapshot,
    }
    let Ok(path) = unsafe { CStr::from_ptr(path) }.to_str() else {
        return false;
    };
    let Ok(meta) = serde_json::from_slice(unsafe { std::slice::from_raw_parts(meta, len) }) else {
        return false;
    };
    let Ok(file) = File::create(path) else {
        return false;
    };
    let components = |chrono| Components {
        ctx,
        count,
        chrono,
        fetch,
    };
    let wrapper = archive::RnotefileWrapper {
        version: "0.15.0",
        data: Data {
            engine_snapshot: Snapshot {
                meta,
                stroke_components: components(false),
                chrono_components: components(true),
                chrono_counter: count + 1,
            },
        },
    };
    use std::io::Write;
    archive::write(BufWriter::new(file), &wrapper)
        .and_then(|mut w| w.flush())
        .is_ok()
}
