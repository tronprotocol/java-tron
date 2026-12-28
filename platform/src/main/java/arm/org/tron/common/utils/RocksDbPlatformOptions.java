package org.tron.common.utils;

import org.rocksdb.Options;

/** RocksDB options that must differ between the ARM64 and x86_64 versions of RocksDB. */
public class RocksDbPlatformOptions {

  private RocksDbPlatformOptions() {
  }

  /** Call this last, so that shared settings cannot override it. */
  public static void apply(Options options) {
    // 9.7.4 defaults to 30 days, so opening a database with older files can rewrite a large part.
    options.setTtl(0);
  }
}
