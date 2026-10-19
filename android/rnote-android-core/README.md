# rnote-android-core

Rust static library that runs the upstream Rnote drawing core on Android.
It links `crates/rnote-compose` with `default-features = false`.
The library exports a small C ABI.
`android/app/src/main/cpp/rnote_jni.c` wraps the C ABI in JNI.

License: GPL-3.0-or-later, same as upstream Rnote.

## Reuse boundary

These parts run in Rust, in this repository, unchanged:

- Pen path modelers: `builders::PenPathSimpleBuilder`, `PenPathCurvedBuilder`, `PenPathModeledBuilder`.
- Shape state machines: all 13 builders in `crates/rnote-compose/src/builders`.
- Bounds, constraints, style composition and rough/textured rendering, via `rnote-compose`.

These parts do not run here:

- Rasterization, text shaping and PDF/SVG export.
  The Android UI paints the returned display list with the platform `Canvas`.

The JNI shim and Kotlin code only move JSON strings.
They do not change geometry or pressure handling.

## Build

Host build and tests:

```sh
export PATH="$HOME/.cargo/bin:$PATH"
cargo test --manifest-path android/rnote-android-core/Cargo.toml
```

aarch64 Android release build:

```sh
export PATH="$HOME/.cargo/bin:$PATH"
export ANDROID_NDK_HOME=/opt/homebrew/share/android-commandlinetools/ndk/28.2.13676358
export CC_aarch64_linux_android=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android26-clang
export AR_aarch64_linux_android=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/darwin-x86_64/bin/llvm-ar
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=$CC_aarch64_linux_android
cargo build --manifest-path android/rnote-android-core/Cargo.toml \
  --target aarch64-linux-android --release
```

Output: `target/aarch64-linux-android/release/librnote_android_core.a`.

`Cargo.lock` is committed.
Build with `--locked` to reproduce the dependency set.
Use `--manifest-path`; this crate is not a member of the root workspace.

## C ABI

All functions are reentrant and have no global state.
Call them from any thread.

| Symbol | Parameters | Result |
| --- | --- | --- |
| `rnote_compose_json` | JSON input | JSON display list |
| `rnote_build_path` | JSON samples, `int mode` | JSON `PenPath` |
| `rnote_model_path` | JSON samples | Same as `rnote_build_path` with mode 2 |
| `rnote_build_shape_json` | JSON input | JSON shapes and preview |
| `rnote_core_version` | none | Version string |
| `rnote_string_free` | `char *` or null | none |

Every non-null `char *` result is owned by Rust.
Release it with `rnote_string_free`.
`rnote_string_free(NULL)` is a no-op.
The functions do not return null.
Errors are JSON objects: `{"error":"<message>"}`.

The names above are a contract with `rnote_jni.c` and `NativeCore.kt`.
Change all three files together.

## JSON contracts

### compose

Input is one of:

```json
{"brushstroke":{"path":{"start":{},"segments":[]},"style":{"smooth":{}}}}
{"shapestroke":{"shape":{"rect":{"cuboid":{"half_extents":[50.0,30.0]},"affine":[1.0,0.0,0.0,1.0,100.0,100.0]}},"style":{"smooth":{}}}}
```

`shape` uses the upstream `rnote_compose::Shape` serde form.

Output:

```json
{"bounds":[minx,miny,maxx,maxy],"commands":[{"op":"stroke","path":[[0,10,10],[1,20,20]],"color":[r,g,b,a],"width":2.0,"transform":[a,b,c,d,e,f]}]}
```

Command `op` values: `stroke`, `fill`, `evenodd`, `clip`, `save`, `restore`.
Path codes: 0 MoveTo, 1 LineTo, 2 QuadTo, 3 CurveTo, 4 ClosePath.
Stroke commands can add `cap`, `join`, `dash`, `dashOffset` and `miter`.

Rough brush strokes and textured shapes other than lines return an error.
These styles use random and raster operations that this adapter does not provide.

### buildPath

Input samples, each with optional `time` in seconds:

```json
[{"pos":[0,0],"pressure":0.4,"time":0.0},{"pos":[10,4],"pressure":0.6,"time":0.008}]
```

Mode: 0 simple, 1 curved, 2 modeled.
The result is the serialized upstream `PenPath`:

```json
{"start":{"pos":[0.0,0.0],"pressure":0.4},"segments":[{"lineto":{"end":{"pos":[10.0,4.0],"pressure":0.6}}}]}
```

An empty list or more than 100000 samples returns an error.

### buildShape

Input:

```json
{"kind":"line","style":{"smooth":{}},"zoom":1.0,"constraints":{},
 "events":[{"phase":"down","pos":[10,10],"pressure":1.0},{"phase":"up","pos":[90,70],"pressure":1.0}]}
```

`phase` values: `down`, `up`, `finish`.
`finish` sends the Return key. Use it for `polyline` and `polygon`.

Output:

```json
{"finished":true,"strokes":[{"shapestroke":{"shape":{},"style":{}}}],"commands":[],"bounds":[minx,miny,maxx,maxy]}
```

`commands` holds the live preview while `finished` is false.

Kinds: `line`, `arrow`, `rect`, `ellipse`, `foci_ellipse`, `grid`,
`coords_2d`, `coords_3d`, `quadrant`, `quadbez`, `cubbez`, `polyline`, `polygon`.
An unknown kind returns an error.

## Tests

`cargo test` covers:

- Composition of a pressure brush stroke and a rough shape stroke.
- Error for an unknown top-level object and for malformed strokes.
- C ABI version round trip and null-safe string free.
- `buildPath` in all three modes, each with a non-empty `PenPath`.
- Shape replay for all 13 builders, including Return-key finish.
