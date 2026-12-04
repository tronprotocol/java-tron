package org.tron.core.net.message.adv;

import static org.tron.core.config.Parameter.NetConstants.MAX_BLOCK_FETCH_PER_PEER;
import static org.tron.core.config.Parameter.NetConstants.MAX_SPREAD_SIZE;
import static org.tron.core.config.Parameter.NetConstants.MAX_TRX_FETCH_PER_PEER;

import com.google.protobuf.WireFormat;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;
import org.tron.common.math.StrictMathWrapper;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.net.message.MessageTypes;
import org.tron.core.net.message.TronMessage;
import org.tron.p2p.utils.ProtoUtil;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.Inventory;
import org.tron.protos.Protocol.Inventory.InventoryType;


public class InventoryMessage extends TronMessage {

  // An inventory carries at most about MAX_SPREAD_SIZE ids and a fetch at most
  // MAX_TRX_FETCH_PER_PEER or MAX_BLOCK_FETCH_PER_PEER. The margin covers broadcasts that pass
  // AdvService's unlocked queue-size check at the same time and each add one item.
  private static final int SENDER_LIMIT_MARGIN = 10;
  public static final int MAX_IDS_COUNT = SENDER_LIMIT_MARGIN * StrictMathWrapper.max(
      MAX_SPREAD_SIZE, StrictMathWrapper.max(MAX_TRX_FETCH_PER_PEER, MAX_BLOCK_FETCH_PER_PEER));
  private static final int IDS_TAG = (Inventory.IDS_FIELD_NUMBER << 3)
      | WireFormat.WIRETYPE_LENGTH_DELIMITED;

  protected Inventory inv;

  public InventoryMessage(byte[] data) throws Exception {
    super(data);
    checkRepeatedCount(data, IDS_TAG, MAX_IDS_COUNT, "inventory ids count over limit");
    this.type = MessageTypes.INVENTORY.asByte();
    this.inv = ProtoUtil.parseFrom(Protocol.Inventory.parser(), data);
  }

  public InventoryMessage(Inventory inv) {
    this.inv = inv;
    this.type = MessageTypes.INVENTORY.asByte();
    this.data = inv.toByteArray();
  }

  public InventoryMessage(List<Sha256Hash> hashList, InventoryType type) {
    Inventory.Builder invBuilder = Inventory.newBuilder();

    for (Sha256Hash hash :
        hashList) {
      invBuilder.addIds(hash.getByteString());
    }
    invBuilder.setType(type);
    inv = invBuilder.build();
    this.type = MessageTypes.INVENTORY.asByte();
    this.data = inv.toByteArray();
  }

  @Override
  public Class<?> getAnswerMessage() {
    return null;
  }

  public Inventory getInventory() {
    return inv;
  }

  public MessageTypes getInvMessageType() {
    return getInventoryType().equals(InventoryType.BLOCK) ? MessageTypes.BLOCK : MessageTypes.TRX;

  }

  public InventoryType getInventoryType() {
    return inv.getType();
  }

  @Override
  public String toString() {
    Deque<Sha256Hash> hashes = new LinkedList<>(getHashList());
    StringBuilder builder = new StringBuilder();
    builder.append(super.toString()).append("invType: ").append(getInvMessageType())
        .append(", size: ").append(hashes.size())
        .append(", First hash: ").append(hashes.peekFirst());
    if (hashes.size() > 1) {
      builder.append(", End hash: ").append(hashes.peekLast());
    }
    return builder.toString();
  }

  public List<Sha256Hash> getHashList() {
    return getInventory().getIdsList().stream()
        .map(hash -> Sha256Hash.wrap(hash.toByteArray()))
        .collect(Collectors.toList());
  }

}
