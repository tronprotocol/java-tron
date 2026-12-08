package org.tron.core.net.message.handshake;

import com.google.protobuf.ByteString;
import lombok.Getter;
import org.apache.commons.lang3.StringUtils;
import org.tron.common.crypto.pqc.PQAuthSigValidator;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.Sha256Hash;
import org.tron.common.utils.WalletUtil;
import org.tron.core.ChainBaseManager;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.config.args.Args;
import org.tron.core.exception.P2pException;
import org.tron.core.net.message.MessageTypes;
import org.tron.core.net.message.TronMessage;
import org.tron.p2p.discover.Node;
import org.tron.p2p.utils.NetUtil;
import org.tron.p2p.utils.ProtoUtil;
import org.tron.program.Version;
import org.tron.protos.Discover.Endpoint;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.HelloMessage.Builder;

public class HelloMessage extends TronMessage {

  @Getter
  private Protocol.HelloMessage helloMessage;

  /** Bounds the raw Hello before parsing, including a 17,088-byte SLH-DSA-128f signature. */
  public static final int MAX_HELLO_MESSAGE_SIZE = 18 * 1024;

  public HelloMessage(byte type, byte[] rawData) throws Exception {
    this(rawData);
  }

  public HelloMessage(byte[] data) throws Exception {
    super(MessageTypes.P2P_HELLO.asByte(), data);
    checkRawSize(data);
    // Reject nested PQ extensions before the shared parser discards unknown fields.
    Protocol.HelloMessage rawHello = Protocol.HelloMessage.parseFrom(data);
    if (rawHello.hasPqAuthSig()
        && PQAuthSigValidator.hasUnknownFields(rawHello.getPqAuthSig())) {
      throw new P2pException(P2pException.TypeEnum.BAD_MESSAGE,
          "pq_auth_sig contains unknown fields");
    }
    this.helloMessage = ProtoUtil.parseFrom(Protocol.HelloMessage.parser(), data);
    this.data = this.helloMessage.toByteArray();
    if (!valid()) {
      throw new P2pException(P2pException.TypeEnum.BAD_MESSAGE, "invalid hello message");
    }
  }

  private static void checkRawSize(byte[] rawData) throws P2pException {
    if (rawData != null && rawData.length > MAX_HELLO_MESSAGE_SIZE) {
      throw new P2pException(P2pException.TypeEnum.BAD_MESSAGE,
          "hello message size " + rawData.length + " exceeds " + MAX_HELLO_MESSAGE_SIZE);
    }
  }

  public HelloMessage(Node from, long timestamp, ChainBaseManager chainBaseManager) {

    Endpoint fromEndpoint = getEndpointFromNode(from);

    BlockCapsule.BlockId gid = chainBaseManager.getGenesisBlockId();
    Protocol.HelloMessage.BlockId gBlockId = Protocol.HelloMessage.BlockId.newBuilder()
        .setHash(gid.getByteString())
        .setNumber(gid.getNum())
        .build();

    BlockCapsule.BlockId sid = chainBaseManager.getSolidBlockId();
    Protocol.HelloMessage.BlockId sBlockId = Protocol.HelloMessage.BlockId.newBuilder()
        .setHash(sid.getByteString())
        .setNumber(sid.getNum())
        .build();

    BlockCapsule.BlockId hid = chainBaseManager.getHeadBlockId();
    Protocol.HelloMessage.BlockId hBlockId = Protocol.HelloMessage.BlockId.newBuilder()
        .setHash(hid.getByteString())
        .setNumber(hid.getNum())
        .build();
    Builder builder = Protocol.HelloMessage.newBuilder();
    builder.setFrom(fromEndpoint);
    builder.setVersion(Args.getInstance().getNodeP2pVersion());
    builder.setTimestamp(timestamp);
    builder.setGenesisBlockId(gBlockId);
    builder.setSolidBlockId(sBlockId);
    builder.setHeadBlockId(hBlockId);
    builder.setNodeType(chainBaseManager.getNodeType().getType());
    builder.setLowestBlockNum(chainBaseManager.isLiteNode()
        ? chainBaseManager.getLowestBlockNum() : 0);
    builder.setCodeVersion(ByteString.copyFrom(Version.getVersion().getBytes()));

    this.helloMessage = builder.build();
    this.type = MessageTypes.P2P_HELLO.asByte();
    this.data = this.helloMessage.toByteArray();
  }

  public void setHelloMessage(Protocol.HelloMessage helloMessage) {
    this.helloMessage = helloMessage;
    this.data = this.helloMessage.toByteArray();
  }

  public int getVersion() {
    return this.helloMessage.getVersion();
  }

  public int getNodeType() {
    return this.helloMessage.getNodeType();
  }

  public long getLowestBlockNum() {
    return this.helloMessage.getLowestBlockNum();
  }

  public long getTimestamp() {
    return this.helloMessage.getTimestamp();
  }

  public Node getFrom() {
    Endpoint from = this.helloMessage.getFrom();
    return new Node(from.getNodeId().toByteArray(),
        ByteArray.toStr(from.getAddress().toByteArray()),
        ByteArray.toStr(from.getAddressIpv6().toByteArray()), from.getPort());
  }

  public BlockCapsule.BlockId getGenesisBlockId() {
    return new BlockCapsule.BlockId(this.helloMessage.getGenesisBlockId().getHash(),
        this.helloMessage.getGenesisBlockId().getNumber());
  }

  public BlockCapsule.BlockId getSolidBlockId() {
    return new BlockCapsule.BlockId(this.helloMessage.getSolidBlockId().getHash(),
        this.helloMessage.getSolidBlockId().getNumber());
  }

  public BlockCapsule.BlockId getHeadBlockId() {
    return new BlockCapsule.BlockId(this.helloMessage.getHeadBlockId().getHash(),
        this.helloMessage.getHeadBlockId().getNumber());
  }

  @Override
  public Class<?> getAnswerMessage() {
    return null;
  }

  @Override
  public String toString() {
    StringBuilder builder = new StringBuilder();

    builder.append(super.toString())
            .append("timestamp: ").append(getTimestamp()).append("\n")
            .append("headBlockId: ").append(getHeadBlockId().getString()).append("\n")
            .append("nodeType: ").append(helloMessage.getNodeType()).append("\n")
            .append("lowestBlockNum: ").append(helloMessage.getLowestBlockNum()).append("\n");

    ByteString address = helloMessage.getAddress();
    if (!address.isEmpty()) {
      builder.append("address:")
              .append(WalletUtil.getAddressString(address.toByteArray())).append("\n");
    }

    ByteString signature = helloMessage.getSignature();
    if (!signature.isEmpty()) {
      builder.append("signature:")
              .append(signature.toByteArray().length).append("\n");
    }

    ByteString codeVersion = helloMessage.getCodeVersion();
    if (!codeVersion.isEmpty()) {
      builder.append("codeVersion:")
          .append(new String(codeVersion.toByteArray())).append("\n");
    }

    return builder.toString();
  }

  public Protocol.HelloMessage getInstance() {
    return this.helloMessage;
  }

  public boolean valid() {
    if (helloMessage.hasFrom()) {
      Endpoint from = helloMessage.getFrom();
      if (!NetUtil.validAddressFields(from.getAddress(), from.getAddressIpv6())
          || !NetUtil.validNode(getFrom())) {
        return false;
      }
    }

    byte[] genesisBlockByte = this.helloMessage.getGenesisBlockId().getHash().toByteArray();
    if (genesisBlockByte.length != Sha256Hash.LENGTH) {
      return false;
    }

    byte[] solidBlockId = this.helloMessage.getSolidBlockId().getHash().toByteArray();
    if (solidBlockId.length != Sha256Hash.LENGTH) {
      return false;
    }

    byte[] headBlockId = this.helloMessage.getHeadBlockId().getHash().toByteArray();
    if (headBlockId.length != Sha256Hash.LENGTH) {
      return false;
    }

    int maxByteSize = 200;
    ByteString address = this.helloMessage.getAddress();
    if (!address.isEmpty() && address.toByteArray().length > maxByteSize) {
      return false;
    }

    ByteString sig = this.helloMessage.getSignature();
    if (!sig.isEmpty() && sig.toByteArray().length > maxByteSize) {
      return false;
    }

    ByteString codeVersion = this.helloMessage.getCodeVersion();
    if (!codeVersion.isEmpty() && codeVersion.toByteArray().length > maxByteSize) {
      return false;
    }

    // PQ signatures are bounded by scheme and reject nested unknown fields.
    if (this.helloMessage.hasPqAuthSig()
        && !PQAuthSigValidator.isValidForRelay(this.helloMessage.getPqAuthSig())) {
      return false;
    }

    return true;
  }

  public static Endpoint getEndpointFromNode(Node node) {
    Endpoint.Builder builder = Endpoint.newBuilder()
        .setPort(node.getPort());
    if (node.getId() != null) {
      builder.setNodeId(ByteString.copyFrom(node.getId()));
    }
    if (StringUtils.isNotEmpty(node.getHostV4())) {
      builder.setAddress(
          ByteString.copyFrom(org.tron.p2p.utils.ByteArray.fromString(node.getHostV4())));
    }
    if (StringUtils.isNotEmpty(node.getHostV6())) {
      builder.setAddressIpv6(
          ByteString.copyFrom(org.tron.p2p.utils.ByteArray.fromString(node.getHostV6())));
    }
    return builder.build();
  }
}
