fn main() {
    let args: Vec<_> = std::env::args().collect();
    let data = std::fs::read(&args[1]).unwrap();
    let mut len = 0;
    let ptr = unsafe { rnote_ios_core::rnote_svg_png(data.as_ptr(), data.len(), 1024, &mut len) };
    assert!(!ptr.is_null());
    std::fs::write(&args[2], unsafe { std::slice::from_raw_parts(ptr, len) }).unwrap();
    unsafe { rnote_ios_core::rnote_bytes_free(ptr, len) };
}
