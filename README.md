# dtlvnative

Provides Rust interfaces and prebuilt native dependencies for the
[Datalevin](https://github.com/juji-io/datalevin) database. Rust applications use
source crates backed by native release binaries. JVM applications use platform
JARs containing the compiled native libraries and JavaCPP JNI bindings.

The native dependencies are:

* [`dlmdb`](https://github.com/huahaiy/dlmdb) a fork of
  [LMDB](https://www.symas.com/mdb) key value storage library.
* [`usearch`](https://github.com/unum-cloud/USearch) a vector indexing and
  similarity search library that is exposed directly for callers.
* [`llama.cpp`](https://github.com/ggml-org/llama.cpp) built as a CPU-only
  GGUF runtime for embeddings and prompt-based text generation.
* `dtlv` wraps DLMDB. It implements Datalevin iterators, counters and
  samplers.

## Rust crates

* [`dtlvnative`](https://crates.io/crates/dtlvnative) provides Rust APIs for
  storage, vector search, and model operations, with managed native handles.
* [`dtlvnative-sys`](https://crates.io/crates/dtlvnative-sys) provides the raw
  native bindings and is included automatically by `dtlvnative`.

Add this to your `Cargo.toml` to enable all three native dependencies:

```toml
[dependencies]
dtlvnative = { version = "1.2.8", features = ["usearch", "llama"] }
```

| Feature | Interface |
|---|---|
| `dlmdb` (default) | Environments, databases, transactions, and cursors for Datalevin's DLMDB fork |
| `usearch` | Vector indexing, filtered and exact search, serialization, and borrowed index views |
| `llama` | CPU embeddings, tokenization, text generation, summarization, and vision/OCR |
| `full` | All three interfaces |

For storage alone, use `dtlvnative = "1.2.8"`. Each feature also works with
`default-features = false`, allowing vector or model operations without storage.

Rust native binaries are available for these targets:

| Platform | Rust target |
|---|---|
| macOS ARM64 | `aarch64-apple-darwin` |
| Linux x86-64 (glibc) | `x86_64-unknown-linux-gnu` |
| Linux ARM64 (glibc) | `aarch64-unknown-linux-gnu` |
| Windows x86-64 (MSVC) | `x86_64-pc-windows-msvc` |

The crates ship Rust source and generated bindings. CI builds the native
dependencies separately and attaches them to
[GitHub releases](https://github.com/datalevin/dtlvnative/releases).
`dtlvnative-sys` downloads the archives for the enabled features and verifies
their SHA-256 checksums. Consumers need Rust, its platform linker, and `curl`
for the initial download; native C/C++ compilation and libclang are unnecessary.

DLMDB links statically. USearch and llama use shared libraries; when deploying
an application, copy those libraries and their bundled OpenMP runtime together
and set `DTLVNATIVE_RUNTIME_DIR` to that directory. System runtime requirements,
offline builds, and examples are covered in the
[Rust guide](src/rust/README.md).

## JVM packages

The following platforms are supported by the JVM packages:

* macosx-arm64
* freebsd-x86_64
* linux-arm64
* linux-x86_64
* windows-x86_64

The name of the released JAR is `org.clojars.huahaiy/dtlvnative-PLATFORM`, where
`PLATFORM` is one of the above.

Vector support using usearch on Windows is experimental.

## macOS CI runner

The Build workflow uses a local ARM64 Mac for releases and manual runs, with
the labels `self-hosted`, `macOS`, `ARM64`, and `dtlvnative-build`. Pull requests
use GitHub's `macos-14` runner. For a manual run without the local Mac, select
`github-hosted` in the `macos_runner` input.

Register a runner for `datalevin/dtlvnative` from
[Settings → Actions → Runners](https://github.com/datalevin/dtlvnative/settings/actions/runners),
using a separate installation directory such as
`~/actions-runner/dtlvnative`. The existing Datalevin runner is registered to
`datalevin/datalevin` and cannot pick up this repository's jobs. Follow GitHub's
download instructions for macOS ARM64, then configure and start the service:

```sh
./config.sh --url https://github.com/datalevin/dtlvnative \
  --token TOKEN_FROM_GITHUB --name dtlvnative-macos-arm64 \
  --labels dtlvnative-build --work _work
./svc.sh install
./svc.sh start
```

The runner account needs Xcode Command Line Tools, Homebrew in `/opt/homebrew`,
and `rustup` in `~/.cargo/bin`. The workflow installs missing Homebrew build
dependencies and sets up Java and Rust. For macOS 14 releases it compiles LLVM's
OpenMP runtime with the same deployment target as the JVM and Rust libraries.
Both packages bundle that runtime. The workflow checks the minimum OS recorded
in each ARM64 dynamic library before publication. Keep the Mac awake while jobs run.

Run these commands to build and test with the release target on a local ARM64 Mac.

```sh
export MACOSX_DEPLOYMENT_TARGET=14.0
export LIBOMP_PREFIX="$PWD/target/macos-libomp"
bash script/build-macos-libomp "$LIBOMP_PREFIX"
script/build-macos
script/test-rust
```

## Keyed EAV projection (unreleased)

Use `dtlv_eav_projector_seek(iter, eid)` to read the selected attributes of
one entity. The C and JavaCPP APIs accept a 64-bit entity ID. Create the
projector once for a read-only EAV cursor and sorted, distinct attribute IDs.
Use raw EAV keys and values with bytewise duplicate ordering. DLMDB page
prefix compression is supported. Each attribute contributes its first value,
so callers must establish cardinality-one semantics.

| Result | Meaning |
| --- | --- |
| `DTLV_TRUE` | All requested values are available in attribute order. |
| `DTLV_FALSE` | The entity lacks a requested attribute. |
| `MDB_NOTFOUND` | The entity is absent. |

Propagate other return codes as errors. Only consume values on `DTLV_TRUE`.
The descriptors borrow storage until the next cursor move, projector
destruction or transaction end. After a hit, `dtlv_eav_projector_next`
advances to the following entity, even if the hit was incomplete. After a
miss it restarts at the first entity. Destroy the projector before closing
the cursor. Run `make -C src test-eav-projection` to check both access modes.

## Numeric EAV batches (unreleased)

`dtlv_eav_projector_batch` advances a selective projector by at most
`capacity` entities. A negative end means unbounded. Otherwise the end
entity is exclusive. Each bit in `doubles` identifies a projected double
column. Other columns accept inline longs and references.

Provide at least `1 + capacity * (1 + attribute_count)` native 64-bit
words. The first word gives the number of complete rows. The remaining
words contain the ID column followed by the attribute columns, each with
stride `capacity`. Double columns contain IEEE 754 bits.

Consume the complete prefix for all three normal statuses. Continue on
`DTLV_TRUE` even when no rows qualified. Stop on `MDB_NOTFOUND`. On
`DTLV_FALSE`, decode the current borrowed row before advancing again.
It has an unsupported encoding and is excluded from the prefix. Discard
the buffer on errors. The projection test above covers compressed and
uncompressed pages.

## Prepared LMDB copies (unreleased)

The C API exposes a single-use copy snapshot, also available through JavaCPP's
opaque `DTLV.MDB_copy` and matching native methods:

```c
MDB_copy *copy = NULL;
int rc = mdb_env_copy_prepare(env, destination, MDB_CP_COMPACT, &copy);
if (!rc) {
    /* Release application write exclusion here. Writers may now commit. */
    rc = mdb_env_copy_execute(copy);
    int close_rc = mdb_env_copy_close(copy);
    if (!rc) rc = close_rc;
}
```

Preparation captures the actual reader, both metadata pages, and matching page
bounds before releasing the native writer mutex. It creates the destination
exclusively and writes no database payload. Execution uses that fixed snapshot
without renewing it, in compact and noncompact mode. The existing
`mdb_env_copy2` and `mdb_env_copyfd2` compose the same phases.

Close the handle after success, failure, or cancellation before execution; this
releases the reader, file, and memory. Closing consumes the handle even if it
reports a file-close error. In Java, call `mdb_env_copy_close` explicitly and
clear the opaque pointer afterwards; `Pointer.close()` alone does not release
these native resources. Failed preparation returns a null handle and releases
all resources, although an incomplete destination file may remain.

The environment must remain open and its mapping must not be resized/remapped
until the handle closes. Prepare, execute, and close use the same thread unless
`MDB_NOTLS` is set; a handle is always used serially. The preparing thread must
not hold a write transaction. With `MDB_NOLOCK`, callers must exclude writers
during preparation. Destination sync and publication remain the caller's
responsibility, as with the existing copy API.

DLMDB development belongs in the sibling `../dlmdb` project. Keep `src/lmdb`
unchanged during development and update its revision through the normal native
dependency workflow after the DLMDB changes are committed.

`make -C ../dlmdb/libraries/liblmdb test` covers fixed snapshots, foreground writer
progress, empty/read-only/in-memory/write-map sources, descriptor ownership,
cancellation, and allocation failures. After updating the DLMDB dependency,
`script/build` and `script/build-macos` include the prepared-copy regression
alongside the USearch C/C++ build gates. The JVM storage suite runs
`PreparedCopyTest` on each platform;
it can also run independently with
`lein run -m datalevin.dtlvnative.PreparedCopyTest` from a platform directory
after its native and JNI resources have been rebuilt and staged.

This API requires rebuilt native and JNI libraries. Complete the platform build
and release gates before updating downstream dependencies; existing published
platform jars do not provide these entry points.

## llama.cpp text + embedding

`dtlvnative` packages the CPU backend of `llama.cpp` with OpenMP enabled. The
packaged native API now supports embedding models, decoder-only text models for
prompt-based generation, and multimodal OCR with PaddleOCR-VL GGUF models.

### Embedding API

| Function | Description |
|---|---|
| `dtlv_llama_embedder_create` | Load a GGUF model and create an embedder |
| `dtlv_llama_embedder_n_embd` | Return the embedding dimension |
| `dtlv_llama_embedder_n_ctx` | Return the context size (max tokens) |
| `dtlv_llama_token_count` | Count tokens for a string without allocating |
| `dtlv_llama_tokenize` | Tokenize a string into a caller-owned `int[]` buffer |
| `dtlv_llama_detokenize` | Convert tokens back to a UTF-8 string |
| `dtlv_llama_embed` | Compute an embedding for a single string |
| `dtlv_llama_embed_batch` | Compute embeddings for multiple strings in one call |
| `dtlv_llama_embedder_destroy` | Free the embedder |

The model must be a GGUF embedding model. The current smoke test uses
`multilingual-e5-small-Q8_0.gguf`.

`dtlv_llama_embedder_create` takes `model_path`, `n_ctx`, `n_batch`,
`n_threads`, and `normalize`. Pass `0` for `n_ctx` and `n_batch` to use model
defaults. A non-zero `normalize` returns L2-normalized embeddings.

### Single embedding

```java
DTLV.dtlv_llama_embedder embedder = new DTLV.dtlv_llama_embedder();
int rc = DTLV.dtlv_llama_embedder_create(
        embedder,
        "multilingual-e5-small-Q8_0.gguf",
        0, 0, 4, 1);

int nEmbd = DTLV.dtlv_llama_embedder_n_embd(embedder);
float[] output = new float[nEmbd];
rc = DTLV.dtlv_llama_embed(embedder, "query: hello world", output, nEmbd);

DTLV.dtlv_llama_embedder_destroy(embedder);
```

### Token counting and tokenization

```java
// check token count before embedding
int nTokens = DTLV.dtlv_llama_token_count(embedder, text);
int maxTokens = DTLV.dtlv_llama_embedder_n_ctx(embedder);

// tokenize, truncate, detokenize
int[] tokens = new int[maxTokens];
int actual = DTLV.dtlv_llama_tokenize(embedder, text, tokens, maxTokens);
if (actual > maxTokens) {
    // truncate to fit
    actual = maxTokens;
}
byte[] buf = new byte[text.length() * 4];
int len = DTLV.dtlv_llama_detokenize(embedder, tokens, actual, buf, buf.length);
String truncated = new String(buf, 0, len, StandardCharsets.UTF_8);
```

### Batch embedding

```java
PointerPointer texts = new PointerPointer("query: hello", "query: world");
int nTexts = 2;
float[] output = new float[nTexts * nEmbd];
rc = DTLV.dtlv_llama_embed_batch(embedder, texts, nTexts, output, output.length);
// output[0..nEmbd-1] = embedding for "query: hello"
// output[nEmbd..2*nEmbd-1] = embedding for "query: world"
```

The Java test in `src/java/datalevin/dtlvnative/Test.java` will use
`target/embedding-models/multilingual-e5-small-Q8_0.gguf` if present, fall back
to a repository-root copy if present, and otherwise download the model from
Hugging Face before running the embedding smoke test.

### Text generation API

The text-generation API is aimed at decoder-only instruction models such as
Qwen 3.5 0.8B Instruct in GGUF format.

| Function | Description |
|---|---|
| `dtlv_llama_generator_create` | Load a GGUF decoder-only text model |
| `dtlv_llama_generator_n_ctx` | Return the context size |
| `dtlv_llama_generator_token_count` | Count tokens for a prompt/document |
| `dtlv_llama_generate` | Generate text for a raw prompt |
| `dtlv_llama_summarize` | Build a summarization prompt and generate a summary |
| `dtlv_llama_generator_destroy` | Free the generator |

`dtlv_llama_generate` and `dtlv_llama_summarize` return the number of UTF-8
bytes written to the caller-owned output buffer. When `n_predict <= 0`, they
default to a 128-token generation budget. Prompt text that exceeds the context
size is automatically truncated to the leading tokens that fit.

```java
DTLV.dtlv_llama_generator generator = new DTLV.dtlv_llama_generator();
int rc = DTLV.dtlv_llama_generator_create(
        generator,
        "Qwen3.5-0.8B-Instruct-Q4_K_M.gguf",
        2048, 0, 4);

byte[] output = new byte[8192];
int len = DTLV.dtlv_llama_summarize(
        generator,
        "Datalevin embeds data locally and can pair vector search with LMDB-backed storage.",
        128,
        output,
        output.length);

String summary = new String(output, 0, len, StandardCharsets.UTF_8);
DTLV.dtlv_llama_generator_destroy(generator);
```

If you want to supply your own instruction prompt instead of the built-in
summary helper, call `dtlv_llama_generate` directly.

### Vision / OCR API

The vision API is aimed at multimodal GGUF models with a matching projector
GGUF, such as `PaddleOCR-VL-1.5-GGUF`.

| Function | Description |
|---|---|
| `dtlv_llama_vision_generator_create` | Load a multimodal text GGUF and matching `mmproj` GGUF |
| `dtlv_llama_vision_generator_n_ctx` | Return the context size |
| `dtlv_llama_vision_generate` | Generate text for a single image plus prompt |
| `dtlv_llama_ocr` | Run OCR with the built-in `OCR:` prompt |
| `dtlv_llama_vision_generator_destroy` | Free the vision generator |

`dtlv_llama_vision_generator_create` takes `model_path`, `mmproj_path`,
`n_ctx`, `n_batch`, `n_threads`, `image_min_tokens`, and `image_max_tokens`.
Pass `0` for the numeric tuning parameters to keep the model defaults. The
runtime is CPU-only in this package.

`dtlv_llama_vision_generate` and `dtlv_llama_ocr` return the number of UTF-8
bytes written to the caller-owned output buffer. The image prompt is single
image only. If the prompt passed to `dtlv_llama_vision_generate` does not
contain the multimodal marker, the native layer prepends it automatically.

```java
DTLV.dtlv_llama_vision_generator generator = new DTLV.dtlv_llama_vision_generator();
int rc = DTLV.dtlv_llama_vision_generator_create(
        generator,
        "PaddleOCR-VL-1.5.gguf",
        "PaddleOCR-VL-1.5-mmproj.gguf",
        0, 0, 4, 0, 0);

byte[] output = new byte[8192];
int len = DTLV.dtlv_llama_ocr(
        generator,
        "page.png",
        16,
        output,
        output.length);

String text = new String(output, 0, len, StandardCharsets.UTF_8);
DTLV.dtlv_llama_vision_generator_destroy(generator);
```

### Local llama smoke test

To refresh the JavaCPP platform libraries and run the local llama smoke tests
with a real decoder model:

```bash
script/test-llama-summarization --text-model=target/text-models/qwen2.5-0.5b-instruct-q5_k_m.gguf
```

The script runs `Test.java` with `--llama-only`, so it covers both the llama
embedding smoke test and the summarization flow. If you prefer, set
`DTLV_TEXT_MODEL_PATH=/abs/path/model.gguf` instead of passing `--text-model`.

### OCR smoke test

To refresh the JavaCPP platform libraries and run only the PaddleOCR-VL smoke
test:

```bash
script/test-llama-ocr \
  --vision-model=/path/to/PaddleOCR-VL-1.5.gguf \
  --vision-mmproj=/path/to/PaddleOCR-VL-1.5-mmproj.gguf \
  --ocr-image=/path/to/image.png \
  --ocr-n-predict=16
```

The OCR script runs `Test.java` with `--ocr-only`, so it skips LMDB, usearch,
embedding, and summarization. It also prints the extracted OCR text. You can
set `DTLV_VISION_MODEL_PATH`, `DTLV_VISION_MMPROJ_PATH`, `DTLV_OCR_IMAGE_PATH`,
and `DTLV_OCR_N_PREDICT` instead of passing the flags explicitly.

For CPU-only smoke tests, keep `--ocr-n-predict` small. `16` is a practical
default for checking that OCR works end to end. Large document images are much
slower than small or resized inputs, so for quick validation it helps to reduce
the longest edge to around 512 pixels first.

## Additional dependencies

The shared libraries in the JVM packages depend on some system libraries.

* `libc`
* `libmvec`
* `libomp` or `libgomp`

We bundle `libomp` in the Jar. However, on systems that the bundled library is
not working, or `libc` is not available, you will have to install them yourself.
For example, on Ubuntu/Debian, `apt install libgomp1`, or `apt install gcc-12
g++-12`; on MacOS, `brew install libomp libllvm`

## License

Copyright © 2021-2026 Huahai Yang

This program and the accompanying materials are made available under the
terms of the Eclipse Public License 2.0 which is available at
http://www.eclipse.org/legal/epl-2.0.

This Source Code may also be made available under the following Secondary
Licenses when the conditions for such availability set forth in the Eclipse
Public License, v. 2.0 are satisfied: GNU General Public License as published by
the Free Software Foundation, either version 2 of the License, or (at your
option) any later version, with the GNU Classpath Exception which is available
at https://www.gnu.org/software/classpath/license.html.
