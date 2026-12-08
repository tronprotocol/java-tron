package org.tron.core.db;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tron.common.utils.Commons.adjustAssetBalanceV2;
import static org.tron.common.utils.Commons.adjustTotalShieldedPoolValue;
import static org.tron.common.utils.Commons.getExchangeStoreFinal;
import static org.tron.common.utils.StringUtil.encode58Check;
import static org.tron.protos.Protocol.Transaction.Result.contractResult.SUCCESS;

import com.beust.jcommander.internal.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.extern.slf4j.Slf4j;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.tron.api.GrpcAPI;
import org.tron.common.BaseMethodTest;
import org.tron.common.TestConstants;
import org.tron.common.crypto.ECKey;
import org.tron.common.exit.ExitManager;
import org.tron.common.exit.ExitManagerTestUtil;
import org.tron.common.logsfilter.EventPluginLoader;
import org.tron.common.logsfilter.capsule.BlockFilterCapsule;
import org.tron.common.logsfilter.capsule.BlockLogTriggerCapsule;
import org.tron.common.logsfilter.capsule.LogsFilterCapsule;
import org.tron.common.logsfilter.capsule.TransactionLogTriggerCapsule;
import org.tron.common.logsfilter.capsule.TriggerCapsule;
import org.tron.common.logsfilter.queue.FilterCapsuleQueue;
import org.tron.common.logsfilter.trigger.ContractLogTrigger;
import org.tron.common.parameter.CommonParameter;
import org.tron.common.runtime.RuntimeImpl;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.Commons;
import org.tron.common.utils.JsonUtil;
import org.tron.common.utils.LocalWitnesses;
import org.tron.common.utils.PublicMethod;
import org.tron.common.utils.ReflectUtils;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.StringUtil;
import org.tron.common.utils.Utils;
import org.tron.consensus.base.Param;
import org.tron.consensus.dpos.DposSlot;
import org.tron.core.ChainBaseManager;
import org.tron.core.Constant;
import org.tron.core.Wallet;
import org.tron.core.actuator.WitnessCreateActuator;
import org.tron.core.capsule.AccountCapsule;
import org.tron.core.capsule.AssetIssueCapsule;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.BytesCapsule;
import org.tron.core.capsule.ReceiptCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.capsule.TransactionInfoCapsule;
import org.tron.core.capsule.TransactionResultCapsule;
import org.tron.core.capsule.TransactionRetCapsule;
import org.tron.core.capsule.WitnessCapsule;
import org.tron.core.config.Parameter;
import org.tron.core.config.args.Args;
import org.tron.core.consensus.ConsensusService;
import org.tron.core.db.accountstate.AccountStateEntity;
import org.tron.core.db.accountstate.TrieService;
import org.tron.core.db.accountstate.storetrie.AccountStateStoreTrie;
import org.tron.core.exception.AccountResourceInsufficientException;
import org.tron.core.exception.BadBlockException;
import org.tron.core.exception.BadItemException;
import org.tron.core.exception.BadNumberBlockException;
import org.tron.core.exception.BalanceInsufficientException;
import org.tron.core.exception.ContractExeException;
import org.tron.core.exception.ContractValidateException;
import org.tron.core.exception.DupTransactionException;
import org.tron.core.exception.EventBloomException;
import org.tron.core.exception.HeaderNotFound;
import org.tron.core.exception.ItemNotFoundException;
import org.tron.core.exception.NonCommonBlockException;
import org.tron.core.exception.ReceiptCheckErrException;
import org.tron.core.exception.TaposException;
import org.tron.core.exception.TooBigTransactionException;
import org.tron.core.exception.TooBigTransactionResultException;
import org.tron.core.exception.TransactionExpirationException;
import org.tron.core.exception.TronError;
import org.tron.core.exception.UnLinkedBlockException;
import org.tron.core.exception.VMIllegalException;
import org.tron.core.exception.ValidateScheduleException;
import org.tron.core.exception.ValidateSignatureException;
import org.tron.core.exception.ZksnarkException;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.store.AccountStore;
import org.tron.core.store.CodeStore;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.core.store.ExchangeStore;
import org.tron.core.store.ExchangeV2Store;
import org.tron.core.store.IncrementalMerkleTreeStore;
import org.tron.core.store.StoreFactory;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.Account;
import org.tron.protos.Protocol.AccountType;
import org.tron.protos.Protocol.Block;
import org.tron.protos.Protocol.PQAuthSig;
import org.tron.protos.Protocol.PQScheme;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.contract.AccountContract;
import org.tron.protos.contract.AssetIssueContractOuterClass;
import org.tron.protos.contract.BalanceContract.TransferContract;
import org.tron.protos.contract.ExchangeContract.ExchangeTransactionContract;
import org.tron.protos.contract.ShieldContract;
import org.tron.protos.contract.WitnessContract.WitnessCreateContract;


@Slf4j
public class ManagerTest extends BaseMethodTest {

  private static final int SHIELDED_TRANS_IN_BLOCK_COUNTS = 1;
  private static ChainBaseManager chainManager;
  private static ConsensusService consensusService;
  private static DposSlot dposSlot;
  private static BlockCapsule blockCapsule2;
  private static AtomicInteger port = new AtomicInteger(0);
  private final BlockGenerate blockGenerate = new BlockGenerate();
  private static String accountAddress =
      Wallet.getAddressPreFixString() + "548794500882809695a8a687866e76d4271a1abc";
  private final String privateKey = PublicMethod.getRandomPrivateKey();
  private LocalWitnesses localWitnesses;

  @Override
  protected void afterInit() {
    Args.getInstance().setNodeListenPort(10000 + port.incrementAndGet());
    BlockGenerate.setManager(dbManager);
    dposSlot = context.getBean(DposSlot.class);
    consensusService = context.getBean(ConsensusService.class);
    consensusService.start();
    chainManager = dbManager.getChainBaseManager();

    localWitnesses = new LocalWitnesses();
    localWitnesses.setPrivateKeys(Arrays.asList(privateKey));
    localWitnesses.initWitnessAccountAddress(null);
    Args.setLocalWitnesses(localWitnesses);

    blockCapsule2 =
        new BlockCapsule(
            1,
            Sha256Hash.wrap(ByteString.copyFrom(
                ByteArray.fromHexString(
                    "0304f784e4e7bae517bcab94c3e0c9214fb4ac7ff9d7d5a937d1f40031f87b81"))),
            0,
            ByteString.copyFrom(
                ECKey.fromPrivate(
                    ByteArray.fromHexString(
                        Args.getLocalWitnesses().getPrivateKey()))
                    .getAddress()));
    blockCapsule2.setMerkleRoot();
    blockCapsule2.sign(
        ByteArray.fromHexString(Args.getLocalWitnesses().getPrivateKey()));
    Assert.assertTrue(dbManager.getMaxFlushCount() == 200);

    byte[] address = PublicMethod.getAddressByteByPrivateKey(privateKey);
    ByteString addressByte = ByteString.copyFrom(address);
    WitnessCapsule witnessCapsule = new WitnessCapsule(addressByte);
    chainManager.getWitnessStore().put(addressByte.toByteArray(), witnessCapsule);
    chainManager.addWitness(addressByte);

    AccountCapsule accountCapsule =
            new AccountCapsule(Protocol.Account.newBuilder().setAddress(addressByte).build());
    chainManager.getAccountStore().put(addressByte.toByteArray(), accountCapsule);
  }


  @Test
  public void updateRecentTransaction() throws Exception {
    TransferContract tc =
            TransferContract.newBuilder()
                    .setAmount(10)
                    .setOwnerAddress(ByteString.copyFromUtf8("aaa"))
                    .setToAddress(ByteString.copyFromUtf8("bbb"))
                    .build();
    TransactionCapsule trx = new TransactionCapsule(tc, ContractType.TransferContract);
    BlockCapsule b = new BlockCapsule(1, chainManager.getGenesisBlockId(),
            0, ByteString.copyFrom(new byte[64]));
    b.addTransaction(trx);
    dbManager.updateRecentTransaction(b);
    try {
      dbManager.consumeBandwidth(trx, new TransactionTrace(trx, StoreFactory.getInstance(),
          new RuntimeImpl()));
    } catch (Exception e) {
      Assert.assertTrue(e instanceof ContractValidateException);
    }
    dbManager.consumeMemoFee(trx, new TransactionTrace(trx, StoreFactory.getInstance(),
        new RuntimeImpl()));
    Assert.assertTrue(dbManager.getTxListFromPending().isEmpty());
    Assert.assertNull(dbManager.getTxFromPending(trx.getTransactionId().toString()));
    Assert.assertEquals(0, dbManager.getPendingSize());
    Assert.assertEquals(1, chainManager.getRecentTransactionStore().size());
    byte[] key = ByteArray.subArray(ByteArray.fromLong(1), 6, 8);
    byte[] value = chainManager.getRecentTransactionStore().get(key).getData();
    RecentTransactionItem item = JsonUtil.json2Obj(new String(value), RecentTransactionItem.class);
    Assert.assertEquals(1, item.getNum());
    Assert.assertEquals(1, item.getTransactionIds().size());
    Assert.assertEquals(trx.getTransactionId().toString(), item.getTransactionIds().get(0));
  }

  @Test
  public void setBlockReference()
      throws ContractExeException, UnLinkedBlockException, ValidateScheduleException,
      BadBlockException, ContractValidateException, ValidateSignatureException,
      AccountResourceInsufficientException, TransactionExpirationException,
      TooBigTransactionException, DupTransactionException, TaposException, BadNumberBlockException,
      NonCommonBlockException, ReceiptCheckErrException, VMIllegalException,
      TooBigTransactionResultException, ZksnarkException, EventBloomException {

    BlockCapsule blockCapsule =
        new BlockCapsule(
            1,
            Sha256Hash.wrap(chainManager.getGenesisBlockId().getByteString()),
            1,
            ByteString.copyFrom(
                ECKey.fromPrivate(
                    ByteArray.fromHexString(
                        Args.getLocalWitnesses().getPrivateKey()))
                    .getAddress()));
    blockCapsule.setMerkleRoot();
    blockCapsule.sign(
        ByteArray.fromHexString(Args.getLocalWitnesses().getPrivateKey()));

    TransferContract tc =
        TransferContract.newBuilder()
            .setAmount(10)
            .setOwnerAddress(ByteString.copyFromUtf8("aaa"))
            .setToAddress(ByteString.copyFromUtf8("bbb"))
            .build();
    TransactionCapsule trx = new TransactionCapsule(tc, ContractType.TransferContract);

    if (chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() == 0) {
      dbManager.pushBlock(blockCapsule);
      Assert.assertEquals(1,
          chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber());
      chainManager.setBlockReference(trx);
      Assert.assertEquals(1,
          ByteArray.toInt(trx.getInstance().getRawData().getRefBlockBytes().toByteArray()));
    }

    while (chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() > 0) {
      dbManager.eraseBlock();
    }

    dbManager.pushBlock(blockCapsule);
    Assert.assertEquals(1,
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber());
    chainManager.setBlockReference(trx);
    Assert.assertEquals(1,
        ByteArray.toInt(trx.getInstance().getRawData().getRefBlockBytes().toByteArray()));
  }

  @Test
  public void pushBlock() {
    boolean isUnlinked = false;
    try {
      dbManager.pushBlock(blockCapsule2);
    } catch (UnLinkedBlockException e) {
      isUnlinked = true;
    } catch (Exception e) {
      Assert.assertTrue("pushBlock is error", false);
    }
    TrieService trieService = context.getBean(TrieService.class);
    Assert.assertTrue(trieService.getFullAccountStateRootHash().length > 0);
    Assert.assertTrue(trieService.getSolidityAccountStateRootHash().length > 0);

    if (isUnlinked) {
      Assert.assertEquals("getBlockIdByNum is error",
          0, chainManager.getHeadBlockNum());
    } else {
      try {
        Assert.assertEquals(
            "getBlockIdByNum is error",
            blockCapsule2.getBlockId().toString(),
            chainManager.getBlockIdByNum(1).toString());
      } catch (ItemNotFoundException e) {
        e.printStackTrace();
      }
    }

    Assert.assertThrows(ItemNotFoundException.class,
        () -> chainManager.getBlockIdByNum(-1));
    try {
      dbManager.getBlockChainHashesOnFork(blockCapsule2.getBlockId());
    } catch (Exception e) {
      Assert.assertTrue(e instanceof NonCommonBlockException);
    }
    Assert.assertTrue("hasBlocks is error", chainManager.hasBlocks());
  }

  @Test
  public void transactionTest() {
    TransactionCapsule trans0 = new TransactionCapsule(Transaction.newBuilder()
            .setRawData(Transaction.raw.newBuilder().setData(ByteString.copyFrom(
                    new byte[Parameter.ChainConstant.BLOCK_SIZE + Constant.ONE_THOUSAND]))).build(),
            ContractType.ShieldedTransferContract);
    ShieldContract.ShieldedTransferContract trx1 = ShieldContract.ShieldedTransferContract
            .newBuilder()
            .setFromAmount(10)
            .setToAmount(10)
            .build();
    TransactionCapsule trans = new TransactionCapsule(trx1, ContractType.ShieldedTransferContract);
    try {
      dbManager.pushTransaction(trans0);
      dbManager.pushTransaction(trans);
    } catch (Exception e) {
      Assert.assertTrue(e instanceof ContractValidateException);
    }
    dbManager.rePush(trans0);
    ReflectUtils.invokeMethod(dbManager,"filterOwnerAddress",
        new Class[]{trans.getClass(), Set.class},trans, Sets.newHashSet());
    Assert.assertNotNull(dbManager.getTxListFromPending());

    try {
      dbManager.validateTapos(trans);
    } catch (Exception e) {
      Assert.assertTrue(e instanceof TaposException);
    }
  }

  @Test
  public void GetterInstanceTest() {

    Assert.assertTrue(chainManager.getTransactionStore() instanceof TransactionStore);
    Assert.assertTrue(chainManager.getDynamicPropertiesStore() instanceof DynamicPropertiesStore);
    Assert.assertTrue(chainManager.getMerkleTreeStore() instanceof IncrementalMerkleTreeStore);
    Assert.assertTrue(chainManager.getBlockIndexStore() instanceof BlockIndexStore);
    Assert.assertTrue(chainManager.getCodeStore() instanceof CodeStore);
    Assert.assertTrue(chainManager.getCodeStore() instanceof CodeStore);
    Assert.assertTrue(chainManager.getBlockIndexStore() instanceof BlockIndexStore);
    Assert.assertTrue(chainManager.getExchangeV2Store() instanceof ExchangeV2Store);
    Assert.assertTrue(chainManager.getExchangeStore() instanceof ExchangeStore);
    chainManager.getDynamicPropertiesStore().saveAllowSameTokenName(0);
    Assert.assertTrue(getExchangeStoreFinal(chainManager.getDynamicPropertiesStore(),
        chainManager.getExchangeStore(),
        chainManager.getExchangeV2Store()) instanceof ExchangeStore);
    chainManager.getDynamicPropertiesStore().saveAllowSameTokenName(1);
    Assert.assertTrue(getExchangeStoreFinal(chainManager.getDynamicPropertiesStore(),
        chainManager.getExchangeStore(),
        chainManager.getExchangeV2Store()) instanceof ExchangeV2Store);

  }

  @Test
  public void entityTest() {
    AccountStateStoreTrie trie = context.getBean(AccountStateStoreTrie.class);
    Assert.assertNull(trie.getAccount("".getBytes()));
    Assert.assertNull(trie.getAccount("".getBytes(), "".getBytes()));
    Assert.assertNull(trie.getSolidityAccount("".getBytes()));
    Assert.assertTrue(trie.isEmpty());
    AccountStateEntity entity = new AccountStateEntity();
    AccountStateEntity parsedEntity = AccountStateEntity.parse("".getBytes());
    Assert.assertNotNull(parsedEntity);
    Assert.assertNotNull(parsedEntity.getAccount());
    Assert.assertNotNull(org.tron.core.db.api.pojo.Account.of());
    Assert.assertNotNull(org.tron.core.db.api.pojo.AssetIssue.of());
    Assert.assertNotNull(org.tron.core.db.api.pojo.Block.of());
    Assert.assertNotNull(org.tron.core.db.api.pojo.Transaction.of());

  }

  @Test
  public void getHeadTest() {
    try {
      BlockCapsule head = chainManager.getHead();
      Assert.assertTrue(head instanceof BlockCapsule);  // successfully
    } catch (HeaderNotFound e) {
      Assert.assertFalse(e instanceof HeaderNotFound);
    }

    chainManager.getBlockStore().reset();

    try {
      chainManager.getHead();
      Assert.assertTrue(false);
    } catch (HeaderNotFound e) {
      logger.info(e.getMessage());
      Assert.assertTrue(e instanceof HeaderNotFound);
    }
  }

  @Test
  public void adjustBalanceTest() {

    byte[] ownerAddress = accountAddress.getBytes();
    AccountCapsule account =
        new AccountCapsule(Account.newBuilder()
            .setAddress(ByteString.copyFrom(accountAddress.getBytes()))
            .setBalance(10)
            .setAccountName(ByteString.copyFrom("test".getBytes()))
            .build());
    chainManager.getAccountStore().put(account.createDbKey(), account);
    try {
      adjustBalance(chainManager.getAccountStore(), accountAddress.getBytes(), 0);
      AccountCapsule copyAccount = chainManager.getAccountStore().get(ownerAddress);
      Assert.assertEquals(copyAccount.getBalance(), account.getBalance());
      Assert.assertEquals(copyAccount.getAccountName(), account.getAccountName());
    } catch (BalanceInsufficientException e) {
      Assert.assertFalse(e instanceof BalanceInsufficientException);
    }

    account.setBalance(30);
    chainManager.getAccountStore().put(account.createDbKey(), account); // update balance
    try {
      adjustBalance(chainManager.getAccountStore(), accountAddress.getBytes(), -40);
      Assert.assertTrue(false);
    } catch (BalanceInsufficientException e) {
      Assert.assertEquals(
          StringUtil.createReadableString(account.createDbKey()) + " insufficient balance"
                  + ", balance: " + account.getBalance() + ", amount: " + 40,
          e.getMessage());
    }

    account.setBalance(30);
    chainManager.getAccountStore().put(account.createDbKey(), account); // update balance
    try {
      adjustBalance(chainManager.getAccountStore(), accountAddress.getBytes(), -10);
      AccountCapsule copyAccount = chainManager.getAccountStore().get(ownerAddress);
      Assert.assertEquals(copyAccount.getBalance(), account.getBalance() - 10);
      Assert.assertEquals(copyAccount.getAccountName(), account.getAccountName());
    } catch (BalanceInsufficientException e) {
      Assert.assertFalse(e instanceof BalanceInsufficientException);
    }

    account.setBalance(30);
    chainManager.getAccountStore().put(account.createDbKey(), account); // update balance
    try {
      adjustBalance(chainManager.getAccountStore(), accountAddress.getBytes(), 10);
      AccountCapsule copyAccount = chainManager.getAccountStore().get(ownerAddress);
      Assert.assertEquals(copyAccount.getBalance(), account.getBalance() + 10);
      Assert.assertEquals(copyAccount.getAccountName(), account.getAccountName());
    } catch (BalanceInsufficientException e) {
      Assert.assertFalse(e instanceof BalanceInsufficientException);
    }

  }

  @Test
  public void adjustAssetBalanceV2Test() {
    String assetID = "asset1";
    byte[] ownerAddress = accountAddress.getBytes();
    AccountCapsule account =
        new AccountCapsule(Account.newBuilder()
            .setAddress(ByteString.copyFrom(accountAddress.getBytes()))
            .setBalance(10)
            .setAccountName(ByteString.copyFrom("test".getBytes()))
            .build());
    chainManager.getAccountStore().put(account.createDbKey(), account);

    String tokenId = "test1234";
    AssetIssueCapsule assetIssue = new AssetIssueCapsule(
        AssetIssueContractOuterClass.AssetIssueContract.newBuilder()
            .setId(tokenId)
            .setOwnerAddress(ByteString.copyFrom(accountAddress.getBytes()))
            .setAbbr(ByteString.copyFrom(accountAddress.getBytes()))
            .build());
    chainManager.getAssetIssueStore().put(assetID.getBytes(), assetIssue);
    try {
      adjustAssetBalanceV2(accountAddress.getBytes(), assetID, -20,
          chainManager.getAccountStore(), chainManager.getAssetIssueStore(),
          chainManager.getDynamicPropertiesStore());
      Assert.assertTrue(false);
    } catch (BalanceInsufficientException e) {
      Assert.assertTrue(e instanceof BalanceInsufficientException);
      Assert.assertEquals(
          "reduceAssetAmount failed! account: " + encode58Check(account.createDbKey()),
              e.getMessage());
    }

    account.setBalance(30);
    chainManager.getAccountStore().put(account.createDbKey(), account); // update balance

    try {
      adjustAssetBalanceV2(accountAddress.getBytes(), assetID, 10,
          chainManager.getAccountStore(), chainManager.getAssetIssueStore(),
          chainManager.getDynamicPropertiesStore());
      AccountCapsule copyAccount = chainManager.getAccountStore().get(ownerAddress);
      Assert.assertEquals(copyAccount.getAssetMapForTest().size(), 1);
      copyAccount.getAssetMapForTest().forEach((k, v) -> {
        Assert.assertEquals(k, assetID);
        Assert.assertEquals(v.compareTo(10L), 0);
      });
      Assert.assertEquals(copyAccount.getBalance(), account.getBalance());
    } catch (BalanceInsufficientException e) {
      Assert.assertFalse(e instanceof BalanceInsufficientException);
    }

  }

  @Test
  public void pushPrevalidatedBlockDoesNotRepeatMerkleValidation() throws Exception {
    byte[] witnessKey = ByteArray.fromHexString(Args.getLocalWitnesses().getPrivateKey());
    BlockCapsule block = new BlockCapsule(1, chainManager.getGenesisBlockId(), 1,
        ByteString.copyFrom(ECKey.fromPrivate(witnessKey).getAddress()));
    block.setMerkleRoot();
    block.sign(witnessKey);
    BlockCapsule received = spy(block);

    context.getBean(TronNetDelegate.class).validBlock(received);
    dbManager.pushBlock(received);

    Assert.assertEquals(received.getBlockId(), chainManager.getHeadBlockId());
    Assert.assertEquals(received.getInstance(),
        chainManager.getBlockStore().get(received.getBlockId().getBytes()).getInstance());
    verify(received, times(1)).validateMerkleRoot();
  }

  @Test
  public void adjustTotalShieldPoolValueTest() {
    long valueBalance = chainManager.getDynamicPropertiesStore().getTotalShieldedPoolValue() + 1;
    try {
      adjustTotalShieldedPoolValue(valueBalance, chainManager.getDynamicPropertiesStore());
      Assert.assertTrue(false);
    } catch (BalanceInsufficientException e) {
      Assert.assertTrue(e instanceof BalanceInsufficientException);
      Assert.assertEquals("total shielded pool value can not below 0, actual: -1", e.getMessage());
    }

    long beforeTotalShieldValue = chainManager.getDynamicPropertiesStore()
        .getTotalShieldedPoolValue();
    valueBalance = beforeTotalShieldValue - 1;
    try {
      adjustTotalShieldedPoolValue(valueBalance, chainManager.getDynamicPropertiesStore());
      long expectValue = beforeTotalShieldValue - valueBalance;
      Assert.assertEquals(chainManager.getDynamicPropertiesStore().getTotalShieldedPoolValue(),
          expectValue);
    } catch (BalanceInsufficientException e) {
      Assert.assertFalse(e instanceof BalanceInsufficientException);
    }

  }

  @Test
  public void pushBlockTooMuchShieldedTransactions() {
    ShieldContract.ShieldedTransferContract trx1 = ShieldContract.ShieldedTransferContract
        .newBuilder()
        .setFromAmount(10)
        .setToAmount(10)
        .build();
    ShieldContract.ShieldedTransferContract trx2 = ShieldContract.ShieldedTransferContract
        .newBuilder()
        .setFromAmount(20)
        .setToAmount(20)
        .build();
    TransactionCapsule trans1 = new TransactionCapsule(trx1, ContractType.ShieldedTransferContract);
    TransactionCapsule trans2 = new TransactionCapsule(trx2, ContractType.ShieldedTransferContract);
    blockCapsule2.addTransaction(trans1);  // addShield transaction
    blockCapsule2.addTransaction(trans2);  //  add Shield transaction
    blockCapsule2.setMerkleRoot();
    blockCapsule2.sign(ByteArray.fromHexString(Args.getLocalWitnesses()
        .getPrivateKey()));
    try {
      dbManager.pushBlock(blockCapsule2);
      Assert.assertTrue(false);
    } catch (BadBlockException e) {
      Assert.assertTrue(e instanceof BadBlockException);
      Assert.assertEquals("num: " + blockCapsule2.getNum()
                      + ", shielded transaction count > " + SHIELDED_TRANS_IN_BLOCK_COUNTS,
          e.getMessage());
    } catch (Exception e) {
      Assert.assertFalse(e instanceof Exception);
    }
  }

  @Test
  public void pushSwitchFork()
      throws UnLinkedBlockException, NonCommonBlockException, ContractValidateException,
      ValidateScheduleException, ZksnarkException, BadBlockException, VMIllegalException,
      BadNumberBlockException, DupTransactionException, ContractExeException,
      ValidateSignatureException, TooBigTransactionResultException, TransactionExpirationException,
      TaposException, ReceiptCheckErrException, TooBigTransactionException,
      AccountResourceInsufficientException, EventBloomException {

    String key = PublicMethod.getRandomPrivateKey();
    String key2 = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();

    ByteString addressByte = ByteString.copyFrom(address);
    AccountCapsule accountCapsule =
            new AccountCapsule(Protocol.Account.newBuilder()
                    .setAddress(addressByte).build());
    chainManager.getAccountStore()
            .put(addressByte.toByteArray(), accountCapsule);

    WitnessCapsule sr1 = new WitnessCapsule(
        ByteString.copyFrom(address), "www.tron.net/first");
    sr1.setVoteCount(1000000000L);


    byte[] privateKey2 = ByteArray.fromHexString(key2);
    final ECKey ecKey2 = ECKey.fromPrivate(privateKey2);
    byte[] address2 = ecKey2.getAddress();
    WitnessCapsule sr2 = new WitnessCapsule(
        ByteString.copyFrom(address2), "www.tron.net/second");
    sr2.setVoteCount(100000L);
    chainManager.getWitnessStore().put(address, sr1);
    WitnessCapsule witnessCapsule = new WitnessCapsule(ByteString.copyFrom(address));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(address));
    List<WitnessCapsule> witnessStandby1 = chainManager.getWitnessStore().getWitnessStandby(
        chainManager.getDynamicPropertiesStore().allowWitnessSortOptimization());
    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947843L, privateKey);
    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> addressToProvateKeys = addTestWitnessAndAccount();
    addressToProvateKeys.put(ByteString.copyFrom(address), key);

    long num = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();
    ByteString latestHeadHash =
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash().getByteString();
    BlockCapsule blockCapsule1 =
        createTestBlockCapsule(
            1533529947843L + 3000,
            num + 1,
            latestHeadHash,
            addressToProvateKeys);

    dbManager.pushBlock(blockCapsule1);

    BlockCapsule blockCapsule2 =
        createTestBlockCapsule(
            1533529947843L + 6000,
            num + 2,
            blockCapsule1.getBlockId().getByteString(),
            addressToProvateKeys);

    chainManager.getDynamicPropertiesStore()
        .saveLatestBlockHeaderHash(latestHeadHash);  // change lastest block head

    try {
      dbManager.pushBlock(blockCapsule2);
      Assert.assertTrue(false);
    } catch (BadBlockException e) {
      Assert.assertFalse(e instanceof BadBlockException);
    } catch (Exception e) {
      Assert.assertTrue(e instanceof Exception);
    }
    chainManager.getWitnessStore().put(address, sr2);
    List<WitnessCapsule> witnessStandby2 = chainManager.getWitnessStore().getWitnessStandby(
        chainManager.getDynamicPropertiesStore().allowWitnessSortOptimization());
    Assert.assertNotEquals(witnessStandby1, witnessStandby2);
  }


  public void updateWits() {
    int sizePrv = chainManager.getWitnessScheduleStore().getActiveWitnesses().size();
    chainManager
        .getWitnessScheduleStore().getActiveWitnesses()
        .forEach(
            witnessAddress -> {
              logger.info(
                  "witness address is {}",
                  ByteArray.toHexString(witnessAddress.toByteArray()));
            });
    logger.info("------------");
    WitnessCapsule witnessCapsulef =
        new WitnessCapsule(
            ByteString.copyFrom(ByteArray.fromHexString("0x0011")), "www.tron.net/first");
    witnessCapsulef.setIsJobs(true);
    WitnessCapsule witnessCapsules =
        new WitnessCapsule(
            ByteString.copyFrom(ByteArray.fromHexString("0x0012")),
            "www.tron.net/second");
    witnessCapsules.setIsJobs(true);
    WitnessCapsule witnessCapsulet =
        new WitnessCapsule(
            ByteString.copyFrom(ByteArray.fromHexString("0x0013")), "www.tron.net/three");
    witnessCapsulet.setIsJobs(false);

    chainManager
        .getWitnessScheduleStore().getActiveWitnesses()
        .forEach(
            witnessAddress -> {
              logger.info(
                  "witness address is {}",
                  ByteArray.toHexString(witnessAddress.toByteArray()));
            });
    logger.info("---------");
    chainManager.getWitnessStore().put(witnessCapsulef.getAddress().toByteArray(), witnessCapsulef);
    chainManager.getWitnessStore().put(witnessCapsules.getAddress().toByteArray(), witnessCapsules);
    chainManager.getWitnessStore().put(witnessCapsulet.getAddress().toByteArray(), witnessCapsulet);
    chainManager
        .getWitnesses()
        .forEach(
            witnessAddress -> {
              logger.info(
                  "witness address is {}",
                  ByteArray.toHexString(witnessAddress.toByteArray()));
            });
    int sizeTis = chainManager.getWitnesses().size();
    Assert.assertEquals("update add witness size is ",
        2, sizeTis - sizePrv);
  }

  @Test
  public void fork()
      throws ValidateSignatureException, ContractValidateException, ContractExeException,
      UnLinkedBlockException, ValidateScheduleException, BadItemException,
      ItemNotFoundException, HeaderNotFound, AccountResourceInsufficientException,
      TransactionExpirationException, TooBigTransactionException, DupTransactionException,
      BadBlockException, TaposException, BadNumberBlockException, NonCommonBlockException,
      ReceiptCheckErrException, VMIllegalException, TooBigTransactionResultException,
      ZksnarkException, EventBloomException {
    Args.setParam(new String[]{}, TestConstants.TEST_CONF);
    long size = chainManager.getBlockStore().size();
    //  System.out.print("block store size:" + size + "\n");
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();

    ByteString addressByte = ByteString.copyFrom(address);
    AccountCapsule accountCapsule =
            new AccountCapsule(Protocol.Account.newBuilder()
                    .setAddress(addressByte).build());
    chainManager.getAccountStore()
            .put(addressByte.toByteArray(), accountCapsule);


    WitnessCapsule witnessCapsule = new WitnessCapsule(ByteString.copyFrom(address));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(address));
    chainManager.getWitnessStore().put(address, witnessCapsule);

    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947000L, privateKey);

    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> addressToProvateKeys = addTestWitnessAndAccount();
    addressToProvateKeys.put(ByteString.copyFrom(address), key);

    long num = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();
    BlockCapsule blockCapsule0 =
        createTestBlockCapsule(
            1533529947000L + 3000,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    BlockCapsule blockCapsule1 =
        createTestBlockCapsule(
            1533529947000L + 3000,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    dbManager.pushBlock(blockCapsule0);
    dbManager.pushBlock(blockCapsule1);

    BlockCapsule blockCapsule2 =
        createTestBlockCapsule(
            1533529947000L + 6000,
            num + 2, blockCapsule1.getBlockId().getByteString(), addressToProvateKeys);

    dbManager.pushBlock(blockCapsule2);

    Assert.assertNotNull(chainManager.getBlockStore().get(blockCapsule1.getBlockId().getBytes()));
    Assert.assertNotNull(chainManager.getBlockStore().get(blockCapsule2.getBlockId().getBytes()));

    Assert.assertEquals(
        chainManager.getBlockStore().get(blockCapsule2.getBlockId().getBytes()).getParentHash(),
        blockCapsule1.getBlockId());

    Assert.assertEquals(chainManager.getBlockStore().size(), size + 3);

    Assert.assertEquals(
        chainManager.getBlockIdByNum(chainManager.getHead().getNum() - 1),
        blockCapsule1.getBlockId());
    Assert.assertEquals(
        chainManager.getBlockIdByNum(chainManager.getHead().getNum() - 2),
        blockCapsule1.getParentHash());

    Assert.assertEquals(
        blockCapsule2.getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertEquals(
        chainManager.getHead().getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());

    dbManager.getDynamicPropertiesStore().saveConsensusLogicOptimization(1);
    BlockCapsule blockCapsule3 =
        createTestBlockCapsule2(1533529947000L + 9000,
            num + 3, blockCapsule2.getBlockId().getByteString(), addressToProvateKeys);

    assertThrows(BadBlockException.class, () -> dbManager.pushBlock(blockCapsule3));
  }

  private Transaction buildTransaction(com.google.protobuf.Message message,
                                       ContractType contractType) {
    Transaction.raw.Builder rawBuilder = Transaction.raw.newBuilder().addContract(
        Transaction.Contract.newBuilder().setType(contractType).setParameter(
            (message instanceof Any ? (Any) message : Any.pack(message))).build());
    Transaction.Builder transactionBuilder = Transaction.newBuilder().setRawData(rawBuilder)
        .addRet(Transaction.Result.newBuilder().setContractRet(SUCCESS).build())
        .addRet(Transaction.Result.newBuilder().setContractRet(SUCCESS).build());
    return transactionBuilder.build();
  }

  @Test
  public void getVerifyTxsTest() {
    TransferContract c1 = TransferContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom("f1".getBytes()))
            .setAmount(1).build();

    TransferContract c2 = TransferContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom("f1".getBytes()))
            .setAmount(2).build();

    AccountContract.AccountPermissionUpdateContract c3 =
            AccountContract.AccountPermissionUpdateContract.newBuilder()
                    .setOwnerAddress(ByteString.copyFrom("f1".getBytes())).build();

    TransactionCapsule t1 = new TransactionCapsule(c1, ContractType.TransferContract);
    TransactionCapsule t2 = new TransactionCapsule(c2, ContractType.TransferContract);
    TransactionCapsule t3 =
            new TransactionCapsule(c3, ContractType.AccountPermissionUpdateContract);

    List<Transaction> list = new ArrayList<>();

    list.add(t1.getInstance());
    BlockCapsule capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);
    List<TransactionCapsule> txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 1);

    t1.setVerified(true);
    dbManager.getPendingTransactions().add(t1);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 0);

    t1.setVerified(false);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 1);
    t1.setVerified(true);

    list.add(t2.getInstance());
    capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 1);

    dbManager.getPendingTransactions().add(t3);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 2);

    dbManager.getPendingTransactions().clear();
    capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);
    t2.setVerified(true);
    dbManager.getPendingTransactions().add(t1);
    dbManager.getPendingTransactions().add(t2);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 0);

    dbManager.getPendingTransactions().clear();
    Transaction t1Bak = t1.getInstance().toBuilder()
        .addSignature(ByteString.copyFrom("a".getBytes())).build();
    dbManager.getPendingTransactions().add(new TransactionCapsule(t1Bak));
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(t1.getTransactionId(), new TransactionCapsule(t1Bak).getTransactionId());
    Assert.assertEquals(txs.size(), 2);

    dbManager.getPendingTransactions().clear();
    list.clear();
    list.add(t1Bak);
    capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);

    Transaction t2Bak = t1.getInstance().toBuilder()
        .addSignature(ByteString.copyFrom("a".getBytes()))
        .addSignature(ByteString.copyFrom("b".getBytes())).build();
    Assert.assertEquals(new TransactionCapsule(t1Bak).getTransactionId(),
        new TransactionCapsule(t2Bak).getTransactionId());
    dbManager.getPendingTransactions().add(new TransactionCapsule(t2Bak));
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(txs.size(), 1);
  }

  @Test
  public void getVerifyTxsDoesNotSkipForgedPqAuthSig() {
    // A PQ transaction's txid hashes raw_data only, so a block tx that keeps the
    // same raw_data but swaps in a different/forged pq_auth_sig shares the txid of
    // a valid tx in the pending pool. The verify-cache must NOT mark it verified:
    // otherwise nodes holding the valid tx skip PQ verification and accept a block
    // that nodes without it reject -> consensus fork.
    TransferContract c = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom("pq".getBytes()))
        .setAmount(11).build();
    TransactionCapsule base = new TransactionCapsule(c, ContractType.TransferContract);

    PQAuthSig pqValid = PQAuthSig.newBuilder()
        .setScheme(PQScheme.FN_DSA_512)
        .setSignature(ByteString.copyFrom("valid-pq-sig".getBytes())).build();
    PQAuthSig pqForged = PQAuthSig.newBuilder()
        .setScheme(PQScheme.FN_DSA_512)
        .setSignature(ByteString.copyFrom("forged-pq-sig".getBytes())).build();

    Transaction pendingTx = base.getInstance().toBuilder().addPqAuthSig(pqValid).build();
    Transaction blockTx = base.getInstance().toBuilder().addPqAuthSig(pqForged).build();

    // Same txid (raw_data identical), different pq_auth_sig.
    Assert.assertEquals(new TransactionCapsule(pendingTx).getTransactionId(),
        new TransactionCapsule(blockTx).getTransactionId());

    // Forged pq_auth_sig must force re-verification (NOT cached).
    List<Transaction> list = new ArrayList<>();
    list.add(blockTx);
    BlockCapsule capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);
    dbManager.getPendingTransactions().clear();
    TransactionCapsule verifiedPending = new TransactionCapsule(pendingTx);
    verifiedPending.setVerified(true);
    dbManager.getPendingTransactions().add(verifiedPending);
    List<TransactionCapsule> txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(1, txs.size());

    // Control: identical pq_auth_sig is safe to reuse from cache.
    list.clear();
    list.add(pendingTx);
    capsule = new BlockCapsule(0, ByteString.EMPTY, 0, list);
    txs = dbManager.getVerifyTxs(capsule);
    Assert.assertEquals(0, txs.size());

    dbManager.getPendingTransactions().clear();
  }

  @Test
  public void isSameSigComparesBothSignatureChannels() throws Exception {
    Method isSameSig = Manager.class.getDeclaredMethod("isSameSig",
        TransactionCapsule.class, TransactionCapsule.class);
    isSameSig.setAccessible(true);

    TransferContract c = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom("ss".getBytes())).setAmount(3).build();
    Transaction base = new TransactionCapsule(c, ContractType.TransferContract).getInstance();

    ByteString ecdsa = ByteString.copyFrom("ecdsa-sig".getBytes());
    PQAuthSig pqA = PQAuthSig.newBuilder().setScheme(PQScheme.FN_DSA_512)
        .setSignature(ByteString.copyFrom("pq-A".getBytes())).build();
    PQAuthSig pqB = PQAuthSig.newBuilder().setScheme(PQScheme.FN_DSA_512)
        .setSignature(ByteString.copyFrom("pq-B".getBytes())).build();

    TransactionCapsule a = new TransactionCapsule(
        base.toBuilder().addSignature(ecdsa).addPqAuthSig(pqA).build());
    TransactionCapsule identical = new TransactionCapsule(
        base.toBuilder().addSignature(ecdsa).addPqAuthSig(pqA).build());
    TransactionCapsule diffPq = new TransactionCapsule(
        base.toBuilder().addSignature(ecdsa).addPqAuthSig(pqB).build());
    TransactionCapsule diffEcdsa = new TransactionCapsule(
        base.toBuilder().addSignature(ByteString.copyFrom("other".getBytes()))
            .addPqAuthSig(pqA).build());
    TransactionCapsule noPq = new TransactionCapsule(base.toBuilder().addSignature(ecdsa).build());

    // Null handling.
    Assert.assertFalse((Boolean) isSameSig.invoke(dbManager, null, a));
    Assert.assertFalse((Boolean) isSameSig.invoke(dbManager, a, null));
    // Identical ECDSA + identical pq_auth_sig -> same (cache reuse is safe).
    Assert.assertTrue((Boolean) isSameSig.invoke(dbManager, a, identical));
    // Same ECDSA but a different pq_auth_sig -> NOT same (the fork fix).
    Assert.assertFalse((Boolean) isSameSig.invoke(dbManager, a, diffPq));
    // Different ECDSA -> not same.
    Assert.assertFalse((Boolean) isSameSig.invoke(dbManager, a, diffEcdsa));
    // Same ECDSA but differing pq_auth_sig count (1 vs 0) -> not same.
    Assert.assertFalse((Boolean) isSameSig.invoke(dbManager, a, noPq));
  }

  private TransactionCapsule buildPqMultiSignTx(byte[] owner, int pqSigCount) {
    TransferContract c = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom(owner)).setAmount(1).build();
    Transaction.Builder b = new TransactionCapsule(c, ContractType.TransferContract)
        .getInstance().toBuilder();
    for (int i = 0; i < pqSigCount; i++) {
      b.addPqAuthSig(PQAuthSig.newBuilder().setScheme(PQScheme.FN_DSA_512)
          .setSignature(ByteString.copyFrom(("pq-" + i).getBytes())).build());
    }
    return new TransactionCapsule(b.build());
  }

  @Test
  public void consumeMultiSignFeeChargesPqOnlyMultiSign() throws Exception {
    // A PQ-only multi-sign tx (0 ECDSA, 2 pq_auth_sig) must pay the multi-sign fee.
    // The old gate getSignatureCount() > 1 saw 0 here and charged nothing; the fix
    // counts both channels via getTotalSignatureCount().
    byte[] owner = ByteArray.fromHexString("41abd4b9367799eaa3197fecb144eb71de1e049abc");
    long fee = dbManager.getDynamicPropertiesStore().getMultiSignFee();
    long initBalance = fee * 10;
    AccountCapsule acc = new AccountCapsule(Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(initBalance).build());
    dbManager.getAccountStore().put(owner, acc);

    TransactionTrace trace = mock(TransactionTrace.class);
    when(trace.getReceipt()).thenReturn(mock(ReceiptCapsule.class));

    dbManager.consumeMultiSignFee(buildPqMultiSignTx(owner, 2), trace);

    Assert.assertEquals(initBalance - fee, dbManager.getAccountStore().get(owner).getBalance());
  }

  @Test
  public void consumeMultiSignFeeSkipsSinglePqSig() throws Exception {
    // One signature (1 pq_auth_sig) is not multi-sign -> no fee charged.
    byte[] owner = ByteArray.fromHexString("41abd4b9367799eaa3197fecb144eb71de1e049abd");
    long fee = dbManager.getDynamicPropertiesStore().getMultiSignFee();
    long initBalance = fee * 10;
    AccountCapsule acc = new AccountCapsule(Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(initBalance).build());
    dbManager.getAccountStore().put(owner, acc);

    TransactionTrace trace = mock(TransactionTrace.class);
    when(trace.getReceipt()).thenReturn(mock(ReceiptCapsule.class));

    dbManager.consumeMultiSignFee(buildPqMultiSignTx(owner, 1), trace);

    Assert.assertEquals(initBalance, dbManager.getAccountStore().get(owner).getBalance());
  }

  @Test
  public void getVerifyTxsSkipsBlockWhenPermissionTxAlreadyConsumed() throws Exception {
    // Scenario: a permission-change tx (A) for owner X has been processed and consumed,
    // so it is no longer in pendingTransactions but ownerAddressSet still contains X.
    // A later transfer tx (B) from X with the old signature enters pending with
    // isVerified=true. A malicious SR produces a block containing only B (no A).
    // getVerifyTxs must place B into the re-verify list rather than calling
    // setVerified(true) just because B matches the pending entry.
    TransferContract bContract = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom("f1".getBytes()))
        .setAmount(7).build();
    TransactionCapsule bTx = new TransactionCapsule(bContract, ContractType.TransferContract);
    String hexOwner = ByteArray.toHexString("f1".getBytes());

    dbManager.getPendingTransactions().clear();
    dbManager.getPendingTransactions().add(bTx);

    Field field = Manager.class.getDeclaredField("ownerAddressSet");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    Set<String> ownerAddressSet = (Set<String>) field.get(dbManager);
    Set<String> backup = new HashSet<>(ownerAddressSet);
    ownerAddressSet.clear();
    ownerAddressSet.add(hexOwner);

    try {
      List<Transaction> blockTxs = new ArrayList<>();
      blockTxs.add(bTx.getInstance());
      BlockCapsule capsule = new BlockCapsule(0, ByteString.EMPTY, 0, blockTxs);

      List<TransactionCapsule> txs = dbManager.getVerifyTxs(capsule);

      Assert.assertEquals(1, txs.size());
      Assert.assertEquals(bTx.getTransactionId(), txs.get(0).getTransactionId());
    } finally {
      ownerAddressSet.clear();
      ownerAddressSet.addAll(backup);
      dbManager.getPendingTransactions().clear();
    }
  }

  @Test
  public void eraseBlockMarksPermissionUpdateOwnerForVerification() throws Exception {
    byte[] owner = ByteArray.fromHexString(Wallet.getAddressPreFixString()
        + "548794500882809695A8A687866E76D4271A1ABC");
    AccountContract.AccountPermissionUpdateContract contract =
        AccountContract.AccountPermissionUpdateContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom(owner))
            .build();
    TransactionCapsule permissionUpdate = new TransactionCapsule(contract,
        ContractType.AccountPermissionUpdateContract);
    BlockCapsule rolledBackBlock = new BlockCapsule(1, Sha256Hash.ZERO_HASH.getByteString(), 0,
        Arrays.asList(permissionUpdate.getInstance()));
    rolledBackBlock.setMerkleRoot();

    Manager manager = new Manager();
    ChainBaseManager mockedChainManager = mock(ChainBaseManager.class);
    DynamicPropertiesStore mockedDynamicPropertiesStore = mock(DynamicPropertiesStore.class);
    when(mockedChainManager.getDynamicPropertiesStore()).thenReturn(mockedDynamicPropertiesStore);
    when(mockedDynamicPropertiesStore.getLatestBlockHeaderHash())
        .thenReturn(Sha256Hash.wrap(new byte[32]));
    when(mockedChainManager.getBlockById(any(Sha256Hash.class))).thenReturn(rolledBackBlock);
    ReflectUtils.setFieldValue(manager, "chainBaseManager", mockedChainManager);
    ReflectUtils.setFieldValue(manager, "khaosDb", mock(KhaosDatabase.class));
    ReflectUtils.setFieldValue(manager, "revokingStore", mock(RevokingDatabase.class));

    manager.eraseBlock();

    @SuppressWarnings("unchecked")
    Set<String> ownerAddressSet =
        (Set<String>) ReflectUtils.getFieldObject(manager, "ownerAddressSet");
    Assert.assertTrue(ownerAddressSet.contains(ByteArray.toHexString(owner)));
  }

  @Test
  public void getVerifyTxsIncludesTxFromWitnessCreateOwner() throws Exception {
    byte[] owner = "f1".getBytes();
    TransactionCapsule witnessCreateTx = new TransactionCapsule(
        WitnessCreateContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom(owner))
            .setUrl(ByteString.copyFromUtf8("http://tron.test")).build(),
        ContractType.WitnessCreateContract);
    TransactionCapsule transferTx = new TransactionCapsule(
        TransferContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom(owner))
            .setAmount(7).build(),
        ContractType.TransferContract);

    dbManager.getPendingTransactions().clear();
    dbManager.getPendingTransactions().add(witnessCreateTx);
    dbManager.getPendingTransactions().add(transferTx);

    Field field = Manager.class.getDeclaredField("ownerAddressSet");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    Set<String> ownerAddressSet = (Set<String>) field.get(dbManager);
    Set<String> backup = new HashSet<>(ownerAddressSet);
    ownerAddressSet.clear();

    try {
      List<Transaction> blockTxs = new ArrayList<>();
      blockTxs.add(witnessCreateTx.getInstance());
      blockTxs.add(transferTx.getInstance());
      BlockCapsule block = new BlockCapsule(0, ByteString.EMPTY, 0, blockTxs);

      List<TransactionCapsule> txs = dbManager.getVerifyTxs(block);

      boolean included = txs.stream()
          .anyMatch(tx -> tx.getTransactionId().equals(transferTx.getTransactionId()));
      Assert.assertTrue("transaction from the WitnessCreate owner should be verified", included);
    } finally {
      ownerAddressSet.clear();
      ownerAddressSet.addAll(backup);
      dbManager.getPendingTransactions().clear();
    }
  }

  @Test
  public void isMultiSignTransactionRecognizesWitnessCreate() throws Exception {
    Method method = Manager.class.getDeclaredMethod("isMultiSignTransaction", Transaction.class);
    method.setAccessible(true);
    ByteString owner = ByteString.copyFrom("f1".getBytes());

    Transaction witnessCreate = new TransactionCapsule(
        WitnessCreateContract.newBuilder()
            .setOwnerAddress(owner)
            .setUrl(ByteString.copyFromUtf8("http://tron.test")).build(),
        ContractType.WitnessCreateContract).getInstance();
    Transaction permissionUpdate = new TransactionCapsule(
        AccountContract.AccountPermissionUpdateContract.newBuilder()
            .setOwnerAddress(owner).build(),
        ContractType.AccountPermissionUpdateContract).getInstance();

    Assert.assertTrue((boolean) method.invoke(dbManager, permissionUpdate));
    Assert.assertTrue((boolean) method.invoke(dbManager, witnessCreate));
  }

  @Test
  public void witnessCreateAddsDefaultActivePermission() throws Exception {
    ECKey key = new ECKey(Utils.getRandom());
    byte[] addr = key.getAddress();
    ByteString addrBs = ByteString.copyFrom(addr);
    byte[] to = new ECKey(Utils.getRandom()).getAddress();

    AccountCapsule account = new AccountCapsule(
        ByteString.copyFromUtf8("account"), addrBs, AccountType.Normal, 200_000_000_000L);
    Assert.assertEquals(0, account.getInstance().getActivePermissionCount());
    chainManager.getAccountStore().put(addr, account);
    chainManager.getWitnessStore().delete(addr);
    chainManager.getDynamicPropertiesStore().saveAllowMultiSign(1);

    TransferContract transfer = TransferContract.newBuilder()
        .setOwnerAddress(addrBs)
        .setToAddress(ByteString.copyFrom(to))
        .setAmount(1).build();
    Transaction raw = Transaction.newBuilder()
        .setRawData(Transaction.raw.newBuilder().addContract(
            Transaction.Contract.newBuilder()
                .setType(ContractType.TransferContract)
                .setParameter(Any.pack(transfer))
                .setPermissionId(2))).build();
    TransactionCapsule beforeTx = new TransactionCapsule(raw);
    beforeTx.sign(key.getPrivKeyBytes());

    ValidateSignatureException ex = assertThrows(ValidateSignatureException.class,
        () -> beforeTx.validateSignature(
            chainManager.getAccountStore(), chainManager.getDynamicPropertiesStore()));
    Assert.assertTrue("expected permission-missing rejection, got: " + ex.getMessage(),
        ex.getMessage().contains("permission isn't exit"));

    WitnessCreateActuator actuator = new WitnessCreateActuator();
    actuator.setChainBaseManager(dbManager.getChainBaseManager()).setAny(Any.pack(
        WitnessCreateContract.newBuilder()
            .setOwnerAddress(addrBs)
            .setUrl(ByteString.copyFromUtf8("https://tron.network")).build()));
    actuator.validate();
    actuator.execute(new TransactionResultCapsule());

    AccountCapsule after = chainManager.getAccountStore().get(addr);
    Assert.assertNotNull("WitnessCreate should add the default active permission",
        after.getPermissionById(2));

    TransactionCapsule afterTx = new TransactionCapsule(beforeTx.getInstance());
    Assert.assertTrue(afterTx.validateSignature(
        chainManager.getAccountStore(), chainManager.getDynamicPropertiesStore()));
  }

  @Test
  public void doNotSwitch()
      throws ValidateSignatureException, ContractValidateException, ContractExeException,
      UnLinkedBlockException, ValidateScheduleException, BadItemException,
      ItemNotFoundException, HeaderNotFound, AccountResourceInsufficientException,
      TransactionExpirationException, TooBigTransactionException,
      DupTransactionException, BadBlockException,
      TaposException, BadNumberBlockException, NonCommonBlockException,
      ReceiptCheckErrException, VMIllegalException, TooBigTransactionResultException,
      ZksnarkException, EventBloomException {
    Args.setParam(new String[]{}, TestConstants.TEST_CONF);
    long size = chainManager.getBlockStore().size();
    System.out.print("block store size:" + size + "\n");
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();
    ByteString addressByte = ByteString.copyFrom(address);
    AccountCapsule accountCapsule =
            new AccountCapsule(Protocol.Account.newBuilder()
                    .setAddress(addressByte).build());
    chainManager.getAccountStore()
            .put(addressByte.toByteArray(), accountCapsule);
    WitnessCapsule witnessCapsule = new WitnessCapsule(ByteString.copyFrom(address));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(address));
    chainManager.getWitnessStore().put(address, witnessCapsule);

    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947843L, privateKey);
    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> addressToProvateKeys = addTestWitnessAndAccount();
    addressToProvateKeys.put(ByteString.copyFrom(address), key);

    long num = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();
    BlockCapsule blockCapsule0 =
        createTestBlockCapsule(
            1533529947843L + 3000,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    BlockCapsule blockCapsule1 =
        createTestBlockCapsule(
            1533529947843L + 3001,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    logger.info("******block0:" + blockCapsule0);
    logger.info("******block1:" + blockCapsule1);

    dbManager.pushBlock(blockCapsule0);
    dbManager.pushBlock(blockCapsule1);
    context.getBean(KhaosDatabase.class).removeBlk(chainManager.getBlockIdByNum(num));
    Exception exception = null;

    BlockCapsule blockCapsule2 =
        createTestBlockCapsule(
            1533529947843L + 6000,
            num + 2, blockCapsule1.getBlockId().getByteString(), addressToProvateKeys);
    logger.info("******block2:" + blockCapsule2);
    try {
      dbManager.pushBlock(blockCapsule2);
    } catch (NonCommonBlockException e) {
      logger.info("do not switch fork");
      Assert.assertNotNull(chainManager.getBlockStore().get(blockCapsule0.getBlockId().getBytes()));
      Assert.assertEquals(blockCapsule0.getBlockId(),
          chainManager.getBlockStore().get(blockCapsule0.getBlockId().getBytes()).getBlockId());
      Assert.assertEquals(blockCapsule0.getBlockId(),
          chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
      exception = e;
    }

    if (exception == null) {
      throw new IllegalStateException();
    }

    BlockCapsule blockCapsule3 =
        createTestBlockCapsule(1533529947843L + 9000,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);
    logger.info("******block3:" + blockCapsule3);
    dbManager.pushBlock(blockCapsule3);

    Assert.assertEquals(blockCapsule3.getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertEquals(blockCapsule3.getBlockId(),
        chainManager.getBlockStore()
            .get(chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getBytes())
            .getBlockId());

    BlockCapsule blockCapsule4 =
        createTestBlockCapsule(1533529947843L + 12000,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() + 1,
            blockCapsule3.getBlockId().getByteString(), addressToProvateKeys);
    logger.info("******block4:" + blockCapsule4);
    dbManager.pushBlock(blockCapsule4);

    Assert.assertEquals(blockCapsule4.getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertEquals(blockCapsule4.getBlockId(),
        chainManager.getBlockStore()
            .get(chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getBytes())
            .getBlockId());
  }

  @Test
  public void switchBack()
      throws ValidateSignatureException, ContractValidateException, ContractExeException,
      UnLinkedBlockException, ValidateScheduleException, BadItemException,
      ItemNotFoundException, HeaderNotFound, AccountResourceInsufficientException,
      TransactionExpirationException, TooBigTransactionException, DupTransactionException,
      BadBlockException, TaposException, BadNumberBlockException, NonCommonBlockException,
      ReceiptCheckErrException, VMIllegalException, TooBigTransactionResultException,
      ZksnarkException, EventBloomException {
    Args.setParam(new String[]{}, TestConstants.TEST_CONF);
    long size = chainManager.getBlockStore().size();
    System.out.print("block store size:" + size + "\n");
    String key = PublicMethod.getRandomPrivateKey();;
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();

    ByteString addressByte = ByteString.copyFrom(address);
    AccountCapsule accountCapsule =
            new AccountCapsule(Protocol.Account.newBuilder()
                    .setAddress(addressByte).build());
    chainManager.getAccountStore()
            .put(addressByte.toByteArray(), accountCapsule);

    WitnessCapsule witnessCapsule = new WitnessCapsule(ByteString.copyFrom(address));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(address));
    chainManager.getWitnessStore().put(address, witnessCapsule);
    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947843L, privateKey);
    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> addressToProvateKeys = addTestWitnessAndAccount();
    addressToProvateKeys.put(ByteString.copyFrom(address), key);

    long num = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();
    BlockCapsule blockCapsule0 =
        createTestBlockCapsule(
            1533529947843L + 3000,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    BlockCapsule blockCapsule1 =
        createTestBlockCapsule(
            1533529947843L + 3000,
            num + 1,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getByteString(),
            addressToProvateKeys);

    dbManager.pushBlock(blockCapsule0);
    dbManager.pushBlock(blockCapsule1);
    try {
      BlockCapsule blockCapsule2 =
          createTestBlockCapsuleError(
              1533529947843L + 6000,
              num + 2, blockCapsule1.getBlockId().getByteString(), addressToProvateKeys);

      dbManager.pushBlock(blockCapsule2);
    } catch (ValidateScheduleException e) {
      logger.info("the fork chain has error block");
    }

    Assert.assertNotNull(chainManager.getBlockStore().get(blockCapsule0.getBlockId().getBytes()));
    Assert.assertEquals(blockCapsule0.getBlockId(),
        chainManager.getBlockStore().get(blockCapsule0.getBlockId().getBytes()).getBlockId());

    BlockCapsule blockCapsule3 =
        createTestBlockCapsule(
            1533529947843L + 9000,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() + 1,
            blockCapsule0.getBlockId().getByteString(), addressToProvateKeys);
    dbManager.pushBlock(blockCapsule3);

    Assert.assertEquals(blockCapsule3.getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertEquals(blockCapsule3.getBlockId(),
        chainManager.getBlockStore()
            .get(chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getBytes())
            .getBlockId());

    BlockCapsule blockCapsule4 =
        createTestBlockCapsule(
            1533529947843L + 12000,
            chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber() + 1,
            blockCapsule3.getBlockId().getByteString(), addressToProvateKeys);
    dbManager.pushBlock(blockCapsule4);

    Assert.assertEquals(blockCapsule4.getBlockId(),
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertEquals(blockCapsule4.getBlockId(),
        chainManager.getBlockStore()
            .get(chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash()
                .getBytes())
            .getBlockId());
  }

  private Map<ByteString, String> addTestWitnessAndAccount() {
    chainManager.getWitnesses().clear();
    return IntStream.range(0, 2)
        .mapToObj(
            i -> {
              ECKey ecKey = new ECKey(Utils.getRandom());
              String privateKey = ByteArray.toHexString(ecKey.getPrivKey().toByteArray());
              ByteString address = ByteString.copyFrom(ecKey.getAddress());

              WitnessCapsule witnessCapsule = new WitnessCapsule(address);
              chainManager.getWitnessStore().put(address.toByteArray(), witnessCapsule);
              chainManager.addWitness(address);

              AccountCapsule accountCapsule =
                  new AccountCapsule(Account.newBuilder().setAddress(address).build());
              chainManager.getAccountStore().put(address.toByteArray(), accountCapsule);

              return Maps.immutableEntry(address, privateKey);
            })
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }


  private BlockCapsule createTestBlockCapsule(
      long number, ByteString hash, Map<ByteString, String> addressToProvateKeys) {
    long time = System.currentTimeMillis();
    return createTestBlockCapsule(time, number, hash, addressToProvateKeys);
  }

  private BlockCapsule createTestBlockCapsule(long time,
      long number, ByteString hash,
      Map<ByteString, String> addressToProvateKeys) {
    ByteString witnessAddress = dposSlot.getScheduledWitness(dposSlot.getSlot(time));
    BlockCapsule blockCapsule = new BlockCapsule(number, Sha256Hash.wrap(hash), time,
        witnessAddress);
    blockCapsule.generatedByMyself = true;
    blockCapsule.setMerkleRoot();
    blockCapsule.sign(ByteArray.fromHexString(addressToProvateKeys.get(witnessAddress)));
    return blockCapsule;
  }

  private BlockCapsule createTestBlockCapsule2(long time, long number, ByteString hash,
                                              Map<ByteString, String> addressToProvateKeys) {
    TransferContract c1 = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom("f1".getBytes()))
        .setAmount(1).build();
    ByteString witnessAddress = dposSlot.getScheduledWitness(dposSlot.getSlot(time));
    Protocol.BlockHeader.raw.Builder blockHeaderRawBuild = Protocol.BlockHeader.raw.newBuilder();
    Protocol.BlockHeader.raw blockHeaderRaw = blockHeaderRawBuild
        .setTimestamp(time)
        .setParentHash(hash)
        .setWitnessAddress(witnessAddress)
        .setNumber(number)
        .build();

    // block header
    Protocol.BlockHeader.Builder blockHeaderBuild = Protocol.BlockHeader.newBuilder();
    Protocol.BlockHeader blockHeader = blockHeaderBuild.setRawData(blockHeaderRaw).build();

    // block
    Block.Builder blockBuild = Block.newBuilder();
    List<Transaction> transactions = Lists.newArrayList(buildTransaction(c1,
        ContractType.TransferContract));
    transactions.forEach(blockBuild::addTransactions);
    BlockCapsule blockCapsule = new BlockCapsule(blockBuild.setBlockHeader(blockHeader).build());
    blockCapsule.generatedByMyself = true;
    blockCapsule.setMerkleRoot();
    blockCapsule.sign(ByteArray.fromHexString(addressToProvateKeys.get(witnessAddress)));
    return blockCapsule;
  }

  private BlockCapsule createTestBlockCapsuleError(long time,
      long number, ByteString hash,
      Map<ByteString, String> addressToProvateKeys) {
    ByteString witnessAddress = dposSlot.getScheduledWitness(dposSlot.getSlot(time));
    BlockCapsule blockCapsule = new BlockCapsule(number, Sha256Hash.wrap(hash), time,
        ByteString.copyFromUtf8("onlyTest"));
    blockCapsule.generatedByMyself = true;
    blockCapsule.setMerkleRoot();
    blockCapsule.sign(ByteArray.fromHexString(addressToProvateKeys.get(witnessAddress)));
    return blockCapsule;
  }

  @Test
  public void testExpireTransaction() {
    TransferContract tc =
        TransferContract.newBuilder()
            .setAmount(10)
            .setOwnerAddress(ByteString.copyFromUtf8("aaa"))
            .setToAddress(ByteString.copyFromUtf8("bbb"))
            .build();
    TransactionCapsule trx = new TransactionCapsule(tc, ContractType.TransferContract);
    long latestBlockTime = dbManager.getDynamicPropertiesStore().getLatestBlockHeaderTimestamp();
    trx.setExpiration(latestBlockTime - 100);
    Assert.assertThrows(TransactionExpirationException.class,
        () -> dbManager.validateCommon(trx));
  }

  @Test
  public void testTooBigTransaction() {
    TransferContract transferContract =
        TransferContract.newBuilder()
            .setAmount(10)
            .setOwnerAddress(ByteString.copyFromUtf8("aaa"))
            .setToAddress(ByteString.copyFromUtf8("bbb"))
            .build();
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 6666; i++) {
      sb.append("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    }
    Transaction transaction = Transaction.newBuilder().setRawData(Transaction.raw.newBuilder()
        .setData(ByteString.copyFrom(sb.toString().getBytes(StandardCharsets.UTF_8)))
        .addContract(Transaction.Contract.newBuilder().setParameter(Any.pack(transferContract))
            .setType(ContractType.TransferContract))).build();
    TransactionCapsule trx = new TransactionCapsule(transaction);
    trx.setInBlock(false);
    TooBigTransactionException pendingError = assertThrows(TooBigTransactionException.class,
        () -> dbManager.validateCommon(trx));
    long sizeWithResult = transaction.getSerializedSize() + 2 * Constant.MAX_RESULT_SIZE_IN_TX;
    Assert.assertEquals(String.format(
        "Too big transaction with result, TxId %s, the size is %d bytes, maxTxSize %d",
        trx.getTransactionId(), sizeWithResult, Constant.TRANSACTION_MAX_BYTE_SIZE),
        pendingError.getMessage());

    trx.setInBlock(true);
    long originalOptimization = dbManager.getDynamicPropertiesStore()
        .getConsensusLogicOptimization();
    dbManager.getDynamicPropertiesStore().saveConsensusLogicOptimization(0);
    try {
      TooBigTransactionException blockError = assertThrows(TooBigTransactionException.class,
          () -> dbManager.validateCommon(trx));
      Assert.assertEquals(String.format(
          "Too big transaction, TxId %s, the size is %d bytes, maxTxSize %d",
          trx.getTransactionId(), transaction.getSerializedSize(),
          Constant.TRANSACTION_MAX_BYTE_SIZE),
          blockError.getMessage());
    } finally {
      dbManager.getDynamicPropertiesStore().saveConsensusLogicOptimization(originalOptimization);
    }

  }

  @Test
  public void testExpiration() {
    dbManager.getDynamicPropertiesStore().saveConsensusLogicOptimization(1);
    TransferContract transferContract =
        TransferContract.newBuilder()
            .setAmount(10)
            .setOwnerAddress(ByteString.copyFromUtf8("aaa"))
            .setToAddress(ByteString.copyFromUtf8("bbb"))
            .build();
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 100; i++) {
      sb.append("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
    }
    Transaction transaction = Transaction.newBuilder().setRawData(Transaction.raw.newBuilder()
        .setData(ByteString.copyFrom(sb.toString().getBytes(StandardCharsets.UTF_8)))
        .addContract(Transaction.Contract.newBuilder().setParameter(Any.pack(transferContract))
            .setType(ContractType.TransferContract))).build();
    TransactionCapsule trx = new TransactionCapsule(transaction);
    trx.setInBlock(true);

    assertThrows(TransactionExpirationException.class, () -> dbManager.validateCommon(trx));

  }

  @Test
  public void testGetTransactionInfoByBlockNum() throws Exception {

    Transaction transaction = Protocol.Transaction.newBuilder()
            .addSignature(ByteString.copyFrom(new byte[1])).build();
    TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);

    Protocol.BlockHeader.raw raw = Protocol.BlockHeader.raw.newBuilder().setNumber(1000L).build();
    Protocol.BlockHeader header = Protocol.BlockHeader.newBuilder().setRawData(raw).build();
    Block block = Block.newBuilder().setBlockHeader(header).addTransactions(transaction).build();

    Protocol.TransactionInfo info = Protocol.TransactionInfo.newBuilder()
            .setBlockNumber(1000L).build();

    BlockCapsule blockCapsule = new BlockCapsule(block);
    byte[] blockId = new BlockCapsule(block).getBlockId().getBytes();
    dbManager.getBlockIndexStore().put(ByteArray.fromLong(1000L), new BytesCapsule(blockId));
    dbManager.getBlockStore().put(blockId, blockCapsule);
    dbManager.getTransactionHistoryStore().put(transactionCapsule.getTransactionId().getBytes(),
            new TransactionInfoCapsule(info));

    GrpcAPI.TransactionInfoList transactionInfoList = dbManager.getTransactionInfoByBlockNum(1000L);

    Assert.assertEquals(1, transactionInfoList.getTransactionInfoCount());
    Assert.assertEquals(1, transactionInfoList.getTransactionInfoList().size());

    Protocol.TransactionRet ret = Protocol.TransactionRet.newBuilder()
            .addTransactioninfo(info)
            .addTransactioninfo(info).build();

    TransactionRetCapsule transactionRetCapsule = new TransactionRetCapsule(ret.toByteArray());

    dbManager.getTransactionRetStore()
            .put(ByteArray.fromLong(1000L), transactionRetCapsule);

    transactionInfoList = dbManager.getTransactionInfoByBlockNum(1000L);

    Assert.assertEquals(2, transactionInfoList.getTransactionInfoCount());
    Assert.assertEquals(2, transactionInfoList.getTransactionInfoList().size());
  }

  @Test
  public void isExchangeTransactionBypassedWhenHardenedEnabled() throws Exception {
    Transaction exchange = Transaction.newBuilder().setRawData(
        Transaction.raw.newBuilder().addContract(
            Transaction.Contract.newBuilder()
                .setType(ContractType.ExchangeTransactionContract)
                .setParameter(Any.pack(ExchangeTransactionContract.newBuilder()
                    .setExchangeId(1L).setQuant(1L).setExpected(1L).build()))
                .build())).build();

    java.lang.reflect.Method m = Manager.class.getDeclaredMethod(
        "isExchangeTransaction", Transaction.class);
    m.setAccessible(true);

    // Default: hardened disabled (==0) -> contract is treated as exchange
    chainManager.getDynamicPropertiesStore().saveAllowHardenExchangeCalculation(0);
    Assert.assertTrue("Exchange tx must be detected when hardened disabled",
        (boolean) m.invoke(dbManager, exchange));

    // Hardened enabled -> bypass returns false
    chainManager.getDynamicPropertiesStore().saveAllowHardenExchangeCalculation(1);
    Assert.assertFalse("Exchange tx must be bypassed when hardened enabled",
        (boolean) m.invoke(dbManager, exchange));

    // Reset
    chainManager.getDynamicPropertiesStore().saveAllowHardenExchangeCalculation(0);
  }

  @Test
  public void isExchangeTransactionNonExchangeContractReturnsFalse() throws Exception {
    Transaction transfer = Transaction.newBuilder().setRawData(
        Transaction.raw.newBuilder().addContract(
            Transaction.Contract.newBuilder()
                .setType(ContractType.TransferContract)
                .setParameter(Any.pack(TransferContract.newBuilder().build()))
                .build())).build();

    java.lang.reflect.Method m = Manager.class.getDeclaredMethod(
        "isExchangeTransaction", Transaction.class);
    m.setAccessible(true);

    chainManager.getDynamicPropertiesStore().saveAllowHardenExchangeCalculation(0);
    Assert.assertFalse("Non-exchange contract must return false",
        (boolean) m.invoke(dbManager, transfer));
  }

  @Test
  public void blockTrigger() {
    Manager manager = spy(new Manager());
    doThrow(new RuntimeException("postBlockTrigger mock")).when(manager)
        .postBlockTrigger(any(), anyBoolean());
    try (MockedStatic<ExitManager> exit = ExitManagerTestUtil.suppressExit()) {
      TronError thrown = Assert.assertThrows(TronError.class, () ->
          manager.blockTrigger(new BlockCapsule(Block.newBuilder().build()), 1, 1));
      Assert.assertEquals(TronError.ErrCode.EVENT_SUBSCRIBE_ERROR, thrown.getErrCode());
      exit.verify(() -> ExitManager.logAndExit(thrown));
    }
  }

  @Test
  public void testReOrgContractTriggerClearsMap() throws Exception {
    ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", true);
    EventPluginLoader mockLoader = mock(EventPluginLoader.class);
    // Disable contract triggers so reOrgContractTrigger skips the old-block fetch
    // branch and proceeds to clearSolidityContractTriggerCache(getHeadBlockNum()).
    when(mockLoader.isContractEventTriggerEnable()).thenReturn(false);
    when(mockLoader.isContractLogTriggerEnable()).thenReturn(false);
    when(mockLoader.isSolidityLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isSolidityEventTriggerEnable()).thenReturn(false);
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    instanceField.set(null, mockLoader);

    long headBlockNum = dbManager.getHeadBlockNum();
    Args.getSolidityContractLogTriggerMap()
        .computeIfAbsent(headBlockNum, k -> new LinkedBlockingQueue<>())
        .offer(new ContractLogTrigger());
    Args.getSolidityContractEventTriggerMap()
        .computeIfAbsent(headBlockNum, k -> new LinkedBlockingQueue<>())
        .offer(new org.tron.common.logsfilter.trigger.ContractEventTrigger());

    try {
      Method method = Manager.class.getDeclaredMethod("reOrgContractTrigger");
      method.setAccessible(true);
      method.invoke(dbManager);

      Assert.assertNull(Args.getSolidityContractLogTriggerMap().get(headBlockNum));
      Assert.assertNull(Args.getSolidityContractEventTriggerMap().get(headBlockNum));
    } finally {
      instanceField.set(null, originalLoader);
      ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", false);
      Args.getSolidityContractLogTriggerMap().clear();
      Args.getSolidityContractEventTriggerMap().clear();
    }
  }

  private EventPluginLoader installMockLoader() throws Exception {
    ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", true);
    EventPluginLoader mockLoader = mock(EventPluginLoader.class);
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    instanceField.set(null, mockLoader);
    return mockLoader;
  }

  private void restoreLoader(EventPluginLoader original) throws Exception {
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    instanceField.set(null, original);
    ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", false);
    dbManager.getTriggerCapsuleQueue().clear();
  }

  private BlockCapsule blockWithOneTransfer() {
    BlockCapsule block = new BlockCapsule(1, chainManager.getGenesisBlockId(),
        System.currentTimeMillis(), ByteString.EMPTY);
    TransferContract tc = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom(new byte[21]))
        .setToAddress(ByteString.copyFrom(new byte[21]))
        .setAmount(1L).build();
    block.addTransaction(new TransactionCapsule(tc, ContractType.TransferContract));
    return block;
  }

  @Test
  public void testReOrgBlockTriggerRemoved() throws Exception {
    // version-0 reorg emit core: postBlockTrigger threads the removed flag onto both the block
    // and transaction triggers. reOrgBlockTrigger calls postBlockTrigger(block, true) (rollback),
    // reApplyBlockEvents calls postBlockTrigger(block, false) (forward); both delegate here.
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    EventPluginLoader mockLoader = installMockLoader();
    when(mockLoader.isBlockLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isBlockLogTriggerSolidified()).thenReturn(false);
    when(mockLoader.isTransactionLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isTransactionLogTriggerSolidified()).thenReturn(false);
    when(mockLoader.isTransactionLogTriggerEthCompatible()).thenReturn(false);

    BlockingQueue<TriggerCapsule> queue = dbManager.getTriggerCapsuleQueue();
    queue.clear();
    BlockCapsule block = blockWithOneTransfer();
    try {
      // rollback: block + transaction triggers re-emitted with removed=true
      dbManager.postBlockTrigger(block, true);
      Assert.assertEquals(2, queue.size());
      Assert.assertTrue(((BlockLogTriggerCapsule) queue.poll()).getBlockLogTrigger().isRemoved());
      Assert.assertTrue(((TransactionLogTriggerCapsule) queue.poll())
          .getTransactionLogTrigger().isRemoved());

      // forward: removed=false
      dbManager.postBlockTrigger(block, false);
      Assert.assertEquals(2, queue.size());
      Assert.assertFalse(((BlockLogTriggerCapsule) queue.poll()).getBlockLogTrigger().isRemoved());
      Assert.assertFalse(((TransactionLogTriggerCapsule) queue.poll())
          .getTransactionLogTrigger().isRemoved());
    } finally {
      restoreLoader(originalLoader);
    }
  }

  @Test
  public void testReApplyBlockEvents() throws Exception {
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    EventPluginLoader mockLoader = installMockLoader();
    when(mockLoader.getVersion()).thenReturn(0);
    when(mockLoader.isBlockLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isBlockLogTriggerSolidified()).thenReturn(false);
    when(mockLoader.isTransactionLogTriggerEnable()).thenReturn(false);

    BlockingQueue<TriggerCapsule> queue = dbManager.getTriggerCapsuleQueue();
    queue.clear();
    BlockCapsule block = new BlockCapsule(1, chainManager.getGenesisBlockId(),
        System.currentTimeMillis(), ByteString.EMPTY);
    List<KhaosDatabase.KhaosBlock> branch = new ArrayList<>();
    branch.add(new KhaosDatabase.KhaosBlock(block));
    try {
      Method m = Manager.class.getDeclaredMethod("reApplyBlockEvents", List.class);
      m.setAccessible(true);
      m.invoke(dbManager, branch);
      // forward block trigger emitted for the re-applied fork branch (removed=false)
      Assert.assertEquals(1, queue.size());
      Assert.assertFalse(((BlockLogTriggerCapsule) queue.poll())
          .getBlockLogTrigger().isRemoved());
    } finally {
      restoreLoader(originalLoader);
    }
  }

  @Test
  public void testReOrgBlockTrigger() throws Exception {
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    EventPluginLoader mockLoader = installMockLoader();
    when(mockLoader.isBlockLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isTransactionLogTriggerEnable()).thenReturn(false);
    try {
      Method m = Manager.class.getDeclaredMethod("reOrgBlockTrigger");
      m.setAccessible(true);
      // exercises the fetch of the old head block + try/catch; must not throw
      m.invoke(dbManager);
    } finally {
      restoreLoader(originalLoader);
    }
  }

  @Test
  public void testPostSolidityTriggerSolidified() throws Exception {
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    EventPluginLoader mockLoader = installMockLoader();
    when(mockLoader.isBlockLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isBlockLogTriggerSolidified()).thenReturn(true);
    when(mockLoader.isTransactionLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isTransactionLogTriggerSolidified()).thenReturn(true);
    when(mockLoader.isTransactionLogTriggerEthCompatible()).thenReturn(false);
    // make getContinuousBlockCapsule cover the current head block
    ReflectUtils.setFieldValue(dbManager, "lastUsedSolidityNum", -1L);
    try {
      Method m = Manager.class.getDeclaredMethod("postSolidityTrigger", long.class);
      m.setAccessible(true);
      // exercises the solidified-mode block/transaction batch emission
      m.invoke(dbManager, dbManager.getHeadBlockNum());
    } finally {
      restoreLoader(originalLoader);
    }
  }

  @Test
  public void testClearSolidityContractTriggerCache() throws Exception {
    long blockNum = 999L;
    ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", true);
    EventPluginLoader mockLoader = mock(EventPluginLoader.class);
    when(mockLoader.isSolidityLogTriggerEnable()).thenReturn(true);
    when(mockLoader.isSolidityEventTriggerEnable()).thenReturn(true);
    Field instanceField = EventPluginLoader.class.getDeclaredField("instance");
    instanceField.setAccessible(true);
    EventPluginLoader originalLoader = (EventPluginLoader) instanceField.get(null);
    instanceField.set(null, mockLoader);

    Args.getSolidityContractLogTriggerMap()
        .computeIfAbsent(blockNum, k -> new LinkedBlockingQueue<>())
        .offer(new ContractLogTrigger());
    Args.getSolidityContractEventTriggerMap()
        .computeIfAbsent(blockNum, k -> new LinkedBlockingQueue<>());
    Assert.assertFalse(Args.getSolidityContractLogTriggerMap().isEmpty());

    try {
      Method method = Manager.class.getDeclaredMethod("clearSolidityContractTriggerCache",
          long.class);
      method.setAccessible(true);
      method.invoke(dbManager, blockNum);

      Assert.assertNull(Args.getSolidityContractLogTriggerMap().get(blockNum));
      Assert.assertNull(Args.getSolidityContractEventTriggerMap().get(blockNum));
    } finally {
      instanceField.set(null, originalLoader);
      ReflectUtils.setFieldValue(dbManager, "eventPluginLoaded", false);
      Args.getSolidityContractLogTriggerMap().clear();
      Args.getSolidityContractEventTriggerMap().clear();
    }
  }

  @Test
  public void freshMarkedOwnerTransactionVerifiesOnceOutsideLocks() throws Exception {
    dbManager.stopRePushThread();
    byte[] witnessKey = ByteArray.fromHexString(privateKey);
    byte[] witness = ECKey.fromPrivate(witnessKey).getAddress();
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(witness));
    long time = 1533529947843L;
    BlockCapsule parent = new BlockCapsule(blockGenerate.getSignedBlock(
        ByteString.copyFrom(witness), time, witnessKey));
    dbManager.pushBlock(parent);
    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    chainManager.getAccountStore().put(owner, new AccountCapsule(Protocol.Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(1_000_000_000L).build()));
    Set<String> owners = (Set<String>) ReflectUtils.getFieldObject(dbManager, "ownerAddressSet");
    owners.add(ByteArray.toHexString(owner));
    TransactionCapsule tx = spy(transfer(owner, witness, 1L, parent, time + 60_000L));
    tx.sign(ownerKey.getPrivKeyBytes());
    Object transactionLock = ReflectUtils.getFieldObject(dbManager, "transactionLock");
    List<Boolean> verificationLocks = new ArrayList<>();
    doAnswer(invocation -> {
      verificationLocks.add(Thread.holdsLock(dbManager) || Thread.holdsLock(transactionLock));
      return invocation.callRealMethod();
    }).when(tx).validatePubSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());

    Assert.assertTrue(dbManager.pushTransaction(tx));

    Assert.assertTrue(dbManager.getPendingTransactions().contains(tx));
    Assert.assertEquals("A fresh transaction must verify once outside both locks",
        Collections.singletonList(false), verificationLocks);
  }

  @Test
  public void rePushPreservesVerificationCacheWhenPermissionUnchanged() throws Exception {
    dbManager.stopRePushThread();
    byte[] witnessKey = ByteArray.fromHexString(privateKey);
    byte[] witness = ECKey.fromPrivate(witnessKey).getAddress();
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(witness));
    long time = 1533529947843L;
    BlockCapsule parent = new BlockCapsule(blockGenerate.getSignedBlock(
        ByteString.copyFrom(witness), time, witnessKey));
    dbManager.pushBlock(parent);
    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    chainManager.getAccountStore().put(owner, new AccountCapsule(Protocol.Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(1_000_000_000L).build()));
    TransactionCapsule tx = spy(transfer(owner, witness, 1L, parent, time + 60_000L));
    tx.sign(ownerKey.getPrivKeyBytes());
    Assert.assertTrue(dbManager.pushTransaction(tx));
    tx.setTime(System.currentTimeMillis());
    try (PendingManager ignored = new PendingManager(dbManager)) {
      // Reset the pending session and move the verified transaction to repush.
    }
    clearInvocations(tx);
    doAnswer(invocation -> {
      dbManager.stopRePushThread();
      return invocation.callRealMethod();
    }).when(tx).validateSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());
    ReflectUtils.setFieldValue(dbManager, "isRunRePushThread", true);

    ((Runnable) ReflectUtils.getFieldObject(dbManager, "rePushLoop")).run();

    Assert.assertTrue(dbManager.getPendingTransactions().contains(tx));
    Assert.assertTrue(dbManager.getRePushTransactions().isEmpty());
    BlockingQueue<TransactionCapsule> pushing = (BlockingQueue<TransactionCapsule>)
        ReflectUtils.getFieldObject(dbManager, "pushTransactionQueue");
    Assert.assertTrue(pushing.isEmpty());
    verify(tx, never()).validatePubSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());
  }

  @Test
  public void rePushRejectsRevokedSignatureAfterRepushTimeout() throws Exception {
    assertRePushRejectsRevokedSignature(false);
  }

  @Test
  public void rePushRejectsRevokedSignatureAfterGenerateBlockDiscard() throws Exception {
    assertRePushRejectsRevokedSignature(true);
  }

  private void assertRePushRejectsRevokedSignature(boolean discardDuringGeneration)
      throws Exception {
    dbManager.stopRePushThread();
    byte[] witnessKey = ByteArray.fromHexString(privateKey);
    byte[] witness = ECKey.fromPrivate(witnessKey).getAddress();
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(ByteString.copyFrom(witness));
    long time = 1533529947843L;
    BlockCapsule parent = new BlockCapsule(blockGenerate.getSignedBlock(
        ByteString.copyFrom(witness), time, witnessKey));
    dbManager.pushBlock(parent);
    chainManager.getDynamicPropertiesStore().saveAllowMultiSign(1);

    ECKey oldKey = new ECKey(Utils.getRandom());
    ECKey newKey = new ECKey(Utils.getRandom());
    byte[] owner = oldKey.getAddress();
    AccountCapsule account = new AccountCapsule(Protocol.Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(1_000_000_000L).build());
    chainManager.getAccountStore().put(owner, account);
    TransactionCapsule tx = spy(transfer(owner, witness, 1L, parent, time + 60_000L));
    tx.sign(oldKey.getPrivKeyBytes());
    Assert.assertTrue(dbManager.pushTransaction(tx));
    Assert.assertTrue(tx.isVerified());
    tx.setTime(discardDuringGeneration ? System.currentTimeMillis() : 0);
    dbManager.getPendingTransactions().remove(tx);
    dbManager.getRePushTransactions().add(tx);
    // Retain the reference before the permission update enters pending or a block.
    TransactionCapsule held = dbManager.getRePushTransactions().peek();
    Assert.assertSame(tx, held);
    BlockingQueue<TransactionCapsule> pushing = (BlockingQueue<TransactionCapsule>)
        ReflectUtils.getFieldObject(dbManager, "pushTransactionQueue");
    List<Integer> queuedDuringVerification = new ArrayList<>();
    doAnswer(invocation -> {
      queuedDuringVerification.add(Collections.frequency(pushing, tx));
      return invocation.callRealMethod();
    }).when(tx).validatePubSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());

    ByteString newAddress = ByteString.copyFrom(newKey.getAddress());
    AccountContract.AccountPermissionUpdateContract contract =
        AccountContract.AccountPermissionUpdateContract.newBuilder()
            .setOwnerAddress(ByteString.copyFrom(owner))
            .setOwner(AccountCapsule.createDefaultOwnerPermission(newAddress))
            .addActives(AccountCapsule.createDefaultActivePermission(newAddress,
                chainManager.getDynamicPropertiesStore()))
            .build();
    TransactionCapsule update = new TransactionCapsule(contract,
        ContractType.AccountPermissionUpdateContract);
    update.setReference(parent.getNum(), parent.getBlockId().getBytes());
    update.setExpiration(time + 60_000L);
    update.sign(oldKey.getPrivKeyBytes());

    TransactionStore originalStore = chainManager.getTransactionStore();
    TransactionStore observedStore = spy(originalStore);
    CountDownLatch peeked = new CountDownLatch(1);
    CountDownLatch resume = new CountDownLatch(1);
    AtomicBoolean firstLookup = new AtomicBoolean(true);
    byte[] heldTransactionId = tx.getTransactionId().getBytes();
    doAnswer(invocation -> {
      if (firstLookup.compareAndSet(true, false)) {
        peeked.countDown();
        Assert.assertTrue("Timed out waiting for permission update", resume.await(10,
            TimeUnit.SECONDS));
      }
      return invocation.callRealMethod();
    }).when(observedStore).has(heldTransactionId);
    ReflectUtils.setFieldValue(chainManager, "transactionStore", observedStore);
    ExecutorService worker = Executors.newSingleThreadExecutor();
    ReflectUtils.setFieldValue(dbManager, "isRunRePushThread", true);
    Future<?> repush = worker.submit(
        (Runnable) ReflectUtils.getFieldObject(dbManager, "rePushLoop"));
    try {
      Assert.assertTrue("Repush did not reach the handoff after peek", peeked.await(10,
          TimeUnit.SECONDS));
      Assert.assertEquals(Collections.singletonList(tx), new ArrayList<>(pushing));
      BlockCapsule block;
      if (discardDuringGeneration) {
        Assert.assertTrue(dbManager.pushTransaction(update));
        boolean originalSort = Args.getInstance().isOpenTransactionSort();
        Args.getInstance().setOpenTransactionSort(false);
        try {
          synchronized (dbManager) {
            Param.Miner miner = Param.getInstance().new Miner(witnessKey,
                ByteString.copyFrom(witness), ByteString.copyFrom(witness));
            block = dbManager.generateBlock(miner, time + 3000, Long.MAX_VALUE);
            Assert.assertNotNull(block);
            Assert.assertEquals(1, block.getTransactions().size());
            Assert.assertEquals(update.getTransactionId(),
                block.getTransactions().get(0).getTransactionId());
            Assert.assertTrue(dbManager.getRePushTransactions().isEmpty());
            Assert.assertTrue("generateBlock discarded the held transaction before clearing its "
                + "verification cache", held.isVerified());
            dbManager.pushBlock(block);
          }
        } finally {
          Args.getInstance().setOpenTransactionSort(originalSort);
        }
      } else {
        Map<ByteString, String> keys = Maps.newHashMap();
        keys.put(ByteString.copyFrom(witness), privateKey);
        block = blockWithTransfer(time + 3000, parent.getNum() + 1,
            parent.getBlockId().getByteString(), keys, update);
        dbManager.pushBlock(block);
      }

      Assert.assertEquals(block.getBlockId(), chainManager.getHeadBlockId());
      Assert.assertEquals(newAddress, chainManager.getAccountStore().get(owner)
          .getPermissionById(0).getKeys(0).getAddress());
      Assert.assertTrue(dbManager.getPendingTransactions().isEmpty());
      Assert.assertTrue(dbManager.getRePushTransactions().isEmpty());
      Set<String> owners = (Set<String>) ReflectUtils.getFieldObject(dbManager, "ownerAddressSet");
      Assert.assertTrue("The queued transaction must retain the owner marker",
          owners.contains(ByteArray.toHexString(owner)));
      TransactionCapsule uncached = new TransactionCapsule(held.getInstance());
      assertThrows(ValidateSignatureException.class, () -> uncached.validateSignature(
          chainManager.getAccountStore(), chainManager.getDynamicPropertiesStore()));

      dbManager.stopRePushThread();
      resume.countDown();
      repush.get(10, TimeUnit.SECONDS);

      Assert.assertTrue("A removed transaction signed by the revoked key must not enter pending",
          dbManager.getPendingTransactions().isEmpty());
      Assert.assertFalse(held.isVerified());
      Assert.assertTrue(pushing.isEmpty());
      Assert.assertEquals(Collections.singletonList(2), queuedDuringVerification);
    } finally {
      dbManager.stopRePushThread();
      resume.countDown();
      worker.shutdownNow();
      Assert.assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
      ReflectUtils.setFieldValue(chainManager, "transactionStore", originalStore);
    }

    TransactionCapsule replacement = new TransactionCapsule(
        held.getInstance().toBuilder().clearSignature().build());
    replacement.sign(newKey.getPrivKeyBytes());
    Assert.assertTrue(replacement.validateSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore()));
    TransactionCapsule cachedReplacement = spy(replacement);
    doAnswer(invocation -> {
      Assert.assertFalse("Repush must preserve the original verification outside the Manager lock",
          Thread.holdsLock(dbManager));
      return invocation.callRealMethod();
    }).when(cachedReplacement).validatePubSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());

    dbManager.rePush(cachedReplacement);

    Assert.assertTrue(dbManager.getPendingTransactions().contains(cachedReplacement));
    Assert.assertTrue(pushing.isEmpty());
    verify(cachedReplacement, times(1)).validatePubSignature(chainManager.getAccountStore(),
        chainManager.getDynamicPropertiesStore());
  }

  @Test
  public void pendingManagerPreservesUnexpiredVerificationCache() throws Exception {
    dbManager.stopRePushThread();
    TransactionCapsule pending = new TransactionCapsule(TransferContract.newBuilder().build(),
        ContractType.TransferContract);
    TransactionCapsule repush = new TransactionCapsule(TransferContract.newBuilder().setAmount(1)
        .build(), ContractType.TransferContract);
    pending.setVerified(true);
    repush.setVerified(true);
    pending.setTime(Long.MAX_VALUE);
    repush.setTime(Long.MAX_VALUE);
    dbManager.getPendingTransactions().add(pending);
    dbManager.getRePushTransactions().add(repush);

    try (PendingManager ignored = new PendingManager(dbManager)) {
      // Closing transfers the pending transaction and retains the unexpired repush entry.
    }

    Assert.assertTrue(dbManager.getPendingTransactions().isEmpty());
    Assert.assertEquals(2, dbManager.getRePushTransactions().size());
    Assert.assertTrue(dbManager.getRePushTransactions().contains(pending));
    Assert.assertTrue(dbManager.getRePushTransactions().contains(repush));
    Assert.assertTrue(pending.isVerified());
    Assert.assertTrue(repush.isVerified());
  }

  @Test
  public void testGetCachedTransactionSize() throws Exception {
    BlockingQueue<TransactionCapsule> pushQ = new LinkedBlockingQueue<>();
    pushQ.add(new TransactionCapsule(Protocol.Transaction.getDefaultInstance()));
    Field pushField = Manager.class.getDeclaredField("pushTransactionQueue");
    pushField.setAccessible(true);
    pushField.set(dbManager, pushQ);

    dbManager.getPendingTransactions().clear();
    dbManager.getPendingTransactions().add(
        new TransactionCapsule(Protocol.Transaction.getDefaultInstance()));
    dbManager.getPendingTransactions().add(
        new TransactionCapsule(Protocol.Transaction.getDefaultInstance()));

    dbManager.getRePushTransactions().clear();

    // 1 (push) + 2 (pending) + 0 (rePush) = 3
    Assert.assertEquals(3, dbManager.getCachedTransactionSize());

    // cleanup
    pushQ.clear();
    dbManager.getPendingTransactions().clear();
  }

  @Test
  public void testIsTooManyPendingIncludesPushQueue() throws Exception {
    int threshold = Args.getInstance().getMaxTransactionPendingSize();

    BlockingQueue<TransactionCapsule> pushQ = new LinkedBlockingQueue<>();
    Field pushField = Manager.class.getDeclaredField("pushTransactionQueue");
    pushField.setAccessible(true);
    pushField.set(dbManager, pushQ);

    dbManager.getPendingTransactions().clear();
    dbManager.getRePushTransactions().clear();

    for (int i = 0; i < threshold; i++) {
      dbManager.getPendingTransactions().add(
          new TransactionCapsule(Protocol.Transaction.getDefaultInstance()));
    }
    Assert.assertFalse(dbManager.isTooManyPending());

    pushQ.add(new TransactionCapsule(Protocol.Transaction.getDefaultInstance()));
    Assert.assertTrue(dbManager.isTooManyPending());

    // cleanup
    dbManager.getPendingTransactions().clear();
    pushQ.clear();
  }

  public void adjustBalance(AccountStore accountStore, byte[] accountAddress, long amount)
      throws BalanceInsufficientException {
    Commons.adjustBalance(accountStore, accountAddress, amount,
        chainManager.getDynamicPropertiesStore().disableJavaLangMath());
  }

  /**
   * Drives a real reorg and asserts what Manager posts to the jsonrpc filterCapsuleQueue.
   */
  @Test
  public void switchForkShouldPostFullNodeFilterForNewBranch() throws Exception {
    CommonParameter.getInstance().jsonRpcHttpFullNodeEnable = true;
    // The consumer thread only starts when isJsonRpcFilterEnabled() held at context startup; it
    // was false then, so the FilterCapsuleQueue bean is produce-only here and fully observable.

    // bootstrap a head with a known witness
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();
    ByteString addressByte = ByteString.copyFrom(address);
    chainManager.getAccountStore().put(addressByte.toByteArray(),
        new AccountCapsule(Protocol.Account.newBuilder().setAddress(addressByte).build()));
    WitnessCapsule witnessCapsule = new WitnessCapsule(addressByte);
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(addressByte);
    chainManager.getWitnessStore().put(address, witnessCapsule);
    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947843L, privateKey);
    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> keys = addTestWitnessAndAccount();
    keys.put(addressByte, key);

    // fund an owner; transfers go owner -> witness 'address' (an existing account)
    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    AccountCapsule ownerAccount = new AccountCapsule(
        Protocol.Account.newBuilder().setAddress(ByteString.copyFrom(owner)).build());
    ownerAccount.setBalance(1_000_000_000L);
    chainManager.getAccountStore().put(owner, ownerAccount);

    long t = 1533529947843L;
    long base = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();

    // common ancestor P (empty) — fork point and tapos reference
    BlockCapsule p = createTestBlockCapsule(t + 3000, base + 1,
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash().getByteString(), keys);
    dbManager.pushBlock(p);

    long expiration = t + 1_000_000L;
    FilterCapsuleQueue queue = context.getBean(FilterCapsuleQueue.class);

    // old branch: A carries a transfer; applied via the normal extend path
    BlockCapsule a = blockWithTransfer(t + 6000, base + 2, p.getBlockId().getByteString(), keys,
        transfer(owner, address, 1L, p, expiration));
    dbManager.pushBlock(a);
    Assert.assertEquals("control: head should be A after normal extend",
        a.getBlockId(), chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertTrue("control: normal-path block A's logs must reach FULL stream (added)",
        hasLogsFilterCapsule(queue, a, false));
    Assert.assertTrue("control: normal-path block A must reach the FULL block-filter stream",
        hasBlockFilterCapsule(queue, a));
    KhaosDatabase khaos = chainManager.getKhaosDb();
    Assert.assertSame(a, khaos.getBlock(a.getBlockId()));
    Assert.assertNotNull(a.getResult());

    // heavier competing branch P -> B1 -> B2, each carrying a transfer, to force switchFork
    BlockCapsule b1 = blockWithTransfer(t + 6001, base + 2, p.getBlockId().getByteString(), keys,
        transfer(owner, address, 2L, p, expiration));
    dbManager.pushBlock(b1); // num <= head -> kept in khaosDb, no switch yet
    KhaosDatabase.KhaosBlock storedB1 = khaos.getMiniStore().getByHash(b1.getBlockId());
    Assert.assertNull(ReflectUtils.getFieldObject(storedB1, "blk"));
    Assert.assertEquals(b1.getInstance(), khaos.getBlock(b1.getBlockId()).getInstance());
    Assert.assertNull(ReflectUtils.getFieldObject(storedB1, "blk"));
    BlockCapsule b2 = blockWithTransfer(t + 9000, base + 3, b1.getBlockId().getByteString(), keys,
        transfer(owner, address, 3L, p, expiration));
    dbManager.pushBlock(b2); // num > head & parent != head -> triggers switchFork

    Assert.assertEquals("reorg must switch the canonical head to the competing branch (B2)",
        b2.getBlockId(), chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    Assert.assertNotNull(storedB1.getBlk().getResult());
    Assert.assertNull(ReflectUtils.getFieldObject(storedB1, "rawData"));
    Assert.assertSame(b2, khaos.getBlock(b2.getBlockId()));
    Assert.assertEquals(b2.getBlockId(), khaos.getHeadId());

    // reorg withdraws the orphaned old-branch logs (removed=true)
    Assert.assertTrue("reorg: orphaned block A's logs must be withdrawn (removed=true)",
        hasLogsFilterCapsule(queue, a, true));
    // the fix: new canonical blocks' logs and block filters are delivered
    Assert.assertTrue("reorg: new canonical block B1's logs must reach FULL stream (added)",
        hasLogsFilterCapsule(queue, b1, false));
    Assert.assertTrue("reorg: new canonical block B2's logs must reach FULL stream (added)",
        hasLogsFilterCapsule(queue, b2, false));
    Assert.assertTrue("reorg: new canonical block B1 must reach the FULL block-filter stream",
        hasBlockFilterCapsule(queue, b1));
    Assert.assertTrue("reorg: new canonical block B2 must reach the FULL block-filter stream",
        hasBlockFilterCapsule(queue, b2));
  }

  /**
   * A fork switch re-applies the new branch on a rewound, diverged state, so any signature
   * verification cached on those transactions (isVerified) must be cleared to force
   * re-validation against the fork-chain state. Drives a real reorg and asserts that switchFork
   * resets isVerified on the transactions of the branch it switches to.
   */
  @Test
  public void switchForkShouldResetTransactionSignVerifiedOnNewBranch() throws Exception {
    // bootstrap a head with a known witness
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    final ECKey ecKey = ECKey.fromPrivate(privateKey);
    byte[] address = ecKey.getAddress();
    ByteString addressByte = ByteString.copyFrom(address);
    chainManager.getAccountStore().put(addressByte.toByteArray(),
        new AccountCapsule(Protocol.Account.newBuilder().setAddress(addressByte).build()));
    WitnessCapsule witnessCapsule = new WitnessCapsule(addressByte);
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(addressByte);
    chainManager.getWitnessStore().put(address, witnessCapsule);
    Block block = blockGenerate.getSignedBlock(
        witnessCapsule.getAddress(), 1533529947843L, privateKey);
    dbManager.pushBlock(new BlockCapsule(block));

    Map<ByteString, String> keys = addTestWitnessAndAccount();
    keys.put(addressByte, key);

    // fund an owner; transfers go owner -> witness 'address' (an existing account)
    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    AccountCapsule ownerAccount = new AccountCapsule(
        Protocol.Account.newBuilder().setAddress(ByteString.copyFrom(owner)).build());
    ownerAccount.setBalance(1_000_000_000L);
    chainManager.getAccountStore().put(owner, ownerAccount);

    long t = 1533529947843L;
    long base = chainManager.getDynamicPropertiesStore().getLatestBlockHeaderNumber();
    long expiration = t + 1_000_000L;

    // common ancestor P (empty) — fork point and tapos reference
    BlockCapsule p = createTestBlockCapsule(t + 3000, base + 1,
        chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash().getByteString(), keys);
    dbManager.pushBlock(p);

    // old branch: A extends P via the normal path and becomes head
    BlockCapsule a = blockWithTransfer(t + 6000, base + 2, p.getBlockId().getByteString(), keys,
        transfer(owner, address, 1L, p, expiration));
    dbManager.pushBlock(a);
    Assert.assertEquals("control: head should be A after normal extend",
        a.getBlockId(), chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());

    // heavier competing branch P -> B1 -> B2 forces switchFork; spy the tx on the branch we
    // switch to and pre-mark it verified to mimic a stale cache computed on a different state
    BlockCapsule b1 = blockWithTransfer(t + 6001, base + 2, p.getBlockId().getByteString(), keys,
        transfer(owner, address, 2L, p, expiration));
    dbManager.pushBlock(b1); // num <= head -> kept in khaosDb, no switch yet

    TransactionCapsule forkTx = transfer(owner, address, 3L, p, expiration);
    forkTx.setVerified(true);
    TransactionCapsule spyTx = spy(forkTx);
    BlockCapsule b2 = blockWithTransfer(t + 9000, base + 3, b1.getBlockId().getByteString(), keys,
        spyTx);
    dbManager.pushBlock(b2); // num > head & parent != head -> triggers switchFork

    Assert.assertEquals("reorg must switch the canonical head to the competing branch (B2)",
        b2.getBlockId(), chainManager.getDynamicPropertiesStore().getLatestBlockHeaderHash());
    // switchFork must clear the cached verification flag on the new branch's transaction so it
    // re-validates against the fork-chain state
    verify(spyTx, atLeastOnce()).setVerified(false);
  }

  @Test
  public void switchForkShouldRejectAncestorBelowSolidifiedBlock() throws Exception {
    checkForkSolidifiedBoundary(1, false);
  }

  @Test
  public void switchForkShouldRemoveProcessedBranchBelowSolidifiedBlock() throws Exception {
    checkForkSolidifiedBoundary(1, true);
  }

  @Test
  public void switchForkShouldAllowAncestorAtSolidifiedBlock() throws Exception {
    checkForkSolidifiedBoundary(0, false);
  }

  @Test
  public void switchForkShouldAllowAncestorAboveSolidifiedBlock() throws Exception {
    checkForkSolidifiedBoundary(-1, false);
  }

  private void checkForkSolidifiedBoundary(int solidifiedOffset, boolean processedFork)
      throws Exception {
    dbManager.stopRePushThread();
    byte[] witnessKey = ByteArray.fromHexString(privateKey);
    ByteString witness = ByteString.copyFrom(ECKey.fromPrivate(witnessKey).getAddress());
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(witness);
    long time = 1533529947843L;
    dbManager.pushBlock(new BlockCapsule(
        blockGenerate.getSignedBlock(witness, time, witnessKey)));
    Map<ByteString, String> keys = addTestWitnessAndAccount();
    keys.put(witness, privateKey);

    long base = chainManager.getHeadBlockNum();
    BlockCapsule parent = createTestBlockCapsule(time + 3000, base + 1,
        chainManager.getHeadBlockId().getByteString(), keys);
    dbManager.pushBlock(parent);
    BlockCapsule forkBlock = createTestBlockCapsule(time + 6001, base + 2,
        parent.getBlockId().getByteString(), keys);
    BlockCapsule forkHead = createTestBlockCapsule(time + 9001, base + 3,
        forkBlock.getBlockId().getByteString(), keys);
    BlockCapsule newHead = createTestBlockCapsule(time + 12000, base + 4,
        forkHead.getBlockId().getByteString(), keys);
    BlockCapsule oldBlock = createTestBlockCapsule(time + 6000, base + 2,
        parent.getBlockId().getByteString(), keys);
    dbManager.pushBlock(oldBlock);
    BlockCapsule oldHead = createTestBlockCapsule(time + 9000, base + 3,
        oldBlock.getBlockId().getByteString(), keys);
    dbManager.pushBlock(oldHead);

    dbManager.pushBlock(forkBlock);
    dbManager.pushBlock(forkHead);
    long solidified = parent.getNum() + solidifiedOffset;
    chainManager.getDynamicPropertiesStore().saveLatestSolidifiedBlockNum(solidified);
    KhaosDatabase khaos = chainManager.getKhaosDb();
    if (processedFork) {
      // Model a cached prefix retained from a previously executed branch.
      khaos.getMiniStore().getByHash(forkBlock.getBlockId()).commit(forkBlock);
    }
    // The ancestor can still be cached after the solidified height advances past it.
    Assert.assertNotNull(khaos.getMiniStore().getByHash(parent.getBlockId()));

    if (solidifiedOffset > 0) {
      int snapshots = dbManager.getRevokingStore().size();
      assertThrows(BadBlockException.class, () -> dbManager.pushBlock(newHead));

      Assert.assertEquals(oldHead.getBlockId(), chainManager.getHeadBlockId());
      Assert.assertEquals(solidified,
          chainManager.getDynamicPropertiesStore().getLatestSolidifiedBlockNum());
      Assert.assertEquals(snapshots, dbManager.getRevokingStore().size());
      Assert.assertEquals(oldHead.getBlockId(), khaos.getHeadId());
      for (BlockCapsule block : Arrays.asList(parent, oldBlock, oldHead)) {
        Assert.assertTrue(chainManager.getBlockStore().has(block.getBlockId().getBytes()));
        Assert.assertEquals(block.getBlockId(), chainManager.getBlockIdByNum(block.getNum()));
        Assert.assertNotNull(khaos.getMiniStore().getByHash(block.getBlockId()));
      }
      for (BlockCapsule block : Arrays.asList(forkBlock, forkHead, newHead)) {
        Assert.assertNull(khaos.getMiniStore().getByHash(block.getBlockId()));
      }

      BlockCapsule honestNext = createTestBlockCapsule(time + 12000, base + 4,
          oldHead.getBlockId().getByteString(), keys);
      dbManager.pushBlock(honestNext);
      Assert.assertEquals(honestNext.getBlockId(), chainManager.getHeadBlockId());
      Assert.assertEquals(honestNext.getBlockId(), khaos.getHeadId());
    } else {
      dbManager.pushBlock(newHead);
      Assert.assertEquals(newHead.getBlockId(), chainManager.getHeadBlockId());
      Assert.assertEquals(newHead.getBlockId(), khaos.getHeadId());
      Assert.assertEquals(forkBlock.getBlockId(),
          chainManager.getBlockIdByNum(forkBlock.getNum()));
      Assert.assertEquals(forkHead.getBlockId(), chainManager.getBlockIdByNum(forkHead.getNum()));
    }
  }

  @Test
  public void switchForkShouldRestoreOldBranchAfterRuntimeException() throws Exception {
    checkForkRecovery(false, false);
  }

  @Test
  public void switchForkShouldPropagateOldBranchRestoreFailure() throws Exception {
    checkForkRecovery(true, false);
  }

  @Test
  public void switchForkShouldRetryOldBlockAfterRestoreFailure() throws Exception {
    checkForkRecovery(true, true);
  }

  @Test
  public void switchForkShouldRollBackCommittedPrefixWhenRetryFails() throws Exception {
    checkForkRecovery(true, false, ForkRetryFailure.HEAD);
  }

  @Test
  public void switchForkShouldKeepAncestorWhenFirstReplayFails() throws Exception {
    checkForkRecovery(true, false, ForkRetryFailure.PREFIX);
  }

  private enum ForkRetryFailure {
    NONE, PREFIX, HEAD
  }

  private void checkForkRecovery(boolean failRestore, boolean retryOldHead) throws Exception {
    checkForkRecovery(failRestore, retryOldHead, ForkRetryFailure.NONE);
  }

  private void checkForkRecovery(boolean failRestore, boolean retryOldHead,
      ForkRetryFailure retryFailure) throws Exception {
    // Assert committed chain state without concurrently replaying pending transactions.
    dbManager.stopRePushThread();
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    ByteString address = ByteString.copyFrom(ECKey.fromPrivate(privateKey).getAddress());
    chainManager.getAccountStore().put(address.toByteArray(),
        new AccountCapsule(Protocol.Account.newBuilder().setAddress(address).build()));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(address);
    chainManager.getWitnessStore().put(address.toByteArray(), new WitnessCapsule(address));
    long time = 1533529947843L;
    dbManager.pushBlock(new BlockCapsule(
        blockGenerate.getSignedBlock(address, time, privateKey)));
    Map<ByteString, String> keys = addTestWitnessAndAccount();
    keys.put(address, key);

    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    byte[] receiver = new ECKey(Utils.getRandom()).getAddress();
    AccountCapsule ownerAccount = new AccountCapsule(Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(1_000_000_000L).build());
    chainManager.getAccountStore().put(owner, ownerAccount);
    chainManager.getAccountStore().put(receiver, new AccountCapsule(Account.newBuilder()
        .setAddress(ByteString.copyFrom(receiver)).build()));

    long base = chainManager.getHeadBlockNum();
    BlockCapsule parent = createTestBlockCapsule(time + 3000, base + 1,
        chainManager.getHeadBlockId().getByteString(), keys);
    dbManager.pushBlock(parent);
    long expiration = time + 1_000_000L;
    TransactionCapsule oldTx = transfer(owner, receiver, 11L, parent, expiration);
    TransactionCapsule forkTx = transfer(owner, receiver, 22L, parent, expiration);
    TransactionCapsule newHeadTx = transfer(owner, receiver, 33L, parent, expiration);
    for (TransactionCapsule tx : Arrays.asList(oldTx, forkTx, newHeadTx)) {
      tx.sign(ownerKey.getPrivKeyBytes());
    }
    // Decode signed blocks as on the receive path; do not bypass transaction verification.
    BlockCapsule oldHead = new BlockCapsule(blockWithTransfer(time + 6000, base + 2,
        parent.getBlockId().getByteString(), keys, oldTx).getData());
    dbManager.pushBlock(oldHead);
    long oldOwnerBalance = chainManager.getAccountStore().get(owner).getBalance();
    Assert.assertEquals(11L, chainManager.getAccountStore().get(receiver).getBalance());
    BlockCapsule fork = new BlockCapsule(blockWithTransfer(time + 6001, base + 2,
        parent.getBlockId().getByteString(), keys, forkTx).getData());
    dbManager.pushBlock(fork);
    BlockCapsule newHead = new BlockCapsule(blockWithTransfer(time + 9000, base + 3,
        fork.getBlockId().getByteString(), keys, newHeadTx).getData());
    RuntimeException failure = new IllegalStateException("injected fork block write failure");
    RuntimeException restoreFailure =
        new IllegalStateException("injected old block write failure");
    RuntimeException replayFailure = new IllegalStateException("injected retry write failure");
    BlockStore originalBlockStore = chainManager.getBlockStore();
    BlockStore failingBlockStore = spy(originalBlockStore);
    AtomicInteger forkWrites = new AtomicInteger();
    AtomicInteger restoreWrites = new AtomicInteger();
    AtomicInteger prefixWrites = new AtomicInteger();
    // Inject failures after real execution and a snapshot write to exercise session rollback.
    doAnswer(invocation -> {
      invocation.callRealMethod();
      BlockCapsule written = invocation.getArgument(1);
      if (written.getBlockId().equals(newHead.getBlockId())) {
        int writes = forkWrites.getAndIncrement();
        if (writes == 0) {
          throw failure;
        }
        if (writes == 1 && retryFailure == ForkRetryFailure.HEAD) {
          throw replayFailure;
        }
      }
      if (written.getBlockId().equals(fork.getBlockId())
          && prefixWrites.getAndIncrement() == 1 && retryFailure == ForkRetryFailure.PREFIX) {
        throw replayFailure;
      }
      if (failRestore && written.getBlockId().equals(oldHead.getBlockId())
          && restoreWrites.getAndIncrement() == 0) {
        throw restoreFailure;
      }
      return null;
    }).when(failingBlockStore).put(any(byte[].class), any(BlockCapsule.class));
    ReflectUtils.setFieldValue(chainManager, "blockStore", failingBlockStore);
    boolean jsonRpcEnabled = CommonParameter.getInstance().jsonRpcHttpFullNodeEnable;
    try {
      RuntimeException thrown = assertThrows(RuntimeException.class,
          () -> dbManager.pushBlock(newHead));
      KhaosDatabase khaos = chainManager.getKhaosDb();
      Assert.assertNotNull(khaos.getMiniStore().getByHash(fork.getBlockId()));
      Assert.assertNull(khaos.getMiniStore().getByHash(newHead.getBlockId()));
      Assert.assertFalse(originalBlockStore.has(newHead.getBlockId().getBytes()));
      Assert.assertFalse(chainManager.getTransactionStore()
          .has(forkTx.getTransactionId().getBytes()));
      Assert.assertFalse(chainManager.getTransactionStore()
          .has(newHeadTx.getTransactionId().getBytes()));

      BlockCapsule retry;
      if (failRestore) {
        Assert.assertSame(restoreFailure, thrown);
        Assert.assertArrayEquals(new Throwable[]{failure}, thrown.getSuppressed());
        Assert.assertEquals(parent.getBlockId(), chainManager.getHeadBlockId());
        Assert.assertEquals(parent.getBlockId(), khaos.getHeadId());
        Assert.assertEquals(parent.getBlockId(), chainManager.getBlockIdByNum(parent.getNum()));
        Assert.assertEquals(0L, chainManager.getAccountStore().get(receiver).getBalance());
        Assert.assertEquals(1_000_000_000L, chainManager.getAccountStore().get(owner).getBalance());
        Assert.assertFalse(originalBlockStore.has(oldHead.getBlockId().getBytes()));
        Assert.assertFalse(chainManager.getTransactionStore()
            .has(oldTx.getTransactionId().getBytes()));
        retry = retryOldHead ? new BlockCapsule(oldHead.getData())
            : new BlockCapsule(createTestBlockCapsule(time + 12000, base + 3,
                oldHead.getBlockId().getByteString(), keys).getData());
      } else {
        Assert.assertSame(failure, thrown);
        Assert.assertEquals(oldHead.getBlockId(), chainManager.getHeadBlockId());
        Assert.assertEquals(oldHead.getBlockId(), khaos.getHeadId());
        Assert.assertEquals(oldHead.getBlockId(), chainManager.getBlockIdByNum(oldHead.getNum()));
        Assert.assertEquals(11L, chainManager.getAccountStore().get(receiver).getBalance());
        Assert.assertEquals(oldOwnerBalance,
            chainManager.getAccountStore().get(owner).getBalance());
        Assert.assertTrue(chainManager.getTransactionStore()
            .has(oldTx.getTransactionId().getBytes()));
        retry = new BlockCapsule(newHead.getData());
      }

      if (retryFailure != ForkRetryFailure.NONE) {
        // The database is at the ancestor, but the previously committed fork is still cached.
        Assert.assertTrue(khaos.getMiniStore().getByHash(fork.getBlockId()).isProcessed());
        Assert.assertTrue(khaos.getBranch(fork.getBlockId(), chainManager.getHeadBlockId())
            .getValue().isEmpty());
        CommonParameter.getInstance().jsonRpcHttpFullNodeEnable = true;
        FilterCapsuleQueue queue = context.getBean(FilterCapsuleQueue.class);
        RuntimeException retryThrown = assertThrows(RuntimeException.class,
            () -> dbManager.pushBlock(new BlockCapsule(newHead.getData())));
        Assert.assertSame(replayFailure, retryThrown);

        Assert.assertEquals(parent.getBlockId(), chainManager.getHeadBlockId());
        Assert.assertEquals(parent.getBlockId(), khaos.getHeadId());
        Assert.assertEquals(parent.getBlockId(), chainManager.getBlockIdByNum(parent.getNum()));
        Assert.assertEquals(0L, chainManager.getAccountStore().get(receiver).getBalance());
        Assert.assertEquals(1_000_000_000L,
            chainManager.getAccountStore().get(owner).getBalance());
        Assert.assertFalse(originalBlockStore.has(fork.getBlockId().getBytes()));
        Assert.assertFalse(chainManager.getTransactionStore()
            .has(forkTx.getTransactionId().getBytes()));
        Assert.assertFalse(originalBlockStore.has(newHead.getBlockId().getBytes()));
        Assert.assertFalse(chainManager.getTransactionStore()
            .has(newHeadTx.getTransactionId().getBytes()));
        Assert.assertFalse(chainManager.getTransactionStore()
            .has(oldTx.getTransactionId().getBytes()));
        Assert.assertNull(khaos.getMiniStore().getByHash(newHead.getBlockId()));
        Assert.assertFalse(hasBlockFilterCapsule(queue, fork));
        Assert.assertFalse(hasLogsFilterCapsule(queue, fork, false));
        Assert.assertFalse(hasBlockFilterCapsule(queue, newHead));
        Assert.assertFalse(hasLogsFilterCapsule(queue, newHead, false));

        // A later retry must continue from the actual head and apply each transfer once.
        dbManager.pushBlock(new BlockCapsule(newHead.getData()));
        Assert.assertEquals(newHead.getBlockId(), chainManager.getHeadBlockId());
        Assert.assertEquals(newHead.getBlockId(), khaos.getHeadId());
        Assert.assertEquals(55L, chainManager.getAccountStore().get(receiver).getBalance());
        Assert.assertTrue(chainManager.getTransactionStore()
            .has(newHeadTx.getTransactionId().getBytes()));
        Assert.assertEquals(1L, queue.stream()
            .filter(c -> c instanceof BlockFilterCapsule)
            .map(c -> (BlockFilterCapsule) c)
            .filter(c -> !c.isSolidified()
                && fork.getBlockId().toString().equals(c.getBlockHash())).count());
        return;
      }

      dbManager.pushBlock(retry);

      Assert.assertEquals(retry.getBlockId(), chainManager.getHeadBlockId());
      Assert.assertEquals(retry.getBlockId(), khaos.getHeadId());
      Assert.assertEquals(retry.getBlockId(), chainManager.getBlockIdByNum(retry.getNum()));
      Assert.assertTrue(originalBlockStore.has(retry.getBlockId().getBytes()));
      Assert.assertEquals(failRestore ? oldHead.getBlockId() : fork.getBlockId(),
          chainManager.getBlockIdByNum(oldHead.getNum()));
      Assert.assertEquals(failRestore ? 11L : 55L,
          chainManager.getAccountStore().get(receiver).getBalance());
      Assert.assertEquals(failRestore,
          chainManager.getTransactionStore().has(oldTx.getTransactionId().getBytes()));
      Assert.assertEquals(!failRestore,
          chainManager.getTransactionStore().has(forkTx.getTransactionId().getBytes()));
      Assert.assertEquals(!failRestore,
          chainManager.getTransactionStore().has(newHeadTx.getTransactionId().getBytes()));
      GrpcAPI.TransactionInfoList receipts =
          dbManager.getTransactionInfoByBlockNum(oldHead.getNum());
      Assert.assertEquals(1, receipts.getTransactionInfoCount());
      Assert.assertEquals(failRestore ? oldTx.getTransactionId().getByteString()
          : forkTx.getTransactionId().getByteString(), receipts.getTransactionInfo(0).getId());
      if (failRestore) {
        Assert.assertEquals(oldOwnerBalance,
            chainManager.getAccountStore().get(owner).getBalance());
      }
    } finally {
      CommonParameter.getInstance().jsonRpcHttpFullNodeEnable = jsonRpcEnabled;
      ReflectUtils.setFieldValue(chainManager, "blockStore", originalBlockStore);
    }
  }

  @Test
  public void authsRejectedFromPendingButAcceptedInBlock() throws Exception {
    String key = PublicMethod.getRandomPrivateKey();
    byte[] privateKey = ByteArray.fromHexString(key);
    ByteString address = ByteString.copyFrom(ECKey.fromPrivate(privateKey).getAddress());
    chainManager.getAccountStore().put(address.toByteArray(),
        new AccountCapsule(Account.newBuilder().setAddress(address).build()));
    chainManager.getWitnessScheduleStore().saveActiveWitnesses(new ArrayList<>());
    chainManager.addWitness(address);
    chainManager.getWitnessStore().put(address.toByteArray(), new WitnessCapsule(address));
    long time = 1533529947843L;
    dbManager.pushBlock(new BlockCapsule(
        blockGenerate.getSignedBlock(address, time, privateKey)));
    Map<ByteString, String> keys = addTestWitnessAndAccount();
    keys.put(address, key);

    ECKey ownerKey = new ECKey(Utils.getRandom());
    byte[] owner = ownerKey.getAddress();
    chainManager.getAccountStore().put(owner, new AccountCapsule(Account.newBuilder()
        .setAddress(ByteString.copyFrom(owner)).setBalance(1_000_000_000L).build()));
    BlockCapsule parent = createTestBlockCapsule(time + 3000, chainManager.getHeadBlockNum() + 1,
        chainManager.getHeadBlockId().getByteString(), keys);
    dbManager.pushBlock(parent);

    Transaction base = transfer(owner, address.toByteArray(), 1L, parent, time + 1_000_000L)
        .getInstance();
    Transaction withAuths = base.toBuilder().setRawData(base.getRawData().toBuilder()
        .addAuths(Protocol.authority.getDefaultInstance())).build();
    ContractValidateException pending = assertThrows(ContractValidateException.class,
        () -> dbManager.pushTransaction(new TransactionCapsule(withAuths)));
    Assert.assertEquals(ContractValidateException.class, pending.getClass());
    Assert.assertEquals("Transaction auths are not supported.", pending.getMessage());

    TransactionCapsule signed = new TransactionCapsule(withAuths);
    signed.sign(ownerKey.getPrivKeyBytes());
    BlockCapsule block = new BlockCapsule(blockWithTransfer(time + 6000, parent.getNum() + 1,
        parent.getBlockId().getByteString(), keys, signed).getData());
    dbManager.pushBlock(block);

    Assert.assertEquals(block.getBlockId(), chainManager.getHeadBlockId());
    Assert.assertTrue(chainManager.getTransactionStore()
        .has(signed.getTransactionId().getBytes()));
  }

  @Test
  public void accountCreateNonNormalTypeRejectedFromPending() {
    Assert.assertTrue(accountCreate(AccountType.Contract).isAccountCreateNonNormalType());
    Assert.assertTrue(accountCreate(AccountType.AssetIssue).isAccountCreateNonNormalType());
    Assert.assertFalse(accountCreate(AccountType.Normal).isAccountCreateNonNormalType());

    ContractValidateException thrown = assertThrows(ContractValidateException.class,
        () -> dbManager.pushTransaction(accountCreate(AccountType.Contract)));
    Assert.assertEquals("AccountCreateContract only supports the Normal account type.",
        thrown.getMessage());
  }

  private TransactionCapsule accountCreate(AccountType type) {
    AccountContract.AccountCreateContract contract =
        AccountContract.AccountCreateContract.newBuilder().setType(type).build();
    return new TransactionCapsule(contract, ContractType.AccountCreateContract);
  }

  private TransactionCapsule transfer(byte[] owner, byte[] to, long amount,
      BlockCapsule refBlock, long expiration) {
    TransferContract contract = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom(owner))
        .setToAddress(ByteString.copyFrom(to))
        .setAmount(amount).build();
    TransactionCapsule tx = new TransactionCapsule(contract, ContractType.TransferContract);
    tx.setReference(refBlock.getNum(), refBlock.getBlockId().getBytes());
    tx.setExpiration(expiration);
    return tx;
  }

  private BlockCapsule blockWithTransfer(long time, long number, ByteString parentHash,
      Map<ByteString, String> keys, TransactionCapsule tx) {
    ByteString witnessAddress = dposSlot.getScheduledWitness(dposSlot.getSlot(time));
    BlockCapsule blockCapsule = new BlockCapsule(number, Sha256Hash.wrap(parentHash), time,
        witnessAddress);
    blockCapsule.addTransaction(tx);
    blockCapsule.generatedByMyself = true;
    blockCapsule.setMerkleRoot();
    blockCapsule.sign(ByteArray.fromHexString(keys.get(witnessAddress)));
    return blockCapsule;
  }

  private boolean hasLogsFilterCapsule(FilterCapsuleQueue queue, BlockCapsule b,
      boolean removed) {
    String blockHash = b.getBlockId().toString();
    return queue.stream()
        .filter(c -> c instanceof LogsFilterCapsule)
        .map(c -> (LogsFilterCapsule) c)
        .anyMatch(c -> !c.isSolidified() && c.isRemoved() == removed
            && blockHash.equals(c.getBlockHash()));
  }

  private boolean hasBlockFilterCapsule(FilterCapsuleQueue queue,
      BlockCapsule b) {
    String blockHash = b.getBlockId().toString();
    return queue.stream()
        .filter(c -> c instanceof BlockFilterCapsule)
        .map(c -> (BlockFilterCapsule) c)
        .anyMatch(c -> !c.isSolidified() && blockHash.equals(c.getBlockHash()));
  }
}
