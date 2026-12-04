package org.tron.core.net.messagehandler;

import static org.tron.core.config.Parameter.ChainConstant.BLOCK_PRODUCED_INTERVAL;

import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tron.common.utils.Pair;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.Parameter.ChainConstant;
import org.tron.core.config.Parameter.NetConstants;
import org.tron.core.config.args.Args;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.message.TronMessage;
import org.tron.core.net.message.handshake.HelloMessage;
import org.tron.core.net.message.sync.ChainInventoryMessage;
import org.tron.core.net.peer.PeerConnection;
import org.tron.core.net.peer.TronState;
import org.tron.core.net.service.sync.SyncService;
import org.tron.protos.Protocol.Inventory.InventoryType;

@Slf4j(topic = "net")
@Component
public class ChainInventoryMsgHandler implements TronMsgHandler {

  @Autowired
  private TronNetDelegate tronNetDelegate;

  @Autowired
  private SyncService syncService;

  private final long syncFetchBatchNum = Args.getInstance().getSyncFetchBatchNum();

  @Override
  public void processMessage(PeerConnection peer, TronMessage msg) throws P2pException {

    ChainInventoryMessage chainInventoryMessage = (ChainInventoryMessage) msg;

    check(peer, chainInventoryMessage);

    peer.setFetchAble(false);

    peer.setNeedSyncFromPeer(true);

    peer.setSyncChainRequested(null);

    Deque<BlockId> blockIdWeGet = new LinkedList<>(chainInventoryMessage.getBlockIds());

    if (blockIdWeGet.size() == 1 && tronNetDelegate.containBlock(blockIdWeGet.peek())) {
      peer.setRemainNum(0);
      peer.setTronState(TronState.SYNC_COMPLETED);
      peer.setNeedSyncFromPeer(false);
      return;
    }

    synchronized (tronNetDelegate.getBlockLock()) {
      while (!peer.getSyncBlockToFetch().isEmpty()) {
        if (blockIdWeGet.peekFirst().equals(peer.getSyncBlockToFetch().peekLast())) {
          break;
        }
        peer.getSyncBlockToFetch().pollLast();
      }

      blockIdWeGet.poll();

      peer.setRemainNum(chainInventoryMessage.getRemainNum());
      peer.getSyncBlockToFetch().addAll(blockIdWeGet);

      Deque<BlockId> toFetch = peer.getSyncBlockToFetch();
      BlockId blockId = null;
      BlockId next;
      while ((next = toFetch.peek()) != null && tronNetDelegate.containBlock(next)) {
        if (toFetch.remove(next)) {
          blockId = next;
          peer.setBlockBothHave(blockId);
        }
      }
      if (blockId != null) {
        logger.info("Block {} from {} is processed", blockId.getString(), peer.getInetAddress());
      }

      // Queue changes may abandon buffered blocks. Wake processing to release their state
      // even if no further sync blocks arrive to trigger a scan.
      syncService.setHandleFlag(true);
      peer.setFetchAble(true);
      if ((chainInventoryMessage.getRemainNum() == 0 && !peer.getSyncBlockToFetch().isEmpty())
          || (chainInventoryMessage.getRemainNum() != 0
          && peer.getSyncBlockToFetch().size() > syncFetchBatchNum)) {
        syncService.setFetchFlag(true);
      } else {
        syncService.syncNext(peer);
      }
    }
  }

  private void check(PeerConnection peer, ChainInventoryMessage msg) throws P2pException {
    HelloMessage hello = peer.getHelloMessageReceive();
    Pair<Deque<BlockId>, Long> requested = peer.getSyncChainRequested();
    if (requested == null) {
      throw new P2pException(TypeEnum.BAD_MESSAGE, "not send syncBlockChainMsg");
    }

    List<BlockId> blockIds = msg.getBlockIds();
    if (CollectionUtils.isEmpty(blockIds)) {
      throw new P2pException(TypeEnum.BAD_MESSAGE, "blockIds is empty");
    }

    if (msg.getRemainNum() < 0) {
      throw new P2pException(TypeEnum.BAD_MESSAGE,
          "remainNum is negative: " + msg.getRemainNum());
    }

    if (blockIds.size() > NetConstants.SYNC_FETCH_BATCH_NUM + 1) {
      throw new P2pException(TypeEnum.BAD_MESSAGE, "big blockIds size: " + blockIds.size());
    }

    if (msg.getRemainNum() != 0 && blockIds.size() < NetConstants.SYNC_FETCH_BATCH_NUM) {
      throw new P2pException(TypeEnum.BAD_MESSAGE,
          "remain: " + msg.getRemainNum() + ", blockIds size: " + blockIds.size());
    }

    long num = blockIds.get(0).getNum();
    for (BlockId id : msg.getBlockIds()) {
      if (id.getNum() != num++) {
        throw new P2pException(TypeEnum.BAD_MESSAGE, "not continuous block");
      }
    }

    if (!requested.getKey().contains(blockIds.get(0))) {
      throw new P2pException(TypeEnum.BAD_MESSAGE, "unlinked block, my head: "
          + requested.getKey().getLast().getString()
          + ", peer: " + blockIds.get(0).getString());
    }

    if (tronNetDelegate.getHeadBlockId().getNum() > 0) {
      long maxRemainTime =
          ChainConstant.CLOCK_MAX_DELAY + System.currentTimeMillis() - tronNetDelegate
              .getBlockTime(tronNetDelegate.getSolidBlockId());
      long maxFutureNum =
          maxRemainTime / BLOCK_PRODUCED_INTERVAL + tronNetDelegate.getSolidBlockId().getNum();
      long lastNum = blockIds.get(blockIds.size() - 1).getNum();
      long declaredHighestNum = lastNum + msg.getRemainNum();
      if (declaredHighestNum < 0 || lastNum > maxFutureNum || declaredHighestNum > maxFutureNum) {
        throw new P2pException(TypeEnum.BAD_MESSAGE,
            "Invalid declared highest block number: " + declaredHighestNum
                + ", lastNum: " + lastNum + ", remainNum: " + msg.getRemainNum()
                + ", futureMaxNum: " + maxFutureNum);
      }
    }

    if (msg.getRemainNum() == 0) {
      BlockId lastBlockId = blockIds.get(blockIds.size() - 1);
      long lastNum = lastBlockId.getNum();
      long helloHeadNum = hello.getHeadBlockId().getNum();
      if (lastNum < helloHeadNum) {
        // A fork rollback can temporarily lower the head; allow a fresh HELLO on reconnect.
        throw new P2pException(TypeEnum.SYNC_FAILED,
            "lastNum " + lastNum + " (remainNum=0) is below hello head " + helloHeadNum);
      }

      // A peer that has the terminal block in our summary should reply with that block alone.
      if (blockIds.size() > 1 && requested.getKey().contains(lastBlockId)) {
        // A concurrent fork switch can also produce this response; use a sync failure.
        throw new P2pException(TypeEnum.SYNC_FAILED,
            "terminal block already in summary: " + lastBlockId.getString());
      }

      long requestedAt = requested.getValue();
      // Only use recent announcements received before this request, not a newer head
      // announced while the peer was preparing its response. A concurrent fork switch also cause it
      long maxAdvInvNum = peer.getAdvInvReceive().asMap().entrySet().stream()
          .filter(entry -> entry.getKey().getType() == InventoryType.BLOCK)
          .filter(entry -> entry.getValue() <= requestedAt
              && entry.getValue() >= requestedAt - NetConstants.ADV_TIME_OUT)
          .mapToLong(entry -> new BlockId(entry.getKey().getHash()).getNum())
          .filter(height -> height >= 0)
          .max()
          .orElse(lastNum);
      // Tolerate one block awaiting application, and allow fetching unknown terminal blocks.
      if (lastNum < maxAdvInvNum - 1 && tronNetDelegate.containBlock(lastBlockId)) {
        throw new P2pException(TypeEnum.SYNC_FAILED,
            "lastNum " + lastNum + " (remainNum=0) is below advertised block " + maxAdvInvNum);
      }
    }
  }

}
