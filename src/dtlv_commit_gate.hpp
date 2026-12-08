#ifndef DTLV_COMMIT_GATE_HPP
#define DTLV_COMMIT_GATE_HPP

#include <jni.h>
#include "dlmdb.h"

/* The callback is synchronous on the calling Java thread. Its local reference
 * and JNIEnv remain valid until mdb_txn_commit_gated returns. */
struct dtlv_java_commit_gate {
    JNIEnv *env;
    jobject runnable;
};

static inline int dtlv_check_commit_gate(void *ctx) {
    dtlv_java_commit_gate *gate = static_cast<dtlv_java_commit_gate *>(ctx);
    JNIEnv *env = gate->env;
    jclass cls = env->FindClass("java/lang/Runnable");
    if (cls) {
        jmethodID run = env->GetMethodID(cls, "run", "()V");
        if (run) env->CallVoidMethod(gate->runnable, run);
        env->DeleteLocalRef(cls);
    }
    /* Preserve any Java exception while DLMDB aborts and releases its writer. */
    return env->ExceptionCheck() ? MDB_BAD_TXN : MDB_SUCCESS;
}

static inline int dtlv_java_txn_commit(JNIEnv *env, jclass, MDB_txn *txn,
                                       jobject runnable) {
    if (!runnable) return mdb_txn_commit(txn);
    dtlv_java_commit_gate gate = {env, runnable};
    return mdb_txn_commit_gated(txn, dtlv_check_commit_gate, &gate);
}
#endif
