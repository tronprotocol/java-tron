package org.tron.core.capsule;

import static org.tron.protos.Protocol.Transaction.Result.contractResult.BAD_JUMP_DESTINATION;
import static org.tron.protos.Protocol.Transaction.Result.contractResult.PRECOMPILED_CONTRACT;
import static org.tron.protos.Protocol.Transaction.Result.contractResult.SUCCESS;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import java.math.BigInteger;
import java.security.SignatureException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;
import org.tron.common.BaseTest;
import org.tron.common.TestConstants;
import org.tron.common.crypto.ECKey;
import org.tron.common.es.ExecutorServiceManager;
import org.tron.common.utils.ByteUtil;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.StringUtil;
import org.tron.core.Wallet;
import org.tron.core.config.args.Args;
import org.tron.core.exception.SignatureFormatException;
import org.tron.core.exception.ValidateSignatureException;
import org.tron.core.store.AccountStore;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.protos.Protocol.AccountType;
import org.tron.protos.Protocol.Key;
import org.tron.protos.Protocol.Permission;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.Transaction.Result;
import org.tron.protos.Protocol.Transaction.Result.contractResult;
import org.tron.protos.Protocol.Transaction.raw;
import org.tron.protos.contract.BalanceContract.TransferContract;

@Slf4j
public class TransactionCapsuleTest extends BaseTest {

  private static String OWNER_ADDRESS;

  @BeforeClass
  public static void init() {
    Args.setParam(new String[]{"-d", dbPath()}, TestConstants.TEST_CONF);
    OWNER_ADDRESS = Wallet.getAddressPreFixString() + "03702350064AD5C1A8AA6B4D74B051199CFF8EA7";
  }

  /**
   * create temp Capsule test need.
   */
  @Before
  public void createAccountCapsule() {
    AccountCapsule ownerCapsule = new AccountCapsule(ByteString.copyFromUtf8("owner"),
        StringUtil.hexString2ByteString(OWNER_ADDRESS), AccountType.Normal, 10_000_000_000L);
    dbManager.getAccountStore().put(ownerCapsule.createDbKey(), ownerCapsule);
  }

  @Test
  public void trxCapsuleClearTest() {
    Transaction tx = Transaction.newBuilder()
        .addRet(Result.newBuilder().setContractRet(contractResult.OUT_OF_TIME).build()).build();
    TransactionCapsule trxCap = new TransactionCapsule(tx);
    Result.contractResult contractResult = trxCap.getContractResult();
    trxCap.resetResult();
    Assert.assertEquals(trxCap.getInstance().getRetCount(), 0);
    trxCap.setResultCode(contractResult);
    Assert.assertEquals(trxCap.getInstance()
        .getRet(0).getContractRet(), Result.contractResult.OUT_OF_TIME);
  }

  @Test
  public void shouldGateStrictSignatureLength() throws Exception {
    byte[] hash = new byte[32];
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    Permission permission = permissionFor(key);
    ByteString signature = ByteString.copyFrom(key.Base64toBytes(key.signHash(hash)));
    for (int length = 65; length <= 68; length++) {
      ByteString padded = signature.concat(ByteString.copyFrom(new byte[length - 65]));
      for (boolean strict : new boolean[]{false, true}) {
        Assert.assertEquals(1L, TransactionCapsule.checkWeight(
            permission, Arrays.asList(padded), hash, null, strict));
      }
    }
    ByteString padded = signature.concat(ByteString.copyFrom(new byte[4]));

    Assert.assertEquals(1L, TransactionCapsule.checkWeight(
        permission, Arrays.asList(signature), hash, null, true));
    Assert.assertEquals(1L, TransactionCapsule.checkWeight(
        permission, Arrays.asList(padded), hash, null, false));
    Assert.assertThrows(SignatureFormatException.class,
        () -> TransactionCapsule.checkWeight(
            permission, Arrays.asList(padded), hash, null, true));
  }

  @Test
  public void shouldRejectInvalidComponentsInStrictMode() {
    byte[] hash = new byte[32];
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    Permission permission = permissionFor(key);
    byte[] signature = key.Base64toBytes(key.signHash(hash));
    BigInteger curveOrder = ECKey.CURVE.getN();

    for (BigInteger invalidScalar : Arrays.asList(
        BigInteger.ZERO, curveOrder, curveOrder.add(BigInteger.ONE))) {
      assertStrictComponentRejected(permission, hash,
          replaceScalar(signature, 0, invalidScalar));
      assertStrictComponentRejected(permission, hash,
          replaceScalar(signature, 32, invalidScalar));
    }

    for (byte invalidV : new byte[]{8, 26, 35}) {
      byte[] invalidSignature = Arrays.copyOf(signature, signature.length);
      invalidSignature[64] = invalidV;
      assertStrictComponentRejected(permission, hash, invalidSignature);
    }
  }

  @Test
  public void testCheckWeightRejectsInfinityInStrictMode() throws Exception {
    byte[] hash = new byte[32];
    hash[31] = 1;
    byte[] signature = new byte[65];
    System.arraycopy(ByteUtil.bigIntegerToBytes(
        ECKey.CURVE.getG().getAffineXCoord().toBigInteger(), 32), 0, signature, 0, 32);
    signature[63] = 1;
    Permission permission = Permission.newBuilder()
        .setThreshold(1)
        .addKeys(Key.newBuilder()
            .setAddress(StringUtil.hexString2ByteString(
                "41dcc703c0e500b653ca82273b7bfad8045d85a470"))
            .setWeight(1))
        .build();
    List<ByteString> signatures = Arrays.asList(ByteString.copyFrom(signature));

    Assert.assertEquals(1L, TransactionCapsule.checkWeight(
        permission, signatures, hash, null, false));
    Assert.assertThrows(SignatureException.class,
        () -> TransactionCapsule.checkWeight(permission, signatures, hash, null, true));
  }

  private byte[] replaceScalar(byte[] signature, int offset, BigInteger scalar) {
    byte[] result = Arrays.copyOf(signature, signature.length);
    System.arraycopy(ByteUtil.bigIntegerToBytes(scalar, 32), 0, result, offset, 32);
    return result;
  }

  private void assertStrictComponentRejected(Permission permission, byte[] hash,
      byte[] signature) {
    Assert.assertThrows(SignatureException.class,
        () -> TransactionCapsule.checkWeight(permission,
            Arrays.asList(ByteString.copyFrom(signature)), hash, null, true));
  }

  private Permission permissionFor(ECKey key) {
    return Permission.newBuilder()
        .setThreshold(1)
        .addKeys(Key.newBuilder()
            .setAddress(ByteString.copyFrom(key.getAddress()))
            .setWeight(1))
        .build();
  }

  @Test
  public void testRemoveRedundantRet() {
    Transaction.Builder transaction = Transaction.newBuilder().setRawData(raw.newBuilder()
        .addContract(Transaction.Contract.newBuilder().setType(ContractType.TriggerSmartContract))
        .setFeeLimit(1000000000)).build().toBuilder();
    transaction.addRet(Result.newBuilder().setContractRet(SUCCESS).build());
    transaction.addRet(Result.newBuilder().setContractRet(PRECOMPILED_CONTRACT).build());
    transaction.addRet(Result.newBuilder().setContractRet(BAD_JUMP_DESTINATION).build());
    TransactionCapsule transactionCapsule = new TransactionCapsule(transaction.build());
    transactionCapsule.removeRedundantRet();
    Assert.assertEquals(1, transactionCapsule.getInstance().getRetCount());
    Assert.assertEquals(SUCCESS, transactionCapsule.getInstance().getRet(0).getContractRet());
  }

  @Test
  public void slowVerify() {
    Logger capsuleLogger = (Logger) LoggerFactory.getLogger("capsule");
    Level originalLevel = capsuleLogger.getLevel();
    capsuleLogger.setLevel(Level.INFO);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    capsuleLogger.addAppender(appender);
    try {
      TransactionCapsule cap = new TransactionCapsule(Transaction.newBuilder().build());
      long startNs = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(51);
      cap.logSlowSigVerify(startNs);

      List<ILoggingEvent> warns = appender.list.stream()
          .filter(e -> e.getLevel() == Level.WARN)
          .collect(Collectors.toList());
      Assert.assertEquals("expected one WARN for a slow verify", 1, warns.size());
      String rendered = warns.get(0).getFormattedMessage();
      Assert.assertTrue("WARN should mention slow verify: " + rendered,
          rendered.contains("slow verify"));
      Assert.assertTrue("WARN should echo the txId: " + rendered,
          rendered.contains(cap.getTransactionId().toString()));
      Assert.assertTrue("WARN should include sigCount: " + rendered,
          rendered.contains("sigCount="));
      Assert.assertTrue("WARN should include cost in ms: " + rendered,
          rendered.contains("cost="));
      Assert.assertTrue("WARN should render ms suffix: " + rendered,
          rendered.contains(" ms"));
    } finally {
      appender.stop();
      capsuleLogger.detachAppender(appender);
      capsuleLogger.setLevel(originalLevel);
    }
  }

  @Test
  public void fastVerify() {
    Logger capsuleLogger = (Logger) LoggerFactory.getLogger("capsule");
    Level originalLevel = capsuleLogger.getLevel();
    capsuleLogger.setLevel(Level.INFO);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    capsuleLogger.addAppender(appender);
    try {
      TransactionCapsule cap = new TransactionCapsule(Transaction.newBuilder().build());
      cap.logSlowSigVerify(System.nanoTime());
      long warnCount = appender.list.stream()
          .filter(e -> e.getLevel() == Level.WARN)
          .count();
      Assert.assertEquals("no WARN should fire below the threshold", 0, warnCount);
    } finally {
      appender.stop();
      capsuleLogger.detachAppender(appender);
      capsuleLogger.setLevel(originalLevel);
    }
  }

  @Test
  public void shouldInvalidateVerificationCacheWhenRawDataChanges() throws Exception {
    List<Consumer<TransactionCapsule>> changes = Arrays.asList(
        capsule -> capsule.setReference(1L, new byte[32]),
        capsule -> capsule.setExpiration(2000L),
        TransactionCapsule::setTimestamp,
        capsule -> capsule.setTimestamp(2L),
        capsule -> capsule.setFeeLimit(2L));
    for (Consumer<TransactionCapsule> change : changes) {
      assertRawDataChangeInvalidatesSignature(change);
    }
  }

  private void assertRawDataChangeInvalidatesSignature(Consumer<TransactionCapsule> change)
      throws Exception {
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule capsule = new TransactionCapsule(createTransferTransaction(key));
    capsule.sign(key.getPrivKeyBytes());
    Assert.assertTrue(capsule.validateSignature(dbManager.getAccountStore(),
        dbManager.getDynamicPropertiesStore()));
    Assert.assertTrue(capsule.isVerified());
    Sha256Hash originalId = capsule.getTransactionId();
    List<ByteString> originalSignatures = capsule.getInstance().getSignatureList();

    change.accept(capsule);

    Assert.assertNotEquals(originalId, capsule.getTransactionId());
    Assert.assertEquals(originalSignatures, capsule.getInstance().getSignatureList());
    Assert.assertFalse(capsule.isVerified());
    Assert.assertThrows(ValidateSignatureException.class,
        () -> capsule.validateSignature(dbManager.getAccountStore(),
            dbManager.getDynamicPropertiesStore()));
    Assert.assertFalse(capsule.isVerified());
  }

  @Test
  public void shouldInvalidateVerificationCacheWhenSignatureIsAppended() throws Exception {
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule capsule = new TransactionCapsule(createTransferTransaction(key));
    capsule.sign(key.getPrivKeyBytes());
    Assert.assertTrue(capsule.validateSignature(dbManager.getAccountStore(),
        dbManager.getDynamicPropertiesStore()));
    Assert.assertTrue(capsule.isVerified());
    Sha256Hash originalId = capsule.getTransactionId();
    ByteString originalSignature = capsule.getInstance().getSignature(0);

    capsule.sign(key.getPrivKeyBytes());

    Assert.assertEquals(originalId, capsule.getTransactionId());
    Assert.assertEquals(2, capsule.getInstance().getSignatureCount());
    Assert.assertEquals(originalSignature, capsule.getInstance().getSignature(0));
    Assert.assertFalse(capsule.isVerified());
    Assert.assertThrows(ValidateSignatureException.class,
        () -> capsule.validateSignature(dbManager.getAccountStore(),
            dbManager.getDynamicPropertiesStore()));
    Assert.assertFalse(capsule.isVerified());
  }

  @Test
  public void shouldInvalidateVerificationCacheAfterInFlightValidation() throws Exception {
    assertMutationInvalidatesVerificationAfterInFlightValidation(
        capsule -> capsule.setVerified(false));
  }

  @Test
  public void shouldInvalidateVerificationCacheWhenFeeLimitChangesDuringValidation()
      throws Exception {
    TransactionCapsule capsule = assertMutationInvalidatesVerificationAfterInFlightValidation(
        transaction -> transaction.setFeeLimit(2L));

    Assert.assertEquals(2L, capsule.getFeeLimit());
    Assert.assertThrows(ValidateSignatureException.class,
        () -> capsule.validateSignature(dbManager.getAccountStore(),
            dbManager.getDynamicPropertiesStore()));
    Assert.assertFalse(capsule.isVerified());
  }

  @Test
  public void shouldInvalidateVerificationCacheWhenSigningDuringValidation() throws Exception {
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule capsule = assertMutationInvalidatesVerificationAfterInFlightValidation(
        transaction -> transaction.sign(key.getPrivKeyBytes()));

    Assert.assertEquals(2, capsule.getInstance().getSignatureCount());
    Assert.assertThrows(ValidateSignatureException.class,
        () -> capsule.validateSignature(dbManager.getAccountStore(),
            dbManager.getDynamicPropertiesStore()));
    Assert.assertFalse(capsule.isVerified());
  }

  @Test
  public void shouldKeepTransactionIdConsistentWhenRawDataChangesDuringHashing() throws Exception {
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule signed = new TransactionCapsule(createTransferTransaction(key));
    signed.sign(key.getPrivKeyBytes());
    Sha256Hash originalId = signed.getTransactionId();
    byte[] originalRawData = signed.getInstance().getRawData().toByteArray();
    // A fresh capsule retains the signatures but starts with an empty ID cache.
    TransactionCapsule capsule = new TransactionCapsule(signed.getInstance());
    CountDownLatch hashComputed = new CountDownLatch(1);
    CountDownLatch continueHash = new CountDownLatch(1);
    CountDownLatch mutationStarted = new CountDownLatch(1);
    ExecutorService workers = ExecutorServiceManager.newFixedThreadPool("transaction-id-test", 2);
    try {
      Future<Sha256Hash> calculation = workers.submit(() -> {
        try (MockedStatic<Sha256Hash> hashes =
            Mockito.mockStatic(Sha256Hash.class, Mockito.CALLS_REAL_METHODS)) {
          hashes.when(() -> Sha256Hash.of(originalRawData)).thenAnswer(invocation -> {
            Sha256Hash hash = (Sha256Hash) invocation.callRealMethod();
            hashComputed.countDown();
            Assert.assertTrue(continueHash.await(5, TimeUnit.SECONDS));
            return hash;
          });
          return capsule.getTransactionId();
        }
      });
      Assert.assertTrue(hashComputed.await(5, TimeUnit.SECONDS));
      Future<?> mutation = workers.submit(() -> {
        mutationStarted.countDown();
        capsule.setFeeLimit(2L);
      });
      Assert.assertTrue(mutationStarted.await(5, TimeUnit.SECONDS));
      boolean mutationCompletedDuringHash;
      try {
        mutation.get(100, TimeUnit.MILLISECONDS);
        mutationCompletedDuringHash = true;
      } catch (TimeoutException expected) {
        mutationCompletedDuringHash = false;
      }

      continueHash.countDown();
      Assert.assertEquals(originalId, calculation.get(5, TimeUnit.SECONDS));
      mutation.get(5, TimeUnit.SECONDS);
      Assert.assertEquals(2L, capsule.getFeeLimit());
      Sha256Hash updatedId = Sha256Hash.of(capsule.getInstance().getRawData().toByteArray());
      Assert.assertNotEquals(originalId, updatedId);
      Assert.assertEquals(updatedId, capsule.getTransactionId());
      Assert.assertFalse(capsule.isVerified());
      Assert.assertThrows(ValidateSignatureException.class,
          () -> capsule.validateSignature(dbManager.getAccountStore(),
              dbManager.getDynamicPropertiesStore()));
      Assert.assertFalse(capsule.isVerified());
      Assert.assertFalse(mutationCompletedDuringHash);
    } finally {
      continueHash.countDown();
      ExecutorServiceManager.shutdownAndAwaitTermination(workers, "transaction-id-test");
    }
  }

  @Test
  public void shouldReadCachedTransactionIdWhileSignatureValidationIsInProgress() throws Exception {
    CountDownLatch validationStarted = new CountDownLatch(1);
    CountDownLatch continueValidation = new CountDownLatch(1);
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule capsule = new TransactionCapsule(createTransferTransaction(key)) {
      @Override
      public boolean validatePubSignature(AccountStore accountStore,
          DynamicPropertiesStore dynamicPropertiesStore) throws ValidateSignatureException {
        boolean valid = super.validatePubSignature(accountStore, dynamicPropertiesStore);
        validationStarted.countDown();
        try {
          if (!continueValidation.await(5, TimeUnit.SECONDS)) {
            throw new ValidateSignatureException("timed out waiting to continue validation");
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new ValidateSignatureException("validation interrupted");
        }
        return valid;
      }
    };
    capsule.sign(key.getPrivKeyBytes());
    Sha256Hash cachedId = capsule.getTransactionId();
    ExecutorService workers = ExecutorServiceManager.newFixedThreadPool("cached-transaction-id", 2);
    try {
      Future<Boolean> validation = workers.submit(() -> capsule.validateSignature(
          dbManager.getAccountStore(), dbManager.getDynamicPropertiesStore()));
      Assert.assertTrue(validationStarted.await(5, TimeUnit.SECONDS));
      Future<Sha256Hash> read = workers.submit(capsule::getTransactionId);
      Assert.assertEquals(cachedId, read.get(1, TimeUnit.SECONDS));

      continueValidation.countDown();
      Assert.assertTrue(validation.get(5, TimeUnit.SECONDS));
      Assert.assertTrue(capsule.isVerified());
    } finally {
      continueValidation.countDown();
      ExecutorServiceManager.shutdownAndAwaitTermination(workers, "cached-transaction-id");
    }
  }

  private Transaction createTransferTransaction(ECKey key) {
    TransferContract transfer = TransferContract.newBuilder()
        .setOwnerAddress(ByteString.copyFrom(key.getAddress()))
        .setToAddress(ByteString.copyFrom(key.getAddress()))
        .setAmount(1L)
        .build();
    return Transaction.newBuilder()
        .setRawData(raw.newBuilder().setTimestamp(1L).setExpiration(1000L).setFeeLimit(1L)
            .addContract(Transaction.Contract.newBuilder().setType(ContractType.TransferContract)
                .setParameter(Any.pack(transfer))))
        .build();
  }

  private TransactionCapsule assertMutationInvalidatesVerificationAfterInFlightValidation(
      Consumer<TransactionCapsule> mutation) throws Exception {
    CountDownLatch validationStarted = new CountDownLatch(1);
    CountDownLatch continueValidation = new CountDownLatch(1);
    CountDownLatch mutationStarted = new CountDownLatch(1);
    ECKey key = ECKey.fromPrivate(BigInteger.TEN);
    TransactionCapsule capsule = new TransactionCapsule(createTransferTransaction(key)) {
      @Override
      public boolean validatePubSignature(AccountStore accountStore,
          DynamicPropertiesStore dynamicPropertiesStore) throws ValidateSignatureException {
        boolean valid = super.validatePubSignature(accountStore, dynamicPropertiesStore);
        validationStarted.countDown();
        try {
          if (!continueValidation.await(5, TimeUnit.SECONDS)) {
            throw new ValidateSignatureException("timed out waiting to continue validation");
          }
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new ValidateSignatureException("validation interrupted");
        }
        return valid;
      }
    };
    capsule.sign(key.getPrivKeyBytes());
    ExecutorService workers = ExecutorServiceManager.newFixedThreadPool("signature-cache-test", 2);
    try {
      Future<Boolean> validation = workers.submit(() -> capsule.validateSignature(
          dbManager.getAccountStore(), dbManager.getDynamicPropertiesStore()));
      Assert.assertTrue(validationStarted.await(5, TimeUnit.SECONDS));
      Future<?> change = workers.submit(() -> {
        mutationStarted.countDown();
        mutation.accept(capsule);
      });
      Assert.assertTrue(mutationStarted.await(5, TimeUnit.SECONDS));
      Assert.assertThrows(TimeoutException.class, () -> change.get(100, TimeUnit.MILLISECONDS));

      continueValidation.countDown();
      Assert.assertTrue(validation.get(5, TimeUnit.SECONDS));
      change.get(5, TimeUnit.SECONDS);
      Assert.assertFalse(capsule.isVerified());
      return capsule;
    } finally {
      continueValidation.countDown();
      ExecutorServiceManager.shutdownAndAwaitTermination(workers, "signature-cache-test");
    }
  }
}
