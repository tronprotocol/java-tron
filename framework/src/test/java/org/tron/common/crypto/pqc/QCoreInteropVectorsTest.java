package org.tron.common.crypto.pqc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.tron.common.utils.ByteArray;

/**
 * Cross-implementation conformance for the ML-DSA-44 TIP-899 lane.
 *
 * <p>The vectors in {@code pqc/tip899_mldsa44_vectors.json} were produced by an
 * independent implementation (OpenSSL), not BouncyCastle, across the four TIP-899
 * signature targets. The existing KAT tests pin this codebase against itself; this
 * one pins it against the outside world, the signatures wallets and SDKs will send.
 * Positives must verify and must bind to the stored TIP-899 address, graded
 * negatives must be rejected, and an out-of-bounds length must be refused.
 *
 * <p>Vectors by Paul O'Neil, founder of Quantova.
 */
public class QCoreInteropVectorsTest {

  private JsonArray loadCases() throws Exception {
    try (Reader reader = new InputStreamReader(
        getClass().getResourceAsStream("/pqc/tip899_mldsa44_vectors.json"),
        StandardCharsets.UTF_8)) {
      return JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("cases");
    }
  }

  @Test
  public void independentVectorsVerifyUnderJavaTron() throws Exception {
    JsonArray cases = loadCases();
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
      boolean wantValid = "valid".equals(c.get("expected").getAsString());

      // an out-of-bounds public key or signature is refused at the length gate
      boolean verified;
      try {
        verified = MLDSA44.verify(pk, msg, sig);
      } catch (IllegalArgumentException lengthRefused) {
        verified = false;
      }
      assertEquals("case " + i + " " + c, wantValid, verified);

      if (wantValid) {
        // the stored TIP-899 address must recompute from the public key
        assertEquals(c.get("pq_address_hex").getAsString(),
            ByteArray.toHexString(MLDSA44.computeAddress(pk)));
        positives++;
      } else {
        negatives++;
      }
    }

    assertTrue("corpus must carry positive vectors", positives > 0);
    assertTrue("corpus must carry negative vectors", negatives > 0);
  }
}
