package org.tron.common.runtime.vm;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import org.apache.commons.lang3.tuple.Pair;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.tron.common.utils.ByteArray;
import org.tron.core.vm.PrecompiledContracts;
import org.tron.core.vm.PrecompiledContracts.PrecompiledContract;
import org.tron.core.vm.config.VMConfig;

/**
 * Conformance for the ML-DSA-44 verify precompile 0x02000018 against external
 * vectors. The other precompile tests sign with this codebase's own key. These
 * feed signatures produced by OpenSSL, independent of BouncyCastle, through the
 * actual precompile, so the on-chain path is shown to accept the signatures a
 * wallet or SDK built elsewhere will send. A valid vector returns one, and every
 * negative, whether a bad signature or a wrong length, returns zero.
 *
 * <p>Vectors by Paul O'Neil, founder of Quantova.
 */
public class QCorePrecompileConformanceTest {

  private static final DataWord MLDSA_ADDR = new DataWord(
      "0000000000000000000000000000000000000000000000000000000002000018");

  @Before
  public void enableProposal() {
    VMConfig.initAllowMlDsa44(1L);
  }

  @After
  public void disableProposal() {
    VMConfig.initAllowMlDsa44(0L);
  }

  private JsonArray loadCases() throws Exception {
    try (Reader reader = new InputStreamReader(
        getClass().getResourceAsStream("/pqc/tip899_mldsa44_vectors.json"),
        StandardCharsets.UTF_8)) {
      return JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("cases");
    }
  }

  private static byte[] buildInput(byte[] msg, byte[] sig, byte[] pk) {
    byte[] out = new byte[msg.length + sig.length + pk.length];
    System.arraycopy(msg, 0, out, 0, msg.length);
    System.arraycopy(sig, 0, out, msg.length, sig.length);
    System.arraycopy(pk, 0, out, msg.length + sig.length, pk.length);
    return out;
  }

  @Test
  public void externalVectorsThroughThePrecompile() throws Exception {
    JsonArray cases = loadCases();
    PrecompiledContract pc = PrecompiledContracts.getContractForAddress(MLDSA_ADDR);
    int positives = 0;
    int negatives = 0;

    for (int i = 0; i < cases.size(); i++) {
      JsonObject c = cases.get(i).getAsJsonObject();
      if (!c.has("signature") || !c.has("public_key")) {
        continue;
      }
      byte[] pk = ByteArray.fromHexString(c.get("public_key").getAsString());
      byte[] msg = ByteArray.fromHexString(c.get("message").getAsString());
      byte[] sig = ByteArray.fromHexString(c.get("signature").getAsString());
      byte[] input = buildInput(msg, sig, pk);

      Pair<Boolean, byte[]> result = pc.execute(input);
      Assert.assertTrue(result.getLeft());

      boolean wantValid = "valid".equals(c.get("expected").getAsString());
      byte[] expected = wantValid ? DataWord.ONE().getData() : DataWord.ZERO().getData();
      Assert.assertArrayEquals("case " + i, expected, result.getRight());

      if (wantValid) {
        Assert.assertEquals(3000, pc.getEnergyForData(input));
        positives++;
      } else {
        negatives++;
      }
    }

    Assert.assertTrue("corpus must carry positive vectors", positives > 0);
    Assert.assertTrue("corpus must carry negative vectors", negatives > 0);
  }
}
