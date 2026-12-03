package org.tron.core.services.jsonrpc;

import com.google.common.base.Throwables;
import com.google.common.primitives.Longs;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.googlecode.jsonrpc4j.JsonRpcMethod;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.util.encoders.Hex;
import org.tron.api.GrpcAPI.AssetIssueList;
import org.tron.common.crypto.Hash;
import org.tron.common.math.StrictMathWrapper;
import org.tron.common.runtime.vm.DataWord;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.ByteUtil;
import org.tron.common.utils.DecodeUtil;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.StringUtil;
import org.tron.core.Wallet;
import org.tron.core.exception.jsonrpc.JsonRpcInvalidParamsException;
import org.tron.core.exception.jsonrpc.JsonRpcPrunedHistoryException;
import org.tron.protos.Protocol.Block;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.TransactionInfo;
import org.tron.protos.contract.AccountContract.AccountCreateContract;
import org.tron.protos.contract.AssetIssueContractOuterClass.AssetIssueContract;
import org.tron.protos.contract.AssetIssueContractOuterClass.AssetIssueContract.FrozenSupply;
import org.tron.protos.contract.AssetIssueContractOuterClass.ParticipateAssetIssueContract;
import org.tron.protos.contract.AssetIssueContractOuterClass.TransferAssetContract;
import org.tron.protos.contract.AssetIssueContractOuterClass.UnfreezeAssetContract;
import org.tron.protos.contract.BalanceContract.DelegateResourceContract;
import org.tron.protos.contract.BalanceContract.FreezeBalanceContract;
import org.tron.protos.contract.BalanceContract.TransferContract;
import org.tron.protos.contract.BalanceContract.UnDelegateResourceContract;
import org.tron.protos.contract.BalanceContract.UnfreezeBalanceContract;
import org.tron.protos.contract.ExchangeContract.ExchangeInjectContract;
import org.tron.protos.contract.ExchangeContract.ExchangeTransactionContract;
import org.tron.protos.contract.ExchangeContract.ExchangeWithdrawContract;
import org.tron.protos.contract.ShieldContract.ShieldedTransferContract;
import org.tron.protos.contract.SmartContractOuterClass.ClearABIContract;
import org.tron.protos.contract.SmartContractOuterClass.TriggerSmartContract;
import org.tron.protos.contract.SmartContractOuterClass.UpdateEnergyLimitContract;
import org.tron.protos.contract.SmartContractOuterClass.UpdateSettingContract;
import org.tron.protos.contract.VoteAssetContractOuterClass.VoteAssetContract;
import org.tron.protos.contract.WitnessContract.VoteWitnessContract;
import org.tron.protos.contract.WitnessContract.VoteWitnessContract.Vote;

@Slf4j(topic = "API")
public class JsonRpcApiUtil {

  public static final String EARLIEST_STR = "earliest";
  public static final String PENDING_STR = "pending";
  public static final String LATEST_STR = "latest";
  public static final String FINALIZED_STR = "finalized";
  public static final String SAFE_STR = "safe";
  public static final String TAG_PENDING_SUPPORT_ERROR = "TAG pending not supported";
  public static final String TAG_SAFE_SUPPORT_ERROR = "TAG safe not supported";
  public static final String BLOCK_NUM_ERROR = "invalid block number";
  public static final String PRUNED_HISTORY_ERROR = "Pruned history unavailable";
  public static final String TX_INDEX_ERROR = "invalid index value";

  private static final SecureRandom random = new SecureRandom();

  /** Returns the RPC names and Java aliases exposed by the API interface. */
  public static Set<String> collectMethodNames(Class<?> serviceInterface) {
    Set<String> names = new HashSet<>();
    for (Method method : serviceInterface.getMethods()) {
      JsonRpcMethod annotation = method.getAnnotation(JsonRpcMethod.class);
      if (annotation == null || !annotation.required()) {
        names.add(method.getName());
      }
      if (annotation != null) {
        names.add(annotation.value());
      }
    }
    return Collections.unmodifiableSet(names);
  }

  public static byte[] convertToTronAddress(byte[] address) {
    byte[] newAddress = new byte[21];
    byte[] temp = new byte[] {Wallet.getAddressPreFixByte()};
    System.arraycopy(temp, 0, newAddress, 0, temp.length);

    if (address.length <= 20) {
      int start = 20 - address.length;
      System.arraycopy(address, 0, newAddress, temp.length + start, address.length);
    } else {
      int start = address.length - 20;
      System.arraycopy(address, start, newAddress, temp.length, 20);
    }
    return newAddress;
  }

  public static String encode58Check(byte[] input) {
    if (input == null || input.length == 0) {
      return "";
    }
    return StringUtil.encode58Check(input);
  }

  public static String getMethodSign(String method) {
    byte[] selector = new byte[4];
    System.arraycopy(Hash.sha3(method.getBytes()), 0, selector, 0, 4);
    return Hex.toHexString(selector);
  }

  public static TriggerSmartContract triggerCallContract(byte[] address, byte[] contractAddress,
      long callValue, byte[] data, long tokenValue, String tokenId) {
    TriggerSmartContract.Builder builder = TriggerSmartContract.newBuilder();

    builder.setOwnerAddress(ByteString.copyFrom(address));
    builder.setContractAddress(ByteString.copyFrom(contractAddress));
    builder.setData(ByteString.copyFrom(data));
    builder.setCallValue(callValue);

    if (StringUtils.isNotEmpty(tokenId)) {
      builder.setCallTokenValue(tokenValue);
      builder.setTokenId(Long.parseLong(tokenId));
    }

    return builder.build();
  }

  public static String getBlockID(Block block) {
    long blockNum = block.getBlockHeader().getRawData().getNumber();
    byte[] blockHash = Sha256Hash.of(block.getBlockHeader().getRawData().toByteArray())
        .getByteString().toByteArray();
    byte[] numBytes = Longs.toByteArray(blockNum);
    byte[] hash = new byte[blockHash.length];
    System.arraycopy(numBytes, 0, hash, 0, 8);
    System.arraycopy(blockHash, 8, hash, 8, blockHash.length - 8);
    return "0x" + ByteArray.toHexString(hash);
  }

  public static byte[] getToAddress(Transaction transaction) {
    List<ByteString> toAddressList = getTo(transaction);
    if (!toAddressList.isEmpty()) {
      return toAddressList.get(0).toByteArray();
    } else {
      return new byte[0];
    }
  }

  public static List<ByteString> getTo(Transaction transaction) {
    Transaction.Contract contract = transaction.getRawData().getContract(0);
    List<ByteString> list = new ArrayList<>();
    try {
      Any contractParameter = contract.getParameter();
      switch (contract.getType()) {
        case AccountCreateContract:
          list.add(contractParameter.unpack(AccountCreateContract.class).getAccountAddress());
          break;
        case TransferContract:
          list.add(contractParameter.unpack(TransferContract.class).getToAddress());
          break;
        case TransferAssetContract:
          list.add(contractParameter.unpack(TransferAssetContract.class).getToAddress());
          break;
        case VoteAssetContract:
          list.addAll(contractParameter.unpack(VoteAssetContract.class).getVoteAddressList());
          break;
        case VoteWitnessContract:
          for (Vote vote : contractParameter.unpack(VoteWitnessContract.class).getVotesList()) {
            list.add(vote.getVoteAddress());
          }
          break;
        case ParticipateAssetIssueContract:
          list.add(contractParameter.unpack(ParticipateAssetIssueContract.class).getToAddress());
          break;
        case FreezeBalanceContract:
          ByteString receiverAddress = contractParameter.unpack(FreezeBalanceContract.class)
              .getReceiverAddress();
          if (!receiverAddress.isEmpty()) {
            list.add(receiverAddress);
          }
          break;
        case UnfreezeBalanceContract:
          receiverAddress = contractParameter.unpack(UnfreezeBalanceContract.class)
              .getReceiverAddress();
          if (!receiverAddress.isEmpty()) {
            list.add(receiverAddress);
          }
          break;
        case DelegateResourceContract:
          receiverAddress = contractParameter.unpack(DelegateResourceContract.class)
                  .getReceiverAddress();
          if (!receiverAddress.isEmpty()) {
            list.add(receiverAddress);
          }
          break;
        case UnDelegateResourceContract:
          receiverAddress = contractParameter.unpack(UnDelegateResourceContract.class)
                  .getReceiverAddress();
          if (!receiverAddress.isEmpty()) {
            list.add(receiverAddress);
          }
          break;
        case TriggerSmartContract:
          list.add(contractParameter.unpack(TriggerSmartContract.class).getContractAddress());
          break;
        case UpdateSettingContract:
          list.add(contractParameter.unpack(UpdateSettingContract.class).getContractAddress());
          break;
        case UpdateEnergyLimitContract:
          list.add(contractParameter.unpack(UpdateEnergyLimitContract.class).getContractAddress());
          break;
        case ClearABIContract:
          list.add(contractParameter.unpack(ClearABIContract.class).getContractAddress());
          break;
        case ShieldedTransferContract:
          ShieldedTransferContract shieldedTransferContract = contract.getParameter()
              .unpack(ShieldedTransferContract.class);
          if (!shieldedTransferContract.getTransparentToAddress().isEmpty()) {
            list.add(shieldedTransferContract.getTransparentToAddress());
          }
          break;
        default:
          break;
      }
      return list;
    } catch (Exception ex) {
      ex.printStackTrace();
    }
    return list;
  }

  public static String getTxID(Transaction transaction) {
    return ByteArray.toHexString(Sha256Hash.hash(transaction.getRawData().toByteArray()));
  }

  public static long getTransactionAmount(Transaction.Contract contract, String hash,
      Wallet wallet) {
    long amount = 0;
    try {
      switch (contract.getType()) {
        case UnfreezeBalanceContract:
        case WithdrawBalanceContract:
        case WithdrawExpireUnfreezeContract:
        case UnfreezeBalanceV2Contract:
        case CancelAllUnfreezeV2Contract:
          TransactionInfo transactionInfo = wallet
              .getTransactionInfoById(ByteString.copyFrom(ByteArray.fromHexString(hash)));
          amount = getAmountFromTransactionInfo(hash, contract.getType(), transactionInfo);
          break;
        default:
          amount = getTransactionAmount(contract, hash, null, wallet);
          break;
      }
    } catch (Exception e) {
      logger.error("Exception happens when get amount. Exception = [{}]",
          Throwables.getStackTraceAsString(e));
    }

    return amount;
  }

  public static long getTransactionAmount(Transaction.Contract contract, String hash,
                                          TransactionInfo transactionInfo, Wallet wallet) {
    long amount = 0;
    try {
      Any contractParameter = contract.getParameter();
      switch (contract.getType()) {
        case TransferContract:
          amount = contractParameter.unpack(TransferContract.class).getAmount();
          break;
        case TransferAssetContract:
          amount = contractParameter.unpack(TransferAssetContract.class).getAmount();
          break;
        case VoteWitnessContract:
          List<Vote> votesList = contractParameter.unpack(VoteWitnessContract.class).getVotesList();
          long voteNumber = 0L;
          for (Vote vote : votesList) {
            voteNumber += vote.getVoteCount();
          }
          amount = voteNumber;
          break;
        case WitnessCreateContract:
          amount = 9999_000_000L;
          break;
        case AssetIssueContract:
        case ExchangeCreateContract:
          amount = 1024_000_000L;
          break;
        case ParticipateAssetIssueContract:
          break;
        case FreezeBalanceContract:
          amount = contractParameter.unpack(FreezeBalanceContract.class).getFrozenBalance();
          break;
        case TriggerSmartContract:
          amount = contractParameter.unpack(TriggerSmartContract.class).getCallValue();
          break;
        case ExchangeInjectContract:
          amount = contractParameter.unpack(ExchangeInjectContract.class).getQuant();
          break;
        case ExchangeWithdrawContract:
          amount = contractParameter.unpack(ExchangeWithdrawContract.class).getQuant();
          break;
        case ExchangeTransactionContract:
          amount = contractParameter.unpack(ExchangeTransactionContract.class).getQuant();
          break;
        case AccountPermissionUpdateContract:
          amount = 100_000_000L;
          break;
        case ShieldedTransferContract:
          ShieldedTransferContract shieldedTransferContract = contract.getParameter()
              .unpack(ShieldedTransferContract.class);
          if (shieldedTransferContract.getFromAmount() > 0L) {
            amount = shieldedTransferContract.getFromAmount();
          } else if (shieldedTransferContract.getToAmount() > 0L) {
            amount = shieldedTransferContract.getToAmount();
          }
          break;
        case UnfreezeBalanceContract:
        case WithdrawBalanceContract:
        case WithdrawExpireUnfreezeContract:
        case UnfreezeBalanceV2Contract:
        case CancelAllUnfreezeV2Contract:
          amount = getAmountFromTransactionInfo(hash, contract.getType(), transactionInfo);
          break;
        case UnfreezeAssetContract:
          amount = getUnfreezeAssetAmount(contractParameter.unpack(UnfreezeAssetContract.class)
              .getOwnerAddress().toByteArray(), wallet);
          break;
        default:
      }
    } catch (Exception e) {
      logger.error("Exception happens when get amount. Exception = [{}]",
          Throwables.getStackTraceAsString(e));
    }
    return amount;
  }

  public static long getAmountFromTransactionInfo(String hash, ContractType contractType,
      TransactionInfo transactionInfo) {
    long amount = 0L;
    try {

      if (transactionInfo != null) {

        switch (contractType) {
          case UnfreezeBalanceContract:
          case UnfreezeBalanceV2Contract:
            amount = transactionInfo.getUnfreezeAmount();
            break;
          case WithdrawBalanceContract:
            amount = transactionInfo.getWithdrawAmount();
            break;
          case ExchangeInjectContract:
            amount = transactionInfo.getExchangeInjectAnotherAmount();
            break;
          case ExchangeWithdrawContract:
            amount = transactionInfo.getExchangeWithdrawAnotherAmount();
            break;
          case ExchangeTransactionContract:
            amount = transactionInfo.getExchangeReceivedAmount();
            break;
          case WithdrawExpireUnfreezeContract:
            amount = transactionInfo.getWithdrawExpireAmount();
            break;
          case CancelAllUnfreezeV2Contract:
            amount = transactionInfo.getCancelUnfreezeV2AmountMap().values()
                .stream().mapToLong(v -> v).sum();
            break;
          default:
            break;
        }
      } else {
        logger.warn("Can't find transaction {} ", hash);
      }
    } catch (Exception e) {
      logger.warn("Exception happens when get amount from transactionInfo. Exception = [{}]",
          Throwables.getStackTraceAsString(e));
    } catch (Throwable t) {
      t.printStackTrace();
    }
    return amount;
  }

  public static long getUnfreezeAssetAmount(byte[] addressBytes, Wallet wallet) {
    long amount = 0L;
    try {
      if (addressBytes == null) {
        return amount;
      }

      AssetIssueList assetIssueList = wallet
          .getAssetIssueByAccount(ByteString.copyFrom(addressBytes));
      if (assetIssueList != null) {
        if (assetIssueList.getAssetIssueCount() != 1) {
          return amount;
        } else {
          AssetIssueContract assetIssue = assetIssueList.getAssetIssue(0);
          for (FrozenSupply frozenSupply : assetIssue.getFrozenSupplyList()) {
            amount += frozenSupply.getFrozenAmount();
          }
        }
      }
    } catch (Exception e) {
      logger.warn("Exception happens when get token10 frozenAmount. Exception = [{}]",
          Throwables.getStackTraceAsString(e));
    }
    return amount;
  }

  /**
   * convert 40 or 42 hex string of address to byte array, compatible with "41"(T) ahead,
   * padding 0 ahead if length is odd.
   */
  public static byte[] addressCompatibleToByteArray(String hexAddress)
      throws JsonRpcInvalidParamsException {
    // ADDRESS_SIZE (42) is the hex length of a 21-byte address; +2 leaves room for the optional
    // "0x" prefix, so a 0x-prefixed 21-byte address (0x41..., 44 chars) is still accepted.
    if (hexAddress == null || hexAddress.length() > DecodeUtil.ADDRESS_SIZE + 2) {
      throw new JsonRpcInvalidParamsException("invalid address");
    }
    byte[] addressByte;
    try {
      addressByte = ByteArray.fromHexString(hexAddress);
      if (addressByte.length != DecodeUtil.ADDRESS_SIZE / 2
          && addressByte.length != DecodeUtil.ADDRESS_SIZE / 2 - 1) {
        throw new JsonRpcInvalidParamsException("invalid address");
      }

      if (addressByte.length == DecodeUtil.ADDRESS_SIZE / 2 - 1) {
        addressByte = ByteUtil.merge(new byte[] {DecodeUtil.addressPreFixByte}, addressByte);
      } else if (addressByte[0] != ByteArray.fromHexString(DecodeUtil.addressPreFixString)[0]) {
        // addressByte.length == DecodeUtil.ADDRESS_SIZE / 2
        throw new JsonRpcInvalidParamsException("invalid address");
      }
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException(e.getMessage());
    }
    return addressByte;
  }

  /** Matches a 32-byte hash hex string: optional 0x prefix + 64 hex chars (also caps length). */
  public static final String HASH_REGEX = "^(0x)?[0-9a-fA-F]{64}$";

  /**
   * Convert a hash hex string (optional 0x prefix) to a byte array, validating
   * format and length via {@link #HASH_REGEX} first.
   */
  public static byte[] hashToByteArray(String hash) throws JsonRpcInvalidParamsException {
    if (hash == null || !Pattern.matches(HASH_REGEX, hash)) {
      throw new JsonRpcInvalidParamsException("invalid hash value");
    }
    byte[] bHash;
    try {
      bHash = ByteArray.fromHexString(hash);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException(e.getMessage());
    }
    return bHash;
  }

  /**
   * Matches a 32-byte topic hex string: optional 0x prefix + 63 or 64 hex chars.
   */
  public static final String TOPIC_REGEX = "^(0x)?[0-9a-fA-F]{63,64}$";

  /**
   * Convert a topic hex string (optional 0x prefix, leading zero may be omitted) to a 32-byte
   * array, validating format and length via {@link #TOPIC_REGEX} first.
   */
  public static byte[] topicToByteArray(String hexTopic) throws JsonRpcInvalidParamsException {
    if (hexTopic == null || !Pattern.matches(TOPIC_REGEX, hexTopic)) {
      throw new JsonRpcInvalidParamsException("invalid topic: " + hexTopic);
    }
    try {
      return ByteArray.fromHexString(hexTopic);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException("invalid topic: " + hexTopic);
    }
  }

  /**
   * convert 40 hex string of address to byte array, padding 0 ahead if length is odd.
   */
  public static byte[] addressToByteArray(String hexAddress) throws JsonRpcInvalidParamsException {
    if (hexAddress == null) {
      throw new JsonRpcInvalidParamsException("address is null");
    } else if (hexAddress.length() > DecodeUtil.ADDRESS_SIZE) {
      throw new JsonRpcInvalidParamsException("invalid address: " + hexAddress);
    }
    byte[] addressByte;
    try {
      addressByte = ByteArray.fromHexString(hexAddress);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException("invalid address: " + hexAddress);
    }
    if (addressByte.length != DecodeUtil.ADDRESS_SIZE / 2 - 1) {
      throw new JsonRpcInvalidParamsException("invalid address: " + hexAddress);
    }
    return new DataWord(addressByte).getLast20Bytes();
  }

  public static boolean paramStringIsNull(String string) {
    return StringUtils.isEmpty(string) || string.equals("0x");
  }

  public static boolean paramQuantityIsNull(String quantity) {
    return StringUtils.isEmpty(quantity) || quantity.equals("0x0");
  }

  /**
   * Validation mode for {@link #requireValidHex}.
   */
  public enum HexMode {
    /**
     * Execution-apis BYTES schema: requires {@code 0x} prefix and
     * even total length; {@code ""} is accepted as empty bytes per
     * geth's {@code hexutil.Bytes.UnmarshalText}.
     */
    STRICT,
    /**
     * {@link ByteArray#fromHexString}'s lenient parsing: accepts bare
     * hex and odd-length input. Kept for backward compatibility.
     */
    LENIENT
  }

  /**
   * Throws if {@code value} is not parseable hex under the given
   * {@code mode}. {@code null} is treated as absent and returns
   * silently. {@code fieldName} is used only in error messages.
   */
  public static void requireValidHex(String fieldName, String value, HexMode mode)
      throws JsonRpcInvalidParamsException {
    if (value == null) {
      return;
    }
    if (mode == HexMode.STRICT) {
      if (value.isEmpty()) {
        return;
      }
      if (!value.startsWith("0x") || value.length() % 2 != 0) {
        throw new JsonRpcInvalidParamsException(
            "invalid hex string for \"" + fieldName + "\"");
      }
    }
    try {
      ByteArray.fromHexString(value);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException(
          "invalid hex string for \"" + fieldName + "\"");
    }
  }

  public static long parseQuantityValue(String value) throws JsonRpcInvalidParamsException {
    long callValue = 0L;

    if (StringUtils.isNotEmpty(value)) {
      try {
        callValue = ByteArray.jsonHexToLong(value);
      } catch (Exception e) {
        throw new JsonRpcInvalidParamsException("invalid param value: invalid hex number");
      }
    }
    // QUANTITY is unsigned; reject a signed ("0x-..") value instead of returning a negative.
    if (callValue < 0) {
      throw new JsonRpcInvalidParamsException("invalid param value: negative");
    }
    return callValue;
  }

  public static long getEnergyUsageTotal(Transaction transaction, Wallet wallet) {
    long energyUsageTotal = 0;

    byte[] txHash = Sha256Hash.hash(transaction.getRawData().toByteArray());
    TransactionInfo transactionInfo = wallet
        .getTransactionInfoById(ByteString.copyFrom(txHash));
    if (transactionInfo != null) {
      energyUsageTotal = transactionInfo.getReceipt().getEnergyUsageTotal();
    }

    return energyUsageTotal;
  }

  public static long getEnergyUsageTotal(List<TransactionInfo> transactionInfoList, int i,
      long blockNum) {
    long energyUsageTotal = 0;

    if (!transactionInfoList.isEmpty()) {
      try {
        energyUsageTotal = transactionInfoList.get(i).getReceipt().getEnergyUsageTotal();
      } catch (Exception e) {
        logger.warn(
            "getBlockResult cannot get energy from transactionInfo, block.num={}, error is {}",
            blockNum, e.getMessage());
      }
    }

    return energyUsageTotal;
  }

  public static int getTransactionIndex(String txId, List<Transaction> txList) {
    int transactionIndex = -1;
    Transaction transaction;

    for (int index = 0; index < txList.size(); index++) {
      transaction = txList.get(index);
      if (getTxID(transaction).equals(txId)) {
        transactionIndex = index;
        break;
      }
    }

    return transactionIndex;
  }

  public static long parseEnergyFee(long timestamp, String energyPriceHistory) {
    String[] priceList = energyPriceHistory.split(",");

    for (int i = priceList.length - 1; i >= 0; i--) {
      String[] priceArray = priceList[i].split(":");
      long time = Long.parseLong(priceArray[0]);
      long price = Long.parseLong(priceArray[1]);
      if (timestamp > time) {
        return price;
      }
    }

    return -1;
  }

  public static boolean isBlockTag(String tag) {
    return LATEST_STR.equalsIgnoreCase(tag)
        || EARLIEST_STR.equalsIgnoreCase(tag)
        || FINALIZED_STR.equalsIgnoreCase(tag)
        || PENDING_STR.equalsIgnoreCase(tag)
        || SAFE_STR.equalsIgnoreCase(tag);
  }

  /**
   * Parse a block tag (latest, earliest, finalized) to block number.
   *
   * <p>Note: for "latest", the returned block number may not yet be available in
   * blockStore or blockIndexStore due to write ordering. Callers that need the
   * actual block must handle the not-found case.</p>
   */
  public static long parseBlockTag(String tag, Wallet wallet)
      throws JsonRpcInvalidParamsException {
    if (LATEST_STR.equalsIgnoreCase(tag)) {
      return wallet.getHeadBlockNum();
    }
    if (EARLIEST_STR.equalsIgnoreCase(tag)) {
      return resolveEarliestBlockNum(wallet);
    }
    if (FINALIZED_STR.equalsIgnoreCase(tag)) {
      return wallet.getSolidBlockNum();
    }
    if (PENDING_STR.equalsIgnoreCase(tag)) {
      throw new JsonRpcInvalidParamsException(TAG_PENDING_SUPPORT_ERROR);
    }
    if (SAFE_STR.equalsIgnoreCase(tag)) {
      throw new JsonRpcInvalidParamsException(TAG_SAFE_SUPPORT_ERROR);
    }
    throw new JsonRpcInvalidParamsException(BLOCK_NUM_ERROR);
  }

  /**
   * Max allowed length for a JSON-RPC block number hex/decimal input.
   * API-level DoS guard: rejects pathological inputs before BigInteger parsing,
   * whose cost grows quadratically with length. A block number fits a signed long,
   * so the longest valid input is 19 chars (decimal Long.MAX_VALUE) or 18 (0x + 16
   * hex); 20 leaves a small margin.
   */
  private static final int MAX_BLOCK_NUM_HEX_LEN = 20;

  /**
   * Parse a JSON-RPC block number (hex "0x..." or decimal) into a long,
   * enforcing the {@link #MAX_BLOCK_NUM_HEX_LEN} length limit, rejecting
   * negative values, and rejecting values that overflow a signed 64-bit
   * block number.
   */
  public static long parseBlockNumber(String blockNum)
      throws JsonRpcInvalidParamsException {
    if (blockNum == null || blockNum.length() > MAX_BLOCK_NUM_HEX_LEN) {
      throw new JsonRpcInvalidParamsException(BLOCK_NUM_ERROR);
    }
    BigInteger value;
    try {
      value = ByteArray.hexToBigInteger(blockNum);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException(BLOCK_NUM_ERROR);
    }
    if (value.signum() < 0) {
      throw new JsonRpcInvalidParamsException(BLOCK_NUM_ERROR);
    }
    try {
      return value.longValueExact();
    } catch (ArithmeticException e) {
      throw new JsonRpcInvalidParamsException(BLOCK_NUM_ERROR);
    }
  }

  /**
   * Parse a block tag, or a 0x-prefixed hex block number.
   */
  public static long parseBlockNumber(String blockNumOrTag, Wallet wallet)
      throws JsonRpcInvalidParamsException {
    if (isBlockTag(blockNumOrTag)) {
      return parseBlockTag(blockNumOrTag, wallet);
    }
    if (blockNumOrTag == null || !blockNumOrTag.startsWith("0x")) {
      throw new JsonRpcInvalidParamsException("Incorrect hex syntax");
    }
    return parseBlockNumber(blockNumOrTag);
  }

  /**
   * The lowest block for which everything the node persists is available; what "earliest"
   * resolves to. On a LiteNode this is the
   * lowest receipt block when receipts are persisted, otherwise the lowest block (receipt endpoints
   * answer 4444 on such a node regardless of this value). On a FullNode it is genesis.
   */
  public static long resolveEarliestBlockNum(Wallet wallet) {
    if (!wallet.isLiteNode()) {
      return 0;
    }
    long lowestReceiptBlockNum = wallet.getLowestBlockNumOfReceiptStore();
    return lowestReceiptBlockNum == Long.MAX_VALUE
        ? wallet.getLowestBlockNum() : lowestReceiptBlockNum;
  }

  /**
   * Rejects a query for a block below the LiteNode pruning cutoff with error code 4444.
   * Raw primitive — no genesis exemption; callers own that semantics.
   */
  public static void checkPrunedBlockHistory(long blockNum, Wallet wallet)
      throws JsonRpcPrunedHistoryException {
    if (wallet.isLiteNode() && blockNum < wallet.getLowestBlockNum()) {
      throw new JsonRpcPrunedHistoryException(PRUNED_HISTORY_ERROR);
    }
  }

  /**
   * Receipt form of {@link #checkPrunedBlockHistory(long, Wallet)} for endpoints that read
   * receipts or logs; their lower bound is the lowest receipt block. Same raw-primitive
   * contract. Receipt persistence is a per-node switch independent of node type, so a node
   * that never persists receipts is rejected before the LiteNode gate.
   */
  public static void checkPrunedReceiptHistory(long blockNum, Wallet wallet)
      throws JsonRpcPrunedHistoryException {
    long lowestReceiptBlockNum = wallet.getLowestBlockNumOfReceiptStore();
    if (lowestReceiptBlockNum == Long.MAX_VALUE
        || (wallet.isLiteNode() && blockNum < lowestReceiptBlockNum)) {
      throw new JsonRpcPrunedHistoryException(PRUNED_HISTORY_ERROR);
    }
  }

  /**
   * Max hex digits of a 32-bit int (0x7FFFFFFF). A transaction index fits a signed int, so the
   * longest valid input is "0x" + 8 hex digits; the +2 in the guard covers the prefix.
   */
  private static final int MAX_TX_INDEX_HEX_LEN = 8;

  /**
   * Parse a 0x-prefixed hex transaction index at the JSON-RPC boundary.
   */
  public static int parseTxIndex(String index) throws JsonRpcInvalidParamsException {
    if (index == null || index.length() > MAX_TX_INDEX_HEX_LEN + 2) {
      throw new JsonRpcInvalidParamsException(TX_INDEX_ERROR);
    }
    try {
      return ByteArray.jsonHexToInt(index);
    } catch (Exception e) {
      throw new JsonRpcInvalidParamsException(TX_INDEX_ERROR);
    }
  }

  /**
   * Compute feeLimit = gas * energyFee with overflow protection. A gas value large enough to
   * overflow a signed 64-bit feeLimit is rejected as invalid-params instead of silently wrapping
   * to a bogus (possibly negative) value.
   */
  public static long calcFeeLimit(long gas, long energyFee) throws JsonRpcInvalidParamsException {
    try {
      return StrictMathWrapper.multiplyExact(gas, energyFee);
    } catch (ArithmeticException e) {
      throw new JsonRpcInvalidParamsException("invalid gas: fee limit overflow");
    }
  }

  public static String generateFilterId() {
    byte[] uid = new byte[16]; // 128 bits are converted to 16 bytes
    random.nextBytes(uid);
    return ByteArray.toHexString(uid);
  }
}
