package org.tron.core.services.http.servlets;

import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.tron.common.utils.Commons.decodeFromBase58Check;

import com.google.common.collect.ImmutableSet;
import com.google.protobuf.Any;
import com.google.protobuf.ByteString;
import com.google.protobuf.GeneratedMessageV3;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.ProtocolStringList;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.lang.reflect.Constructor;
import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.security.InvalidParameterException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.bouncycastle.util.encoders.DecoderException;
import org.bouncycastle.util.encoders.Hex;
import org.eclipse.jetty.http.BadMessageException;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.HttpStatus;
import org.eclipse.jetty.http.MimeTypes;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.eclipse.jetty.util.MultiMap;
import org.eclipse.jetty.util.StringUtil;
import org.eclipse.jetty.util.UrlEncoded;
import org.tron.api.GrpcAPI;
import org.tron.api.GrpcAPI.BlockList;
import org.tron.api.GrpcAPI.TransactionApprovedList;
import org.tron.api.GrpcAPI.TransactionExtention;
import org.tron.api.GrpcAPI.TransactionIdList;
import org.tron.api.GrpcAPI.TransactionSignWeight;
import org.tron.common.crypto.Hash;
import org.tron.common.parameter.CommonParameter;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.DecodeUtil;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.Constant;
import org.tron.core.actuator.ActuatorConstant;
import org.tron.core.actuator.TransactionFactory;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.config.args.Args;
import org.tron.core.db.TransactionTrace;
import org.tron.core.exception.BadItemException;
import org.tron.core.exception.ContractExeException;
import org.tron.core.exception.ContractSizeNotEqualToOneException;
import org.tron.core.exception.ContractValidateException;
import org.tron.core.exception.InvalidHttpParameterException;
import org.tron.core.exception.ItemNotFoundException;
import org.tron.core.exception.MaintenanceUnavailableException;
import org.tron.core.exception.NonUniqueObjectException;
import org.tron.core.exception.ZksnarkException;
import org.tron.core.services.http.servlets.JsonFormat.ParseException;
import org.tron.json.JSON;
import org.tron.json.JSONArray;
import org.tron.json.JSONException;
import org.tron.json.JSONObject;
import org.tron.protos.Protocol.Account;
import org.tron.protos.Protocol.Block;
import org.tron.protos.Protocol.Transaction;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.TransactionInfo;
import org.tron.protos.Protocol.TransactionInfo.Log;
import org.tron.protos.contract.SmartContractOuterClass.CreateSmartContract;


@Slf4j(topic = "API")
public class Util {

  private static final String INTERNAL_SERVER_ERROR = "internal server error";
  public static final String RATE_LIMITER_ERROR_MSG = "lack of computing resources";
  static final String INVALID_ADDRESS_MSG = "INVALID address";
  static final String UNSUPPORTED_CHARSET_MSG = "unsupported charset in Content-Type";

  public static final String EVENTS_DEPRECATED_MSG =
      "'events' field is deprecated and no longer supported";

  private static final Set<Class<?>> BUSINESS_ERROR_TYPES = ImmutableSet.of(
      ParseException.class,
      ContractValidateException.class,
      ContractSizeNotEqualToOneException.class,
      MaintenanceUnavailableException.class,
      InvalidHttpParameterException.class,
      NonUniqueObjectException.class,
      ItemNotFoundException.class,
      BadItemException.class,
      ZksnarkException.class,
      ContractExeException.class,
      IllegalArgumentException.class,
      IllegalStateException.class);

  public static final String PERMISSION_ID = "Permission_id";
  private static final String INVALID_PERMISSION_ID =
      "invalid " + PERMISSION_ID + ": expect a 32-bit integer";
  private static final int MAX_JSON_INTEGER_VALUE_LENGTH = 64;
  private static final String INVALID_JSON_BODY = "INVALID JSON body";
  private static final String INVALID_FORM_BODY = "INVALID form body";
  public static final String VISIBLE = "visible";
  public static final String INT64_AS_STRING_PARAM = "int64_as_string";
  public static final String TRANSACTION = "transaction";
  public static final String TRANSACTION_EXTENSION = "transactionExtension";
  public static final String VALUE = "value";
  public static final String CONTRACT_TYPE = "contractType";
  public static final String EXTRA_DATA = "extra_data";
  public static final String PARAMETER = "parameter";

  // Used for TVM http interfaces
  public static final String OWNER_ADDRESS = "owner_address";
  public static final String CONTRACT_ADDRESS = "contract_address";
  public static final String FUNCTION_SELECTOR = "function_selector";
  public static final String FUNCTION_PARAMETER = "parameter";
  public static final String CALL_DATA = "data";

  public static boolean hasMeaningfulEvents(ProtocolStringList events) {
    return events.stream().anyMatch(s -> !s.isEmpty());
  }

  public static void rejectIfEventsPresent(ProtocolStringList events) {
    if (hasMeaningfulEvents(events)) {
      logger.info(EVENTS_DEPRECATED_MSG);
      throw new IllegalArgumentException(EVENTS_DEPRECATED_MSG);
    }
  }

  public static void rejectIfEventsPresent(String[] eventsParams) {
    if (eventsParams != null) {
      for (String v : eventsParams) {
        if (v != null && !v.isEmpty()) {
          logger.info(EVENTS_DEPRECATED_MSG);
          throw new IllegalArgumentException(EVENTS_DEPRECATED_MSG);
        }
      }
    }
  }

  public static String printTransactionFee(String transactionFee) {
    JSONObject jsonObject = new JSONObject();
    JSONObject receipt = JSONObject.outboundParseObject(transactionFee);
    jsonObject.put("Receipt", receipt.get("receipt"));
    return jsonObject.toJSONString();
  }

  private static String printErrorMsg(String msg) {
    JSONObject jsonObject = new JSONObject();
    jsonObject.put("Error", msg);
    return jsonObject.toJSONString();
  }

  private static String clientMessage(Exception e) {
    if (e == null) {
      return INTERNAL_SERVER_ERROR;
    }
    Class<?> type = e.getClass();
    if (type == BadMessageException.class
        && ((BadMessageException) e).getCode() == HttpStatus.PAYLOAD_TOO_LARGE_413) {
      return bodySizeTooBigMessage();
    }
    if (type == UnsupportedEncodingException.class) {
      return UNSUPPORTED_CHARSET_MSG;
    }
    String message = e.getMessage();
    if (StringUtils.isBlank(message)) {
      return INTERNAL_SERVER_ERROR;
    }
    return BUSINESS_ERROR_TYPES.contains(type) ? message : INTERNAL_SERVER_ERROR;
  }

  public static String printBlockList(BlockList list, boolean selfType) {
    List<Block> blocks = list.getBlockList();
    JSONObject jsonObject = new JSONObject();
    JSONArray jsonArray = new JSONArray();
    blocks.stream().forEach(block -> jsonArray.add(printBlockToJSON(block, selfType)));
    jsonObject.put("block", jsonArray);

    return jsonObject.toJSONString();
  }

  public static String printBlock(Block block, boolean selfType) {
    return printBlockToJSON(block, selfType).toJSONString();
  }

  public static JSONObject printBlockToJSON(Block block, boolean selfType) {
    BlockCapsule blockCapsule = new BlockCapsule(block);
    String blockID = ByteArray.toHexString(blockCapsule.getBlockId().getBytes());
    JSONObject jsonObject = new JSONObject();
    jsonObject.put("blockID", blockID);
    jsonObject.put("block_header",
        JSONObject.outboundParseObject(JsonFormat.printToString(block.getBlockHeader(), selfType)));
    if (!blockCapsule.getTransactions().isEmpty()) {
      jsonObject.put("transactions",
          printTransactionListToJSON(blockCapsule.getTransactions(), selfType));
    }
    return jsonObject;
  }

  public static String printTransactionIdList(TransactionIdList list, boolean selfType) {
    JSONObject jsonObject = JSONObject.outboundParseObject(
        JsonFormat.printToString(list, selfType));

    return jsonObject.toJSONString();
  }

  public static JSONArray printTransactionListToJSON(List<TransactionCapsule> list,
      boolean selfType) {
    JSONArray transactions = new JSONArray();
    list.stream().forEach(transactionCapsule -> transactions
        .add(printTransactionToJSON(transactionCapsule.getInstance(), selfType)));
    return transactions;
  }

  public static String printTransaction(Transaction transaction, boolean selfType) {
    return printTransactionToJSON(transaction, selfType).toJSONString();
  }

  public static String printTransaction(Transaction transaction) {
    return printTransactionToJSON(transaction, true).toJSONString();
  }

  public static String printCreateTransaction(Transaction transaction, boolean selfType) {
    JSONObject jsonObject = printTransactionToJSON(transaction, selfType);
    jsonObject.put(VISIBLE, selfType);
    return jsonObject.toJSONString();
  }

  public static String printTransactionExtention(TransactionExtention transactionExtention,
      boolean selfType) {
    String string = JsonFormat.printToString(transactionExtention, selfType);
    JSONObject jsonObject = JSONObject.outboundParseObject(string);
    if (transactionExtention.getResult().getResult()) {
      JSONObject transactionObject = printTransactionToJSON(transactionExtention.getTransaction(),
          selfType);
      transactionObject.put(VISIBLE, selfType);
      jsonObject.put(TRANSACTION, transactionObject);
    }
    return jsonObject.toJSONString();
  }

  public static String printEstimateEnergyMessage(GrpcAPI.EstimateEnergyMessage message,
      boolean selfType) {
    return JsonFormat.printToString(message, selfType);
  }

  public static String printTransactionSignWeight(TransactionSignWeight transactionSignWeight,
      boolean selfType) {
    String string = JsonFormat.printToString(transactionSignWeight, selfType);
    JSONObject jsonObject = JSONObject.outboundParseObject(string);
    JSONObject jsonObjectExt = jsonObject.getJSONObject(TRANSACTION);
    if (jsonObjectExt != null) {
      jsonObjectExt.put(TRANSACTION,
          printTransactionToJSON(transactionSignWeight.getTransaction().getTransaction(),
              selfType));
      jsonObject.put(TRANSACTION, jsonObjectExt);
    }
    return jsonObject.toJSONString();
  }

  public static String printTransactionApprovedList(TransactionApprovedList transactionApprovedList,
      boolean selfType) {
    String string = JsonFormat.printToString(transactionApprovedList, selfType);
    JSONObject jsonObject = JSONObject.outboundParseObject(string);
    JSONObject jsonObjectExt = jsonObject.getJSONObject(TRANSACTION);
    if (jsonObjectExt != null) {
      jsonObjectExt.put(TRANSACTION,
          printTransactionToJSON(transactionApprovedList.getTransaction().getTransaction(),
              selfType));
      jsonObject.put(TRANSACTION, jsonObjectExt);
    }
    return jsonObject.toJSONString();
  }

  public static byte[] generateContractAddress(Transaction trx, byte[] ownerAddress) {
    // get tx hash
    byte[] txRawDataHash = Sha256Hash.of(trx.getRawData().toByteArray()).getBytes();

    // combine
    byte[] combined = new byte[txRawDataHash.length + ownerAddress.length];
    System.arraycopy(txRawDataHash, 0, combined, 0, txRawDataHash.length);
    System.arraycopy(ownerAddress, 0, combined, txRawDataHash.length, ownerAddress.length);

    return Hash.sha3omit12(combined);
  }

  public static JSONObject printTransactionToJSON(Transaction transaction, boolean selfType) {
    JSONObject jsonTransaction = JSONObject
        .outboundParseObject(JsonFormat.printToString(transaction, selfType));
    JSONArray contracts = new JSONArray();
    transaction.getRawData().getContractList().stream().forEach(contract -> {
      try {
        JSONObject contractJson = null;
        Any contractParameter = contract.getParameter();
        switch (contract.getType()) {
          case CreateSmartContract:
            CreateSmartContract deployContract = contractParameter
                .unpack(CreateSmartContract.class);
            contractJson = JSONObject
                .outboundParseObject(JsonFormat.printToString(deployContract, selfType));
            byte[] ownerAddress = deployContract.getOwnerAddress().toByteArray();
            byte[] contractAddress = generateContractAddress(transaction, ownerAddress);
            jsonTransaction.put(CONTRACT_ADDRESS, ByteArray.toHexString(contractAddress));
            break;
          default:
            Class clazz = TransactionFactory.getContract(contract.getType());
            if (clazz != null) {
              String parameterJson = JsonFormat.printToString(
                  contractParameter.unpack(clazz), selfType);
              contractJson = JSONObject.outboundParseObject(parameterJson);
            }
            break;
        }

        JSONObject parameter = new JSONObject();
        parameter.put(VALUE, contractJson);
        parameter.put("type_url", contract.getParameterOrBuilder().getTypeUrl());
        JSONObject jsonContract = new JSONObject();
        jsonContract.put(PARAMETER, parameter);
        jsonContract.put("type", contract.getType());
        if (contract.getPermissionId() > 0) {
          jsonContract.put(PERMISSION_ID, contract.getPermissionId());
        }
        contracts.add(jsonContract);
      } catch (InvalidProtocolBufferException e) {
        logger.debug("InvalidProtocolBufferException: {}", e.getMessage());
      }
    });

    JSONObject rawData = jsonTransaction.getJSONObject("raw_data");
    rawData.put("contract", contracts);
    String rawDataHex = ByteArray.toHexString(transaction.getRawData().toByteArray());
    jsonTransaction.put("raw_data_hex", rawDataHex);
    String txID = ByteArray.toHexString(Sha256Hash.hash(transaction.getRawData().toByteArray()));
    jsonTransaction.put("txID", txID);
    return jsonTransaction;
  }

  /**
   * Note: contracts that cannot be parsed are dropped, so the contracts of the returned
   * transaction may be empty, or more than one when a field-number key replaces raw_data.
   *
   * @throws ContractSizeNotEqualToOneException if raw_data.contract has more than one element
   * @throws ParseException if the transaction outside its contracts cannot be parsed
   */
  public static Transaction packTransaction(String strTransaction, boolean selfType)
      throws ContractSizeNotEqualToOneException, ParseException {
    JSONObject jsonTransaction = parseJsonBody(strTransaction);
    JSONObject rawData;
    JSONArray rawContractArray;
    try {
      rawData = jsonTransaction.getJSONObject("raw_data");
      if (rawData == null) {
        throw new InvalidHttpParameterException("Field 'raw_data' is missing");
      }
      rawContractArray = rawData.getJSONArray("contract");
      if (rawContractArray == null) {
        throw new InvalidHttpParameterException("Field 'contract' is missing");
      }
    } catch (JSONException e) {
      throw new InvalidHttpParameterException(
          e.getCause() == null ? e.getMessage() : INVALID_JSON_BODY, e);
    }
    JSONArray contracts = new JSONArray();
    if (rawContractArray.size() > 1) {
      throw new ContractSizeNotEqualToOneException(String.format(
          ActuatorConstant.CONTRACT_SIZE_NOT_EQUAL_TO_ONE, rawContractArray.size()));
    }

    String contractType = null;
    for (int i = 0; i < rawContractArray.size(); i++) {
      try {
        JSONObject contract = rawContractArray.getJSONObject(i);
        JSONObject parameter = contract.getJSONObject(PARAMETER);
        contractType = contract.getString("type");
        if (StringUtils.isEmpty(contractType)) {
          logger.debug("no type in the transaction, ignore");
          continue;
        }

        Any any = null;
        Class clazz = TransactionFactory.getContract(ContractType.valueOf(contractType));
        if (clazz != null) {
          Constructor<GeneratedMessageV3> constructor = clazz.getDeclaredConstructor();
          constructor.setAccessible(true);
          GeneratedMessageV3 generatedMessageV3 = constructor.newInstance();
          Message.Builder builder = generatedMessageV3.toBuilder();
          JsonFormat.merge(parameter.getJSONObject(VALUE).toJSONString(), builder, selfType);
          any = Any.pack(builder.build());
        }
        if (any != null) {
          String value = ByteArray.toHexString(any.getValue().toByteArray());
          parameter.put(VALUE, value);
          contract.put(PARAMETER, parameter);
          contracts.add(contract);
        }
      } catch (IllegalArgumentException e) {
        logger.debug("invalid contractType: {}", contractType);
      } catch (ParseException e) {
        logger.debug("ParseException: {}", e.getMessage());
      } catch (ClassCastException e) {
        logger.debug("ClassCastException: {}", e.getMessage());
      } catch (JSONException e) {
        logger.debug("JSONException: {}", e.getMessage());
      } catch (Exception e) {
        logger.debug("Skip invalid contract: {}", contractType, e);
      }
    }
    rawData.put("contract", contracts);
    jsonTransaction.put("raw_data", rawData);
    Transaction.Builder transactionBuilder = Transaction.newBuilder();
    JsonFormat.merge(jsonTransaction.toJSONString(), transactionBuilder, selfType);
    return transactionBuilder.build();
  }

  @Deprecated
  public static void checkBodySize(String body) {
    CommonParameter parameter = Args.getInstance();
    if (body.getBytes().length > parameter.getHttpMaxMessageSize()) {
      throw new InvalidHttpParameterException(bodySizeTooBigMessage());
    }
  }

  private static String bodySizeTooBigMessage() {
    return "body size is too big, the limit is " + Args.getInstance().getHttpMaxMessageSize();
  }

  public static boolean getVisible(final HttpServletRequest request) {
    boolean visible = false;
    if (StringUtil.isNotBlank(request.getParameter(VISIBLE))) {
      visible = Boolean.valueOf(request.getParameter(VISIBLE));
    }
    return visible;
  }

  public static boolean existVisible(final HttpServletRequest request) {
    return Objects.nonNull(request.getParameter(VISIBLE));
  }

  /**
   * Read int64_as_string from URL query parameter. Mirrors
   * {@link #getVisible(HttpServletRequest)}. The flag is honored only on GET requests
   * (read by {@link RateLimiterServlet#service}); POST requests do not support it
   * because that would require caching the request body to allow re-reading by
   * downstream servlets.
   */
  public static boolean getInt64AsString(final HttpServletRequest request) {
    boolean int64AsString = false;
    if (StringUtil.isNotBlank(request.getParameter(INT64_AS_STRING_PARAM))) {
      int64AsString = Boolean.valueOf(request.getParameter(INT64_AS_STRING_PARAM));
    }
    return int64AsString;
  }

  public static boolean getVisiblePost(final String input) {
    boolean visible = false;
    if (StringUtil.isNotBlank(input)) {
      JSONObject jsonObject = parseJsonBody(input);
      if (jsonObject.containsKey(VISIBLE)) {
        visible = Boolean.parseBoolean(jsonObject.getString(VISIBLE));
      }
    }

    return visible;
  }

  static JSONObject parseJsonBody(final String input) {
    JSONObject jsonObject;
    try {
      jsonObject = JSON.parseObject(input);
    } catch (JSONException e) {
      throw new InvalidHttpParameterException(INVALID_JSON_BODY, e);
    }
    if (jsonObject == null) {
      throw new InvalidHttpParameterException(INVALID_JSON_BODY);
    }
    return jsonObject;
  }

  public static String getContractType(final String input) {
    String contractType = null;
    JSONObject jsonObject = JSON.parseObject(input);
    if (jsonObject.containsKey(CONTRACT_TYPE)) {
      contractType = jsonObject.getString(CONTRACT_TYPE);
    }
    return contractType;
  }

  public static String getHexAddress(final String address) {
    if (address != null) {
      byte[] addressByte;
      try {
        addressByte = decodeFromBase58Check(address);
      } catch (IllegalArgumentException e) {
        throw new InvalidHttpParameterException(INVALID_ADDRESS_MSG, e);
      }
      return ByteArray.toHexString(addressByte);
    } else {
      return null;
    }
  }

  public static String getHexString(final String string) {
    return ByteArray.toHexString(ByteString.copyFromUtf8(string).toByteArray());
  }

  /**
   * Rejects a json value that cannot be a bounded-length number, before anything converts it. A
   * container is not a number and reaches the conversion as its full serialized form, so it has to
   * be turned away by type rather than by length. An absent value is left to the caller, which is
   * what distinguishes an optional key from a required one.
   *
   * @throws InvalidHttpParameterException if the value is not a number, or is longer than the bound
   */
  private static void checkJsonNumberValue(Object rawValue, String message) {
    if (rawValue == null) {
      return;
    }
    if (!(rawValue instanceof String || rawValue instanceof Number)
        || rawValue.toString().length() > MAX_JSON_INTEGER_VALUE_LENGTH) {
      throw new InvalidHttpParameterException(message);
    }
  }

  public static Transaction setTransactionPermissionId(JSONObject jsonObject,
      Transaction transaction) {
    if (!jsonObject.containsKey(PERMISSION_ID)) {
      return transaction;
    }
    Object rawValue = jsonObject.get(PERMISSION_ID);
    int permissionId;
    try {
      if (rawValue instanceof Integer) {
        permissionId = (Integer) rawValue;
      } else if (rawValue instanceof String) {
        permissionId = Integer.parseInt((String) rawValue);
      } else {
        throw new InvalidHttpParameterException(INVALID_PERMISSION_ID);
      }
    } catch (NumberFormatException e) {
      throw new InvalidHttpParameterException(INVALID_PERMISSION_ID, e);
    }
    return setTransactionPermissionId(permissionId, transaction);
  }

  public static Transaction setTransactionPermissionId(int permissionId, Transaction transaction) {
    if (permissionId > 0) {
      Transaction.raw.Builder raw = transaction.getRawData().toBuilder();
      Transaction.Contract.Builder contract = raw.getContract(0).toBuilder()
          .setPermissionId(permissionId);
      raw.clearContract();
      raw.addContract(contract);
      return transaction.toBuilder().setRawData(raw).build();
    }

    return transaction;
  }

  public static Transaction setTransactionExtraData(JSONObject jsonObject,
      Transaction transaction, boolean visible) {
    if (jsonObject.containsKey(EXTRA_DATA)) {
      String data = jsonObject.getString(EXTRA_DATA);
      return setTransactionExtraData(data, transaction, visible);
    }

    return transaction;
  }

  public static Transaction setTransactionExtraData(String data, Transaction transaction,
      boolean visible) {
    if (data.length() > 0) {
      Transaction.raw.Builder raw = transaction.getRawData().toBuilder();
      if (visible) {
        raw.setData(ByteString.copyFrom(data.getBytes()));
      } else {
        raw.setData(ByteString.copyFrom(ByteArray.fromHexString(data)));
      }
      return transaction.toBuilder().setRawData(raw).build();
    }

    return transaction;
  }

  public static boolean getVisibleOnlyForSign(JSONObject jsonObject) {
    boolean visible = false;
    if (jsonObject.containsKey(VISIBLE)) {
      visible = jsonObject.getBoolean(VISIBLE);
    } else if (jsonObject.getJSONObject(TRANSACTION).containsKey(VISIBLE)) {
      visible = jsonObject.getJSONObject(TRANSACTION).getBoolean(VISIBLE);
    }
    return visible;
  }

  public static String parseMethod(String methodSign, String input) {
    byte[] selector = new byte[4];
    System.arraycopy(Hash.sha3(methodSign.getBytes()), 0, selector, 0, 4);
    //System.out.println(methodSign + ":" + Hex.toHexString(selector));
    if (StringUtils.isEmpty(input)) {
      return Hex.toHexString(selector);
    }

    return Hex.toHexString(selector) + input;
  }

  public static long getJsonLongValue(final JSONObject jsonObject, final String key) {
    return getJsonLongValue(jsonObject, key, false);
  }

  public static long getJsonLongValue(JSONObject jsonObject, String key, boolean required) {
    String invalid = "invalid key [" + key + "]: expect a 64-bit integer";
    try {
      checkJsonNumberValue(jsonObject.get(key), invalid);
      BigDecimal bigDecimal = jsonObject.getBigDecimal(key);
      if (required && bigDecimal == null) {
        throw new InvalidHttpParameterException("key [" + key + "] does not exist");
      }
      return (bigDecimal == null) ? 0L : bigDecimal.longValueExact();
    } catch (NumberFormatException | ArithmeticException | JSONException e) {
      throw new InvalidHttpParameterException(invalid, e);
    }
  }

  public static String getMemo(byte[] memo) {
    int index = memo.length;
    for (; index > 0; --index) {
      if (memo[index - 1] != 0) {
        break;
      }
    }

    byte[] inputCheck = new byte[index];
    System.arraycopy(memo, 0, inputCheck, 0, index);
    return new String(inputCheck, Charset.forName("UTF-8"));
  }

  public static void processError(Exception e, HttpServletResponse response) {
    logger.debug("HTTP request failed", e);
    writeAuditedError(clientMessage(e), response);
  }

  // For handledType (exact class) onError returns the whole response body, bypassing
  // clientMessage, so it must return audited client texts only and must not throw.
  static <E extends Exception> void processError(Exception e, HttpServletResponse response,
      Class<E> handledType, Function<E, String> onError) {
    if (e == null || e.getClass() != handledType) {
      processError(e, response);
      return;
    }
    logger.debug("HTTP request failed", e);
    writeResponse(onError.apply(handledType.cast(e)), response);
  }

  // For catch blocks that cover server-side work only, so the failure stays visible at the
  // default log level. The processError entry points above keep debug because their callers also
  // cover request parsing, which an unauthenticated client can fail cheaply and repeatedly.
  static void processServerError(Exception e, HttpServletResponse response) {
    logger.error("HTTP request failed", e);
    writeAuditedError(clientMessage(e), response);
  }

  // Bypasses clientMessage: callers must pass audited fixed or pre-existing client texts only.
  static void writeAuditedError(String msg, HttpServletResponse response) {
    writeResponse(Util.printErrorMsg(msg), response);
  }

  private static void writeResponse(String body, HttpServletResponse response) {
    try {
      response.getWriter().println(body);
    } catch (IOException ioe) {
      logger.debug("Failed to write HTTP error response", ioe);
    }
  }

  public static String convertOutput(Account account) {
    if (account.getAssetIssuedID().isEmpty()) {
      return JsonFormat.printToString(account, false);
    } else {
      JSONObject accountJson = JSONObject.outboundParseObject(
          JsonFormat.printToString(account, false));
      String assetId = accountJson.get("asset_issued_ID").toString();
      accountJson.put("asset_issued_ID",
          ByteString.copyFrom(ByteArray.fromHexString(assetId)).toStringUtf8());
      return accountJson.toJSONString();
    }
  }

  public static void printAccount(Account reply, HttpServletResponse response, Boolean visible)
      throws java.io.IOException {
    if (reply != null) {
      if (visible) {
        response.getWriter().println(JsonFormat.printToString(reply, true));
      } else {
        response.getWriter().println(convertOutput(reply));
      }
    } else {
      response.getWriter().println("{}");
    }
  }

  /**
   * Returns the address the request carries. An address parameter that is missing or unusable,
   * and a json body that cannot be parsed, are reported as an InvalidHttpParameterException whose
   * message is a fixed text, so that the address-keyed endpoints and their solidity/PBFT mirrors
   * answer a given malformed request identically without each having to classify the failure.
   * Nothing derived from the request may go into that message. A query string or form body the
   * container itself cannot parse is not classified here and propagates unchanged.
   */
  public static byte[] getAddress(HttpServletRequest request) throws Exception {
    String addressParam = "address";
    String addressStr;
    try {
      addressStr = checkGetParam(request, addressParam);
    } catch (JSONException e) {
      throw new InvalidHttpParameterException(INVALID_JSON_BODY);
    }
    if (StringUtils.isBlank(addressStr)) {
      throw new InvalidHttpParameterException(INVALID_ADDRESS_MSG);
    }

    boolean isHex = StringUtils.startsWith(addressStr, Constant.ADD_PRE_FIX_STRING_MAINNET);
    // bound the hex input before decoding, mirroring the base58 length short-circuit
    if (isHex && addressStr.length() != DecodeUtil.ADDRESS_SIZE) {
      throw new InvalidHttpParameterException(INVALID_ADDRESS_MSG);
    }

    byte[] address;
    try {
      address = isHex ? Hex.decode(addressStr) : decodeFromBase58Check(addressStr);
    } catch (DecoderException | IllegalArgumentException exception) {
      // both decoders name the offending character and its offset, which is caller input
      throw new InvalidHttpParameterException(INVALID_ADDRESS_MSG);
    }
    // base58 is validated inside the decoder; hex used to be returned unchecked
    if (address == null || (isHex && !DecodeUtil.addressValid(address))) {
      throw new InvalidHttpParameterException(INVALID_ADDRESS_MSG);
    }
    return address;
  }

  private static String checkGetParam(HttpServletRequest request, String key) throws Exception {
    String method = request.getMethod();

    if (HttpMethod.GET.toString().toUpperCase(Locale.ROOT).equalsIgnoreCase(method)) {
      return request.getParameter(key);
    }
    if (HttpMethod.POST.toString().toUpperCase(Locale.ROOT).equals(method)) {
      String contentType = request.getContentType();
      if (StringUtils.isBlank(contentType)) {
        return null;
      }
      if (contentType.contains(MimeTypes.Type.FORM_ENCODED.asString())) {
        return request.getParameter(key);
      } else {
        String value = getRequestValue(request);
        if (StringUtils.isBlank(value)) {
          return null;
        }

        JSONObject jsonObject = JSON.parseObject(value);
        if (jsonObject != null) {
          return jsonObject.getString(key);
        }
        return null;
      }
    }
    return null;
  }

  public static String getRequestValue(HttpServletRequest request) throws IOException {
    BufferedReader reader = new BufferedReader(new InputStreamReader(request.getInputStream()));
    String line;
    StringBuilder sb = new StringBuilder();
    while ((line = reader.readLine()) != null) {
      sb.append(line);
    }
    return sb.toString();
  }

  public static List<Log> convertLogAddressToTronAddress(TransactionInfo transactionInfo) {
    List<Log> newLogList = new ArrayList<>();

    for (Log log : transactionInfo.getLogList()) {
      Log.Builder logBuilder = Log.newBuilder();
      logBuilder.setData(log.getData());
      logBuilder.addAllTopics(log.getTopicsList());

      byte[] oldAddress = log.getAddress().toByteArray();
      if (oldAddress.length == 0 || oldAddress.length > 20) {
        logBuilder.setAddress(log.getAddress());
      } else {
        byte[] newAddress = new byte[20];
        int start = 20 - oldAddress.length;
        System.arraycopy(oldAddress, 0, newAddress, start, oldAddress.length);
        logBuilder
            .setAddress(ByteString.copyFrom(TransactionTrace.convertToTronAddress(newAddress)));
      }

      newLogList.add(logBuilder.build());
    }

    return newLogList;
  }

  /**
   * Validate parameters for trigger constant and estimate energy
   * - Rule-1: owner address must be set
   * - Rule-2: either contract address is set or call data is set
   * - Rule-3: if try to deploy, function selector and call data can not be both set
   * @param contract parameters in json format
   * @throws InvalidParameterException if validation is not passed, this kind of exception is thrown
   */
  public static void validateParameter(String contract) throws InvalidParameterException {
    JSONObject jsonObject = JSONObject.parseObject(contract);
    if (StringUtils.isEmpty(jsonObject.getString(OWNER_ADDRESS))) {
      throw new InvalidParameterException(OWNER_ADDRESS + " isn't set.");
    }
    if (StringUtils.isEmpty(jsonObject.getString(CONTRACT_ADDRESS))
        && StringUtils.isEmpty(jsonObject.getString(CALL_DATA))) {
      throw new InvalidParameterException("At least one of "
          + CONTRACT_ADDRESS + " and " + CALL_DATA + " must be set.");
    }
    if (StringUtils.isEmpty(jsonObject.getString(CONTRACT_ADDRESS))
        && !StringUtils.isEmpty(jsonObject.getString(FUNCTION_SELECTOR))
        && !StringUtils.isEmpty(jsonObject.getString(CALL_DATA))) {
      throw new InvalidParameterException("While trying to deploy, "
          + FUNCTION_SELECTOR + " and " + CALL_DATA + " can not be both set.");
    }
  }

  public static String getJsonString(String str) throws ParseException {
    if (StringUtils.isEmpty(str)) {
      return EMPTY;
    }
    if (isValidJson(str)) {
      return str;
    }
    checkFormPairs(str);
    MultiMap<String> params = new MultiMap<>();
    try {
      UrlEncoded.decodeUtf8To(str, params);
    } catch (IllegalArgumentException e) {
      throw new InvalidHttpParameterException(INVALID_FORM_BODY, e);
    }
    JSONObject json = new JSONObject();
    for (Map.Entry<String, List<String>> entry : params.entrySet()) {
      String key = entry.getKey();
      List<String> values = entry.getValue();
      if (values.size() == 1) {
        json.put(key, values.get(0));
      } else {
        json.put(key, values);
      }
    }
    return json.toString();
  }

  private static void checkFormPairs(String form) throws ParseException {
    int max = ContextHandler.DEFAULT_MAX_FORM_KEYS;
    int pairs = 1;
    for (int i = 0; i < form.length(); i++) {
      if (form.charAt(i) == '&' && ++pairs > max) {
        throw new ParseException("form has too many parameters, the limit is " + max);
      }
    }
  }

  public static boolean isValidJson(String json) {
    try {
      JSON.parse(json);
      return true;
    } catch (Exception e) {
      return false;
    }
  }
}
