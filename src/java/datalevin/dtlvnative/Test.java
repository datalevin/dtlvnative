package datalevin.dtlvnative;

import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.function.LongPredicate;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.bytedeco.javacpp.*;
import org.bytedeco.javacpp.annotation.*;

import datalevin.dtlvnative.DTLV.usearch_metric_t;

public class Test {

    private static int completedTests = 0;
    private static final List<Pointer> cursorKeepAlive = new ArrayList<>();
    private static final String E5_MODEL_NAME = "multilingual-e5-small-Q8_0.gguf";
    private static final String E5_MODEL_URL =
            "https://huggingface.co/keisuke-miyako/multilingual-e5-small-gguf-q8_0/"
            + "resolve/e1da94460f223e3204e75dfe51350e5491c879d4/"
            + "multilingual-e5-small-Q8_0.gguf?download=true";
    private static Path embedModelOverride = null;
    private static Path textModelOverride = null;
    private static Path visionModelOverride = null;
    private static Path visionMmprojOverride = null;
    private static Path ocrImageOverride = null;
    private static int ocrNPredictOverride = 0;
    private static boolean llamaOnly = false;
    private static boolean ocrOnly = false;

    static void fail(String message) {
        System.err.println(message);
        System.exit(-1);
    }

    static void fail(String message, Throwable t) {
        System.err.println(message);
        t.printStackTrace(System.err);
        System.exit(-1);
    }

    static int parseIntOption(String name, String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            fail("Invalid integer for " + name + ": " + value, e);
            return 0;
        }
    }

    static void pass(String message) {
        completedTests++;
        System.out.println(message);
    }

    static void runTest(String name, Runnable test) {
        int before = completedTests;
        try {
            test.run();
        } catch (Throwable t) {
            fail("Test '" + name + "' threw an exception", t);
        }
        if (completedTests == before) {
            fail("Test '" + name + "' did not report success");
        }
    }

    static void keepAlive(Pointer p) {
        if (p != null)
            cursorKeepAlive.add(p);
    }

    static void deleteDirectoryFiles(final String path) {
        File directory = new File(path);
        if (!directory.isDirectory()) {
            directory.delete();
            return;
        }

        for (File f : directory.listFiles()) f.delete();
        directory.delete();
    }

    static void testLMDBBasic() {

        DTLV.MDB_env env = new DTLV.MDB_env();
        int result = DTLV.mdb_env_create(env);
        if (result != 0) {
            System.err.println("Failed to create DTLV environment: " + result);
            return;
        }

        result = DTLV.mdb_env_set_maxdbs(env, 5);
        if (result != 0) {
            System.err.println("Failed to set max dbs: " + result);
            return;
        }

        String dir = "db";
        try {
            Files.createDirectories(Paths.get(dir));
        } catch(IOException e) {
            System.err.println("Failed to create directory: " + dir);
            e.printStackTrace();
        }

        int envFlags = DTLV.MDB_NOLOCK;
        result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
        if (result != 0) {
            System.err.println("Failed to open DTLV environment: " + result);
            return;
        }

        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        result = DTLV.mdb_txn_begin(env, null, 0, txn);
        if (result != 0) {
            System.err.println("Failed to begin a r/w transaction: " + result);
            return;
        }

        IntPointer dbi = new IntPointer(1);
        String dbiName = "a";
        result = DTLV.mdb_dbi_open(txn, dbiName, DTLV.MDB_CREATE, dbi);
        if (result != 0) {
            System.err.println("Failed to open dbi: " + result);
            return;
        }

        String keyword = "Meaning of life?";
        int klen = keyword.getBytes().length;

        BytePointer key = new BytePointer(klen);
        DTLV.MDB_val kval = new DTLV.MDB_val();
        kval.mv_size(klen);
        kval.mv_data(key);

        ByteBuffer kb = key.position(0).limit(klen).asByteBuffer();
        kb.put(keyword.getBytes());

        int answer = 42;
        IntPointer value = new IntPointer(1);
        DTLV.MDB_val vval = new DTLV.MDB_val();
        vval.mv_size(4);
        vval.mv_data(value);

        ByteBuffer vb = value.position(0).limit(1).asByteBuffer();
        vb.putInt(answer);

        result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
        if (result != 0) {
            System.err.println("Failed to put key value: " + result);
            return;
        }

        result = DTLV.mdb_txn_commit(txn);
        if (result != 0) {
            System.err.println("Failed to commit transaction: " + result);
            return;
        }

        result = DTLV.mdb_env_sync(env, 1);
        if (result != 0) {
            System.err.println("Failed to sync: " + result);
            return;
        }

        IntPointer res = new IntPointer(1);
        DTLV.MDB_val rval = new DTLV.MDB_val();
        rval.mv_size(4);
        rval.mv_data(res);

        DTLV.MDB_txn rtxn = new DTLV.MDB_txn();
        result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
        if (result != 0) {
            System.err.println("Failed to begin a read only transaction: " + result);
            return;
        }

        result = DTLV.mdb_get(rtxn, dbi.get(), kval, rval);
        if (result != 0) {
            System.err.println("Failed to get key value: " + result);
            return;
        }

        result = DTLV.mdb_cmp(rtxn, dbi.get(), vval, rval);
        if (result != 0) {
            System.err.println("Failed to compare values: " + result);
            return;
        }

        ByteBuffer rb = rval.mv_data().limit(rval.mv_size()).asByteBuffer();

        System.out.println("Got correct value? " + (rb.getInt() == answer));

        DTLV.mdb_txn_abort(rtxn);

        DTLV.mdb_env_close(env);

        dbi.close();
        key.close();
        value.close();
        res.close();

        deleteDirectoryFiles(dir);

        pass("Passed basic LMDB test.");
    }

    static void testLMDB() {
        runTest("gated commit", () -> {
            try { CommitGateTest.main(new String[0]); pass("Passed gated commit."); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        System.err.println("Testing LMDB ...");

        runTest("basic LMDB operations", Test::testLMDBBasic);
        runTest("prepared LMDB copies", () -> {
            try { PreparedCopyTest.main(new String[0]); }
            catch (Exception e) { throw new RuntimeException(e); }
            pass("Passed prepared LMDB copy tests.");
        });
        runTest("ordered key batches", Test::testKeyBatch);
        runTest("keyed EAV projection", Test::testEavProjection);
        runTest("counted/prefix LMDB", Test::testLMDBCountedPrefix);
        runTest("rank-based list sample iterator", Test::testRankSampleIterator);
        runTest("key rank sample iterator", Test::testKeyRankSampleIterator);
        runTest("key rank sample iterator shrink", Test::testKeyRankSampleIteratorShrink);
        runTest("key rank sample iterator on dupsort", Test::testKeyRankSampleIteratorDupsort);
        runTest("list value iterator bounds", Test::testListValIteratorBounds);

        pass("Passed LMDB tests.");
    }

    static void testEavProjection() {
        long eid = 0x0102030405060708L;
        DTLV.MDB_env env = new DTLV.MDB_env();
        expect(DTLV.mdb_env_create(env) == 0, "EAV environment");
        try (IntPointer dbi = new IntPointer(1);
             IntPointer aids = new IntPointer(2, 257);
             BytePointer id = new BytePointer(8);
             BytePointer data = new BytePointer(5);
             DTLV.MDB_val key = new DTLV.MDB_val();
             DTLV.MDB_val values = new DTLV.MDB_val(2);
             PointerPointer<Pointer> out = new PointerPointer<>(1)) {
            expect(DTLV.mdb_env_set_mapsize(env, 16L << 20) == 0, "EAV size");
            expect(DTLV.mdb_env_open(env, (String) null,
                    DTLV.MDB_INMEMORY, 0600) == 0, "EAV open");
            DTLV.MDB_txn txn = new DTLV.MDB_txn();
            expect(DTLV.mdb_txn_begin(env, null, 0, txn) == 0, "EAV writer");
            expect(DTLV.mdb_dbi_open(txn, (String) null,
                    DTLV.MDB_DUPSORT, dbi) == 0, "EAV database");
            id.asByteBuffer().order(ByteOrder.BIG_ENDIAN).putLong(eid);
            key.mv_size(8).mv_data(id);
            values.mv_size(5).mv_data(data);
            for (int aid : new int[] {2, 3, 257}) {
                data.asByteBuffer().order(ByteOrder.BIG_ENDIAN)
                    .putInt(aid).put((byte) aid);
                expect(DTLV.mdb_put(txn, dbi.get(), key, values, 0) == 0,
                       "EAV insert");
            }
            expect(DTLV.mdb_txn_commit(txn) == 0, "EAV commit");
            expect(DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, txn) == 0,
                   "EAV reader");
            try {
                DTLV.MDB_cursor cur = new DTLV.MDB_cursor();
                expect(DTLV.mdb_cursor_open(txn, dbi.get(), cur) == 0,
                       "EAV cursor");
                try {
                    expect(DTLV.dtlv_eav_projector_create(
                        out, cur, key, values, aids, 2) == 0, "EAV projector");
                    Pointer iter = out.get();
                    try {
                        expect(DTLV.dtlv_eav_projector_seek(iter, 8)
                                == DTLV.MDB_NOTFOUND, "Truncated entity ID");
                        expect(DTLV.dtlv_eav_projector_seek(iter, eid)
                                == DTLV.DTLV_TRUE, "Missing projection");
                        expect(new BytePointer(values.mv_data()).get(4) == 2
                                && new BytePointer(values.position(1).mv_data())
                                    .get(4) == 1, "Wrong projected values");
                    } finally {
                        DTLV.dtlv_eav_projector_destroy(iter);
                    }
                } finally {
                    DTLV.mdb_cursor_close(cur);
                }
            } finally {
                DTLV.mdb_txn_abort(txn);
            }
        } finally {
            DTLV.mdb_env_close(env);
        }
        pass("Passed keyed EAV projection.");
    }

    static void testKeyBatch() {
        DTLV.MDB_env env = new DTLV.MDB_env();
        expect(DTLV.mdb_env_create(env) == 0, "Failed to create key batch environment");
        try (IntPointer dbi = new IntPointer(1);
             IntPointer keyBytes = new IntPointer(1);
             IntPointer valueBytes = new IntPointer(1);
             IntPointer requests = new IntPointer(256, 7, 256, 99);
             DTLV.MDB_val keys = new DTLV.MDB_val(4);
             DTLV.MDB_val key = new DTLV.MDB_val();
             DTLV.MDB_val value = new DTLV.MDB_val();
             SizeTPointer count = new SizeTPointer(1)) {
            expect(DTLV.mdb_env_set_mapsize(env, 16L << 20) == 0, "Failed to size key batch environment");
            expect(DTLV.mdb_env_open(env, (String) null, DTLV.MDB_INMEMORY, 0600) == 0,
                    "Failed to open key batch environment");
            DTLV.MDB_txn txn = new DTLV.MDB_txn();
            expect(DTLV.mdb_txn_begin(env, null, 0, txn) == 0, "Failed to begin key batch setup");
            expect(DTLV.mdb_dbi_open(txn, (String) null, DTLV.MDB_INTEGERKEY | DTLV.MDB_DUPSORT, dbi) == 0,
                    "Failed to open key batch database");
            key.mv_size(Integer.BYTES).mv_data(keyBytes);
            value.mv_size(Integer.BYTES).mv_data(valueBytes);
            for (int[] record : new int[][] {{7, 70}, {256, 10}, {256, 11}}) {
                keyBytes.put(record[0]);
                valueBytes.put(record[1]);
                expect(DTLV.mdb_put(txn, dbi.get(), key, value, 0) == 0, "Failed to populate key batch database");
            }
            expect(DTLV.mdb_txn_commit(txn) == 0, "Failed to commit key batch setup");

            for (int i = 0; i < 4; i++) {
                keys.position(i).mv_size(Integer.BYTES).mv_data(requests.getPointer(i));
            }
            keys.position(0);

            expect(DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, txn) == 0, "Failed to begin key batch read");
            try {
                DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
                expect(DTLV.mdb_cursor_open(txn, dbi.get(), cursor) == 0, "Failed to open key batch cursor");
                try {
                    DTLV.MDB_key_batch batch = new DTLV.MDB_key_batch();
                    SizeTPointer indices = new SizeTPointer();
                    expect(DTLV.mdb_key_batch_create(batch, cursor, keys, 4) == 0, "Failed to create key batch");
                    try {
                        expect(DTLV.mdb_key_batch_next(batch, key, value, indices, count) == 0, "Missing key 7");
                        expect(new IntPointer(key.mv_data()).get() == 7 && new IntPointer(value.mv_data()).get() == 70,
                                "Unexpected first key batch result");
                        expect(count.get() == 1 && indices.get() == 1, "Wrong input position for key 7");

                        expect(DTLV.mdb_key_batch_next(batch, key, value, indices, count) == 0, "Missing key 256");
                        expect(new IntPointer(key.mv_data()).get() == 256 && new IntPointer(value.mv_data()).get() == 10,
                                "Unexpected second key batch result");
                        expect(count.get() == 2 && indices.get(0) == 0 && indices.get(1) == 2,
                                "Wrong input positions for key 256");
                        expect(DTLV.mdb_cursor_get(cursor, key, value, DTLV.MDB_NEXT_DUP) == 0
                                && new IntPointer(value.mv_data()).get() == 11, "Cursor did not retain duplicate position");
                        expect(DTLV.mdb_key_batch_next(batch, null, null, null, null) == DTLV.MDB_NOTFOUND,
                                "Key batch returned an unexpected match");
                    } finally {
                        DTLV.mdb_key_batch_destroy(batch);
                        batch.setNull();
                    }

                    expect(DTLV.mdb_key_batch_create(batch, cursor, null, 0) == 0, "Failed to create empty key batch");
                    try {
                        expect(DTLV.mdb_key_batch_next(batch, null, null, null, null) == DTLV.MDB_NOTFOUND,
                                "Empty key batch returned a match");
                    } finally {
                        DTLV.mdb_key_batch_destroy(batch);
                    }
                } finally {
                    DTLV.mdb_cursor_close(cursor);
                }
            } finally {
                DTLV.mdb_txn_abort(txn);
            }
        } finally {
            DTLV.mdb_env_close(env);
        }
        pass("Passed ordered key batch tests.");
    }

    static void testLMDBCountedPrefix() {

        System.err.println("Testing counted/prefix compressed LMDB ...");

        String dir = "db-counted";

        DTLV.MDB_env env = new DTLV.MDB_env();
        IntPointer dbi = null;
        DTLV.MDB_txn txn = null;
        DTLV.MDB_txn rtxn = null;
        boolean writeTxnActive = false;
        boolean readTxnActive = false;
        boolean envCreated = false;

        List<BytePointer> keyPointers = new ArrayList<>();
        List<IntPointer> valuePointers = new ArrayList<>();

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create counted/prefix environment: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for counted/prefix env: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open counted/prefix environment: " + result);
                return;
            }

            txn = new DTLV.MDB_txn();
            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin counted/prefix write txn: " + result);
                return;
            }
            writeTxnActive = true;

            dbi = new IntPointer(1);
            String dbiName = "counted_prefix";
            result = DTLV.mdb_dbi_open(txn, dbiName,
                                       DTLV.MDB_CREATE | DTLV.MDB_COUNTED | DTLV.MDB_PREFIX_COMPRESSION,
                                       dbi);
            if (result != 0) {
                System.err.println("Failed to open counted/prefix dbi: " + result);
                return;
            }

            String[] keys = { "alpha:001", "alpha:002", "alpha:010" };
            int[] values = { 101, 202, 303 };
            int[] keySizes = new int[keys.length];

            for (int i = 0; i < keys.length; i++) {
                byte[] keyBytes = keys[i].getBytes();
                keySizes[i] = keyBytes.length;

                BytePointer keyPtr = new BytePointer(keyBytes.length);
                ByteBuffer keyBuffer = keyPtr.position(0).limit(keyBytes.length).asByteBuffer();
                keyBuffer.put(keyBytes);
                keyPtr.position(0);

                IntPointer valuePtr = new IntPointer(1);
                ByteBuffer valueBuffer = valuePtr.position(0).limit(1).asByteBuffer();
                valueBuffer.putInt(values[i]);
                valuePtr.position(0);

                DTLV.MDB_val kval = new DTLV.MDB_val();
                kval.mv_size(keySizes[i]);
                kval.mv_data(keyPtr);

                DTLV.MDB_val vval = new DTLV.MDB_val();
                vval.mv_size(4);
                vval.mv_data(valuePtr);

                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put key/value into counted/prefix db: " + result);
                    return;
                }

                keyPointers.add(keyPtr);
                valuePointers.add(valuePtr);
            }

            result = DTLV.mdb_txn_commit(txn);
            writeTxnActive = false;
            if (result != 0) {
                System.err.println("Failed to commit counted/prefix txn: " + result);
                return;
            }

            result = DTLV.mdb_env_sync(env, 1);
            if (result != 0) {
                System.err.println("Failed to sync counted/prefix env: " + result);
                return;
            }

            for (IntPointer vp : valuePointers)
                vp.close();
            valuePointers.clear();

            rtxn = new DTLV.MDB_txn();
            result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
            if (result != 0) {
                System.err.println("Failed to begin counted/prefix read txn: " + result);
                return;
            }
            readTxnActive = true;

            for (int i = 0; i < keys.length; i++) {
                BytePointer keyPtr = keyPointers.get(i);
                keyPtr.position(0);

                DTLV.MDB_val kval = new DTLV.MDB_val();
                kval.mv_size(keySizes[i]);
                kval.mv_data(keyPtr);

                DTLV.MDB_val rval = new DTLV.MDB_val();

                result = DTLV.mdb_get(rtxn, dbi.get(), kval, rval);
                if (result != 0) {
                    System.err.println("Failed to get value for key " + keys[i] + ": " + result);
                    return;
                }

                ByteBuffer data = rval.mv_data().position(0).limit(rval.mv_size()).asByteBuffer();
                int readValue = data.getInt(0);
                expect(readValue == values[i], "Counted/prefix db read mismatch for key " + keys[i]);
            }

            long[] total = new long[1];
            result = DTLV.mdb_count_all(rtxn, dbi.get(), 0, total);
            if (result != 0) {
                System.err.println("Failed to count entries in counted/prefix db: " + result);
                return;
            }
            expect(total[0] == keys.length, "Counted/prefix db total mismatch");

            DTLV.mdb_txn_abort(rtxn);
            readTxnActive = false;

            pass("Passed counted/prefix LMDB test.");
        } finally {
            if (readTxnActive && rtxn != null)
                DTLV.mdb_txn_abort(rtxn);
            if (writeTxnActive && txn != null)
                DTLV.mdb_txn_abort(txn);

            for (IntPointer vp : valuePointers)
                vp.close();
            for (BytePointer kp : keyPointers)
                kp.close();

            if (dbi != null)
                dbi.close();

            if (envCreated)
                DTLV.mdb_env_close(env);
            deleteDirectoryFiles(dir);
        }
    }

    static void testListValIteratorBounds() {

        System.err.println("Testing list value iterator bounds ...");

        String dir = "db-list-val-iter";
        List<BytePointer> allocations = new ArrayList<>();

        DTLV.MDB_env env = new DTLV.MDB_env();
        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        DTLV.MDB_txn rtxn = new DTLV.MDB_txn();
        DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
        keepAlive(cursor);
        DTLV.dtlv_list_val_iter iter = null;
        IntPointer dbi = new IntPointer(1);

        boolean envCreated = false;
        boolean writeTxnActive = false;
        boolean readTxnActive = false;
        boolean cursorOpened = false;

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create list value iterator env: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for list value iterator env: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open list value iterator env: " + result);
                return;
            }

            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin list value iterator write txn: " + result);
                return;
            }
            writeTxnActive = true;

            int flags = DTLV.MDB_CREATE | DTLV.MDB_DUPSORT;
            result = DTLV.mdb_dbi_open(txn, "list_values", flags, dbi);
            if (result != 0) {
                System.err.println("Failed to open list value iterator dbi: " + result);
                return;
            }

            DTLV.MDB_val kval = new DTLV.MDB_val();
            fillValWithString(kval, "alpha", allocations);

            String[] values = { "aa", "ab", "ac", "ad" };
            for (String valueText : values) {
                DTLV.MDB_val vval = new DTLV.MDB_val();
                fillValWithString(vval, valueText, allocations);
                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put list value iterator data: " + result);
                    return;
                }
            }

            result = DTLV.mdb_txn_commit(txn);
            if (result != 0) {
                System.err.println("Failed to commit list value iterator data: " + result);
                return;
            }
            writeTxnActive = false;

            result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
            if (result != 0) {
                System.err.println("Failed to begin list value iterator read txn: " + result);
                return;
            }
            readTxnActive = true;

            result = DTLV.mdb_cursor_open(rtxn, dbi.get(), cursor);
            if (result != 0) {
                System.err.println("Failed to open list value iterator cursor: " + result);
                return;
            }
            cursorOpened = true;

            DTLV.MDB_val keyHolder = new DTLV.MDB_val();
            DTLV.MDB_val valHolder = new DTLV.MDB_val();

            DTLV.MDB_val startVal = new DTLV.MDB_val();
            fillValWithString(startVal, "ab", allocations);
            DTLV.MDB_val endVal = new DTLV.MDB_val();
            fillValWithString(endVal, "ac", allocations);

            iter = new DTLV.dtlv_list_val_iter();
            result = DTLV.dtlv_list_val_iter_create(
                iter, cursor, keyHolder, valHolder, startVal, endVal);
            if (result != 0) {
                System.err.println("Failed to create list value iterator: " + result);
                return;
            }

            DTLV.MDB_val seekKey = new DTLV.MDB_val();
            fillValWithString(seekKey, "alpha", allocations);

            int seekResult = DTLV.dtlv_list_val_iter_seek(iter, seekKey);
            expect(seekResult == DTLV.DTLV_TRUE,
                   "List value iterator should position on inclusive start value");

            List<String> valuesInRange = new ArrayList<>();
            valuesInRange.add(mdbValToString(valHolder));

            int iterResult;
            while ((iterResult = DTLV.dtlv_list_val_iter_has_next(iter)) == DTLV.DTLV_TRUE) {
                valuesInRange.add(mdbValToString(valHolder));
            }
            expect(iterResult == DTLV.DTLV_FALSE,
                   "List value iterator should stop after inclusive end");

            List<String> expected = Arrays.asList("ab", "ac");
            expect(valuesInRange.equals(expected),
                   "List value iterator bounds mismatch: " + valuesInRange);

            pass("Passed list value iterator bounds test.");
        } finally {
            if (iter != null)
                DTLV.dtlv_list_val_iter_destroy(iter);
            if (cursorOpened)
                DTLV.mdb_cursor_close(cursor);
            if (readTxnActive)
                DTLV.mdb_txn_abort(rtxn);
            if (writeTxnActive)
                DTLV.mdb_txn_abort(txn);
            dbi.close();
            if (envCreated)
                DTLV.mdb_env_close(env);
            for (BytePointer ptr : allocations)
                ptr.close();
            deleteDirectoryFiles(dir);
        }
    }

    static void testRankSampleIterator() {

        System.err.println("Testing rank-based list sample iterator ...");

        String dir = "db-rank-sample";
        List<BytePointer> allocations = new ArrayList<>();

        DTLV.MDB_env env = new DTLV.MDB_env();
        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        DTLV.MDB_txn rtxn = new DTLV.MDB_txn();
        DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
        keepAlive(cursor);
        IntPointer dbi = new IntPointer(1);

        boolean envCreated = false;
        boolean writeTxnActive = false;
        boolean readTxnActive = false;
        boolean cursorOpened = false;

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create rank sample env: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for rank sample env: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open rank sample env: " + result);
                return;
            }

            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin rank sample write txn: " + result);
                return;
            }
            writeTxnActive = true;

            int flags = DTLV.MDB_CREATE | DTLV.MDB_DUPSORT | DTLV.MDB_COUNTED | DTLV.MDB_PREFIX_COMPRESSION;
            result = DTLV.mdb_dbi_open(txn, "rank_sample", flags, dbi);
            if (result != 0) {
                System.err.println("Failed to open rank sample dbi: " + result);
                return;
            }

            String[][] dataset = {
                { "alpha", "aa" },
                { "alpha", "ab" },
                { "alpha", "ac" },
                { "bravo", "aa" },
                { "bravo", "ab" },
                { "charlie", "aa" }
            };

            List<String> orderedEntries = new ArrayList<>();

            for (String[] pair : dataset) {
                DTLV.MDB_val kval = new DTLV.MDB_val();
                fillValWithString(kval, pair[0], allocations);
                DTLV.MDB_val vval = new DTLV.MDB_val();
                fillValWithString(vval, pair[1], allocations);
                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put rank sample kv: " + result);
                    return;
                }
                orderedEntries.add(pair[0] + ":" + pair[1]);
            }

            result = DTLV.mdb_txn_commit(txn);
            if (result != 0) {
                System.err.println("Failed to commit rank sample data: " + result);
                return;
            }
            writeTxnActive = false;

            result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
            if (result != 0) {
                System.err.println("Failed to begin rank sample read txn: " + result);
                return;
            }
            readTxnActive = true;

            result = DTLV.mdb_cursor_open(rtxn, dbi.get(), cursor);
            if (result != 0) {
                System.err.println("Failed to open rank sample cursor: " + result);
                return;
            }
            cursorOpened = true;

            DTLV.MDB_val keyHolder = new DTLV.MDB_val();
            DTLV.MDB_val valHolder = new DTLV.MDB_val();

            long[] baseSample = { 0L, 3L, 5L };
            SizeTPointer indices = toSizeTPointer(baseSample);
            List<String> fullRankSamples = new ArrayList<>();

            DTLV.dtlv_list_rank_sample_iter iter =
                new DTLV.dtlv_list_rank_sample_iter();
            result = DTLV.dtlv_list_rank_sample_iter_create(
                iter, indices, baseSample.length,
                cursor, keyHolder, valHolder,
                null, null);
            if (result != 0) {
                System.err.println("Failed to create full-range rank iterator: " + result);
                indices.close();
                return;
            }
            for (int i = 0; i < baseSample.length; i++) {
                int hasNext = DTLV.dtlv_list_rank_sample_iter_has_next(iter);
                expect(hasNext == DTLV.DTLV_TRUE, "Rank iterator missing expected sample");
                String actual = mdbValToString(keyHolder) + ":" + mdbValToString(valHolder);
                expect(actual.equals(orderedEntries.get((int) baseSample[i])),
                       "Rank iterator produced unexpected entry");
                fullRankSamples.add(actual);
            }
            expect(DTLV.dtlv_list_rank_sample_iter_has_next(iter) == DTLV.DTLV_FALSE,
                   "Rank iterator should be exhausted");
            DTLV.dtlv_list_rank_sample_iter_destroy(iter);
            indices.close();

            DTLV.dtlv_list_key_range_full_val_iter fullValIter =
                new DTLV.dtlv_list_key_range_full_val_iter();
            result = DTLV.dtlv_list_key_range_full_val_iter_create(
                fullValIter, cursor, keyHolder, valHolder,
                DTLV.DTLV_TRUE, DTLV.DTLV_TRUE,
                null, null);
            if (result != 0) {
                System.err.println("Failed to create full value iterator: " + result);
                return;
            }
            List<String> viaFullIter = new ArrayList<>();
            while (DTLV.dtlv_list_key_range_full_val_iter_has_next(fullValIter)
                   == DTLV.DTLV_TRUE) {
                viaFullIter.add(mdbValToString(keyHolder) + ":" + mdbValToString(valHolder));
            }
            expect(viaFullIter.equals(orderedEntries),
                   "Full value iterator produced unexpected results");
            DTLV.dtlv_list_key_range_full_val_iter_destroy(fullValIter);

            long[] boundedSample = { 0L, 1L };
            SizeTPointer bounded = toSizeTPointer(boundedSample);

            DTLV.MDB_val startKey = new DTLV.MDB_val();
            fillValWithString(startKey, "bravo", allocations);
            DTLV.MDB_val endKey = new DTLV.MDB_val();
            fillValWithString(endKey, "bravo", allocations);

            DTLV.dtlv_list_rank_sample_iter boundedIter =
                new DTLV.dtlv_list_rank_sample_iter();
            result = DTLV.dtlv_list_rank_sample_iter_create(
                boundedIter, bounded, 2, cursor, keyHolder, valHolder,
                startKey, endKey);
            if (result != 0) {
                System.err.println("Failed to create bounded rank iterator: " + result);
                bounded.close();
                return;
            }

            String[] expectedBounded = { "bravo:aa", "bravo:ab" };
            List<String> boundedRankSamples = new ArrayList<>();
            for (String expected : expectedBounded) {
                int hasNext = DTLV.dtlv_list_rank_sample_iter_has_next(boundedIter);
                expect(hasNext == DTLV.DTLV_TRUE, "Bounded iterator missing expected sample");
                String actual = mdbValToString(keyHolder) + ":" + mdbValToString(valHolder);
                expect(actual.equals(expected),
                       "Bounded iterator produced unexpected entry");
                boundedRankSamples.add(actual);
            }
            expect(DTLV.dtlv_list_rank_sample_iter_has_next(boundedIter) == DTLV.DTLV_FALSE,
                   "Bounded iterator should be exhausted");
            DTLV.dtlv_list_rank_sample_iter_destroy(boundedIter);

            bounded.close();

            pass("Passed rank-based list sample iterator test.");
        } finally {
            if (cursorOpened)
                DTLV.mdb_cursor_close(cursor);
            if (readTxnActive)
                DTLV.mdb_txn_abort(rtxn);
            if (writeTxnActive)
                DTLV.mdb_txn_abort(txn);
            dbi.close();
            for (BytePointer ptr : allocations)
                ptr.close();
            if (envCreated)
                DTLV.mdb_env_close(env);
            deleteDirectoryFiles(dir);
        }
    }

    static void testKeyRankSampleIteratorShrink() {

        System.err.println("Testing key rank sample iterator with shrinking data ...");

        String dir = "db-key-rank-sample-shrink";
        List<BytePointer> allocations = new ArrayList<>();

        DTLV.MDB_env env = new DTLV.MDB_env();
        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
        keepAlive(cursor);
        IntPointer dbi = new IntPointer(1);
        SizeTPointer indices = null;
        DTLV.dtlv_key_rank_sample_iter iter = null;
        boolean iterCreated = false;

        boolean envCreated = false;
        boolean writeTxnActive = false;
        boolean cursorOpened = false;

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create shrink test env: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for shrink test: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open shrink test env: " + result);
                return;
            }

            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin shrink test write txn: " + result);
                return;
            }
            writeTxnActive = true;

            int flags = DTLV.MDB_CREATE | DTLV.MDB_COUNTED;
            result = DTLV.mdb_dbi_open(txn, "key_rank_sample_shrink", flags, dbi);
            if (result != 0) {
                System.err.println("Failed to open shrink test dbi: " + result);
                return;
            }

            String[][] dataset = {
                { "alpha", "v1" },
                { "bravo", "v2" },
                { "charlie", "v3" }
            };

            for (String[] pair : dataset) {
                DTLV.MDB_val kval = new DTLV.MDB_val();
                fillValWithString(kval, pair[0], allocations);
                DTLV.MDB_val vval = new DTLV.MDB_val();
                fillValWithString(vval, pair[1], allocations);
                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put shrink test kv: " + result);
                    return;
                }
            }

            result = DTLV.mdb_cursor_open(txn, dbi.get(), cursor);
            if (result != 0) {
                System.err.println("Failed to open shrink test cursor: " + result);
                return;
            }
            cursorOpened = true;

            long[] sample = { 0L, 1L };
            indices = toSizeTPointer(sample);

            DTLV.MDB_val keyHolder = new DTLV.MDB_val();
            DTLV.MDB_val valHolder = new DTLV.MDB_val();

            iter = new DTLV.dtlv_key_rank_sample_iter();
            result = DTLV.dtlv_key_rank_sample_iter_create(
                iter, indices, sample.length,
                cursor, keyHolder, valHolder,
                null, null);
            if (result != 0) {
                System.err.println("Failed to create shrink test iterator: " + result);
                return;
            }
            iterCreated = true;

            for (String[] pair : dataset) {
                DTLV.MDB_val deleteKey = new DTLV.MDB_val();
                fillValWithString(deleteKey, pair[0], allocations);
                result = DTLV.mdb_del(txn, dbi.get(), deleteKey, null);
                expect(result == 0, "Failed to delete key during shrink test");
            }

            long[] remaining = new long[1];
            result = DTLV.mdb_count_all(txn, dbi.get(), 0, remaining);
            expect(result == 0, "Failed to count entries after shrink");
            expect(remaining[0] == 0, "Shrink test did not remove all entries");

            int hasNext = DTLV.dtlv_key_rank_sample_iter_has_next(iter);
            expect(hasNext == DTLV.DTLV_FALSE,
                   "Key rank iterator should treat missing rank as exhausted after shrink");
            expect(DTLV.dtlv_key_rank_sample_iter_has_next(iter) == DTLV.DTLV_FALSE,
                   "Key rank iterator should stay exhausted after shrink");

            DTLV.dtlv_key_rank_sample_iter_destroy(iter);
            iter = null;
            iterCreated = false;

            if (indices != null) {
                indices.close();
                indices = null;
            }

            result = DTLV.mdb_txn_commit(txn);
            if (result != 0) {
                System.err.println("Failed to commit shrink test txn: " + result);
                return;
            }
            writeTxnActive = false;
            cursorOpened = false;

            pass("Passed key rank sample iterator shrink test.");
        } finally {
            if (cursorOpened)
                DTLV.mdb_cursor_close(cursor);
            if (writeTxnActive)
                DTLV.mdb_txn_abort(txn);
            if (indices != null)
                indices.close();
            if (iterCreated && iter != null)
                DTLV.dtlv_key_rank_sample_iter_destroy(iter);
            dbi.close();
            for (BytePointer ptr : allocations)
                ptr.close();
            if (envCreated)
                DTLV.mdb_env_close(env);
            deleteDirectoryFiles(dir);
        }
    }

    static void testKeyRankSampleIterator() {

        System.err.println("Testing key rank sample iterator ...");

        String dir = "db-key-rank-sample";
        List<BytePointer> allocations = new ArrayList<>();

        DTLV.MDB_env env = new DTLV.MDB_env();
        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        DTLV.MDB_txn rtxn = new DTLV.MDB_txn();
        DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
        keepAlive(cursor);
        IntPointer dbi = new IntPointer(1);

        boolean envCreated = false;
        boolean writeTxnActive = false;
        boolean readTxnActive = false;
        boolean cursorOpened = false;

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create key rank sample env: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for key rank sample env: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open key rank sample env: " + result);
                return;
            }

            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin key rank sample write txn: " + result);
                return;
            }
            writeTxnActive = true;

            int flags = DTLV.MDB_CREATE | DTLV.MDB_COUNTED;
            result = DTLV.mdb_dbi_open(txn, "key_rank_sample", flags, dbi);
            if (result != 0) {
                System.err.println("Failed to open key rank sample dbi: " + result);
                return;
            }

            String[][] dataset = {
                { "alpha", "v1" },
                { "bravo", "v2" },
                { "charlie", "v3" },
                { "delta", "v4" },
                { "echo", "v5" }
            };

            List<String> orderedKeys = new ArrayList<>();

            for (String[] pair : dataset) {
                DTLV.MDB_val kval = new DTLV.MDB_val();
                fillValWithString(kval, pair[0], allocations);
                DTLV.MDB_val vval = new DTLV.MDB_val();
                fillValWithString(vval, pair[1], allocations);
                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put key rank sample kv: " + result);
                    return;
                }
                orderedKeys.add(pair[0]);
            }

            result = DTLV.mdb_txn_commit(txn);
            if (result != 0) {
                System.err.println("Failed to commit key rank sample data: " + result);
                return;
            }
            writeTxnActive = false;

            result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
            if (result != 0) {
                System.err.println("Failed to begin key rank sample read txn: " + result);
                return;
            }
            readTxnActive = true;

            result = DTLV.mdb_cursor_open(rtxn, dbi.get(), cursor);
            if (result != 0) {
                System.err.println("Failed to open key rank sample cursor: " + result);
                return;
            }
            cursorOpened = true;

            DTLV.MDB_val keyHolder = new DTLV.MDB_val();
            DTLV.MDB_val valHolder = new DTLV.MDB_val();

            LongPointer keyCount = new LongPointer(1);
            result = DTLV.mdb_range_count_keys(rtxn, dbi.get(), null, null, 0, keyCount);
            expect(result == 0, "Key range count (full) failed");
            expect(keyCount.get() == orderedKeys.size(),
                   "Key range count (full) returned unexpected total");

            long[] baseSample = { 0L, 2L, 4L };
            SizeTPointer indices = toSizeTPointer(baseSample);
            List<String> fullRankSamples = new ArrayList<>();

            DTLV.dtlv_key_rank_sample_iter iter =
                new DTLV.dtlv_key_rank_sample_iter();
            result = DTLV.dtlv_key_rank_sample_iter_create(
                iter, indices, baseSample.length,
                cursor, keyHolder, valHolder,
                null, null);
            if (result != 0) {
                System.err.println("Failed to create full-range key rank iterator: " + result);
                indices.close();
                return;
            }
            for (int i = 0; i < baseSample.length; i++) {
                int hasNext = DTLV.dtlv_key_rank_sample_iter_has_next(iter);
                expect(hasNext == DTLV.DTLV_TRUE, "Key rank iterator missing expected sample");
                String actual = mdbValToString(keyHolder);
                expect(actual.equals(orderedKeys.get((int) baseSample[i])),
                       "Key rank iterator produced unexpected entry");
                fullRankSamples.add(actual);
            }
            expect(DTLV.dtlv_key_rank_sample_iter_has_next(iter) == DTLV.DTLV_FALSE,
                   "Key rank iterator should be exhausted");
            DTLV.dtlv_key_rank_sample_iter_destroy(iter);
            indices.close();

            long[] boundedSample = { 0L, 2L };
            SizeTPointer bounded = toSizeTPointer(boundedSample);

            DTLV.MDB_val startKey = new DTLV.MDB_val();
            fillValWithString(startKey, "bravo", allocations);
            DTLV.MDB_val endKey = new DTLV.MDB_val();
            fillValWithString(endKey, "delta", allocations);

            LongPointer boundedKeyCount = new LongPointer(1);
            int inclusiveFlags = DTLV.MDB_COUNT_LOWER_INCL | DTLV.MDB_COUNT_UPPER_INCL;
            result = DTLV.mdb_range_count_keys(rtxn, dbi.get(), startKey, endKey, inclusiveFlags, boundedKeyCount);
            expect(result == 0, "Key range count (bounded) failed");
            expect(boundedKeyCount.get() == 3,
                   "Key range count (bounded) returned unexpected total");

            DTLV.dtlv_key_rank_sample_iter boundedIter =
                new DTLV.dtlv_key_rank_sample_iter();
            result = DTLV.dtlv_key_rank_sample_iter_create(
                boundedIter, bounded, 2, cursor, keyHolder, valHolder,
                startKey, endKey);
            if (result != 0) {
                System.err.println("Failed to create bounded key rank iterator: " + result);
                bounded.close();
                return;
            }

            String[] expectedBounded = { "bravo", "delta" };
            List<String> boundedRankSamples = new ArrayList<>();
            for (String expected : expectedBounded) {
                int hasNext = DTLV.dtlv_key_rank_sample_iter_has_next(boundedIter);
                expect(hasNext == DTLV.DTLV_TRUE, "Bounded key iterator missing expected sample");
                String actual = mdbValToString(keyHolder);
                expect(actual.equals(expected),
                       "Bounded key iterator produced unexpected entry");
                boundedRankSamples.add(actual);
            }
            expect(DTLV.dtlv_key_rank_sample_iter_has_next(boundedIter) == DTLV.DTLV_FALSE,
                   "Bounded key iterator should be exhausted");
            DTLV.dtlv_key_rank_sample_iter_destroy(boundedIter);

            bounded.close();

            pass("Passed key rank sample iterator test.");
        } finally {
            if (cursorOpened)
                DTLV.mdb_cursor_close(cursor);
            if (readTxnActive)
                DTLV.mdb_txn_abort(rtxn);
            if (writeTxnActive)
                DTLV.mdb_txn_abort(txn);
            dbi.close();
            for (BytePointer ptr : allocations)
                ptr.close();
            if (envCreated)
                DTLV.mdb_env_close(env);
            deleteDirectoryFiles(dir);
        }
    }

    static void testKeyRankSampleIteratorDupsort() {

        System.err.println("Testing key rank sample iterator on dupsort ...");

        String dir = "db-key-rank-sample-dups";
        List<BytePointer> allocations = new ArrayList<>();

        DTLV.MDB_env env = new DTLV.MDB_env();
        DTLV.MDB_txn txn = new DTLV.MDB_txn();
        DTLV.MDB_txn rtxn = new DTLV.MDB_txn();
        DTLV.MDB_cursor cursor = new DTLV.MDB_cursor();
        keepAlive(cursor);
        IntPointer dbi = new IntPointer(1);

        boolean envCreated = false;
        boolean writeTxnActive = false;
        boolean readTxnActive = false;
        boolean cursorOpened = false;

        try {
            int result = DTLV.mdb_env_create(env);
            if (result != 0) {
                System.err.println("Failed to create dupsort key rank env: " + result);
                return;
            }
            envCreated = true;

            result = DTLV.mdb_env_set_maxdbs(env, 5);
            if (result != 0) {
                System.err.println("Failed to set max dbs for dupsort key rank env: " + result);
                return;
            }

            try {
                Files.createDirectories(Paths.get(dir));
            } catch (IOException e) {
                System.err.println("Failed to create directory: " + dir);
                e.printStackTrace();
                return;
            }

            int envFlags = DTLV.MDB_NOLOCK;
            result = DTLV.mdb_env_open(env, dir, envFlags, 0664);
            if (result != 0) {
                System.err.println("Failed to open dupsort key rank env: " + result);
                return;
            }

            result = DTLV.mdb_txn_begin(env, null, 0, txn);
            if (result != 0) {
                System.err.println("Failed to begin dupsort key rank write txn: " + result);
                return;
            }
            writeTxnActive = true;

            int flags = DTLV.MDB_CREATE | DTLV.MDB_COUNTED | DTLV.MDB_DUPSORT;
            result = DTLV.mdb_dbi_open(txn, "key_rank_sample_dups", flags, dbi);
            if (result != 0) {
                System.err.println("Failed to open dupsort key rank dbi: " + result);
                return;
            }

            String[][] dataset = {
                { "alpha", "a1" },
                { "alpha", "a2" },
                { "bravo", "b1" },
                { "bravo", "b2" },
                { "bravo", "b3" },
                { "charlie", "c1" }
            };

            for (String[] pair : dataset) {
                DTLV.MDB_val kval = new DTLV.MDB_val();
                fillValWithString(kval, pair[0], allocations);
                DTLV.MDB_val vval = new DTLV.MDB_val();
                fillValWithString(vval, pair[1], allocations);
                result = DTLV.mdb_put(txn, dbi.get(), kval, vval, 0);
                if (result != 0) {
                    System.err.println("Failed to put dupsort key rank kv: " + result);
                    return;
                }
            }

            result = DTLV.mdb_txn_commit(txn);
            if (result != 0) {
                System.err.println("Failed to commit dupsort key rank data: " + result);
                return;
            }
            writeTxnActive = false;

            result = DTLV.mdb_txn_begin(env, null, DTLV.MDB_RDONLY, rtxn);
            if (result != 0) {
                System.err.println("Failed to begin dupsort key rank read txn: " + result);
                return;
            }
            readTxnActive = true;

            result = DTLV.mdb_cursor_open(rtxn, dbi.get(), cursor);
            if (result != 0) {
                System.err.println("Failed to open dupsort key rank cursor: " + result);
                return;
            }
            cursorOpened = true;

            DTLV.MDB_val keyHolder = new DTLV.MDB_val();
            DTLV.MDB_val valHolder = new DTLV.MDB_val();

            long[] fullSample = { 0L, 3L, 5L };
            String[] expectedFullKeys = { "alpha", "bravo", "charlie" };
            String[] expectedFullVals = { "a1", "b2", "c1" };
            SizeTPointer fullIndices = toSizeTPointer(fullSample);

            DTLV.dtlv_key_rank_sample_iter iter =
                new DTLV.dtlv_key_rank_sample_iter();
            result = DTLV.dtlv_key_rank_sample_iter_create(
                iter, fullIndices, fullSample.length,
                cursor, keyHolder, valHolder,
                null, null);
            if (result != 0) {
                System.err.println("Failed to create dupsort full-range key rank iterator: " + result);
                fullIndices.close();
                return;
            }
            for (int i = 0; i < fullSample.length; i++) {
                int hasNext = DTLV.dtlv_key_rank_sample_iter_has_next(iter);
                expect(hasNext == DTLV.DTLV_TRUE, "Dupsort key rank iterator missing expected sample");
                String actualKey = mdbValToString(keyHolder);
                String actualVal = mdbValToString(valHolder);
                expect(actualKey.equals(expectedFullKeys[i]),
                       "Dupsort key rank iterator produced unexpected key");
                expect(actualVal.equals(expectedFullVals[i]),
                       "Dupsort key rank iterator produced unexpected value");
            }
            expect(DTLV.dtlv_key_rank_sample_iter_has_next(iter) == DTLV.DTLV_FALSE,
                   "Dupsort key rank iterator should be exhausted");
            DTLV.dtlv_key_rank_sample_iter_destroy(iter);
            fullIndices.close();

            long[] bravoSample = { 0L, 2L };
            String[] expectedBravoVals = { "b1", "b3" };
            SizeTPointer bravoIndices = toSizeTPointer(bravoSample);
            DTLV.MDB_val bravoKey = new DTLV.MDB_val();
            fillValWithString(bravoKey, "bravo", allocations);

            DTLV.dtlv_key_rank_sample_iter bravoIter =
                new DTLV.dtlv_key_rank_sample_iter();
            result = DTLV.dtlv_key_rank_sample_iter_create(
                bravoIter, bravoIndices, bravoSample.length,
                cursor, keyHolder, valHolder,
                bravoKey, bravoKey);
            if (result != 0) {
                System.err.println("Failed to create bounded dupsort key rank iterator: " + result);
                bravoIndices.close();
                return;
            }
            for (int i = 0; i < expectedBravoVals.length; i++) {
                int hasNext = DTLV.dtlv_key_rank_sample_iter_has_next(bravoIter);
                expect(hasNext == DTLV.DTLV_TRUE, "Bounded dupsort key iterator missing expected sample");
                String actualKey = mdbValToString(keyHolder);
                String actualVal = mdbValToString(valHolder);
                expect(actualKey.equals("bravo"),
                       "Bounded dupsort key iterator produced unexpected key");
                expect(actualVal.equals(expectedBravoVals[i]),
                       "Bounded dupsort key iterator produced unexpected value");
            }
            expect(DTLV.dtlv_key_rank_sample_iter_has_next(bravoIter) == DTLV.DTLV_FALSE,
                   "Bounded dupsort key iterator should be exhausted");
            DTLV.dtlv_key_rank_sample_iter_destroy(bravoIter);
            bravoIndices.close();

            pass("Passed dupsort key rank sample iterator test.");
        } finally {
            if (cursorOpened)
                DTLV.mdb_cursor_close(cursor);
            if (readTxnActive)
                DTLV.mdb_txn_abort(rtxn);
            if (writeTxnActive)
                DTLV.mdb_txn_abort(txn);
            dbi.close();
            for (BytePointer ptr : allocations)
                ptr.close();
            if (envCreated)
                DTLV.mdb_env_close(env);
            deleteDirectoryFiles(dir);
        }
    }

    static float[][] randomVectors(final int n, final int dimensions) {
        Random rand = new Random();
        float[][] data = new float[n][dimensions];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < dimensions; j++) {
                data[i][j] = rand.nextFloat();
            }
        }
        return data;
    }

    static DTLV.usearch_init_options_t createOpts(final long dimensions) {

        DTLV.usearch_init_options_t opts = new DTLV.usearch_init_options_t();

        opts.metric_kind(DTLV.usearch_metric_ip_k)
            .metric((DTLV.usearch_metric_t) null)
            .quantization(DTLV.usearch_scalar_f32_k)
            .dimensions(dimensions)
            .connectivity(3)
            .expansion_add(40)
            .expansion_search(16)
            .multi(false);

        return opts;
    }

    static void expect(boolean must_be_true, String message) {
        if (must_be_true)
            return;

        message = (message != null ? message : "Unit test failed");
        System.out.println(message);
        System.exit(-1);
    }

    static void expectNoError(PointerPointer<BytePointer> error, String message) {

        BytePointer errPtr = error.get(BytePointer.class);
        if (errPtr != null) {
            String msg = errPtr.getString();
            System.out.println(message + ": " + msg);
            System.exit(-1);
        }
    }

    static Path repoRoot() {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        if (Files.isDirectory(cwd.resolve("src"))) {
            return cwd;
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isDirectory(parent.resolve("src"))) {
            return parent;
        }
        fail("Could not locate repository root from " + cwd);
        return cwd;
    }

    static Path ensureEmbeddingModel() {
        if (embedModelOverride != null) {
            expect(Files.isRegularFile(embedModelOverride),
                   "Embedding model does not exist: " + embedModelOverride);
            return embedModelOverride;
        }

        Path root = repoRoot();
        Path targetModel = root.resolve("target").resolve("embedding-models").resolve(E5_MODEL_NAME);
        Path fallbackModel = root.resolve(E5_MODEL_NAME);

        if (Files.isRegularFile(targetModel)) {
            return targetModel;
        }
        if (Files.isRegularFile(fallbackModel)) {
            return fallbackModel;
        }

        try {
            Files.createDirectories(targetModel.getParent());

            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(E5_MODEL_URL))
                    .header("User-Agent", "dtlvnative-test")
                    .GET()
                    .build();

            Path tempFile = targetModel.resolveSibling(E5_MODEL_NAME + ".part");
            HttpResponse<Path> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.ofFile(tempFile));

            expect(response.statusCode() == 200,
                   "Failed to download embedding model from Hugging Face: HTTP " + response.statusCode());

            Files.move(tempFile, targetModel,
                       StandardCopyOption.REPLACE_EXISTING,
                       StandardCopyOption.ATOMIC_MOVE);
            return targetModel;
        } catch (IOException e) {
            fail("Failed to download embedding model from Hugging Face", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Interrupted while downloading embedding model", e);
        }

        return targetModel;
    }

    static void configureEmbeddingArgs(String[] args) {
        String envModel = System.getenv("DTLV_EMBED_MODEL_PATH");
        if (envModel != null && !envModel.isBlank()) {
            embedModelOverride = Paths.get(envModel).toAbsolutePath().normalize();
        }
        String envTextModel = System.getenv("DTLV_TEXT_MODEL_PATH");
        if (envTextModel != null && !envTextModel.isBlank()) {
            textModelOverride = Paths.get(envTextModel).toAbsolutePath().normalize();
        }
        String envVisionModel = System.getenv("DTLV_VISION_MODEL_PATH");
        if (envVisionModel != null && !envVisionModel.isBlank()) {
            visionModelOverride = Paths.get(envVisionModel).toAbsolutePath().normalize();
        }
        String envVisionMmproj = System.getenv("DTLV_VISION_MMPROJ_PATH");
        if (envVisionMmproj != null && !envVisionMmproj.isBlank()) {
            visionMmprojOverride = Paths.get(envVisionMmproj).toAbsolutePath().normalize();
        }
        String envOcrImage = System.getenv("DTLV_OCR_IMAGE_PATH");
        if (envOcrImage != null && !envOcrImage.isBlank()) {
            ocrImageOverride = Paths.get(envOcrImage).toAbsolutePath().normalize();
        }
        String envOcrNPredict = System.getenv("DTLV_OCR_N_PREDICT");
        if (envOcrNPredict != null && !envOcrNPredict.isBlank()) {
            ocrNPredictOverride = parseIntOption("DTLV_OCR_N_PREDICT", envOcrNPredict);
        }

        for (String arg : args) {
            if ("--llama-only".equals(arg)) {
                llamaOnly = true;
            } else if ("--ocr-only".equals(arg)) {
                ocrOnly = true;
            } else if (arg.startsWith("--embed-model=")) {
                String path = arg.substring("--embed-model=".length());
                embedModelOverride = Paths.get(path).toAbsolutePath().normalize();
            } else if (arg.startsWith("--text-model=")) {
                String path = arg.substring("--text-model=".length());
                textModelOverride = Paths.get(path).toAbsolutePath().normalize();
            } else if (arg.startsWith("--vision-model=")) {
                String path = arg.substring("--vision-model=".length());
                visionModelOverride = Paths.get(path).toAbsolutePath().normalize();
            } else if (arg.startsWith("--vision-mmproj=")) {
                String path = arg.substring("--vision-mmproj=".length());
                visionMmprojOverride = Paths.get(path).toAbsolutePath().normalize();
            } else if (arg.startsWith("--ocr-image=")) {
                String path = arg.substring("--ocr-image=".length());
                ocrImageOverride = Paths.get(path).toAbsolutePath().normalize();
            } else if (arg.startsWith("--ocr-n-predict=")) {
                String value = arg.substring("--ocr-n-predict=".length());
                ocrNPredictOverride = parseIntOption("--ocr-n-predict", value);
            } else if (!arg.startsWith("--")) {
                embedModelOverride = Paths.get(arg).toAbsolutePath().normalize();
            }
        }
    }

    static void testLlamaEmbedding() {
        System.err.println("Testing llama.cpp embedding ...");

        Path modelPath = ensureEmbeddingModel();
        DTLV.dtlv_llama_embedder embedder = new DTLV.dtlv_llama_embedder();
        int rc = DTLV.dtlv_llama_embedder_create(embedder, modelPath.toString(), 0, 0, 4, 1);
        expect(rc == 0, "Failed to create llama embedder: " + rc);

        FloatPointer output = null;
        try {
            int nEmbd = DTLV.dtlv_llama_embedder_n_embd(embedder);
            expect(nEmbd > 0, "Invalid embedding dimension: " + nEmbd);

            output = new FloatPointer(nEmbd);
            rc = DTLV.dtlv_llama_embed(embedder, "query: hello world", output, nEmbd);
            expect(rc == 0, "Failed to generate embedding: " + rc);

            double norm = 0.0;
            boolean hasMagnitude = false;
            for (int i = 0; i < nEmbd; i++) {
                float value = output.get(i);
                expect(Float.isFinite(value), "Embedding contains non-finite value at index " + i);
                norm += value * value;
                if (Math.abs(value) > 1.0e-6f) {
                    hasMagnitude = true;
                }
            }

            expect(hasMagnitude, "Embedding output is entirely zero");
            expect(Math.abs(Math.sqrt(norm) - 1.0) < 1.0e-3,
                   "Normalized embedding norm mismatch: " + Math.sqrt(norm));

            pass("Passed llama embedding test.");
        } finally {
            if (output != null) {
                output.close();
            }
            DTLV.dtlv_llama_embedder_destroy(embedder);
        }
    }

    static Path maybeTextModel() {
        if (textModelOverride == null) {
            return null;
        }

        expect(Files.isRegularFile(textModelOverride),
               "Text model does not exist: " + textModelOverride);
        return textModelOverride;
    }

    static void testLlamaSummarization() {
        System.err.println("Testing llama.cpp summarization ...");

        Path modelPath = maybeTextModel();
        if (modelPath == null) {
            pass("Skipped llama summarization test. Set DTLV_TEXT_MODEL_PATH or --text-model=...");
            return;
        }

        DTLV.dtlv_llama_generator generator = new DTLV.dtlv_llama_generator();
        int rc = DTLV.dtlv_llama_generator_create(generator, modelPath.toString(), 2048, 0, 4);
        expect(rc == 0, "Failed to create llama generator: " + rc);

        byte[] output = new byte[4096];
        String text =
                "Datalevin stores data locally, supports Datalog queries, and can manage "
                + "vector search in the same application process. The goal of this test is "
                + "to verify that the native llama.cpp generator can summarize a short "
                + "database-oriented document without crashing or returning an empty result.";

        try {
            int len = DTLV.dtlv_llama_summarize(generator, text, 96, output, output.length);
            expect(len >= 0, "Failed to summarize text: " + len);

            String summary = new String(output, 0, len, StandardCharsets.UTF_8).trim();
            expect(!summary.isBlank(), "Summary output is blank");
            expect(!summary.equals(text), "Summary output matches the source text exactly");

            pass("Passed llama summarization test.");
        } finally {
            DTLV.dtlv_llama_generator_destroy(generator);
        }
    }

    static Path maybeVisionModel() {
        if (visionModelOverride == null) {
            return null;
        }

        expect(Files.isRegularFile(visionModelOverride),
               "Vision model does not exist: " + visionModelOverride);
        return visionModelOverride;
    }

    static Path maybeVisionMmproj() {
        if (visionMmprojOverride == null) {
            return null;
        }

        expect(Files.isRegularFile(visionMmprojOverride),
               "Vision mmproj does not exist: " + visionMmprojOverride);
        return visionMmprojOverride;
    }

    static Path maybeOcrImage() {
        if (ocrImageOverride == null) {
            return null;
        }

        expect(Files.isRegularFile(ocrImageOverride),
               "OCR image does not exist: " + ocrImageOverride);
        return ocrImageOverride;
    }

    static void testLlamaOCR() {
        System.err.println("Testing llama.cpp OCR ...");

        Path modelPath = maybeVisionModel();
        Path mmprojPath = maybeVisionMmproj();
        Path imagePath = maybeOcrImage();
        if (modelPath == null || mmprojPath == null || imagePath == null) {
            pass("Skipped llama OCR test. Set DTLV_VISION_MODEL_PATH, DTLV_VISION_MMPROJ_PATH, and DTLV_OCR_IMAGE_PATH.");
            return;
        }

        DTLV.dtlv_llama_vision_generator generator = new DTLV.dtlv_llama_vision_generator();
        int rc = DTLV.dtlv_llama_vision_generator_create(
                generator,
                modelPath.toString(),
                mmprojPath.toString(),
                0,
                0,
                4,
                0,
                0);
        expect(rc == 0, "Failed to create llama vision generator: " + rc);

        byte[] output = new byte[8192];
        int nPredict = ocrNPredictOverride != 0 ? ocrNPredictOverride : 512;
        try {
            System.err.println("Using OCR n_predict=" + nPredict);
            int len = DTLV.dtlv_llama_ocr(generator, imagePath.toString(), nPredict, output, output.length);
            expect(len >= 0, "Failed to extract OCR text: " + len);

            String text = new String(output, 0, len, StandardCharsets.UTF_8).trim();
            expect(!text.isBlank(), "OCR output is blank");
            if (ocrOnly) {
                System.out.println("OCR output:");
                System.out.println(text);
            }

            pass("Passed llama OCR test.");
        } finally {
            DTLV.dtlv_llama_vision_generator_destroy(generator);
        }
    }

    static void fillValWithString(DTLV.MDB_val target, String value,
                                  List<BytePointer> arena) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        BytePointer ptr = new BytePointer(bytes.length);
        ByteBuffer buffer = ptr.position(0).limit(bytes.length).asByteBuffer();
        buffer.put(bytes);
        ptr.position(0);
        target.mv_size(bytes.length);
        target.mv_data(ptr);
        arena.add(ptr);
    }

    static SizeTPointer toSizeTPointer(long[] values) {
        SizeTPointer pointer = new SizeTPointer(values.length);
        for (int i = 0; i < values.length; i++) {
            pointer.put(i, values[i]);
        }
        return pointer;
    }

    static String mdbValToString(DTLV.MDB_val val) {
        if (val == null || val.mv_data() == null || val.mv_size() == 0) {
            return "";
        }
        ByteBuffer buffer =
            val.mv_data().position(0).limit((int) val.mv_size()).asByteBuffer();
        byte[] bytes = new byte[buffer.remaining()];
        buffer.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static void testUsearchInit(int collSize, int dimensions) {

        DTLV.usearch_init_options_t opts = createOpts(dimensions);

        expect(opts.metric_kind() == DTLV.usearch_metric_ip_k, "fail to get metric_kind");
        expect(opts.quantization() == DTLV.usearch_scalar_f32_k, "fail to get quantization");
        expect(opts.connectivity() == 3, "fail to get connectivity");
        expect(opts.dimensions() == dimensions, "fail to get dimensions");
        expect(opts.expansion_add() == 40, "fail to get expansion_add");
        expect(opts.expansion_search() == 16, "fail to get expansion_search");
        expect(opts.multi() == false, "fail to get multi");

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);
        System.out.println("called init");
        expect(index != null, "Failed to init index");

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);
        expectNoError(error, "Fail to free index");

        error.put(0, (BytePointer) null);
        index = DTLV.usearch_init(opts, error);
        expect(index != null, "Failed to init index");

        error.put(0, (BytePointer) null);
        long size = DTLV.usearch_size(index, error);
        expect(size == 0, "Failed to get index size");

        error.put(0, (BytePointer) null);
        long capacity = DTLV.usearch_capacity(index, error);
        expect(capacity == 0, "Failed to get index capacity");

        error.put(0, (BytePointer) null);
        long dims = DTLV.usearch_dimensions(index, error);
        expect(dimensions == dims, "Failed to get index dimensions");

        error.put(0, (BytePointer) null);
        long connectivity = DTLV.usearch_connectivity(index, error);
        expect(connectivity == opts.connectivity(),
                "Failed to get index connectivity");

        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);
        expectNoError(error, "Fail to reserve");

        error.put(0, (BytePointer) null);
        size = DTLV.usearch_size(index, error);
        expect(size == 0, "Failed to get index size");

        error.put(0, (BytePointer) null);
        capacity = DTLV.usearch_capacity(index, error);
        expect(capacity >= collSize, "Failed to get index capacity");

        error.put(0, (BytePointer) null);
        dims = DTLV.usearch_dimensions(index, error);
        expect(dimensions == dims, "Failed to get index dimensions");

        error.put(0, (BytePointer) null);
        connectivity = DTLV.usearch_connectivity(index, error);
        expect(connectivity == opts.connectivity(),
                "Failed to get index connectivity");

        error.put(0, (BytePointer) null);
        BytePointer hardware = DTLV.usearch_hardware_acceleration(index, error);
        expectNoError(error, "Fail to get hardware");
        System.out.println("SIMD Hardware ISA Name is: " + hardware.getString());

        error.put(0, (BytePointer) null);
        long memory = DTLV.usearch_memory_usage(index, error);
        expect(memory > 0, "Failed to get memory usage");
        System.out.println("Memory Usage is: " + memory);

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);
        expectNoError(error, "Fail to free index");

        pass("Passed init.");
    }


    static void testUsearchAdd(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t opts = createOpts(dimensions);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);

        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, (long)i, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add vector");
        }

        error.put(0, (BytePointer) null);
        long size = DTLV.usearch_size(index, error);
        expect(size == collSize, "Failed to get index size");

        error.put(0, (BytePointer) null);
        long capacity = DTLV.usearch_capacity(index, error);
        expect(capacity >= collSize, "Failed to get index capacity");

        for (int i = 0; i < collSize; i++) {
            error.put(0, (BytePointer) null);
            expect(DTLV.usearch_contains(index, (long) i, error),
                    "Failed to find key in index");
        }
        error.put(0, (BytePointer) null);
        expect(!DTLV.usearch_contains(index, (long) -1, error),
                "Found non existing key in index");

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);
        pass("Passed add.");
    }

    static void testUsearchFind(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t opts = createOpts(dimensions);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);
        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, (long) i, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add vector");
        }

        LongPointer keys = new LongPointer(new long[collSize]);
        FloatPointer distances = new FloatPointer(new float[collSize]);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            long found = DTLV.usearch_search(index, vecPtr, DTLV.usearch_scalar_f32_k,
                                             (long)collSize, keys, distances, error);
            expectNoError(error, "Fail to search");
            expect(found >= 1 && found <= collSize, "Vector cannot be found");
        }

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);
        pass("Passed find.");
    }

    static void testUsearchGet(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t opts = createOpts(dimensions);
        opts.multi(true);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);
        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        long key = 1;
        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, key, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add vector");
        }

        float[] vectors = new float[collSize * dimensions];
        FloatPointer vPtr= new FloatPointer(vectors);
        error.put(0, (BytePointer) null);
        long found = DTLV.usearch_get(index, key, (long) collSize, vPtr,
                                      DTLV.usearch_scalar_f32_k, error);
        expectNoError(error, "Fail to get");
        expect(found == collSize, "Key is missing");

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);

        pass("Passed get.");
    }

    static void testUsearchRemove(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t opts = createOpts(dimensions);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);
        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, (long)i, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add");
        }

        for (int i = 0; i < collSize; i++) {
            error.put(0, (BytePointer) null);
            DTLV.usearch_remove(index, (long) i, error);
            expectNoError(error, "Fail to remove");
        }

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);
        pass("Passed remove.");
    }

    static void testUsearchLoad(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t weird_opts = createOpts(dimensions);
        weird_opts.connectivity(11)
                .expansion_add(15)
                .expansion_search(19)
                .metric_kind(DTLV.usearch_metric_pearson_k)
                .quantization(DTLV.usearch_scalar_f64_k);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(weird_opts, error);
        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, (long) i, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add");
        }

        String dir = "us";

        error.put(0, (BytePointer) null);
        DTLV.usearch_save(index, dir, error);
        expectNoError(error, "Fail to save");
        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);

        error.put(0, (BytePointer) null);
        index = DTLV.usearch_init(weird_opts, error);
        expectNoError(error, "Fail to init");

        error.put(0, (BytePointer) null);
        DTLV.usearch_load(index, "us", error);
        expectNoError(error, "Fail to load");

        error.put(0, (BytePointer) null);
        long size = DTLV.usearch_size(index, error);
        expect(size == collSize, "Failed to get index size");
        error.put(0, (BytePointer) null);
        long capacity = DTLV.usearch_capacity(index, error);
        expect(capacity == collSize, "Failed to get index capacity");
        error.put(0, (BytePointer) null);
        long dims = DTLV.usearch_dimensions(index, error);
        expect(dimensions == dims, "Failed to get index dimensions");
        error.put(0, (BytePointer) null);
        long connectivity = DTLV.usearch_connectivity(index, error);
        expect(connectivity == weird_opts.connectivity(),
                "Failed to get index connectivity" + weird_opts.connectivity());

        for (int i = 0; i < collSize; i++) {
            error.put(0, (BytePointer) null);
            expect(DTLV.usearch_contains(index, (long)i, error),
                   "Fail to find key in index");
        }

        LongPointer keys = new LongPointer(new long[collSize]);
        FloatPointer distances = new FloatPointer(new float[collSize]);

        error.put(0, (BytePointer) null);
        DTLV.usearch_change_threads_search(index, 1, error);
        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            long found = DTLV.usearch_search(index, vecPtr, DTLV.usearch_scalar_f32_k,
                                             (long)collSize, keys, distances, error);
            expectNoError(error, "Fail to search");
            expect(found >= 1 && found <= collSize, "Vector cannot be found");
        }

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);

        deleteDirectoryFiles(dir);

        pass("Passed load.");
    }

    static void testUsearchView(int collSize, int dimensions) {

        PointerPointer<BytePointer> error = new PointerPointer<>(1);

        DTLV.usearch_init_options_t opts = createOpts(dimensions);
        error.put(0, (BytePointer) null);
        DTLV.usearch_index_t index = DTLV.usearch_init(opts, error);
        error.put(0, (BytePointer) null);
        DTLV.usearch_reserve(index, collSize, error);

        float[][] data = randomVectors(collSize, dimensions);

        for (int i = 0; i < collSize; i++) {
            FloatPointer vecPtr = new FloatPointer(data[i]);
            error.put(0, (BytePointer) null);
            DTLV.usearch_add(index, (long)i, vecPtr, DTLV.usearch_scalar_f32_k, error);
            expectNoError(error, "Fail to add");
        }

        String dir = "us";

        error.put(0, (BytePointer) null);
        DTLV.usearch_save(index, dir, error);
        expectNoError(error, "Fail to save");

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);

        error.put(0, (BytePointer) null);
        index = DTLV.usearch_init(opts, error);

        error.put(0, (BytePointer) null);
        DTLV.usearch_view(index, dir, error);
        expectNoError(error, "Fail to view");

        error.put(0, (BytePointer) null);
        DTLV.usearch_free(index, error);

        deleteDirectoryFiles(dir);

        pass("Passed view.");
    }

    static void testUsearch() {
        System.err.println("Testing usearch ...");

        int[] collSizes = { 11, 512 };
        int[] dims = { 83, 2 };

        for (int i = 0; i < collSizes.length; i++) {
            for (int j = 0; j < dims.length; j++) {
                final int collSize = collSizes[i];
                final int dim = dims[j];
                System.err.println("Testing " + collSize + " " + dim);
                String suffix = collSize + "x" + dim;
                runTest("usearch init " + suffix, () -> testUsearchInit(collSize, dim));
                runTest("usearch add " + suffix, () -> testUsearchAdd(collSize, dim));
                runTest("usearch find " + suffix, () -> testUsearchFind(collSize, dim));
                runTest("usearch get " + suffix, () -> testUsearchGet(collSize, dim));
                runTest("usearch remove " + suffix, () -> testUsearchRemove(collSize, dim));
                runTest("usearch load " + suffix, () -> testUsearchLoad(collSize, dim));
                runTest("usearch view " + suffix, () -> testUsearchView(collSize, dim));
            }
        }

        pass("Passed all usearch tests.");
    }

    public static void main(String[] args) {
        configureEmbeddingArgs(args);

        if (ocrOnly) {
            runTest("llama OCR", Test::testLlamaOCR);
            return;
        }

        if (!llamaOnly) {
            runTest("LMDB suite", Test::testLMDB);
            System.out.println("----");
            runTest("usearch suite", Test::testUsearch);
            System.out.println("----");
        }
        runTest("llama embedding", Test::testLlamaEmbedding);
        runTest("llama summarization", Test::testLlamaSummarization);
        runTest("llama OCR", Test::testLlamaOCR);
    }
}
