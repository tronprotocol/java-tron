package org.tron.core.net.service.sync;

import static org.tron.core.config.Parameter.NetConstants.MAX_BLOCK_FETCH_PER_PEER;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tron.common.es.ExecutorServiceManager;
import org.tron.common.utils.Pair;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.args.Args;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.message.adv.BlockMessage;
import org.tron.core.net.message.adv.FetchInvDataMessage;
import org.tron.core.net.message.sync.SyncBlockChainMessage;
import org.tron.core.net.messagehandler.PbftDataSyncHandler;
import org.tron.core.net.peer.PeerConnection;
import org.tron.core.net.peer.TronState;
import org.tron.protos.Protocol.Inventory.InventoryType;
import org.tron.protos.Protocol.ReasonCode;

@Slf4j(topic = "net")
@Component
public class SyncService {

  @Autowired
  private TronNetDelegate tronNetDelegate;

  @Autowired
  private PbftDataSyncHandler pbftDataSyncHandler;

  private Map<UnparsedBlock, PeerConnection> blockWaitToProcess = new ConcurrentHashMap<>();

  private Map<UnparsedBlock, PeerConnection> blockJustReceived = new ConcurrentHashMap<>();

  private long blockCacheTimeout = Args.getInstance().getBlockCacheTimeout();
  private Cache<BlockId, PeerConnection> requestBlockIds = CacheBuilder.newBuilder()
      .maximumSize(10_000)
      .expireAfterWrite(blockCacheTimeout, TimeUnit.MINUTES).initialCapacity(10_000)
      .recordStats().build();

  private final String fetchEsName = "sync-fetch-block";
  private final String handleEsName = "sync-handle-block";
  private final ScheduledExecutorService fetchExecutor = ExecutorServiceManager
      .newSingleThreadScheduledExecutor(fetchEsName);

  private final ScheduledExecutorService blockHandleExecutor = ExecutorServiceManager
      .newSingleThreadScheduledExecutor(handleEsName);

  @Setter
  private volatile boolean handleFlag = false;

  @Setter
  private volatile boolean fetchFlag = false;

  private final long syncFetchBatchNum = Args.getInstance().getSyncFetchBatchNum();

  private final int maxPendingBlockSize = Args.getInstance().getMaxPendingBlockSize();

  private volatile long maxRequestedBlockNum = 0;

  public void init() {
    ExecutorServiceManager.scheduleWithFixedDelay(fetchExecutor, () -> {
      try {
        if (fetchFlag) {
          fetchFlag = false;
          startFetchSyncBlock();
        }
      } catch (Exception e) {
        logger.error("Fetch sync block error", e);
      }
    }, 10, 1, TimeUnit.SECONDS);

    ExecutorServiceManager.scheduleWithFixedDelay(blockHandleExecutor, () -> {
      try {
        if (handleFlag) {
          handleFlag = false;
          handleSyncBlock();
        }
      } catch (Exception e) {
        logger.error("Handle sync block error", e);
      }
    }, 10000, 100, TimeUnit.MILLISECONDS);
  }

  public void close() {
    ExecutorServiceManager.shutdownAndAwaitTermination(fetchExecutor, fetchEsName);
    ExecutorServiceManager.shutdownAndAwaitTermination(blockHandleExecutor, handleEsName);
  }

  public void startSync(PeerConnection peer) {
    if (peer.getTronState().equals(TronState.SYNCING)) {
      logger.warn("Start sync failed, peer {} is in sync", peer.getInetSocketAddress());
      return;
    }
    peer.setTronState(TronState.SYNCING);
    peer.setNeedSyncFromPeer(true);
    peer.getSyncBlockToFetch().clear();
    handleFlag = true;
    peer.setRemainNum(0);
    peer.setBlockBothHave(tronNetDelegate.getGenesisBlockId());
    syncNext(peer);
  }

  public void syncNext(PeerConnection peer) {
    try {
      if (peer.getSyncChainRequested() != null) {
        logger.warn("Peer {} is in sync", peer.getInetSocketAddress());
        return;
      }
      LinkedList<BlockId> chainSummary;
      synchronized (tronNetDelegate.getForkLock()) {
        chainSummary = getBlockChainSummary(peer);
      }
      peer.setSyncChainRequested(new Pair<>(chainSummary, System.currentTimeMillis()));
      peer.sendMessage(new SyncBlockChainMessage(chainSummary));
    } catch (Exception e) {
      if (e instanceof P2pException) {
        logger.warn("Peer {} sync failed, reason: {}", peer.getInetAddress(), e.getMessage());
      } else {
        logger.error("Peer {} sync failed.", peer.getInetAddress(), e);
      }
      peer.disconnect(ReasonCode.SYNC_FAIL);
    }
  }

  public void processBlock(PeerConnection peer, BlockMessage blockMessage) {
    synchronized (blockJustReceived) {
      UnparsedBlock unparsedBlock = new UnparsedBlock(
          blockMessage.getBlockId(), blockMessage.getData());
      // BlockID equality may match an older UnparsedBlock containing different bytes.
      // Remove that stored key before putting this response's bytes and peer together.
      PeerConnection previousPeer = blockJustReceived.remove(unparsedBlock);
      if (previousPeer != null && previousPeer != peer) {
        previousPeer.getSyncBlockInProcess().remove(unparsedBlock.getBlockId());
      }
      blockJustReceived.put(unparsedBlock, peer);
    }
    handleFlag = true;
    if (peer.isSyncIdle()) {
      if (peer.getRemainNum() > 0
          && peer.getSyncBlockToFetch().size() <= syncFetchBatchNum) {
        syncNext(peer);
      } else {
        fetchFlag = true;
      }
    }
  }

  public void onDisconnect(PeerConnection peer) {
    // Received and processed blocks no longer appear in the peer's outstanding requests.
    requestBlockIds.asMap().forEach((blockId, owner) -> {
      if (peer.equals(owner)) {
        // Another peer may refetch an already-solid queued block after its owner is released.
        invalid(blockId, peer);
      }
    });
  }

  private void invalid(BlockId blockId, PeerConnection peerConnection) {
    if (requestBlockIds.asMap().remove(blockId, peerConnection)) {
      fetchFlag = true;
    }
  }

  private LinkedList<BlockId> getBlockChainSummary(PeerConnection peer) throws P2pException {
    List<BlockId> blockIds = new ArrayList<>(peer.getSyncBlockToFetch());
    BlockId beginBlockId = peer.getBlockBothHave();
    List<BlockId> forkList = new LinkedList<>();
    LinkedList<BlockId> summary = new LinkedList<>();
    long syncBeginNumber = tronNetDelegate.getSyncBeginNumber();
    long low = syncBeginNumber < 0 ? 0 : syncBeginNumber;
    long highNoFork;
    long high;

    if (beginBlockId.getNum() == 0) {
      highNoFork = high = tronNetDelegate.getHeadBlockId().getNum();
    } else {
      if (tronNetDelegate.getKhaosDbHeadBlockId().equals(beginBlockId)
          || tronNetDelegate.containBlockInMainChain(beginBlockId)) {
        highNoFork = high = beginBlockId.getNum();
      } else {
        forkList = tronNetDelegate.getBlockChainHashesOnFork(beginBlockId);
        if (forkList.isEmpty()) {
          throw new P2pException(TypeEnum.SYNC_FAILED,
              "can't find blockId: " + beginBlockId.getString());
        }
        highNoFork = ((LinkedList<BlockId>) forkList).peekLast().getNum();
        ((LinkedList) forkList).pollLast();
        Collections.reverse(forkList);
        high = highNoFork + forkList.size();
      }
    }

    if (low > highNoFork) {
      throw new P2pException(TypeEnum.SYNC_FAILED, "low: " + low + " gt highNoFork: " + highNoFork);
    }

    long realHigh = high + blockIds.size();

    logger.info("Get block chain summary, low: {}, highNoFork: {}, high: {}, realHigh: {}",
        low, highNoFork, high, realHigh);

    while (low <= realHigh) {
      if (low <= highNoFork) {
        summary.offer(getBlockIdByNum(low));
      } else if (low <= high) {
        summary.offer(forkList.get((int) (low - highNoFork - 1)));
      } else {
        summary.offer(blockIds.get((int) (low - high - 1)));
      }
      low += (realHigh - low + 2) / 2;
    }

    return summary;
  }

  private BlockId getBlockIdByNum(long num) throws P2pException {
    BlockId head = tronNetDelegate.getKhaosDbHeadBlockId();
    if (num == head.getNum()) {
      return head;
    }
    head = tronNetDelegate.getHeadBlockId();
    if (num == head.getNum()) {
      return head;
    }
    return tronNetDelegate.getBlockIdByNum(num);
  }

  private void startFetchSyncBlock() {
    Collection<PeerConnection> activePeers = tronNetDelegate.getActivePeer();
    int reqNum = activePeers.stream()
        .mapToInt(p -> p.getSyncBlockRequested().size()).sum();
    int remainNum;
    synchronized (blockJustReceived) {
      remainNum = maxPendingBlockSize - reqNum
          - blockJustReceived.size() - blockWaitToProcess.size();
    }

    HashMap<PeerConnection, List<BlockId>> send = new HashMap<>();
    int[] fetchingBlockSize = {0};
    activePeers.stream()
        .filter(peer -> peer.isNeedSyncFromPeer() && peer.isSyncIdle())
        .filter(peer -> peer.isFetchAble())
        .forEach(peer -> {
          if (!send.containsKey(peer)) {
            send.put(peer, new LinkedList<>());
          }
          for (BlockId blockId : peer.getSyncBlockToFetch()) {
            if (requestBlockIds.getIfPresent(blockId) == null
                && !peer.getSyncBlockInProcess().contains(blockId)) {
              if (fetchingBlockSize[0] >= remainNum && blockId.getNum() > maxRequestedBlockNum) {
                break;
              }
              if (blockId.getNum() > maxRequestedBlockNum) {
                maxRequestedBlockNum = blockId.getNum();
              }
              requestBlockIds.put(blockId, peer);
              peer.getSyncBlockRequested().put(blockId, System.currentTimeMillis());
              send.get(peer).add(blockId);
              fetchingBlockSize[0]++;
              if (send.get(peer).size() >= MAX_BLOCK_FETCH_PER_PEER) {
                break;
              }
            }
          }
        });

    send.forEach((peer, blockIds) -> {
      if (peer.isDisconnect()) {
        // Disconnect cleanup may have finished before this pass wrote its reservations.
        blockIds.forEach(blockId -> invalid(blockId, peer));
        return;
      }
      if (!blockIds.isEmpty()) {
        peer.sendMessage(new FetchInvDataMessage(new LinkedList<>(blockIds), InventoryType.BLOCK));
      }
    });
  }

  private synchronized void handleSyncBlock() {

    synchronized (blockJustReceived) {
      // putAll retains old key objects for equal IDs; replace those keys as well.
      blockJustReceived.forEach((block, peer) -> {
        PeerConnection previousPeer = blockWaitToProcess.remove(block);
        if (previousPeer != null && previousPeer != peer) {
          previousPeer.getSyncBlockInProcess().remove(block.getBlockId());
        }
      });
      blockWaitToProcess.putAll(blockJustReceived);
      blockJustReceived.clear();
    }

    final boolean[] isProcessed = {true};
    final boolean[] capacityReleased = {false};
    long solidNum = tronNetDelegate.getSolidBlockId().getNum();

    while (isProcessed[0]) {

      isProcessed[0] = false;

      blockWaitToProcess.forEach((unparsedBlock, peerConnection) -> {
        synchronized (tronNetDelegate.getBlockLock()) {
          BlockId blockId = unparsedBlock.getBlockId();
          if (peerConnection.isDisconnect()) {
            blockWaitToProcess.remove(unparsedBlock);
            capacityReleased[0] = true;
            invalid(blockId, peerConnection);
            return;
          }
          if (blockId.getNum() <= solidNum) {
            blockWaitToProcess.remove(unparsedBlock);
            capacityReleased[0] = true;
            peerConnection.getSyncBlockInProcess().remove(blockId);
            return;
          }
          // Whether this block is at any active peer's sync queue head, ready for processing.
          // Otherwise, it may still be queued behind predecessors and must keep waiting.
          boolean isAtQueueHead = tronNetDelegate.getActivePeer().stream()
              .anyMatch(peer -> blockId.equals(peer.getSyncBlockToFetch().peek()));
          if (isAtQueueHead) {
            blockWaitToProcess.remove(unparsedBlock);
            capacityReleased[0] = true;
            isProcessed[0] = true;
            BlockCapsule block;
            try {
              block = new BlockMessage(unparsedBlock.getData()).getBlockCapsule();
            } catch (Exception e) {
              logger.warn("Deserialize block {} from {} failed",
                  blockId.getString(), peerConnection.getInetSocketAddress(), e);
              // Deferred validation may fail after ingress, e.g. on ALLOW_PROTO_FILTER_NUM changes
              // or interruption. Release sync state so this block remains eligible for retry.
              peerConnection.getSyncBlockInProcess().remove(blockId);
              invalid(blockId, peerConnection);
              return;
            }
            processSyncBlock(block, peerConnection);
            peerConnection.getSyncBlockInProcess().remove(blockId);
          } else if (tronNetDelegate.getActivePeer().stream()
              .noneMatch(peer -> peer.getSyncBlockToFetch().contains(blockId))) {
            // A fork switch may trim an old-branch block before processing, even if its response
            // arrives after the trim. Once no peer needs it, release the buffer, processing
            // marker and request reservation to free the window and restore live-fetch eligibility.
            blockWaitToProcess.remove(unparsedBlock);
            capacityReleased[0] = true;
            peerConnection.getSyncBlockInProcess().remove(blockId);
            invalid(blockId, peerConnection);
          }
        }
      });
    }
    if (capacityReleased[0]) {
      // A full window may have consumed the last fetch trigger before processing freed capacity.
      fetchFlag = true;
    }
  }

  private void processSyncBlock(BlockCapsule block, PeerConnection peerConnection) {
    BlockId blockId = block.getBlockId();
    try {
      tronNetDelegate.validBlock(block);
      tronNetDelegate.processBlock(block, true);
      peerConnection.setBlockRcvTime(System.currentTimeMillis());
      pbftDataSyncHandler.processPBFTCommitData(block);
    } catch (Exception e) {
      if (e instanceof P2pException) {
        logger.error("Process sync block {} from {} failed, type: {}, reason: {}",
            blockId.getString(), peerConnection.getInetSocketAddress(),
            ((P2pException) e).getType(), e.getMessage());
      } else {
        logger.error("Process sync block {} from {} failed",
            blockId.getString(), peerConnection.getInetSocketAddress(), e);
      }
      invalid(blockId, peerConnection);
      peerConnection.disconnect(ReasonCode.BAD_BLOCK);
      return;
    }

    for (PeerConnection peer : tronNetDelegate.getActivePeer()) {
      BlockId bid = peer.getSyncBlockToFetch().peek();
      if (blockId.equals(bid)) {
        peer.setBlockBothHave(blockId);
        peer.getSyncBlockToFetch().remove(bid);
        if (peer.getSyncBlockToFetch().isEmpty() && peer.isFetchAble()) {
          syncNext(peer);
        }
      }
    }
  }

}
