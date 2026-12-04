package org.tron.common.utils;

import static java.nio.file.Files.createTempFile;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;
import org.bouncycastle.crypto.params.KeyParameter;
import org.junit.Assert;
import org.junit.Test;
import org.tron.core.capsule.BlockCapsule.BlockId;

public class Sha256HashTest {

  // ECKey vectors captured from 4d6c24085ab151d8c7ef821ff0e7ad2b7f168733,
  // using the old hashTwice(true, ...) overloads. Expected values must stay literal.
  private static final byte[] HASH_INPUT =
      ByteArray.fromHexString("ff00112233445566778899aabbccddeeffee");

  // SipHash-1-3 vectors for key 00..0f and inputs 00..(length - 1).
  private static final long[] SIP_HASH_13_VECTORS = {
      0xabac0158050fc4dcL, 0xc9f49bf37d57ca93L, 0x82cb9b024dc7d44dL,
      0x8bf80ab8e7ddf7fbL, 0xcf75576088d38328L, 0xdef9d52f49533b67L,
      0xc50d2b50c59f22a7L, 0xd3927d989bb11140L, 0x369095118d299a8eL,
      0x25a48eb36c063de4L, 0x79de85ee92ff097fL, 0x70c118c1f94dc352L,
      0x78a384b157b4d9a2L, 0x306f760c1229ffa7L, 0x605aa111c0f95d34L,
      0xd320d86d2a519956L, 0xcc4fdd1a7d908b66L, 0x9cf2689063dbd80cL,
      0x8ffc389cb473e63eL, 0xf21f9de58d297d1cL, 0xc0dc2f46a6cce040L,
      0xb992abfe2b45f844L, 0x7ffe7b9ba320872eL, 0x525a0e7fdae6c123L,
      0xf464aeb267349c8cL, 0x45cd5928705b0979L, 0x3a3e35e3ca9913a5L,
      0xa91dc74e4ade3b35L, 0xfb0bed02ef6cd00dL, 0x88d93cb44ab1e1f4L,
      0x540f11d643c5e663L, 0x2370dd1f8c21d1bcL, 0x81157b6c16a7b60dL,
      0x4d54b9e57a8ff9bfL, 0x759f12781f2a753eL, 0xcea1a3bebf186b91L,
      0x2cf508d3ada26206L, 0xb6101c2da3c33057L, 0xb3f47496ae3a36a1L,
      0x626b57547b108392L, 0xc1d2363299e41531L, 0x667cc1923f1ad944L,
      0x65704ffec8138825L, 0x24f280d1c28949a6L, 0xc2ca1cedfaf8876bL,
      0xc2164bfc9f042196L, 0xa16e9c9368b1d623L, 0x49fb169c8b5114fdL,
      0x9f3143f8df074c46L, 0xc6fdaf2412cc86b3L, 0x7eaf49d10a52098fL,
      0x1cf313559d292f9aL, 0xc44a30dda2f41f12L, 0x36fae98943a71ed0L,
      0x318fb34c73f0bce6L, 0xa27abf3670a7e980L, 0xb4bcc0db243c6d75L,
      0x23f8d852fdb71513L, 0x8f035f4da67d8a08L, 0xd89cd0e5b7e8f148L,
      0xf6f4e6bcf7a644eeL, 0xaec59ad80f1837f2L, 0xc3b2f6154b6694e0L,
      0x9d199062b7bbb3a8L
  };

  @Test
  public void testSipHash13Vectors() throws Exception {
    byte[] key = new byte[16];
    for (int i = 0; i < key.length; i++) {
      key[i] = (byte) i;
    }
    KeyParameter parameter = new KeyParameter(key);
    Method sipHash = Sha256Hash.class.getDeclaredMethod("sipHash13",
        KeyParameter.class, byte[].class);
    sipHash.setAccessible(true);
    for (int length = 0; length < SIP_HASH_13_VECTORS.length; length++) {
      byte[] data = new byte[length];
      for (int i = 0; i < length; i++) {
        data[i] = (byte) i;
      }
      assertEquals(SIP_HASH_13_VECTORS[length],
          (long) sipHash.invoke(null, parameter, data));
    }
  }

  @Test
  public void testHashCodeStableAcrossThreads() {
    Sha256Hash hash = Sha256Hash.of(HASH_INPUT);
    int expected = hash.hashCode();
    assertTrue(IntStream.range(0, 10_000).parallel()
        .allMatch(i -> hash.hashCode() == expected));
  }

  @Test
  public void testEqualHashesAndBlockIdsShareHashCode() {
    Sha256Hash hash = Sha256Hash.of(HASH_INPUT);
    Sha256Hash copy = Sha256Hash.wrap(hash.getBytes().clone());
    BlockId blockId = new BlockId(copy);

    assertEquals(hash, copy);
    assertEquals(hash, blockId);
    assertEquals(blockId, hash);
    assertEquals(hash.hashCode(), copy.hashCode());
    assertEquals(hash.hashCode(), blockId.hashCode());
    assertEquals(hash.hashCode(), hash.hashCode());

    Map<Sha256Hash, String> map = new HashMap<>();
    map.put(blockId, "block");
    assertEquals("block", map.get(hash));
    map.put(copy, "copy");
    assertEquals(1, map.size());
    assertEquals("copy", map.get(blockId));
  }

  @Test
  public void testHashCodeUsesBytesBeforeLastFour() {
    int count = 10_000;
    Set<Integer> hashCodes = new HashSet<>();
    for (int i = 0; i < count; i++) {
      byte[] bytes = new byte[Sha256Hash.LENGTH];
      bytes[0] = (byte) (i >>> 24);
      bytes[1] = (byte) (i >>> 16);
      bytes[2] = (byte) (i >>> 8);
      bytes[3] = (byte) i;
      hashCodes.add(Sha256Hash.wrap(bytes).hashCode());
    }
    // Allow natural collisions in the 32-bit result.
    assertTrue("distinct hash codes: " + hashCodes.size(), hashCodes.size() >= count - 10);
  }

  @Test
  public void testHashKeysRemainSerializable() throws Exception {
    assertEquals(699713841498311882L,
        ObjectStreamClass.lookup(Sha256Hash.class).getSerialVersionUID());
    assertEquals(-8103005124700041973L,
        ObjectStreamClass.lookup(BlockId.class).getSerialVersionUID());
    Sha256Hash hash = Sha256Hash.of(HASH_INPUT);
    Map<Sha256Hash, String> map = new HashMap<>();
    map.put(new BlockId(hash), "block");
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
      output.writeObject(map);
    }
    try (ObjectInputStream input = new ObjectInputStream(
        new ByteArrayInputStream(bytes.toByteArray()))) {
      Map<?, ?> restored = (Map<?, ?>) input.readObject();
      assertEquals("block", restored.get(Sha256Hash.wrap(hash.getBytes().clone())));
      assertEquals("block", restored.get(new BlockId(hash)));
    }
  }

  @Test
  public void testHash() throws IOException {
    //Example from https://github.com/tronprotocol/tips/blob/master/TWP-001.md
    byte[] input = ByteArray.fromHexString("A0E11973395042BA3C0B52B4CDF4E15EA77818F275");
    byte[] hash0 = Sha256Hash.hash(input);
    byte[] hash1 = Sha256Hash.hash(hash0);
    assertEquals(Arrays.toString(hash0), Arrays.toString(ByteArray
        .fromHexString("CD5D4A7E8BE869C00E17F8F7712F41DBE2DDBD4D8EC36A7280CD578863717084")));
    assertEquals(Arrays.toString(hash1), Arrays.toString(ByteArray
        .fromHexString("10AE21E887E8FE30C591A22A5F8BB20EB32B2A739486DC5F3810E00BBDB58C5C")));

    Sha256Hash sha256Hash = new Sha256Hash(1, new byte[32]);
    assertNotNull(sha256Hash.toBigInteger());

    Sha256Hash.create(("byte1-1").getBytes(StandardCharsets.UTF_8));
    File testfile = createTempFile("testfile", ".txt").toFile();
    Sha256Hash.of(testfile);
    assertTrue(testfile.delete());
  }

  @Test
  public void testHashTwiceEmpty() {
    byte[] expected = ByteArray.fromHexString(
        "5df6e0e2761359d30a8275058e299fcc0381534545f55cf43e41983f5d4c9456");
    assertArrayEquals(expected, Sha256Hash.hashTwice(new byte[0]));
    assertArrayEquals(expected, Sha256Hash.hashTwice(new byte[0], 0, 0));
    assertArrayEquals(expected,
        Sha256Hash.hashTwice(new byte[0], 0, 0, new byte[0], 0, 0));
    assertArrayEquals(expected, Sha256Hash.createDouble(new byte[0]).getBytes());
    assertArrayEquals(expected, Sha256Hash.twiceOf(new byte[0]).getBytes());
    assertArrayEquals(ByteArray.fromHexString(
        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
        Sha256Hash.hash(new byte[0], 0, 0));
  }

  @Test
  public void testHashTwiceVector() {
    assertArrayEquals(ByteArray.fromHexString(
        "67c6edabfc5925c15fa2ab4dbc835c92f2f47a6aeb715d56fc1b19e096d18c67"),
        Sha256Hash.hashTwice(HASH_INPUT));
  }

  @Test
  public void testHashTwiceSliceVector() {
    // Hash only 112233445566778899, excluding bytes on both sides of the range.
    assertArrayEquals(ByteArray.fromHexString(
        "7a489568b05b35bcb012cf017a812486bc03dc63af12d7b37c89b212402d1370"),
        Sha256Hash.hashTwice(HASH_INPUT, 2, 9));
  }

  @Test
  public void testHashTwiceTwoSlicesVector() {
    byte[] second = ByteArray.fromHexString("dd102030405060708090aabbcc");
    // Hash 112233445566778899 || 3040506070, preserving range and input order.
    assertArrayEquals(ByteArray.fromHexString(
        "1fa4c3ffcb0fe12aaf5d87443b445637e2796cc35171e749fafc6d9c726a6c87"),
        Sha256Hash.hashTwice(HASH_INPUT, 2, 9, second, 3, 5));
  }

  @Test
  public void testMultiThreadingHash() {
    byte[] input = ByteArray.fromHexString("A0E11973395042BA3C0B52B4CDF4E15EA77818F275");
    byte[] hash = ByteArray
        .fromHexString("CD5D4A7E8BE869C00E17F8F7712F41DBE2DDBD4D8EC36A7280CD578863717084");
    AtomicLong countFailed = new AtomicLong(0);
    AtomicLong countAll = new AtomicLong(0);
    IntStream.range(0, 7).parallel().forEach(index -> {
      Thread thread =
          new Thread(() -> {
            for (int i = 0; i < 10000; i++) {
              byte[] hash0 = Sha256Hash.hash(input);
              countAll.incrementAndGet();
              if (!Arrays.equals(hash, hash0)) {
                countFailed.incrementAndGet();
                Assert.fail();
              }
            }
          });
      thread.start();
      try {
        thread.join();
      } catch (InterruptedException e) {
        e.printStackTrace();
      }
    });
    assertEquals(70000, countAll.get());
    assertEquals(0, countFailed.get());
  }
}
