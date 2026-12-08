package datalevin.dtlvnative;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/** Verify that the JNI gate preserves Java exceptions and releases its writer. */
public final class CommitGateTest {
    private static void check(int rc) {
        if (rc != 0) throw new AssertionError("DLMDB returned " + rc);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("dtlv-commit-gate-");
        DTLV.MDB_env env = new DTLV.MDB_env();
        check(DTLV.mdb_env_create(env));
        try {
            check(DTLV.mdb_env_open(env, dir.toString(), DTLV.MDB_NOTLS, 0600));
            DTLV.MDB_txn txn = new DTLV.MDB_txn();
            check(DTLV.mdb_txn_begin(env, null, 0, txn));
            RuntimeException rejected = new IllegalStateException("rejected");
            try {
                DTLV.mdb_txn_commit_gated(txn, () -> { throw rejected; });
                throw new AssertionError("gate failure was lost");
            } catch (RuntimeException e) {
                if (e != rejected) throw e;
            }
            check(DTLV.mdb_txn_begin(env, null, 0, txn));
            AtomicBoolean called = new AtomicBoolean();
            check(DTLV.mdb_txn_commit_gated(txn, () -> called.set(true)));
            if (!called.get()) throw new AssertionError("gate was skipped");
        } finally {
            DTLV.mdb_env_close(env);
            Files.deleteIfExists(dir.resolve("lock.mdb"));
            Files.deleteIfExists(dir.resolve("data.mdb"));
            Files.delete(dir);
        }
    }
}
