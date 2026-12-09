package org.tron.plugins;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Locale;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.tron.core.config.args.WitnessInitializer;
import org.tron.core.exception.TronError;
import picocli.CommandLine;

public class PqKeyNewTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Rule
  public TemporaryFolder tempFolder = new TemporaryFolder();

  @Test
  public void testNewMlDsa44Key() throws Exception {
    File dir = tempFolder.newFolder("pq-ml");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    assertEquals("Should create exactly one key file", 1, files.length);

    JsonNode key = MAPPER.readTree(files[0]);
    assertEquals("ML_DSA_44", key.get("scheme").asText());
    assertEquals("seed should be 64 hex chars", 64, key.get("seed").asText().length());
    assertEquals("privateKey should be 5120 hex chars",
        5120, key.get("privateKey").asText().length());
    assertEquals("publicKey should be 2624 hex chars",
        2624, key.get("publicKey").asText().length());
    assertTrue("address should start with T", key.get("address").asText().startsWith("T"));
  }

  @Test
  public void testNewSlhDsaWitnessKey() throws Exception {
    File dir = tempFolder.newFolder("slh-dsa");
    assertEquals(0, new CommandLine(new Toolkit()).execute("pq-key", "new",
        "--scheme", "slh_dsa_sha2_128f", "--output-dir", dir.getAbsolutePath()));
    File[] files = dir.listFiles();
    assertNotNull(files);
    assertEquals(1, files.length);
    JsonNode key = MAPPER.readTree(files[0]);
    assertEquals("SLH_DSA_SHA2_128F", key.get("scheme").asText());
    assertEquals(96, key.get("seed").asText().length());
    assertEquals(128, key.get("privateKey").asText().length());
    assertEquals(64, key.get("publicKey").asText().length());
    assertEquals(key.get("publicKey").asText(), WitnessInitializer.buildPqWitnesses(
        Collections.singletonList(files[0].getAbsolutePath()), null)
        .getPqKeypairs().get(0).getPublicKey());
  }

  @Test
  public void smallSlhDsaKeyIsForTransactionsOnly() throws Exception {
    File dir = tempFolder.newFolder("slh-small");
    assertEquals(0, new CommandLine(new Toolkit()).execute("pq-key", "new",
        "--scheme", "SLH_DSA_SHA2_128S", "--output-dir", dir.getAbsolutePath()));
    File[] files = dir.listFiles();
    assertNotNull(files);
    assertEquals(1, files.length);
    assertEquals("SLH_DSA_SHA2_128S", MAPPER.readTree(files[0]).get("scheme").asText());
    assertThrows(TronError.class, () -> WitnessInitializer.buildPqWitnesses(
        Collections.singletonList(files[0].getAbsolutePath()), null));
  }

  @Test
  public void testNewFnDsa512Key() throws Exception {
    File dir = tempFolder.newFolder("pq-fn");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "FN_DSA_512",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    assertEquals(1, files.length);

    JsonNode key = MAPPER.readTree(files[0]);
    assertEquals("FN_DSA_512", key.get("scheme").asText());
    assertEquals("seed should be 96 hex chars", 96, key.get("seed").asText().length());
    assertEquals("privateKey should be 2560 hex chars",
        2560, key.get("privateKey").asText().length());
    assertEquals("publicKey should be 1792 hex chars",
        1792, key.get("publicKey").asText().length());
    assertTrue("address should start with T", key.get("address").asText().startsWith("T"));
  }

  @Test
  public void testJsonOutput() throws Exception {
    File dir = tempFolder.newFolder("pq-json");

    StringWriter out = new StringWriter();
    CommandLine cmd = new CommandLine(new Toolkit());
    cmd.setOut(new PrintWriter(out));

    int exitCode = cmd.execute("pq-key", "new",
        "--scheme", "ML_DSA_44",
        "--output-dir", dir.getAbsolutePath(),
        "--json");

    assertEquals(0, exitCode);
    JsonNode summary = MAPPER.readTree(out.toString().trim());
    assertTrue("address should start with T", summary.get("address").asText().startsWith("T"));
    assertEquals("ML_DSA_44", summary.get("scheme").asText());
    assertTrue("file path should be present", summary.has("file"));
  }

  @Test
  public void testInvalidScheme() throws Exception {
    StringWriter err = new StringWriter();
    CommandLine cmd = new CommandLine(new Toolkit());
    cmd.setErr(new PrintWriter(err));

    int exitCode = cmd.execute("pq-key", "new", "--scheme", "UNKNOWN");

    assertEquals(1, exitCode);
    assertTrue(err.toString().contains("Unknown scheme"));
  }

  @Test
  public void testOutputDirCreated() throws Exception {
    File dir = new File(tempFolder.getRoot(), "nested/pq/keys");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    assertTrue("Nested output dir should be created", dir.exists());
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    assertEquals(1, files.length);
  }

  @Test
  public void testFilePermissions() throws Exception {
    String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
    org.junit.Assume.assumeTrue("POSIX permissions test, skip on Windows",
        !os.contains("win"));

    File dir = tempFolder.newFolder("pq-perms");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    assertEquals(1, files.length);

    java.util.Set<java.nio.file.attribute.PosixFilePermission> perms =
        Files.getPosixFilePermissions(files[0].toPath());
    assertEquals("Key file should have owner-only permissions (rw-------)",
        java.util.EnumSet.of(
            java.nio.file.attribute.PosixFilePermission.OWNER_READ,
            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
        perms);
  }

  @Test
  public void testFileNameContainsScheme() throws Exception {
    File dir = tempFolder.newFolder("pq-name");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "FN_DSA_512",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    assertEquals(1, files.length);
    assertTrue("File name should contain scheme",
        files[0].getName().contains("FN_DSA_512"));
  }

  @Test
  public void testCustomSeedIsDeterministic() throws Exception {
    // ML_DSA_44 key derivation is bit-stable, so the same seed must yield the same key.
    String seedHex = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

    File dir1 = tempFolder.newFolder("pq-seed-1");
    int exit1 = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--seed", seedHex,
            "--output-dir", dir1.getAbsolutePath());
    assertEquals(0, exit1);

    File dir2 = tempFolder.newFolder("pq-seed-2");
    int exit2 = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--seed", seedHex,
            "--output-dir", dir2.getAbsolutePath());
    assertEquals(0, exit2);

    JsonNode key1 = MAPPER.readTree(dir1.listFiles((d, name) -> name.endsWith(".json"))[0]);
    JsonNode key2 = MAPPER.readTree(dir2.listFiles((d, name) -> name.endsWith(".json"))[0]);

    assertEquals("seed should match the supplied value", seedHex, key1.get("seed").asText());
    assertEquals("same seed must derive the same privateKey",
        key1.get("privateKey").asText(), key2.get("privateKey").asText());
    assertEquals("same seed must derive the same address",
        key1.get("address").asText(), key2.get("address").asText());
  }

  @Test
  public void testCustomSeedWith0xPrefix() throws Exception {
    File dir = tempFolder.newFolder("pq-seed-0x");
    String seedHex = "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff";

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--seed", "0x" + seedHex,
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    JsonNode key = MAPPER.readTree(dir.listFiles((d, name) -> name.endsWith(".json"))[0]);
    assertEquals("0x prefix should be stripped before decoding",
        seedHex, key.get("seed").asText());
  }

  @Test
  public void testSeedWrongLength() throws Exception {
    StringWriter err = new StringWriter();
    CommandLine cmd = new CommandLine(new Toolkit());
    cmd.setErr(new PrintWriter(err));

    // 32-byte seed supplied for FN_DSA_512 which requires 48 bytes.
    int exitCode = cmd.execute("pq-key", "new",
        "--scheme", "FN_DSA_512",
        "--seed", "00112233445566778899aabbccddeeff00112233445566778899aabbccddeeff",
        "--output-dir", tempFolder.newFolder("pq-seed-bad-len").getAbsolutePath());

    assertEquals(1, exitCode);
    assertTrue(err.toString().contains("Invalid seed length"));
  }

  @Test
  public void testSeedInvalidHex() throws Exception {
    StringWriter err = new StringWriter();
    CommandLine cmd = new CommandLine(new Toolkit());
    cmd.setErr(new PrintWriter(err));

    int exitCode = cmd.execute("pq-key", "new",
        "--scheme", "ML_DSA_44",
        "--seed", "zzzznothex",
        "--output-dir", tempFolder.newFolder("pq-seed-bad-hex").getAbsolutePath());

    assertEquals(1, exitCode);
    assertTrue(err.toString().contains("Invalid seed"));
  }

  @Test
  public void testKeyFileIsValidJson() throws Exception {
    File dir = tempFolder.newFolder("pq-valid");

    int exitCode = new CommandLine(new Toolkit())
        .execute("pq-key", "new",
            "--scheme", "ML_DSA_44",
            "--output-dir", dir.getAbsolutePath());

    assertEquals(0, exitCode);
    File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
    assertNotNull(files);
    String content = new String(Files.readAllBytes(files[0].toPath()), StandardCharsets.UTF_8);
    JsonNode node = MAPPER.readTree(content);
    assertNotNull("File content must be valid JSON", node);
  }
}
