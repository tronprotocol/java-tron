package org.tron.common.crypto.pqc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.bouncycastle.util.encoders.Hex;
import org.junit.Test;
import org.tron.protos.Protocol.PQScheme;

public class SLHDSATest {
  private static final PQScheme SCHEME = PQScheme.SLH_DSA_SHA2_128S;

  @Test
  public void fastParameterSetMatchesNistVectorAndRejectsSmallSignatures() {
    // NIST ACVP SLH-DSA-keyGen-FIPS205, tcId 21.
    PQScheme fast = PQScheme.SLH_DSA_SHA2_128F;
    byte[] seed = Hex.decode("E5A7E79DC46B94BDE6CBFFC93ECAD53C2598A43798E5E2B37CE6554EE2E0B94A"
        + "0FE9F62E3BFE273BA8E205BF8B4D8E24");
    byte[] pk = Hex.decode("0FE9F62E3BFE273BA8E205BF8B4D8E2487BDF348EE063567C9E4F05FBD7BD7A6");
    PQSignature key = PQSchemeRegistry.fromSeed(fast, seed);
    assertEquals(fast, key.getScheme());
    assertArrayEquals(pk, key.getPublicKey());
    byte[] sk = org.bouncycastle.util.Arrays.concatenate(Arrays.copyOf(seed, 32), pk);
    assertArrayEquals(sk, key.getPrivateKey());
    PQSignature restored = PQSchemeRegistry.fromKeypair(fast, sk, pk);
    byte[] message = new byte[32];
    byte[] signature = restored.sign(message);
    assertArrayEquals(signature, key.sign(message));
    assertEquals(17088, signature.length);
    assertTrue(PQSchemeRegistry.verify(fast, pk, message, signature));
    message[0] ^= 1;
    assertFalse(key.verify(message, signature));
    assertThrows(IllegalArgumentException.class, () -> key.verify(message, new byte[7856]));
    assertThrows(IllegalArgumentException.class, () -> SLHDSA.verify(pk, message, signature));
    assertThrows(IllegalArgumentException.class,
        () -> PQSchemeRegistry.fromKeypair(SCHEME, sk, pk));
  }

  @Test
  public void nistKeyGenVectorAndRegistryRoundTrip() {
    // NIST ACVP-Server, SLH-DSA-keyGen-FIPS205/internalProjection.json, tcId 1.
    byte[] seed = Hex.decode("1010A04FBDBBE331EF54E52B4E58BCB00A7334AC5998AF386CD155D989D6246C"
        + "50DB57E8F03F02B7C670E4611F07C8CF");
    byte[] pk = Hex.decode("50DB57E8F03F02B7C670E4611F07C8CF3C91E93CD3E8586312337465D64B2056");
    byte[] sk = org.bouncycastle.util.Arrays.concatenate(Arrays.copyOf(seed, 32), pk);
    PQSignature key = PQSchemeRegistry.fromSeed(SCHEME, seed);
    assertArrayEquals(pk, key.getPublicKey());
    assertArrayEquals(sk, key.getPrivateKey());
    assertArrayEquals(pk, PQSchemeRegistry.derivePublicKey(SCHEME, sk));
    assertArrayEquals(key.getAddress(), PQSchemeRegistry.fromKeypair(SCHEME, sk, pk).getAddress());

    byte[] message = new byte[0];
    byte[] signature = PQSchemeRegistry.sign(SCHEME, sk, message);
    assertArrayEquals(signature, key.sign(message));
    assertEquals(7856, signature.length);
    assertTrue(key.verify(message, signature));
    assertFalse(PQSchemeRegistry.verify(SCHEME, pk, new byte[1], signature));
    signature[signature.length - 1] ^= 1;
    assertFalse(key.verify(message, signature));
    assertThrows(IllegalArgumentException.class, () -> key.verify(message, new byte[7857]));
    assertThrows(IllegalArgumentException.class, () -> key.verify(message, new byte[7855]));
    assertThrows(IllegalArgumentException.class,
        () -> PQSchemeRegistry.fromSeed(SCHEME, new byte[32]));
    pk[0] ^= 1;
    assertThrows(IllegalArgumentException.class,
        () -> PQSchemeRegistry.fromKeypair(SCHEME, sk, pk));
    sk[sk.length - 1] ^= 1;
    assertThrows(IllegalArgumentException.class,
        () -> PQSchemeRegistry.derivePublicKey(SCHEME, sk));
  }
}
