# Native Rnote drawing core

This crate exposes upstream Rnote composition, brush-path modeling, all 13 shape
builders and their live previews through the C ABI declared in
`../RnotePad/Core.h`. It also provides SVG rendering, vector SVG-to-PDF conversion
and PDF import using the upstream hayro revision.

`rnote-compose` keeps Cairo enabled by default for desktop builds. This crate
uses `default-features = false` and a platform-neutral Piet command recorder.
The mobile layer owns the returned buffers and frees them through the matching
ABI functions.

Run the native regression tests from the repository root:

```sh
cargo test --manifest-path ios/rnote-ios-core/Cargo.toml --locked
```

The four tests cover pressure-dependent composition, paths, six-axis 3D
construction and the three-drag cubic Bézier state machine.
