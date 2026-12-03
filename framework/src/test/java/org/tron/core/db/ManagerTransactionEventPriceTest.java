package org.tron.core.db;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.google.protobuf.ByteString;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.tron.common.logsfilter.EventPluginConfig;
import org.tron.common.logsfilter.EventPluginLoader;
import org.tron.common.logsfilter.TriggerConfig;
import org.tron.common.logsfilter.capsule.TransactionLogTriggerCapsule;
import org.tron.common.logsfilter.capsule.TriggerCapsule;
import org.tron.common.logsfilter.trigger.TransactionLogTrigger;
import org.tron.common.parameter.CommonParameter;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.ReflectUtils;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.ChainBaseManager;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.capsule.TransactionRetCapsule;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.core.store.TransactionRetStore;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.TransactionInfo;
import org.tron.protos.contract.BalanceContract.TransferContract;

public class ManagerTransactionEventPriceTest {

  private final Manager manager = new Manager();
  private final ChainBaseManager chainBaseManager = mock(ChainBaseManager.class);
  private final DynamicPropertiesStore properties = mock(DynamicPropertiesStore.class);
  private final TransactionRetStore receipts = mock(TransactionRetStore.class);

  @Before
  public void setUp() {
    when(chainBaseManager.getDynamicPropertiesStore()).thenReturn(properties);
    when(chainBaseManager.getTransactionRetStore()).thenReturn(receipts);
    ReflectUtils.setFieldValue(manager, "chainBaseManager", chainBaseManager);
    ReflectUtils.setFieldValue(manager, "triggerCapsuleQueue", new LinkedBlockingQueue<>());
    manager.setEventPluginLoaded(true);
  }

  @Test
  public void solidifiedEventsUseEachBlocksPriceAcrossAnEnergyFeeChange() throws Exception {
    BlockCapsule before = addBlock(10, 3_000);
    BlockCapsule atChange = addBlock(11, 6_000);
    BlockCapsule after = addBlock(12, 9_000);
    BlockCapsule head = addBlock(15, 18_000);
    setHeadState(head, 12, 300, "0:100,6000:200,12000:300");
    ReflectUtils.setFieldValue(manager, "lastUsedSolidityNum", 9L);

    emitBlockTriggers(head, 9, 12, true, true);

    assertEquals(Arrays.asList(100L, 100L, 200L), Arrays.asList(
        takeTransactionEvent(before).getEnergyUnitPrice(),
        takeTransactionEvent(atChange).getEnergyUnitPrice(),
        takeTransactionEvent(after).getEnergyUnitPrice()));
    assertTrue(manager.getTriggerCapsuleQueue().isEmpty());
  }

  @Test
  public void liveEventRetainsOldPriceAtTheChangeTimestamp() throws Exception {
    BlockCapsule atChange = addBlock(11, 6_000);
    setHeadState(atChange, 9, 200, "0:100,6000:200");

    emitBlockTriggers(atChange, 9, 9, false, true);

    assertEquals(100L, takeTransactionEvent(atChange).getEnergyUnitPrice());
    assertTrue(manager.getTriggerCapsuleQueue().isEmpty());
  }

  @Test
  public void nonEthCompatibleEventLeavesEnergyUnitPriceUnset() throws Exception {
    BlockCapsule head = addBlock(12, 9_000);
    setHeadState(head, 9, 200, "0:100,6000:200");

    emitBlockTriggers(head, 9, 9, false, false);

    assertEquals(0L, takeTransactionEvent(head).getEnergyUnitPrice());
    assertTrue(manager.getTriggerCapsuleQueue().isEmpty());
  }

  private BlockCapsule addBlock(long number, long timestamp) throws Exception {
    BlockCapsule block = new BlockCapsule(number, Sha256Hash.ZERO_HASH, timestamp,
        ByteString.EMPTY);
    TransferContract transfer = TransferContract.newBuilder().setAmount(number).build();
    TransactionCapsule transaction =
        new TransactionCapsule(transfer, ContractType.TransferContract);
    block.addTransaction(transaction);
    TransactionRetCapsule receipt = new TransactionRetCapsule(block);
    receipt.addTransactionInfo(TransactionInfo.newBuilder()
        .setId(transaction.getTransactionId().getByteString())
        .setBlockNumber(number)
        .setBlockTimeStamp(timestamp)
        .build());
    when(chainBaseManager.getBlockByNum(number)).thenReturn(block);
    when(receipts.getTransactionInfoByBlockNum(ByteArray.fromLong(number))).thenReturn(receipt);
    return block;
  }

  private void setHeadState(BlockCapsule head, long solidified, long fee, String priceHistory) {
    when(chainBaseManager.getHeadBlockTimeStamp()).thenReturn(head.getTimeStamp());
    when(properties.getLatestBlockHeaderTimestamp()).thenReturn(head.getTimeStamp());
    when(properties.getLatestSolidifiedBlockNum()).thenReturn(solidified);
    when(properties.getEnergyFee()).thenReturn(fee);
    when(properties.getEnergyPriceHistory()).thenReturn(priceHistory);
  }

  private void emitBlockTriggers(BlockCapsule head, long oldSolid, long newSolid,
      boolean solidified, boolean ethCompatible) {
    EventPluginLoader loader = new EventPluginLoader();
    TriggerConfig config = new TriggerConfig();
    config.setTriggerName(EventPluginConfig.TRANSACTION_TRIGGER_NAME);
    config.setEnabled(true);
    config.setSolidified(solidified);
    config.setEthCompatible(ethCompatible);
    ReflectUtils.setFieldValue(loader, "useNativeQueue", true);
    ReflectUtils.invokeMethod(loader, "setSingleTriggerConfig",
        new Class<?>[] {TriggerConfig.class}, config);

    CommonParameter defaults = new CommonParameter();
    try (MockedStatic<EventPluginLoader> pluginLoader = mockStatic(EventPluginLoader.class);
        MockedStatic<CommonParameter> parameters = mockStatic(CommonParameter.class)) {
      pluginLoader.when(EventPluginLoader::getInstance).thenReturn(loader);
      parameters.when(CommonParameter::getInstance).thenReturn(defaults);
      manager.blockTrigger(head, oldSolid, newSolid);
    }
  }

  private TransactionLogTrigger takeTransactionEvent(BlockCapsule block) {
    TriggerCapsule capsule = manager.getTriggerCapsuleQueue().poll();
    assertTrue(capsule instanceof TransactionLogTriggerCapsule);
    TransactionLogTrigger event =
        ((TransactionLogTriggerCapsule) capsule).getTransactionLogTrigger();
    assertEquals(block.getTransactions().get(0).getTransactionId().toString(),
        event.getTransactionId());
    assertEquals(block.getTimeStamp(), event.getTimeStamp());
    assertFalse(event.isRemoved());
    return event;
  }
}
