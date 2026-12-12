lib_lmdb    := lmdb/libraries/liblmdb
lib_usearch := usearch
lib_llama   := llama.cpp
lib_dtlv    := libdtlv
mtmd_static := $(firstword $(wildcard $(lib_llama)/build_release/tools/mtmd/libmtmd.a))
vendor_hash_static := $(firstword $(wildcard $(lib_llama)/build_release/vendor/hash/libvendor-hash.a))
vendor_wuffs_static := $(firstword $(wildcard $(lib_llama)/build_release/vendor/wuffs/libvendor-wuffs.a))
libraries := $(lib_lmdb) $(lib_usearch) $(lib_llama) $(lib_dtlv)$(SOEXT)

CPPFLAGS += -Illama.cpp/include -Illama.cpp/ggml/include -Illama.cpp/tools/mtmd
LLAMA_LIB ?= -lmtmd -lvendor-hash -lvendor-wuffs -lllama -lggml -lggml-cpu -lggml-base
DTLV_CFLAGS ?= -pthread -fPIC -O2 -Wall -g
DTLV_OBJS := dtlv.o dtlv_llama.o

.PHONY: all $(libraries)
all: $(libraries)

$(lib_lmdb):
		$(MAKE) --directory=$@ XCFLAGS="-fPIC" libdlmdb.a
		cp $(lib_lmdb)/libdlmdb.a .

$(lib_usearch):
		cp $(lib_usearch)/build_release/libusearch_static_c.a ./libusearch.a

$(lib_llama):
		cp $(lib_llama)/build_release/src/libllama.a ./libllama.a
		cp $(lib_llama)/build_release/ggml/src/libggml.a ./libggml.a
		cp $(lib_llama)/build_release/ggml/src/libggml-base.a ./libggml-base.a
		cp $(lib_llama)/build_release/ggml/src/libggml-cpu.a ./libggml-cpu.a
		test -n "$(mtmd_static)" || { \
			echo "Missing $(lib_llama)/build_release/tools/mtmd/libmtmd.a. Build llama.cpp with mtmd enabled before running make." >&2; \
			exit 1; \
		}
		cp $(mtmd_static) ./libmtmd.a
		test -n "$(vendor_hash_static)" || { \
			echo "Missing $(lib_llama)/build_release/vendor/hash/libvendor-hash.a. Build llama.cpp with mtmd enabled before running make." >&2; \
			exit 1; \
		}
		cp $(vendor_hash_static) ./libvendor-hash.a
		test -n "$(vendor_wuffs_static)" || { \
			echo "Missing $(lib_llama)/build_release/vendor/wuffs/libvendor-wuffs.a. Build llama.cpp with mtmd enabled before running make." >&2; \
			exit 1; \
		}
		cp $(vendor_wuffs_static) ./libvendor-wuffs.a

dtlv.o: dtlv.c dtlv_storage.h dtlv_common.h $(lib_lmdb)/dlmdb.h
		$(CC) $(CPPFLAGS) $(DTLV_CFLAGS) -c $< -o $@

dtlv_llama.o: dtlv_llama.c dtlv_llama.h dtlv_common.h $(lib_lmdb)/dlmdb.h
		$(CC) $(CPPFLAGS) $(DTLV_CFLAGS) -c $< -o $@

$(lib_dtlv)$(SOEXT): $(lib_lmdb) $(lib_usearch) $(lib_llama) $(DTLV_OBJS)
		$(CXX) $(LDFLAGS) -pthread -shared -fPIC -o $@ $(DTLV_OBJS) -L. -ldlmdb $(OMP_LIB) $(USEARCH_LIB) $(LLAMA_LIB)

clean:
		$(RM) *.o *.a *.so *.dylib eav_projection_test
		$(RM) -r eav_projection_test.dSYM
		$(MAKE) --directory=$(lib_lmdb) clean

.PHONY: test-eav-projection
test-eav-projection: dtlv.o $(lib_lmdb)
	$(MAKE) --directory=$(lib_lmdb) mtest_dup_projection
	$(lib_lmdb)/mtest_dup_projection
	$(CC) $(CPPFLAGS) $(DTLV_CFLAGS) eav_projection_test.c dtlv.o -L. -ldlmdb -o eav_projection_test
	./eav_projection_test
