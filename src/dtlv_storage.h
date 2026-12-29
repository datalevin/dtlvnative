/** @file dtlv.h
 *	Native supporting functions for Datalevin: a simple, fast and
 *  versatile Datalog database.
 *
 *  Datalevin works with LMDB, a Btree based key value store. This library
 *  provides an iterator interface to LMDB.
 *
 *	@author	Huahai Yang
 *
 *	@copyright Copyright 2020-2025. Huahai Yang. All rights reserved.
 *
 *  This code is released under Eclipse Public License 2.0.
 */

#ifndef DTLV_STORAGE_H
#define DTLV_STORAGE_H

#include "lmdb/libraries/liblmdb/dlmdb.h"
#include "dtlv_common.h"
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

  /*
   * Borrow one block of at most 4096 rows (or words). No allocations,
   * waiting, or pointers retained. Array lengths are checked by the caller.
   * Count lo <= x <= hi and y < limit, optionally summing x * factor
   * into sum[0]. If present, unsigned dictionary codes index the mask.
   */
  int dtlv_column_reduce(int n, const double *x, const double *y,
                         double lo, double hi, double limit,
                         const double *factor, double *sum,
                         const uint8_t *codes8, const uint16_t *codes16,
                         const uint8_t *mask, int capacity);

  /* Compact matching row offsets in order, or just count if rows is NULL. */
  int dtlv_column_member(int n, const int64_t *ids, int64_t first,
                         const uint64_t *words, int length, int32_t *rows);

  /* Count the intersection of two already dense bitmaps. */
  int dtlv_column_intersection(const uint64_t *a, const uint64_t *b,
                               int start, int n);

  /* Older bundled DLMDB revisions can still apply the same deletion. */
  static inline int dtlv_del_with_hint(MDB_txn *txn, MDB_dbi dbi,
                                       MDB_val *key, MDB_val *data,
                                       size_t replacement_size) {
#ifdef MDB_HAS_DEL_WITH_HINT
    return mdb_del_with_hint(txn, dbi, key, data, replacement_size);
#else
    return mdb_del(txn, dbi, key, data);
#endif
  }

  /**
   * Opaque structure for a iterator that iterates by keys only.
   */
  typedef struct dtlv_key_iter dtlv_key_iter;

  /**
   * A function to create a key iterator.
   *
   * @param iter The address where the iterator will be stored.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param forward iterate forward (DTLV_TRUE) or backward (DTLV_FALSE).
   * @param start if to include (DTLV_TRUE) or not (DTLV_FALSE) start_key.
   * @param end if to include (DTLV_TRUE) or not (DTLV_FALSE) end_key.
   * @param start_key The start key, could be null
   * @param end_key The end key, could be null.
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_key_iter_create(dtlv_key_iter **iter,
                           MDB_cursor *cur, MDB_val *key, MDB_val *val,
                           int forward, int start, int end,
                           MDB_val *start_key, MDB_val *end_key);

  /**
   * A function to indicate if the key iterator has the next item. If it does,
   * the key will be in the key argument passed to dtlv_key_iter_create, same
   * with value.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE on true,  DTLV_FALSE on false, or an error code.
   */
  int dtlv_key_iter_has_next(dtlv_key_iter *iter);

  /**
   * Read one packed page of big-endian 8-byte IDs on a forward DUPFIXED
   * key iterator. Use a read transaction. Do not mix with key iteration.
   * With NULL seek, scan the configured key range. A non-NULL seek on an
   * unbounded iterator starts a single posting, discarding any unread IDs.
   * After seeking, NULL continues only that posting until another seek.
   * DTLV_TRUE returns a packed page of IDs. For other duplicate widths,
   * MDB_SUCCESS returns one unsplit value. In both cases the key and value
   * are borrowed until the next cursor move. DTLV_FALSE means exhausted
   * or missing. Other results are errors.
   */
  int dtlv_ave_batch_next(dtlv_key_iter *iter, MDB_val *seek);

  /**
   * A function to release memory of the iterator.
   *
   * @param iter The iterator handle.
  */
  void dtlv_key_iter_destroy(dtlv_key_iter *iter);

  /**
   * Opaque structure for a rank based key sample iterator.
   */
  typedef struct dtlv_key_rank_sample_iter dtlv_key_rank_sample_iter;

  /**
   * Create a rank based key sample iterator. Iteration is forward only with
   * inclusive start/end key boundaries and requires a counted DB. On dupsort
   * DBs ranks are over key/value pairs (duplicate keys will surface multiple
   * times).
   *
   * @param iter The address where the iterator will be stored.
   * @param indices The array of strictly increasing sample indices relative to
   *                the range start.
   * @param samples The number of indices.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param start_key Optional inclusive start key, may be NULL.
   * @param end_key Optional inclusive end key, may be NULL.
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_key_rank_sample_iter_create(dtlv_key_rank_sample_iter **iter,
                                       size_t *indices, int samples,
                                       MDB_cursor *cur, MDB_val *key,
                                       MDB_val *val, MDB_val *start_key,
                                       MDB_val *end_key);

  /**
   * Advance the rank based key sample iterator.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE when a sample has been materialized into key/val.
   */
  int dtlv_key_rank_sample_iter_has_next(dtlv_key_rank_sample_iter *iter);

  /**
   * Destroy the rank based key sample iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_key_rank_sample_iter_destroy(dtlv_key_rank_sample_iter *iter);

  /**
   * Opaque structure for a list iterator that iterates both key and values (list)
   * for a dupsort DBI.
   */
  typedef struct dtlv_list_iter dtlv_list_iter;

  /**
   * A function to create a list iterator.
   *
   * @param iter The address where the iterator will be stored.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param kforward iterate keys forward (DTLV_TRUE) or not.
   * @param kstart if to include (DTLV_TRUE) or not the start_key.
   * @param kend if to include (DTLV_TRUE) or not the end_key.
   * @param start_key The start key.
   * @param end_key The end key..
   * @param vforward iterate values forward (DTLV_TRUE) or not.
   * @param vstart if to include (DTLV_TRUE) or not the start_val.
   * @param vend if to include (DTLV_TRUE) or not the end_val.
   * @param start_val The start value.
   * @param end_val The end value.
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_list_iter_create(dtlv_list_iter **iter,
                            MDB_cursor *cur, MDB_val *key, MDB_val *val,
                            int kforward, int kstart, int kend,
                            MDB_val *start_key, MDB_val *end_key,
                            int vforward, int vstart, int vend,
                            MDB_val *start_val, MDB_val *end_val);

  /**
   * A function to indicate if the list iterator has the next item. If it
   * does, the key will be in the key argument passed to dtlv_list_iter_create,
   * the same with value.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE on true and DTLV_FALSE on false.
   */
  int dtlv_list_iter_has_next(dtlv_list_iter *iter);

  /**
   * A function to destroy the list iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_list_iter_destroy(dtlv_list_iter *iter);

  /**
   * Opaque structure for a list value iterator that iterates values
   * (forward only currently) of keys for a dupsort DBI.
   */
  typedef struct dtlv_list_val_iter dtlv_list_val_iter;

  /**
   * A function to create a list values iterator.
   *
   * @param iter The address where the iterator will be stored.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param start_val Inclusive start value bound (optional).
   * @param end_val Inclusive end value bound (optional).
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_list_val_iter_create(dtlv_list_val_iter **iter,
                                MDB_cursor *cur, MDB_val *key, MDB_val *val,
                                MDB_val *start_val, MDB_val *end_val);

  /**
   * A function to seek to a key.
   *
   * @param iter The iterator handle.
   * @param k The key to seek.
   * @return DTLV_TRUE on found and DTLV_FALSE when not found.
   */
  int dtlv_list_val_iter_seek(dtlv_list_val_iter *iter, MDB_val *k);

  /**
   * A function to indicate if the iterator has the next item. If it does,
   * the value will be in val argument passed to dtlv_list_val_iter_create.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE on true and DTLV_FALSE on false.
   */
  int dtlv_list_val_iter_has_next(dtlv_list_val_iter *iter);

  /**
   * A function to destroy the list val iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_list_val_iter_destroy(dtlv_list_val_iter *iter);

  /**
   * Opaque structure for a list value iterator that iterates all values
   * of the key, without value comparisons, for a dupsort DBI.
   */
  typedef struct dtlv_list_val_full_iter dtlv_list_val_full_iter;

  /**
   * A function to create a list values full iterator.
   *
   * @param iter The address where the iterator will be stored.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_list_val_full_iter_create(dtlv_list_val_full_iter **iter,
                                     MDB_cursor *cur,
                                     MDB_val *key, MDB_val *val);

  /**
   * A function to seek to a key.
   *
   * @param iter The iterator handle.
   * @param k The key to seek.
   * @return DTLV_TRUE on found and DTLV_FALSE when not found.
   */
  int dtlv_list_val_full_iter_seek(dtlv_list_val_full_iter *iter, MDB_val *k);

  /**
   * A function to indicate if the iterator has the next item. If it does,
   * the value will be in val argument passed to dtlv_list_val_full_iter_create.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE on true and DTLV_FALSE on false.
   */
  int dtlv_list_val_full_iter_has_next(dtlv_list_val_full_iter *iter);

  /**
   * A function to destroy the list val full iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_list_val_full_iter_destroy(dtlv_list_val_full_iter *iter);

  /**
   * A function to return the count of values for a key.
   *
   * @param iter The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @return The value count.
   */
  size_t dtlv_list_val_count(MDB_cursor *cur, MDB_val *key, MDB_val *val);

  /**
   * Opaque structure for iterating a key range while visiting every value per
   * key using full duplicate spans.
   */
  /**
   * Advance an EAV cursor by one entity and project sorted, distinct aids.
   * Values must point to at least count MDB_val descriptors. No Datalevin
   * values are decoded; LMDB may materialize compressed duplicate pages in
   * cursor-owned storage. Returned descriptors and the entity key are borrowed
   * until this cursor moves or the transaction ends. Single-value keys and
   * duplicate sub-databases are supported. The caller must use uncompressed
   * EAV keys/values and establish cardinality-one semantics separately.
   * Pass first != 0 to start at MDB_FIRST; subsequent calls use NEXT_NODUP.
   * Return DTLV_TRUE for a complete row, DTLV_FALSE for a missing attribute,
   * MDB_NOTFOUND at EOF, or an LMDB/errno failure. Ignore values unless true.
   */
  int dtlv_eav_project_next(MDB_cursor *cur, MDB_val *key, MDB_val *values,
                            const int32_t *aids, int count, int first);

  /** Invocation-local selective EAV projection; output views expire on advance.
   * Requires a read-only cursor, raw EAV encoding and bytewise duplicate order. */
  typedef struct dtlv_eav_projector dtlv_eav_projector;
  int dtlv_eav_projector_create(dtlv_eav_projector **out, MDB_cursor *cur,
                                MDB_val *key, MDB_val *values,
                                const int32_t *aids, int count);
  /** Return DTLV_TRUE for complete, DTLV_FALSE for incomplete, MDB_NOTFOUND at EOF. */
  int dtlv_eav_projector_next(dtlv_eav_projector *iter);
  /** Visit at most capacity entities below end (negative for unbounded).
   * Bit j in doubles requests an inline double, otherwise a long or ref.
   * Up to 64 attributes. Supply 1 + (count + 1) * capacity aligned words.
   * out[0] is the complete row count, followed by native-order columns
   * (ID first, then attributes in projector order) with stride capacity.
   * DTLV_TRUE means continue, even for zero rows. MDB_NOTFOUND ends the
   * range. DTLV_FALSE leaves an unsupported complete row borrowed for
   * scalar decoding. Consume the output prefix on all three statuses.
   * Discard output on any other error. */
  int dtlv_eav_projector_batch(dtlv_eav_projector *iter, int64_t end,
                               uint64_t doubles, int capacity,
                               uint64_t *out, int words);
  /** Project one exact entity ID, encoded internally as a big-endian key.
   * Return DTLV_TRUE for a complete row, DTLV_FALSE for missing attributes,
   * MDB_NOTFOUND for a missing key, or an LMDB/errno error. Only read the
   * values on DTLV_TRUE. The next sequential advance follows a found key
   * (including incomplete rows) or starts at the first key after a miss. */
  int dtlv_eav_projector_seek(dtlv_eav_projector *iter, uint64_t eid);
  void dtlv_eav_projector_destroy(dtlv_eav_projector *iter);

  typedef struct dtlv_list_key_range_full_val_iter
      dtlv_list_key_range_full_val_iter;

  /**
   * Create a key-range iterator that walks all values for each key without
   * performing value range checks.
   *
   * @param iter The address where the iterator will be stored.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param kstart if to include (DTLV_TRUE) or not the start_key.
   * @param kend if to include (DTLV_TRUE) or not the end_key.
   * @param start_key Optional start key.
   * @param end_key Optional end key.
   * @return MDB_SUCCESS or an error code.
   */
  int dtlv_list_key_range_full_val_iter_create(
      dtlv_list_key_range_full_val_iter **iter, MDB_cursor *cur,
      MDB_val *key, MDB_val *val, int kstart, int kend,
      MDB_val *start_key, MDB_val *end_key);

  /**
   * Advance the full-value key range iterator.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE when positioned at a new entry, DTLV_FALSE when exhausted.
   */
  int dtlv_list_key_range_full_val_iter_has_next(
      dtlv_list_key_range_full_val_iter *iter);

  /**
   * Destroy the full-value key range iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_list_key_range_full_val_iter_destroy(
      dtlv_list_key_range_full_val_iter *iter);

  /**
   * Opaque structure for a rank based list sample iterator.
   */
  typedef struct dtlv_list_rank_sample_iter dtlv_list_rank_sample_iter;

  /**
   * Create a rank based list sample iterator. This iterator assumes forward
   * iteration with inclusive start/end boundaries and leverages cursor ranks.
   *
   * @param iter The address where the iterator will be stored.
   * @param indices The array of strictly increasing sample indices relative to
   *                the range start.
   * @param samples The number of sample indices.
   * @param cur The cursor.
   * @param key Holder for the key.
   * @param val Holder for the value.
   * @param start_key Optional inclusive start key.
   * @param end_key Optional inclusive end key.
   * @return A non-zero error value on failure and 0 on success.
   */
  int dtlv_list_rank_sample_iter_create(dtlv_list_rank_sample_iter **iter,
                                        size_t *indices, int samples,
                                        MDB_cursor *cur, MDB_val *key,
                                        MDB_val *val, MDB_val *start_key,
                                        MDB_val *end_key);

  /**
   * Advance the rank based sample iterator.
   *
   * @param iter The iterator handle.
   * @return DTLV_TRUE when a sample has been materialized into key/val.
   */
  int dtlv_list_rank_sample_iter_has_next(dtlv_list_rank_sample_iter *iter);

  /**
   * Destroy the rank based sample iterator.
   *
   * @param iter The iterator handle.
   */
  void dtlv_list_rank_sample_iter_destroy(dtlv_list_rank_sample_iter *iter);

#ifdef __cplusplus
}
#endif

#endif
