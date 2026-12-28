package org.tron.plugins.utils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.rocksdb.Options;
import org.rocksdb.RocksDB;

public class DBUtilsTest {

  @Rule
  public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void testDefaultRocksDbOptionsDisableTtlCompaction() throws Exception {
    assertTtlCompactionDisabled(false);
  }

  @Test
  public void testBulkLoadRocksDbOptionsDisableTtlCompaction() throws Exception {
    assertTtlCompactionDisabled(true);
  }

  private void assertTtlCompactionDisabled(boolean forBulkLoad) throws Exception {
    Path database = temporaryFolder.newFolder("rocksdb").toPath();
    try (Options options = DBUtils.newDefaultRocksDbOptions(forBulkLoad, "test");
        RocksDB ignored = RocksDB.open(options, database.toString())) {
      // Opening the DB persists its native settings in an OPTIONS file.
    }

    Path optionsFile;
    try (Stream<Path> files = Files.list(database)) {
      optionsFile = files
          .filter(path -> path.getFileName().toString().startsWith("OPTIONS-"))
          .max(Comparator.comparing(path -> path.getFileName().toString()))
          .orElseThrow(() -> new AssertionError("RocksDB OPTIONS file not found"));
    }
    List<String> lines = Files.readAllLines(optionsFile, StandardCharsets.UTF_8);
    // Compare the whole line: compaction_options_fifo can contain "ttl=0" as well.
    Assert.assertTrue(lines.stream().anyMatch(line -> "ttl=0".equals(line.trim())));
  }
}
