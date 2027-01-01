# Change Log

## 1.2.11
### Fixed
- Build Linux x86-64 and ARM64 JavaCPP libraries and their bundled OpenMP
  runtime on glibc 2.28 so native bindings can run on that baseline.
- Preserve the Linux library's `$ORIGIN` search path when linking.
- SHA-256 checksums for the rebuilt Rust native archives are available in
  [SHA256SUMS](https://github.com/datalevin/dtlvnative/releases/download/1.2.11/SHA256SUMS).

## 1.2.10
### Added
- `dtlv_eav_projector_batch` reads selected numeric attributes for a batch
  of entities into typed columns in one JNI call.
- `dtlv_ave_batch_next` reads packed entity IDs for forward AVE range scans
  and individual posting lists.
- New C and JavaCPP operations count filtered rows, sum products, select
  matching row offsets and count intersections of dense bitmaps.

### Improved
- Updated DLMDB to `ded43f0` for faster projection of inline EAV duplicates.
  Existing databases require no migration.
- SHA-256 checksums for the rebuilt Rust native archives are available in
  [SHA256SUMS](https://github.com/datalevin/dtlvnative/releases/download/1.2.10/SHA256SUMS).

### Fixed
- Avoid a Windows SDK macro collision in the column reduction declaration
  when compiling the JavaCPP bindings.

## 1.2.9
- Only the Linux x86-64 JVM package was published before the Windows
  build failed. Use 1.2.10 for all platforms.

## 1.2.8
### Added
- `dtlv_eav_projector_seek` binding to project selected attributes for an entity
  in one JNI call.

## 1.2.6
### Fixed
- Preserve cursor positions when adding a second sorted duplicate. The writer
  stays on the new value and existing cursors stay on the original value.
- Build the bundled macOS ARM64 OpenMP runtime for macOS 14.0 in both the JVM
  and Rust packages.
### Improved
- Refresh DLMDB to `bbfd5d0c2b` for AVE leaf rebalancing and faster prefix
  metadata updates. Java callers can use `dtlv_del_with_hint` to retain space
  when replacing an EAV duplicate.
- Checksums for the rebuilt Rust native archives are in the release's
  [SHA256SUMS](https://github.com/datalevin/dtlvnative/releases/download/1.2.6/SHA256SUMS).

## 1.2.5
### Added
- Expose DLMDB's sorted exact-key batch lookups in Java, including the original
  request positions for each matching key.

### Improved
- Refresh DLMDB, llama.cpp, and USearch. DLMDB now reconstructs short keys and
  duplicate values with fixed-size copies. USearch tracks its v2 branch.

## 1.2.4
### Fixed
- Locate the packaged Rust runtime test through Cargo’s artifact metadata on
  newer toolchains. Includes the gated DLMDB commit binding introduced in 1.2.3.

## 1.2.3
### Added
- Gated DLMDB write commits. The Java binding accepts a writer-thread callback
  after dirty pages are flushed and before the meta page is published. Throwing
  from the callback aborts the transaction and preserves the exception.

## 1.2.2
### Fixed
- missing test file

## 1.2.1
### Added
- Projected EAV cursor API, including a reusable selective-materialization
  scanner backed by the DLMDB duplicate-prefix projector.

## 1.2.0
### Added
- dlmdb native prepared-copy API.
### Improved
- update deps

## 1.1.8
### Fixed
- fix usearch patch

## 1.1.7
### Fixed
- update DLMDB to fix memory leaks
### Improved
- update deps

## 1.1.6
### Fixed
- update DLMDB to fix more compressed deletion rebalance bugs

## 1.1.5
### Improved
- update DLMDB to speedup reads by reduce reader table scans
- update DLMDB to reuse cursor node search

## 1.1.4
### Improved
- update DLMDB to speedup writes by using generation tag for prefix cache

## 1.1.3
### Improved
- make JVM and rust version consistent

## 1.1.2
### Fixed
- update DLMDB to fix compressed overflow page deletion
### Improved
- update deps

## 1.1.1
### Added
- prepare `dtlvnative` and `dtlvnative-sys` 1.1.1 Rust source crate releases
### Fixed
- enable Rust publication and JVM deployment on published GitHub releases

## 1.1.0
### Added
- prepare `dtlvnative` and `dtlvnative-sys` rust source crate releases

### Fixed
- update DLMDB to fix leaf2 reads
- use USearch's std::thread backend on MSVC to avoid unsupported OpenMP
  reductions and loop forms; keep llama on standard MSVC OpenMP
- match the USearch DLL filename expected by Rust runtime packaging and loading
  on Windows
- fix the USearch patch's CRLF syntax on Windows and ensure Rust native
  snapshots apply patches
- preserve native snapshot line endings when runner Git settings enable
  automatic CRLF conversion
- allow native batch embeddings to use multiple sequences within the context
  token budget; reject sequence limits and token-count overflow before decoding

## 1.0.0
### Changed
- update dlmdb to 1.1.0 (`310e049d6e`)
- dlmdb data format is now version 2; existing version 1 databases must be
  dumped with the old library and reloaded with the new library before use
- reject zero-length DUPSORT values with `MDB_BAD_VALSIZE`
- expose `MDB_PROBLEM` and `MDB_DBIS_BUSY` in the Java bindings and update
  the version constants and `MDB_LAST_ERRCODE` to match dlmdb
### Fixed
- add missing C++ standard headers to the USearch and llama.cpp patches
  for LLVM 23 builds
- page-split sizing for odd-sized keys/data and counted branch pages
- large writes and duplicate-tree page statistics in dlmdb
- reclaim named-database pages when dropping the main database; return
  `MDB_DBIS_BUSY` while named database handles remain open
- compact-copy SIGPIPE handling and linker warnings on macOS
- avoid `fdatasync` on FreeBSD 11.0

## 0.19.5
## Improved
- avoid unnecessary `MS_ASYNC` writeback on macOS in dlmdb

## 0.19.4
## Improved
- LEAF2 write path optimization in dlmdb

## 0.19.3
## Improved
- add LEAF2 page optimizations in dlmdb
## Fixed
- dupsort performance regression in dlmdb

## 0.19.2
### Fixed
- fix a `get-by-rank` bug in dlmdb

## 0.19.1
### Improved
- take macOS default durability and update deps

## 0.18.8
### Fixed
- dlmdb handle re-encoding after a trunk position overflow value

## 0.18.7
### Fixed
- windows build

## 0.18.4
### Fixed
- dlmdb copy back mp_pad when page split
### Improved
- update deps

## 0.18.3
### Improved
- llama.cpp version update
- Remove the clamp to Haswell, just remove `-march=native`, so simsimd's dynamic
  dispatch may work.
- Return glibc to 2.34 [Thx @baibhavbista]

## 0.18.2
### Added
- llama.cpp vision APIs.
- Java smoke test for OCR.

## 0.18.0
### Added
- llama.cpp text-generation and summarization APIs for decoder-only GGUF models
- Java smoke test coverage for llama.cpp summarization via `DTLV_TEXT_MODEL_PATH` or `--text-model=...`

## 0.17.6
### Added
- Qwen3 embedding model is now supported

## 0.17.5
### Changed
- Embedder now auto truncates input text by it's context length
### Added
- Expose more embedding related functions

## 0.17.4
### Improved
- Exclude unneeded libs from windows jar

## 0.17.3
### Fixed
- Ensure AVX2 on X86, as AVX512 is not universally available

## 0.17.2
### Improved
- Remove llama print noise

## 0.17.1
### Added
- Support text embedding with a trimmed down llama.cpp

## 0.16.6
### Fixed
- DLMDB mdb_get_rank returns wrong key

## 0.16.5
### Improved
- DLMDB enable inmemory on Windows

## 0.16.4
### Improved
- Address DLMDB performance regression introduced by 0.16.3

## 0.16.3
### Fixed
- DLMDB prefix compression key size inflation

## 0.16.1
### Changed
- Change lmdb name to dlmdb and add FreeBSD support [Thx @markusalbertgraf]
### Fixed
- Some prefix compression bug fixes in DLMDB

## 0.16.0
### Removed
- Counters and samplers that do O(n) iterations.
### Added
- DLMDB in-memory mode.

## 0.15.12
### Fixed
- DLMDB fast list iterator handles subdatabase case.

## 0.15.10
### Fixed
- Revert DLMDB incorrect forward seek optimization.

## 0.15.9
### Improved
- DLMDB forward seek optimization.

## 0.15.7
### Improved
- do not bubble up bad_val error in sampler, treat that as end

## 0.15.4
### Fixed
- install library on macOS [Thx @rriehle]
- DLMDB handles signals more robustly.

## 0.15.0
### Changed
- Minimum Java is 21

## 0.13.23
### Added
- Key range full value iterator
### Changed
- Simplify list sampler

## 0.13.21
### Added
- Add the missing key only sampler
### Changed
- Drop Intel macOS build

## 0.13.20
### Added
- Sample iterators based on fast rank API of DLMDB

## 0.13.0
### Changed
- Switch to use DLMDB

## 0.11.4
### Changed
- Use JavaCPP. Removed static compilation as we don't use GraalVM specific
  binding any more. lmdb is compiled as static, and linked into dtlv shared
  library. Platform naming follows JavaCPP as well.

## 0.9.7
### Changed
- actually need apt update

## 0.9.6
### Changed
- don't apt update in cirrus build, otherwise it may get stuck waiting for user input

## 0.9.5
### Added
- Linux aarch64 shared and static build on native platform
### Removed
- Linux aarch64 shared zig build

## 0.9.2
### Changed
- update LMDB to latest

## 0.9.1
### Added
- zig cross compilation for shared libraries on Windows/x86_64 and Linux/aarch64

## 0.8.9
### Changed
- update LMDB to latest

## 0.8.8
### Fix
- forgot to commit

## 0.8.7
### Fix
- fix directory

## 0.8.6
### Changed
- use ubuntu-20.04

## 0.8.5
### Changed
- LMDB tracks mdb.master branch on openldap repo

## 0.8.4
### Changed
- also build static with musl for linux for master branch of LMDB

## 0.7.12
### Changed
- copy musl prebuild libstdc++.a to musl lib dir

## 0.7.11
### Fix
- use $(RM) in make clean

## 0.7.10
### Fix
- make clean error when there's no prior build

## 0.7.9
### Changed
- build shared with gcc on linux

## 0.7.8
### Changed
- build static with musl on linux

## 0.8.3
### Changed
- comparator treats address identity as equal

## 0.8.2
### Fixed
- Windows build

## 0.8.1
### Added
- Shared library build for LMDB on all platforms
### Changed
- Switch to master branch of LMDB

## 0.7.6
### Improved
- tweak gcc option

## 0.7.5
### Improved
- faster comparator

## 0.6.5
### Fixed
- release workflow

## 0.6.4
### Added
- MacOS aarch64 platform. Build both static version for native dtlv, and shared library version for LMDBJava
### Changed
Update LMDB to 0.9.29, following LMDBJava

## 0.5.0
### Added
- comparator for dupsort

## 0.4.0
### Changed
- revert shared libraries
- put platform specific dirs under dtlvnative

## 0.3.0
### Changed
- compile shared libraries

## 0.2.0
### Changed
- put libs under platform specific dir

## 0.1.10
### Added
- New project
