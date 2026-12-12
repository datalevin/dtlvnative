package datalevin.dtlvnative;

import org.bytedeco.javacpp.*;
import org.bytedeco.javacpp.annotation.*;
import org.bytedeco.javacpp.tools.*;

@Properties(
            value = {
                @Platform( // Common
                           includepath = {
                              "../../src/lmdb/libraries/liblmdb/",
                              "../../src/usearch/c/",
                              "../../src/llama.cpp/include/",
                              "../../src/llama.cpp/ggml/include/",
                              "../../src/" },
                           // JavaCPP parses listed headers without following their includes.
                           include = { "dlmdb.h", "usearch.h", "dtlv_common.h",
                                       "dtlv_storage.h", "dtlv_llama.h", "dtlv_commit_gate.hpp" },
                           linkpath = { "../../src/" }
                           ),
                @Platform( // Windows
                           value = "windows",
                           linkpath = {
                              "../../src/",
                              "../../src/build_dtlv/Release/",
                              "../../src/build_dtlv/llama_static_build/src/Release/",
                              "../../src/build_dtlv/llama_static_build/tools/mtmd/Release/",
                              "../../src/build_dtlv/llama_static_build/ggml/src/Release/",
                              "../../src/build_dtlv/usearch_static_c_build/c/Release/" },
                           link = {
                              "dtlv",
                              "mtmd",
                              "vendor-hash",
                              "vendor-wuffs",
                              "llama",
                              "ggml",
                              "ggml-cpu",
                              "ggml-base",
                              "dlmdb",
                              "libusearch_static_c",
                              "Advapi32" }
                           ),
                @Platform( // Linux
                           value = { "linux" },
                           link = { "dtlv" },
                           preload = { "gomp", "omp" }),
                @Platform( // macOS
                           value = { "macosx" },
                           link = { "dtlv" },
                           preload = { "omp" }),
                @Platform( // FreeBSD
                           value = { "freebsd" },
                           link = { "dtlv", "usearch" })
            },
            target = "datalevin.dtlvnative.DTLV"
            )

public class DTLVConfig {
    public void map(InfoMap infoMap) {
        infoMap.put(new Info("USEARCH_EXPORT").cppTypes().annotations());
    }
}
