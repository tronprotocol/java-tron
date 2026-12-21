package org.tron.common.crypto.pqc;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.generators.SLHDSAKeyPairGenerator;
import org.bouncycastle.crypto.params.SLHDSAKeyGenerationParameters;
import org.bouncycastle.crypto.params.SLHDSAParameters;
import org.bouncycastle.crypto.params.SLHDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.SLHDSAPublicKeyParameters;
import org.bouncycastle.crypto.prng.FixedSecureRandom;
import org.bouncycastle.crypto.signers.SLHDSASigner;
import org.tron.protos.Protocol.PQScheme;

/** Pure FIPS 205 SLH-DSA with an empty signing context. */
public final class SLHDSA implements PQSignature {

  public static final int PRIVATE_KEY_LENGTH = 64;
  public static final int PUBLIC_KEY_LENGTH = 32;
  public static final int SHA2_128S_SIGNATURE_LENGTH = 7_856;
  public static final int SHA2_128F_SIGNATURE_LENGTH = 17_088;
  /** Both SHA2-128 parameter sets require 3 × n = 48 bytes of randomness for keygen (n = 16). */
  public static final int SEED_LENGTH = 48;

  private static final SecureRandom RANDOM = new SecureRandom();

  private final Variant variant;
  private final byte[] privateKey;
  private final byte[] publicKey;

  public SLHDSA() {
    this(Variant.SMALL, RANDOM);
  }

  public SLHDSA(byte[] seed) {
    this(Variant.SMALL, seedRandom(seed));
  }

  private SLHDSA(Variant variant, SecureRandom random) {
    this.variant = variant;
    SLHDSAKeyPairGenerator generator = new SLHDSAKeyPairGenerator();
    generator.init(new SLHDSAKeyGenerationParameters(random, variant.parameters));
    AsymmetricCipherKeyPair pair = generator.generateKeyPair();
    this.privateKey = ((SLHDSAPrivateKeyParameters) pair.getPrivate()).getEncoded();
    this.publicKey = ((SLHDSAPublicKeyParameters) pair.getPublic()).getEncoded();
  }

  private static SecureRandom seedRandom(byte[] seed) {
    if (seed == null || seed.length != SEED_LENGTH) {
      throw new IllegalArgumentException("SLH-DSA seed length must be " + SEED_LENGTH);
    }
    return new FixedSecureRandom(seed);
  }

  public SLHDSA(byte[] privateKey, byte[] publicKey) {
    this(Variant.SMALL, privateKey, publicKey);
  }

  private SLHDSA(Variant variant, byte[] privateKey, byte[] publicKey) {
    this.variant = variant;
    validatePrivateKeyBytes(privateKey);
    this.privateKey = privateKey.clone();
    this.publicKey = variant.derivePublicKey(this.privateKey);
    if (!MessageDigest.isEqual(this.publicKey, publicKey)) {
      throw new IllegalArgumentException("SLH-DSA private/public key mismatch");
    }
  }

  @Override
  public PQScheme getScheme() {
    return variant.scheme;
  }

  @Override
  public int getPrivateKeyLength() {
    return PRIVATE_KEY_LENGTH;
  }

  @Override
  public int getPublicKeyLength() {
    return PUBLIC_KEY_LENGTH;
  }

  @Override
  public int getSignatureLength() {
    return variant.signatureLength;
  }

  @Override
  public byte[] getPrivateKey() {
    return privateKey.clone();
  }

  @Override
  public byte[] getPublicKey() {
    return publicKey.clone();
  }

  @Override
  public byte[] getAddress() {
    return PQSchemeRegistry.computeAddress(getScheme(), publicKey);
  }

  @Override
  public byte[] sign(byte[] message) {
    return variant.sign(privateKey, message);
  }

  @Override
  public boolean verify(byte[] message, byte[] signature) {
    return variant.verify(publicKey, message, signature);
  }

  public static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
    return Variant.SMALL.verify(publicKey, message, signature);
  }

  public static byte[] sign(byte[] privateKey, byte[] message) {
    return Variant.SMALL.sign(privateKey, message);
  }

  public static byte[] derivePublicKey(byte[] privateKey) {
    return Variant.SMALL.derivePublicKey(privateKey);
  }

  enum Variant implements PQSchemeRegistry.SignatureOps {
    SMALL(PQScheme.SLH_DSA_SHA2_128S, SLHDSAParameters.sha2_128s, SHA2_128S_SIGNATURE_LENGTH),
    FAST(PQScheme.SLH_DSA_SHA2_128F, SLHDSAParameters.sha2_128f, SHA2_128F_SIGNATURE_LENGTH);

    final PQScheme scheme;
    final int signatureLength;
    private final SLHDSAParameters parameters;

    Variant(PQScheme scheme, SLHDSAParameters parameters, int signatureLength) {
      this.scheme = scheme;
      this.parameters = parameters;
      this.signatureLength = signatureLength;
    }

    @Override
    public SLHDSA fromSeed(byte[] seed) {
      return new SLHDSA(this, seedRandom(seed));
    }

    @Override
    public SLHDSA fromKeypair(byte[] privateKey, byte[] publicKey) {
      return new SLHDSA(this, privateKey, publicKey);
    }

    @Override
    public boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
      if (publicKey == null || publicKey.length != PUBLIC_KEY_LENGTH) {
        throw new IllegalArgumentException(
            "SLH-DSA public key length must be " + PUBLIC_KEY_LENGTH);
      }
      if (signature == null || signature.length != signatureLength) {
        throw new IllegalArgumentException(
            "SLH-DSA signature length must be " + signatureLength);
      }
      if (message == null) {
        throw new IllegalArgumentException("message must not be null");
      }
      SLHDSAPublicKeyParameters pk = new SLHDSAPublicKeyParameters(parameters, publicKey);
      SLHDSASigner verifier = new SLHDSASigner();
      verifier.init(false, pk);
      return verifier.verifySignature(message, signature);
    }

    @Override
    public byte[] sign(byte[] privateKey, byte[] message) {
      validatePrivateKeyBytes(privateKey);
      if (message == null) {
        throw new IllegalArgumentException("message must not be null");
      }
      SLHDSAPrivateKeyParameters sk = new SLHDSAPrivateKeyParameters(parameters, privateKey);
      SLHDSASigner signer = new SLHDSASigner();
      // A bare private key selects FIPS 205 deterministic signing (opt_rand = PK.seed).
      signer.init(true, sk);
      return signer.generateSignature(message);
    }

    /** Rebuild the root from the keygen seeds so corrupt witness keys fail at import. */
    @Override
    public byte[] derivePublicKey(byte[] privateKey) {
      validatePrivateKeyBytes(privateKey);
      SLHDSA keypair = fromSeed(Arrays.copyOf(privateKey, SEED_LENGTH));
      if (!MessageDigest.isEqual(privateKey, keypair.privateKey)) {
        throw new IllegalArgumentException("SLH-DSA private key has an inconsistent root");
      }
      return keypair.getPublicKey();
    }
  }

  private static void validatePrivateKeyBytes(byte[] privateKey) {
    if (privateKey == null || privateKey.length != PRIVATE_KEY_LENGTH) {
      throw new IllegalArgumentException(
          "SLH-DSA private key length must be " + PRIVATE_KEY_LENGTH);
    }
  }
}
