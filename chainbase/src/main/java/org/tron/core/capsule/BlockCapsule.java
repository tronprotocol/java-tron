/*
 * java-tron is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * java-tron is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.tron.core.capsule;

import static org.tron.core.Constant.PER_SIGN_LENGTH;
import static org.tron.core.exception.BadBlockException.TypeEnum.CALC_MERKLE_ROOT_FAILED;

import com.google.common.primitives.Longs;
import com.google.protobuf.ByteString;
import com.google.protobuf.CodedInputStream;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.UnknownFieldSet;
import java.security.SignatureException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.tron.common.bloom.Bloom;
import org.tron.common.crypto.SignInterface;
import org.tron.common.crypto.SignUtils;
import org.tron.common.crypto.pqc.PQAuthSigValidator;
import org.tron.common.crypto.pqc.PQSchemeRegistry;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.Time;
import org.tron.core.capsule.utils.MerkleTree;
import org.tron.core.config.Parameter.ChainConstant;
import org.tron.core.exception.BadBlockException;
import org.tron.core.exception.BadItemException;
import org.tron.core.exception.ValidateSignatureException;
import org.tron.core.store.AccountStore;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.protos.Protocol.Block;
import org.tron.protos.Protocol.BlockHeader;
import org.tron.protos.Protocol.PQAuthSig;
import org.tron.protos.Protocol.PQScheme;
import org.tron.protos.Protocol.Transaction;

@Slf4j(topic = "capsule")
public class BlockCapsule implements ProtoCapsule<Block> {

  public boolean generatedByMyself = false;
  @Getter
  @Setter
  private TransactionRetCapsule result;
  private BlockId blockId = new BlockId(Sha256Hash.ZERO_HASH, 0);

  private Block block;
  private List<TransactionCapsule> transactions = new ArrayList<>();
  private boolean isSwitch;
  @Getter
  @Setter
  private Bloom bloom;

  public boolean isSwitch() {
    return isSwitch;
  }

  public BlockCapsule setSwitch(boolean aSwitch) {
    isSwitch = aSwitch;
    return this;
  }

  public BlockCapsule(long number, Sha256Hash hash, long when, ByteString witnessAddress) {
    // block header raw
    BlockHeader.raw.Builder blockHeaderRawBuild = BlockHeader.raw.newBuilder();
    BlockHeader.raw blockHeaderRaw = blockHeaderRawBuild
        .setNumber(number)
        .setParentHash(hash.getByteString())
        .setTimestamp(when)
        .setVersion(ChainConstant.BLOCK_VERSION)
        .setWitnessAddress(witnessAddress)
        .build();

    // block header
    BlockHeader.Builder blockHeaderBuild = BlockHeader.newBuilder();
    BlockHeader blockHeader = blockHeaderBuild.setRawData(blockHeaderRaw).build();

    // block
    Block.Builder blockBuild = Block.newBuilder();
    this.block = blockBuild.setBlockHeader(blockHeader).build();
    initTxs();
  }


  public BlockCapsule(long timestamp, ByteString parentHash, long number,
      List<Transaction> transactionList) {
    // block header raw
    BlockHeader.raw.Builder blockHeaderRawBuild = BlockHeader.raw.newBuilder();
    BlockHeader.raw blockHeaderRaw = blockHeaderRawBuild
        .setTimestamp(timestamp)
        .setParentHash(parentHash)
        .setNumber(number)
        .build();

    // block header
    BlockHeader.Builder blockHeaderBuild = BlockHeader.newBuilder();
    BlockHeader blockHeader = blockHeaderBuild.setRawData(blockHeaderRaw).build();

    // block
    Block.Builder blockBuild = Block.newBuilder();
    transactionList.forEach(trx -> blockBuild.addTransactions(trx));
    this.block = blockBuild.setBlockHeader(blockHeader).build();
    initTxs();
  }

  public BlockCapsule(Block block) {
    this.block = block;
    initTxs();
  }

  public BlockCapsule(byte[] data) throws BadItemException {
    try {
      this.block = Block.parseFrom(data);
      initTxs();
    } catch (InvalidProtocolBufferException e) {
      throw new BadItemException("Block proto data parse exception");
    }
  }

  public BlockCapsule(CodedInputStream codedInputStream) throws BadItemException {
    try {
      this.block = Block.parseFrom(codedInputStream);
      initTxs();
    } catch (Exception e) {
      logger.error("constructor block error : {}", e.getMessage());
      throw new BadItemException("Block proto data parse exception");
    }
  }

  public void addTransaction(TransactionCapsule pendingTrx) {
    this.block = this.block.toBuilder().addTransactions(pendingTrx.getInstance()).build();
    getTransactions().add(pendingTrx);
  }

  public void addAllTransactions(List<TransactionCapsule> pendingTrxs) {
    List<Transaction> list = pendingTrxs.stream().map(TransactionCapsule::getInstance).collect(
        Collectors.toList());
    this.block = this.block.toBuilder().addAllTransactions(list).build();
    getTransactions().addAll(pendingTrxs);
  }

  public List<TransactionCapsule> getTransactions() {
    return transactions;
  }

  private void initTxs() {
    transactions = this.block.getTransactionsList().stream()
        .map(trx -> new TransactionCapsule(trx))
        .collect(Collectors.toList());
  }

  // TODO add unit test for sig2.getbytes
  public void sign(byte[] privateKey) {
    SignInterface ecKeyEngine = SignUtils.fromPrivate(privateKey);

    ByteString sig = ByteString.copyFrom(ecKeyEngine.Base64toBytes(ecKeyEngine.signHash(getRawHash()
        .getBytes())));
    BlockHeader blockHeader = this.block.getBlockHeader().toBuilder()
        .clearPqAuthSig()
        .setWitnessSignature(sig)
        .build();

    this.block = this.block.toBuilder().setBlockHeader(blockHeader).build();

  }

  public void setPqAuthSig(PQAuthSig pqAuthSig) {
    BlockHeader blockHeader = this.block.getBlockHeader().toBuilder()
        .clearWitnessSignature()
        .setPqAuthSig(pqAuthSig).build();
    this.block = this.block.toBuilder().setBlockHeader(blockHeader).build();
  }

  public byte[] getRawHashBytes() {
    return getRawHash().getBytes();
  }

  private Sha256Hash getRawHash() {
    return Sha256Hash.of(this.block.getBlockHeader().getRawData().toByteArray());
  }

  public boolean validateSignature(DynamicPropertiesStore dynamicPropertiesStore,
      AccountStore accountStore) throws ValidateSignatureException {
    BlockHeader header = block.getBlockHeader();
    byte[] witnessAccountAddress = header.getRawData().getWitnessAddress().toByteArray();

    byte[] witnessPermissionAddress;
    if (dynamicPropertiesStore.getAllowMultiSign() != 1) {
      witnessPermissionAddress = witnessAccountAddress;
    } else {
      AccountCapsule account = accountStore.get(witnessAccountAddress);
      if (account == null) {
        throw new ValidateSignatureException(
            "witness account not found: "
                + ByteArray.toHexString(witnessAccountAddress));
      }
      witnessPermissionAddress = account.getWitnessPermissionAddress();
    }

    boolean hasLegacy = !header.getWitnessSignature().isEmpty();
    boolean hasPq = header.hasPqAuthSig();

    if (hasLegacy == hasPq) {
      throw new ValidateSignatureException(
          hasLegacy
              ? "witness_signature and pq_auth_sig are mutually exclusive"
              : "missing witness signature");
    }

    if (hasPq) {
      return validatePQSignature(dynamicPropertiesStore, witnessPermissionAddress,
          header.getPqAuthSig());
    }
    return validateLegacySignature(header, witnessPermissionAddress,
        dynamicPropertiesStore.allowStrictEcdsaValidation());
  }

  private boolean validateLegacySignature(BlockHeader header, byte[] witnessPermissionAddress,
      boolean strictEcdsaValidation)
      throws ValidateSignatureException {
    try {
      ByteString witnessSignature = block.getBlockHeader().getWitnessSignature();
      if (strictEcdsaValidation
          && !SignUtils.isValidLength(witnessSignature.size())) {
        throw new ValidateSignatureException("Invalid ECDSA signature format");
      }
      byte[] sigAddress = SignUtils.signatureToAddress(getRawHash().getBytes(),
          TransactionCapsule.getBase64FromByteString(witnessSignature), strictEcdsaValidation);

      return Arrays.equals(sigAddress, witnessPermissionAddress);
    } catch (SignatureException e) {
      throw new ValidateSignatureException(e.getMessage());
    }
  }

  /**
   * Verify a PQ-signed block header. V2 binds the signing key by deriving its
   * 21-byte address from the in-band {@code public_key} and matching against
   * the witness account's Witness Permission keys[].
   */
  private boolean validatePQSignature(DynamicPropertiesStore dynamicPropertiesStore,
      byte[] witnessPermissionAddress, PQAuthSig pqAuthSig)
      throws ValidateSignatureException {
    // Keep consensus and ingress handling of PQAuthSig wire fields aligned.
    if (PQAuthSigValidator.hasUnknownFields(pqAuthSig)) {
      throw new ValidateSignatureException("pq_auth_sig contains unknown fields");
    }

    PQScheme scheme = pqAuthSig.getScheme();
    if (!PQSchemeRegistry.BLOCK_SCHEMES.contains(scheme)
        || !dynamicPropertiesStore.isPqSchemeAllowed(scheme)) {
      throw new ValidateSignatureException("pq_auth_sig scheme " + scheme + " is not allowed");
    }

    byte[] publicKey = pqAuthSig.getPublicKey().toByteArray();
    if (publicKey.length != PQSchemeRegistry.getPublicKeyLength(scheme)) {
      throw new ValidateSignatureException(
          "pq_auth_sig public key length mismatch for scheme " + scheme);
    }

    byte[] derivedAddr = PQSchemeRegistry.computeAddress(scheme, publicKey);
    if (!Arrays.equals(derivedAddr, witnessPermissionAddress)) {
      throw new ValidateSignatureException(
          "pq_auth_sig public key does not match witness permission address");
    }

    byte[] signature = pqAuthSig.getSignature().toByteArray();
    if (!PQSchemeRegistry.isValidSignatureLength(scheme, signature.length)) {
      throw new ValidateSignatureException(
          "pq_auth_sig signature length mismatch for scheme " + scheme);
    }

    byte[] digest = getRawHash().getBytes();
    return PQSchemeRegistry.verify(scheme, publicKey, digest, signature);
  }

  public BlockId getBlockId() {
    if (blockId.equals(Sha256Hash.ZERO_HASH)) {
      blockId =
          new BlockId(Sha256Hash.of(
              this.block.getBlockHeader().getRawData().toByteArray()), getNum());
    }
    return blockId;
  }

  public Sha256Hash calcMerkleRoot() {
    List<Transaction> transactionsList = this.block.getTransactionsList();

    if (CollectionUtils.isEmpty(transactionsList)) {
      return Sha256Hash.ZERO_HASH;
    }

    ArrayList<Sha256Hash> ids = transactionsList.stream()
        .map(TransactionCapsule::new)
        .map(TransactionCapsule::getMerkleHash)
        .collect(Collectors.toCollection(ArrayList::new));

    return MerkleTree.build(ids).getRoot().getHash();
  }

  public void validateMerkleRoot() throws BadBlockException {
    Sha256Hash actual = calcMerkleRoot();
    if (!actual.equals(getMerkleRoot())) {
      throw new BadBlockException(CALC_MERKLE_ROOT_FAILED,
          String.format("merkle root mismatch for block %d: expected %s, actual %s",
              getNum(), getMerkleRoot(), actual));
    }
  }

  public void setMerkleRoot() {
    BlockHeader.raw blockHeaderRaw =
        this.block.getBlockHeader().getRawData().toBuilder()
            .setTxTrieRoot(calcMerkleRoot().getByteString()).build();

    this.block = this.block.toBuilder().setBlockHeader(
        this.block.getBlockHeader().toBuilder().setRawData(blockHeaderRaw)).build();
  }

  public void setAccountStateRoot(byte[] root) {
    BlockHeader.raw blockHeaderRaw =
        this.block.getBlockHeader().getRawData().toBuilder()
            .setAccountStateRoot(ByteString.copyFrom(root)).build();

    this.block = this.block.toBuilder().setBlockHeader(
        this.block.getBlockHeader().toBuilder().setRawData(blockHeaderRaw)).build();
  }

  /* only for genesis */
  public void setWitness(String witness) {
    BlockHeader.raw blockHeaderRaw =
        this.block.getBlockHeader().getRawData().toBuilder().setWitnessAddress(
            ByteString.copyFrom(witness.getBytes())).build();

    this.block = this.block.toBuilder().setBlockHeader(
        this.block.getBlockHeader().toBuilder().setRawData(blockHeaderRaw)).build();
  }

  public Sha256Hash getMerkleRoot() {
    return Sha256Hash.wrap(this.block.getBlockHeader().getRawData().getTxTrieRoot());
  }

  public Sha256Hash getAccountRoot() {
    if (this.block.getBlockHeader().getRawData().getAccountStateRoot() != null
        && !this.block.getBlockHeader().getRawData().getAccountStateRoot().isEmpty()) {
      return Sha256Hash.wrap(this.block.getBlockHeader().getRawData().getAccountStateRoot());
    }
    return Sha256Hash.ZERO_HASH;
  }

  public ByteString getWitnessAddress() {
    return this.block.getBlockHeader().getRawData().getWitnessAddress();
  }

  public boolean isMerkleRootEmpty() {
    return this.block.getBlockHeader().getRawData().getTxTrieRoot().toByteArray().length == 0;
  }

  @Override
  public byte[] getData() {
    return this.block.toByteArray();
  }

  @Override
  public Block getInstance() {
    return this.block;
  }

  public long getSerializedSize() {
    return this.block.getSerializedSize();
  }

  public Sha256Hash getParentHash() {
    return Sha256Hash.wrap(this.block.getBlockHeader().getRawData().getParentHash());
  }

  public BlockId getParentBlockId() {
    return new BlockId(getParentHash(), getNum() - 1);
  }

  public ByteString getParentHashStr() {
    return this.block.getBlockHeader().getRawData().getParentHash();
  }

  public long getNum() {
    return this.block.getBlockHeader().getRawData().getNumber();
  }

  public long getTimeStamp() {
    return this.block.getBlockHeader().getRawData().getTimestamp();
  }

  public boolean hasWitnessSignature() {
    BlockHeader header = getInstance().getBlockHeader();
    return !header.getWitnessSignature().isEmpty()
        || !header.getPqAuthSig().getSignature().isEmpty();
  }

  public boolean sanitize() {
    boolean blockHasUnknown = !this.block.getUnknownFields().asMap().isEmpty();
    boolean headerHasUnknown = !this.block.getBlockHeader().getUnknownFields().asMap().isEmpty();
    ByteString witnessSignature = this.block.getBlockHeader().getWitnessSignature();
    boolean hasOverlongWitnessSignature = witnessSignature.size() > PER_SIGN_LENGTH;
    if (!blockHasUnknown && !headerHasUnknown && !hasOverlongWitnessSignature) {
      return false;
    }
    UnknownFieldSet empty = UnknownFieldSet.getDefaultInstance();
    Block.Builder builder = this.block.toBuilder();
    BlockHeader.Builder headerBuilder = this.block.getBlockHeader().toBuilder();
    if (blockHasUnknown) {
      builder.setUnknownFields(empty);
    }
    if (headerHasUnknown) {
      headerBuilder.setUnknownFields(empty);
    }
    if (hasOverlongWitnessSignature) {
      // Copy the canonical prefix so it does not retain the oversized signature's backing array.
      headerBuilder.setWitnessSignature(ByteString.copyFrom(
          witnessSignature.substring(0, PER_SIGN_LENGTH).toByteArray()));
    }
    if (headerHasUnknown || hasOverlongWitnessSignature) {
      builder.setBlockHeader(headerBuilder.build());
    }
    this.block = builder.build();
    logger.debug("Sanitized block {}, removed unknown fields: block={}, header={}, "
            + "witness signature length: {} -> {}",
        getBlockId().getString(), blockHasUnknown, headerHasUnknown,
        witnessSignature.size(), this.block.getBlockHeader().getWitnessSignature().size());
    return true;
  }

  @Override
  public String toString() {
    StringBuilder toStringBuff = new StringBuilder();

    toStringBuff.append("BlockCapsule \n[ ");
    toStringBuff.append("hash=").append(getBlockId()).append("\n");
    toStringBuff.append("number=").append(getNum()).append("\n");
    toStringBuff.append("parentId=").append(getParentHash()).append("\n");
    toStringBuff.append("witness address=")
        .append(ByteArray.toHexString(getWitnessAddress().toByteArray())).append("\n");

    toStringBuff.append("generated by myself=").append(generatedByMyself).append("\n");
    toStringBuff.append("generate time=").append(Time.getTimeString(getTimeStamp())).append("\n");
    toStringBuff.append("account root=").append(getAccountRoot()).append("\n");
    if (!getTransactions().isEmpty()) {
      toStringBuff.append("merkle root=").append(getMerkleRoot()).append("\n");
      toStringBuff.append("txs size=").append(getTransactions().size()).append("\n");
    } else {
      toStringBuff.append("txs are empty\n");
    }
    toStringBuff.append("]");
    return toStringBuff.toString();
  }

  public static class BlockId extends Sha256Hash {

    private long num;

    public BlockId() {
      super(Sha256Hash.ZERO_HASH.getBytes());
      num = 0;
    }

    public BlockId(Sha256Hash blockId) {
      super(blockId.getBytes());
      byte[] blockNum = new byte[8];
      System.arraycopy(blockId.getBytes(), 0, blockNum, 0, 8);
      num = Longs.fromByteArray(blockNum);
    }

    /**
     * Use {@link #wrap(byte[])} instead.
     */
    public BlockId(Sha256Hash hash, long num) {
      super(num, hash);
      this.num = num;
    }

    public BlockId(byte[] hash, long num) {
      super(num, hash);
      this.num = num;
    }

    public BlockId(ByteString hash, long num) {
      super(num, hash.toByteArray());
      this.num = num;
    }

    @Override
    public boolean equals(Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || (getClass() != o.getClass() && !(o instanceof Sha256Hash))) {
        return false;
      }
      return Arrays.equals(getBytes(), ((Sha256Hash) o).getBytes());
    }

    public String getString() {
      return "Num:" + num + ",ID:" + super.toString();
    }

    @Override
    public String toString() {
      return super.toString();
    }

    @Override
    public int hashCode() {
      return super.hashCode();
    }

    @Override
    public int compareTo(Sha256Hash other) {
      if (other.getClass().equals(BlockId.class)) {
        long otherNum = ((BlockId) other).getNum();
        return Long.compare(num, otherNum);
      }
      return super.compareTo(other);
    }

    public long getNum() {
      return num;
    }
  }
}
