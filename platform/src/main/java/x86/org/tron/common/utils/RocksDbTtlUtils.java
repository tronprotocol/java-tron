package org.tron.common.utils;

import org.rocksdb.Options;

public class RocksDbTtlUtils {

  private RocksDbTtlUtils() {
  }

  /**
   * Does nothing: TTL compaction is already off by default in RocksDB 5.15.10, whose Java API has
   * no setter for it.
   */
  public static void disableTtlCompaction(Options options) {
  }
}
