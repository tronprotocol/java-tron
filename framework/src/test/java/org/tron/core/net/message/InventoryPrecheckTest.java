package org.tron.core.net.message;

import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Parser;
import com.google.protobuf.WireFormat;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Assert;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;
import org.tron.core.net.message.adv.FetchInvDataMessage;
import org.tron.core.net.message.adv.InventoryMessage;
import org.tron.core.net.message.sync.BlockInventoryMessage;
import org.tron.core.net.message.sync.ChainInventoryMessage;
import org.tron.core.net.message.sync.SyncBlockChainMessage;
import org.tron.p2p.utils.ProtoUtil;
import org.tron.protos.Protocol.BlockInventory;
import org.tron.protos.Protocol.ChainInventory;
import org.tron.protos.Protocol.Inventory;
import org.tron.protos.Protocol.Inventory.InventoryType;

/**
 * The id-count prechecks of INVENTORY, FETCH_INV_DATA, BLOCK_CHAIN_INVENTORY and
 * SYNC_BLOCK_CHAIN: within the limit a message decodes exactly as the parser decodes it, and a
 * message with more ids is rejected with BAD_MESSAGE before it is parsed.
 */
public class InventoryPrecheckTest {

  private static final int VARINT = WireFormat.WIRETYPE_VARINT;
  private static final int FIXED64 = WireFormat.WIRETYPE_FIXED64;
  private static final int LENGTH_DELIMITED = WireFormat.WIRETYPE_LENGTH_DELIMITED;
  private static final int START_GROUP = WireFormat.WIRETYPE_START_GROUP;
  private static final int END_GROUP = WireFormat.WIRETYPE_END_GROUP;
  private static final int FIXED32 = WireFormat.WIRETYPE_FIXED32;
  private static final int[] WIRE_TYPES = {VARINT, FIXED64, LENGTH_DELIMITED, START_GROUP, FIXED32};
  private static final int[] NON_GROUP_WIRE_TYPES = {VARINT, FIXED64, LENGTH_DELIMITED, FIXED32};

  // Field numbers from this one up are not defined by any of the tested messages.
  private static final int FIRST_UNKNOWN_FIELD = 1 + highestFieldNumber(
      Inventory.getDescriptor(), ChainInventory.getDescriptor(), BlockInventory.getDescriptor());
  private static final int UNKNOWN_FIELD_SPAN = 32;
  private static final int MAX_GROUP_DEPTH = 3;
  private static final int MAX_GROUP_FIELDS = 3;
  private static final int PADDING_SIZE = 8192;
  private static final int WRONG_WIRE_TYPE_ENTRIES = 100;
  private static final int PAYLOADS_PER_KIND = 5000;

  private enum Kind {
    INVENTORY(MessageTypes.INVENTORY, InventoryMessage.MAX_IDS_COUNT,
        Inventory.IDS_FIELD_NUMBER, Inventory.TYPE_FIELD_NUMBER),
    FETCH_INV_DATA(MessageTypes.FETCH_INV_DATA, InventoryMessage.MAX_IDS_COUNT,
        Inventory.IDS_FIELD_NUMBER, Inventory.TYPE_FIELD_NUMBER),
    CHAIN_INVENTORY(MessageTypes.BLOCK_CHAIN_INVENTORY, ChainInventoryMessage.MAX_IDS_COUNT,
        ChainInventory.IDS_FIELD_NUMBER, ChainInventory.REMAIN_NUM_FIELD_NUMBER),
    SYNC_BLOCK_CHAIN(MessageTypes.SYNC_BLOCK_CHAIN, BlockInventoryMessage.MAX_IDS_COUNT,
        BlockInventory.IDS_FIELD_NUMBER, BlockInventory.TYPE_FIELD_NUMBER);

    final MessageTypes type;
    final int maxIds;
    final int idsField;
    // The varint field next to the ids: the inventory type or remain_num.
    final int otherField;

    Kind(MessageTypes type, int maxIds, int idsField, int otherField) {
      this.type = type;
      this.maxIds = maxIds;
      this.idsField = idsField;
      this.otherField = otherField;
    }

    boolean isInventory() {
      return this == INVENTORY || this == FETCH_INV_DATA;
    }

    int idsTag() {
      return tag(idsField, LENGTH_DELIMITED);
    }

    TronMessage create(byte[] data) throws Exception {
      switch (this) {
        case INVENTORY:
          return new InventoryMessage(data);
        case FETCH_INV_DATA:
          return new FetchInvDataMessage(data);
        case CHAIN_INVENTORY:
          return new ChainInventoryMessage(data);
        default:
          return new SyncBlockChainMessage(data);
      }
    }

    Parser<? extends com.google.protobuf.Message> parser() {
      if (isInventory()) {
        return Inventory.parser();
      }
      return this == CHAIN_INVENTORY ? ChainInventory.parser() : BlockInventory.parser();
    }

    com.google.protobuf.Message decoded(TronMessage msg) {
      if (isInventory()) {
        return ((InventoryMessage) msg).getInventory();
      }
      String field = this == CHAIN_INVENTORY ? "chainInventory" : "blockInventory";
      return (com.google.protobuf.Message) ReflectionTestUtils.getField(msg, field);
    }

    int idsCount(com.google.protobuf.Message proto) {
      if (isInventory()) {
        return ((Inventory) proto).getIdsCount();
      }
      return this == CHAIN_INVENTORY ? ((ChainInventory) proto).getIdsCount()
          : ((BlockInventory) proto).getIdsCount();
    }
  }

  @Test
  public void largestHonestMessagesDecode() throws Exception {
    List<Sha256Hash> hashes = new ArrayList<>();
    for (int i = 0; i < InventoryMessage.MAX_IDS_COUNT; i++) {
      hashes.add(Sha256Hash.wrap(hash(i)));
    }
    InventoryMessage inv = new InventoryMessage(hashes, InventoryType.BLOCK);
    Assert.assertEquals(inv.getInventory(),
        new InventoryMessage(inv.getData()).getInventory());
    FetchInvDataMessage fetch = new FetchInvDataMessage(hashes, InventoryType.TRX);
    Assert.assertEquals(fetch.getInventory(),
        new FetchInvDataMessage(fetch.getData()).getInventory());

    ChainInventoryMessage chain = new ChainInventoryMessage(
        blockIds(ChainInventoryMessage.MAX_IDS_COUNT), Long.MAX_VALUE);
    Assert.assertEquals(ReflectionTestUtils.getField(chain, "chainInventory"),
        ReflectionTestUtils.getField(new ChainInventoryMessage(chain.getData()),
            "chainInventory"));

    SyncBlockChainMessage sync = new SyncBlockChainMessage(
        blockIds(BlockInventoryMessage.MAX_IDS_COUNT));
    Assert.assertEquals(ReflectionTestUtils.getField(sync, "blockInventory"),
        ReflectionTestUtils.getField(new SyncBlockChainMessage(sync.getData()),
            "blockInventory"));
  }

  @Test
  public void oneIdOverTheLimitIsRejectedBeforeParsing() throws Exception {
    for (Kind kind : Kind.values()) {
      // A field that declares a length but carries no content follows the ids, so parsing the
      // payload would throw InvalidProtocolBufferException; BAD_MESSAGE shows the count was
      // checked first.
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      for (int i = 0; i <= kind.maxIds; i++) {
        writeVarint(out, kind.idsTag());
        writeVarint(out, 0);
      }
      writeVarint(out, kind.idsTag());
      writeVarint(out, Sha256Hash.LENGTH);
      byte[] data = out.toByteArray();
      assertBadMessage(kind, () -> kind.create(data));

      byte[] frame = new byte[data.length + 1];
      frame[0] = kind.type.asByte();
      System.arraycopy(data, 0, frame, 1, data.length);
      assertBadMessage(kind, () -> TronMessageFactory.create(frame));
    }
  }

  @Test
  public void onlyTopLevelIdEntriesAreCounted() throws Exception {
    for (Kind kind : Kind.values()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      for (int i = 0; i < kind.maxIds; i++) {
        byte[] body = kind.isInventory() ? hash(i) : blockId(hash(i), i);
        writeVarint(out, kind.idsTag());
        writeVarint(out, body.length);
        out.write(body);
      }
      // The ids field number with a varint wire type is an unknown field to the parser.
      for (int i = 0; i < WRONG_WIRE_TYPE_ENTRIES; i++) {
        writeVarint(out, tag(kind.idsField, VARINT));
        writeVarint(out, 1);
      }
      // An unknown length-delimited field.
      writeVarint(out, tag(FIRST_UNKNOWN_FIELD, LENGTH_DELIMITED));
      writeVarint(out, PADDING_SIZE);
      out.write(new byte[PADDING_SIZE]);
      byte[] data = out.toByteArray();

      TronMessage msg = kind.create(data);
      Assert.assertEquals(kind.maxIds, kind.idsCount(kind.decoded(msg)));
      Assert.assertEquals(ProtoUtil.parseFrom(kind.parser(), data), kind.decoded(msg));
    }
  }

  @Test
  public void decodesExactlyLikeTheParserWithinTheLimit() throws Exception {
    for (Kind kind : Kind.values()) {
      Random random = new Random(20261204L + kind.ordinal());
      int accepted = 0;
      int rejectedByParser = 0;
      int rejectedByCount = 0;
      for (int i = 0; i < PAYLOADS_PER_KIND; i++) {
        byte[] data = randomPayload(random, kind);
        com.google.protobuf.Message expected;
        try {
          expected = ProtoUtil.parseFrom(kind.parser(), data);
        } catch (InvalidProtocolBufferException e) {
          expected = null;
        }

        TronMessage msg = null;
        Exception error = null;
        try {
          msg = kind.create(data);
        } catch (Exception e) {
          error = e;
        }

        if (expected == null) {
          // The parser rejects it: the message must not be created.
          Assert.assertNotNull(kind + " accepted a payload the parser rejects", error);
          rejectedByParser++;
        } else if (kind.idsCount(expected) <= kind.maxIds) {
          // Within the limit: same outcome and same content as the parser.
          Assert.assertNull(kind + " rejected a payload the parser accepts: " + error, error);
          Assert.assertEquals(expected, kind.decoded(msg));
          accepted++;
        } else {
          Assert.assertTrue(error instanceof P2pException);
          Assert.assertEquals(TypeEnum.BAD_MESSAGE, ((P2pException) error).getType());
          rejectedByCount++;
        }
      }
      // Guard against a generator that never reaches one of the paths.
      Assert.assertTrue(kind + " accepted " + accepted, accepted > PAYLOADS_PER_KIND / 10);
      Assert.assertTrue(kind + " parser rejected " + rejectedByParser,
          rejectedByParser > PAYLOADS_PER_KIND / 10);
      if (kind == Kind.SYNC_BLOCK_CHAIN) {
        Assert.assertTrue(kind + " count rejected " + rejectedByCount,
            rejectedByCount > PAYLOADS_PER_KIND / 100);
      }
    }
  }

  @Test
  public void nestedUnknownGroupsMatchTheParser() throws Exception {
    // Depths below, at and far beyond the parser's recursion limit.
    for (Kind kind : Kind.values()) {
      for (int depth : new int[] {50, 99, 100, 101, 150, 3000}) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarint(out, kind.idsTag());
        writeVarint(out, 0);
        for (int i = 0; i < depth; i++) {
          writeVarint(out, tag(FIRST_UNKNOWN_FIELD, START_GROUP));
        }
        for (int i = 0; i < depth; i++) {
          writeVarint(out, tag(FIRST_UNKNOWN_FIELD, END_GROUP));
        }
        byte[] data = out.toByteArray();

        boolean parserAccepts;
        try {
          ProtoUtil.parseFrom(kind.parser(), data);
          parserAccepts = true;
        } catch (InvalidProtocolBufferException e) {
          parserAccepts = false;
        }
        boolean messageAccepts;
        try {
          kind.create(data);
          messageAccepts = true;
        } catch (InvalidProtocolBufferException e) {
          messageAccepts = false;
        }
        Assert.assertEquals(kind + " depth " + depth, parserAccepts, messageAccepts);
      }
    }
  }

  private interface Call {
    Object run() throws Exception;
  }

  private static void assertBadMessage(Kind kind, Call call) throws Exception {
    try {
      call.run();
      Assert.fail(kind + " accepted a message over the id limit");
    } catch (P2pException e) {
      Assert.assertEquals(TypeEnum.BAD_MESSAGE, e.getType());
    }
  }

  private static int highestFieldNumber(Descriptor... descriptors) {
    int highest = 0;
    for (Descriptor descriptor : descriptors) {
      for (FieldDescriptor field : descriptor.getFields()) {
        highest = field.getNumber() > highest ? field.getNumber() : highest;
      }
    }
    return highest;
  }

  private static int tag(int field, int wireType) {
    return (field << 3) | wireType;
  }

  private static byte[] hash(int i) {
    byte[] h = new byte[Sha256Hash.LENGTH];
    h[0] = (byte) (i >>> 24);
    h[1] = (byte) (i >>> 16);
    h[2] = (byte) (i >>> 8);
    h[3] = (byte) i;
    h[Sha256Hash.LENGTH - 1] = 1;
    return h;
  }

  private static List<BlockId> blockIds(int count) {
    List<BlockId> ids = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      ids.add(new BlockId(Sha256Hash.wrap(hash(i)), Long.MAX_VALUE - i));
    }
    return ids;
  }

  /** Encodes a ChainInventory.BlockId; BlockInventory.BlockId has the same fields. */
  private static byte[] blockId(byte[] hash, long number) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    writeVarint(out, tag(ChainInventory.BlockId.HASH_FIELD_NUMBER, LENGTH_DELIMITED));
    writeVarint(out, hash.length);
    out.write(hash, 0, hash.length);
    writeVarint(out, tag(ChainInventory.BlockId.NUMBER_FIELD_NUMBER, VARINT));
    writeVarint(out, number);
    return out.toByteArray();
  }

  private static void writeVarint(ByteArrayOutputStream out, long value) {
    while ((value & ~0x7FL) != 0) {
      out.write((int) ((value & 0x7F) | 0x80));
      value >>>= 7;
    }
    out.write((int) value);
  }

  private static long randomVarint(Random random) {
    long[] values = {0, 1, 2, 127, 128, 16_384, Long.MAX_VALUE, -1, Integer.MIN_VALUE};
    return random.nextBoolean() ? values[random.nextInt(values.length)] : random.nextLong();
  }

  private static byte[] randomBytes(Random random, int length) {
    byte[] bytes = new byte[length];
    random.nextBytes(bytes);
    return bytes;
  }

  /** Writes a well-formed field; groups nest at most MAX_GROUP_DEPTH levels. */
  private static void writeField(ByteArrayOutputStream out, Random random, int field,
      int wireType, int depth) {
    if (wireType == START_GROUP && depth >= MAX_GROUP_DEPTH) {
      wireType = VARINT;
    }
    writeVarint(out, tag(field, wireType));
    switch (wireType) {
      case VARINT:
        writeVarint(out, randomVarint(random));
        break;
      case FIXED64:
        out.write(randomBytes(random, Long.BYTES), 0, Long.BYTES);
        break;
      case LENGTH_DELIMITED:
        byte[] content = randomBytes(random, random.nextInt(Sha256Hash.LENGTH));
        writeVarint(out, content.length);
        out.write(content, 0, content.length);
        break;
      case START_GROUP:
        for (int i = random.nextInt(MAX_GROUP_FIELDS + 1); i > 0; i--) {
          writeUnknown(out, random, depth + 1);
        }
        // Usually the matching END_GROUP, sometimes one for another field.
        int endField = random.nextInt(10) == 0 ? field + 1 : field;
        writeVarint(out, tag(endField, END_GROUP));
        break;
      default:
        out.write(randomBytes(random, Integer.BYTES), 0, Integer.BYTES);
        break;
    }
  }

  /** Writes a field that none of the tested messages defines, with a random wire type. */
  private static void writeUnknown(ByteArrayOutputStream out, Random random, int depth) {
    int field = FIRST_UNKNOWN_FIELD + random.nextInt(UNKNOWN_FIELD_SPAN);
    writeField(out, random, field, WIRE_TYPES[random.nextInt(WIRE_TYPES.length)], depth);
  }

  /**
   * A payload that interleaves id entries with the other varint field, unknown fields, the known
   * fields under wire types the parser does not expect for them, and a few raw bytes; some
   * payloads are then truncated, get a byte flipped or end with a stray END_GROUP.
   */
  private static byte[] randomPayload(Random random, Kind kind) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    int ids = random.nextInt(kind == Kind.SYNC_BLOCK_CHAIN ? kind.maxIds + 4 : 200);
    int others = random.nextInt(24);
    // Some block id payloads carry one entry whose body is not a valid BlockId.
    int junkIndex = !kind.isInventory() && ids > 0 && random.nextInt(4) == 0
        ? random.nextInt(ids) : -1;
    int idIndex = 0;
    while (ids + others > 0) {
      if (random.nextInt(ids + others) < ids) {
        byte[] body;
        if (kind.isInventory()) {
          body = randomBytes(random, random.nextInt(Sha256Hash.LENGTH + 8));
        } else if (idIndex == junkIndex) {
          body = randomBytes(random, random.nextInt(Sha256Hash.LENGTH));
        } else {
          body = blockId(randomBytes(random, Sha256Hash.LENGTH), randomVarint(random));
        }
        writeVarint(out, kind.idsTag());
        writeVarint(out, body.length);
        out.write(body, 0, body.length);
        idIndex++;
        ids--;
        continue;
      }
      others--;
      int choice = random.nextInt(20);
      if (choice < 6) {
        writeVarint(out, tag(kind.otherField, VARINT));
        writeVarint(out, randomVarint(random));
      } else if (choice < 15) {
        writeUnknown(out, random, 0);
      } else if (choice < 19) {
        boolean onIds = random.nextBoolean();
        int field = onIds ? kind.idsField : kind.otherField;
        int expected = onIds ? LENGTH_DELIMITED : VARINT;
        int wireType = NON_GROUP_WIRE_TYPES[random.nextInt(NON_GROUP_WIRE_TYPES.length)];
        writeField(out, random, field, wireType == expected ? FIXED64 : wireType, 0);
      } else {
        out.write(randomBytes(random, 1), 0, 1);
      }
    }
    byte[] data = out.toByteArray();
    if (data.length > 0 && random.nextInt(6) == 0) {
      data = Arrays.copyOf(data, random.nextInt(data.length));
    }
    if (data.length > 0 && random.nextInt(8) == 0) {
      data[random.nextInt(data.length)] ^= (byte) (1 + random.nextInt(255));
    }
    if (random.nextInt(25) == 0) {
      ByteArrayOutputStream stray = new ByteArrayOutputStream();
      stray.write(data, 0, data.length);
      writeVarint(stray, tag(FIRST_UNKNOWN_FIELD, END_GROUP));
      data = stray.toByteArray();
    }
    return data;
  }
}
