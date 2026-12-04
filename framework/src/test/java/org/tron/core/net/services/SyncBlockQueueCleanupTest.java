package org.tron.core.net.services;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.tron.core.net.PeerSyncTestSupport.blockId;
import static org.tron.core.net.PeerSyncTestSupport.helloMessage;

import com.google.common.cache.Cache;
import com.google.protobuf.ByteString;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Assert;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.tron.common.TestConstants;
import org.tron.common.overlay.message.Message;
import org.tron.common.utils.Pair;
import org.tron.common.utils.ReflectUtils;
import org.tron.common.utils.Sha256Hash;
import org.tron.core.capsule.BlockCapsule;
import org.tron.core.capsule.BlockCapsule.BlockId;
import org.tron.core.config.args.Args;
import org.tron.core.net.PeerSyncTestSupport;
import org.tron.core.net.TronNetDelegate;
import org.tron.core.net.message.adv.BlockMessage;
import org.tron.core.net.message.sync.ChainInventoryMessage;
import org.tron.core.net.messagehandler.BlockMsgHandler;
import org.tron.core.net.messagehandler.ChainInventoryMsgHandler;
import org.tron.core.net.messagehandler.PbftDataSyncHandler;
import org.tron.core.net.peer.Item;
import org.tron.core.net.peer.PeerConnection;
import org.tron.core.net.peer.TronState;
import org.tron.core.net.service.sync.SyncService;
import org.tron.core.net.service.sync.UnparsedBlock;
import org.tron.protos.Protocol;
import org.tron.protos.Protocol.Inventory.InventoryType;

public class SyncBlockQueueCleanupTest {

  private SyncService sync;
  private TronNetDelegate delegate;
  private PeerConnection source;
  private ChainInventoryMsgHandler inventory;
  private BlockMsgHandler ingress;
  private Cache<BlockId, PeerConnection> requests;
  private Map<UnparsedBlock, PeerConnection> waiting;
  private Runnable fetchTick;
  private Runnable handleTick;
  private MockedStatic<Message> messages;
  private BlockCapsule oldFirst;
  private BlockCapsule oldLast;
  private BlockCapsule replacement;

  @BeforeClass
  public static void init() {
    Args.setParam(new String[]{}, TestConstants.TEST_CONF);
  }

  @AfterClass
  public static void destroy() {
    Args.clearParam();
  }

  @Before
  @SuppressWarnings("unchecked")
  public void setUp() throws Exception {
    messages = Mockito.mockStatic(Message.class, Mockito.CALLS_REAL_METHODS);
    messages.when(Message::isFilter).thenReturn(false);
    sync = new SyncService();
    delegate = mock(TronNetDelegate.class);
    source = PeerSyncTestSupport.peer(10001);
    source.setHelloMessageReceive(helloMessage(100));
    source.setTronState(TronState.SYNCING);
    source.setNeedSyncFromUs(false);
    source.setFetchAble(true);
    oldFirst = block(101, blockId(100), 1);
    oldLast = block(102, oldFirst.getBlockId(), 1);
    replacement = block(101, blockId(100), 2);
    source.getSyncBlockToFetch().addAll(Arrays.asList(oldFirst.getBlockId(), oldLast.getBlockId()));

    AtomicReference<BlockId> head = new AtomicReference<>(blockId(100));
    Set<BlockId> known = new HashSet<>(Arrays.asList(blockId(0), blockId(100)));
    when(delegate.getActivePeer()).thenReturn(Collections.singletonList(source));
    when(delegate.getBlockLock()).thenReturn(new Object());
    when(delegate.getForkLock()).thenReturn(new Object());
    when(delegate.getSolidBlockId()).thenReturn(blockId(90));
    when(delegate.getHeadBlockId()).thenAnswer(invocation -> head.get());
    when(delegate.getKhaosDbHeadBlockId()).thenAnswer(invocation -> head.get());
    when(delegate.getGenesisBlockId()).thenReturn(blockId(0));
    when(delegate.getBlockIdByNum(anyLong()))
        .thenAnswer(invocation -> blockId(invocation.getArgument(0)));
    when(delegate.getBlockTime(any())).thenReturn(System.currentTimeMillis() - 300_000L);
    when(delegate.containBlock(any()))
        .thenAnswer(invocation -> known.contains(invocation.getArgument(0)));
    when(delegate.containBlockInMainChain(any()))
        .thenAnswer(invocation -> known.contains(invocation.getArgument(0)));
    Mockito.doAnswer(invocation -> {
      BlockCapsule block = invocation.getArgument(0);
      head.set(block.getBlockId());
      known.add(block.getBlockId());
      return null;
    }).when(delegate).processBlock(any(BlockCapsule.class), eq(true));
    ReflectUtils.setFieldValue(sync, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(sync, "pbftDataSyncHandler", mock(PbftDataSyncHandler.class));
    ReflectUtils.setFieldValue(sync, "maxPendingBlockSize", 1);
    requests = (Cache<BlockId, PeerConnection>)
        ReflectUtils.getFieldObject(sync, "requestBlockIds");
    waiting = (Map<UnparsedBlock, PeerConnection>)
        ReflectUtils.getFieldObject(sync, "blockWaitToProcess");
    inventory = new ChainInventoryMsgHandler();
    ReflectUtils.setFieldValue(inventory, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(inventory, "syncService", sync);
    ingress = new BlockMsgHandler();
    ReflectUtils.setFieldValue(ingress, "tronNetDelegate", delegate);
    ReflectUtils.setFieldValue(ingress, "syncService", sync);
    ReflectUtils.setFieldValue(ingress, "fastForward", false);

    ScheduledExecutorService fetch = replaceExecutor("fetchExecutor");
    ScheduledExecutorService handle = replaceExecutor("blockHandleExecutor");
    sync.init();
    ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
    verify(fetch).scheduleWithFixedDelay(task.capture(), eq(10L), eq(1L), eq(TimeUnit.SECONDS));
    fetchTick = task.getValue();
    verify(handle).scheduleWithFixedDelay(task.capture(), eq(10000L), eq(100L),
        eq(TimeUnit.MILLISECONDS));
    handleTick = task.getValue();
  }

  @After
  public void tearDown() {
    sync.close();
    messages.close();
  }

  @Test
  public void trimmedReceivedBlockReleasesWindowAndRestoresLiveFetching() throws Exception {
    assertTrimmedBlockIsReleased(false);
  }

  @Test
  public void trimmedWaitingBlockReleasesWindowAndRestoresLiveFetching() throws Exception {
    assertTrimmedBlockIsReleased(true);
  }

  private void assertTrimmedBlockIsReleased(boolean alreadyWaiting) throws Exception {
    receiveOldBlock();
    if (alreadyWaiting) {
      handleTick.run();
      Assert.assertEquals(1, waiting.size());
    }
    trimQueue();
    fetchTick.run();
    Assert.assertTrue("The received old block still fills the window",
        source.getSyncBlockRequested().isEmpty());

    // Run the real scheduled task: queue changes must wake it without another block arriving.
    handleTick.run();
    Assert.assertTrue(waiting.isEmpty());
    Assert.assertTrue(source.getSyncBlockInProcess().isEmpty());
    Assert.assertNull(requests.getIfPresent(oldLast.getBlockId()));
    fetchTick.run();
    Assert.assertTrue(source.getSyncBlockRequested().containsKey(replacement.getBlockId()));

    ingress.processMessage(source, new BlockMessage(replacement));
    handleTick.run();
    Assert.assertNotNull(source.getSyncChainRequested());
    inventory.processMessage(source, new ChainInventoryMessage(
        Collections.singletonList(replacement.getBlockId()), 0L));
    Assert.assertTrue(source.isSyncFinish());
    Item next = new Item(blockId(102), InventoryType.BLOCK);
    long now = System.currentTimeMillis();
    source.getAdvInvReceive().put(next, now);
    Assert.assertTrue(source.canFetchBlock(next, now));
    verify(source, Mockito.never()).disconnect(any());
  }

  @Test
  public void blockNeededBehindAnotherPeersQueueHeadIsRetained() throws Exception {
    receiveOldBlock();
    handleTick.run();
    PeerConnection other = PeerSyncTestSupport.peer(10002);
    other.getSyncBlockToFetch().addAll(
        Arrays.asList(blockId(101), oldLast.getBlockId(), blockId(103)));
    when(delegate.getActivePeer()).thenReturn(Arrays.asList(source, other));

    trimQueue();
    handleTick.run();
    Assert.assertEquals(1, waiting.size());
    Assert.assertTrue(source.getSyncBlockInProcess().contains(oldLast.getBlockId()));
    Assert.assertSame(source, requests.getIfPresent(oldLast.getBlockId()));
    verify(delegate, Mockito.never()).processBlock(any(BlockCapsule.class), Mockito.anyBoolean());

    other.getSyncBlockToFetch().poll();
    ReflectUtils.setFieldValue(sync, "handleFlag", true);
    handleTick.run();
    verify(delegate).processBlock(any(BlockCapsule.class), eq(true));
    Assert.assertTrue(waiting.isEmpty());
    Assert.assertTrue(source.getSyncBlockInProcess().isEmpty());
    Assert.assertEquals(blockId(103), other.getSyncBlockToFetch().peek());
  }

  @Test
  public void orphanCleanupPreservesReassignedRequestReservation() throws Exception {
    receiveOldBlock();
    PeerConnection other = PeerSyncTestSupport.peer(10002);
    requests.put(oldLast.getBlockId(), other);

    trimQueue();
    handleTick.run();

    Assert.assertSame(other, requests.getIfPresent(oldLast.getBlockId()));
    Assert.assertTrue(source.getSyncBlockInProcess().isEmpty());
    Assert.assertTrue(waiting.isEmpty());
  }

  @Test
  public void trimmedOutstandingResponseIsAcceptedAndThenReleased() throws Exception {
    source.getSyncBlockRequested().put(oldLast.getBlockId(), System.currentTimeMillis());
    requests.put(oldLast.getBlockId(), source);
    trimQueue();
    handleTick.run();
    Assert.assertTrue(source.getSyncBlockRequested().containsKey(oldLast.getBlockId()));

    ingress.processMessage(source, new BlockMessage(oldLast));
    handleTick.run();

    Assert.assertTrue(source.getSyncBlockRequested().isEmpty());
    Assert.assertTrue(source.getSyncBlockInProcess().isEmpty());
    Assert.assertTrue(waiting.isEmpty());
    Assert.assertNull(requests.getIfPresent(oldLast.getBlockId()));
    verify(source, Mockito.never()).disconnect(any());
  }

  @Test
  public void restartingSyncWakesCleanupOfTheClearedQueue() throws Exception {
    receiveOldBlock();
    handleTick.run();
    source.setTronState(TronState.SYNC_COMPLETED);

    sync.startSync(source);
    handleTick.run();

    Assert.assertTrue(source.getSyncBlockToFetch().isEmpty());
    Assert.assertTrue(source.getSyncBlockInProcess().isEmpty());
    Assert.assertTrue(waiting.isEmpty());
    Assert.assertNull(requests.getIfPresent(oldLast.getBlockId()));
  }

  private void receiveOldBlock() throws Exception {
    source.getSyncBlockRequested().put(oldLast.getBlockId(), System.currentTimeMillis());
    requests.put(oldLast.getBlockId(), source);
    ingress.processMessage(source, new BlockMessage(oldLast));
    Assert.assertTrue(source.getSyncBlockInProcess().contains(oldLast.getBlockId()));
  }

  private void trimQueue() throws Exception {
    source.setSyncChainRequested(new Pair<>(new LinkedList<>(
        Arrays.asList(blockId(100), oldLast.getBlockId())), System.currentTimeMillis()));
    inventory.processMessage(source, new ChainInventoryMessage(
        Arrays.asList(blockId(100), replacement.getBlockId()), 0L));
    Assert.assertEquals(Collections.singletonList(replacement.getBlockId()),
        new LinkedList<>(source.getSyncBlockToFetch()));
  }

  private ScheduledExecutorService replaceExecutor(String field) throws Exception {
    ((ScheduledExecutorService) ReflectUtils.getFieldObject(sync, field)).shutdown();
    ScheduledExecutorService executor = mock(ScheduledExecutorService.class);
    when(executor.awaitTermination(anyLong(), any(TimeUnit.class))).thenReturn(true);
    ReflectUtils.setFieldValue(sync, field, executor);
    return executor;
  }

  private BlockCapsule block(long number, BlockId parent, int branch) {
    return new BlockCapsule(Protocol.Block.newBuilder().setBlockHeader(
        Protocol.BlockHeader.newBuilder().setRawData(Protocol.BlockHeader.raw.newBuilder()
            .setNumber(number).setParentHash(parent.getByteString())
            .setTimestamp(System.currentTimeMillis() - 3000L + branch)
            .setWitnessAddress(ByteString.copyFrom(new byte[21]))
            .setTxTrieRoot(Sha256Hash.ZERO_HASH.getByteString()))).build());
  }
}
