#include "dtlv_storage.h"
#include <assert.h>
#include <math.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#define CHECK(call) do { int rc_ = (call); if (rc_) { \
  fprintf(stderr, "%s: %s\n", #call, mdb_strerror(rc_)); abort(); } } while (0)

static void be32(unsigned char *p, uint32_t n) {
  for (int i = 3; i >= 0; i--, n >>= 8) p[i] = n;
}

static void be64(unsigned char *p, uint64_t n) {
  for (int i = 7; i >= 0; i--, n >>= 8) p[i] = n;
}

static void put(MDB_txn *txn, MDB_dbi dbi, uint64_t entity,
                int aid, int variant) {
  unsigned char k[8], v[96];
  be64(k, entity);
  memset(v, 'x', sizeof(v));
  be32(v, aid);
  v[4] = variant;
  MDB_val key = {sizeof(k), k}, value = {sizeof(v), v};
  /* Variable widths exercise ordinary duplicate leaves rather than DUPFIXED. */
  value.mv_size -= aid % 7;
  CHECK(mdb_put(txn, dbi, &key, &value, 0));
}

enum { FULL, SELECTIVE, KEYED };

static int compare(MDB_txn *txn, MDB_dbi dbi, const int32_t *aids, int n,
                   int mode) {
  MDB_cursor *project, *reference;
  CHECK(mdb_cursor_open(txn, dbi, &project));
  CHECK(mdb_cursor_open(txn, dbi, &reference));
  MDB_val key, refkey, firstval, values[8];
  dtlv_eav_projector *iter = NULL;
  if (mode != FULL)
    CHECK(dtlv_eav_projector_create(&iter, project, &key, values, aids, n));
  int entities = 0, complete = 0;
  for (int first = 1;; first = 0) {
    int rc = mdb_cursor_get(reference, &refkey, &firstval,
                            first ? MDB_FIRST : MDB_NEXT_NODUP);
    if (rc == MDB_NOTFOUND) break;
    CHECK(rc);
    int actual;
    if (mode == KEYED) {
      uint64_t eid = 0;
      for (int i = 0; i < 8; i++)
        eid = (eid << 8) | ((unsigned char *)refkey.mv_data)[i];
      actual = dtlv_eav_projector_seek(iter, eid);
    } else if (mode == SELECTIVE) {
      actual = dtlv_eav_projector_next(iter);
    } else {
      actual = dtlv_eav_project_next(project, &key, values, aids, n, first);
    }
    assert(key.mv_size == refkey.mv_size);
    assert(!memcmp(key.mv_data, refkey.mv_data, key.mv_size));
    int expected = DTLV_TRUE;
    for (int i = 0; i < n; i++) {
      unsigned char prefix[4];
      be32(prefix, aids[i]);
      MDB_val expectedval = {4, prefix};
      rc = mdb_cursor_get(reference, &refkey, &expectedval, MDB_GET_BOTH_RANGE);
      if (rc != MDB_NOTFOUND) CHECK(rc);
      if (rc == MDB_NOTFOUND || memcmp(prefix, expectedval.mv_data, 4)) {
        expected = DTLV_FALSE;
        break;
      }
      if (actual == DTLV_TRUE) {
        assert(values[i].mv_size == expectedval.mv_size);
        assert(!memcmp(values[i].mv_data, expectedval.mv_data,
                       values[i].mv_size));
      }
    }
    assert(actual == expected);
    if (actual == DTLV_TRUE) complete++;
    entities++;
  }
  for (int i = 0; i < 2; i++)
    assert((iter ? dtlv_eav_projector_next(iter)
            : dtlv_eav_project_next(project, &key, values, aids, n,
                                    !entities && !i)) == MDB_NOTFOUND);
  dtlv_eav_projector_destroy(iter);
  mdb_cursor_close(reference);
  mdb_cursor_close(project);
  printf("projection %d fields, mode=%d: %d entities, %d complete\n",
         n, mode, entities, complete);
  return entities;
}

static void check_ave_batches(MDB_txn *txn, MDB_dbi dbi) {
  MDB_cursor *cur;
  MDB_val key, page, lo = {1, "a"}, hi = {1, "d"};
  dtlv_key_iter *it;
  CHECK(mdb_cursor_open(txn, dbi, &cur));
  CHECK(dtlv_key_iter_create(&it, cur, &key, &page, DTLV_TRUE,
                             DTLV_FALSE, DTLV_TRUE, &lo, &hi));
  assert(dtlv_ave_batch_next(it, &lo) == EINVAL);
  int n = 0, batches = 0;
  while (n < 10004) {
    assert(dtlv_ave_batch_next(it, NULL) == DTLV_TRUE);
    assert(key.mv_size == 1 && page.mv_size && !(page.mv_size % 8));
    ++batches;
    for (size_t off = 0; off < page.mv_size; off += 8, ++n) {
      unsigned char expected[8];
      char k = n < 10000 ? 'b' : n == 10000 ? 'c' : 'd';
      assert(*(char *)key.mv_data == k);
      be64(expected, n < 10000 ? n : n == 10000 ? 0 : n - 10001);
      assert(!memcmp((char *)page.mv_data + off, expected, 8));
    }
  }
  assert(n == 10004 && batches > 3 && batches < n);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  dtlv_key_iter_destroy(it);

  CHECK(dtlv_key_iter_create(&it, cur, &key, &page, DTLV_TRUE,
                             DTLV_TRUE, DTLV_TRUE, NULL, NULL));
  MDB_val large = {1, "b"}, missing = {1, "z"};
  assert(dtlv_ave_batch_next(it, &large) == DTLV_TRUE);
  assert(page.mv_size > 8 && page.mv_size < 80000);
  assert(dtlv_ave_batch_next(it, &missing) == DTLV_FALSE);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  assert(dtlv_ave_batch_next(it, &lo) == DTLV_TRUE && page.mv_size == 8);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  assert(dtlv_ave_batch_next(it, &large) == DTLV_TRUE);
  size_t bytes = page.mv_size;
  while (dtlv_ave_batch_next(it, NULL) == DTLV_TRUE) bytes += page.mv_size;
  assert(bytes == 80000);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  MDB_val wide = {1, "f"};
  assert(dtlv_ave_batch_next(it, &wide) == MDB_SUCCESS);
  assert(page.mv_size == 16);
  assert(dtlv_ave_batch_next(it, &lo) == DTLV_TRUE && page.mv_size == 8);
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  dtlv_key_iter_destroy(it);

  CHECK(dtlv_key_iter_create(&it, cur, &key, &page, DTLV_TRUE,
                             DTLV_TRUE, DTLV_TRUE, &wide, NULL));
  for (int i = 0; i < 3; ++i) {
    unsigned char expected[16] = {0};
    be64(expected + 8, i);
    assert(dtlv_ave_batch_next(it, NULL) == MDB_SUCCESS);
    assert(key.mv_size == 1 && !memcmp(key.mv_data, "f", 1));
    assert(page.mv_size == 16 && !memcmp(page.mv_data, expected, 16));
  }
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_TRUE && page.mv_size == 8);
  assert(key.mv_size == 1 && !memcmp(key.mv_data, "g", 1));
  assert(dtlv_ave_batch_next(it, NULL) == DTLV_FALSE);
  dtlv_key_iter_destroy(it);
  mdb_cursor_close(cur);
}

static void test_numeric(const char *directory, unsigned flags) {
  MDB_env *env;
  MDB_txn *txn;
  MDB_dbi dbi;
  CHECK(mdb_env_create(&env));
  CHECK(mdb_env_open(env, directory, MDB_NOTLS, 0600));
  CHECK(mdb_txn_begin(env, NULL, 0, &txn));
  CHECK(mdb_dbi_open(txn, NULL, MDB_DUPSORT | flags, &dbi));
  const uint64_t sign = UINT64_C(1) << 63;
  for (int i = 1; i <= 7; i++) {
    unsigned char k[8], v[15] = {0};
    MDB_val key = {8, k}, value = {15, v};
    be64(k, 100 * i);
    be32(v, 2);
    v[4] = i == 3 ? 0xc0 : 0xf8;
    be64(v + 5, i == 3 ? UINT64_MAX : (uint64_t)i);
    v[14] = 1;
    CHECK(mdb_put(txn, dbi, &key, &value, 0));
    if (i <= 2) continue;
    be32(v, 7);
    v[4] = 0xf6;
    be64(v + 5, i == 3 ? ~sign : sign + i);
    if (i == 6) v[14] = 2;
    CHECK(mdb_put(txn, dbi, &key, &value, 0));
  }
  CHECK(mdb_txn_commit(txn));
  CHECK(mdb_txn_begin(env, NULL, MDB_RDONLY, &txn));
  MDB_cursor *cur;
  MDB_val key, values[2];
  dtlv_eav_projector *it;
  int32_t aids[] = {2, 7};
  uint64_t data[7];
  CHECK(mdb_cursor_open(txn, dbi, &cur));
  CHECK(dtlv_eav_projector_create(&it, cur, &key, values, aids, 2));
  assert(dtlv_eav_projector_batch(it, -1, 2, 2, data, 6) == EINVAL);
  assert(dtlv_eav_projector_batch(it, -1, 2, 0, data, 7) == EINVAL);
  assert(dtlv_eav_projector_batch(it, -1, 2, 2, data, 7) == DTLV_TRUE);
  assert(data[0] == 0);
  assert(dtlv_eav_projector_batch(it, -1, 2, 2, data, 7) == DTLV_TRUE);
  assert(data[0] == 2 && data[1] == 300 && data[2] == 400);
  assert(data[3] == UINT64_MAX && data[4] == 4);
  assert(data[5] == sign && data[6] == 4);
  assert(dtlv_eav_projector_batch(it, -1, 2, 2, data, 7) == DTLV_FALSE);
  assert(data[0] == 1 && data[1] == 500);
  assert(((unsigned char *)values[1].mv_data)[14] == 2);
  assert(dtlv_eav_projector_batch(it, -1, 2, 2, data, 7) == MDB_NOTFOUND);
  assert(data[0] == 1 && data[1] == 700);
  assert(dtlv_eav_projector_seek(it, 200) == DTLV_FALSE);
  assert(dtlv_eav_projector_batch(it, 400, 2, 2, data, 7) == MDB_NOTFOUND);
  assert(data[0] == 1 && data[1] == 300);
  dtlv_eav_projector_destroy(it);
  mdb_cursor_close(cur);
  mdb_txn_abort(txn);
  mdb_env_close(env);
}

static void test_ave(const char *directory) {
  MDB_env *env;
  MDB_txn *txn;
  MDB_dbi dbi;
  CHECK(mdb_env_create(&env));
  CHECK(mdb_env_set_mapsize(env, 32 * 1024 * 1024));
  CHECK(mdb_env_open(env, directory, MDB_NOTLS, 0600));
  CHECK(mdb_txn_begin(env, NULL, 0, &txn));
  CHECK(mdb_dbi_open(txn, NULL, MDB_DUPSORT | MDB_DUPFIXED, &dbi));
  for (char k = 'a'; k <= 'g'; ++k) {
    int count = k == 'b' ? 10000 : (k == 'd' || k == 'f') ? 3 : 1;
    size_t width = k == 'f' ? 16 : 8;
    for (int i = 0; i < count; ++i) {
      unsigned char buf[16] = {0};
      be64(buf + width - 8, i);
      MDB_val key = {1, &k}, val = {width, buf};
      CHECK(mdb_put(txn, dbi, &key, &val, 0));
    }
  }
  CHECK(mdb_txn_commit(txn));
  CHECK(mdb_txn_begin(env, NULL, MDB_RDONLY, &txn));
  check_ave_batches(txn, dbi);
  mdb_txn_abort(txn);
  mdb_env_close(env);
}

static void cleanup(const char *directory) {
  char path[256];
  snprintf(path, sizeof(path), "%s/data.mdb", directory);
  assert(!unlink(path));
  snprintf(path, sizeof(path), "%s/lock.mdb", directory);
  assert(!unlink(path));
}

static void test_columns(void) {
  const double x[] = {0.0, 0.5, 1.0, 0.25, 1.0, NAN};
  const double y[] = {1, 2, 3, 4, 5, 0};
  double sum = 3;
  const uint8_t codes8[] = {0, 1, 0, 1, 0, 1};
  const uint16_t codes16[] = {0, 257, 0, 257, 0, 257};
  uint8_t mask[258] = {1};
  assert(dtlv_column_reduce(6, x, y, 0, 1, 4, NULL, NULL,
                            NULL, NULL, NULL, 0) == 4);
  assert(dtlv_column_reduce(6, x, y, 0, 1, 4, y, &sum,
                            codes8, NULL, mask, 2) == 2);
  assert(sum == 6);
  assert(dtlv_column_reduce(6, x, y, 0, 1, 4, y, &sum,
                            NULL, codes16, mask, 258) == 2);
  assert(sum == 9);
  assert(dtlv_column_reduce(6, x, y, 0, 1, 4, y, &sum,
                            NULL, codes16, mask, 2) == -1);
  assert(sum == 9);
  const double a[] = {1.0 + 0x1p-27}, b[] = {1.0 - 0x1p-27};
  sum = -1;
  assert(dtlv_column_reduce(1, a, b, 0, 2, 2, b, &sum,
                            NULL, NULL, NULL, 0) == 1);
  assert(sum == 0); /* A contracted multiply-add would leave a residual. */

  const int64_t ids[] = {INT64_MIN, 6, 7, 70, 71, INT64_MAX, 7};
  const uint64_t bits[] = {UINT64_C(1) << 63 | 1, 1};
  const uint64_t other[] = {UINT64_MAX, 2};
  int32_t rows[7];
  assert(dtlv_column_member(7, ids, 7, bits, 2, rows) == 4);
  assert(rows[0] == 2 && rows[1] == 3 && rows[2] == 4 && rows[3] == 6);
  assert(dtlv_column_member(7, ids, 7, bits, 2, NULL) == 4);
  assert(dtlv_column_member(4097, ids, 7, bits, 2, NULL) == -1);
  assert(dtlv_column_intersection(bits, other, 0, 2) == 2);
  assert(dtlv_column_intersection(bits, other, 1, 1) == 0);
  assert(dtlv_column_intersection(bits, other, -1, 1) == -1);
}

int main(void) {
  test_columns();
  char directory[] = "/tmp/dtlv-eav-projection-XXXXXX";
  assert(mkdtemp(directory));
  for (int compressed = 0; compressed <= 1; compressed++) {
    MDB_env *env;
    MDB_txn *txn;
    MDB_dbi dbi;
    CHECK(mdb_env_create(&env));
    CHECK(mdb_env_set_mapsize(env, 32 * 1024 * 1024));
    CHECK(mdb_env_open(env, directory, MDB_NOTLS, 0600));
    CHECK(mdb_txn_begin(env, NULL, 0, &txn));
    CHECK(mdb_dbi_open(txn, NULL, MDB_DUPSORT |
                        (compressed ? MDB_PREFIX_COMPRESSION : 0), &dbi));
    const int32_t fields[] = {2, 7, 9};
    assert(compare(txn, dbi, fields, 3, 0) == 0);
    for (int e = 1; e <= 1000; e++) {
      if (e % 11 == 0) {
        put(txn, dbi, e, 7, 0); /* Single-datom entities. */
      } else {
        for (int a = 1; a <= 12; a++) {
          if (a == 7 && e % 3 == 0) continue;
          put(txn, dbi, e, a, 0);
          if (a == 7) put(txn, dbi, e, a, 1); /* First duplicate wins. */
        }
      }
    }
    /* Multi-page duplicate tree with selected fields far apart. */
    uint64_t wide = UINT64_C(0x0102030405060708);
    for (int a = 1; a <= 3000; a++) put(txn, dbi, wide, a, 0);
    MDB_cursor *cursor;
    MDB_val key, values[3];
    dtlv_eav_projector *iter;
    CHECK(mdb_cursor_open(txn, dbi, &cursor));
    CHECK(dtlv_eav_projector_create(&iter, cursor, &key, values, fields, 3));
    assert(dtlv_eav_projector_seek(iter, 1) == MDB_INCOMPATIBLE);
    dtlv_eav_projector_destroy(iter);
    mdb_cursor_close(cursor);
    CHECK(mdb_txn_commit(txn));
    CHECK(mdb_txn_begin(env, NULL, MDB_RDONLY, &txn));
    const int32_t one[] = {7};
    const int32_t sparse[] = {1, 255, 256, 1000, 3000};
    const int32_t missing_first[] = {0, 7}, missing_last[] = {7, 4000};
    for (int mode = FULL; mode <= KEYED; mode++) {
      assert(compare(txn, dbi, fields, 3, mode) == 1001);
      assert(compare(txn, dbi, one, 1, mode) == 1001);
      assert(compare(txn, dbi, sparse, 5, mode) == 1001);
      assert(compare(txn, dbi, missing_first, 2, mode) == 1001);
      assert(compare(txn, dbi, missing_last, 2, mode) == 1001);
    }
    CHECK(mdb_cursor_open(txn, dbi, &cursor));
    CHECK(dtlv_eav_projector_create(&iter, cursor, &key, values, fields, 3));
    assert(dtlv_eav_projector_seek(NULL, 1) == EINVAL);
    assert(dtlv_eav_projector_seek(iter, wide) == DTLV_TRUE);
    assert(dtlv_eav_projector_next(iter) == MDB_NOTFOUND);
    assert(dtlv_eav_projector_seek(iter, 3) == DTLV_FALSE);
    assert(dtlv_eav_projector_next(iter) == DTLV_TRUE);
    assert(((unsigned char *)key.mv_data)[7] == 4);
    assert(dtlv_eav_projector_seek(iter, 1001) == MDB_NOTFOUND);
    assert(dtlv_eav_projector_next(iter) == DTLV_TRUE);
    assert(((unsigned char *)key.mv_data)[7] == 1);
    assert(dtlv_eav_projector_seek(iter, 0) == MDB_NOTFOUND);
    assert(dtlv_eav_projector_seek(iter, UINT64_MAX) == MDB_NOTFOUND);
    assert(dtlv_eav_projector_seek(iter, 1) == DTLV_TRUE);
    assert(dtlv_eav_projector_seek(iter, 1) == DTLV_TRUE);
    dtlv_eav_projector_destroy(iter);
    const int32_t invalid[] = {7, 2};
    assert(dtlv_eav_project_next(cursor, &key, values, invalid, 2, 1)
           == EINVAL);
    assert(dtlv_eav_project_next(cursor, &key, values, fields, 0, 1) == EINVAL);
    assert(dtlv_eav_project_next(NULL, &key, values, fields, 3, 1) == EINVAL);
    mdb_cursor_close(cursor);
    mdb_txn_abort(txn);
    mdb_env_close(env);
    cleanup(directory);
  }
  test_numeric(directory, 0);
  cleanup(directory);
  test_numeric(directory, MDB_PREFIX_COMPRESSION);
  cleanup(directory);
  test_ave(directory);
  cleanup(directory);
  assert(!rmdir(directory));
  puts("EAV projection and AVE batch tests passed");
  return 0;
}
