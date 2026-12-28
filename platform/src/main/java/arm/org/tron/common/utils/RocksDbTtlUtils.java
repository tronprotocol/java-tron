package org.tron.common.utils;

import org.rocksdb.Options;

public class RocksDbTtlUtils {

  private RocksDbTtlUtils() {
  }

  /**
   * Disables TTL compaction. RocksDB 9.7.4 enables it by default with a TTL of 30 days, so opening
   * a database with older files can rewrite a large part of it.
   */
  public static void disableTtlCompaction(Options options) {
    options.setTtl(0);
  }
}
