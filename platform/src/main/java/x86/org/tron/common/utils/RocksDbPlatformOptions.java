package org.tron.common.utils;

import org.rocksdb.Options;

/** RocksDB options that must differ between the ARM64 and x86_64 versions of RocksDB. */
public class RocksDbPlatformOptions {

  private RocksDbPlatformOptions() {
  }

  /** Call this last, so that shared settings cannot override it. */
  public static void apply(Options options) {
    // Nothing to override for 5.15.10.
  }
}
