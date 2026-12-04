package org.tron.core.services.jsonrpc;

import com.google.protobuf.ByteString;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;
import org.tron.api.GrpcAPI.TransactionInfoList;
import org.tron.common.BaseTest;
import org.tron.common.TestConstants;
import org.tron.common.utils.ByteArray;
import org.tron.core.Wallet;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.TransactionCapsule;
import org.tron.core.config.args.Args;
import org.tron.core.services.jsonrpc.types.BlockResult;
import org.tron.core.services.jsonrpc.types.TransactionResult;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.Transaction.Contract.ContractType;
import org.tron.protos.Protocol.TransactionInfo;
import org.tron.protos.contract.BalanceContract.UnfreezeBalanceV2Contract;

public class BlockResultTest extends BaseTest {

  static {
    Args.setParam(new String[]{"-d", dbPath()}, TestConstants.TEST_CONF);
  }

  @Test
  public void testBlockResult() {
    Protocol.Transaction.raw.Builder raw = Protocol.Transaction.raw.newBuilder();
    Protocol.Transaction.Contract.Builder contract = Protocol.Transaction.Contract.newBuilder();
    contract.setType(Protocol.Transaction.Contract.ContractType.UpdateBrokerageContract);
    raw.addContract(contract.build());

    Protocol.Transaction transaction = Protocol.Transaction.newBuilder().setRawData(raw).build();
    BlockCapsule blockCapsule = new BlockCapsule(Protocol.Block.newBuilder().setBlockHeader(
        Protocol.BlockHeader.newBuilder().setRawData(Protocol.BlockHeader.raw.newBuilder()
            .setParentHash(ByteString.copyFrom(ByteArray.fromHexString(
                    "0304f784e4e7bae517bcab94c3e0c9214fb4ac7ff9d7d5a937d1f40031f87b82")))
            .setNumber(0))).addTransactions(transaction).build());

    Wallet wallet = Mockito.mock(Wallet.class);
    TransactionInfo info = TransactionInfo.newBuilder()
        .setId(new TransactionCapsule(transaction).getTransactionId().getByteString()).build();
    Mockito.when(wallet.getTransactionInfoByBlockNum(0L))
        .thenReturn(TransactionInfoList.newBuilder().addTransactionInfo(info).build());
    BlockResult blockResult = new BlockResult(blockCapsule.getInstance(), true, wallet);
    Assert.assertEquals(blockResult.getHash(),
        "0x000000000000000036393ced0658419d3c251bc14ffab8d10c8b0898451054fa");
    Assert.assertEquals(blockResult.getTransactions().length, 1);
    Assert.assertEquals(blockResult.getGasUsed(),"0x0");
  }

  @Test
  public void testFullBlockReusesMatchingReceiptForValue() {
    Wallet mockWallet = Mockito.mock(Wallet.class);
    TransactionCapsule tx = new TransactionCapsule(UnfreezeBalanceV2Contract.getDefaultInstance(),
        ContractType.UnfreezeBalanceV2Contract);
    TransactionInfo info = TransactionInfo.newBuilder().setId(tx.getTransactionId().getByteString())
        .setUnfreezeAmount(42)
        .setReceipt(Protocol.ResourceReceipt.newBuilder().setEnergyUsageTotal(7)).build();
    Mockito.when(mockWallet.getTransactionInfoByBlockNum(0L))
        .thenReturn(TransactionInfoList.newBuilder().addTransactionInfo(info).build());
    Protocol.Block block = Protocol.Block.newBuilder().addTransactions(tx.getInstance()).build();

    BlockResult result = new BlockResult(block, true, mockWallet);

    TransactionResult transaction = (TransactionResult) result.getTransactions()[0];
    Assert.assertEquals("0x2a", transaction.getValue());
    Assert.assertEquals("0x7", transaction.getGas());
    Assert.assertEquals("0x7", result.getGasUsed());
    Mockito.verify(mockWallet).getTransactionInfoByBlockNum(0L);
    Mockito.verify(mockWallet, Mockito.never()).getTransactionInfoById(Mockito.any());
  }

  @Test
  public void testFullBlockWithMissingReceipt() {
    Wallet wallet = Mockito.mock(Wallet.class);
    TransactionCapsule tx = new TransactionCapsule(UnfreezeBalanceV2Contract.getDefaultInstance(),
        ContractType.UnfreezeBalanceV2Contract);
    Protocol.Block block = Protocol.Block.newBuilder().addTransactions(tx.getInstance()).build();
    Mockito.when(wallet.getTransactionInfoByBlockNum(0L))
        .thenReturn(TransactionInfoList.getDefaultInstance());

    BlockResult missing = new BlockResult(block, true, wallet);
    Assert.assertEquals("0x0", missing.getGasUsed());
    Assert.assertEquals("0x0", ((TransactionResult) missing.getTransactions()[0]).getValue());
    Mockito.verify(wallet).getTransactionInfoByBlockNum(0L);
    Mockito.verify(wallet, Mockito.never()).getTransactionInfoById(Mockito.any());
  }
}
