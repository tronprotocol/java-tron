package org.tron.core.net.message.sync;

import com.google.protobuf.WireFormat;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.Parameter.NetConstants;
import org.tron.core.net.message.MessageTypes;
import org.tron.core.net.message.TronMessage;
import org.tron.p2p.utils.ProtoUtil;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.ChainInventory;

public class ChainInventoryMessage extends TronMessage {

  // A reply lists the common block and at most SYNC_FETCH_BATCH_NUM blocks after it, and
  // ChainInventoryMsgHandler rejects longer lists.
  public static final int MAX_IDS_COUNT = (int) NetConstants.SYNC_FETCH_BATCH_NUM + 1;
  private static final int IDS_TAG = (ChainInventory.IDS_FIELD_NUMBER << 3)
      | WireFormat.WIRETYPE_LENGTH_DELIMITED;

  protected ChainInventory chainInventory;

  public ChainInventoryMessage(byte[] data) throws Exception {
    super(data);
    checkRepeatedCount(data, IDS_TAG, MAX_IDS_COUNT, "chain inventory ids count over limit");
    this.type = MessageTypes.BLOCK_CHAIN_INVENTORY.asByte();
    chainInventory = ProtoUtil.parseFrom(Protocol.ChainInventory.parser(), data);
  }

  public ChainInventoryMessage(List<BlockId> blockIds, Long remainNum) {
    ChainInventory.Builder invBuilder = ChainInventory.newBuilder();
    blockIds.forEach(blockId -> {
      ChainInventory.BlockId.Builder b = ChainInventory.BlockId.newBuilder();
      b.setHash(blockId.getByteString());
      b.setNumber(blockId.getNum());
      invBuilder.addIds(b);
    });

    invBuilder.setRemainNum(remainNum);
    chainInventory = invBuilder.build();
    this.type = MessageTypes.BLOCK_CHAIN_INVENTORY.asByte();
    this.data = chainInventory.toByteArray();
  }

  @Override
  public Class<?> getAnswerMessage() {
    return null;
  }

  private ChainInventory getChainInventory() {
    return chainInventory;
  }

  public List<BlockId> getBlockIds() {

    try {
      return getChainInventory().getIdsList().stream()
          .map(blockId -> new BlockId(blockId.getHash(), blockId.getNumber()))
          .collect(Collectors.toCollection(ArrayList::new));
    } catch (Exception e) {
      logger.info("Failed to get blockIds of chain inventory message");
    }
    return null;
  }

  public Long getRemainNum() {
    return getChainInventory().getRemainNum();
  }

  @Override
  public String toString() {
    Deque<BlockId> blockIdWeGet = new LinkedList<>(getBlockIds());
    StringBuilder sb = new StringBuilder(super.toString());
    int size = blockIdWeGet.size();
    sb.append("size: ").append(size);
    if (size >= 1) {
      sb.append(", first blockId: ").append(blockIdWeGet.peek().getString());
      if (size > 1) {
        sb.append(", end blockId: ").append(blockIdWeGet.peekLast().getString());
      }
    }
    sb.append(", remain_num: ").append(chainInventory.getRemainNum());
    return sb.toString();
  }
}
