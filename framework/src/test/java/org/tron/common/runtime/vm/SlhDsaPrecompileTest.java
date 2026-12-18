package org.tron.common.runtime.vm;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collections;
import org.bouncycastle.util.encoders.Hex;
import org.junit.After;
import org.junit.Test;
import org.tron.common.crypto.pqc.PQSchemeRegistry;
import org.tron.common.crypto.pqc.PQSignature;
import org.tron.common.crypto.pqc.SLHDSA;
import org.tron.common.utils.ByteUtil;
import org.tron.common.utils.client.utils.AbiUtil;
import org.tron.core.vm.PrecompiledContracts;
import org.tron.core.vm.PrecompiledContracts.PrecompiledContract;
import org.tron.core.vm.config.VMConfig;
import org.tron.protos.Protocol.PQScheme;

public class SlhDsaPrecompileTest {
  private static final DataWord SINGLE = new DataWord(0x0200001b);
  private static final DataWord BATCH = new DataWord(0x0200001c);

  @After
  public void resetProposal() {
    VMConfig.initAllowSlhDsa(0);
  }

  @Test
  public void singleChecksProposalWireLayoutAndPrice() {
    VMConfig.initAllowSlhDsa(0);
    assertNull(PrecompiledContracts.getContractForAddress(SINGLE));
    assertNull(PrecompiledContracts.getContractForAddress(BATCH));
    VMConfig.initAllowSlhDsa(1);
    PrecompiledContract contract = PrecompiledContracts.getContractForAddress(SINGLE);
    SLHDSA key = new SLHDSA();
    byte[] msg = new byte[32];
    byte[] input = ByteUtil.merge(msg, key.sign(msg), key.getPublicKey());
    assertEquals(7920, input.length);
    assertEquals(30_000, contract.getEnergyForData(input));
    assertArrayEquals(DataWord.ONE().getData(), contract.execute(input).getRight());
    input[0] ^= 1;
    assertArrayEquals(DataWord.ZERO().getData(), contract.execute(input).getRight());
    assertArrayEquals(DataWord.ZERO().getData(),
        contract.execute(Arrays.copyOf(input, input.length + 1)).getRight());
  }

  @Test
  public void dedicatedPrecompilesRejectFastSignatures() {
    VMConfig.initAllowSlhDsa(1);
    PQSignature key = PQSchemeRegistry.fromSeed(PQScheme.SLH_DSA_SHA2_128F, new byte[48]);
    byte[] msg = new byte[32];
    byte[] sig = key.sign(msg);
    byte[] pk = key.getPublicKey();
    assertArrayEquals(DataWord.ZERO().getData(), PrecompiledContracts.getContractForAddress(SINGLE)
        .execute(ByteUtil.merge(msg, sig, pk)).getRight());

    String address = "0x" + Hex.toHexString(new DataWord(key.getAddress()).getData());
    byte[] input = Hex.decode(AbiUtil.parseParameters("batch(bytes32,bytes[],bytes[],bytes32[])",
        Arrays.asList("0x" + Hex.toHexString(msg),
            Collections.singletonList("0x" + Hex.toHexString(sig)),
            Collections.singletonList("0x" + Hex.toHexString(pk)),
            Collections.singletonList(address))));
    PrecompiledContract batch = PrecompiledContracts.getOptimizedContractForConstant(
        PrecompiledContracts.getContractForAddress(BATCH));
    batch.setConstantCall(true);
    assertArrayEquals(DataWord.ZERO().getData(), batch.execute(input).getRight());
  }

  @Test
  public void batchVerifiesEachEntryAndChargesForBoth() {
    VMConfig.initAllowSlhDsa(1);
    PrecompiledContract contract = PrecompiledContracts.getOptimizedContractForConstant(
        PrecompiledContracts.getContractForAddress(BATCH));
    SLHDSA key = new SLHDSA();
    byte[] msg = new byte[32];
    String sig = "0x" + Hex.toHexString(key.sign(msg));
    String pk = "0x" + Hex.toHexString(key.getPublicKey());
    String address = "0x" + Hex.toHexString(new DataWord(key.getAddress()).getData());
    String zero = "0x" + Hex.toHexString(msg);
    byte[] input = Hex.decode(AbiUtil.parseParameters("batch(bytes32,bytes[],bytes[],bytes32[])",
        Arrays.asList(zero, Arrays.asList(sig, sig), Arrays.asList(pk, pk),
            Arrays.asList(address, zero))));
    byte[] expected = new byte[32];
    expected[0] = 1;
    assertEquals(48_000, contract.getEnergyForData(input));
    contract.setConstantCall(true);
    assertArrayEquals(expected, contract.execute(input).getRight());
    contract.setConstantCall(false);
    contract.setVmShouldEndInUs(System.nanoTime() / 1000 + 10_000_000L);
    assertArrayEquals(expected, contract.execute(input).getRight());
  }
}
