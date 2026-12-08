package org.tron.core.net.messagehandler;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.tron.common.crypto.SignUtils;
import org.tron.common.crypto.pqc.PQAuthSigValidator;
import org.tron.common.es.ExecutorServiceManager;
import org.tron.common.prometheus.MetricKeys;
import org.tron.common.prometheus.MetricLabels;
import org.tron.common.prometheus.Metrics;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.ChainBaseManager;
import org.tron.core.Constant;
import org.tron.core.actuator.ActuatorConstant;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.config.args.Args;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;
import org.tron.core.exception.TransactionExpirationException;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.message.TronMessage;
import org.tron.core.net.message.adv.TransactionMessage;
import org.tron.core.net.message.adv.TransactionsMessage;
import org.tron.core.net.peer.Item;
import org.tron.core.net.peer.PeerConnection;
import org.tron.core.net.service.adv.AdvService;
import org.tron.protos.Protocol.Inventory.InventoryType;
import org.tron.protos.Protocol.PQAuthSig;
import org.tron.protos.Protocol.ReasonCode;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;

@Slf4j(topic = "net")
@Component
public class TransactionsMsgHandler implements TronMsgHandler {

  private static int MAX_SMART_CONTRACT_SUBMIT_SIZE = 100;
  @Autowired
  private TronNetDelegate tronNetDelegate;
  @Autowired
  private AdvService advService;
  @Autowired
  private ChainBaseManager chainBaseManager;

  private BlockingQueue<TrxEvent> smartContractQueue = new LinkedBlockingQueue(
      Args.getInstance().getMaxTrxCacheSize());

  private BlockingQueue<Runnable> queue = new LinkedBlockingQueue();

  private volatile boolean isClosed = false;
  private int threadNum = Args.getInstance().getValidateSignThreadNum();
  private final String trxEsName = "trx-msg-handler";
  private ExecutorService trxHandlePool = ExecutorServiceManager.newThreadPoolExecutor(
      threadNum, threadNum, 0L,
      TimeUnit.MILLISECONDS, queue, trxEsName);
  private final String smartEsName = "contract-msg-handler";
  private final ScheduledExecutorService smartContractExecutor = ExecutorServiceManager
      .newSingleThreadScheduledExecutor(smartEsName);

  public void init() {
    handleSmartContract();
  }

  public void close() {
    isClosed = true;
    // Stop the scheduler first so no new tasks are drained from smartContractQueue.
    ExecutorServiceManager.shutdownAndAwaitTermination(smartContractExecutor, smartEsName);
    // Then shutdown the worker pool to finish already-submitted tasks.
    ExecutorServiceManager.shutdownAndAwaitTermination(trxHandlePool, trxEsName);
    // Discard any remaining items and release references.
    smartContractQueue.clear();
    queue.clear();
  }

  public boolean isBusy() {
    return queue.size() + smartContractQueue.size()
        + tronNetDelegate.getCachedTransactionSize() > Args.getInstance().getMaxTrxCacheSize();
  }

  @Override
  public void processMessage(PeerConnection peer, TronMessage msg) throws P2pException {
    if (isClosed) {
      logger.info("TransactionsMsgHandler is closed, drop message");
      return;
    }
    TransactionsMessage transactionsMessage = (TransactionsMessage) msg;
    Set<Sha256Hash> ids = check(peer, transactionsMessage);
    long now = System.currentTimeMillis();
    for (Sha256Hash id : ids) {
      Item item = new Item(id, InventoryType.TRX);
      Long requestTime = peer.getAdvInvRequest().remove(item);
      if (requestTime != null) {
        Metrics.histogramObserve(MetricKeys.Histogram.TX_FETCH_LATENCY,
            (now - requestTime) / Metrics.MILLISECONDS_PER_SECOND);
      }
    }
    int smartContractQueueSize = 0;
    int trxHandlePoolQueueSize = 0;
    int dropSmartContractCount = 0;
    int oversizedCount = 0;
    for (Transaction trx : transactionsMessage.getTransactions().getTransactionsList()) {
      if (isClosed) {
        logger.info("TransactionsMsgHandler is closed during processing, stop submit");
        break;
      }
      TransactionCapsule capsule = new TransactionCapsule(trx);
      if (capsule.hasAuths()) {
        continue;
      }
      capsule.sanitize();
      capsule.resetResult();
      if (capsule.getSerializedSize() > Constant.TRANSACTION_MAX_BYTE_SIZE) {
        oversizedCount++;
        continue;
      }
      // Both queues must retain the cleaned transaction, including its serialized bytes.
      Transaction cleanTrx = capsule.getInstance();
      int type = cleanTrx.getRawData().getContract(0).getType().getNumber();
      if (type == ContractType.TriggerSmartContract_VALUE
          || type == ContractType.CreateSmartContract_VALUE) {
        if (!smartContractQueue.offer(new TrxEvent(peer, new TransactionMessage(cleanTrx)))) {
          smartContractQueueSize = smartContractQueue.size();
          trxHandlePoolQueueSize = queue.size();
          dropSmartContractCount++;
        }
      } else {
        try {
          ExecutorServiceManager.submit(
              trxHandlePool, () -> handleTransaction(peer, new TransactionMessage(cleanTrx)));
        } catch (RejectedExecutionException e) {
          logger.warn("Submit task to {} failed", trxEsName);
          break;
        }
      }
    }

    if (dropSmartContractCount > 0) {
      logger.warn("Add smart contract failed, drop count: {}, queueSize {}:{}",
          dropSmartContractCount, smartContractQueueSize, trxHandlePoolQueueSize);
    }
    if (oversizedCount > 0) {
      logger.warn("Drop oversized transactions, count: {}", oversizedCount);
    }
  }

  private Set<Sha256Hash> check(PeerConnection peer, TransactionsMessage msg)
      throws P2pException {
    List<Transaction> list = msg.getTransactions().getTransactionsList();
    if (list.isEmpty()) {
      throw new P2pException(TypeEnum.BAD_MESSAGE, "Transactions list is empty");
    }
    Set<Sha256Hash> seen = new HashSet<>(list.size() * 2);
    for (Transaction trx : list) {
      Sha256Hash id = new TransactionCapsule(trx).getTransactionId();
      if (!seen.add(id)) {
        throw new P2pException(TypeEnum.BAD_MESSAGE,
            "TransactionsMessage contains duplicate transaction: " + id);
      }
      Item item = new Item(id, InventoryType.TRX);
      if (!peer.getAdvInvRequest().containsKey(item)) {
        throw new P2pException(TypeEnum.BAD_MESSAGE,
            "trx: " + id + " without request.");
      }
      int contractCount = trx.getRawData().getContractCount();
      if (contractCount != 1) {
        throw new P2pException(TypeEnum.BAD_TRX, String.format(
            "tx %s " + ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, id, contractCount));
      }
      TransactionCapsule trxCap = new TransactionCapsule(trx);
      // Bound signature entry count before per-entry validation.
      int sigCount = trxCap.getTotalSignatureCount();
      int totalSignNum = chainBaseManager.getDynamicPropertiesStore().getTotalSignNum();
      if (sigCount > totalSignNum) {
        throw new P2pException(TypeEnum.BAD_TRX, "tx " + item.getHash()
            + " total signature count is " + sigCount + " exceeds " + totalSignNum);
      }

      if (trx.getPqAuthSigCount() > 0
          && !chainBaseManager.getDynamicPropertiesStore().isAnyPqSchemeAllowed()) {
        String info = "pq_auth_sig not allowed: no post-quantum scheme is activated";
        throw new P2pException(TypeEnum.BAD_TRX, "tx " + item.getHash() + " " + info);
      }

      for (PQAuthSig pqAuthSig : trx.getPqAuthSigList()) {
        if (!PQAuthSigValidator.isValidForTransaction(pqAuthSig)) {
          throw new P2pException(TypeEnum.BAD_TRX,
              "tx " + item.getHash() + " pq_auth_sig size is out of bounds");
        }
      }
    }
    for (Transaction trx : list) {
      if (!hasValidSignatureLengths(trx)) {
        Metrics.counterInc(MetricKeys.Counter.TX_REJECT, 1,
            MetricLabels.Counter.TX_REJECT_P2P,
            MetricLabels.Counter.TX_REJECT_INVALID_SIGNATURE_LENGTH);
        throw new P2pException(TypeEnum.BAD_TRX,
            "TransactionsMessage contains a transaction with invalid signature lengths");
      }
    }
    return seen;
  }

  private boolean hasValidSignatureLengths(Transaction trx) {
    return trx.getSignatureList().stream()
        .allMatch(sig -> SignUtils.isValidLength(sig.size()));
  }

  private void handleSmartContract() {
    ExecutorServiceManager.scheduleWithFixedDelay(smartContractExecutor, () -> {
      try {
        while (queue.size() < MAX_SMART_CONTRACT_SUBMIT_SIZE && smartContractQueue.size() > 0) {
          TrxEvent event = smartContractQueue.take();
          ExecutorServiceManager.submit(
              trxHandlePool, () -> handleTransaction(event.getPeer(), event.getMsg()));
        }
      } catch (InterruptedException e) {
        logger.warn("Handle smart server interrupted");
        Thread.currentThread().interrupt();
      } catch (Exception e) {
        logger.error("Handle smart contract exception", e);
      }
    }, 1000, 20, TimeUnit.MILLISECONDS);
  }

  private void handleTransaction(PeerConnection peer, TransactionMessage trx) {
    if (peer.isBadPeer()) {
      logger.warn("Drop trx {} from {}, peer is bad peer", trx.getMessageId(),
          peer.getInetAddress());
      return;
    }

    if (advService.getMessage(new Item(trx.getMessageId(), InventoryType.TRX)) != null) {
      return;
    }

    try {
      trx.getTransactionCapsule().checkExpiration(chainBaseManager.getNextBlockSlotTime());
      if (!tronNetDelegate.pushTransaction(trx.getTransactionCapsule())) {
        logger.debug("Drop trx {} from {}, transaction was rejected locally",
            trx.getMessageId(), peer.getInetAddress());
        return;
      }
      advService.broadcast(trx);
    } catch (P2pException e) {
      logger.warn("Trx {} from peer {} process failed. type: {}, reason: {}",
          trx.getMessageId(), peer.getInetAddress(), e.getType(), e.getMessage());
      if (e.getType().equals(TypeEnum.BAD_TRX)) {
        peer.setBadPeer(true);
        peer.disconnect(ReasonCode.BAD_TX);
      }
    } catch (TransactionExpirationException e) {
      logger.warn("{}. trx: {}, peer: {}",
          e.getMessage(), trx.getMessageId(), peer.getInetAddress());
    } catch (Exception e) {
      logger.error("Trx {} from peer {} process failed", trx.getMessageId(), peer.getInetAddress(),
          e);
    }
  }

  class TrxEvent {

    @Getter
    private PeerConnection peer;
    @Getter
    private TransactionMessage msg;
    @Getter
    private long time;

    public TrxEvent(PeerConnection peer, TransactionMessage msg) {
      this.peer = peer;
      this.msg = msg;
      this.time = System.currentTimeMillis();
    }
  }
}
