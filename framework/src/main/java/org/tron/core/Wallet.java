/*
 * Copyright (c) [2016] [ <ether.camp> ]
 * This file is part of the ethereumJ library.
 *
 * The ethereumJ library is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * The ethereumJ library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with the ethereumJ library. If not, see <http://www.gnu.org/licenses/>.
 */

package org.tron.core;

import static org.tron.common.math.Maths.addExact;
import static org.tron.common.math.Maths.ceil;
import static org.tron.common.math.Maths.max;
import static org.tron.common.utils.Commons.getAssetIssueStoreFinal;
import static org.tron.common.utils.Commons.getExchangeStoreFinal;
import static org.tron.common.utils.WalletUtil.isConstant;
import static org.tron.core.capsule.utils.TransactionUtil.buildInternalTransaction;
import static org.tron.core.config.Parameter.ChainConstant.BLOCK_PRODUCED_INTERVAL;
import static org.tron.core.config.Parameter.ChainConstant.TRX_PRECISION;
import static org.tron.core.config.Parameter.DatabaseConstants.EXCHANGE_COUNT_LIMIT_MAX;
import static org.tron.core.config.Parameter.DatabaseConstants.MARKET_COUNT_LIMIT_MAX;
import static org.tron.core.config.Parameter.DatabaseConstants.PROPOSAL_COUNT_LIMIT_MAX;
import static org.tron.core.config.Parameter.DatabaseConstants.WITNESS_COUNT_LIMIT_MAX;
import static org.tron.core.services.jsonrpc.JsonRpcApiUtil.parseEnergyFee;
import static org.tron.core.vm.utils.FreezeV2Util.getV2EnergyUsage;
import static org.tron.core.vm.utils.FreezeV2Util.getV2NetUsage;
import static org.tron.protos.contract.Common.ResourceCode;

import com.google.common.collect.ContiguousSet;
import com.google.common.collect.DiscreteDomain;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Range;
import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import java.math.BigInteger;
import java.security.SignatureException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.bouncycastle.util.encoders.DecoderException;
import org.bouncycastle.util.encoders.Hex;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.tron.api.GrpcAPI;
import org.tron.api.GrpcAPI.AccountNetMessage;
import org.tron.api.GrpcAPI.AccountResourceMessage;
import org.tron.api.GrpcAPI.Address;
import org.tron.api.GrpcAPI.AssetIssueList;
import org.tron.api.GrpcAPI.BlockList;
import org.tron.api.GrpcAPI.BytesMessage;
import org.tron.api.GrpcAPI.DecryptNotes;
import org.tron.api.GrpcAPI.DecryptNotes.NoteTx;
import org.tron.api.GrpcAPI.DecryptNotesTRC20;
import org.tron.api.GrpcAPI.DelegatedResourceList;
import org.tron.api.GrpcAPI.DiversifierMessage;
import org.tron.api.GrpcAPI.ExchangeList;
import org.tron.api.GrpcAPI.ExpandedSpendingKeyMessage;
import org.tron.api.GrpcAPI.IncomingViewingKeyMessage;
import org.tron.api.GrpcAPI.NfParameters;
import org.tron.api.GrpcAPI.NfTRC20Parameters;
import org.tron.api.GrpcAPI.Node;
import org.tron.api.GrpcAPI.NodeList;
import org.tron.api.GrpcAPI.NoteParameters;
import org.tron.api.GrpcAPI.NumberMessage;
import org.tron.api.GrpcAPI.PaymentAddressMessage;
import org.tron.api.GrpcAPI.PricesResponseMessage;
import org.tron.api.GrpcAPI.PrivateParameters;
import org.tron.api.GrpcAPI.PrivateParametersWithoutAsk;
import org.tron.api.GrpcAPI.PrivateShieldedTRC20Parameters;
import org.tron.api.GrpcAPI.PrivateShieldedTRC20ParametersWithoutAsk;
import org.tron.api.GrpcAPI.ProposalList;
import org.tron.api.GrpcAPI.ReceiveNote;
import org.tron.api.GrpcAPI.Return;
import org.tron.api.GrpcAPI.Return.response_code;
import org.tron.api.GrpcAPI.ShieldedAddressInfo;
import org.tron.api.GrpcAPI.ShieldedTRC20Parameters;
import org.tron.api.GrpcAPI.ShieldedTRC20TriggerContractParameters;
import org.tron.api.GrpcAPI.SpendAuthSigParameters;
import org.tron.api.GrpcAPI.SpendNote;
import org.tron.api.GrpcAPI.SpendResult;
import org.tron.api.GrpcAPI.TransactionApprovedList;
import org.tron.api.GrpcAPI.TransactionExtention;
import org.tron.api.GrpcAPI.TransactionExtention.Builder;
import org.tron.api.GrpcAPI.TransactionInfoList;
import org.tron.api.GrpcAPI.TransactionSignWeight;
import org.tron.api.GrpcAPI.WitnessList;
import org.tron.common.crypto.Hash;
import org.tron.common.crypto.SignInterface;
import org.tron.common.crypto.SignUtils;
import org.tron.common.crypto.pqc.PQAuthSigValidator;
import org.tron.common.math.StrictMathWrapper;
import org.tron.common.parameter.CommonParameter;
import org.tron.common.prometheus.MetricKeys;
import org.tron.common.prometheus.MetricLabels;
import org.tron.common.prometheus.Metrics;
import org.tron.common.runtime.ProgramResult;
import org.tron.common.runtime.vm.LogInfo;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.ByteUtil;
import org.tron.common.utils.DecodeUtil;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.Utils;
import org.tron.common.utils.WalletUtil;
import org.tron.common.zksnark.IncrementalMerkleTreeContainer;
import org.tron.common.zksnark.IncrementalMerkleVoucherContainer;
import org.tron.common.zksnark.JLibrustzcash;
import org.tron.common.zksnark.LibrustzcashParam.ComputeNfParams;
import org.tron.common.zksnark.LibrustzcashParam.CrhIvkParams;
import org.tron.common.zksnark.LibrustzcashParam.IvkToPkdParams;
import org.tron.common.zksnark.LibrustzcashParam.SpendSigParams;
import org.tron.consensus.ConsensusDelegate;
import org.tron.core.actuator.Actuator;
import org.tron.core.actuator.ActuatorConstant;
import org.tron.core.actuator.ActuatorFactory;
import org.tron.core.actuator.UnfreezeBalanceV2Actuator;
import org.tron.core.actuator.VMActuator;
import org.tron.core.capsule.AbiCapsule;
import org.tron.core.capsule.AccountCapsule;
import org.tron.core.capsule.AssetIssueCapsule;
import org.tron.core.capsule.BlockBalanceTraceCapsule;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.capsule.BytesCapsule;
import org.tron.core.capsule.CodeCapsule;
import org.tron.core.capsule.ContractCapsule;
import org.tron.core.capsule.ContractStateCapsule;
import org.tron.core.capsule.DelegatedResourceAccountIndexCapsule;
import org.tron.core.capsule.DelegatedResourceCapsule;
import org.tron.core.capsule.ExchangeCapsule;
import org.tron.core.capsule.IncrementalMerkleTreeCapsule;
import org.tron.core.capsule.IncrementalMerkleVoucherCapsule;
import org.tron.core.capsule.MarketAccountOrderCapsule;
import org.tron.core.capsule.MarketOrderCapsule;
import org.tron.core.capsule.MarketOrderIdListCapsule;
import org.tron.core.capsule.PedersenHashCapsule;
import org.tron.core.capsule.ProposalCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.capsule.TransactionInfoCapsule;
import org.tron.core.capsule.TransactionResultCapsule;
import org.tron.core.capsule.VotesCapsule;
import org.tron.core.capsule.WitnessCapsule;
import org.tron.core.capsule.utils.MarketUtils;
import org.tron.core.config.args.Args;
import org.tron.core.db.BandwidthProcessor;
import org.tron.core.db.BlockIndexStore;
import org.tron.core.db.EnergyProcessor;
import org.tron.core.db.Manager;
import org.tron.core.db.TransactionContext;
import org.tron.core.db2.core.Chainbase;
import org.tron.core.db2.core.Chainbase.Cursor;
import org.tron.core.exception.AccountResourceInsufficientException;
import org.tron.core.exception.BadItemException;
import org.tron.core.exception.ContractExeException;
import org.tron.core.exception.ContractSizeNotEqualToOneException;
import org.tron.core.exception.ContractValidateException;
import org.tron.core.exception.DupTransactionException;
import org.tron.core.exception.HeaderNotFound;
import org.tron.core.exception.ItemNotFoundException;
import org.tron.core.exception.MaintenanceUnavailableException;
import org.tron.core.exception.NonUniqueObjectException;
import org.tron.core.exception.PermissionException;
import org.tron.core.exception.SignatureFormatException;
import org.tron.core.exception.StoreException;
import org.tron.core.exception.TaposException;
import org.tron.core.exception.TooBigTransactionException;
import org.tron.core.exception.TransactionExpirationException;
import org.tron.core.exception.VMIllegalException;
import org.tron.core.exception.ValidateSignatureException;
import org.tron.core.exception.ZksnarkException;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.TronNetService;
import org.tron.core.net.message.adv.TransactionMessage;
import org.tron.core.store.AccountIdIndexStore;
import org.tron.core.store.AccountStore;
import org.tron.core.store.AccountTraceStore;
import org.tron.core.store.BalanceTraceStore;
import org.tron.core.store.ContractStore;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.core.store.MarketOrderStore;
import org.tron.core.store.MarketPairPriceToOrderStore;
import org.tron.core.store.MarketPairToPriceStore;
import org.tron.core.store.StoreFactory;
import org.tron.core.store.VotesStore;
import org.tron.core.store.WitnessStore;
import org.tron.core.utils.TransactionUtil;
import org.tron.core.vm.config.VMConfig;
import org.tron.core.vm.program.Program;
import org.tron.core.zen.ShieldedTRC20ParametersBuilder;
import org.tron.core.zen.ShieldedTRC20ParametersBuilder.ShieldedTRC20ParametersType;
import org.tron.core.zen.ZenTransactionBuilder;
import org.tron.core.zen.address.DiversifierT;
import org.tron.core.zen.address.ExpandedSpendingKey;
import org.tron.core.zen.address.IncomingViewingKey;
import org.tron.core.zen.address.KeyIo;
import org.tron.core.zen.address.PaymentAddress;
import org.tron.core.zen.address.SpendingKey;
import org.tron.core.zen.note.Note;
import org.tron.core.zen.note.NoteEncryption;
import org.tron.core.zen.note.NoteEncryption.Encryption;
import org.tron.core.zen.note.OutgoingPlaintext;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.Account;
import org.tron.protos.Protocol.Account.FreezeV2;
import org.tron.protos.Protocol.Account.UnFreezeV2;
import org.tron.protos.Protocol.Block;
import org.tron.protos.Protocol.DelegatedResourceAccountIndex;
import org.tron.protos.Protocol.Exchange;
import org.tron.protos.Protocol.MarketOrder;
import org.tron.protos.Protocol.MarketOrderList;
import org.tron.protos.Protocol.MarketOrderPairList;
import org.tron.protos.Protocol.MarketPrice;
import org.tron.protos.Protocol.MarketPriceList;
import org.tron.protos.Protocol.PQAuthSig;
import org.tron.protos.Protocol.PQScheme;
import org.tron.protos.Protocol.Permission;
import org.tron.protos.Protocol.Permission.PermissionType;
import org.tron.protos.Protocol.Proposal;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.Transaction.Result.code;
import org.tron.protos.Protocol.Transaction.Result.contractResult;
import org.tron.protos.Protocol.TransactionInfo;
import org.tron.protos.contract.AssetIssueContractOuterClass.AssetIssueContract;
import org.tron.protos.contract.BalanceContract;
import org.tron.protos.contract.BalanceContract.BlockBalanceTrace;
import org.tron.protos.contract.BalanceContract.TransferContract;
import org.tron.protos.contract.Common;
import org.tron.protos.contract.ShieldContract.IncrementalMerkleVoucherInfo;
import org.tron.protos.contract.ShieldContract.OutputPoint;
import org.tron.protos.contract.ShieldContract.OutputPointInfo;
import org.tron.protos.contract.ShieldContract.PedersenHash;
import org.tron.protos.contract.ShieldContract.ReceiveDescription;
import org.tron.protos.contract.ShieldContract.ShieldedTransferContract;
import org.tron.protos.contract.SmartContractOuterClass.CreateSmartContract;
import org.tron.protos.contract.SmartContractOuterClass.SmartContract;
import org.tron.protos.contract.SmartContractOuterClass.SmartContractDataWrapper;
import org.tron.protos.contract.SmartContractOuterClass.TriggerSmartContract;

@Slf4j
@Component
public class Wallet {

  private static final String SHIELDED_ID_NOT_ALLOWED =
      "Shielded transaction API is disabled; "
          + "set node.allowShieldedTransactionApi=true to enable.";
  private static final String PAYMENT_ADDRESS_FORMAT_WRONG = "paymentAddress format is wrong";
  // the authoritative bound is checkBigIntegerRange: uint256 max is 78 decimal digits,
  // this only keeps the string short enough to convert cheaply
  private static final int MAX_SHIELDED_AMOUNT_LENGTH = 80;
  private static final String SHIELDED_TRANSACTION_SCAN_RANGE =
      "request requires start_block_index >= 0 && end_block_index > "
          + "start_block_index && end_block_index - start_block_index <= 1000";
  // ABI: pos(32) + cm(32) + cv(32) + epk(32) + ciphertext bytes32[21](672)
  private static final int SHIELDED_TRC20_NOTE_LOG_SIZE = 800;
  private static String addressPreFixString = Constant.ADD_PRE_FIX_STRING_MAINNET;//default testnet
  private static final byte[] SHIELDED_TRC20_LOG_TOPICS_MINT = Hash.sha3(ByteArray.fromString(
      "MintNewLeaf(uint256,bytes32,bytes32,bytes32,bytes32[21])"));
  private static final byte[] SHIELDED_TRC20_LOG_TOPICS_TRANSFER = Hash.sha3(ByteArray.fromString(
      "TransferNewLeaf(uint256,bytes32,bytes32,bytes32,bytes32[21])"));
  private static final byte[] SHIELDED_TRC20_LOG_TOPICS_BURN_LEAF = Hash.sha3(ByteArray.fromString(
      "BurnNewLeaf(uint256,bytes32,bytes32,bytes32,bytes32[21])"));
  private static final byte[] SHIELDED_TRC20_LOG_TOPICS_BURN_TOKEN = Hash.sha3(ByteArray
      .fromString("TokenBurn(address,uint256,bytes32[3])"));
  private static final byte[] SHIELDED_TRC20_LOG_TOPICS_NOTE_SPENT = Hash.sha3(ByteArray
      .fromString("NoteSpent(bytes32)"));
  private static final String BROADCAST_TRANS_FAILED = "Broadcast transaction {} failed, {}.";

  @Getter
  private final SignInterface cryptoEngine;
  @Autowired
  private TronNetService tronNetService;
  @Autowired
  private TronNetDelegate tronNetDelegate;
  @Autowired
  private Manager dbManager;
  @Autowired
  private ConsensusDelegate consensusDelegate;

  @Autowired
  private ChainBaseManager chainBaseManager;

  private int minEffectiveConnection = CommonParameter.getInstance().getMinEffectiveConnection();
  private boolean trxCacheEnable = CommonParameter.getInstance().isTrxCacheEnable();
  public static final String CONTRACT_VALIDATE_EXCEPTION = "ContractValidateException: {}";
  public static final String CONTRACT_VALIDATE_ERROR = "Contract validate error : ";

  /**
   * Creates a new Wallet with a random ECKey.
   */
  public Wallet() {
    this.cryptoEngine = SignUtils.getGeneratedRandomSign(Utils.getRandom());
  }

  /**
   * Creates a Wallet with an existing ECKey.
   */
  public Wallet(final SignInterface cryptoEngine) {
    this.cryptoEngine = cryptoEngine;
    logger.info("wallet address: {}", ByteArray.toHexString(this.cryptoEngine.getAddress()));
  }

  public static String getAddressPreFixString() {
    return DecodeUtil.addressPreFixString;
  }

  public static void setAddressPreFixString(String addressPreFixString) {
    DecodeUtil.addressPreFixString = addressPreFixString;
  }

  public static byte getAddressPreFixByte() {
    return DecodeUtil.addressPreFixByte;
  }

  public static void setAddressPreFixByte(byte addressPreFixByte) {
    DecodeUtil.addressPreFixByte = addressPreFixByte;
  }

  public byte[] getAddress() {
    return cryptoEngine.getAddress();
  }

  public Account getAccount(Account account) {
    AccountStore accountStore = chainBaseManager.getAccountStore();
    AccountCapsule accountCapsule = accountStore.get(account.getAddress().toByteArray());
    if (accountCapsule == null) {
      return null;
    }
    accountCapsule.importAllAsset();
    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    processor.updateUsage(accountCapsule);

    EnergyProcessor energyProcessor = new EnergyProcessor(
        chainBaseManager.getDynamicPropertiesStore(),
        chainBaseManager.getAccountStore());
    energyProcessor.updateUsage(accountCapsule);

    long genesisTimeStamp = chainBaseManager.getGenesisBlock().getTimeStamp();
    accountCapsule.setLatestConsumeTime(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeTime());
    accountCapsule.setLatestConsumeFreeTime(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeFreeTime());
    accountCapsule.setLatestConsumeTimeForEnergy(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeTimeForEnergy());
    sortFrozenV2List(accountCapsule);
    return accountCapsule.getInstance();
  }

  private void sortFrozenV2List(AccountCapsule accountCapsule) {
    List<FreezeV2> oldFreezeV2List = accountCapsule.getFrozenV2List();
    accountCapsule.clearFrozenV2();
    for (ResourceCode code : ResourceCode.values()) {
      if (ResourceCode.UNRECOGNIZED != code) {
        accountCapsule.addFrozenV2List(FreezeV2.newBuilder().setType(code).setAmount(0).build());
      }
    }
    List<FreezeV2> newFreezeV2List = accountCapsule.getFrozenV2List();
    for (int i = 0; i < newFreezeV2List.size(); i++) {
      FreezeV2 freezeV2 = newFreezeV2List.get(i);
      ResourceCode code = freezeV2.getType();
      Optional<FreezeV2> optional = oldFreezeV2List
              .stream().filter(o -> o.getType() == code).findFirst();
      if (optional.isPresent()) {
        accountCapsule.updateFrozenV2List(i, optional.get());
      }
    }
  }

  public Account getAccountById(Account account) {
    AccountStore accountStore = chainBaseManager.getAccountStore();
    AccountIdIndexStore accountIdIndexStore = chainBaseManager.getAccountIdIndexStore();
    byte[] address = accountIdIndexStore.get(account.getAccountId());
    if (address == null) {
      return null;
    }
    AccountCapsule accountCapsule = accountStore.get(address);
    if (accountCapsule == null) {
      return null;
    }
    accountCapsule.importAllAsset();
    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    processor.updateUsage(accountCapsule);

    EnergyProcessor energyProcessor = new EnergyProcessor(
        chainBaseManager.getDynamicPropertiesStore(),
        chainBaseManager.getAccountStore());
    energyProcessor.updateUsage(accountCapsule);

    long genesisTimeStamp = chainBaseManager.getGenesisBlock().getTimeStamp();
    accountCapsule.setLatestConsumeTime(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeTime());
    accountCapsule.setLatestConsumeFreeTime(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeFreeTime());
    accountCapsule.setLatestConsumeTimeForEnergy(genesisTimeStamp
        + BLOCK_PRODUCED_INTERVAL * accountCapsule.getLatestConsumeTimeForEnergy());

    return accountCapsule.getInstance();
  }

  /**
   * Create a transaction by contract.
   */
  @Deprecated
  public Transaction createTransaction(TransferContract contract) {
    AccountStore accountStore = chainBaseManager.getAccountStore();
    return new TransactionCapsule(contract, accountStore).getInstance();
  }

  private void setTransaction(TransactionCapsule trx) {
    try {
      BlockId blockId = chainBaseManager.getHeadBlockId();
      if ("solid".equals(Args.getInstance().getTrxReferenceBlock())) {
        blockId = chainBaseManager.getSolidBlockId();
      }
      trx.setReference(blockId.getNum(), blockId.getBytes());
      long expiration = chainBaseManager.getHeadBlockTimeStamp() + Args.getInstance()
          .getTrxExpirationTimeInMilliseconds();
      trx.setExpiration(expiration);
      trx.setTimestamp();
    } catch (Exception e) {
      logger.error("Create transaction capsule failed.", e);
    }
  }

  private TransactionCapsule createTransactionCapsuleWithoutValidateWithTimeout(
      com.google.protobuf.Message message,
      ContractType contractType,
      long timeout) {
    TransactionCapsule trx = new TransactionCapsule(message, contractType);
    try {
      BlockId blockId = chainBaseManager.getHeadBlockId();
      if ("solid".equals(Args.getInstance().getTrxReferenceBlock())) {
        blockId = chainBaseManager.getSolidBlockId();
      }
      trx.setReference(blockId.getNum(), blockId.getBytes());

      long expiration;
      if (timeout > 0) {
        expiration =
            chainBaseManager.getHeadBlockTimeStamp() + timeout * 1000;
      } else {
        expiration =
            chainBaseManager.getHeadBlockTimeStamp() + Args.getInstance()
                .getTrxExpirationTimeInMilliseconds();
      }
      trx.setExpiration(expiration);
      trx.setTimestamp();
    } catch (Exception e) {
      logger.error("Create transaction capsule failed.", e);
    }
    return trx;
  }

  public TransactionCapsule createTransactionCapsuleWithoutValidate(
      com.google.protobuf.Message message,
      ContractType contractType,
      long timeout) {
    return createTransactionCapsuleWithoutValidateWithTimeout(message, contractType, timeout);
  }

  public TransactionCapsule createTransactionCapsuleWithoutValidate(
      com.google.protobuf.Message message,
      ContractType contractType) {
    return createTransactionCapsuleWithoutValidateWithTimeout(message, contractType, 0);
  }

  public TransactionCapsule createTransactionCapsule(com.google.protobuf.Message message,
      ContractType contractType) throws ContractValidateException {
    TransactionCapsule trx = new TransactionCapsule(message, contractType);
    trx.setTransactionCreate(true);
    if (contractType != ContractType.CreateSmartContract
        && contractType != ContractType.TriggerSmartContract) {
      List<Actuator> actList = ActuatorFactory.createActuator(trx, chainBaseManager);
      for (Actuator act : actList) {
        act.validate();
      }
    }
    trx.setTransactionCreate(false);
    if (contractType == ContractType.CreateSmartContract) {

      CreateSmartContract contract = ContractCapsule
          .getSmartContractFromTransaction(trx.getInstance());
      long percent = contract.getNewContract().getConsumeUserResourcePercent();
      if (percent < 0 || percent > 100) {
        throw new ContractValidateException("percent must be >= 0 and <= 100");
      }
    }
    setTransaction(trx);
    return trx;
  }

  /**
   * Broadcast a transaction.
   */
  public GrpcAPI.Return broadcastTransaction(Transaction signedTransaction) {
    GrpcAPI.Return.Builder builder = GrpcAPI.Return.newBuilder();
    TransactionCapsule trx = new TransactionCapsule(signedTransaction);
    trx.setTime(System.currentTimeMillis());
    Sha256Hash txID = trx.getTransactionId();
    try {
      // Bound signature entry count before per-entry validation.
      int totalSignCount = trx.getTotalSignatureCount();
      int totalSignNum = chainBaseManager.getDynamicPropertiesStore().getTotalSignNum();
      if (totalSignCount > totalSignNum) {
        String info = "total signature count " + totalSignCount + " exceeds " + totalSignNum;
        logger.warn(BROADCAST_TRANS_FAILED, txID, info);
        return builder.setResult(false).setCode(response_code.SIGERROR)
            .setMessage(ByteString.copyFromUtf8("Validate signature error: " + info))
            .build();
      }

      for (ByteString sig : signedTransaction.getSignatureList()) {
        if (!SignUtils.isValidLength(sig.size())) {
          Metrics.counterInc(MetricKeys.Counter.TX_REJECT, 1,
              MetricLabels.Counter.TX_REJECT_API,
              MetricLabels.Counter.TX_REJECT_INVALID_SIGNATURE_LENGTH);
          String info = "Signature size is " + sig.size();
          logger.debug(BROADCAST_TRANS_FAILED, txID, info);
          return builder.setResult(false).setCode(response_code.SIGERROR)
              .setMessage(ByteString.copyFromUtf8("Validate signature error: " + info))
              .build();
        }
      }

      if (signedTransaction.getPqAuthSigCount() > 0) {
        if (!chainBaseManager.getDynamicPropertiesStore().isAnyPqSchemeAllowed()) {
          String info = "pq_auth_sig not allowed: no post-quantum scheme is activated";
          logger.warn(BROADCAST_TRANS_FAILED, txID, info);
          return builder.setResult(false).setCode(response_code.SIGERROR)
              .setMessage(ByteString.copyFromUtf8("Validate signature error: " + info))
              .build();
        }

        for (PQAuthSig pqAuthSig : signedTransaction.getPqAuthSigList()) {
          if (!PQAuthSigValidator.isValidForTransaction(pqAuthSig)) {
            String info = "invalid pq_auth_sig for transaction";
            logger.warn(BROADCAST_TRANS_FAILED, txID, info);
            return builder.setResult(false).setCode(response_code.SIGERROR)
                .setMessage(ByteString.copyFromUtf8("Validate signature error: " + info))
                .build();
          }
        }
      }

      if (tronNetDelegate.isBlockUnsolidified()) {
        logger.warn("Broadcast transaction {} has failed, block unsolidified.", txID);
        return builder.setResult(false).setCode(response_code.BLOCK_UNSOLIDIFIED)
          .setMessage(ByteString.copyFromUtf8("Block unsolidified."))
          .build();
      }

      if (minEffectiveConnection != 0) {
        if (tronNetDelegate.getActivePeer().isEmpty()) {
          logger.warn("Broadcast transaction {} has failed, no connection.", txID);
          return builder.setResult(false).setCode(response_code.NO_CONNECTION)
              .setMessage(ByteString.copyFromUtf8("No connection."))
              .build();
        }

        int count = (int) tronNetDelegate.getActivePeer().stream()
            .filter(p -> !p.isNeedSyncFromUs() && !p.isNeedSyncFromPeer())
            .count();

        if (count < minEffectiveConnection) {
          String info = "Effective connection:" + count + " lt minEffectiveConnection:"
              + minEffectiveConnection;
          logger.warn("Broadcast transaction {} has failed. {}.", txID, info);
          return builder.setResult(false).setCode(response_code.NOT_ENOUGH_EFFECTIVE_CONNECTION)
              .setMessage(ByteString.copyFromUtf8(info))
              .build();
        }
      }

      if (dbManager.isTooManyPending()) {
        logger.warn("Broadcast transaction {} has failed, too many pending.", txID);
        return builder.setResult(false).setCode(response_code.SERVER_BUSY)
            .setMessage(ByteString.copyFromUtf8("Server busy.")).build();
      }

      if (dbManager.isPqPendingFull(signedTransaction)) {
        logger.warn("Broadcast transaction {} has failed, PQ pending pool full.", txID);
        return builder.setResult(false).setCode(response_code.SERVER_BUSY)
            .setMessage(ByteString.copyFromUtf8("PQ pending pool is full.")).build();
      }

      if (trxCacheEnable) {
        if (dbManager.getTransactionIdCache().getIfPresent(txID) != null) {
          logger.warn("Broadcast transaction {} has failed, it already exists.", txID);
          return builder.setResult(false).setCode(response_code.DUP_TRANSACTION_ERROR)
              .setMessage(ByteString.copyFromUtf8("Transaction already exists.")).build();
        } else {
          dbManager.getTransactionIdCache().put(txID, true);
        }
      }

      if (chainBaseManager.getDynamicPropertiesStore().supportVM()) {
        trx.resetResult();
      }
      int contractCount = trx.getInstance().getRawData().getContractCount();
      if (contractCount == 0) {
        throw new ContractValidateException(ActuatorConstant.CONTRACT_NOT_EXIST);
      }
      if (contractCount > 1) {
        throw new ContractSizeNotEqualToOneException(String.format(
            "tx %s " + ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, txID, contractCount));
      }
      trx.checkExpiration(chainBaseManager.getNextBlockSlotTime());
      if (!dbManager.pushTransaction(trx)) {
        logger.debug("Broadcast transaction {} has failed, transaction was rejected locally.",
            txID);
        return builder.setResult(false).setCode(response_code.SERVER_BUSY)
            .setMessage(ByteString.copyFromUtf8(
                "Transaction was rejected locally."))
            .build();
      }
      TransactionMessage message = new TransactionMessage(trx.getInstance().toByteArray());
      int num = tronNetService.fastBroadcastTransaction(message);
      if (num == 0 && minEffectiveConnection != 0) {
        return builder.setResult(false).setCode(response_code.NOT_ENOUGH_EFFECTIVE_CONNECTION)
            .setMessage(ByteString.copyFromUtf8("P2P broadcast failed.")).build();
      } else {
        long expiration = trx.getExpiration();
        logger.info("Broadcast transaction {} to {} peers successfully, from {}, expiration: {}, "
                + "expireAfterNextSlot: {} ms.",
            txID, num, Hex.toHexString(trx.getOwnerAddress()), expiration,
            expiration - chainBaseManager.getNextBlockSlotTime());
        return builder.setResult(true).setCode(response_code.SUCCESS).build();
      }
    } catch (ValidateSignatureException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.SIGERROR)
          .setMessage(ByteString.copyFromUtf8("Validate signature error: " + e.getMessage()))
          .build();
    } catch (ContractValidateException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.CONTRACT_VALIDATE_ERROR)
          .setMessage(ByteString.copyFromUtf8(CONTRACT_VALIDATE_ERROR + e.getMessage()))
          .build();
    } catch (ContractExeException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.CONTRACT_EXE_ERROR)
          .setMessage(ByteString.copyFromUtf8("Contract execute error : " + e.getMessage()))
          .build();
    } catch (AccountResourceInsufficientException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.BANDWITH_ERROR)
          .setMessage(ByteString.copyFromUtf8("Account resource insufficient error."))
          .build();
    } catch (DupTransactionException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.DUP_TRANSACTION_ERROR)
          .setMessage(ByteString.copyFromUtf8("Dup transaction."))
          .build();
    } catch (TaposException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.TAPOS_ERROR)
          .setMessage(ByteString.copyFromUtf8("Tapos check error."))
          .build();
    } catch (TooBigTransactionException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.TOO_BIG_TRANSACTION_ERROR)
          .setMessage(ByteString.copyFromUtf8(e.getMessage())).build();
    } catch (TransactionExpirationException e) {
      logger.info(BROADCAST_TRANS_FAILED, txID, e.getMessage());
      return builder.setResult(false).setCode(response_code.TRANSACTION_EXPIRATION_ERROR)
          .setMessage(ByteString.copyFromUtf8("Transaction expired"))
          .build();
    } catch (Exception e) {
      logger.warn("Broadcast transaction {} failed", txID, e);
      return builder.setResult(false).setCode(response_code.OTHER_ERROR)
          .setMessage(ByteString.copyFromUtf8("Error: " + e.getMessage()))
          .build();
    }
  }

  /**
   * Applies the API query length policy independently of proposal activation, without rewriting.
   * Consensus validation must use its proposal-controlled checks instead.
   */
  private static void validateSignatureLengths(Transaction trx) throws SignatureFormatException {
    for (ByteString sig : trx.getSignatureList()) {
      if (!SignUtils.isValidLength(sig.size())) {
        throw new SignatureFormatException("Signature size is " + sig.size());
      }
    }
  }

  public TransactionSignWeight getTransactionSignWeight(Transaction trx) {
    TransactionSignWeight.Builder tswBuilder = TransactionSignWeight.newBuilder();
    TransactionSignWeight.Result.Builder resultBuilder = TransactionSignWeight.Result.newBuilder();
    int contractCount = trx.getRawData().getContractCount();
    if (contractCount > 1) {
      resultBuilder.setCode(TransactionSignWeight.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("Invalid transaction: "
          + String.format(ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, contractCount));
      tswBuilder.setResult(resultBuilder);
      return tswBuilder.build();
    }
    if (new TransactionCapsule(trx).getTotalSignatureCount()
        > chainBaseManager.getDynamicPropertiesStore().getTotalSignNum()) {
      resultBuilder.setCode(TransactionSignWeight.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("too many signatures");
      tswBuilder.setResult(resultBuilder);
      return tswBuilder.build();
    }

    try {
      validateSignatureLengths(trx);
    } catch (SignatureFormatException e) {
      return tswBuilder.setResult(resultBuilder
          .setCode(TransactionSignWeight.Result.response_code.SIGNATURE_FORMAT_ERROR)
          .setMessage(e.getMessage())).build();
    }

    TransactionExtention.Builder trxExBuilder = TransactionExtention.newBuilder();
    trxExBuilder.setTransaction(trx);
    trxExBuilder.setTxid(ByteString.copyFrom(Sha256Hash.hash(trx.getRawData().toByteArray())));
    Return.Builder retBuilder = Return.newBuilder();
    retBuilder.setResult(true).setCode(response_code.SUCCESS);
    trxExBuilder.setResult(retBuilder);
    tswBuilder.setTransaction(trxExBuilder);

    if (trx.getRawData().getContractCount() == 0) {
      resultBuilder.setCode(TransactionSignWeight.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("Invalid transaction: no valid contract");
    } else {
      try {
        Contract contract = trx.getRawData().getContract(0);
        byte[] owner = TransactionCapsule.getOwner(contract);
        AccountCapsule account = chainBaseManager.getAccountStore().get(owner);
        if (Objects.isNull(account)) {
          throw new PermissionException("Account does not exist!");
        }
        int permissionId = contract.getPermissionId();
        Permission permission = account.getPermissionById(permissionId);
        if (permission == null) {
          throw new PermissionException("Permission for this, does not exist!");
        }
        if (permissionId != 0) {
          if (permission.getType() != PermissionType.Active) {
            throw new PermissionException("Permission type is wrong!");
          }
          //check operations
          if (!TransactionUtil.checkPermissionOperations(permission, contract)) {
            throw new PermissionException("Permission denied!");
          }
        }
        tswBuilder.setPermission(permission);
        List<ByteString> approveList = new ArrayList<>();
        long currentWeight = 0L;
        if (trx.getSignatureCount() > 0) {
          currentWeight = TransactionCapsule.checkWeight(permission, trx.getSignatureList(),
              Sha256Hash.hash(trx.getRawData().toByteArray()), approveList, true);
        }
        if (trx.getPqAuthSigCount() > 0) {
          try {
            currentWeight = StrictMathWrapper.addExact(currentWeight,
                TransactionCapsule.validatePQSignatureGetWeight(trx, permission,
                    chainBaseManager.getDynamicPropertiesStore(), approveList));
          } catch (ArithmeticException e) {
            throw new PermissionException("weight overflow");
          }
        }
        tswBuilder.addAllApprovedList(approveList);
        tswBuilder.setCurrentWeight(currentWeight);
        if (tswBuilder.getCurrentWeight() >= permission.getThreshold()) {
          resultBuilder.setCode(TransactionSignWeight.Result.response_code.ENOUGH_PERMISSION);
        } else {
          resultBuilder.setCode(TransactionSignWeight.Result.response_code.NOT_ENOUGH_PERMISSION);
        }
      } catch (SignatureFormatException signEx) {
        resultBuilder.setCode(TransactionSignWeight.Result.response_code.SIGNATURE_FORMAT_ERROR);
        resultBuilder.setMessage(signEx.getMessage());
      } catch (SignatureException signEx) {
        resultBuilder.setCode(TransactionSignWeight.Result.response_code.COMPUTE_ADDRESS_ERROR);
        resultBuilder.setMessage(signEx.getMessage());
      } catch (PermissionException permEx) {
        resultBuilder.setCode(TransactionSignWeight.Result.response_code.PERMISSION_ERROR);
        resultBuilder.setMessage(permEx.getMessage());
      } catch (Exception ex) {
        resultBuilder.setCode(TransactionSignWeight.Result.response_code.OTHER_ERROR);
        resultBuilder.setMessage(ex.getClass() + " : " + ex.getMessage());
      }
    }

    tswBuilder.setResult(resultBuilder);
    return tswBuilder.build();
  }

  public TransactionApprovedList getTransactionApprovedList(Transaction trx) {
    TransactionApprovedList.Builder tswBuilder = TransactionApprovedList.newBuilder();
    TransactionApprovedList.Result.Builder resultBuilder = TransactionApprovedList.Result
        .newBuilder();
    int contractCount = trx.getRawData().getContractCount();
    if (contractCount > 1) {
      resultBuilder.setCode(TransactionApprovedList.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("Invalid transaction: "
          + String.format(ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, contractCount));
      tswBuilder.setResult(resultBuilder);
      return tswBuilder.build();
    }
    if (new TransactionCapsule(trx).getTotalSignatureCount()
        > chainBaseManager.getDynamicPropertiesStore().getTotalSignNum()) {
      resultBuilder.setCode(TransactionApprovedList.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("too many signatures");
      tswBuilder.setResult(resultBuilder);
      return tswBuilder.build();
    }

    try {
      validateSignatureLengths(trx);
    } catch (SignatureFormatException e) {
      return tswBuilder.setResult(resultBuilder
          .setCode(TransactionApprovedList.Result.response_code.SIGNATURE_FORMAT_ERROR)
          .setMessage(e.getMessage())).build();
    }

    TransactionExtention.Builder trxExBuilder = TransactionExtention.newBuilder();
    trxExBuilder.setTransaction(trx);
    trxExBuilder.setTxid(ByteString.copyFrom(Sha256Hash.hash(trx.getRawData().toByteArray())));
    Return.Builder retBuilder = Return.newBuilder();
    retBuilder.setResult(true).setCode(response_code.SUCCESS);
    trxExBuilder.setResult(retBuilder);
    tswBuilder.setTransaction(trxExBuilder);

    if (trx.getRawData().getContractCount() == 0) {
      resultBuilder.setCode(TransactionApprovedList.Result.response_code.OTHER_ERROR);
      resultBuilder.setMessage("Invalid transaction: no valid contract");
    } else {
      try {
        Contract contract = trx.getRawData().getContract(0);
        byte[] owner = TransactionCapsule.getOwner(contract);
        AccountCapsule account = chainBaseManager.getAccountStore().get(owner);
        if (account == null) {
          throw new PermissionException("Account does not exist!");
        }
        int permissionId = contract.getPermissionId();
        Permission permission = account.getPermissionById(permissionId);
        if (permission == null) {
          throw new PermissionException("Permission for this, does not exist!");
        }
        if (permissionId != 0) {
          if (permission.getType() != PermissionType.Active) {
            throw new PermissionException("Permission type is wrong!");
          }
          //check operations
          if (!WalletUtil.checkPermissionOperations(permission, contract)) {
            throw new PermissionException("Permission denied!");
          }
        }

        List<ByteString> approveList = new ArrayList<>();
        if (trx.getSignatureCount() > 0) {
          byte[] hash = Sha256Hash.hash(trx.getRawData().toByteArray());
          TransactionCapsule.checkWeight(permission, trx.getSignatureList(), hash,
              approveList, true);
        }
        if (trx.getPqAuthSigCount() > 0) {
          TransactionCapsule.validatePQSignatureGetWeight(trx, permission,
              chainBaseManager.getDynamicPropertiesStore(), approveList);
        }
        tswBuilder.addAllApprovedList(approveList);
        resultBuilder.setCode(TransactionApprovedList.Result.response_code.SUCCESS);
      } catch (SignatureFormatException signEx) {
        resultBuilder.setCode(TransactionApprovedList.Result.response_code.SIGNATURE_FORMAT_ERROR);
        resultBuilder.setMessage(signEx.getMessage());
      } catch (SignatureException signEx) {
        resultBuilder.setCode(TransactionApprovedList.Result.response_code.COMPUTE_ADDRESS_ERROR);
        resultBuilder.setMessage(signEx.getMessage());
      } catch (Exception ex) {
        resultBuilder.setCode(TransactionApprovedList.Result.response_code.OTHER_ERROR);
        resultBuilder.setMessage(ex.getClass() + " : " + ex.getMessage());
      }
    }

    tswBuilder.setResult(resultBuilder);
    return tswBuilder.build();
  }

  public Block getNowBlock() {
    List<BlockCapsule> blockList = chainBaseManager.getBlockStore().getBlockByLatestNum(1);
    if (CollectionUtils.isEmpty(blockList)) {
      return null;
    } else {
      return blockList.get(0).getInstance();
    }
  }

  public Block getBlockByNum(long blockNum) {
    try {
      return chainBaseManager.getBlockByNum(blockNum).getInstance();
    } catch (StoreException e) {
      logger.info(e.getMessage());
      return null;
    }
  }

  public Block getSolidBlock() {
    try {
      long blockNum = getSolidBlockNum();
      return chainBaseManager.getBlockByNum(blockNum).getInstance();
    } catch (StoreException e) {
      logger.info(e.getMessage());
      return null;
    }
  }

  public long getSolidBlockNum() {
    return chainBaseManager.getDynamicPropertiesStore().getLatestSolidifiedBlockNum();
  }

  public long getHeadBlockNum() {
    return chainBaseManager.getHeadBlockNum();
  }

  public boolean isLiteNode() {
    return chainBaseManager.isLiteNode();
  }

  public long getLowestBlockNum() {
    return chainBaseManager.getLowestBlockNum();
  }

  public long getLowestBlockNumOfReceiptStore() {
    return chainBaseManager.getLowestBlockNumOfReceiptStore();
  }

  public BlockCapsule getBlockCapsuleByNum(long blockNum) {
    try {
      return chainBaseManager.getBlockByNum(blockNum);
    } catch (StoreException e) {
      logger.info(e.getMessage());
      return null;
    }
  }

  public long getTransactionCountByBlockNum(long blockNum) {
    long count = 0;

    try {
      Block block = chainBaseManager.getBlockByNum(blockNum).getInstance();
      count = block.getTransactionsCount();
    } catch (StoreException e) {
      logger.warn(e.getMessage());
    }

    return count;
  }

  public WitnessList getWitnessList() {
    WitnessList.Builder builder = WitnessList.newBuilder();
    List<WitnessCapsule> witnessCapsuleList = chainBaseManager.getWitnessStore().getAllWitnesses();
    witnessCapsuleList
        .forEach(witnessCapsule -> builder.addWitnesses(witnessCapsule.getInstance()));
    return builder.build();
  }

  public WitnessList getPaginatedNowWitnessList(long offset, long limit) throws
      MaintenanceUnavailableException {
    if (limit <= 0 || offset < 0) {
      return null;
    }
    if (limit > WITNESS_COUNT_LIMIT_MAX) {
      limit = WITNESS_COUNT_LIMIT_MAX;
    }

    /*
      In the maintenance period, the VoteStores will be cleared.
      To avoid the race condition of VoteStores deleted but Witness vote counts not updated,
      return retry error.
      Only apply to requests that rely on the latest block,
      which means the normal fullnode requests with HEAD cursor.
    */
    boolean isMaintenance = chainBaseManager.getDynamicPropertiesStore().getStateFlag() == 1;
    if (isMaintenance && !Args.getInstance().isSolidityNode() && getCursor() == Cursor.HEAD) {
      String message =
          "Service temporarily unavailable during maintenance period. Please try again later.";
      throw new MaintenanceUnavailableException(message);
    }
    // It contains the final vote count at the end of the last epoch.
    List<WitnessCapsule> witnessCapsuleList = chainBaseManager.getWitnessStore().getAllWitnesses();
    if (offset >= witnessCapsuleList.size()) {
      return null;
    }

    VotesStore votesStore = chainBaseManager.getVotesStore();
    // Count the vote changes for each witness in the current epoch, it is maybe negative.
    Map<ByteString, Long> countWitness = countVote(votesStore);

    // Iterate through the witness list to apply vote changes and calculate the real-time vote count
    witnessCapsuleList.forEach(witnessCapsule -> {
      long voteCount = countWitness.getOrDefault(witnessCapsule.getAddress(), 0L);
      witnessCapsule.setVoteCount(witnessCapsule.getVoteCount() + voteCount);
    });

    // Use the same sorting logic as in the Maintenance period
    WitnessStore.sortWitnesses(witnessCapsuleList,
        chainBaseManager.getDynamicPropertiesStore().allowWitnessSortOptimization());

    List<WitnessCapsule> sortedWitnessList = witnessCapsuleList.stream()
        .skip(offset)
        .limit(limit)
        .collect(Collectors.toList());

    WitnessList.Builder builder = WitnessList.newBuilder();
    sortedWitnessList.forEach(witnessCapsule ->
        builder.addWitnesses(witnessCapsule.getInstance()));

    return builder.build();
  }

  /**
   * Counts vote changes for witnesses in the current epoch.
   *
   * Vote count changes are tracked as follows:
   * - Negative values for votes removed from previous witness in the last epoch
   * - Positive values for votes added to new witness in the current epoch
   *
   * Example:
   * an Account X had 100 votes for witness W1 in the previous epoch.
   * In the current epoch, X changes votes to:
   * - W2: 60 votes
   * - W3: 80 votes
   *
   * Resulting vote changes:
   * - W1: -100 (votes removed)
   * - W2: +60 (new votes)
   * - W3: +80 (new votes)
   */
  private Map<ByteString, Long> countVote(VotesStore votesStore) {
    // Initialize a result map to store vote changes for each witness
    Map<ByteString, Long> countWitness = Maps.newHashMap();

    // VotesStore is a key-value store, where the key is the address of the voter
    Iterator<Entry<byte[], VotesCapsule>> dbIterator = votesStore.iterator();

    while (dbIterator.hasNext()) {
      Entry<byte[], VotesCapsule> next = dbIterator.next();
      VotesCapsule votes = next.getValue();

      /**
       * VotesCapsule contains two lists:
       * - Old votes: Last votes from the previous epoch, updated in maintenance period
       * - New votes: Latest votes in current epoch, updated after each vote transaction
       */
      votes.getOldVotes().forEach(vote -> {
        ByteString voteAddress = vote.getVoteAddress();
        long voteCount = vote.getVoteCount();
        countWitness.put(voteAddress,
            countWitness.getOrDefault(voteAddress, 0L) - voteCount);
      });
      votes.getNewVotes().forEach(vote -> {
        ByteString voteAddress = vote.getVoteAddress();
        long voteCount = vote.getVoteCount();
        countWitness.put(voteAddress,
            countWitness.getOrDefault(voteAddress, 0L) + voteCount);
      });
    }
    return countWitness;
  }

  public ProposalList getProposalList() {
    ProposalList.Builder builder = ProposalList.newBuilder();
    List<ProposalCapsule> proposalCapsuleList =
        chainBaseManager.getProposalStore().getAllProposals();
    proposalCapsuleList
        .forEach(proposalCapsule -> builder.addProposals(proposalCapsule.getInstance()));
    return builder.build();
  }

  public DelegatedResourceList getDelegatedResource(ByteString fromAddress, ByteString toAddress) {
    DelegatedResourceList.Builder builder = DelegatedResourceList.newBuilder();
    byte[] dbKey = DelegatedResourceCapsule
        .createDbKey(fromAddress.toByteArray(), toAddress.toByteArray());
    DelegatedResourceCapsule delegatedResourceCapsule = chainBaseManager.getDelegatedResourceStore()
        .get(dbKey);
    if (delegatedResourceCapsule != null) {
      builder.addDelegatedResource(delegatedResourceCapsule.getInstance());
    }
    return builder.build();
  }

  public DelegatedResourceList getDelegatedResourceV2(
          ByteString fromAddress, ByteString toAddress) {
    DelegatedResourceList.Builder builder = DelegatedResourceList.newBuilder();
    byte[] dbKey = DelegatedResourceCapsule
        .createDbKeyV2(fromAddress.toByteArray(), toAddress.toByteArray(), false);
    DelegatedResourceCapsule unlockResource = chainBaseManager.getDelegatedResourceStore()
        .get(dbKey);
    if (nonEmptyResource(unlockResource)) {
      builder.addDelegatedResource(unlockResource.getInstance());
    }
    dbKey = DelegatedResourceCapsule
        .createDbKeyV2(fromAddress.toByteArray(), toAddress.toByteArray(), true);
    DelegatedResourceCapsule lockResource = chainBaseManager.getDelegatedResourceStore()
        .get(dbKey);
    if (nonEmptyResource(lockResource)) {
      builder.addDelegatedResource(lockResource.getInstance());
    }
    return builder.build();
  }

  private boolean nonEmptyResource(DelegatedResourceCapsule resource) {
    return Objects.nonNull(resource) && !(resource.getExpireTimeForBandwidth() == 0
        && resource.getExpireTimeForEnergy() == 0
        && resource.getFrozenBalanceForBandwidth() == 0
        && resource.getFrozenBalanceForEnergy() == 0);
  }

  public GrpcAPI.CanWithdrawUnfreezeAmountResponseMessage getCanWithdrawUnfreezeAmount(
          ByteString ownerAddress, long timestamp) {
    GrpcAPI.CanWithdrawUnfreezeAmountResponseMessage.Builder builder =
            GrpcAPI.CanWithdrawUnfreezeAmountResponseMessage.newBuilder();
    if (timestamp < 0) {
      return builder.build();
    }

    long canWithdrawUnfreezeAmount;

    AccountStore accountStore = chainBaseManager.getAccountStore();
    DynamicPropertiesStore dynamicStore = chainBaseManager.getDynamicPropertiesStore();
    AccountCapsule accountCapsule = accountStore.get(ownerAddress.toByteArray());
    if (accountCapsule == null) {
      return builder.build();
    }

    if (timestamp == 0) {
      timestamp = dynamicStore.getLatestBlockHeaderTimestamp();
    }

    List<UnFreezeV2> unfrozenV2List = accountCapsule.getInstance().getUnfrozenV2List();
    long finalTimestamp = timestamp;

    canWithdrawUnfreezeAmount = unfrozenV2List
            .stream().filter(unfrozenV2 -> unfrozenV2.getUnfreezeExpireTime() <= finalTimestamp)
            .mapToLong(UnFreezeV2::getUnfreezeAmount).sum();

    builder.setAmount(canWithdrawUnfreezeAmount);
    return builder.build();
  }

  public GrpcAPI.CanDelegatedMaxSizeResponseMessage getCanDelegatedMaxSize(
          ByteString ownerAddress,
          int resourceType) {
    return getCanDelegatedMaxSize(ownerAddress, resourceType, PQScheme.UNKNOWN_PQ_SCHEME);
  }

  public GrpcAPI.CanDelegatedMaxSizeResponseMessage getCanDelegatedMaxSize(
          ByteString ownerAddress,
          int resourceType,
          PQScheme pqScheme) {
    long canDelegatedMaxSize = 0L;
    GrpcAPI.CanDelegatedMaxSizeResponseMessage.Builder builder =
          GrpcAPI.CanDelegatedMaxSizeResponseMessage.newBuilder();
    if (Common.ResourceCode.BANDWIDTH.getNumber() == resourceType) {
      canDelegatedMaxSize = this.calcCanDelegatedBandWidthMaxSize(ownerAddress, pqScheme);
    } else if (Common.ResourceCode.ENERGY.getNumber() == resourceType) {
      canDelegatedMaxSize = this.calcCanDelegatedEnergyMaxSize(ownerAddress);
    }

    if (canDelegatedMaxSize < TRX_PRECISION) {
      canDelegatedMaxSize = 0L;
    }
    builder.setMaxSize(canDelegatedMaxSize);
    return builder.build();
  }

  public GrpcAPI.GetAvailableUnfreezeCountResponseMessage getAvailableUnfreezeCount(
          ByteString ownerAddress) {
    long getAvailableUnfreezeCount;
    GrpcAPI.GetAvailableUnfreezeCountResponseMessage.Builder builder =
            GrpcAPI.GetAvailableUnfreezeCountResponseMessage.newBuilder();

    AccountStore accountStore = chainBaseManager.getAccountStore();
    DynamicPropertiesStore dynamicStore = chainBaseManager.getDynamicPropertiesStore();
    AccountCapsule accountCapsule = accountStore.get(ownerAddress.toByteArray());
    if (accountCapsule == null) {
      return builder.build();
    }
    long now = dynamicStore.getLatestBlockHeaderTimestamp();

    long getUsedUnfreezeCount = accountCapsule.getUnfreezingV2Count(now);
    getAvailableUnfreezeCount = UnfreezeBalanceV2Actuator.getUNFREEZE_MAX_TIMES()
            - getUsedUnfreezeCount;
    builder.setCount(getAvailableUnfreezeCount);
    return builder.build();
  }

  public long calcCanDelegatedBandWidthMaxSize(
          ByteString ownerAddress) {
    return calcCanDelegatedBandWidthMaxSize(ownerAddress, PQScheme.UNKNOWN_PQ_SCHEME);
  }

  public long calcCanDelegatedBandWidthMaxSize(
          ByteString ownerAddress, PQScheme pqScheme) {
    AccountStore accountStore = chainBaseManager.getAccountStore();
    DynamicPropertiesStore dynamicStore = chainBaseManager.getDynamicPropertiesStore();
    AccountCapsule ownerCapsule = accountStore.get(ownerAddress.toByteArray());
    if (ownerCapsule == null) {
      return 0L;
    }

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    processor.updateUsage(ownerCapsule);

    long accountNetUsage = ownerCapsule.getNetUsage();
    accountNetUsage += TransactionUtil.estimateConsumeBandWidthSize(dynamicStore,
            ownerCapsule.getFrozenV2BalanceForBandwidth(), pqScheme);

    long netUsage = (long) (accountNetUsage * TRX_PRECISION * ((double)
            (dynamicStore.getTotalNetWeight()) / dynamicStore.getTotalNetLimit()));

    long v2NetUsage = getV2NetUsage(ownerCapsule, netUsage, dynamicStore.disableJavaLangMath());

    long maxSize = ownerCapsule.getFrozenV2BalanceForBandwidth() - v2NetUsage;
    return max(0, maxSize, dynamicStore.disableJavaLangMath());
  }

  public long calcCanDelegatedEnergyMaxSize(ByteString ownerAddress) {
    AccountStore accountStore = chainBaseManager.getAccountStore();
    DynamicPropertiesStore dynamicStore = chainBaseManager.getDynamicPropertiesStore();
    AccountCapsule ownerCapsule = accountStore.get(ownerAddress.toByteArray());
    if (ownerCapsule == null) {
      return 0L;
    }

    EnergyProcessor processor = new EnergyProcessor(dynamicStore, accountStore);
    processor.updateUsage(ownerCapsule);

    long energyUsage = (long) (ownerCapsule.getEnergyUsage() * TRX_PRECISION * ((double)
            (dynamicStore.getTotalEnergyWeight()) / dynamicStore.getTotalEnergyCurrentLimit()));

    long v2EnergyUsage = getV2EnergyUsage(ownerCapsule, energyUsage,
        dynamicStore.disableJavaLangMath());

    long maxSize =  ownerCapsule.getFrozenV2BalanceForEnergy() - v2EnergyUsage;
    return max(0, maxSize, dynamicStore.disableJavaLangMath());
  }

  public DelegatedResourceAccountIndex getDelegatedResourceAccountIndex(ByteString address) {
    if (address == null || address.size() != DecodeUtil.ADDRESS_SIZE / 2) {
      return DelegatedResourceAccountIndex.getDefaultInstance();
    }
    DelegatedResourceAccountIndexCapsule accountIndexCapsule =
        chainBaseManager.getDelegatedResourceAccountIndexStore().getIndex(address.toByteArray());
    if (accountIndexCapsule != null) {
      return accountIndexCapsule.getInstance();
    } else {
      return DelegatedResourceAccountIndex.getDefaultInstance();
    }
  }

  public DelegatedResourceAccountIndex getDelegatedResourceAccountIndexV2(ByteString address) {
    if (address == null || address.size() != DecodeUtil.ADDRESS_SIZE / 2) {
      return DelegatedResourceAccountIndex.getDefaultInstance();
    }
    DelegatedResourceAccountIndexCapsule accountIndexCapsule = chainBaseManager
        .getDelegatedResourceAccountIndexStore().getV2Index(address.toByteArray());
    if (accountIndexCapsule != null) {
      return accountIndexCapsule.getInstance();
    } else {
      return DelegatedResourceAccountIndex.getDefaultInstance();
    }
  }

  public ExchangeList getExchangeList() {
    ExchangeList.Builder builder = ExchangeList.newBuilder();
    List<ExchangeCapsule> exchangeCapsuleList =
        getExchangeStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
            chainBaseManager.getExchangeStore(),
            chainBaseManager.getExchangeV2Store()).getAllExchanges();

    exchangeCapsuleList
        .forEach(exchangeCapsule -> builder.addExchanges(exchangeCapsule.getInstance()));
    return builder.build();
  }

  public Protocol.ChainParameters getChainParameters() {
    Protocol.ChainParameters.Builder builder = Protocol.ChainParameters.newBuilder();

    // MAINTENANCE_TIME_INTERVAL, //ms  ,0
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getMaintenanceTimeInterval")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getMaintenanceTimeInterval())
            .build());
    //    ACCOUNT_UPGRADE_COST, //SUN ,1
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAccountUpgradeCost")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAccountUpgradeCost())
            .build());
    //    CREATE_ACCOUNT_FEE, //SUN ,2
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getCreateAccountFee")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getCreateAccountFee())
            .build());
    //    TRANSACTION_FEE, //SUN ,3
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getTransactionFee")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getTransactionFee())
            .build());
    //    ASSET_ISSUE_FEE, //SUN ,4
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAssetIssueFee")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAssetIssueFee())
            .build());
    //    WITNESS_PAY_PER_BLOCK, //SUN ,5
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getWitnessPayPerBlock")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getWitnessPayPerBlock())
            .build());
    //    WITNESS_STANDBY_ALLOWANCE, //SUN ,6
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getWitnessStandbyAllowance")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getWitnessStandbyAllowance())
            .build());
    //    CREATE_NEW_ACCOUNT_FEE_IN_SYSTEM_CONTRACT, //SUN ,7
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getCreateNewAccountFeeInSystemContract")
            .setValue(chainBaseManager.getDynamicPropertiesStore()
                .getCreateNewAccountFeeInSystemContract())
            .build());
    //    CREATE_NEW_ACCOUNT_BANDWIDTH_RATE, // 1 ~ ,8
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getCreateNewAccountBandwidthRate")
            .setValue(chainBaseManager.getDynamicPropertiesStore()
                .getCreateNewAccountBandwidthRate()).build());
    //    ALLOW_CREATION_OF_CONTRACTS, // 0 / >0 ,9
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowCreationOfContracts")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowCreationOfContracts())
            .build());
    //    REMOVE_THE_POWER_OF_THE_GR,  // 1 ,10
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getRemoveThePowerOfTheGr")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getRemoveThePowerOfTheGr())
            .build());
    //    ENERGY_FEE, // SUN, 11
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getEnergyFee")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getEnergyFee())
            .build());
    //    EXCHANGE_CREATE_FEE, // SUN, 12
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getExchangeCreateFee")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getExchangeCreateFee())
            .build());
    //    MAX_CPU_TIME_OF_ONE_TX, // ms, 13
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getMaxCpuTimeOfOneTx")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getMaxCpuTimeOfOneTx())
            .build());
    //    ALLOW_UPDATE_ACCOUNT_NAME, // 1, 14
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowUpdateAccountName")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowUpdateAccountName())
            .build());
    //    ALLOW_SAME_TOKEN_NAME, // 1, 15
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowSameTokenName")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowSameTokenName())
            .build());
    //    ALLOW_DELEGATE_RESOURCE, // 0, 16
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowDelegateResource")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowDelegateResource())
            .build());
    //    TOTAL_ENERGY_LIMIT, // 50,000,000,000, 17
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getTotalEnergyLimit")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getTotalEnergyLimit())
            .build());
    //    ALLOW_TVM_TRANSFER_TRC10, // 1, 18
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowTvmTransferTrc10")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowTvmTransferTrc10())
            .build());
    //    TOTAL_CURRENT_ENERGY_LIMIT, // 50,000,000,000, 19
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getTotalEnergyCurrentLimit")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getTotalEnergyCurrentLimit())
            .build());
    //    ALLOW_MULTI_SIGN, // 1, 20
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowMultiSign")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowMultiSign())
            .build());
    //    ALLOW_ADAPTIVE_ENERGY, // 1, 21
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowAdaptiveEnergy")
            .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowAdaptiveEnergy())
            .build());
    //other chainParameters
    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getTotalEnergyTargetLimit")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getTotalEnergyTargetLimit())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getTotalEnergyAverageUsage")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getTotalEnergyAverageUsage())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getUpdateAccountPermissionFee")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getUpdateAccountPermissionFee())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMultiSignFee")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getMultiSignFee())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowAccountStateRoot")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowAccountStateRoot())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowProtoFilterNum")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowProtoFilterNum())
        .build());

    // ALLOW_TVM_CONSTANTINOPLE
    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmConstantinople")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowTvmConstantinople())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmSolidity059")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getAllowTvmSolidity059())
        .build());

    // ALLOW_TVM_ISTANBUL
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder().setKey("getAllowTvmIstanbul")
            .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmIstanbul()).build());

    // ALLOW_ZKSNARK_TRANSACTION
    //    builder.addChainParameter(
    //        Protocol.ChainParameters.ChainParameter.newBuilder()
    //            .setKey("getAllowShieldedTransaction")
    //            .setValue(dbManager.getDynamicPropertiesStore().getAllowShieldedTransaction())
    //            .build());
    //
    //    // SHIELDED_TRANSACTION_FEE
    //    builder.addChainParameter(
    //        Protocol.ChainParameters.ChainParameter.newBuilder()
    //            .setKey("getShieldedTransactionFee")
    //            .setValue(dbManager.getDynamicPropertiesStore().getShieldedTransactionFee())
    //            .build());
    //
    //    // ShieldedTransactionCreateAccountFee
    //    builder.addChainParameter(
    //        Protocol.ChainParameters.ChainParameter.newBuilder()
    //            .setKey("getShieldedTransactionCreateAccountFee")
    //            .setValue(
    //                dbManager.getDynamicPropertiesStore()
    //                .getShieldedTransactionCreateAccountFee())
    //            .build());

    // ALLOW_SHIELDED_TRC20_TRANSACTION
    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowShieldedTRC20Transaction")
            .setValue(
                dbManager.getDynamicPropertiesStore().getAllowShieldedTRC20Transaction())
            .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getForbidTransferToContract")
        .setValue(dbManager.getDynamicPropertiesStore().getForbidTransferToContract())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAdaptiveResourceLimitTargetRatio")
        .setValue(
            chainBaseManager.getDynamicPropertiesStore()
                .getAdaptiveResourceLimitTargetRatio() / (24 * 60)).build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAdaptiveResourceLimitMultiplier")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getAdaptiveResourceLimitMultiplier())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getChangeDelegation")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getChangeDelegation())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getWitness127PayPerBlock")
        .setValue(chainBaseManager.getDynamicPropertiesStore().getWitness127PayPerBlock())
        .build());

    builder.addChainParameter(
        Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getAllowMarketTransaction")
            .setValue(dbManager.getDynamicPropertiesStore().getAllowMarketTransaction())
            .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMarketSellFee")
        .setValue(dbManager.getDynamicPropertiesStore().getMarketSellFee())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMarketCancelFee")
        .setValue(dbManager.getDynamicPropertiesStore().getMarketCancelFee())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowPBFT")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowPBFT())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTransactionFeePool")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTransactionFeePool())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMaxFeeLimit")
        .setValue(dbManager.getDynamicPropertiesStore().getMaxFeeLimit())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowOptimizeBlackHole")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowBlackHoleOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowNewResourceModel")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowNewResourceModel())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmFreeze")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmFreeze())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmVote")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmVote())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmLondon")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmLondon())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmCompatibleEvm")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmCompatibleEvm())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowAccountAssetOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowAccountAssetOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getFreeNetLimit")
        .setValue(dbManager.getDynamicPropertiesStore().getFreeNetLimit())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getTotalNetLimit")
        .setValue(dbManager.getDynamicPropertiesStore().getTotalNetLimit())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowHigherLimitForMaxCpuTimeOfOneTx")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowHigherLimitForMaxCpuTimeOfOneTx())
        .build());
    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowAssetOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowAssetOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowNewReward")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowNewReward())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMemoFee")
        .setValue(dbManager.getDynamicPropertiesStore().getMemoFee())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowDelegateOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowDelegateOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
            .setKey("getUnfreezeDelayDays")
            .setValue(dbManager.getDynamicPropertiesStore().getUnfreezeDelayDays())
            .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowOptimizedReturnValueOfChainId")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowOptimizedReturnValueOfChainId())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowDynamicEnergy")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowDynamicEnergy())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getDynamicEnergyThreshold")
        .setValue(dbManager.getDynamicPropertiesStore().getDynamicEnergyThreshold())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getDynamicEnergyIncreaseFactor")
        .setValue(dbManager.getDynamicPropertiesStore().getDynamicEnergyIncreaseFactor())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getDynamicEnergyMaxFactor")
        .setValue(dbManager.getDynamicPropertiesStore().getDynamicEnergyMaxFactor())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmShangHai")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmShangHai())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowCancelAllUnfreezeV2")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowCancelAllUnfreezeV2())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMaxDelegateLockPeriod")
        .setValue(dbManager.getDynamicPropertiesStore().getMaxDelegateLockPeriod())
        .build());
    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowOldRewardOpt")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowOldRewardOpt())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowEnergyAdjustment")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowEnergyAdjustment())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getMaxCreateAccountTxSize")
        .setValue(dbManager.getDynamicPropertiesStore().getMaxCreateAccountTxSize())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowStrictMath")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowStrictMath())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getConsensusLogicOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getConsensusLogicOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmCancun")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmCancun())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmBlob")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmBlob())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmSelfdestructRestriction")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmSelfdestructRestriction())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getProposalExpireTime")
        .setValue(dbManager.getDynamicPropertiesStore().getProposalExpireTime())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmOsaka")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmOsaka())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmPrague")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmPrague())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowHardenResourceCalculation")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowHardenResourceCalculation())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowHardenExchangeCalculation")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowHardenExchangeCalculation())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowFnDsa512")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowFnDsa512())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowMlDsa44")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowMlDsa44())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowSlhDsa")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowSlhDsa())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmSlhDsa")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmSlhDsa())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowOptimizeTvmStorage")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowOptimizeTvmStorage())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowStrictEcdsaValidation")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowStrictEcdsaValidation())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getCloseExchange")
        .setValue(dbManager.getDynamicPropertiesStore().getCloseExchange())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowOptimizeTvmStorageKey")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowOptimizeTvmStorageKey())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmVotePowerOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmVotePowerOptimization())
        .build());

    builder.addChainParameter(Protocol.ChainParameters.ChainParameter.newBuilder()
        .setKey("getAllowTvmResourceOptimization")
        .setValue(dbManager.getDynamicPropertiesStore().getAllowTvmResourceOptimization())
        .build());

    return builder.build();
  }

  public AssetIssueList getAssetIssueList() {
    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    AssetIssueList.Builder builder = AssetIssueList.newBuilder();

    getAssetIssueStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
        chainBaseManager.getAssetIssueStore(),
        chainBaseManager.getAssetIssueV2Store()).getAllAssetIssues()
        .forEach(
            issueCapsule -> {
              processor.updateUsage(issueCapsule);
              builder.addAssetIssue(issueCapsule.getInstance());
            });

    return builder.build();
  }

  public AssetIssueList getAssetIssueList(long offset, long limit) {
    AssetIssueList.Builder builder = AssetIssueList.newBuilder();

    List<AssetIssueCapsule> assetIssueList =
        getAssetIssueStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
            chainBaseManager.getAssetIssueStore(),
            chainBaseManager.getAssetIssueV2Store()).getAssetIssuesPaginated(offset, limit);

    if (CollectionUtils.isEmpty(assetIssueList)) {
      return null;
    }

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    assetIssueList.forEach(
        issueCapsule -> {
          processor.updateUsage(issueCapsule);
          builder.addAssetIssue(issueCapsule.getInstance());
        }
    );
    return builder.build();
  }

  public AssetIssueList getAssetIssueByAccount(ByteString accountAddress) {
    if (accountAddress == null || accountAddress.isEmpty()) {
      return null;
    }

    List<AssetIssueCapsule> assetIssueCapsuleList =
        getAssetIssueStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
            chainBaseManager.getAssetIssueStore(),
            chainBaseManager.getAssetIssueV2Store()).getAllAssetIssues();

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    AssetIssueList.Builder builder = AssetIssueList.newBuilder();
    assetIssueCapsuleList.stream()
        .filter(assetIssueCapsule -> assetIssueCapsule.getOwnerAddress().equals(accountAddress))
        .forEach(
            issueCapsule -> {
              processor.updateUsage(issueCapsule);
              builder.addAssetIssue(issueCapsule.getInstance());
            });

    return builder.build();
  }

  private Map<String, Long> setAssetNetLimit(Map<String, Long> assetNetLimitMap,
      AccountCapsule accountCapsule) {
    Map<String, Long> allFreeAssetNetUsage;
    if (chainBaseManager.getDynamicPropertiesStore().getAllowSameTokenName() == 0) {
      allFreeAssetNetUsage = accountCapsule.getAllFreeAssetNetUsage();
      allFreeAssetNetUsage.keySet().forEach(asset -> {
        byte[] key = ByteArray.fromString(asset);
        assetNetLimitMap
            .put(asset, chainBaseManager.getAssetIssueStore().get(key).getFreeAssetNetLimit());
      });
    } else {
      allFreeAssetNetUsage = accountCapsule.getAllFreeAssetNetUsageV2();
      allFreeAssetNetUsage.keySet().forEach(asset -> {
        byte[] key = ByteArray.fromString(asset);
        assetNetLimitMap
            .put(asset, chainBaseManager.getAssetIssueV2Store().get(key).getFreeAssetNetLimit());
      });
    }
    return allFreeAssetNetUsage;
  }

  public AccountNetMessage getAccountNet(ByteString accountAddress) {
    if (accountAddress == null || accountAddress.isEmpty()) {
      return null;
    }
    AccountNetMessage.Builder builder = AccountNetMessage.newBuilder();
    AccountCapsule accountCapsule =
        chainBaseManager.getAccountStore().get(accountAddress.toByteArray());
    if (accountCapsule == null) {
      return null;
    }

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    processor.updateUsage(accountCapsule);

    long netLimit = processor
        .calculateGlobalNetLimit(accountCapsule);
    long freeNetLimit = chainBaseManager.getDynamicPropertiesStore().getFreeNetLimit();
    long totalNetLimit = chainBaseManager.getDynamicPropertiesStore().getTotalNetLimit();
    long totalNetWeight = chainBaseManager.getDynamicPropertiesStore().getTotalNetWeight();

    Map<String, Long> assetNetLimitMap = new HashMap<>();
    Map<String, Long> allFreeAssetNetUsage = setAssetNetLimit(assetNetLimitMap, accountCapsule);

    builder.setFreeNetUsed(accountCapsule.getFreeNetUsage())
        .setFreeNetLimit(freeNetLimit)
        .setNetUsed(accountCapsule.getNetUsage())
        .setNetLimit(netLimit)
        .setTotalNetLimit(totalNetLimit)
        .setTotalNetWeight(totalNetWeight)
        .putAllAssetNetUsed(allFreeAssetNetUsage)
        .putAllAssetNetLimit(assetNetLimitMap);
    return builder.build();
  }

  public AccountResourceMessage getAccountResource(ByteString accountAddress) {
    if (accountAddress == null || accountAddress.isEmpty()) {
      return null;
    }
    AccountResourceMessage.Builder builder = AccountResourceMessage.newBuilder();
    AccountCapsule accountCapsule =
        chainBaseManager.getAccountStore().get(accountAddress.toByteArray());
    if (accountCapsule == null) {
      return null;
    }

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    processor.updateUsage(accountCapsule);

    EnergyProcessor energyProcessor = new EnergyProcessor(
        chainBaseManager.getDynamicPropertiesStore(),
        chainBaseManager.getAccountStore());
    energyProcessor.updateUsage(accountCapsule);

    long netLimit = processor
        .calculateGlobalNetLimit(accountCapsule);
    long freeNetLimit = chainBaseManager.getDynamicPropertiesStore().getFreeNetLimit();
    long totalNetLimit = chainBaseManager.getDynamicPropertiesStore().getTotalNetLimit();
    long totalNetWeight = chainBaseManager.getDynamicPropertiesStore().getTotalNetWeight();
    long totalTronPowerWeight = chainBaseManager.getDynamicPropertiesStore()
        .getTotalTronPowerWeight();
    long energyLimit = energyProcessor
        .calculateGlobalEnergyLimit(accountCapsule);
    long totalEnergyLimit =
        chainBaseManager.getDynamicPropertiesStore().getTotalEnergyCurrentLimit();
    long totalEnergyWeight =
        chainBaseManager.getDynamicPropertiesStore().getTotalEnergyWeight();

    long storageLimit = accountCapsule.getAccountResource().getStorageLimit();
    long storageUsage = accountCapsule.getAccountResource().getStorageUsage();
    long allTronPowerUsage = accountCapsule.getTronPowerUsage();
    long allTronPower = accountCapsule.getAllTronPower() / TRX_PRECISION;

    Map<String, Long> assetNetLimitMap = new HashMap<>();
    Map<String, Long> allFreeAssetNetUsage = setAssetNetLimit(assetNetLimitMap, accountCapsule);

    builder.setFreeNetUsed(accountCapsule.getFreeNetUsage())
        .setFreeNetLimit(freeNetLimit)
        .setNetUsed(accountCapsule.getNetUsage())
        .setNetLimit(netLimit)
        .setTotalNetLimit(totalNetLimit)
        .setTotalNetWeight(totalNetWeight)
        .setTotalTronPowerWeight(totalTronPowerWeight)
        .setEnergyLimit(energyLimit)
        .setEnergyUsed(accountCapsule.getAccountResource().getEnergyUsage())
        .setTronPowerUsed(allTronPowerUsage)
        .setTronPowerLimit(allTronPower)
        .setTotalEnergyLimit(totalEnergyLimit)
        .setTotalEnergyWeight(totalEnergyWeight)
        .setStorageLimit(storageLimit)
        .setStorageUsed(storageUsage)
        .putAllAssetNetUsed(allFreeAssetNetUsage)
        .putAllAssetNetLimit(assetNetLimitMap);
    return builder.build();
  }

  public AssetIssueContract getAssetIssueByName(ByteString assetName)
      throws NonUniqueObjectException {
    if (assetName == null || assetName.isEmpty()) {
      return null;
    }

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    if (chainBaseManager.getDynamicPropertiesStore().getAllowSameTokenName() == 0) {
      // fetch from old DB, same as old logic ops
      AssetIssueCapsule assetIssueCapsule =
          chainBaseManager.getAssetIssueStore().get(assetName.toByteArray());
      if (assetIssueCapsule != null) {
        processor.updateUsage(assetIssueCapsule);
        return assetIssueCapsule.getInstance();
      } else {
        return null;
      }
    } else {
      // get asset issue by name from new DB
      List<AssetIssueCapsule> assetIssueCapsuleList =
          chainBaseManager.getAssetIssueV2Store().getAllAssetIssues();
      AssetIssueList.Builder builder = AssetIssueList.newBuilder();
      assetIssueCapsuleList
          .stream()
          .filter(assetIssueCapsule -> assetIssueCapsule.getName().equals(assetName))
          .forEach(
              issueCapsule -> {
                processor.updateUsage(issueCapsule);
                builder.addAssetIssue(issueCapsule.getInstance());
              });

      // check count
      if (builder.getAssetIssueCount() > 1) {
        throw new NonUniqueObjectException(
            "To get more than one asset, please use getAssetIssueById syntax");
      } else {
        // fetch from DB by assetName as id
        AssetIssueCapsule assetIssueCapsule =
            chainBaseManager.getAssetIssueV2Store().get(assetName.toByteArray());

        if (assetIssueCapsule != null) {
          processor.updateUsage(assetIssueCapsule);

          // check already fetch
          if (builder.getAssetIssueCount() > 0
              && builder.getAssetIssue(0).getId()
              .equals(assetIssueCapsule.getInstance().getId())) {
            return assetIssueCapsule.getInstance();
          }

          builder.addAssetIssue(assetIssueCapsule.getInstance());
          // check count
          if (builder.getAssetIssueCount() > 1) {
            throw new NonUniqueObjectException(
                "To get more than one asset, please use getAssetIssueById syntax");
          }
        }
      }

      if (builder.getAssetIssueCount() > 0) {
        return builder.getAssetIssue(0);
      } else {
        return null;
      }
    }
  }

  public AssetIssueList getAssetIssueListByName(ByteString assetName) {
    if (assetName == null || assetName.isEmpty()) {
      return null;
    }

    List<AssetIssueCapsule> assetIssueCapsuleList =
        getAssetIssueStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
            chainBaseManager.getAssetIssueStore(),
            chainBaseManager.getAssetIssueV2Store()).getAllAssetIssues();

    BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
    AssetIssueList.Builder builder = AssetIssueList.newBuilder();
    assetIssueCapsuleList.stream()
        .filter(assetIssueCapsule -> assetIssueCapsule.getName().equals(assetName))
        .forEach(
            issueCapsule -> {
              processor.updateUsage(issueCapsule);
              builder.addAssetIssue(issueCapsule.getInstance());
            });

    return builder.build();
  }

  public AssetIssueContract getAssetIssueById(String assetId) {
    if (assetId == null || assetId.isEmpty()) {
      return null;
    }
    AssetIssueCapsule assetIssueCapsule = chainBaseManager.getAssetIssueV2Store()
        .get(ByteArray.fromString(assetId));
    if (assetIssueCapsule != null) {
      BandwidthProcessor processor = new BandwidthProcessor(chainBaseManager);
      processor.updateUsage(assetIssueCapsule);

      return assetIssueCapsule.getInstance();
    } else {
      return null;
    }
  }

  public NumberMessage totalTransaction() {
    NumberMessage.Builder builder = NumberMessage.newBuilder()
        .setNum(chainBaseManager.getTransactionStore().getTotalTransactions());
    return builder.build();
  }

  public NumberMessage getNextMaintenanceTime() {
    NumberMessage.Builder builder = NumberMessage.newBuilder()
        .setNum(chainBaseManager.getDynamicPropertiesStore().getNextMaintenanceTime());
    return builder.build();
  }

  public Block getBlockById(ByteString blockId) {
    if (Objects.isNull(blockId)) {
      return null;
    }
    Block block = null;
    try {
      block = chainBaseManager.getBlockStore().get(blockId.toByteArray()).getInstance();
    } catch (StoreException e) {
      logger.warn(e.getMessage());
    }
    return block;
  }

  public BlockList getBlocksByLimitNext(long number, long limit) {
    if (limit <= 0) {
      return null;
    }
    BlockList.Builder blockListBuilder = BlockList.newBuilder();
    chainBaseManager.getBlockStore().getLimitNumber(number, limit).forEach(
        blockCapsule -> blockListBuilder.addBlock(blockCapsule.getInstance()));
    return blockListBuilder.build();
  }

  public BlockList getBlockByLatestNum(long getNum) {
    BlockList.Builder blockListBuilder = BlockList.newBuilder();
    chainBaseManager.getBlockStore().getBlockByLatestNum(getNum).forEach(
        blockCapsule -> blockListBuilder.addBlock(blockCapsule.getInstance()));
    return blockListBuilder.build();
  }

  public Transaction getTransactionById(ByteString transactionId) {
    if (Objects.isNull(transactionId)) {
      return null;
    }
    TransactionCapsule transactionCapsule = null;
    try {
      transactionCapsule = chainBaseManager.getTransactionStore()
          .get(transactionId.toByteArray());
    } catch (StoreException e) {
      return null;
    }
    if (transactionCapsule != null) {
      return transactionCapsule.getInstance();
    }
    return null;
  }

  public TransactionCapsule getTransactionCapsuleById(ByteString transactionId) {
    if (Objects.isNull(transactionId)) {
      return null;
    }
    TransactionCapsule transactionCapsule;
    try {
      transactionCapsule = chainBaseManager.getTransactionStore()
          .get(transactionId.toByteArray());
    } catch (StoreException e) {
      return null;
    }

    return transactionCapsule;
  }

  public TransactionInfo getTransactionInfoById(ByteString transactionId) {
    if (Objects.isNull(transactionId)) {
      return null;
    }
    TransactionInfoCapsule transactionInfoCapsule;
    try {
      transactionInfoCapsule = chainBaseManager.getTransactionRetStore()
          .getTransactionInfo(transactionId.toByteArray());
    } catch (StoreException e) {
      return null;
    }
    if (transactionInfoCapsule != null) {
      return transactionInfoCapsule.getInstance();
    }
    try {
      transactionInfoCapsule = chainBaseManager.getTransactionHistoryStore()
          .get(transactionId.toByteArray());
    } catch (BadItemException e) {
      return null;
    }

    return transactionInfoCapsule == null ? null : transactionInfoCapsule.getInstance();
  }

  public Proposal getProposalById(ByteString proposalId) {
    if (Objects.isNull(proposalId)) {
      return null;
    }
    ProposalCapsule proposalCapsule = null;
    try {
      proposalCapsule = chainBaseManager.getProposalStore()
          .get(proposalId.toByteArray());
    } catch (StoreException e) {
      logger.warn(e.getMessage());
    }
    if (proposalCapsule != null) {
      return proposalCapsule.getInstance();
    }
    return null;
  }

  public Exchange getExchangeById(ByteString exchangeId) {
    if (Objects.isNull(exchangeId)) {
      return null;
    }
    ExchangeCapsule exchangeCapsule;
    try {
      exchangeCapsule = getExchangeStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
          chainBaseManager.getExchangeStore(),
          chainBaseManager.getExchangeV2Store()).get(exchangeId.toByteArray());
    } catch (StoreException e) {
      return null;
    }
    if (exchangeCapsule != null) {
      return exchangeCapsule.getInstance();
    }
    return null;
  }

  private void checkAllowShieldedTransactionApi() throws ZksnarkException {
    if (!Args.getInstance().isAllowShieldedTransactionApi()) {
      throw new ZksnarkException(SHIELDED_ID_NOT_ALLOWED);
    }
  }

  public BytesMessage getNullifier(ByteString id) {
    if (Objects.isNull(id)) {
      return null;
    }
    BytesCapsule nullifier = null;
    nullifier = chainBaseManager.getNullifierStore().get(id.toByteArray());

    if (nullifier != null) {
      return BytesMessage.newBuilder().setValue(ByteString.copyFrom(nullifier.getData())).build();
    }
    return null;
  }

  private long getBlockNumber(OutputPoint outPoint)
      throws BadItemException {
    ByteString txId = outPoint.getHash();

    long blockNum = chainBaseManager.getTransactionStore().getBlockNumber(txId.toByteArray());
    if (blockNum <= 0) {
      throw new RuntimeException("tx is not found:" + ByteArray.toHexString(txId.toByteArray()));
    }

    return blockNum;
  }

  //in:outPoint, out:blockNumber
  private IncrementalMerkleVoucherContainer createWitness(OutputPoint outPoint, Long blockNumber)
      throws ItemNotFoundException, BadItemException,
      InvalidProtocolBufferException, ZksnarkException {
    ByteString txId = outPoint.getHash();

    //Get the tree in blockNum-1 position
    byte[] treeRoot = chainBaseManager.getMerkleTreeIndexStore().get(blockNumber - 1);
    if (treeRoot == null) {
      throw new RuntimeException("treeRoot is null, blockNumber:" + (blockNumber - 1));
    }

    IncrementalMerkleTreeCapsule treeCapsule = chainBaseManager.getMerkleTreeStore()
        .get(treeRoot);
    if (treeCapsule == null) {
      if ("fbc2f4300c01f0b7820d00e3347c8da4ee614674376cbc45359daa54f9b5493e"
          .equals(ByteArray.toHexString(treeRoot))) {
        treeCapsule = new IncrementalMerkleTreeCapsule();
      } else {
        throw new RuntimeException("tree is null, treeRoot:" + ByteArray.toHexString(treeRoot));
      }

    }
    IncrementalMerkleTreeContainer tree = treeCapsule.toMerkleTreeContainer();

    //Get the block of blockNum
    BlockCapsule block = chainBaseManager.getBlockByNum(blockNumber);

    IncrementalMerkleVoucherContainer witness = null;

    //get the witness in three parts
    boolean found = false;
    for (Transaction transaction : block.getInstance().getTransactionsList()) {

      Contract contract = transaction.getRawData().getContract(0);
      if (contract.getType() == ContractType.ShieldedTransferContract) {
        ShieldedTransferContract zkContract = contract.getParameter()
            .unpack(ShieldedTransferContract.class);

        if (new TransactionCapsule(transaction).getTransactionId().getByteString().equals(txId)) {
          found = true;

          if (outPoint.getIndex() >= zkContract.getReceiveDescriptionCount()) {
            throw new RuntimeException("outPoint.getIndex():" + outPoint.getIndex()
                + " >= zkContract.getReceiveDescriptionCount():" + zkContract
                .getReceiveDescriptionCount());
          }

          int index = 0;
          for (ReceiveDescription receiveDescription : zkContract.getReceiveDescriptionList()) {
            PedersenHashCapsule cmCapsule = new PedersenHashCapsule();
            cmCapsule.setContent(receiveDescription.getNoteCommitment());
            PedersenHash cm = cmCapsule.getInstance();

            if (index < outPoint.getIndex()) {
              tree.append(cm);
            } else if (outPoint.getIndex() == index) {
              tree.append(cm);
              witness = tree.getTreeCapsule().deepCopy()
                  .toMerkleTreeContainer().toVoucher();
            } else {
              if (witness != null) {
                witness.append(cm);
              } else {
                throw new ZksnarkException("witness is null!");
              }
            }

            index++;
          }

        } else {
          for (ReceiveDescription receiveDescription :
              zkContract.getReceiveDescriptionList()) {
            PedersenHashCapsule cmCapsule = new PedersenHashCapsule();
            cmCapsule.setContent(receiveDescription.getNoteCommitment());
            PedersenHash cm = cmCapsule.getInstance();
            if (witness != null) {
              witness.append(cm);
            } else {
              tree.append(cm);
            }

          }
        }
      }
    }

    if (!found) {
      throw new RuntimeException("cm not found");
    }

    return witness;

  }

  private void updateWitnesses(List<IncrementalMerkleVoucherContainer> witnessList, long large,
      int synBlockNum) throws ItemNotFoundException, BadItemException,
      InvalidProtocolBufferException, ZksnarkException {
    long start = large;
    long end = large + synBlockNum - 1;

    long latestBlockHeaderNumber = chainBaseManager.getDynamicPropertiesStore()
        .getLatestBlockHeaderNumber();

    if (end > latestBlockHeaderNumber) {
      throw new RuntimeException(
          "synBlockNum is too large, cmBlockNum plus synBlockNum must be <= latestBlockNumber");
    }

    for (long n = start; n <= end; n++) {
      BlockCapsule block = chainBaseManager.getBlockByNum(n);
      for (Transaction transaction1 : block.getInstance().getTransactionsList()) {

        Contract contract1 = transaction1.getRawData().getContract(0);
        if (contract1.getType() == ContractType.ShieldedTransferContract) {

          ShieldedTransferContract zkContract = contract1.getParameter()
              .unpack(ShieldedTransferContract.class);

          for (ReceiveDescription receiveDescription :
              zkContract.getReceiveDescriptionList()) {

            PedersenHashCapsule cmCapsule = new PedersenHashCapsule();
            cmCapsule.setContent(receiveDescription.getNoteCommitment());
            PedersenHash cm = cmCapsule.getInstance();
            for (IncrementalMerkleVoucherContainer wit : witnessList) {
              wit.append(cm);
            }
          }

        }
      }
    }
  }

  private void updateLowWitness(IncrementalMerkleVoucherContainer witness, long blockNum1,
      long blockNum2) throws ItemNotFoundException, BadItemException,
      InvalidProtocolBufferException, ZksnarkException {
    long start;
    long end;
    if (blockNum1 < blockNum2) {
      start = blockNum1 + 1;
      end = blockNum2;
    } else {
      return;
    }

    for (long n = start; n <= end; n++) {
      BlockCapsule block = chainBaseManager.getBlockByNum(n);
      for (Transaction transaction1 : block.getInstance().getTransactionsList()) {

        Contract contract1 = transaction1.getRawData().getContract(0);
        if (contract1.getType() == ContractType.ShieldedTransferContract) {

          ShieldedTransferContract zkContract = contract1.getParameter()
              .unpack(ShieldedTransferContract.class);

          for (ReceiveDescription receiveDescription :
              zkContract.getReceiveDescriptionList()) {

            PedersenHashCapsule cmCapsule = new PedersenHashCapsule();
            cmCapsule.setContent(receiveDescription.getNoteCommitment());
            PedersenHash cm = cmCapsule.getInstance();
            witness.append(cm);
          }

        }
      }
    }
  }

  private void validateInput(OutputPointInfo request) throws BadItemException {
    if (request.getBlockNum() < 0 || request.getBlockNum() > 1000) {
      throw new BadItemException("request.BlockNum must be specified with range in [0, 1000]");
    }

    if (request.getOutPointsCount() < 1 || request.getOutPointsCount() > 10) {
      throw new BadItemException("request.OutPointsCount must be speccified with range in [1, 10]");
    }

    for (OutputPoint outputPoint : request.getOutPointsList()) {

      if (outputPoint.getHash() == null) {
        throw new BadItemException("outPoint.getHash() == null");
      }
      if (outputPoint.getIndex() >= Constant.ZC_OUTPUT_DESC_MAX_SIZE
          || outputPoint.getIndex() < 0) {
        throw new BadItemException(
            "outPoint.getIndex() > " + Constant.ZC_OUTPUT_DESC_MAX_SIZE
                + " || outPoint.getIndex() < 0");
      }
    }
  }

  public IncrementalMerkleVoucherInfo getMerkleTreeVoucherInfo(OutputPointInfo request)
      throws ItemNotFoundException, BadItemException,
      InvalidProtocolBufferException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    validateInput(request);
    IncrementalMerkleVoucherInfo.Builder result = IncrementalMerkleVoucherInfo.newBuilder();

    long largeBlockNum = 0;
    for (OutputPoint outputPoint : request.getOutPointsList()) {
      Long blockNum1 = getBlockNumber(outputPoint);
      if (blockNum1 > largeBlockNum) {
        largeBlockNum = blockNum1;
      }
    }

    logger.debug("largeBlockNum:" + largeBlockNum);
    int opIndex = 0;

    List<IncrementalMerkleVoucherContainer> witnessList = Lists.newArrayList();
    for (OutputPoint outputPoint : request.getOutPointsList()) {
      Long blockNum1 = getBlockNumber(outputPoint);
      logger.debug("blockNum:" + blockNum1 + ", opIndex:" + opIndex++);
      if (blockNum1 + 100 < largeBlockNum) {
        throw new RuntimeException(
            "blockNum:" + blockNum1 + " + 100 < largeBlockNum:" + largeBlockNum);
      }
      IncrementalMerkleVoucherContainer witness = createWitness(outputPoint, blockNum1);
      updateLowWitness(witness, blockNum1, largeBlockNum);
      witnessList.add(witness);
    }

    int synBlockNum = request.getBlockNum();
    if (synBlockNum != 0) {
      // According to the blockNum in the request, obtain the block before [block2+1,
      // blockNum], and update the two witnesses.
      updateWitnesses(witnessList, largeBlockNum + 1, synBlockNum);
    }

    for (IncrementalMerkleVoucherContainer w : witnessList) {
      w.getVoucherCapsule().resetRt();
      result.addVouchers(w.getVoucherCapsule().getInstance());
      result.addPaths(ByteString.copyFrom(w.path().encode()));
    }

    return result.build();
  }


  public long getShieldedTransactionFee() {
    return chainBaseManager.getDynamicPropertiesStore().getShieldedTransactionFee();
  }

  private void checkCmValid(List<SpendNote> shieldedSpends, List<ReceiveNote> shieldedReceives)
      throws ContractValidateException {
    checkCmNumber(shieldedSpends, shieldedReceives);
    checkCmValue(shieldedSpends, shieldedReceives);
  }

  private void checkCmNumber(List<SpendNote> shieldedSpends, List<ReceiveNote> shieldedReceives)
      throws ContractValidateException {
    if (!shieldedSpends.isEmpty() && shieldedSpends.size() > 1) {
      throw new ContractValidateException("The number of spend note must <= 1");
    }

    if (!shieldedReceives.isEmpty() && shieldedReceives.size() > 2) {
      throw new ContractValidateException("The number of receive note must <= 2");
    }
  }

  private void checkCmValue(List<SpendNote> shieldedSpends, List<ReceiveNote> shieldedReceives)
      throws ContractValidateException {
    for (SpendNote spendNote : shieldedSpends) {
      if (spendNote.getNote().getValue() < 0) {
        throw new ContractValidateException("The value in SpendNote must >= 0");
      }
    }

    for (ReceiveNote receiveNote : shieldedReceives) {
      if (receiveNote.getNote().getValue() < 0) {
        throw new ContractValidateException("The value in ReceiveNote must >= 0");
      }
    }
  }

  public ReceiveNote createReceiveNoteRandom(long value) throws ZksnarkException, BadItemException {
    SpendingKey spendingKey = SpendingKey.random();
    PaymentAddress paymentAddress = spendingKey.defaultAddress();

    GrpcAPI.Note note = GrpcAPI.Note.newBuilder().setValue(value)
        .setPaymentAddress(KeyIo.encodePaymentAddress(paymentAddress))
        .setRcm(ByteString.copyFrom(Note.generateR()))
        .setMemo(ByteString.copyFrom(new byte[512])).build();

    return ReceiveNote.newBuilder().setNote(note).build();
  }

  public TransactionCapsule createShieldedTransaction(PrivateParameters request)
      throws ContractValidateException, RuntimeException, ZksnarkException, BadItemException {
    checkAllowShieldedTransactionApi();

    ZenTransactionBuilder builder = new ZenTransactionBuilder(this);

    // set timeout
    long timeout = request.getTimeout();
    if (timeout < 0) {
      throw new ContractValidateException("Timeout must >= 0");
    }
    builder.setTimeout(timeout);

    byte[] transparentFromAddress = request.getTransparentFromAddress().toByteArray();
    byte[] ask = request.getAsk().toByteArray();
    byte[] nsk = request.getNsk().toByteArray();
    byte[] ovk = request.getOvk().toByteArray();

    if (ArrayUtils.isEmpty(transparentFromAddress) && (ArrayUtils.isEmpty(ask) || ArrayUtils
        .isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
      throw new ContractValidateException("No input address");
    }

    long fromAmount = request.getFromAmount();
    if (!ArrayUtils.isEmpty(transparentFromAddress) && fromAmount <= 0) {
      throw new ContractValidateException("Input amount must > 0");
    }

    List<SpendNote> shieldedSpends = request.getShieldedSpendsList();
    if (!(ArrayUtils.isEmpty(ask) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))
        && shieldedSpends.isEmpty()) {
      throw new ContractValidateException("No input note");
    }

    List<ReceiveNote> shieldedReceives = request.getShieldedReceivesList();
    byte[] transparentToAddress = request.getTransparentToAddress().toByteArray();
    if (shieldedReceives.isEmpty() && ArrayUtils.isEmpty(transparentToAddress)) {
      throw new ContractValidateException("No output address");
    }

    long toAmount = request.getToAmount();
    if (!ArrayUtils.isEmpty(transparentToAddress) && toAmount <= 0) {
      throw new ContractValidateException("Output amount must > 0");
    }

    checkCmValid(shieldedSpends, shieldedReceives);

    try {
      // add
      if (!ArrayUtils.isEmpty(transparentFromAddress)) {
        builder.setTransparentInput(transparentFromAddress, fromAmount);
      }

      if (!ArrayUtils.isEmpty(transparentToAddress)) {
        builder.setTransparentOutput(transparentToAddress, toAmount);
      }

      // from shielded to public, without shielded receive, will create a random shielded address
      if (!shieldedSpends.isEmpty()
          && !ArrayUtils.isEmpty(transparentToAddress)
          && shieldedReceives.isEmpty()) {
        shieldedReceives = new ArrayList<>();
        ReceiveNote receiveNote = createReceiveNoteRandom(0);
        shieldedReceives.add(receiveNote);
      }

      // input
      if (!(ArrayUtils.isEmpty(ask) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
        ExpandedSpendingKey expsk = new ExpandedSpendingKey(ask, nsk, ovk);
        for (SpendNote spendNote : shieldedSpends) {
          GrpcAPI.Note note = spendNote.getNote();
          PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(note.getPaymentAddress());
          if (paymentAddress == null) {
            throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
          }
          Note baseNote = new Note(paymentAddress.getD(),
              paymentAddress.getPkD(), note.getValue(), note.getRcm().toByteArray());

          IncrementalMerkleVoucherContainer voucherContainer =
              new IncrementalMerkleVoucherCapsule(
                  spendNote.getVoucher()).toMerkleVoucherContainer();
          builder.addSpend(expsk,
              baseNote,
              spendNote.getAlpha().toByteArray(),
              spendNote.getVoucher().getRt().toByteArray(),
              voucherContainer);
        }
      }

      // output
      shieldedOutput(shieldedReceives, builder, ovk);

      return builder.build();
    } catch (ArithmeticException e) {
      throw new ZksnarkException("shielded amount overflow", e);
    } catch (ZksnarkException e) {
      logger.error("createShieldedTransaction except, error is {}", e.toString());
      throw e;
    }
  }

  public TransactionCapsule createShieldedTransactionWithoutSpendAuthSig(
      PrivateParametersWithoutAsk request)
      throws ContractValidateException, ZksnarkException, BadItemException {
    checkAllowShieldedTransactionApi();

    ZenTransactionBuilder builder = new ZenTransactionBuilder(this);

    // set timeout
    long timeout = request.getTimeout();
    if (timeout < 0) {
      throw new ContractValidateException("Timeout must >= 0");
    }
    builder.setTimeout(timeout);

    byte[] transparentFromAddress = request.getTransparentFromAddress().toByteArray();
    byte[] ak = request.getAk().toByteArray();
    byte[] nsk = request.getNsk().toByteArray();
    byte[] ovk = request.getOvk().toByteArray();

    if (ArrayUtils.isEmpty(transparentFromAddress) && (ArrayUtils.isEmpty(ak) || ArrayUtils
        .isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
      throw new ContractValidateException("No input address");
    }

    long fromAmount = request.getFromAmount();
    if (!ArrayUtils.isEmpty(transparentFromAddress) && fromAmount <= 0) {
      throw new ContractValidateException("Input amount must > 0");
    }

    List<SpendNote> shieldedSpends = request.getShieldedSpendsList();
    if (!(ArrayUtils.isEmpty(ak) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))
        && shieldedSpends.isEmpty()) {
      throw new ContractValidateException("No input note");
    }

    List<ReceiveNote> shieldedReceives = request.getShieldedReceivesList();
    byte[] transparentToAddress = request.getTransparentToAddress().toByteArray();
    if (shieldedReceives.isEmpty() && ArrayUtils.isEmpty(transparentToAddress)) {
      throw new ContractValidateException("No output address");
    }

    long toAmount = request.getToAmount();
    if (!ArrayUtils.isEmpty(transparentToAddress) && toAmount <= 0) {
      throw new ContractValidateException("Output amount must > 0");
    }

    checkCmValid(shieldedSpends, shieldedReceives);

    try {
      // add
      if (!ArrayUtils.isEmpty(transparentFromAddress)) {
        builder.setTransparentInput(transparentFromAddress, fromAmount);
      }

      if (!ArrayUtils.isEmpty(transparentToAddress)) {
        builder.setTransparentOutput(transparentToAddress, toAmount);
      }

      // from shielded to public, without shielded receive, will create a random shielded address
      if (!shieldedSpends.isEmpty()
          && !ArrayUtils.isEmpty(transparentToAddress)
          && shieldedReceives.isEmpty()) {
        shieldedReceives = new ArrayList<>();
        ReceiveNote receiveNote = createReceiveNoteRandom(0);
        shieldedReceives.add(receiveNote);
      }

      // input
      if (!(ArrayUtils.isEmpty(ak) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
        for (SpendNote spendNote : shieldedSpends) {
          GrpcAPI.Note note = spendNote.getNote();
          PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(
              note.getPaymentAddress());
          if (paymentAddress == null) {
            throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
          }
          Note baseNote = new Note(paymentAddress.getD(),
              paymentAddress.getPkD(), note.getValue(), note.getRcm().toByteArray());

          IncrementalMerkleVoucherContainer voucherContainer =
              new IncrementalMerkleVoucherCapsule(
                  spendNote.getVoucher()).toMerkleVoucherContainer();
          builder.addSpend(ak,
              nsk,
              ovk,
              baseNote,
              spendNote.getAlpha().toByteArray(),
              spendNote.getVoucher().getRt().toByteArray(),
              voucherContainer);
        }
      }

      // output
      shieldedOutput(shieldedReceives, builder, ovk);

      return builder.buildWithoutAsk();
    } catch (ArithmeticException e) {
      throw new ZksnarkException("shielded amount overflow", e);
    } catch (ZksnarkException e) {
      logger.error("createShieldedTransaction exception, error is {}", e.toString());
      throw e;
    }
  }

  private void shieldedOutput(List<ReceiveNote> shieldedReceives,
      ZenTransactionBuilder builder,
      byte[] ovk) throws ZksnarkException {
    for (ReceiveNote receiveNote : shieldedReceives) {
      PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(
          receiveNote.getNote().getPaymentAddress());
      if (paymentAddress == null) {
        throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
      }
      builder.addOutput(ovk, paymentAddress.getD(), paymentAddress.getPkD(),
          receiveNote.getNote().getValue(), receiveNote.getNote().getRcm().toByteArray(),
          receiveNote.getNote().getMemo().toByteArray());
    }
  }

  public ShieldedAddressInfo getNewShieldedAddress() throws BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    ShieldedAddressInfo.Builder addressInfo = ShieldedAddressInfo.newBuilder();

    BytesMessage sk = getSpendingKey();
    DiversifierMessage d = getDiversifier();
    ExpandedSpendingKeyMessage expandedSpendingKeyMessage = getExpandedSpendingKey(sk.getValue());

    BytesMessage ak = getAkFromAsk(expandedSpendingKeyMessage.getAsk());
    BytesMessage nk = getNkFromNsk(expandedSpendingKeyMessage.getNsk());
    IncomingViewingKeyMessage ivk = getIncomingViewingKey(ak.getValue().toByteArray(),
        nk.getValue().toByteArray());

    PaymentAddressMessage addressMessage =
        getPaymentAddress(new IncomingViewingKey(ivk.getIvk().toByteArray()),
            new DiversifierT(d.getD().toByteArray()));

    addressInfo.setSk(sk.getValue());
    addressInfo.setAsk(expandedSpendingKeyMessage.getAsk());
    addressInfo.setNsk(expandedSpendingKeyMessage.getNsk());
    addressInfo.setOvk(expandedSpendingKeyMessage.getOvk());
    addressInfo.setAk(ak.getValue());
    addressInfo.setNk(nk.getValue());
    addressInfo.setIvk(ivk.getIvk());
    addressInfo.setD(d.getD());
    addressInfo.setPkD(addressMessage.getPkD());
    addressInfo.setPaymentAddress(addressMessage.getPaymentAddress());

    return addressInfo.build();

  }

  public BytesMessage getSpendingKey() throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] sk = SpendingKey.random().getValue();
    return BytesMessage.newBuilder().setValue(ByteString.copyFrom(sk)).build();
  }

  public ExpandedSpendingKeyMessage getExpandedSpendingKey(ByteString spendingKey)
      throws BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    if (Objects.isNull(spendingKey)) {
      throw new BadItemException("spendingKey is null");
    }

    if (ByteArray.toHexString(spendingKey.toByteArray()).length() != 64) {
      throw new BadItemException("the length of spendingKey's hexString should be 64");
    }

    ExpandedSpendingKey expandedSpendingKey = null;
    SpendingKey sk = new SpendingKey(spendingKey.toByteArray());
    expandedSpendingKey = sk.expandedSpendingKey();

    ExpandedSpendingKeyMessage.Builder responseBuild = ExpandedSpendingKeyMessage
        .newBuilder();
    responseBuild.setAsk(ByteString.copyFrom(expandedSpendingKey.getAsk()))
        .setNsk(ByteString.copyFrom(expandedSpendingKey.getNsk()))
        .setOvk(ByteString.copyFrom(expandedSpendingKey.getOvk()));

    return responseBuild.build();

  }

  public BytesMessage getAkFromAsk(ByteString ask) throws
      BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    if (Objects.isNull(ask)) {
      throw new BadItemException("ask is null");
    }

    if (ByteArray.toHexString(ask.toByteArray()).length() != 64) {
      throw new BadItemException("the length of ask's hexString should be 64");
    }

    byte[] ak = ExpandedSpendingKey.getAkFromAsk(ask.toByteArray());
    return BytesMessage.newBuilder().setValue(ByteString.copyFrom(ak)).build();
  }

  public BytesMessage getNkFromNsk(ByteString nsk) throws
      BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    if (Objects.isNull(nsk)) {
      throw new BadItemException("nsk is null");
    }

    if (ByteArray.toHexString(nsk.toByteArray()).length() != 64) {
      throw new BadItemException("the length of nsk's hexString should be 64");
    }

    byte[] nk = ExpandedSpendingKey.getNkFromNsk(nsk.toByteArray());
    return BytesMessage.newBuilder().setValue(ByteString.copyFrom(nk)).build();
  }

  public IncomingViewingKeyMessage getIncomingViewingKey(byte[] ak, byte[] nk)
      throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] ivk = new byte[32]; // the incoming viewing key
    JLibrustzcash.librustzcashCrhIvk(new CrhIvkParams(ak, nk, ivk));

    return IncomingViewingKeyMessage.newBuilder()
        .setIvk(ByteString.copyFrom(ivk))
        .build();
  }

  public DiversifierMessage getDiversifier() throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] d;
    while (true) {
      d = org.tron.keystore.Wallet.generateRandomBytes(Constant.ZC_DIVERSIFIER_SIZE);
      if (JLibrustzcash.librustzcashCheckDiversifier(d)) {
        break;
      }
    }

    return DiversifierMessage.newBuilder()
        .setD(ByteString.copyFrom(d))
        .build();
  }

  public BytesMessage getRcm() throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] rcm = Note.generateR();
    return BytesMessage.newBuilder().setValue(ByteString.copyFrom(rcm)).build();
  }

  public PaymentAddressMessage getPaymentAddress(IncomingViewingKey ivk,
      DiversifierT d) throws BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    if (!JLibrustzcash.librustzcashCheckDiversifier(d.getData())) {
      throw new BadItemException("d is not valid");
    }

    PaymentAddressMessage spa = null;
    Optional<PaymentAddress> op = ivk.address(d);
    if (op.isPresent()) {
      DiversifierMessage ds = DiversifierMessage.newBuilder()
          .setD(ByteString.copyFrom(d.getData()))
          .build();
      PaymentAddress paymentAddress = op.get();
      spa = PaymentAddressMessage.newBuilder()
          .setD(ds)
          .setPkD(ByteString.copyFrom(paymentAddress.getPkD()))
          .setPaymentAddress(KeyIo.encodePaymentAddress(paymentAddress))
          .build();
    }
    return spa;
  }

  public SpendResult isSpend(NoteParameters noteParameters) throws
      ZksnarkException, InvalidProtocolBufferException, BadItemException, ItemNotFoundException {
    checkAllowShieldedTransactionApi();

    GrpcAPI.Note note = noteParameters.getNote();
    byte[] ak = noteParameters.getAk().toByteArray();
    byte[] nk = noteParameters.getNk().toByteArray();
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(note.getPaymentAddress());
    if (paymentAddress == null) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }

    //only one OutPoint
    OutputPoint outputPoint = OutputPoint.newBuilder()
        .setHash(noteParameters.getTxid())
        .setIndex(noteParameters.getIndex())
        .build();
    OutputPointInfo outputPointInfo = OutputPointInfo.newBuilder()
        .addOutPoints(outputPoint)
        .setBlockNum(1) //constants
        .build();
    //most one voucher
    IncrementalMerkleVoucherInfo incrementalMerkleVoucherInfo =
        getMerkleTreeVoucherInfo(outputPointInfo);

    SpendResult result;
    if (incrementalMerkleVoucherInfo.getVouchersCount() == 0) {
      result = SpendResult.newBuilder()
          .setResult(false)
          .setMessage("The input note does not exist")
          .build();
      return result;
    }

    IncrementalMerkleVoucherContainer voucherContainer = new IncrementalMerkleVoucherCapsule(
        incrementalMerkleVoucherInfo.getVouchers(0)).toMerkleVoucherContainer();

    Note baseNote = new Note(paymentAddress.getD(), paymentAddress.getPkD(), note.getValue(),
        note.getRcm().toByteArray());
    byte[] nf = baseNote.nullifier(ak, nk, voucherContainer.position());

    if (nf == null) {
      throw new ZksnarkException("compute nullifier error");
    }
    if (chainBaseManager.getNullifierStore().has(nf)) {
      result = SpendResult.newBuilder()
          .setResult(true)
          .setMessage("Input note has been spent")
          .build();
    } else {
      result = SpendResult.newBuilder()
          .setResult(false)
          .setMessage("The input note is not spent or does not exist")
          .build();
    }

    return result;
  }

  public BytesMessage createSpendAuthSig(SpendAuthSigParameters spendAuthSigParameters)
      throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] result = new byte[64];
    SpendSigParams spendSigParams = new SpendSigParams(
        spendAuthSigParameters.getAsk().toByteArray(),
        spendAuthSigParameters.getAlpha().toByteArray(),
        spendAuthSigParameters.getTxHash().toByteArray(),
        result);
    if (!JLibrustzcash.librustzcashSaplingSpendSig(spendSigParams)) {
      throw new ZksnarkException("Spend signature generation failed");
    }

    return BytesMessage.newBuilder().setValue(ByteString.copyFrom(result)).build();
  }

  public BytesMessage createShieldNullifier(NfParameters nfParameters) throws ZksnarkException {
    checkAllowShieldedTransactionApi();

    byte[] ak = nfParameters.getAk().toByteArray();
    byte[] nk = nfParameters.getNk().toByteArray();

    byte[] result = new byte[32]; // 256
    GrpcAPI.Note note = nfParameters.getNote();
    IncrementalMerkleVoucherCapsule incrementalMerkleVoucherCapsule
        = new IncrementalMerkleVoucherCapsule(nfParameters.getVoucher());
    IncrementalMerkleVoucherContainer incrementalMerkleVoucherContainer
        = new IncrementalMerkleVoucherContainer(incrementalMerkleVoucherCapsule);
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(
        note.getPaymentAddress());
    if (paymentAddress == null) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }
    ComputeNfParams computeNfParams = new ComputeNfParams(
        paymentAddress.getD().getData(),
        paymentAddress.getPkD(),
        note.getValue(),
        note.getRcm().toByteArray(),
        ak,
        nk,
        incrementalMerkleVoucherContainer.position(),
        result);
    if (!JLibrustzcash.librustzcashComputeNf(computeNfParams)) {
      throw new ZksnarkException("compute nullifier error");
    }

    return BytesMessage.newBuilder()
        .setValue(ByteString.copyFrom(result))
        .build();
  }

  public BytesMessage getShieldTransactionHash(Transaction transaction)
      throws ContractValidateException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    List<Contract> contract = transaction.getRawData().getContractList();
    if (contract == null || contract.isEmpty()) {
      throw new ContractValidateException("Contract is null");
    }
    if (contract.size() > 1) {
      throw new ContractValidateException(
          String.format(ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, contract.size()));
    }
    ContractType contractType = contract.get(0).getType();
    if (contractType != ContractType.ShieldedTransferContract) {
      throw new ContractValidateException("Not a shielded transaction");
    }

    TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);
    byte[] transactionHash = TransactionCapsule
        .getShieldTransactionHashIgnoreTypeException(transactionCapsule.getInstance());
    if (transactionHash != null) {
      return BytesMessage.newBuilder().setValue(ByteString.copyFrom(transactionHash)).build();
    } else {
      return BytesMessage.newBuilder().build();
    }
  }

  public TransactionInfoList getTransactionInfoByBlockNum(long blockNum) {
    return dbManager.getTransactionInfoByBlockNum(blockNum);
  }

  public NodeList listNodes() {
    NodeList.Builder nodeListBuilder = NodeList.newBuilder();
    if (!Args.getInstance().p2pDisable) {
      TronNetService.getP2pService().getConnectableNodes().forEach(node -> {
        nodeListBuilder.addNodes(Node.newBuilder().setAddress(
            Address.newBuilder()
                .setHost(ByteString
                    .copyFrom(ByteArray.fromString(
                        node.getPreferInetSocketAddress().getAddress().getHostAddress())))
                .setPort(node.getPort())));
      });
    }
    return nodeListBuilder.build();
  }

  public MarketOrder getMarketOrderById(ByteString orderId) {

    if (orderId == null || orderId.isEmpty()) {
      return null;
    }

    MarketOrderStore marketOrderStore = dbManager.getChainBaseManager().getMarketOrderStore();

    try {
      return marketOrderStore.get(orderId.toByteArray()).getInstance();
    } catch (ItemNotFoundException e) {
      logger.warn("orderId = {} not found", orderId);
      throw new IllegalStateException("order not found in store");
    }

  }

  public MarketOrderList getMarketOrderByAccount(ByteString accountAddress) {

    if (accountAddress == null || accountAddress.isEmpty()) {
      return null;
    }

    MarketAccountOrderCapsule marketAccountOrderCapsule;
    try {
      marketAccountOrderCapsule = dbManager.getChainBaseManager()
          .getMarketAccountStore().get(accountAddress.toByteArray());
    } catch (ItemNotFoundException e) {
      return null;
    }

    MarketOrderStore marketOrderStore = dbManager.getChainBaseManager().getMarketOrderStore();

    MarketOrderList.Builder marketOrderListBuilder = MarketOrderList.newBuilder();
    List<ByteString> orderIdList = marketAccountOrderCapsule.getOrdersList();

    orderIdList.forEach(
        orderId -> {
          try {
            MarketOrderCapsule orderCapsule = marketOrderStore.get(orderId.toByteArray());
            // set prev and next, hide these messages in the print
            orderCapsule.setPrev(new byte[0]);
            orderCapsule.setNext(new byte[0]);

            marketOrderListBuilder
                .addOrders(orderCapsule.getInstance());
          } catch (ItemNotFoundException e) {
            logger.warn("orderId = {} not found", orderId);
            throw new IllegalStateException("order not found in store");
          }
        }
    );

    return marketOrderListBuilder.build();
  }

  public MarketPriceList getMarketPriceByPair(byte[] sellTokenId, byte[] buyTokenId)
      throws BadItemException {
    MarketUtils.checkPairValid(sellTokenId, buyTokenId);

    MarketPairToPriceStore marketPairToPriceStore = dbManager.getChainBaseManager()
        .getMarketPairToPriceStore();
    MarketPairPriceToOrderStore marketPairPriceToOrderStore = dbManager.getChainBaseManager()
        .getMarketPairPriceToOrderStore();

    MarketPriceList.Builder marketPriceListBuilder = MarketPriceList.newBuilder()
        .setSellTokenId(ByteString.copyFrom(sellTokenId))
        .setBuyTokenId(ByteString.copyFrom(buyTokenId));

    long count = marketPairToPriceStore.getPriceNum(sellTokenId, buyTokenId);
    if (count == 0) {
      return marketPriceListBuilder.build();
    }

    long limit = count < MARKET_COUNT_LIMIT_MAX ? count : MARKET_COUNT_LIMIT_MAX;

    List<byte[]> priceKeysList = marketPairPriceToOrderStore
        .getPriceKeysList(sellTokenId, buyTokenId, limit);

    priceKeysList.forEach(
        priceKey -> {
          MarketPrice marketPrice = MarketUtils.decodeKeyToMarketPrice(priceKey);
          marketPriceListBuilder.addPrices(marketPrice);
        }
    );

    return marketPriceListBuilder.build();
  }

  public MarketOrderPairList getMarketPairList() {
    MarketOrderPairList.Builder builder = MarketOrderPairList.newBuilder();
    MarketPairToPriceStore marketPairToPriceStore = dbManager.getChainBaseManager()
        .getMarketPairToPriceStore();

    Iterator<Entry<byte[], BytesCapsule>> iterator = marketPairToPriceStore
        .iterator();
    long count = 0;
    while (iterator.hasNext()) {
      Entry<byte[], BytesCapsule> next = iterator.next();

      byte[] pairKey = next.getKey();
      builder.addOrderPair(MarketUtils.decodeKeyToMarketPairHuman(pairKey));
      count++;
      if (count > MARKET_COUNT_LIMIT_MAX) {
        break;
      }
    }

    return builder.build();
  }

  public MarketOrderList getMarketOrderListByPair(byte[] sellTokenId, byte[] buyTokenId)
      throws ItemNotFoundException, BadItemException {
    MarketUtils.checkPairValid(sellTokenId, buyTokenId);

    MarketOrderList.Builder builder = MarketOrderList.newBuilder();

    MarketPairToPriceStore marketPairToPriceStore = dbManager.getChainBaseManager()
        .getMarketPairToPriceStore();
    MarketPairPriceToOrderStore marketPairPriceToOrderStore = dbManager.getChainBaseManager()
        .getMarketPairPriceToOrderStore();
    MarketPairPriceToOrderStore pairPriceToOrderStore = dbManager.getChainBaseManager()
        .getMarketPairPriceToOrderStore();
    MarketOrderStore orderStore = dbManager.getChainBaseManager().getMarketOrderStore();

    long countForPrice = marketPairToPriceStore.getPriceNum(sellTokenId, buyTokenId);
    if (countForPrice == 0) {
      return builder.build();
    }
    long limitForPrice =
        countForPrice < MARKET_COUNT_LIMIT_MAX ? countForPrice : MARKET_COUNT_LIMIT_MAX;

    List<byte[]> priceKeysList = marketPairPriceToOrderStore
        .getPriceKeysList(sellTokenId, buyTokenId, limitForPrice);

    long countForOrder = 0;
    for (byte[] pairPriceKey : priceKeysList) {
      MarketOrderIdListCapsule orderIdListCapsule = pairPriceToOrderStore
          .getUnchecked(pairPriceKey);
      if (MARKET_COUNT_LIMIT_MAX - countForOrder <= 0) {
        break;
      }
      if (orderIdListCapsule != null) {
        List<MarketOrderCapsule> orderList = orderIdListCapsule
            .getAllOrder(orderStore, MARKET_COUNT_LIMIT_MAX - countForOrder);

        orderList.forEach(orderCapsule -> {
          // set prev and next, hide these messages in the print
          orderCapsule.setPrev(new byte[0]);
          orderCapsule.setNext(new byte[0]);

          builder.addOrders(orderCapsule.getInstance());
        });
        countForOrder += orderList.size();
      }
    }

    return builder.build();
  }


  public Transaction triggerContract(TriggerSmartContract
      triggerSmartContract,
      TransactionCapsule trxCap, Builder builder,
      Return.Builder retBuilder)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {

    byte[] contractAddress = triggerSmartContract.getContractAddress()
        .toByteArray();
    ContractCapsule contractCapsule = chainBaseManager.getContractStore().get(contractAddress);
    if (contractCapsule == null) {
      throw new ContractValidateException(
          "No contract or not a valid smart contract");
    }
    AbiCapsule abiCapsule = chainBaseManager.getAbiStore().get(contractAddress);
    SmartContract.ABI abi;
    if (abiCapsule == null || abiCapsule.getData() == null) {
      abi = SmartContract.ABI.getDefaultInstance();
    } else {
      abi = abiCapsule.getInstance();
    }

    byte[] selector = WalletUtil.getSelector(
        triggerSmartContract.getData().toByteArray());

    if (isConstant(abi, selector)) {
      return callConstantContract(trxCap, builder, retBuilder, false);
    } else {
      return trxCap.getInstance();
    }
  }

  public Transaction estimateEnergy(TriggerSmartContract triggerSmartContract,
      TransactionCapsule txCap, TransactionExtention.Builder txExtBuilder,
      Return.Builder txRetBuilder, GrpcAPI.EstimateEnergyMessage.Builder estimateBuilder)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {

    if (!Args.getInstance().estimateEnergy) {
      throw new ContractValidateException("this node does not support estimate energy");
    }

    if (!Args.getInstance().supportConstant) {
      throw new ContractValidateException("this node does not support constant, "
          + "so estimate energy cannot work");
    }
    int retry = Args.getInstance().estimateEnergyMaxRetry;

    DynamicPropertiesStore dps = chainBaseManager.getDynamicPropertiesStore();
    long high = dps.getMaxFeeLimit();

    Transaction transaction;

    while (true) {
      try {
        transaction = cleanContextAndTriggerConstantContract(
            triggerSmartContract, txCap, txExtBuilder, txRetBuilder, high);
        break;
      } catch (Program.OutOfTimeException e) {
        retry--;
        if (retry < 0) {
          throw e;
        }
      }
    }

    // If failed, return directly.
    if (transaction.getRet(0).getRet().equals(code.FAILED)) {
      txRetBuilder.setCode(response_code.CONTRACT_EXE_ERROR);
      estimateBuilder.setResult(txRetBuilder);
      return transaction;
    }

    long low = dps.getEnergyFee() * txExtBuilder.getEnergyUsed();

    long twoTimes = low * 2;
    if (twoTimes < high) {
      while (true) {
        try {
          transaction = cleanContextAndTriggerConstantContract(
              triggerSmartContract, txCap, txExtBuilder, txRetBuilder, twoTimes);

          if (transaction.getRet(0).getRet().equals(code.FAILED)) {
            low = twoTimes;
          } else {
            high = twoTimes;
          }

          break;
        } catch (Program.OutOfTimeException e) {
          retry--;
          if (retry < 0) {
            throw e;
          }
        }
      }
    }

    while (low + TRX_PRECISION < high) {
      long mid = (low + high) / 2;

      while (true) {
        try {
          transaction = cleanContextAndTriggerConstantContract(
              triggerSmartContract, txCap, txExtBuilder, txRetBuilder, mid);
          break;
        } catch (Program.OutOfTimeException e) {
          retry--;
          if (retry < 0) {
            throw e;
          }
        }
      }

      if (transaction.getRet(0).getRet().equals(code.FAILED)) {
        low = mid;
      } else {
        high = mid;
      }
    }

    // Retry the binary search result
    transaction = cleanContextAndTriggerConstantContract(
        triggerSmartContract, txCap, txExtBuilder, txRetBuilder, high);
    // Setting estimating result
    estimateBuilder.setResult(txRetBuilder);
    if (transaction.getRet(0).getRet().equals(code.SUCESS)) {
      txRetBuilder.setResult(true);
      txRetBuilder.setCode(response_code.SUCCESS);
      estimateBuilder.setEnergyRequired((long) ceil((double) high / dps.getEnergyFee(),
          dps.disableJavaLangMath()));
    }

    return transaction;
  }

  private Transaction cleanContextAndTriggerConstantContract(
      TriggerSmartContract triggerSmartContract, TransactionCapsule txCap,
      Builder txExtBuilder, Return.Builder txRetBuilder, long feeLimit)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {
    Transaction transaction;
    txCap.setFeeLimit(feeLimit);
    txCap.resetResult();
    txExtBuilder.clear();
    txRetBuilder.clear();
    transaction = triggerConstantContract(
        triggerSmartContract, txCap, txExtBuilder, txRetBuilder, true);
    return transaction;
  }

  public Transaction triggerConstantContract(TriggerSmartContract triggerSmartContract,
      TransactionCapsule trxCap, Builder builder, Return.Builder retBuilder)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {
    return triggerConstantContract(triggerSmartContract, trxCap, builder, retBuilder, false);
  }

  public Transaction triggerConstantContract(TriggerSmartContract triggerSmartContract,
      TransactionCapsule trxCap, Builder builder, Return.Builder retBuilder, boolean isEstimating)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {

    if (triggerSmartContract.getContractAddress().isEmpty()) { // deploy contract
      CreateSmartContract.Builder deployBuilder = CreateSmartContract.newBuilder();
      deployBuilder.setOwnerAddress(triggerSmartContract.getOwnerAddress());
      deployBuilder.setNewContract(SmartContract.newBuilder()
          .setOriginAddress(triggerSmartContract.getOwnerAddress())
          .setBytecode(triggerSmartContract.getData())
          .setCallValue(triggerSmartContract.getCallValue())
          .setConsumeUserResourcePercent(100)
          .setOriginEnergyLimit(1)
          .build()
      );
      deployBuilder.setCallTokenValue(triggerSmartContract.getCallTokenValue());
      deployBuilder.setTokenId(triggerSmartContract.getTokenId());
      long feeLimit = trxCap.getFeeLimit();
      trxCap = createTransactionCapsule(deployBuilder.build(), ContractType.CreateSmartContract);
      trxCap.setFeeLimit(feeLimit);
    } else { // call contract
      ContractStore contractStore = chainBaseManager.getContractStore();
      byte[] contractAddress = triggerSmartContract.getContractAddress().toByteArray();
      if (contractStore.get(contractAddress) == null) {
        throw new ContractValidateException("Smart contract is not exist.");
      }
    }
    return callConstantContract(trxCap, builder, retBuilder, isEstimating);
  }

  public Transaction callConstantContract(TransactionCapsule trxCap,
      Builder builder, Return.Builder retBuilder, boolean isEstimating)
      throws ContractValidateException, ContractExeException, HeaderNotFound, VMIllegalException {

    if (!Args.getInstance().isSupportConstant()) {
      throw new ContractValidateException("this node does not support constant");
    }

    Block headBlock;
    List<BlockCapsule> blockCapsuleList = chainBaseManager.getBlockStore()
        .getBlockByLatestNum(1);
    if (CollectionUtils.isEmpty(blockCapsuleList)) {
      throw new HeaderNotFound("latest block not found");
    } else {
      headBlock = blockCapsuleList.get(0).getInstance();
    }

    BlockCapsule headBlockCapsule = new BlockCapsule(headBlock);
    TransactionContext context = new TransactionContext(headBlockCapsule, trxCap,
        StoreFactory.getInstance(), true, false);
    VMActuator vmActuator = new VMActuator(true);

    try {
      vmActuator.validate(context);
      vmActuator.execute(context);
    } finally {
      // constant call runs on a pooled RPC worker; drop its thread-local VM config view so it
      // can never leak into a later (block/broadcast) execution on the same thread.
      VMConfig.clearLocalSnapshot();
    }

    ProgramResult result = context.getProgramResult();
    if (!isEstimating && result.getException() != null
        || result.getException() instanceof Program.OutOfTimeException) {
      RuntimeException e = result.getException();
      logger.warn("Constant call failed for reason: {}", e.getMessage());
      throw e;
    }

    TransactionResultCapsule ret = new TransactionResultCapsule();
    builder.setEnergyUsed(result.getEnergyUsed());
    builder.setEnergyPenalty(result.getEnergyPenaltyTotal());
    builder.addConstantResult(ByteString.copyFrom(result.getHReturn()));
    result.getLogInfoList().forEach(logInfo ->
        builder.addLogs(LogInfo.buildLog(logInfo)));
    result.getInternalTransactions().forEach(it ->
        builder.addInternalTransactions(buildInternalTransaction(it)));
    ret.setStatus(0, code.SUCESS);
    if (StringUtils.isNoneEmpty(result.getRuntimeError())) {
      ret.setStatus(0, code.FAILED);
      retBuilder
          .setMessage(ByteString.copyFromUtf8(result.getRuntimeError()))
          .build();
    }
    if (result.isRevert()) {
      ret.setStatus(0, code.FAILED);
      ret.setResultCode(contractResult.REVERT);
      retBuilder.setMessage(ByteString.copyFromUtf8("REVERT opcode executed"))
          .build();
    }
    trxCap.setResult(ret);
    return trxCap.getInstance();
  }

  public SmartContract getContract(GrpcAPI.BytesMessage bytesMessage) {
    byte[] address = bytesMessage.getValue().toByteArray();
    AccountCapsule accountCapsule = chainBaseManager.getAccountStore().get(address);
    if (accountCapsule == null) {
      logger.warn(
          "Get contract failed, the account {} does not exist or the account "
              + "does not have a code hash!", WalletUtil.getAddressString(address));
      return null;
    }

    ContractCapsule contractCapsule = chainBaseManager.getContractStore().get(address);
    if (Objects.nonNull(contractCapsule)) {
      AbiCapsule abiCapsule = chainBaseManager.getAbiStore().get(address);
      if (abiCapsule != null && abiCapsule.getInstance() != null) {
        contractCapsule = new ContractCapsule(
            contractCapsule.getInstance().toBuilder().setAbi(abiCapsule.getInstance()).build());
      }
      return contractCapsule.getInstance();
    }
    return null;
  }

  /**
   * Add a wrapper for smart contract. Current additional information including runtime code for a
   * smart contract.
   *
   * @param bytesMessage the contract address message
   * @return contract info
   */
  public SmartContractDataWrapper getContractInfo(GrpcAPI.BytesMessage bytesMessage) {
    byte[] address = bytesMessage.getValue().toByteArray();
    AccountCapsule accountCapsule = chainBaseManager.getAccountStore().get(address);
    if (accountCapsule == null) {
      logger.warn(
          "Get contract failed, the account {} does not exist or the account does not have a code "
              + "hash!", WalletUtil.getAddressString(address));
      return null;
    }

    ContractCapsule contractCapsule = chainBaseManager.getContractStore().get(address);
    if (Objects.nonNull(contractCapsule)) {
      AbiCapsule abiCapsule = chainBaseManager.getAbiStore().get(address);
      if (abiCapsule != null && abiCapsule.getInstance() != null) {
        contractCapsule = new ContractCapsule(
            contractCapsule.getInstance().toBuilder().setAbi(abiCapsule.getInstance()).build());
      }
      CodeCapsule codeCapsule = chainBaseManager.getCodeStore().get(address);
      if (Objects.nonNull(codeCapsule) && Objects.nonNull(codeCapsule.getData())) {
        contractCapsule.setRuntimecode(codeCapsule.getData());
      } else {
        contractCapsule.setRuntimecode(new byte[0]);
      }
      SmartContractDataWrapper wrapper = contractCapsule.generateWrapper();

      ContractStateCapsule contractStateCapsule
          = chainBaseManager.getContractStateStore().get(address);
      if (Objects.nonNull(contractStateCapsule)) {
        contractStateCapsule.catchUpToCycle(chainBaseManager.getDynamicPropertiesStore());
      } else {
        contractStateCapsule = new ContractStateCapsule(
            chainBaseManager.getDynamicPropertiesStore().getCurrentCycleNumber());
      }
      return wrapper.toBuilder().setContractState(contractStateCapsule.getInstance()).build();
    }
    return null;
  }

  /*
  input
  offset:100,limit:10
  return
  id: 101~110
   */
  public ProposalList getPaginatedProposalList(long offset, long limit) {

    if (limit < 0 || offset < 0) {
      return null;
    }

    long latestProposalNum = chainBaseManager.getDynamicPropertiesStore()
        .getLatestProposalNum();
    if (latestProposalNum <= offset) {
      return null;
    }
    limit =
        limit > PROPOSAL_COUNT_LIMIT_MAX ? PROPOSAL_COUNT_LIMIT_MAX : limit;
    long end = offset + limit;
    end = end > latestProposalNum ? latestProposalNum : end;
    ProposalList.Builder builder = ProposalList.newBuilder();

    ImmutableList<Long> rangeList = ContiguousSet
        .create(Range.openClosed(offset, end), DiscreteDomain.longs())
        .asList();
    rangeList.stream().map(ProposalCapsule::calculateDbKey).map(key -> {
      try {
        return chainBaseManager.getProposalStore().get(key);
      } catch (Exception ex) {
        return null;
      }
    }).filter(Objects::nonNull)
        .forEach(proposalCapsule -> builder
            .addProposals(proposalCapsule.getInstance()));
    return builder.build();
  }

  public ExchangeList getPaginatedExchangeList(long offset, long limit) {
    if (limit < 0 || offset < 0) {
      return null;
    }

    long latestExchangeNum = chainBaseManager.getDynamicPropertiesStore()
        .getLatestExchangeNum();
    if (latestExchangeNum <= offset) {
      return null;
    }
    limit =
        limit > EXCHANGE_COUNT_LIMIT_MAX ? EXCHANGE_COUNT_LIMIT_MAX : limit;
    long end = offset + limit;
    end = end > latestExchangeNum ? latestExchangeNum : end;

    ExchangeList.Builder builder = ExchangeList.newBuilder();
    ImmutableList<Long> rangeList = ContiguousSet
        .create(Range.openClosed(offset, end), DiscreteDomain.longs())
        .asList();
    rangeList.stream().map(ExchangeCapsule::calculateDbKey).map(key -> {
      try {
        return getExchangeStoreFinal(chainBaseManager.getDynamicPropertiesStore(),
            chainBaseManager.getExchangeStore(),
            chainBaseManager.getExchangeV2Store()).get(key);
      } catch (Exception ex) {
        return null;
      }
    }).filter(Objects::nonNull)
        .forEach(exchangeCapsule -> builder
            .addExchanges(exchangeCapsule.getInstance()));
    return builder.build();

  }

  /*
   * strip right 0 from memo
   */
  public byte[] stripRightZero(byte[] memo) {
    int index = memo.length;
    for (; index > 0; --index) {
      if (memo[index - 1] != 0) {
        break;
      }
    }
    byte[] memoStrip = new byte[index];
    System.arraycopy(memo, 0, memoStrip, 0, index);
    return memoStrip;
  }

  /*
   * query note by ivk
   */
  private GrpcAPI.DecryptNotes queryNoteByIvk(long startNum, long endNum, byte[] ivk)
      throws BadItemException, ZksnarkException {
    GrpcAPI.DecryptNotes.Builder builder = GrpcAPI.DecryptNotes.newBuilder();
    if (!(startNum >= 0 && endNum > startNum && endNum - startNum <= 1000)) {
      throw new BadItemException(
          SHIELDED_TRANSACTION_SCAN_RANGE);
    }
    BlockList blockList = this.getBlocksByLimitNext(startNum, endNum - startNum);
    for (Block block : blockList.getBlockList()) {
      for (Transaction transaction : block.getTransactionsList()) {
        TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);
        byte[] txid = transactionCapsule.getTransactionId().getBytes();
        List<Transaction.Contract> contracts = transaction.getRawData().getContractList();
        if (contracts.isEmpty()) {
          continue;
        }
        Transaction.Contract c = contracts.get(0);
        if (c.getType() != Contract.ContractType.ShieldedTransferContract) {
          continue;
        }
        ShieldedTransferContract stContract;
        try {
          stContract = c.getParameter().unpack(ShieldedTransferContract.class);
        } catch (InvalidProtocolBufferException e) {
          throw new ZksnarkException(
              "unpack ShieldedTransferContract failed.");
        }

        for (int index = 0; index < stContract.getReceiveDescriptionList().size(); index++) {
          ReceiveDescription r = stContract.getReceiveDescription(index);
          Optional<Note> notePlaintext = Note.decrypt(r.getCEnc().toByteArray(),//ciphertext
              ivk,
              r.getEpk().toByteArray(),//epk
              r.getNoteCommitment().toByteArray() //cmu
          );

          if (notePlaintext.isPresent()) {
            Note noteText = notePlaintext.get();
            byte[] pkD = new byte[32];
            if (!JLibrustzcash
                .librustzcashIvkToPkd(new IvkToPkdParams(ivk, noteText.getD().getData(),
                    pkD))) {
              continue;
            }

            String paymentAddress = KeyIo
                .encodePaymentAddress(new PaymentAddress(noteText.getD(), pkD));
            GrpcAPI.Note note = GrpcAPI.Note.newBuilder()
                .setPaymentAddress(paymentAddress)
                .setValue(noteText.getValue())
                .setRcm(ByteString.copyFrom(noteText.getRcm()))
                .setMemo(ByteString.copyFrom(stripRightZero(noteText.getMemo())))
                .build();
            DecryptNotes.NoteTx noteTx = DecryptNotes.NoteTx.newBuilder().setNote(note)
                .setTxid(ByteString.copyFrom(txid)).setIndex(index).build();

            builder.addNoteTxs(noteTx);
          }
        } // end of ReceiveDescriptionList
      } // end of transaction
    } //end of block list
    return builder.build();
  }

  /**
   * try to get all note belongs to ivk
   */
  public GrpcAPI.DecryptNotes scanNoteByIvk(long startNum, long endNum,
      byte[] ivk) throws BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    return queryNoteByIvk(startNum, endNum, ivk);
  }

  /**
   * try to get unspent note belongs to ivk
   */
  public GrpcAPI.DecryptNotesMarked scanAndMarkNoteByIvk(long startNum, long endNum,
      byte[] ivk, byte[] ak, byte[] nk) throws BadItemException, ZksnarkException,
      InvalidProtocolBufferException, ItemNotFoundException {
    checkAllowShieldedTransactionApi();

    GrpcAPI.DecryptNotes srcNotes = queryNoteByIvk(startNum, endNum, ivk);
    GrpcAPI.DecryptNotesMarked.Builder builder = GrpcAPI.DecryptNotesMarked.newBuilder();
    for (NoteTx noteTx : srcNotes.getNoteTxsList()) {
      //query if note is already spent
      NoteParameters noteParameters = NoteParameters.newBuilder()
          .setNote(noteTx.getNote())
          .setAk(ByteString.copyFrom(ak))
          .setNk(ByteString.copyFrom(nk))
          .setTxid(noteTx.getTxid())
          .setIndex(noteTx.getIndex())
          .build();
      SpendResult spendResult = isSpend(noteParameters);

      //construct DecryptNotesMarked
      GrpcAPI.DecryptNotesMarked.NoteTx.Builder markedNoteTx
          = GrpcAPI.DecryptNotesMarked.NoteTx.newBuilder();
      markedNoteTx.setNote(noteTx.getNote());
      markedNoteTx.setTxid(noteTx.getTxid());
      markedNoteTx.setIndex(noteTx.getIndex());
      markedNoteTx.setIsSpend(spendResult.getResult());

      builder.addNoteTxs(markedNoteTx);
    }
    return builder.build();
  }

  /**
   * try to get cm belongs to ovk
   */
  public GrpcAPI.DecryptNotes scanNoteByOvk(long startNum, long endNum,
      byte[] ovk) throws BadItemException, ZksnarkException {
    checkAllowShieldedTransactionApi();

    GrpcAPI.DecryptNotes.Builder builder = GrpcAPI.DecryptNotes.newBuilder();
    if (!(startNum >= 0 && endNum > startNum && endNum - startNum <= 1000)) {
      throw new BadItemException(
          SHIELDED_TRANSACTION_SCAN_RANGE);
    }
    BlockList blockList = this.getBlocksByLimitNext(startNum, endNum - startNum);
    for (Block block : blockList.getBlockList()) {
      for (Transaction transaction : block.getTransactionsList()) {
        TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);
        byte[] txid = transactionCapsule.getTransactionId().getBytes();
        List<Transaction.Contract> contracts = transaction.getRawData().getContractList();
        if (contracts.isEmpty()) {
          continue;
        }
        Transaction.Contract c = contracts.get(0);
        if (c.getType() != Protocol.Transaction.Contract.ContractType.ShieldedTransferContract) {
          continue;
        }
        ShieldedTransferContract stContract;
        try {
          stContract = c.getParameter().unpack(
              ShieldedTransferContract.class);
        } catch (InvalidProtocolBufferException e) {
          throw new RuntimeException(
              "unpack ShieldedTransferContract failed.");
        }
        for (int index = 0; index < stContract.getReceiveDescriptionList().size(); index++) {
          ReceiveDescription r = stContract.getReceiveDescription(index);
          Encryption.OutCiphertext cOut = new Encryption.OutCiphertext();
          cOut.setData(r.getCOut().toByteArray());
          Optional<OutgoingPlaintext> notePlaintext = OutgoingPlaintext.decrypt(cOut,//ciphertext
              ovk,
              r.getValueCommitment().toByteArray(), //cv
              r.getNoteCommitment().toByteArray(), //cmu
              r.getEpk().toByteArray() //epk
          );

          if (notePlaintext.isPresent()) {
            OutgoingPlaintext decryptedOutCtUnwrapped = notePlaintext.get();
            //decode c_enc with pkd、esk
            Encryption.EncCiphertext cipherText = new Encryption.EncCiphertext();
            cipherText.setData(r.getCEnc().toByteArray());
            Optional<Note> foo = Note.decrypt(cipherText,
                r.getEpk().toByteArray(),
                decryptedOutCtUnwrapped.getEsk(),
                decryptedOutCtUnwrapped.getPkD(),
                r.getNoteCommitment().toByteArray());

            if (foo.isPresent()) {
              Note bar = foo.get();
              String paymentAddress = KeyIo.encodePaymentAddress(
                  new PaymentAddress(bar.getD(), decryptedOutCtUnwrapped.getPkD()));
              GrpcAPI.Note note = GrpcAPI.Note.newBuilder()
                  .setPaymentAddress(paymentAddress)
                  .setValue(bar.getValue())
                  .setRcm(ByteString.copyFrom(bar.getRcm()))
                  .setMemo(ByteString.copyFrom(stripRightZero(bar.getMemo())))
                  .build();

              DecryptNotes.NoteTx noteTx = DecryptNotes.NoteTx
                  .newBuilder()
                  .setNote(note)
                  .setTxid(ByteString.copyFrom(txid))
                  .setIndex(index)
                  .build();

              builder.addNoteTxs(noteTx);
            }
          }
        } // end of ReceiveDescriptionList
      } // end of transaction
    } //end of block list
    return builder.build();
  }

  private void checkShieldedTRC20NoteValue(
      List<GrpcAPI.SpendNoteTRC20> spendNoteTRC20s, List<ReceiveNote> receiveNotes)
      throws ContractValidateException {
    if (!Objects.isNull(spendNoteTRC20s)) {
      for (GrpcAPI.SpendNoteTRC20 spendNote : spendNoteTRC20s) {
        if (spendNote.getNote().getValue() < 0) {
          throw new ContractValidateException("The value in SpendNoteTRC20 must >= 0");
        }
        if (StringUtils.isEmpty(spendNote.getNote().getPaymentAddress())) {
          throw new ContractValidateException("PaymentAddress in SpendNote should not be empty");
        }
      }
    }

    if (!Objects.isNull(receiveNotes)) {
      for (ReceiveNote receiveNote : receiveNotes) {
        if (receiveNote.getNote().getValue() < 0) {
          throw new ContractValidateException("The value in ReceiveNote must >= 0");
        }
        if (StringUtils.isEmpty(receiveNote.getNote().getPaymentAddress())) {
          throw new ContractValidateException("PaymentAddress in ReceiveNote should not be empty");
        }
      }
    }
  }

  private void buildShieldedTRC20Input(ShieldedTRC20ParametersBuilder builder,
      GrpcAPI.SpendNoteTRC20 spendNote, ExpandedSpendingKey expsk)
      throws ZksnarkException {
    GrpcAPI.Note note = spendNote.getNote();
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(note.getPaymentAddress());
    if (Objects.isNull(paymentAddress)) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }

    Note baseNote = new Note(paymentAddress.getD(),
        paymentAddress.getPkD(),
        note.getValue(),
        note.getRcm().toByteArray());
    builder.addSpend(expsk,
        baseNote,
        spendNote.getAlpha().toByteArray(),
        spendNote.getRoot().toByteArray(),
        spendNote.getPath().toByteArray(),
        spendNote.getPos());
  }

  private void buildShieldedTRC20Output(ShieldedTRC20ParametersBuilder builder,
      ReceiveNote receiveNote, byte[] ovk) throws ZksnarkException {
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(
        receiveNote.getNote().getPaymentAddress());
    if (Objects.isNull(paymentAddress)) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }

    builder.addOutput(ovk, paymentAddress.getD(), paymentAddress.getPkD(),
        receiveNote.getNote().getValue(), receiveNote.getNote().getRcm().toByteArray(),
        receiveNote.getNote().getMemo().toByteArray());
  }

  public ShieldedTRC20Parameters createShieldedContractParameters(
      PrivateShieldedTRC20Parameters request)
      throws ContractValidateException, ZksnarkException, ContractExeException {
    checkAllowShieldedTransactionApi();

    ShieldedTRC20ParametersBuilder builder = new ShieldedTRC20ParametersBuilder();

    byte[] shieldedTRC20ContractAddress = request.getShieldedTRC20ContractAddress().toByteArray();
    if (ArrayUtils.isEmpty(shieldedTRC20ContractAddress)
        || shieldedTRC20ContractAddress.length != 21) {
      throw new ContractValidateException("No valid shielded TRC-20 contract address");
    }

    byte[] shieldedTRC20ContractAddressTvm = new byte[20];
    System.arraycopy(shieldedTRC20ContractAddress, 1, shieldedTRC20ContractAddressTvm, 0, 20);
    builder.setShieldedTRC20Address(shieldedTRC20ContractAddressTvm);

    BigInteger fromAmount;
    BigInteger toAmount;
    try {
      fromAmount = getBigIntegerFromString(request.getFromAmount());
      toAmount = getBigIntegerFromString(request.getToAmount());
    } catch (Exception e) {
      throw new ContractValidateException("invalid from_amount or to_amount");
    }

    long[] scaledPublicAmount = checkPublicAmount(shieldedTRC20ContractAddress,
        fromAmount, toAmount);
    long scaledFromAmount = scaledPublicAmount[0];
    long scaledToAmount = scaledPublicAmount[1];

    List<GrpcAPI.SpendNoteTRC20> shieldedSpends = request.getShieldedSpendsList();
    List<ReceiveNote> shieldedReceives = request.getShieldedReceivesList();
    checkShieldedTRC20NoteValue(shieldedSpends, shieldedReceives);

    int spendSize = shieldedSpends.size();
    int receiveSize = shieldedReceives.size();
    long totalToAmount = 0;
    if (scaledToAmount > 0) {
      try {
        totalToAmount = receiveSize == 0 ? scaledToAmount : (addExact(
                scaledToAmount, shieldedReceives.get(0).getNote().getValue(),
            dbManager.getDynamicPropertiesStore().disableJavaLangMath()));
      } catch (ArithmeticException e) {
        throw new ZksnarkException("Unbalanced burn!", e);
      }
    }

    try {
      if (scaledFromAmount > 0 && spendSize == 0 && receiveSize == 1
          && scaledFromAmount == shieldedReceives.get(0).getNote().getValue()
          && scaledToAmount == 0) {
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.MINT);

        byte[] ovk = request.getOvk().toByteArray();
        if (ArrayUtils.isEmpty(ovk)) {
          ovk = SpendingKey.random().fullViewingKey().getOvk();
        }

        builder.setTransparentFromAmount(fromAmount);
        buildShieldedTRC20Output(builder, shieldedReceives.get(0), ovk);
      } else if (scaledFromAmount == 0 && spendSize > 0 && spendSize < 3
          && receiveSize > 0 && receiveSize < 3 && scaledToAmount == 0) {
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.TRANSFER);

        byte[] ask = request.getAsk().toByteArray();
        byte[] nsk = request.getNsk().toByteArray();
        byte[] ovk = request.getOvk().toByteArray();
        if ((ArrayUtils.isEmpty(ask) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
          throw new ContractValidateException("No shielded TRC-20 ask, nsk or ovk");
        }

        ExpandedSpendingKey expsk = new ExpandedSpendingKey(ask, nsk, ovk);
        for (GrpcAPI.SpendNoteTRC20 spendNote : shieldedSpends) {
          buildShieldedTRC20Input(builder, spendNote, expsk);
        }

        for (ReceiveNote receiveNote : shieldedReceives) {
          buildShieldedTRC20Output(builder, receiveNote, ovk);
        }
      } else if (scaledFromAmount == 0 && spendSize == 1 && receiveSize >= 0 && receiveSize <= 1
          && scaledToAmount > 0 && totalToAmount == shieldedSpends.get(0).getNote().getValue()) {
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.BURN);

        byte[] ask = request.getAsk().toByteArray();
        byte[] nsk = request.getNsk().toByteArray();
        byte[] ovk = request.getOvk().toByteArray();
        if ((ArrayUtils.isEmpty(ask) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
          throw new ContractValidateException("No shielded TRC-20 ask, nsk or ovk");
        }

        byte[] transparentToAddress = request.getTransparentToAddress().toByteArray();
        if (ArrayUtils.isEmpty(transparentToAddress) || transparentToAddress.length != 21) {
          throw new ContractValidateException("No valid transparent TRC-20 output address");
        }

        byte[] transparentToAddressTvm = new byte[20];
        System.arraycopy(transparentToAddress, 1, transparentToAddressTvm, 0, 20);
        builder.setTransparentToAddress(transparentToAddressTvm);
        builder.setTransparentToAmount(toAmount);

        builder.setOvk(ovk);

        ExpandedSpendingKey expsk = new ExpandedSpendingKey(ask, nsk, ovk);
        GrpcAPI.SpendNoteTRC20 spendNote = shieldedSpends.get(0);
        buildShieldedTRC20Input(builder, spendNote, expsk);
        if (receiveSize == 1) {
          buildShieldedTRC20Output(builder, shieldedReceives.get(0), ovk);
        }
      } else {
        throw new ContractValidateException("invalid shielded TRC-20 parameters");
      }
      return builder.build(true);
    } catch (ArithmeticException e) {
      throw new ZksnarkException("shielded amount overflow", e);
    }
  }

  private void buildShieldedTRC20InputWithAK(
      ShieldedTRC20ParametersBuilder builder, GrpcAPI.SpendNoteTRC20 spendNote,
      byte[] ak, byte[] nsk) throws ZksnarkException {
    GrpcAPI.Note note = spendNote.getNote();
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(note.getPaymentAddress());
    if (Objects.isNull(paymentAddress)) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }

    Note baseNote = new Note(paymentAddress.getD(),
        paymentAddress.getPkD(), note.getValue(), note.getRcm().toByteArray());
    builder.addSpend(ak,
        nsk,
        baseNote,
        spendNote.getAlpha().toByteArray(),
        spendNote.getRoot().toByteArray(),
        spendNote.getPath().toByteArray(),
        spendNote.getPos());
  }

  public ShieldedTRC20Parameters createShieldedContractParametersWithoutAsk(
      PrivateShieldedTRC20ParametersWithoutAsk request)
      throws ZksnarkException, ContractValidateException, ContractExeException {
    checkAllowShieldedTransactionApi();

    ShieldedTRC20ParametersBuilder builder = new ShieldedTRC20ParametersBuilder();
    byte[] shieldedTRC20ContractAddress = request.getShieldedTRC20ContractAddress().toByteArray();
    if (ArrayUtils.isEmpty(shieldedTRC20ContractAddress)
        || shieldedTRC20ContractAddress.length != 21) {
      throw new ContractValidateException("No valid shielded TRC-20 contract address");
    }
    byte[] shieldedTRC20ContractAddressTvm = new byte[20];
    System.arraycopy(shieldedTRC20ContractAddress, 1, shieldedTRC20ContractAddressTvm, 0, 20);
    builder.setShieldedTRC20Address(shieldedTRC20ContractAddressTvm);

    BigInteger fromAmount;
    BigInteger toAmount;
    try {
      fromAmount = getBigIntegerFromString(request.getFromAmount());
      toAmount = getBigIntegerFromString(request.getToAmount());
    } catch (Exception e) {
      throw new ContractValidateException("invalid_from amount or to_amount");
    }
    long[] scaledPublicAmount = checkPublicAmount(shieldedTRC20ContractAddress,
        fromAmount, toAmount);
    long scaledFromAmount = scaledPublicAmount[0];
    long scaledToAmount = scaledPublicAmount[1];

    List<GrpcAPI.SpendNoteTRC20> shieldedSpends = request.getShieldedSpendsList();
    int spendSize = shieldedSpends.size();
    List<ReceiveNote> shieldedReceives = request.getShieldedReceivesList();
    int receiveSize = shieldedReceives.size();
    checkShieldedTRC20NoteValue(shieldedSpends, shieldedReceives);
    long totalToAmount = 0;
    if (scaledToAmount > 0) {
      try {
        totalToAmount = receiveSize == 0 ? scaledToAmount : addExact(
            scaledToAmount, shieldedReceives.get(0).getNote().getValue(),
            chainBaseManager.getDynamicPropertiesStore().disableJavaLangMath());
      } catch (ArithmeticException e) {
        throw new ZksnarkException("Unbalanced burn!", e);
      }
    }

    try {
      if (scaledFromAmount > 0 && spendSize == 0 && receiveSize == 1
          && scaledFromAmount == shieldedReceives.get(0).getNote().getValue()
          && scaledToAmount == 0) {
        byte[] ovk = request.getOvk().toByteArray();
        if (ArrayUtils.isEmpty(ovk)) {
          ovk = SpendingKey.random().fullViewingKey().getOvk();
        }
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.MINT);
        builder.setTransparentFromAmount(fromAmount);
        ReceiveNote receiveNote = shieldedReceives.get(0);
        buildShieldedTRC20Output(builder, receiveNote, ovk);
      } else if (scaledFromAmount == 0 && spendSize > 0 && spendSize < 3
          && receiveSize > 0 && receiveSize < 3 && scaledToAmount == 0) {
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.TRANSFER);
        byte[] ak = request.getAk().toByteArray();
        byte[] nsk = request.getNsk().toByteArray();
        byte[] ovk = request.getOvk().toByteArray();
        if ((ArrayUtils.isEmpty(ak) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
          throw new ContractValidateException("No shielded TRC-20 ak, nsk or ovk");
        }
        for (GrpcAPI.SpendNoteTRC20 spendNote : shieldedSpends) {
          buildShieldedTRC20InputWithAK(builder, spendNote, ak, nsk);
        }
        for (ReceiveNote receiveNote : shieldedReceives) {
          buildShieldedTRC20Output(builder, receiveNote, ovk);
        }
      } else if (scaledFromAmount == 0 && spendSize == 1 && receiveSize >= 0 && receiveSize <= 1
          && scaledToAmount > 0 && totalToAmount == shieldedSpends.get(0).getNote().getValue()) {
        builder.setShieldedTRC20ParametersType(ShieldedTRC20ParametersType.BURN);
        byte[] ak = request.getAk().toByteArray();
        byte[] nsk = request.getNsk().toByteArray();
        byte[] ovk = request.getOvk().toByteArray();
        if ((ArrayUtils.isEmpty(ak) || ArrayUtils.isEmpty(nsk) || ArrayUtils.isEmpty(ovk))) {
          throw new ContractValidateException("No shielded TRC-20 ak, nsk or ovk");
        }
        byte[] transparentToAddress = request.getTransparentToAddress().toByteArray();
        if (ArrayUtils.isEmpty(transparentToAddress) || transparentToAddress.length != 21) {
          throw new ContractValidateException("No transparent TRC-20 output address");
        }
        byte[] transparentToAddressTvm = new byte[20];
        System.arraycopy(transparentToAddress, 1, transparentToAddressTvm, 0, 20);
        builder.setTransparentToAddress(transparentToAddressTvm);
        builder.setTransparentToAmount(toAmount);
        builder.setOvk(ovk);
        GrpcAPI.SpendNoteTRC20 spendNote = shieldedSpends.get(0);
        buildShieldedTRC20InputWithAK(builder, spendNote, ak, nsk);
        if (receiveSize == 1) {
          buildShieldedTRC20Output(builder, shieldedReceives.get(0), ovk);
        }
      } else {
        throw new ContractValidateException("invalid shielded TRC-20 parameters");
      }
      return builder.build(false);
    } catch (ArithmeticException e) {
      throw new ZksnarkException("shielded amount overflow", e);
    }
  }

  private int getShieldedTRC20LogType(TransactionInfo.Log log, byte[] contractAddress)
      throws ZksnarkException {
    byte[] logAddress = log.getAddress().toByteArray();
    byte[] addressWithoutPrefix = new byte[20];
    if (ArrayUtils.isEmpty(contractAddress) || contractAddress.length != 21) {
      throw new ZksnarkException("invalid contract address");
    }
    System.arraycopy(contractAddress, 1, addressWithoutPrefix, 0, 20);
    if (Arrays.equals(logAddress, addressWithoutPrefix)) {
      List<ByteString> logTopicsList = log.getTopicsList();
      byte[] topicsBytes = new byte[0];
      for (ByteString bs : logTopicsList) {
        topicsBytes = ByteUtil.merge(topicsBytes, bs.toByteArray());
      }
      if (Arrays.equals(topicsBytes, SHIELDED_TRC20_LOG_TOPICS_MINT)) {
        return 1;
      } else if (Arrays.equals(topicsBytes, SHIELDED_TRC20_LOG_TOPICS_TRANSFER)) {
        return 2;
      } else if (Arrays.equals(topicsBytes, SHIELDED_TRC20_LOG_TOPICS_BURN_LEAF)) {
        return 3;
      } else if (Arrays.equals(topicsBytes, SHIELDED_TRC20_LOG_TOPICS_BURN_TOKEN)) {
        return 4;
      } else if (Arrays.equals(topicsBytes, SHIELDED_TRC20_LOG_TOPICS_NOTE_SPENT)) {
        return 5;
      }
    }
    return 0;
  }

  private Optional<DecryptNotesTRC20.NoteTx> getNoteTxFromLogListByIvk(
      DecryptNotesTRC20.NoteTx.Builder builder,
      TransactionInfo.Log log, byte[] ivk, byte[] ak, byte[] nk, byte[] contractAddress,
      int logType)
      throws ZksnarkException, ContractExeException {
    byte[] logData = log.getData().toByteArray();
    if (logData.length == SHIELDED_TRC20_NOTE_LOG_SIZE && logType > 0 && logType < 4) {
      // Data = pos(32) + cm(32) + cv(32) + epk(32) + c_enc(580) + c_out(80)
      long pos = ByteArray.toLong(ByteArray.subArray(logData, 0, 32));
      byte[] cm = ByteArray.subArray(logData, 32, 64);
      byte[] epk = ByteArray.subArray(logData, 96, 128);
      byte[] cenc = ByteArray.subArray(logData, 128, 708);
      Optional<Note> notePlaintext = Note.decrypt(cenc, // ciphertext
          ivk, epk, cm);

      if (notePlaintext.isPresent()) {
        Note noteText = notePlaintext.get();
        byte[] pkD = new byte[32];
        if (!JLibrustzcash
            .librustzcashIvkToPkd(new IvkToPkdParams(ivk, noteText.getD().getData(), pkD))) {
          throw new ZksnarkException("get payment address error");
        }

        String paymentAddress = KeyIo
            .encodePaymentAddress(new PaymentAddress(noteText.getD(), pkD));
        GrpcAPI.Note note = GrpcAPI.Note.newBuilder()
            .setPaymentAddress(paymentAddress)
            .setValue(noteText.getValue())
            .setRcm(ByteString.copyFrom(noteText.getRcm()))
            .setMemo(ByteString.copyFrom(stripRightZero(noteText.getMemo())))
            .build();

        if (!(ArrayUtils.isEmpty(ak) || ArrayUtils.isEmpty(nk))) {
          builder.setIsSpent(isShieldedTRC20NoteSpent(note, pos, ak, nk, contractAddress));
        }

        return Optional.of(builder.setNote(note).setPosition(pos).build());
      }
    }

    return Optional.empty();
  }

  private DecryptNotesTRC20 queryTRC20NoteByIvk(long startNum, long endNum,
      byte[] shieldedTRC20ContractAddress, byte[] ivk, byte[] ak, byte[] nk)
      throws BadItemException, ZksnarkException, ContractExeException {
    if (!(startNum >= 0 && endNum > startNum && endNum - startNum <= 1000)) {
      throw new BadItemException(
          SHIELDED_TRANSACTION_SCAN_RANGE);
    }

    DecryptNotesTRC20.Builder builder = DecryptNotesTRC20.newBuilder();
    BlockList blockList = this.getBlocksByLimitNext(startNum, endNum - startNum);
    for (Block block : blockList.getBlockList()) {
      for (Transaction transaction : block.getTransactionsList()) {
        TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);
        byte[] txId = transactionCapsule.getTransactionId().getBytes();
        TransactionInfo info = this.getTransactionInfoById(ByteString.copyFrom(txId));
        DecryptNotesTRC20.NoteTx.Builder noteBuilder;
        if (!Objects.isNull(info)) {
          List<TransactionInfo.Log> logList = info.getLogList();
          if (!Objects.isNull(logList)) {
            Optional<DecryptNotesTRC20.NoteTx> noteTx;
            int index = 0;
            for (TransactionInfo.Log log : logList) {
              int logType = getShieldedTRC20LogType(log, shieldedTRC20ContractAddress);
              // Only note-producing log types (1..3) advance the note index;
              // TokenBurn (4) and NoteSpent (5) do not emit a leaf.
              if (logType > 0 && logType < 4) {
                noteBuilder = DecryptNotesTRC20.NoteTx.newBuilder();
                noteBuilder.setTxid(ByteString.copyFrom(txId));
                noteBuilder.setIndex(index);
                index += 1;
                noteTx = getNoteTxFromLogListByIvk(noteBuilder, log, ivk, ak, nk,
                    shieldedTRC20ContractAddress, logType);
                noteTx.ifPresent(builder::addNoteTxs);
              }
            }
          }
        }
      } //end of transaction
    } //end of blocklist
    return builder.build();
  }

  private boolean isShieldedTRC20NoteSpent(GrpcAPI.Note note, long pos, byte[] ak,
      byte[] nk, byte[] contractAddress)
      throws ZksnarkException, ContractExeException {
    byte[] nf = getShieldedTRC20Nullifier(note, pos, ak, nk);
    if (Objects.isNull(nf)) {
      throw new ZksnarkException("compute nullifier error");
    }

    String methodSign = "nullifiers(bytes32)";
    byte[] selector = new byte[4];
    System.arraycopy(Hash.sha3(methodSign.getBytes()), 0, selector, 0, 4);
    byte[] input = ByteUtil.merge(selector, nf);

    TriggerSmartContract.Builder triggerBuilder = TriggerSmartContract.newBuilder();
    triggerBuilder.setContractAddress(ByteString.copyFrom(contractAddress));
    triggerBuilder.setData(ByteString.copyFrom(input));
    TriggerSmartContract trigger = triggerBuilder.build();

    TransactionExtention.Builder trxExtBuilder = TransactionExtention.newBuilder();
    Return.Builder retBuilder = Return.newBuilder();
    TransactionExtention trxExt;

    try {
      TransactionCapsule trxCap = createTransactionCapsule(trigger,
          ContractType.TriggerSmartContract);
      Transaction trx = triggerConstantContract(trigger, trxCap, trxExtBuilder, retBuilder);

      retBuilder.setResult(true).setCode(response_code.SUCCESS);
      trxExtBuilder.setTransaction(trx);
      trxExtBuilder.setTxid(trxCap.getTransactionId().getByteString());
      trxExtBuilder.setResult(retBuilder);
    } catch (ContractValidateException | VMIllegalException e) {
      retBuilder.setResult(false).setCode(response_code.CONTRACT_VALIDATE_ERROR)
          .setMessage(ByteString.copyFromUtf8(CONTRACT_VALIDATE_ERROR + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn(CONTRACT_VALIDATE_EXCEPTION, e.getMessage());
    } catch (RuntimeException e) {
      retBuilder.setResult(false).setCode(response_code.CONTRACT_EXE_ERROR)
          .setMessage(ByteString.copyFromUtf8(e.getClass() + " : " + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn("When run constant call in VM, failed for reason: " + e.getMessage());
    } catch (Exception e) {
      retBuilder.setResult(false).setCode(response_code.OTHER_ERROR)
          .setMessage(ByteString.copyFromUtf8(e.getClass() + " : " + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn("unknown exception caught: " + e.getMessage(), e);
    } finally {
      trxExt = trxExtBuilder.build();
    }

    String code = trxExt.getResult().getCode().toString();
    if ("SUCCESS".equals(code)) {
      List<ByteString> list = trxExt.getConstantResultList();
      byte[] listBytes = new byte[0];
      for (ByteString bs : list) {
        listBytes = ByteUtil.merge(listBytes, bs.toByteArray());
      }
      return Arrays.equals(nf, listBytes);
    } else {
      // trigger contract failed
      throw new ContractExeException("trigger contract to get nullifier error.");
    }
  }

  public DecryptNotesTRC20 scanShieldedTRC20NotesByIvk(
      long startNum, long endNum, byte[] shieldedTRC20ContractAddress,
      byte[] ivk, byte[] ak, byte[] nk)
      throws BadItemException, ZksnarkException, ContractExeException {
    checkAllowShieldedTransactionApi();

    return queryTRC20NoteByIvk(startNum, endNum, shieldedTRC20ContractAddress, ivk, ak, nk);
  }

  private Optional<DecryptNotesTRC20.NoteTx> getNoteTxFromLogListByOvk(
      DecryptNotesTRC20.NoteTx.Builder builder,
      TransactionInfo.Log log, byte[] ovk, int logType, byte[] pendingNf)
      throws ZksnarkException {
    byte[] logData = log.getData().toByteArray();
    if (logData.length == SHIELDED_TRC20_NOTE_LOG_SIZE && logType > 0 && logType < 4) {
      // Data = pos(32) + cm(32) + cv(32) + epk(32) + c_enc(580) + c_out(80)
      byte[] cm = ByteArray.subArray(logData, 32, 64);
      byte[] cv = ByteArray.subArray(logData, 64, 96);
      byte[] epk = ByteArray.subArray(logData, 96, 128);
      byte[] cenc = ByteArray.subArray(logData, 128, 708);
      byte[] coutText = ByteArray.subArray(logData, 708, 788);
      Encryption.OutCiphertext cout = new Encryption.OutCiphertext();
      cout.setData(coutText);
      Optional<OutgoingPlaintext> notePlaintext = OutgoingPlaintext.decrypt(cout,//ciphertext
          ovk, cv, cm, epk);
      if (notePlaintext.isPresent()) {
        OutgoingPlaintext decryptedOutCtUnwrapped = notePlaintext.get();
        //decode c_enc with pkd、esk
        Encryption.EncCiphertext ciphertext = new Encryption.EncCiphertext();
        ciphertext.setData(cenc);
        Optional<Note> foo = Note.decrypt(ciphertext,
            epk,
            decryptedOutCtUnwrapped.getEsk(),
            decryptedOutCtUnwrapped.getPkD(),
            cm);
        if (foo.isPresent()) {
          Note bar = foo.get();
          String paymentAddress = KeyIo.encodePaymentAddress(
              new PaymentAddress(bar.getD(), decryptedOutCtUnwrapped.getPkD()));
          GrpcAPI.Note note = GrpcAPI.Note.newBuilder()
              .setPaymentAddress(paymentAddress)
              .setValue(bar.getValue())
              .setRcm(ByteString.copyFrom(bar.getRcm()))
              .setMemo(ByteString.copyFrom(stripRightZero(bar.getMemo())))
              .build();
          builder.setNote(note);
          return Optional.of(builder.build());
        }
      }
    } else if (logType == 4) {
      // Data = toAddress(32) + value(32) + cipher(80) + nonce(12) + reserved/version(4)
      if (logData.length != 64 + NoteEncryption.Encryption.BURN_CIPHER_RECORD_SIZE) {
        return Optional.empty();
      }
      byte[] logToAddress = ByteArray.subArray(logData, 12, 32);
      byte[] logAmountArray = ByteArray.subArray(logData, 32, 64);
      byte[] cipher = ByteArray.subArray(logData, 64, 144);
      byte[] nonceFromLog = ByteArray.subArray(logData, 144,
          144 + NoteEncryption.Encryption.BURN_NONCE_LEN);
      byte[] reservedFromLog = ByteArray.subArray(logData,
          144 + NoteEncryption.Encryption.BURN_NONCE_LEN,
          144 + NoteEncryption.Encryption.BURN_NONCE_LEN
              + NoteEncryption.Encryption.BURN_RESERVED_LEN);
      BigInteger logAmount = ByteUtil.bytesToBigInteger(logAmountArray);
      byte[] plaintext;
      byte[] amountArray = new byte[32];
      byte[] decryptedAddress = new byte[20];

      byte[] addr21FromLog = new byte[21];
      addr21FromLog[0] = Wallet.getAddressPreFixByte();
      System.arraycopy(logToAddress, 0, addr21FromLog, 1, 20);
      Optional<byte[]> decryptedText = NoteEncryption.Encryption
          .decryptBurnMessageByOvk(ovk, cipher, nonceFromLog, reservedFromLog, pendingNf,
              logAmountArray, addr21FromLog);

      if (decryptedText.isPresent()) {
        plaintext = decryptedText.get();
        if (plaintext[32] != Wallet.getAddressPreFixByte()) {
          return Optional.empty();
        }
        System.arraycopy(plaintext, 0, amountArray, 0, 32);
        System.arraycopy(plaintext, 33, decryptedAddress, 0, 20);
        BigInteger decryptedAmount = ByteUtil.bytesToBigInteger(amountArray);
        if (logAmount.equals(decryptedAmount) && Hex.toHexString(logToAddress)
            .equals(Hex.toHexString(decryptedAddress))) {
          byte[] addressWithPrefix = new byte[21];
          System.arraycopy(plaintext, 32, addressWithPrefix, 0, 21);
          builder.setToAmount(logAmount.toString(10))
              .setTransparentToAddress(ByteString.copyFrom(addressWithPrefix));
          return Optional.of(builder.build());
        }
      }
    }
    return Optional.empty();
  }

  public DecryptNotesTRC20 scanShieldedTRC20NotesByOvk(long startNum, long endNum,
      byte[] ovk, byte[] shieldedTRC20ContractAddress)
      throws ZksnarkException, BadItemException {
    checkAllowShieldedTransactionApi();

    DecryptNotesTRC20.Builder builder = DecryptNotesTRC20.newBuilder();
    if (!(startNum >= 0 && endNum > startNum && endNum - startNum <= 1000)) {
      throw new BadItemException(
          SHIELDED_TRANSACTION_SCAN_RANGE);
    }
    BlockList blockList = this.getBlocksByLimitNext(startNum, endNum - startNum);
    for (Block block : blockList.getBlockList()) {
      for (Transaction transaction : block.getTransactionsList()) {
        TransactionCapsule transactionCapsule = new TransactionCapsule(transaction);
        byte[] txid = transactionCapsule.getTransactionId().getBytes();
        TransactionInfo info = this.getTransactionInfoById(ByteString.copyFrom(txid));
        DecryptNotesTRC20.NoteTx.Builder noteBuilder;
        if (!Objects.isNull(info)) {
          List<TransactionInfo.Log> logList = info.getLogList();
          if (!Objects.isNull(logList)) {
            Optional<DecryptNotesTRC20.NoteTx> noteTx;
            int index = 0;
            byte[] pendingNf = null;
            for (TransactionInfo.Log log : logList) {
              int logType = getShieldedTRC20LogType(log, shieldedTRC20ContractAddress);
              if (logType == 5) {
                byte[] logData = log.getData().toByteArray();
                pendingNf = logData.length == 32 ? logData : null;
              } else if (logType > 0) {
                noteBuilder = DecryptNotesTRC20.NoteTx.newBuilder();
                noteBuilder.setTxid(ByteString.copyFrom(txid));
                noteBuilder.setIndex(index);
                index += 1;
                noteTx = getNoteTxFromLogListByOvk(noteBuilder, log, ovk, logType, pendingNf);
                noteTx.ifPresent(builder::addNoteTxs);
                if (logType == 4) {
                  pendingNf = null;
                }
              }
            }
          }
        }
      } // end of transaction
    } // end of blocklist
    return builder.build();
  }

  private byte[] getShieldedTRC20Nullifier(GrpcAPI.Note note, long pos, byte[] ak,
      byte[] nk) throws ZksnarkException {
    byte[] result = new byte[32]; // 256
    PaymentAddress paymentAddress = KeyIo.decodePaymentAddress(
        note.getPaymentAddress());
    if (Objects.isNull(paymentAddress)) {
      throw new ZksnarkException(PAYMENT_ADDRESS_FORMAT_WRONG);
    }

    ComputeNfParams computeNfParams = new ComputeNfParams(
        paymentAddress.getD().getData(),
        paymentAddress.getPkD(),
        note.getValue(),
        note.getRcm().toByteArray(),
        ak,
        nk,
        pos,
        result);
    if (!JLibrustzcash.librustzcashComputeNf(computeNfParams)) {
      return null;
    }
    return result;
  }

  public GrpcAPI.NullifierResult isShieldedTRC20ContractNoteSpent(NfTRC20Parameters request) throws
      ZksnarkException, ContractExeException {
    checkAllowShieldedTransactionApi();

    return GrpcAPI.NullifierResult.newBuilder()
        .setIsSpent(isShieldedTRC20NoteSpent(request.getNote(),
            request.getPosition(),
            request.getAk().toByteArray(),
            request.getNk().toByteArray(),
            request.getShieldedTRC20ContractAddress().toByteArray()))
        .build();
  }

  private BigInteger getBigIntegerFromString(String in) {
    String trimmedIn = in.trim();
    if (trimmedIn.length() == 0) {
      return BigInteger.ZERO;
    }
    if (trimmedIn.length() > MAX_SHIELDED_AMOUNT_LENGTH) {
      throw new IllegalArgumentException("invalid shielded amount");
    }
    return new BigInteger(trimmedIn, 10);
  }

  /**
   * trigger contract to get the scalingFactor, and check the public amount,
   */
  private long[] checkPublicAmount(byte[] address, BigInteger fromAmount, BigInteger toAmount)
      throws ContractExeException, ContractValidateException {
    checkBigIntegerRange(fromAmount);
    checkBigIntegerRange(toAmount);

    BigInteger scalingFactor;
    try {
      byte[] scalingFactorBytes = getShieldedContractScalingFactor(address);
      scalingFactor = ByteUtil.bytesToBigInteger(scalingFactorBytes);
    } catch (ContractExeException e) {
      throw new ContractExeException("Get shielded contract scalingFactor failed");
    }
    if (scalingFactor.compareTo(BigInteger.ZERO) <= 0) {
      throw new ContractValidateException("scalingFactor must be positive");
    }

    // fromAmount and toAmount must be a multiple of scalingFactor
    if (!(fromAmount.mod(scalingFactor).equals(BigInteger.ZERO)
        && toAmount.mod(scalingFactor).equals(BigInteger.ZERO))) {
      throw new ContractValidateException("fromAmount or toAmount invalid");
    }

    long[] ret = new long[2];
    try {
      ret[0] = fromAmount.divide(scalingFactor).longValueExact();
      ret[1] = toAmount.divide(scalingFactor).longValueExact();
    } catch (ArithmeticException e) {
      throw new ContractValidateException("fromAmount or toAmount invalid");
    }

    return ret;
  }

  private void checkBigIntegerRange(BigInteger in) throws ContractValidateException {
    if (in.compareTo(BigInteger.ZERO) < 0) {
      throw new ContractValidateException("public amount must be non-negative");
    }
    if (in.bitLength() > 256) {
      throw new ContractValidateException("public amount must be no more than 256 bits");
    }
  }

  public byte[] getShieldedContractScalingFactor(byte[] contractAddress)
      throws ContractExeException {
    String methodSign = "scalingFactor()";
    byte[] selector = new byte[4];
    System.arraycopy(Hash.sha3(methodSign.getBytes()), 0, selector, 0, 4);

    TriggerSmartContract.Builder triggerBuilder = TriggerSmartContract.newBuilder();
    triggerBuilder.setContractAddress(ByteString.copyFrom(contractAddress));
    triggerBuilder.setData(ByteString.copyFrom(selector));
    TriggerSmartContract trigger = triggerBuilder.build();

    TransactionExtention.Builder trxExtBuilder = TransactionExtention.newBuilder();
    Return.Builder retBuilder = Return.newBuilder();
    TransactionExtention trxExt;

    try {
      TransactionCapsule trxCap = createTransactionCapsule(trigger,
          ContractType.TriggerSmartContract);
      Transaction trx = triggerConstantContract(trigger, trxCap, trxExtBuilder, retBuilder);

      retBuilder.setResult(true).setCode(response_code.SUCCESS);
      trxExtBuilder.setTransaction(trx);
      trxExtBuilder.setTxid(trxCap.getTransactionId().getByteString());
      trxExtBuilder.setResult(retBuilder);
    } catch (ContractValidateException | VMIllegalException e) {
      retBuilder.setResult(false).setCode(response_code.CONTRACT_VALIDATE_ERROR)
          .setMessage(ByteString.copyFromUtf8(CONTRACT_VALIDATE_ERROR + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn(CONTRACT_VALIDATE_EXCEPTION, e.getMessage());
    } catch (RuntimeException e) {
      retBuilder.setResult(false).setCode(response_code.CONTRACT_EXE_ERROR)
          .setMessage(ByteString.copyFromUtf8(e.getClass() + " : " + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn("When run constant call in VM, failed for reason: " + e.getMessage());
    } catch (Exception e) {
      retBuilder.setResult(false).setCode(response_code.OTHER_ERROR)
          .setMessage(ByteString.copyFromUtf8(e.getClass() + " : " + e.getMessage()));
      trxExtBuilder.setResult(retBuilder);
      logger.warn("Unknown exception caught: " + e.getMessage(), e);
    } finally {
      trxExt = trxExtBuilder.build();
    }

    String code = trxExt.getResult().getCode().toString();
    if ("SUCCESS".equals(code)) {
      List<ByteString> list = trxExt.getConstantResultList();
      byte[] listBytes = new byte[0];
      for (ByteString bs : list) {
        listBytes = ByteUtil.merge(listBytes, bs.toByteArray());
      }
      return listBytes;
    } else {
      throw new ContractExeException("trigger contract to get scaling factor error.");
    }
  }

  public BytesMessage getTriggerInputForShieldedTRC20Contract(
      ShieldedTRC20TriggerContractParameters request)
      throws ZksnarkException, ContractValidateException {
    checkAllowShieldedTransactionApi();

    ShieldedTRC20Parameters shieldedTRC20Parameters = request.getShieldedTRC20Parameters();
    List<BytesMessage> spendAuthoritySignature = request.getSpendAuthoritySignatureList();
    BigInteger value;
    try {
      value = getBigIntegerFromString(request.getAmount());
    } catch (IllegalArgumentException e) {
      throw new ContractValidateException("invalid amount", e);
    }
    checkBigIntegerRange(value);
    byte[] transparentToAddress = request.getTransparentToAddress().toByteArray();
    byte[] transparentToAddressTvm = new byte[20];
    if (!ArrayUtils.isEmpty(transparentToAddress)) {
      if (transparentToAddress.length == 21) {
        System.arraycopy(transparentToAddress, 1, transparentToAddressTvm, 0, 20);
      } else {
        throw new ZksnarkException("invalid transparent to address");
      }
    }
    String parameterType = shieldedTRC20Parameters.getParameterType();
    if (shieldedTRC20Parameters.getSpendDescriptionList().size() != spendAuthoritySignature
        .size()) {
      throw new ZksnarkException(
          "the number of spendDescription and spendAuthoritySignature is not equal");
    }
    ShieldedTRC20ParametersBuilder parametersBuilder = new ShieldedTRC20ParametersBuilder(
        parameterType);
    if (parametersBuilder.getShieldedTRC20ParametersType() == ShieldedTRC20ParametersType.BURN) {
      byte[] burnCiper;
      try {
        burnCiper = ByteArray.fromHexString(shieldedTRC20Parameters.getTriggerContractInput());
      } catch (DecoderException e) {
        throw new ContractValidateException(
            "invalid shielded TRC-20 trigger input: burn record must be valid hex", e);
      }
      if (burnCiper.length == 80) {
        throw new ZksnarkException(
            "legacy 80-byte burn cipher is deprecated and rejected; expected "
                + NoteEncryption.Encryption.BURN_CIPHER_RECORD_SIZE + "-byte burn record");
      }
      if (burnCiper.length != NoteEncryption.Encryption.BURN_CIPHER_RECORD_SIZE) {
        throw new ZksnarkException(
            "invalid shielded TRC-20 contract parameters for burn trigger input");
      }
      // v2-only: length alone would accept a legacy all-zero suffix and bypass
      // the nf-bound nonce. Require reserved==v2 marker and nonce==derive(nf).
      byte[] reserved = Arrays.copyOfRange(burnCiper,
          NoteEncryption.Encryption.BURN_RESERVED_OFFSET,
          NoteEncryption.Encryption.BURN_RESERVED_OFFSET
              + NoteEncryption.Encryption.BURN_RESERVED_LEN);
      if (!Arrays.equals(reserved, NoteEncryption.Encryption.getBurnRecordV2Marker())) {
        throw new ZksnarkException(
            "burn trigger input must be v2 (reserved=0x00000001); legacy/unknown markers rejected");
      }
      if (shieldedTRC20Parameters.getSpendDescriptionList().size() != 1) {
        throw new ZksnarkException(
            "burn trigger input requires exactly one spendDescription for nf-bound nonce");
      }
      byte[] nf = shieldedTRC20Parameters.getSpendDescription(0).getNullifier().toByteArray();
      if (nf.length != 32) {
        throw new ZksnarkException(
            "burn trigger input requires 32-byte spendDescription.nullifier");
      }
      byte[] nonceFromInput = Arrays.copyOfRange(burnCiper,
          NoteEncryption.Encryption.BURN_NONCE_OFFSET,
          NoteEncryption.Encryption.BURN_NONCE_OFFSET
              + NoteEncryption.Encryption.BURN_NONCE_LEN);
      byte[] amount32 = ByteUtil.bigIntegerToBytes(value, 32);
      byte[] addr21 = new byte[21];
      addr21[0] = Wallet.getAddressPreFixByte();
      System.arraycopy(transparentToAddressTvm, 0, addr21, 1, 20);
      byte[] expectedNonce = NoteEncryption.Encryption.deriveBurnNonce(nf, amount32, addr21);
      if (!Arrays.equals(nonceFromInput, expectedNonce)) {
        throw new ZksnarkException(
            "burn trigger input nonce does not match nonce bound to (nf, amount, addr)");
      }
      parametersBuilder.setBurnCiphertext(burnCiper);
    }
    String input;
    try {
      input = parametersBuilder
          .getTriggerContractInput(shieldedTRC20Parameters, spendAuthoritySignature, value, false,
              transparentToAddressTvm);
    } catch (IllegalArgumentException e) {
      // the builder names the offending argument in fixed strings; none of them echoes an input
      throw new ContractValidateException(
          "invalid shielded TRC-20 trigger input: " + e.getMessage(), e);
    }
    if (Objects.isNull(input)) {
      throw new ZksnarkException("generate the trigger contract parameters error");
    }
    BytesMessage.Builder bytesBuilder = BytesMessage.newBuilder();
    return bytesBuilder.setValue(ByteString.copyFrom(Hex.decode(input))).build();
  }

  public BalanceContract.AccountBalanceResponse getAccountBalance(
      BalanceContract.AccountBalanceRequest request)
      throws ItemNotFoundException {
    BalanceContract.AccountIdentifier accountIdentifier = request.getAccountIdentifier();
    checkAccountIdentifier(accountIdentifier);
    BlockBalanceTrace.BlockIdentifier blockIdentifier = request.getBlockIdentifier();
    checkBlockIdentifier(blockIdentifier);

    AccountTraceStore accountTraceStore = chainBaseManager.getAccountTraceStore();
    BlockIndexStore blockIndexStore = chainBaseManager.getBlockIndexStore();
    BlockId blockId = blockIndexStore.get(blockIdentifier.getNumber());
    if (!blockId.getByteString().equals(blockIdentifier.getHash())) {
      throw new IllegalArgumentException("number and hash do not match");
    }

    Pair<Long, Long> pair = accountTraceStore.getPrevBalance(
        accountIdentifier.getAddress().toByteArray(), blockIdentifier.getNumber());
    BalanceContract.AccountBalanceResponse.Builder builder =
        BalanceContract.AccountBalanceResponse.newBuilder();
    if (pair.getLeft() == blockIdentifier.getNumber()) {
      builder.setBlockIdentifier(blockIdentifier);
    } else {
      blockId = blockIndexStore.get(pair.getLeft());
      builder.setBlockIdentifier(BlockBalanceTrace.BlockIdentifier.newBuilder()
          .setNumber(pair.getLeft())
          .setHash(blockId.getByteString()));
    }

    builder.setBalance(pair.getRight());
    return builder.build();
  }

  public BalanceContract.BlockBalanceTrace getBlockBalance(
      BlockBalanceTrace.BlockIdentifier request) throws ItemNotFoundException, BadItemException {
    checkBlockIdentifier(request);
    BalanceTraceStore balanceTraceStore = chainBaseManager.getBalanceTraceStore();
    BlockIndexStore blockIndexStore = chainBaseManager.getBlockIndexStore();
    BlockId blockId = blockIndexStore.get(request.getNumber());
    if (!blockId.getByteString().equals(request.getHash())) {
      throw new IllegalArgumentException("number and hash do not match");
    }

    BlockBalanceTraceCapsule blockBalanceTraceCapsule =
        balanceTraceStore.getBlockBalanceTrace(blockId);
    if (blockBalanceTraceCapsule == null) {
      throw new ItemNotFoundException("This block does not exist");
    }

    return blockBalanceTraceCapsule.getInstance();
  }

  public void checkBlockIdentifier(BlockBalanceTrace.BlockIdentifier blockIdentifier) {
    if (blockIdentifier == blockIdentifier.getDefaultInstanceForType()) {
      throw new IllegalArgumentException("block_identifier null");
    }
    if (blockIdentifier.getNumber() < 0) {
      throw new IllegalArgumentException("block_identifier number less than 0");
    }
    if (blockIdentifier.getHash().size() != 32) {
      throw new IllegalArgumentException("block_identifier hash length not equals 32");
    }

  }

  public void checkAccountIdentifier(BalanceContract.AccountIdentifier accountIdentifier) {
    if (accountIdentifier == accountIdentifier.getDefaultInstanceForType()) {
      throw new IllegalArgumentException("account_identifier is null");
    }
    if (accountIdentifier.getAddress().isEmpty()) {
      throw new IllegalArgumentException("account_identifier address is null");
    }
  }

  public long getEnergyFee() {
    return chainBaseManager.getDynamicPropertiesStore().getEnergyFee();
  }

  // this function should be called after EnergyPriceHistoryLoader done
  public long getEnergyFee(long timestamp) {
    try {
      String energyPriceHistory =
          chainBaseManager.getDynamicPropertiesStore().getEnergyPriceHistory();
      long energyFee = parseEnergyFee(timestamp, energyPriceHistory);

      if (energyFee == -1) {
        energyFee = getEnergyFee();
      }

      return energyFee;
    } catch (Exception e) {
      logger.error("GetEnergyFee timestamp={} failed", timestamp, e);
      return getEnergyFee();
    }
  }

  public PricesResponseMessage getEnergyPrices() {
    PricesResponseMessage.Builder builder = PricesResponseMessage.newBuilder();
    try {
      builder.setPrices(chainBaseManager.getDynamicPropertiesStore().getEnergyPriceHistory());
      return builder.build();
    } catch (Exception e) {
      logger.error("GetEnergyPrices failed", e);
    }
    return null;
  }

  public PricesResponseMessage getBandwidthPrices() {
    PricesResponseMessage.Builder builder = PricesResponseMessage.newBuilder();
    try {
      builder.setPrices(chainBaseManager.getDynamicPropertiesStore().getBandwidthPriceHistory());
      return builder.build();
    } catch (Exception e) {
      logger.error("GetBandwidthPrices failed", e);
    }
    return null;
  }

  public String getCoinbase() {
    if (!CommonParameter.getInstance().isWitness()) {
      return null;
    }

    // get local witnesses
    List<String> localPrivateKeys = Args.getLocalWitnesses().getPrivateKeys();
    List<String> localWitnessAddresses = new ArrayList<>();
    for (String privateKey : localPrivateKeys) {
      localWitnessAddresses.add(Hex.toHexString(SignUtils
          .fromPrivate(ByteArray.fromHexString(privateKey)).getAddress()));
    }

    // get all witnesses
    List<WitnessCapsule> witnesses = consensusDelegate.getAllWitnesses();
    List<String> witnessAddresses = new ArrayList<>();
    for (WitnessCapsule witnessCapsule : witnesses) {
      witnessAddresses.add(Hex.toHexString(witnessCapsule.getAddress().toByteArray()));
    }

    // check if witnesses contains local witness
    for (String localWitnessAddress : localWitnessAddresses) {
      if (witnessAddresses.contains(localWitnessAddress)) {
        return "0x" + localWitnessAddress;
      }
    }

    return null;
  }

  public boolean isMining() {
    if (!CommonParameter.getInstance().isWitness()) {
      return false;
    }

    // get local witnesses
    List<String> localPrivateKeys = Args.getLocalWitnesses().getPrivateKeys();
    List<String> localWitnessAddresses = new ArrayList<>();
    for (String privateKey : localPrivateKeys) {
      localWitnessAddresses.add(Hex.toHexString(SignUtils
          .fromPrivate(ByteArray.fromHexString(privateKey)).getAddress()));
    }

    // get active witnesses
    List<ByteString> activeWitnesses = consensusDelegate.getActiveWitnesses();
    List<String> activeWitnessAddresses = new ArrayList<>();
    for (ByteString activeWitness : activeWitnesses) {
      activeWitnessAddresses.add(Hex.toHexString(activeWitness.toByteArray()));
    }

    // check if active witnesses contains local witness
    for (String localWitnessAddress : localWitnessAddresses) {
      if (activeWitnessAddresses.contains(localWitnessAddress)) {
        return true;
      }
    }

    return false;
  }

  public Chainbase.Cursor getCursor() {
    return chainBaseManager.getBlockStore().getRevokingDB().getCursor();
  }

  public Block getBlock(GrpcAPI.BlockReq request) {
    Block block;
    long head = chainBaseManager.getHeadBlockNum();
    if (!request.getIdOrNum().isEmpty()) {
      Long num = WalletUtil.isLong(request.getIdOrNum());
      if (num != null) {
        // quickly check
        if (num > head) {
          return null;
        }
        if (num < 0) {
          throw  new IllegalArgumentException("num must be non-positive number.");
        }
        block = getBlockByNum(num);
      } else {
        RuntimeException e = new IllegalArgumentException("id must be legal block hash.");
        if (request.getIdOrNum().length() != Sha256Hash.LENGTH * 2) {
          throw  e;
        }
        try {
          ByteString id = ByteString.copyFrom(ByteArray.fromHexString(request.getIdOrNum()));
          if (id.size() == Sha256Hash.LENGTH) {
            num = new BlockId(Sha256Hash.wrap(id)).getNum();
            // quickly check
            if (num > head || num < 0) {
              throw  e;
            }
            block = getBlockById(id);
          } else {
            throw  e;
          }
        } catch (DecoderException ignored) {
          throw  e;
        }
      }
    } else {
      block = getNowBlock();
    }
    if (Objects.isNull(block) || block.getTransactionsList().isEmpty()
        || request.getDetail()) {
      return block;
    }
    return block.toBuilder().clearTransactions().build();
  }

  public PricesResponseMessage getMemoFeePrices() {
    PricesResponseMessage.Builder builder = PricesResponseMessage.newBuilder();
    try {
      builder.setPrices(chainBaseManager.getDynamicPropertiesStore().getMemoFeeHistory());
      return builder.build();
    } catch (Exception e) {
      logger.error("GetMemoFeePrices failed", e);
    }
    return null;
  }
}
