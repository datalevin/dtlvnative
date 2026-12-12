cmake_minimum_required(VERSION 3.14...3.28)
project(dtlv VERSION 0.11.3 LANGUAGES C)

option(DTLV_USE_USEARCH "Include the USearch C library" ON)
option(DTLV_USE_LLAMA "Include the llama.cpp runtime" ON)
option(DTLV_BUILD_TESTS "Build dependency tests" ON)
option(DTLV_BUILD_RUST_FIXTURE "Build the C/Rust storage compatibility fixture" OFF)
option(DTLV_BUILD_RUST_RUNTIMES "Build separate USearch and llama runtime libraries" OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
if(DTLV_USE_USEARCH OR DTLV_USE_LLAMA)
    enable_language(CXX)
endif()
if(CMAKE_CXX_COMPILER_ID STREQUAL "MSVC")
    # llama uses OpenMP 2.0 with the bundled Microsoft runtime (vcomp140.dll).
    # Replace experimental flags cached by earlier builds. USearch uses its
    # std::thread backend on MSVC, since even /openmp:experimental cannot
    # compile its declare reduction directives and unsigned loop forms.
    foreach(lang C CXX)
        set(OpenMP_${lang}_FLAGS "-openmp" CACHE STRING "MSVC OpenMP flags" FORCE)
    endforeach()
endif()
find_package(Threads REQUIRED)

# Options for compilation
option(CLOSE_WARNING "Close warnings, default off" OFF)
option(BUILD_TEST "Build test program, default off" OFF)

# Option to close warnings
if(CLOSE_WARNING)
    add_definitions(-D_CRT_SECURE_NO_WARNINGS)
endif()

# DLMDB static
add_library(dlmdb STATIC
    lmdb/libraries/liblmdb/mdb.c
    lmdb/libraries/liblmdb/midl.c
)

target_include_directories(dlmdb PUBLIC
    ${PROJECT_SOURCE_DIR}/lmdb/libraries/liblmdb
)

target_link_libraries(dlmdb PUBLIC Threads::Threads)
if(WIN32)
    target_include_directories(dlmdb PRIVATE ${PROJECT_SOURCE_DIR}/win32)
    target_link_libraries(dlmdb PUBLIC Advapi32)
endif()

set_target_properties(dlmdb PROPERTIES
    OUTPUT_NAME dlmdb
    ARCHIVE_OUTPUT_DIRECTORY ${CMAKE_INSTALL_PREFIX}
    ARCHIVE_OUTPUT_DIRECTORY_RELEASE ${CMAKE_INSTALL_PREFIX}
)

# Install only the .lib file for the static library
install(TARGETS dlmdb
    ARCHIVE DESTINATION ${CMAKE_INSTALL_PREFIX}
)

# DTLV static
add_library(dtlv STATIC
    dtlv.c
)

target_include_directories(dtlv PUBLIC
    ${PROJECT_SOURCE_DIR}
)

# Link the DLMDB static to DTLV
target_link_libraries(dtlv PUBLIC dlmdb)

if(DTLV_BUILD_RUST_FIXTURE)
    add_executable(storage_fixture rust/tests/storage_fixture.c)
    target_link_libraries(storage_fixture PRIVATE dtlv)
    set_target_properties(storage_fixture PROPERTIES
        RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/bin"
        RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CMAKE_BINARY_DIR}/bin"
    )
endif()

set_target_properties(dtlv PROPERTIES
    OUTPUT_NAME dtlv
    ARCHIVE_OUTPUT_DIRECTORY ${CMAKE_INSTALL_PREFIX}
    ARCHIVE_OUTPUT_DIRECTORY_RELEASE ${CMAKE_INSTALL_PREFIX}
)

# Install the static library
install(TARGETS dtlv
    ARCHIVE DESTINATION ${CMAKE_INSTALL_PREFIX}
)

if(DTLV_USE_USEARCH)
    # Match the current JVM backend explicitly; the retired SimSIMD flags below
    # do not enable NumKong in the pinned USearch revision.
    set(USEARCH_USE_NUMKONG        OFF CACHE BOOL "" FORCE)
    set(USEARCH_USE_FP16LIB        ON CACHE BOOL "" FORCE)
    if(CMAKE_CXX_COMPILER_ID STREQUAL "MSVC")
        set(USEARCH_USE_OPENMP OFF CACHE BOOL "Use OpenMP for a thread pool" FORCE)
        message(STATUS "USearch: using std::thread instead of unsupported MSVC OpenMP constructs")
    else()
        set(USEARCH_USE_OPENMP ON CACHE BOOL "Use OpenMP for a thread pool" FORCE)
    endif()
    set(USEARCH_USE_SIMSIMD        ON CACHE BOOL "" FORCE)
    set(USEARCH_BUILD_STATIC_C     ON CACHE BOOL "" FORCE)
    set(USEARCH_BUILD_SHARED_C     OFF CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS          OFF CACHE BOOL "Build statically" FORCE)
    set(USEARCH_BUILD_LIB_C        ON CACHE BOOL "" FORCE)
    set(USEARCH_BUILD_TEST_C       ${DTLV_BUILD_TESTS} CACHE BOOL "" FORCE)
    set(USEARCH_BUILD_TEST_CPP     ${DTLV_BUILD_TESTS} CACHE BOOL "" FORCE)

    if(CMAKE_SYSTEM_PROCESSOR MATCHES "^(x86_64|AMD64|amd64)$")
        # Compile a broader x86 kernel set and let SimSIMD select at runtime.
        # These flags control which per-ISA kernels are built, not which one runs.
        if(MSVC)
            set(SIMSIMD_TARGET_HASWELL 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SKYLAKE 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_ICE 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_GENOA 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SAPPHIRE 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_TURIN 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SIERRA 0 CACHE STRING "" FORCE)
        elseif(APPLE)
            set(SIMSIMD_TARGET_HASWELL 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SKYLAKE 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_ICE 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_GENOA 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SAPPHIRE 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_TURIN 0 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SIERRA 0 CACHE STRING "" FORCE)
        else()
            set(SIMSIMD_TARGET_HASWELL 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SKYLAKE 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_ICE 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_GENOA 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SAPPHIRE 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_TURIN 1 CACHE STRING "" FORCE)
            set(SIMSIMD_TARGET_SIERRA 0 CACHE STRING "" FORCE)
        endif()
    endif()

    add_subdirectory(${PROJECT_SOURCE_DIR}/usearch usearch_static_c_build)

    if(DTLV_BUILD_RUST_RUNTIMES)
        set_target_properties(usearch_c PROPERTIES OUTPUT_NAME dtlvnative_usearch)
        if(WIN32)
            # USearch forces a lib prefix, but the Rust loader expects this DLL name.
            set_target_properties(usearch_c PROPERTIES PREFIX "")
        endif()
        add_executable(rust_vector_fixture rust/tests/vector_fixture.c)
        target_include_directories(rust_vector_fixture PRIVATE ${PROJECT_SOURCE_DIR})
        target_link_libraries(rust_vector_fixture PRIVATE usearch_c)
        set_target_properties(rust_vector_fixture PROPERTIES
            RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/runtime"
            RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CMAKE_BINARY_DIR}/runtime"
            BUILD_WITH_INSTALL_RPATH ON
            INSTALL_RPATH "$ORIGIN")
        if(APPLE)
            set_target_properties(rust_vector_fixture PROPERTIES INSTALL_RPATH "@loader_path")
        endif()
    endif()

    if(WIN32)
        # Imported OpenMP targets from the subdirectory are not visible here.
        if(USEARCH_USE_OPENMP)
            find_package(OpenMP REQUIRED COMPONENTS CXX)
        endif()
        foreach(target usearch_c usearch_static_c test_c test_cpp)
            if(TARGET ${target})
                # USearch compares mmap return values against MAP_FAILED even on Windows.
                # Provide the POSIX sentinel without modifying the submodule sources.
                target_compile_definitions(${target} PRIVATE "MAP_FAILED=((void*)-1)")
                target_link_libraries(${target} PRIVATE Threads::Threads)
                if(USEARCH_USE_OPENMP)
                    target_link_libraries(${target} PRIVATE OpenMP::OpenMP_CXX)
                endif()
            endif()
        endforeach()
    endif()

    set_target_properties(usearch_static_c PROPERTIES
        OUTPUT_NAME usearch_static_c
        ARCHIVE_OUTPUT_DIRECTORY ${CMAKE_INSTALL_PREFIX}
        ARCHIVE_OUTPUT_DIRECTORY_RELEASE ${CMAKE_INSTALL_PREFIX}
    )

    if(MSVC)
        target_link_options(dtlv INTERFACE "/WHOLEARCHIVE:$<TARGET_FILE:usearch_static_c>")
    endif()
    target_link_libraries(dtlv PUBLIC usearch_static_c)

    install(TARGETS usearch_static_c
        ARCHIVE DESTINATION ${CMAKE_INSTALL_PREFIX}
    )

endif()

if(DTLV_USE_LLAMA)
    set(BUILD_SHARED_LIBS          OFF CACHE BOOL "Build statically" FORCE)
    set(LLAMA_BUILD_COMMON         OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS          OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TOOLS          OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_APP            OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_MTMD           ON  CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES       OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER         OFF CACHE BOOL "" FORCE)
    set(LLAMA_OPENSSL              OFF CACHE BOOL "" FORCE)
    set(GGML_CPU                   ON  CACHE BOOL "" FORCE)
    set(GGML_OPENMP                ON  CACHE BOOL "" FORCE)
    set(GGML_NATIVE                OFF CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE             OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_REPACK            OFF CACHE BOOL "" FORCE)
    set(GGML_BACKEND_DL            OFF CACHE BOOL "" FORCE)
    set(GGML_ACCELERATE            OFF CACHE BOOL "" FORCE)
    set(GGML_BLAS                  OFF CACHE BOOL "" FORCE)
    set(GGML_CUDA                  OFF CACHE BOOL "" FORCE)
    set(GGML_HIP                   OFF CACHE BOOL "" FORCE)
    set(GGML_METAL                 OFF CACHE BOOL "" FORCE)
    set(GGML_MUSA                  OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL                OFF CACHE BOOL "" FORCE)
    set(GGML_RPC                   OFF CACHE BOOL "" FORCE)
    set(GGML_SYCL                  OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN                OFF CACHE BOOL "" FORCE)
    set(GGML_WEBGPU                OFF CACHE BOOL "" FORCE)

    add_subdirectory(${PROJECT_SOURCE_DIR}/llama.cpp llama_static_build)

    foreach(target llama ggml ggml-base ggml-cpu mtmd vendor-hash vendor-wuffs)
        if(TARGET ${target})
            set_target_properties(${target} PROPERTIES
                ARCHIVE_OUTPUT_DIRECTORY ${CMAKE_INSTALL_PREFIX}
                ARCHIVE_OUTPUT_DIRECTORY_RELEASE ${CMAKE_INSTALL_PREFIX}
            )
            install(TARGETS ${target}
                ARCHIVE DESTINATION ${CMAKE_INSTALL_PREFIX}
                PUBLIC_HEADER DESTINATION ${CMAKE_INSTALL_PREFIX}
            )
        endif()
    endforeach()

    target_sources(dtlv PRIVATE dtlv_llama.c)
    target_include_directories(dtlv PRIVATE
        ${PROJECT_SOURCE_DIR}/llama.cpp/include
        ${PROJECT_SOURCE_DIR}/llama.cpp/ggml/include
        ${PROJECT_SOURCE_DIR}/llama.cpp/tools/mtmd
    )
    target_link_libraries(dtlv PUBLIC mtmd vendor-hash llama ggml ggml-base ggml-cpu)

    if(DTLV_BUILD_RUST_RUNTIMES)
        add_library(dtlvnative_llama SHARED dtlv_llama.c)
        target_include_directories(dtlvnative_llama PRIVATE
            ${PROJECT_SOURCE_DIR}/llama.cpp/include
            ${PROJECT_SOURCE_DIR}/llama.cpp/ggml/include
            ${PROJECT_SOURCE_DIR}/llama.cpp/tools/mtmd)
        target_link_libraries(dtlvnative_llama PRIVATE mtmd vendor-hash llama ggml ggml-base ggml-cpu Threads::Threads)
        set_target_properties(dtlvnative_llama PROPERTIES WINDOWS_EXPORT_ALL_SYMBOLS ON LINKER_LANGUAGE CXX)
    endif()
endif()

if(DTLV_BUILD_RUST_RUNTIMES)
    foreach(runtime usearch_c dtlvnative_llama)
        if(TARGET ${runtime})
            set_target_properties(${runtime} PROPERTIES
                LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/runtime"
                LIBRARY_OUTPUT_DIRECTORY_RELEASE "${CMAKE_BINARY_DIR}/runtime"
                RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/runtime"
                RUNTIME_OUTPUT_DIRECTORY_RELEASE "${CMAKE_BINARY_DIR}/runtime"
                BUILD_RPATH_USE_ORIGIN ON
                BUILD_WITH_INSTALL_RPATH ON
                INSTALL_RPATH "$ORIGIN")
        endif()
    endforeach()
endif()
