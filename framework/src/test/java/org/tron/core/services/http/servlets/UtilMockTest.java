package org.tron.core.services.http.servlets;

import com.google.protobuf.ByteString;
import com.google.protobuf.Descriptors;
import java.security.InvalidParameterException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import org.apache.commons.lang3.StringUtils;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.junit.After;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.tron.api.GrpcAPI;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.exception.InvalidHttpParameterException;
import org.tron.json.JSONArray;
import org.tron.json.JSONObject;
import org.tron.p2p.utils.ByteArray;
import org.tron.protos.Protocol;
import org.tron.protos.contract.BalanceContract;
import org.tron.protos.contract.SmartContractOuterClass;

public class UtilMockTest  {
  @After
  public void  clearMocks() {
    Mockito.framework().clearInlineMocks();
  }


  @Test
  public void testPrintTransactionFee() {
    Protocol.ResourceReceipt resourceReceipt = Protocol.ResourceReceipt.newBuilder()
        .build();
    Protocol.TransactionInfo result  = Protocol.TransactionInfo.newBuilder()
        .setReceipt(resourceReceipt)
        .build();
    String transactionFee = JsonFormat.printToString(result, true);
    String out = Util.printTransactionFee(transactionFee);
    Assert.assertNotNull(out);
  }

  @Test
  public void testPrintBlockList() {
    BlockCapsule blockCapsule1 = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
    BlockCapsule blockCapsule2 = new BlockCapsule(2, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
    GrpcAPI.BlockList list = GrpcAPI.BlockList.newBuilder()
        .addBlock(blockCapsule1.getInstance())
        .addBlock(blockCapsule2.getInstance())
        .build();
    String out = Util.printBlockList(list, true);
    Assert.assertNotNull(out);

    JSONObject json = JSONObject.parseObject(out);
    Assert.assertTrue(json.containsKey("block"));
    JSONArray blockArray = json.getJSONArray("block");
    Assert.assertEquals(2, blockArray.size());

    // verify each block has correct structure
    for (int i = 0; i < blockArray.size(); i++) {
      JSONObject blockJson = blockArray.getJSONObject(i);
      Assert.assertTrue(blockJson.containsKey("blockID"));
      Assert.assertTrue(blockJson.containsKey("block_header"));
      Assert.assertFalse(blockJson.getString("blockID").isEmpty());
      JSONObject blockHeader = blockJson.getJSONObject("block_header");
      Assert.assertNotNull(blockHeader);
      Assert.assertTrue(blockHeader.containsKey("raw_data"));
    }
  }

  @Test
  public void testPrintBlockToJSONEmptyTransactions() {
    BlockCapsule blockCapsule = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
    JSONObject json = Util.printBlockToJSON(blockCapsule.getInstance(), true);
    Assert.assertTrue(json.containsKey("blockID"));
    Assert.assertTrue(json.containsKey("block_header"));
    Assert.assertFalse(json.containsKey("transactions"));
    Assert.assertFalse(json.getString("blockID").isEmpty());
    JSONObject blockHeader = json.getJSONObject("block_header");
    Assert.assertNotNull(blockHeader);
    Assert.assertTrue(blockHeader.containsKey("raw_data"));
  }

  @Test
  public void testPrintBlockToJSONWithTransactions() {
    // Structural invariants must hold under either visible flag; the flag-driven
    // encoding difference is covered by testPrintBlockToJSONVisibleFlagAffectsAddressEncoding.
    for (boolean visible : new boolean[]{true, false}) {
      BlockCapsule blockCapsule = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
          System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
      blockCapsule.addTransaction(getTransactionCapsuleExample());

      JSONObject json = Util.printBlockToJSON(blockCapsule.getInstance(), visible);

      String msg = "visible=" + visible;
      Assert.assertTrue(msg, json.containsKey("blockID"));
      Assert.assertTrue(msg, json.containsKey("block_header"));
      Assert.assertTrue(msg, json.containsKey("transactions"));
      Assert.assertFalse(msg, json.getString("blockID").isEmpty());
      JSONObject blockHeader = json.getJSONObject("block_header");
      Assert.assertNotNull(msg, blockHeader);
      Assert.assertTrue(msg, blockHeader.containsKey("raw_data"));

      JSONArray txArray = json.getJSONArray("transactions");
      Assert.assertEquals(msg, 1, txArray.size());
      JSONObject txJson = txArray.getJSONObject(0);
      Assert.assertTrue(msg, txJson.containsKey("txID"));
      Assert.assertTrue(msg, txJson.containsKey("raw_data"));
    }
  }

  @Test
  public void testPrintBlockToJSONVisibleFlagAffectsAddressEncoding() {
    // Pins the optimized printBlockToJSON against the prior behavior: the
    // visible flag must still thread through to JsonFormat so address-bearing
    // fields switch encoding while byte-identity fields stay stable.
    ByteString witnessAddress = ByteString.copyFrom(
        ByteArray.fromHexString("41548794500882809695a8a687866e76d4271a1abc"));
    BlockCapsule blockCapsule = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), witnessAddress);

    JSONObject visible = Util.printBlockToJSON(blockCapsule.getInstance(), true);
    JSONObject hidden = Util.printBlockToJSON(blockCapsule.getInstance(), false);

    // blockID is derived from raw bytes; identical under either flag.
    Assert.assertEquals(visible.getString("blockID"), hidden.getString("blockID"));

    // Overall block_header must differ because witness_address is re-encoded.
    String headerVisible = visible.getJSONObject("block_header").toJSONString();
    String headerHidden = hidden.getJSONObject("block_header").toJSONString();
    Assert.assertNotEquals(headerVisible, headerHidden);

    // visible=true renders a mainnet address as Base58 starting with 'T'.
    String witnessVisible = visible.getJSONObject("block_header")
        .getJSONObject("raw_data").getString("witness_address");
    Assert.assertNotNull(witnessVisible);
    Assert.assertTrue("visible=true witness_address should be Base58 ('T...'), got: "
        + witnessVisible, witnessVisible.startsWith("T"));

    // visible=false keeps witness_address in raw (non-Base58) form.
    String witnessHidden = hidden.getJSONObject("block_header")
        .getJSONObject("raw_data").getString("witness_address");
    Assert.assertNotNull(witnessHidden);
    Assert.assertNotEquals(witnessVisible, witnessHidden);
  }

  @Test
  public void testPrintBlockToJSONTransactionsKeyMatchesLegacyImpl() {
    // Legacy impl produced JSON via JsonFormat.printToString(block, selfType),
    // which omits repeated fields when empty. New impl mirrors that with an
    // explicit isEmpty() guard. Pin parity using JsonFormat output as ground
    // truth so a future refactor can't quietly start emitting "transactions": []
    // (or stop emitting the key when non-empty).
    BlockCapsule empty = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
    assertTransactionsKeyMatchesLegacy(empty.getInstance(), false);

    BlockCapsule nonEmpty = new BlockCapsule(1, Sha256Hash.ZERO_HASH,
        System.currentTimeMillis(), Sha256Hash.ZERO_HASH.getByteString());
    nonEmpty.addTransaction(getTransactionCapsuleExample());
    assertTransactionsKeyMatchesLegacy(nonEmpty.getInstance(), true);
  }

  private static void assertTransactionsKeyMatchesLegacy(Protocol.Block block,
      boolean expectTransactionsKey) {
    JSONObject legacy = JSONObject.parseObject(JsonFormat.printToString(block, true));
    Assert.assertEquals("legacy JsonFormat parity broken — proto behavior changed?",
        expectTransactionsKey, legacy.containsKey("transactions"));

    JSONObject actual = Util.printBlockToJSON(block, true);
    Assert.assertEquals("new impl diverged from legacy on 'transactions' key presence",
        expectTransactionsKey, actual.containsKey("transactions"));
  }

  @Test
  public void testPrintBlockToJSONCoversAllProtoTopLevelFields() {
    // Guards against proto field drift: the old impl delegated to JsonFormat on
    // the whole Block message, so any new top-level Block field appeared
    // automatically. The new impl hand-assembles the JSON, so a future proto
    // field would be silently dropped. Reflect over Block's descriptor and
    // assert every declared top-level field is handled.
    Map<String, String> protoFieldToJsonKey = new HashMap<>();
    protoFieldToJsonKey.put("block_header", "block_header");
    // "transactions" is present only when non-empty; parity verified in
    // testPrintBlockToJSONTransactionsKeyMatchesLegacyImpl.
    protoFieldToJsonKey.put("transactions", "transactions");

    for (Descriptors.FieldDescriptor f : Protocol.Block.getDescriptor().getFields()) {
      Assert.assertTrue(
          "Block proto field '" + f.getName() + "' is not handled by printBlockToJSON. "
              + "If you added a new top-level field, extend printBlockToJSON and this test.",
          protoFieldToJsonKey.containsKey(f.getName()));
    }
  }

  private TransactionCapsule getTransactionCapsuleExample() {
    final String OWNER_ADDRESS = "41548794500882809695a8a687866e76d4271a1abc";
    final String RECEIVER_ADDRESS = "41abd4b9367799eaa3197fecb144eb71de1e049150";
    BalanceContract.TransferContract.Builder builder2 =
        BalanceContract.TransferContract.newBuilder()
            .setOwnerAddress(
                ByteString.copyFrom(ByteArray.fromHexString(OWNER_ADDRESS)))
            .setToAddress(
                ByteString.copyFrom(ByteArray.fromHexString(RECEIVER_ADDRESS)));
    return new TransactionCapsule(builder2.build(),
        Protocol.Transaction.Contract.ContractType.TransferContract);
  }

  @Test
  public void testPrintTransactionSignWeight() {
    TransactionCapsule transactionCapsule = getTransactionCapsuleExample();
    GrpcAPI.TransactionExtention transactionExtention =
        GrpcAPI.TransactionExtention.newBuilder()
            .setTransaction(transactionCapsule.getInstance())
            .build();
    GrpcAPI.TransactionSignWeight txSignWeight =
        GrpcAPI.TransactionSignWeight.newBuilder()
            .setTransaction(transactionExtention)
            .build();

    String out = Util.printTransactionSignWeight(txSignWeight, true);
    Assert.assertNotNull(out);
  }

  @Test
  public void testPrintTransactionApprovedList() {
    TransactionCapsule transactionCapsule = getTransactionCapsuleExample();
    GrpcAPI.TransactionExtention transactionExtention =
        GrpcAPI.TransactionExtention.newBuilder()
            .setTransaction(transactionCapsule.getInstance())
            .build();
    GrpcAPI.TransactionApprovedList transactionApprovedList =
        GrpcAPI.TransactionApprovedList.newBuilder()
            .setTransaction(transactionExtention)
            .build();
    String out = Util.printTransactionApprovedList(
        transactionApprovedList, true);
    Assert.assertNotNull(out);
  }

  @Test
  public void testGenerateContractAddress() {
    final String OWNER_ADDRESS = "41548794500882809695a8a687866e76d4271a1abc";
    TransactionCapsule transactionCapsule = getTransactionCapsuleExample();
    byte[] out = Util.generateContractAddress(
        transactionCapsule.getInstance(), OWNER_ADDRESS.getBytes());
    Assert.assertNotNull(out);
  }

  @Test
  public void testPrintTransactionToJSON() {
    final String OWNER_ADDRESS = "41548794500882809695a8a687866e76d4271a1abc";
    SmartContractOuterClass.CreateSmartContract.Builder builder2 =
        SmartContractOuterClass.CreateSmartContract.newBuilder()
            .setOwnerAddress(
                ByteString.copyFrom(ByteArray.fromHexString(OWNER_ADDRESS)));
    TransactionCapsule transactionCapsule = new TransactionCapsule(builder2.build(),
        Protocol.Transaction.Contract.ContractType.CreateSmartContract);

    JSONObject out = Util.printTransactionToJSON(
        transactionCapsule.getInstance(), true);
    Assert.assertNotNull(out);
  }

  @Test
  public void testGetContractType() {
    String out = Util.getContractType("{\"contractType\":\"123\"}\n");
    Assert.assertEquals("123", out);
  }

  @Test
  public void testGetHexAddress() {
    String out = Util.getHexAddress("TBxSocpujP6UGKV5ydXNVTDQz7fAgdmoaB");
    Assert.assertNotNull(out);

    Assert.assertNull(Util.getHexAddress(null));

    InvalidHttpParameterException e = Assert.assertThrows(InvalidHttpParameterException.class,
        () -> Util.getHexAddress("TBxSocpujP6UGKV5ydXNVTDQz7fAgdmoa0"));
    Assert.assertEquals(Util.INVALID_ADDRESS_MSG, e.getMessage());
  }

  @Test
  public void testGetVisiblePost() {
    Assert.assertFalse(Util.getVisiblePost(null));
    Assert.assertFalse(Util.getVisiblePost(" "));
    Assert.assertFalse(Util.getVisiblePost("{\"value\":\"74657374\"}"));
    Assert.assertTrue(Util.getVisiblePost("{\"visible\":true}"));

    String[] malformed = {"{\"value\":", "{\"a\":1}}", "[1]", "1", "null", "abc"};
    for (String body : malformed) {
      InvalidHttpParameterException e = Assert.assertThrows(body,
          InvalidHttpParameterException.class, () -> Util.getVisiblePost(body));
      Assert.assertEquals(body, "INVALID JSON body", e.getMessage());
    }
  }

  @Test
  public void testParseJsonBody() {
    Assert.assertEquals("41", Util.parseJsonBody("{\"transaction\":\"41\"}")
        .getString("transaction"));

    String[] malformed = {null, "", " ", "null", "{\"transaction\":", "[1]", "abc"};
    for (String body : malformed) {
      InvalidHttpParameterException e = Assert.assertThrows(String.valueOf(body),
          InvalidHttpParameterException.class, () -> Util.parseJsonBody(body));
      Assert.assertEquals(String.valueOf(body), "INVALID JSON body", e.getMessage());
    }
  }

  @Test
  public void testPackTransactionReportsMisshapedRawData() {
    String[][] cases = {
        {"{\"raw_data\":5}", "Field 'raw_data' is not an object"},
        {"{\"raw_data\":[]}", "Field 'raw_data' is not an object"},
        {"{\"raw_data\":{\"contract\":{}}}", "Field 'contract' is not an array"},
        {"{\"raw_data\":{\"contract\":1}}", "Field 'contract' is not an array"},
        {"{\"raw_data\":\"[1]\"}", "can not cast to JSONObject."},
        {"{\"raw_data\":{\"contract\":\"{}\"}}", "Expected JSON array but got: OBJECT"},
        {"{\"raw_data\":\"{\"}", "INVALID JSON body"},
        {"{\"raw_data\":{\"contract\":\"[\"}}", "INVALID JSON body"},
        {"", "INVALID JSON body"},
        {" ", "INVALID JSON body"},
        {"null", "INVALID JSON body"},
        {"[1]", "INVALID JSON body"},
        {"{}", "Field 'raw_data' is missing"},
        {"{\"raw_data\":null}", "Field 'raw_data' is missing"},
        {"{\"raw_data\":{}}", "Field 'contract' is missing"},
        {"{\"raw_data\":{\"contract\":null}}", "Field 'contract' is missing"}
    };
    for (String[] c : cases) {
      InvalidHttpParameterException e = Assert.assertThrows(c[0],
          InvalidHttpParameterException.class, () -> Util.packTransaction(c[0], false));
      Assert.assertEquals(c[0], c[1], e.getMessage());
    }
  }

  @Test
  public void testSetTransactionPermissionId() {
    TransactionCapsule transactionCapsule = getTransactionCapsuleExample();
    Protocol.Transaction out = Util.setTransactionPermissionId(
        123, transactionCapsule.getInstance());
    Assert.assertNotNull(out);
  }

  @Test
  public void testSetTransactionExtraData() {
    TransactionCapsule transactionCapsule = getTransactionCapsuleExample();
    JSONObject jsonObject = JSONObject.parseObject("{\"extra_data\":\"test\"}");
    Protocol.Transaction out = Util.setTransactionExtraData(jsonObject,
        transactionCapsule.getInstance(), true);
    Assert.assertNotNull(out);
  }

  @Test
  public void testConvertOutput() {
    Protocol.Account account = Protocol.Account.newBuilder().build();
    String out = Util.convertOutput(account);
    Assert.assertNotNull(out);

    account = Protocol.Account.newBuilder()
        .setAssetIssuedID(ByteString.copyFrom("asset_issued_ID".getBytes()))
        .build();
    out = Util.convertOutput(account);
    Assert.assertNotNull(out);
  }

  @Test
  public void testConvertLogAddressToTronAddress() {
    List<Protocol.TransactionInfo.Log> logs = new ArrayList<>();
    logs.add(Protocol.TransactionInfo.Log.newBuilder()
        .setAddress(ByteString.copyFrom("address".getBytes()))
        .setData(ByteString.copyFrom("data".getBytes()))
        .addTopics(ByteString.copyFrom("topic".getBytes()))
        .build());

    Protocol.TransactionInfo.Builder builder = Protocol.TransactionInfo.newBuilder()
        .addAllLog(logs);
    List<Protocol.TransactionInfo.Log>  logList =
        Util.convertLogAddressToTronAddress(builder.build());
    Assert.assertEquals(1, logList.size());
    Assert.assertArrayEquals(
        ByteArray.fromHexString("410000000000000000000000000061646472657373"),
        logList.get(0).getAddress().toByteArray());
    Assert.assertEquals(logs.get(0).getData(), logList.get(0).getData());
    Assert.assertEquals(logs.get(0).getTopicsList(), logList.get(0).getTopicsList());
  }

  @Test
  public void testValidateParameter() {
    String contract = "{\"address\":\"owner_address\"}";
    Assert.assertThrows(
        InvalidParameterException.class,
        () -> {
          Util.validateParameter(contract);
        }
    );
    String contract1 =
        "{\"owner_address\":\"owner_address\","
            + " \"contract_address1\":\"contract_address\", \"data1\":\"data\"}";
    Assert.assertThrows(
        InvalidParameterException.class,
        () -> {
          Util.validateParameter(contract1);
        }
    );
    String contract2 =
        "{\"owner_address\":\"owner_address\", "
            + "\"function_selector\":\"function_selector\", \"data\":\"data\"}";
    Assert.assertThrows(
        InvalidParameterException.class,
        () -> {
          Util.validateParameter(contract2);
        }
    );
  }

  @Test
  public void testGetJsonString() throws Exception {
    String str = "";
    String ret = Util.getJsonString(str);
    Assert.assertTrue(StringUtils.isEmpty(ret));

    String str1 = "{\"owner_address\":\"owner_address\"}";
    String ret1 = Util.getJsonString(str1);
    Assert.assertTrue(str1.equals(ret1));

    String str2 = "owner_address=owner_address&contract_address=contract_address";
    String ret2 = Util.getJsonString(str2);
    String expect =
        "{\"owner_address\":\"owner_address\","
            + "\"contract_address\":\"contract_address\"}";
    Assert.assertEquals(expect, ret2);
  }

  @Test
  public void testGetJsonStringReportsBadFormEncodingWithFixedText() {
    String[] forms = {"a=%zz", "a=%zz&b=1", "a=%FF", "a=%"};
    for (String form : forms) {
      InvalidHttpParameterException e = Assert.assertThrows(form,
          InvalidHttpParameterException.class, () -> Util.getJsonString(form));
      Assert.assertEquals(form, "INVALID form body", e.getMessage());
    }
  }

  private static String buildForm(int n, boolean distinct) {
    StringJoiner joiner = new StringJoiner("&");
    for (int i = 0; i < n; i++) {
      joiner.add((distinct ? "k" + i : "k") + "=v");
    }
    return joiner.toString();
  }

  private static void assertRejectsTooManyFormPairs(boolean distinct) {
    JsonFormat.ParseException e = Assert.assertThrows(JsonFormat.ParseException.class,
        () -> Util.getJsonString(buildForm(ContextHandler.DEFAULT_MAX_FORM_KEYS + 1, distinct)));
    Assert.assertEquals("form has too many parameters, the limit is "
        + ContextHandler.DEFAULT_MAX_FORM_KEYS, e.getMessage());
  }

  @Test
  public void testGetJsonStringRejectsTooManyDistinctKeys() {
    assertRejectsTooManyFormPairs(true);
  }

  @Test
  public void testGetJsonStringRejectsTooManyDuplicateKeys() {
    assertRejectsTooManyFormPairs(false);
  }

  @Test
  public void testGetJsonStringAcceptsMaxKeys() throws Exception {
    int max = ContextHandler.DEFAULT_MAX_FORM_KEYS;
    String ret = Util.getJsonString(buildForm(max, true));
    Assert.assertTrue(ret.contains("\"k0\":\"v\""));
    Assert.assertTrue(ret.contains("\"k" + (max - 1) + "\":\"v\""));
  }

  @Test
  public void testGetJsonStringKeepsJsonWithManyAmpersands() throws Exception {
    String json = "{\"k\":\"" + StringUtils.repeat('&', ContextHandler.DEFAULT_MAX_FORM_KEYS + 1)
        + "\"}";
    Assert.assertEquals(json, Util.getJsonString(json));
  }

}
