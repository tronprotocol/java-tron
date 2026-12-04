package org.tron.core.net.message.sync;

import com.google.protobuf.WireFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.Parameter.NetConstants;
import org.tron.core.net.message.MessageTypes;
import org.tron.core.net.message.TronMessage;
import org.tron.p2p.utils.ProtoUtil;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.BlockInventory;

public class BlockInventoryMessage extends TronMessage {

  // Peers send this message as SYNC_BLOCK_CHAIN, whose handler accepts at most
  // MAX_SYNC_CHAIN_IDS block ids. A chain summary halves the remaining range at each step, so
  // its size grows with the logarithm of the chain length.
  public static final int MAX_IDS_COUNT = NetConstants.MAX_SYNC_CHAIN_IDS;
  private static final int IDS_TAG = (BlockInventory.IDS_FIELD_NUMBER << 3)
      | WireFormat.WIRETYPE_LENGTH_DELIMITED;

  protected BlockInventory blockInventory;

  public BlockInventoryMessage(byte[] data) throws Exception {
    super(data);
    checkRepeatedCount(data, IDS_TAG, MAX_IDS_COUNT, "block inventory ids count over limit");
    this.type = MessageTypes.BLOCK_INVENTORY.asByte();
    this.blockInventory = ProtoUtil.parseFrom(Protocol.BlockInventory.parser(), data);
  }

  public BlockInventoryMessage(List<BlockId> blockIds, BlockInventory.Type type) {
    BlockInventory.Builder invBuilder = BlockInventory.newBuilder();
    blockIds.forEach(blockId -> {
      BlockInventory.BlockId.Builder b = BlockInventory.BlockId.newBuilder();
      b.setHash(blockId.getByteString());
      b.setNumber(blockId.getNum());
      invBuilder.addIds(b);
    });

    invBuilder.setType(type);
    blockInventory = invBuilder.build();
    this.type = MessageTypes.BLOCK_INVENTORY.asByte();
    this.data = blockInventory.toByteArray();
  }

  @Override
  public Class<?> getAnswerMessage() {
    return null;
  }

  private BlockInventory getBlockInventory() {
    return blockInventory;
  }

  public List<BlockId> getBlockIds() {
    return getBlockInventory().getIdsList().stream()
        .map(blockId -> new BlockId(blockId.getHash(), blockId.getNumber()))
        .collect(Collectors.toCollection(ArrayList::new));
  }

}
