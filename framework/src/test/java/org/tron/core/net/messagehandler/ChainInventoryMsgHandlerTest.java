package org.tron.core.net.messagehandler;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tron.core.net.PeerSyncTestSupport.blockId;
import static org.tron.core.net.PeerSyncTestSupport.helloMessage;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.tron.common.TestConstants;
import org.tron.common.overlay.message.Message;
import org.tron.common.utils.Pair;
import org.tron.common.utils.ReflectUtils;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.Parameter.NetConstants;
import org.tron.core.config.args.Args;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;
import org.tron.core.net.P2pEventHandlerImpl;
import org.tron.core.net.PeerSyncTestSupport;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.message.adv.InventoryMessage;
import org.tron.core.net.message.sync.ChainInventoryMessage;
import org.tron.core.net.message.sync.SyncBlockChainMessage;
import org.tron.core.net.peer.Item;
import org.tron.core.net.peer.PeerConnection;
import org.tron.core.net.peer.TronState;
import org.tron.core.net.service.adv.AdvService;
import org.tron.core.net.service.sync.SyncService;
import org.tron.protos.Protocol.Inventory.InventoryType;
import org.tron.protos.Protocol.ReasonCode;

public class ChainInventoryMsgHandlerTest {

  private ChainInventoryMsgHandler handler;
  private TronNetDelegate delegate;
  private SyncService sync;
  private PeerConnection peer;

  @BeforeClass
  public static void init() {
    Args.setParam(new String[]{}, TestConstants.TEST_CONF);
  }

  @AfterClass
  public static void destroy() {
    Args.clearParam();
  }

  @Before
  public void setUp() throws Exception {
    resetFixture();
  }

  private void resetFixture() throws Exception {
    handler = new ChainInventoryMsgHandler();
    delegate = mock(TronNetDelegate.class);
    sync = mock(SyncService.class);
    ReflectUtils.setFieldValue(handler, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(handler, "syncService", sync);
    ReflectUtils.setFieldValue(handler, "syncFetchBatchNum", 100L);
    when(delegate.getBlockLock()).thenReturn(new Object());
    when(delegate.getForkLock()).thenReturn(new Object());
    when(delegate.getHeadBlockId()).thenReturn(blockId(100));
    when(delegate.getKhaosDbHeadBlockId()).thenReturn(blockId(100));
    when(delegate.getSolidBlockId()).thenReturn(blockId(0));
    when(delegate.getGenesisBlockId()).thenReturn(blockId(0));
    when(delegate.getBlockTime(blockId(0))).thenReturn(System.currentTimeMillis() - 30_000_000L);
    when(delegate.containBlock(any())).thenAnswer(invocation ->
        ((BlockId) invocation.getArgument(0)).getNum() <= 100);
    when(delegate.getBlockIdByNum(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(invocation -> blockId(invocation.getArgument(0)));
    peer = PeerSyncTestSupport.peer(10001);
    peer.setHelloMessageReceive(helloMessage(100));
    peer.setTronState(TronState.SYNCING);
    peer.setNeedSyncFromPeer(true);
    peer.setNeedSyncFromUs(false);
    peer.setFetchAble(true);
    peer.setRemainNum(99);
    peer.setBlockRcvTime(7);
    request(blockId(0), blockId(50), blockId(100));
  }

  @Test
  public void testQueueChangedDuringProcessing() throws Exception {
    ChainInventoryMsgHandler handler = new ChainInventoryMsgHandler();
    TronNetDelegate delegate = Mockito.mock(TronNetDelegate.class);
    SyncService syncService = Mockito.mock(SyncService.class);
    ReflectUtils.setFieldValue(handler, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(handler, "syncService", syncService);

    BlockId parent = new BlockId(Sha256Hash.ZERO_HASH, 0);
    BlockId next = new BlockId(Sha256Hash.ZERO_HASH, 1);
    PeerConnection peer = Mockito.mock(PeerConnection.class);
    Mockito.when(peer.getHelloMessageReceive()).thenReturn(helloMessage(0));
    Mockito.doReturn(this.peer.getAdvInvReceive()).when(peer).getAdvInvReceive();
    Deque<BlockId> toFetch = Mockito.mock(Deque.class);
    LinkedList<BlockId> requested = new LinkedList<>();
    requested.add(parent);
    Mockito.when(peer.getSyncChainRequested())
        .thenReturn(new Pair<>(requested, System.currentTimeMillis()));
    Mockito.when(peer.getSyncBlockToFetch()).thenReturn(toFetch);
    Mockito.when(toFetch.peek()).thenReturn(next, (BlockId) null);
    Mockito.when(toFetch.isEmpty()).thenReturn(false, true);
    Mockito.when(toFetch.peekLast()).thenReturn(null);
    Mockito.when(delegate.getHeadBlockId()).thenReturn(parent);
    Mockito.when(delegate.getBlockLock()).thenReturn(new Object());
    Mockito.when(delegate.containBlock(next)).thenReturn(true);
    Mockito.when(toFetch.remove(next)).thenReturn(false);

    handler.processMessage(peer, new ChainInventoryMessage(
        java.util.Arrays.asList(parent, next), 0L));

    Mockito.verify(toFetch).pollLast();
    Mockito.verify(peer, Mockito.never()).setBlockBothHave(Mockito.any());
  }

  @Test
  public void testProcessMessage() throws Exception {
    ChainInventoryMessage msg = new ChainInventoryMessage(Collections.emptyList(), 0L);
    peer.setSyncChainRequested(null);
    Assert.assertEquals("not send syncBlockChainMsg", assertRejected(msg).getMessage());
    Assert.assertEquals("not send syncBlockChainMsg", assertRejected(
        new ChainInventoryMessage(Collections.singletonList(blockId(100)), 0L)).getMessage());

    request();
    Assert.assertEquals("blockIds is empty", assertRejected(msg).getMessage());

    int size = (int) NetConstants.SYNC_FETCH_BATCH_NUM + 2;
    msg = new ChainInventoryMessage(range(100, size), 0L);
    Assert.assertEquals("big blockIds size: " + size, assertRejected(msg).getMessage());

    size = (int) NetConstants.SYNC_FETCH_BATCH_NUM / 100;
    msg = new ChainInventoryMessage(range(100, size), 100L);
    Assert.assertEquals("remain: 100, blockIds size: " + size, assertRejected(msg).getMessage());
    Assert.assertNotNull(msg.toString());
    Assert.assertNull(msg.getAnswerMessage());
  }

  @Test
  public void testKnownSummaryBlockCompletesDownloadAndPreservesUploadDirection() throws Exception {
    for (long height : new long[]{0, 50, 100}) {
      for (boolean needSyncFromUs : new boolean[]{false, true}) {
        resetFixture();
        peer.setHelloMessageReceive(helloMessage(height));
        peer.setNeedSyncFromUs(needSyncFromUs);
        try {
          respond(0, blockId(height));

          assertDownloadCompleted();
          Assert.assertEquals(needSyncFromUs, peer.isNeedSyncFromUs());
          Assert.assertEquals(!needSyncFromUs, peer.isSyncFinish());
        } catch (Exception | AssertionError e) {
          throw new AssertionError("height=" + height + ", needSyncFromUs=" + needSyncFromUs, e);
        }
      }
    }
  }

  @Test
  public void testSingleBlockBelowHelloHeadIsRejected() throws Exception {
    for (long height : new long[]{50, 100, 199}) {
      for (boolean needSyncFromUs : new boolean[]{false, true}) {
        resetFixture();
        peer.setHelloMessageReceive(helloMessage(200));
        peer.setNeedSyncFromUs(needSyncFromUs);
        request(blockId(0), blockId(50), blockId(100), blockId(199));

        assertRejected(new ChainInventoryMessage(Collections.singletonList(blockId(height)), 0L),
            TypeEnum.SYNC_FAILED);
        Assert.assertFalse(peer.isSyncFinish());
      }
    }
  }

  @Test
  public void testKnownTerminalResponseBelowPriorBlockInventoryIsRejected() throws Exception {
    for (List<BlockId> ids : Arrays.asList(Collections.singletonList(blockId(100)),
        Arrays.asList(blockId(99), blockId(100)))) {
      resetFixture();
      request(blockId(0), blockId(50), ids.get(0));
      peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
          peer.getSyncChainRequested().getValue() - 1);

      P2pException exception = assertRejected(new ChainInventoryMessage(ids, 0L),
          TypeEnum.SYNC_FAILED);

      Assert.assertEquals("lastNum " + ids.get(ids.size() - 1).getNum()
          + " (remainNum=0) is below advertised block 102", exception.getMessage());
    }
  }

  @Test
  public void testKnownTerminalBlockOneBelowInventoryCompletesDownload() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(101), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(100));

    assertDownloadCompleted();
    verify(sync, never()).syncNext(any());
    verify(sync, never()).setFetchFlag(true);
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testKnownMultiBlockOneBelowInventoryRequestsFinalSummary() throws Exception {
    request(blockId(0), blockId(50), blockId(99));
    peer.getAdvInvReceive().put(new Item(blockId(101), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(99), blockId(100));

    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertTrue(peer.getSyncBlockToFetch().isEmpty());
    Assert.assertEquals(blockId(100), peer.getBlockBothHave());
    verify(sync).syncNext(peer);
    verify(sync, never()).setFetchFlag(true);
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalResponseIgnoresNegativeBlockInventory() throws Exception {
    for (long height : new long[]{-1L, Long.MIN_VALUE}) {
      resetFixture();
      peer.getAdvInvReceive().put(new Item(blockId(height), InventoryType.BLOCK),
          peer.getSyncChainRequested().getValue() - 1);

      respond(0, blockId(100));

      assertDownloadCompleted();
      verify(peer, never()).disconnect(any());
    }
  }

  @Test
  public void testTerminalResponseBelowPriorInventoryFetchesMissingBlocks() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(103), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(100), blockId(101));

    Assert.assertEquals(Collections.singletonList(blockId(101)),
        new ArrayList<>(peer.getSyncBlockToFetch()));
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(TronState.SYNCING, peer.getTronState());
    Assert.assertNull(peer.getSyncChainRequested());
    verify(sync).setFetchFlag(true);
    verify(sync, never()).syncNext(any());
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testKnownTerminalBlockOutsideSummaryBelowPriorInventoryIsRejected() throws Exception {
    peer.setHelloMessageReceive(helloMessage(99));
    request(blockId(0), blockId(51), blockId(76), blockId(89), blockId(95), blockId(98),
        blockId(100));
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    P2pException exception = assertRejected(
        new ChainInventoryMessage(Arrays.asList(blockId(98), blockId(99)), 0L),
        TypeEnum.SYNC_FAILED);

    Assert.assertEquals("lastNum 99 (remainNum=0) is below advertised block 102",
        exception.getMessage());
  }

  @Test
  public void testKnownTerminalBlockRejectsUnknownIntermediateBlock() throws Exception {
    BlockId unknown99 = new BlockId(Sha256Hash.of(new byte[]{1}), 99);
    BlockId fork100 = new BlockId(Sha256Hash.of(new byte[]{2}), 100);
    for (BlockId lastBlockId : Arrays.asList(blockId(100), fork100)) {
      resetFixture();
      when(delegate.containBlock(unknown99)).thenReturn(false);
      when(delegate.containBlock(lastBlockId)).thenReturn(true);
      when(delegate.containBlockInMainChain(lastBlockId))
          .thenReturn(lastBlockId.equals(blockId(100)));
      request(blockId(0), blockId(50), blockId(98));
      peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
          peer.getSyncChainRequested().getValue() - 1);

      P2pException exception = assertRejected(
          new ChainInventoryMessage(Arrays.asList(blockId(98), unknown99, lastBlockId), 0L),
          TypeEnum.SYNC_FAILED);

      Assert.assertEquals("lastNum 100 (remainNum=0) is below advertised block 102",
          exception.getMessage());
    }
  }

  @Test
  public void testTerminalResponseBelowPriorInventoryFetchesUnknownForkBlocks() throws Exception {
    BlockId fork99 = new BlockId(Sha256Hash.of(new byte[]{1}), 99);
    BlockId fork100 = new BlockId(Sha256Hash.of(new byte[]{2}), 100);
    when(delegate.containBlock(fork99)).thenReturn(false);
    when(delegate.containBlock(fork100)).thenReturn(false);
    request(blockId(0), blockId(50), blockId(98));
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(98), fork99, fork100);

    Assert.assertEquals(Arrays.asList(fork99, fork100),
        new ArrayList<>(peer.getSyncBlockToFetch()));
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    verify(sync).setFetchFlag(true);
    verify(sync, never()).syncNext(any());
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalInventoryContradictionDisconnectsWithSyncFail() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);
    Pair<Deque<BlockId>, Long> requested = peer.getSyncChainRequested();
    P2pEventHandlerImpl events = new P2pEventHandlerImpl();
    ReflectUtils.setFieldValue(events, "chainInventoryMsgHandler", handler);
    ChainInventoryMessage response = new ChainInventoryMessage(
        Collections.singletonList(blockId(100)), 0L);

    ReflectUtils.invokeMethod(events, "processMessage",
        new Class<?>[]{PeerConnection.class, byte[].class}, peer, response.getSendBytes());

    verify(peer).disconnect(ReasonCode.SYNC_FAIL);
    verify(peer, never()).disconnect(ReasonCode.BAD_PROTOCOL);
    Assert.assertSame(requested, peer.getSyncChainRequested());
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(TronState.SYNCING, peer.getTronState());
    verify(sync, never()).syncNext(any());
    verify(sync, never()).setFetchFlag(true);
  }

  @Test
  public void testTerminalResponseReachesPriorAdvertisedBlock() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(101), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(100), blockId(101));

    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(Collections.singletonList(blockId(101)),
        new ArrayList<>(peer.getSyncBlockToFetch()));
    verify(sync).setFetchFlag(true);
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalResponseIgnoresInventoryAfterRequest() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() + 1);

    respond(0, blockId(100));

    assertDownloadCompleted();
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalResponseIgnoresStaleBlockInventory() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.BLOCK),
        peer.getSyncChainRequested().getValue() - NetConstants.ADV_TIME_OUT - 1);

    respond(0, blockId(100));

    assertDownloadCompleted();
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalResponseIgnoresTransactionInventory() throws Exception {
    peer.getAdvInvReceive().put(new Item(blockId(102), InventoryType.TRX),
        peer.getSyncChainRequested().getValue() - 1);

    respond(0, blockId(100));

    assertDownloadCompleted();
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testPagedResponseCanEndBelowPriorAdvertisedBlock() throws Exception {
    List<BlockId> ids = range(100, (int) NetConstants.SYNC_FETCH_BATCH_NUM + 1);
    peer.getAdvInvReceive().put(new Item(blockId(ids.get(ids.size() - 1).getNum() + 10),
        InventoryType.BLOCK), peer.getSyncChainRequested().getValue() - 1);

    handler.processMessage(peer, new ChainInventoryMessage(ids, 10L));

    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(10, peer.getRemainNum());
    verify(sync).setFetchFlag(true);
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testTerminalMultiBlockBelowHelloHeadIsRejected() throws Exception {
    for (int size : new int[]{2, 3, (int) NetConstants.SYNC_FETCH_BATCH_NUM + 1}) {
      resetFixture();
      List<BlockId> ids = range(50, size);
      peer.setHelloMessageReceive(helloMessage(ids.get(ids.size() - 1).getNum() + 1));
      peer.setBlockBothHave(blockId(50));
      peer.getSyncBlockToFetch().add(blockId(101));

      assertRejected(new ChainInventoryMessage(ids, 0L), TypeEnum.SYNC_FAILED);
    }
  }

  @Test
  public void testTerminalResponseBelowHelloHeadDisconnectsWithSyncFail() throws Exception {
    for (int size : new int[]{1, 2, 3}) {
      resetFixture();
      peer.setHelloMessageReceive(helloMessage(200));
      Pair<Deque<BlockId>, Long> requested = peer.getSyncChainRequested();
      P2pEventHandlerImpl events = new P2pEventHandlerImpl();
      ReflectUtils.setFieldValue(events, "chainInventoryMsgHandler", handler);
      ChainInventoryMessage response = new ChainInventoryMessage(range(50, size), 0L);

      ReflectUtils.invokeMethod(events, "processMessage",
          new Class<?>[]{PeerConnection.class, byte[].class}, peer, response.getSendBytes());

      verify(peer).disconnect(ReasonCode.SYNC_FAIL);
      verify(peer, never()).disconnect(ReasonCode.BAD_PROTOCOL);
      Assert.assertSame(requested, peer.getSyncChainRequested());
      Assert.assertTrue(peer.isNeedSyncFromPeer());
      Assert.assertEquals(TronState.SYNCING, peer.getTronState());
      verify(sync, never()).syncNext(any());
      verify(sync, never()).setFetchFlag(true);
    }
  }

  @Test
  public void testSingleBlockAboveHelloHeadCompletesDownload() throws Exception {
    peer.setHelloMessageReceive(helloMessage(99));

    respond(0, blockId(100));

    assertDownloadCompleted();
    Assert.assertTrue(peer.isSyncFinish());
  }

  @Test
  public void testKnownResponseCompletesDownloadAfterHeadAdvances() throws Exception {
    when(delegate.getHeadBlockId()).thenReturn(blockId(101));

    respond(0, blockId(100));

    assertDownloadCompleted();
    Assert.assertFalse(peer.isNeedSyncFromUs());
  }

  @Test
  public void testSingleBlockReplyFromExistingPeerKeepsInventoryFlow() throws Exception {
    // The remote peer still believes it is ahead based on Hello. Our summary now includes
    // newer blocks learned from another connection; replying does not start a remote download.
    peer.setHelloMessageReceive(helloMessage(50));
    PeerConnection remotePeer = PeerSyncTestSupport.peer(10002);
    remotePeer.setNeedSyncFromPeer(false);
    remotePeer.setNeedSyncFromUs(true);
    TronNetDelegate remoteDelegate = mock(TronNetDelegate.class);
    when(remoteDelegate.getHeadBlockId()).thenReturn(blockId(50));
    when(remoteDelegate.containBlockInMainChain(any())).thenAnswer(invocation ->
        ((BlockId) invocation.getArgument(0)).getNum() <= 50);
    SyncBlockChainMsgHandler remoteHandler = new SyncBlockChainMsgHandler();
    ReflectUtils.setFieldValue(remoteHandler, "tronNetDelegate", remoteDelegate);

    remoteHandler.processMessage(remotePeer,
        new SyncBlockChainMessage(new ArrayList<>(peer.getSyncChainRequested().getKey())));

    ArgumentCaptor<Message> reply = ArgumentCaptor.forClass(Message.class);
    verify(remotePeer).sendMessage(reply.capture());
    Assert.assertTrue(reply.getValue() instanceof ChainInventoryMessage);
    ChainInventoryMessage response = new ChainInventoryMessage(reply.getValue().getData());
    Assert.assertEquals(Collections.singletonList(blockId(50)), response.getBlockIds());
    Assert.assertEquals(Long.valueOf(0), response.getRemainNum());
    handler.processMessage(peer, response);

    assertDownloadCompleted();
    Assert.assertTrue(peer.isSyncFinish());
    Assert.assertTrue(remotePeer.isSyncFinish());
    verify(remotePeer, never()).disconnect(any());

    InventoryMsgHandler inventoryHandler = new InventoryMsgHandler();
    AdvService adv = mock(AdvService.class);
    ReflectUtils.setFieldValue(inventoryHandler, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(inventoryHandler, "advService", adv);
    ReflectUtils.setFieldValue(inventoryHandler, "transactionsMsgHandler",
        mock(TransactionsMsgHandler.class));
    for (InventoryType type : Arrays.asList(InventoryType.BLOCK, InventoryType.TRX)) {
      Item item = new Item(blockId(101), type);
      inventoryHandler.processMessage(peer,
          new InventoryMessage(Collections.singletonList(item.getHash()), type));
      Assert.assertNotNull(peer.getAdvInvReceive().getIfPresent(item));
      verify(adv).addInv(item);
    }
    verify(peer, never()).disconnect(any());
  }

  @Test
  public void testPeerBehindCanStartAnotherDownloadLater() throws Exception {
    peer.setHelloMessageReceive(helloMessage(50));
    respond(0, blockId(50));
    SyncService service = new SyncService();
    ReflectUtils.setFieldValue(service, "tronNetDelegate", delegate);
    try {
      service.startSync(peer);

      Assert.assertEquals(TronState.SYNCING, peer.getTronState());
      Assert.assertTrue(peer.isNeedSyncFromPeer());
      Assert.assertNotNull(peer.getSyncChainRequested());
      Assert.assertEquals(blockId(100), peer.getSyncChainRequested().getKey().peekLast());
      verify(peer).sendMessage(any(SyncBlockChainMessage.class));
      verify(peer, never()).disconnect(any());
    } finally {
      service.close();
    }
  }

  @Test
  public void testUnknownQueuedTailStillRequiresBlockDownload() throws Exception {
    request(blockId(0), blockId(100), blockId(102));
    peer.getSyncBlockToFetch().addAll(Arrays.asList(blockId(101), blockId(102)));

    respond(0, blockId(102));

    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(TronState.SYNCING, peer.getTronState());
    Assert.assertEquals(2, peer.getSyncBlockToFetch().size());
    Assert.assertTrue(peer.isFetchAble());
    Assert.assertNull(peer.getSyncChainRequested());
    Assert.assertEquals(7, peer.getBlockRcvTime());
    verify(sync).setFetchFlag(true);
    verify(sync, never()).syncNext(any());
  }

  @Test
  public void testFinalMultiBlockResponseSchedulesFetch() throws Exception {
    respond(0, blockId(100), blockId(101), blockId(102));

    Assert.assertEquals(Arrays.asList(blockId(101), blockId(102)),
        new ArrayList<>(peer.getSyncBlockToFetch()));
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(TronState.SYNCING, peer.getTronState());
    Assert.assertEquals(0, peer.getRemainNum());
    Assert.assertEquals(7, peer.getBlockRcvTime());
    verify(sync).setFetchFlag(true);
    verify(sync, never()).syncNext(any());
  }

  @Test
  public void testKnownMultiBlockTerminalResponseRequestsFinalSummary() throws Exception {
    for (List<BlockId> blockIds : Arrays.asList(
        Arrays.asList(blockId(50), blockId(51)),
        Arrays.asList(blockId(50), blockId(51), blockId(52)))) {
      for (boolean needSyncFromUs : new boolean[]{false, true}) {
        resetFixture();
        BlockId lastBlock = blockIds.get(blockIds.size() - 1);
        peer.setHelloMessageReceive(helloMessage(lastBlock.getNum()));
        peer.setNeedSyncFromUs(needSyncFromUs);

        handler.processMessage(peer, new ChainInventoryMessage(blockIds, 0L));

        Assert.assertTrue(peer.isNeedSyncFromPeer());
        Assert.assertEquals(TronState.SYNCING, peer.getTronState());
        Assert.assertTrue(peer.isFetchAble());
        Assert.assertNull(peer.getSyncChainRequested());
        Assert.assertEquals(0, peer.getRemainNum());
        Assert.assertTrue(peer.getSyncBlockToFetch().isEmpty());
        Assert.assertEquals(lastBlock, peer.getBlockBothHave());
        Assert.assertEquals(needSyncFromUs, peer.isNeedSyncFromUs());
        Assert.assertFalse(peer.isSyncFinish());
        verify(sync).syncNext(peer);
        verify(sync, never()).setFetchFlag(true);
      }
    }
  }

  @Test
  public void testKnownMultiBlockResponseClearsRemoteUploadState() throws Exception {
    peer.setHelloMessageReceive(helloMessage(102));
    when(delegate.getHeadBlockId()).thenReturn(blockId(102));
    when(delegate.getKhaosDbHeadBlockId()).thenReturn(blockId(102));
    Mockito.doAnswer(invocation ->
        ((BlockId) invocation.getArgument(0)).getNum() <= 102)
        .when(delegate).containBlock(any());
    when(delegate.containBlockInMainChain(any())).thenAnswer(invocation ->
        ((BlockId) invocation.getArgument(0)).getNum() <= 102);
    SyncService localSync = new SyncService();
    ReflectUtils.setFieldValue(localSync, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(handler, "syncService", localSync);

    PeerConnection remotePeer = PeerSyncTestSupport.peer(10002);
    remotePeer.setNeedSyncFromPeer(false);
    TronNetDelegate remoteDelegate = mock(TronNetDelegate.class);
    when(remoteDelegate.getHeadBlockId()).thenReturn(blockId(102));
    when(remoteDelegate.containBlockInMainChain(any())).thenAnswer(invocation ->
        ((BlockId) invocation.getArgument(0)).getNum() <= 102);
    when(remoteDelegate.getBlockIdByNum(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(invocation -> blockId(invocation.getArgument(0)));
    SyncBlockChainMsgHandler remoteHandler = new SyncBlockChainMsgHandler();
    ReflectUtils.setFieldValue(remoteHandler, "tronNetDelegate", remoteDelegate);

    try {
      remoteHandler.processMessage(remotePeer,
          new SyncBlockChainMessage(new ArrayList<>(peer.getSyncChainRequested().getKey())));
      Assert.assertTrue(remotePeer.isNeedSyncFromUs());
      ArgumentCaptor<Message> firstReplies = ArgumentCaptor.forClass(Message.class);
      verify(remotePeer).sendMessage(firstReplies.capture());
      ChainInventoryMessage firstReply = new ChainInventoryMessage(
          firstReplies.getValue().getData());
      Assert.assertEquals(Arrays.asList(blockId(100), blockId(101), blockId(102)),
          firstReply.getBlockIds());

      handler.processMessage(peer, firstReply);
      Assert.assertTrue(peer.isNeedSyncFromPeer());
      ArgumentCaptor<SyncBlockChainMessage> summaries =
          ArgumentCaptor.forClass(SyncBlockChainMessage.class);
      verify(peer).sendMessage(summaries.capture());
      List<BlockId> updatedSummary = summaries.getValue().getBlockIds();
      Assert.assertEquals(blockId(102), updatedSummary.get(updatedSummary.size() - 1));

      remoteHandler.processMessage(remotePeer, summaries.getValue());
      ArgumentCaptor<Message> replies = ArgumentCaptor.forClass(Message.class);
      verify(remotePeer, times(2)).sendMessage(replies.capture());
      ChainInventoryMessage finalReply = new ChainInventoryMessage(
          replies.getAllValues().get(1).getData());
      Assert.assertEquals(Collections.singletonList(blockId(102)), finalReply.getBlockIds());
      Assert.assertFalse(remotePeer.isNeedSyncFromUs());
      handler.processMessage(peer, finalReply);

      Assert.assertTrue(peer.isSyncFinish());
      Assert.assertTrue(remotePeer.isSyncFinish());
      InventoryMsgHandler inventoryHandler = new InventoryMsgHandler();
      AdvService adv = mock(AdvService.class);
      ReflectUtils.setFieldValue(inventoryHandler, "tronNetDelegate", delegate);
      ReflectUtils.setFieldValue(inventoryHandler, "advService", adv);
      ReflectUtils.setFieldValue(inventoryHandler, "transactionsMsgHandler",
          mock(TransactionsMsgHandler.class));
      for (PeerConnection receivingPeer : Arrays.asList(peer, remotePeer)) {
        for (InventoryType type : Arrays.asList(InventoryType.BLOCK, InventoryType.TRX)) {
          Item item = new Item(blockId(103), type);
          inventoryHandler.processMessage(receivingPeer,
              new InventoryMessage(Collections.singletonList(item.getHash()), type));
          Assert.assertNotNull(receivingPeer.getAdvInvReceive().getIfPresent(item));
        }
      }
      for (InventoryType type : Arrays.asList(InventoryType.BLOCK, InventoryType.TRX)) {
        verify(adv, times(2)).addInv(new Item(blockId(103), type));
      }
    } finally {
      localSync.close();
    }
  }

  @Test
  public void testRepeatedKnownTerminalResponseIsRejected() throws Exception {
    peer.setHelloMessageReceive(helloMessage(52));
    respond(0, blockId(50), blockId(51), blockId(52));
    verify(sync).syncNext(peer);

    request(blockId(0), blockId(50), blockId(52));
    Pair<Deque<BlockId>, Long> requested = peer.getSyncChainRequested();
    long updateTime = peer.getBlockBothHaveUpdateTime();
    P2pException exception = Assert.assertThrows(P2pException.class,
        () -> respond(0, blockId(50), blockId(51), blockId(52)));

    Assert.assertEquals(TypeEnum.SYNC_FAILED, exception.getType());
    Assert.assertSame(requested, peer.getSyncChainRequested());
    Assert.assertEquals(updateTime, peer.getBlockBothHaveUpdateTime());
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    verify(sync).syncNext(peer);
  }

  @Test
  public void testReorgDuringSummaryResponseDisconnectsWithSyncFail() throws Exception {
    request(blockId(0), blockId(51), blockId(76), blockId(89), blockId(95), blockId(98),
        blockId(100));
    AtomicBoolean forkSwitched = new AtomicBoolean();
    TronNetDelegate remoteDelegate = mock(TronNetDelegate.class);
    when(remoteDelegate.getHeadBlockId()).thenReturn(blockId(100)).thenAnswer(invocation -> {
      // Capture the old head, then switch forks before locating the common ancestor.
      // Blocks below height 100 remain shared; the old block 100 leaves the main chain.
      forkSwitched.set(true);
      return blockId(100);
    });
    when(remoteDelegate.containBlockInMainChain(any())).thenAnswer(invocation -> {
      long height = ((BlockId) invocation.getArgument(0)).getNum();
      return height < 100 || (height == 100 && !forkSwitched.get());
    });
    when(remoteDelegate.getBlockIdByNum(org.mockito.ArgumentMatchers.anyLong()))
        .thenAnswer(invocation -> blockId(invocation.getArgument(0)));
    PeerConnection remotePeer = PeerSyncTestSupport.peer(10002);
    SyncBlockChainMsgHandler remoteHandler = new SyncBlockChainMsgHandler();
    ReflectUtils.setFieldValue(remoteHandler, "tronNetDelegate", remoteDelegate);

    remoteHandler.processMessage(remotePeer,
        new SyncBlockChainMessage(new ArrayList<>(peer.getSyncChainRequested().getKey())));

    ArgumentCaptor<Message> replies = ArgumentCaptor.forClass(Message.class);
    verify(remotePeer).sendMessage(replies.capture());
    ChainInventoryMessage response = new ChainInventoryMessage(replies.getValue().getData());
    Assert.assertTrue(forkSwitched.get());
    Assert.assertEquals(Arrays.asList(blockId(98), blockId(99), blockId(100)),
        response.getBlockIds());
    Assert.assertEquals(Long.valueOf(0), response.getRemainNum());
    P2pException exception = assertRejected(response, TypeEnum.SYNC_FAILED);
    Assert.assertTrue(exception.getMessage().startsWith("terminal block already in summary:"));

    P2pEventHandlerImpl events = new P2pEventHandlerImpl();
    ReflectUtils.setFieldValue(events, "chainInventoryMsgHandler", handler);
    ReflectUtils.invokeMethod(events, "processMessage",
        new Class<?>[]{PeerConnection.class, byte[].class}, peer, response.getSendBytes());

    verify(peer).disconnect(ReasonCode.SYNC_FAIL);
    verify(peer, never()).disconnect(ReasonCode.BAD_PROTOCOL);
  }

  @Test
  public void testPagedResponseBelowHelloHeadPreservesPendingBlocks() throws Exception {
    List<BlockId> firstPage = range(100, (int) NetConstants.SYNC_FETCH_BATCH_NUM + 1);
    peer.setHelloMessageReceive(helloMessage(firstPage.get(firstPage.size() - 1).getNum() + 2));

    handler.processMessage(peer, new ChainInventoryMessage(firstPage, 2L));
    Assert.assertEquals(NetConstants.SYNC_FETCH_BATCH_NUM, peer.getSyncBlockToFetch().size());
    Assert.assertEquals(2, peer.getRemainNum());
    verify(sync).setFetchFlag(true);

    BlockId tail = firstPage.get(firstPage.size() - 1);
    request(blockId(0), blockId(100), tail);
    respond(0, tail, blockId(tail.getNum() + 1), blockId(tail.getNum() + 2));

    Assert.assertEquals(NetConstants.SYNC_FETCH_BATCH_NUM + 2,
        peer.getSyncBlockToFetch().size());
    Assert.assertEquals(blockId(101), peer.getSyncBlockToFetch().peekFirst());
    Assert.assertEquals(blockId(tail.getNum() + 2), peer.getSyncBlockToFetch().peekLast());
    Assert.assertEquals(0, peer.getRemainNum());
    Assert.assertTrue(peer.isNeedSyncFromPeer());
    Assert.assertEquals(7, peer.getBlockRcvTime());
  }

  @Test
  public void testSingleBlockWithRemainingBlocksIsRejected() throws Exception {
    assertRejected(new ChainInventoryMessage(Arrays.asList(blockId(50)), 1L));
  }

  @Test
  public void testInvalidRemainingCountsAreRejectedForFullBatch() throws Exception {
    for (long remain : new long[]{-1, Long.MAX_VALUE, 100_000}) {
      resetFixture();
      assertRejected(new ChainInventoryMessage(range(100,
          (int) NetConstants.SYNC_FETCH_BATCH_NUM), remain));
    }
  }

  @Test
  public void testKnownBlockOutsideSummaryIsRejected() throws Exception {
    assertRejected(new ChainInventoryMessage(Arrays.asList(blockId(75)), 0L));
  }

  @Test
  public void testSameHeightDifferentHashIsRejected() throws Exception {
    byte[] hash = new byte[Sha256Hash.LENGTH];
    hash[31] = 1;
    assertRejected(new ChainInventoryMessage(
        Arrays.asList(new BlockId(Sha256Hash.wrap(hash), 100)), 0L));
  }

  @Test
  public void testDiscontinuousResponseIsRejected() throws Exception {
    assertRejected(new ChainInventoryMessage(Arrays.asList(blockId(100), blockId(102)), 0L));
  }

  @Test
  public void testQueueReplacementAndCleanupWakeupAreMadeUnderBlockLock() throws Exception {
    Object blockLock = new Object();
    when(delegate.getBlockLock()).thenReturn(blockLock);
    Deque<BlockId> queue = Mockito.spy(new LinkedList<>(
        Arrays.asList(blockId(101), blockId(102))));
    peer.setSyncBlockToFetch(queue);
    AtomicBoolean trimmed = new AtomicBoolean();
    AtomicBoolean appended = new AtomicBoolean();
    Mockito.doAnswer(invocation -> {
      Assert.assertTrue(Thread.holdsLock(blockLock));
      trimmed.set(true);
      return invocation.callRealMethod();
    }).when(queue).pollLast();
    Mockito.doAnswer(invocation -> {
      Assert.assertTrue(Thread.holdsLock(blockLock));
      appended.set(true);
      return invocation.callRealMethod();
    }).when(queue).addAll(any());
    Mockito.doAnswer(invocation -> {
      Assert.assertTrue(Thread.holdsLock(blockLock));
      return null;
    }).when(sync).setHandleFlag(true);

    respond(0, blockId(100), blockId(101));

    Assert.assertTrue(trimmed.get());
    Assert.assertTrue(appended.get());
    verify(sync).setHandleFlag(true);
  }

  @Test
  public void testFetchFlagDecisionIsMadeUnderBlockLock() throws Exception {
    Object blockLock = new Object();
    AtomicBoolean fetchAbleSetUnderLock = new AtomicBoolean();
    AtomicBoolean fetchFlagSetUnderLock = new AtomicBoolean();
    when(delegate.getBlockLock()).thenReturn(blockLock);
    Mockito.doAnswer(invocation -> {
      if (invocation.getArgument(0)) {
        fetchAbleSetUnderLock.set(Thread.holdsLock(blockLock));
      }
      return invocation.callRealMethod();
    }).when(peer).setFetchAble(Mockito.anyBoolean());
    Mockito.doAnswer(invocation -> {
      fetchFlagSetUnderLock.set(Thread.holdsLock(blockLock));
      return null;
    }).when(sync).setFetchFlag(true);

    respond(0, blockId(100), blockId(101));

    Assert.assertTrue(fetchAbleSetUnderLock.get());
    Assert.assertTrue(fetchFlagSetUnderLock.get());
  }

  @Test
  public void testSyncNextDecisionIsMadeUnderBlockLock() throws Exception {
    Object blockLock = new Object();
    AtomicBoolean fetchAbleSetUnderLock = new AtomicBoolean();
    AtomicBoolean syncNextCalledUnderLock = new AtomicBoolean();
    when(delegate.getBlockLock()).thenReturn(blockLock);
    ReflectUtils.setFieldValue(handler, "syncFetchBatchNum", Long.MAX_VALUE);
    Mockito.doAnswer(invocation -> {
      if (invocation.getArgument(0)) {
        fetchAbleSetUnderLock.set(Thread.holdsLock(blockLock));
      }
      return invocation.callRealMethod();
    }).when(peer).setFetchAble(Mockito.anyBoolean());
    Mockito.doAnswer(invocation -> {
      syncNextCalledUnderLock.set(Thread.holdsLock(blockLock));
      return null;
    }).when(sync).syncNext(peer);

    handler.processMessage(peer, new ChainInventoryMessage(
        range(100, (int) NetConstants.SYNC_FETCH_BATCH_NUM), 1L));

    Assert.assertTrue(fetchAbleSetUnderLock.get());
    Assert.assertTrue(syncNextCalledUnderLock.get());
  }

  private void request(BlockId... ids) {
    peer.setSyncChainRequested(new Pair<>(new LinkedList<>(Arrays.asList(ids)),
        System.currentTimeMillis()));
  }

  private void respond(long remain, BlockId... ids) throws Exception {
    handler.processMessage(peer, new ChainInventoryMessage(Arrays.asList(ids), remain));
  }

  private void assertDownloadCompleted() {
    Assert.assertFalse(peer.isNeedSyncFromPeer());
    Assert.assertEquals(TronState.SYNC_COMPLETED, peer.getTronState());
    Assert.assertNull(peer.getSyncChainRequested());
    Assert.assertFalse(peer.isFetchAble());
    Assert.assertEquals(0, peer.getRemainNum());
    Assert.assertEquals(7, peer.getBlockRcvTime());
    verify(sync, never()).syncNext(any());
    verify(sync, never()).setFetchFlag(true);
  }

  private P2pException assertRejected(ChainInventoryMessage message) {
    return assertRejected(message, TypeEnum.BAD_MESSAGE);
  }

  private P2pException assertRejected(ChainInventoryMessage message, TypeEnum expectedType) {
    String context = message.toString();
    Pair<Deque<BlockId>, Long> requested = peer.getSyncChainRequested();
    BlockId blockBothHave = peer.getBlockBothHave();
    List<BlockId> pendingBlocks = new ArrayList<>(peer.getSyncBlockToFetch());
    boolean needSyncFromUs = peer.isNeedSyncFromUs();
    long blockBothHaveUpdateTime = peer.getBlockBothHaveUpdateTime();
    P2pException exception = Assert.assertThrows(context, P2pException.class,
        () -> handler.processMessage(peer, message));
    Assert.assertEquals(context, expectedType, exception.getType());
    Assert.assertSame(context, requested, peer.getSyncChainRequested());
    Assert.assertTrue(context, peer.isNeedSyncFromPeer());
    Assert.assertEquals(context, needSyncFromUs, peer.isNeedSyncFromUs());
    Assert.assertEquals(context, blockBothHave, peer.getBlockBothHave());
    Assert.assertEquals(context, pendingBlocks, new ArrayList<>(peer.getSyncBlockToFetch()));
    Assert.assertEquals(context, blockBothHaveUpdateTime, peer.getBlockBothHaveUpdateTime());
    Assert.assertTrue(context, peer.isFetchAble());
    Assert.assertEquals(context, TronState.SYNCING, peer.getTronState());
    Assert.assertEquals(context, 99, peer.getRemainNum());
    Assert.assertEquals(context, 7, peer.getBlockRcvTime());
    verify(sync, never()).syncNext(any());
    verify(sync, never()).setFetchFlag(true);
    return exception;
  }

  private List<BlockId> range(long first, int size) {
    List<BlockId> ids = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      ids.add(blockId(first + i));
    }
    return ids;
  }

  @Test
  public void testNegativeRemainNumRejected() throws Exception {
    assertCheckRejects(createContinuousBlockIds(0L), -1L);
  }

  @Test
  public void testRemainNumOverflowRejected() throws Exception {
    assertCheckRejects(createContinuousBlockIds(
        Long.MAX_VALUE - NetConstants.SYNC_FETCH_BATCH_NUM + 1), 1L);
  }

  private void assertCheckRejects(List<BlockId> ids, long remainNum) throws Exception {
    ChainInventoryMsgHandler messageHandler = new ChainInventoryMsgHandler();
    TronNetDelegate tronNetDelegate = Mockito.mock(TronNetDelegate.class);
    ReflectUtils.setFieldValue(messageHandler, "tronNetDelegate", tronNetDelegate);
    Mockito.when(tronNetDelegate.getHeadBlockId()).thenReturn(
        new BlockId(Sha256Hash.ZERO_HASH, 1L));
    Mockito.when(tronNetDelegate.getSolidBlockId()).thenReturn(
        new BlockId(Sha256Hash.ZERO_HASH, 1L));
    Mockito.when(tronNetDelegate.getBlockTime(Mockito.any())).thenReturn(0L);

    PeerConnection connection = Mockito.mock(PeerConnection.class);
    LinkedList<BlockId> requestedIds = new LinkedList<>();
    requestedIds.add(ids.get(0));
    Mockito.when(connection.getSyncChainRequested()).thenReturn(
        new Pair<>(requestedIds, System.currentTimeMillis()));

    Method check = ChainInventoryMsgHandler.class.getDeclaredMethod(
        "check", PeerConnection.class, ChainInventoryMessage.class);
    check.setAccessible(true);
    try {
      check.invoke(messageHandler, connection, new ChainInventoryMessage(ids, remainNum));
      Assert.fail("Expected invalid remainNum to be rejected");
    } catch (InvocationTargetException e) {
      Assert.assertTrue(e.getCause() instanceof P2pException);
      Assert.assertEquals(P2pException.TypeEnum.BAD_MESSAGE,
          ((P2pException) e.getCause()).getType());
    }
  }

  private List<BlockId> createContinuousBlockIds(long firstNum) {
    List<BlockId> ids = new ArrayList<>();
    for (int i = 0; i < NetConstants.SYNC_FETCH_BATCH_NUM; i++) {
      ids.add(new BlockId(Sha256Hash.ZERO_HASH, firstNum + i));
    }
    return ids;
  }

}
